package com.music.bitchord.desktop

import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Ensures only a single MedoForMusic Desktop process runs per user profile.
 *
 * When a second process starts while the first is running (including hidden in the system tray),
 * it forwards its command over a loopback socket and exits. The listening instance replies with a
 * short line (`OK`, `ERR ...`, or the status text), which launcher commands print or check.
 */
internal object DesktopSingleInstance {
    private const val LOCK_FILE_NAME = "instance.lock"
    private const val PORT_FILE_NAME = "instance.port"
    private const val CONNECT_TIMEOUT_MS = 400
    private const val FORWARD_WAIT_MS = 3_000L
    private const val FORWARD_DELAY_MS = 100L
    private const val MAX_COMMAND_LENGTH = 64

    sealed interface Acquire {
        /** This process owns the single-instance lock and should start the application. */
        data object Primary : Acquire

        /** An existing instance handled the command and returned [response]. */
        data class Forwarded(val response: String?) : Acquire

        /** No instance is running and this client-only command did not start one. */
        data object NotRunning : Acquire

        data class Failed(val reason: String) : Acquire
    }

    private val released = AtomicBoolean(true)
    @Volatile private var lockChannel: FileChannel? = null
    @Volatile private var fileLock: FileLock? = null
    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile private var listenerThread: Thread? = null
    @Volatile private var publishedPortFile: Path? = null

    private fun stateDir(): Path =
        Path.of(System.getProperty("user.home", "."), ".bitchord")

    /**
     * Attempts to claim the single-instance lock, or forwards [action] to the owner.
     *
     * @param allowPrimary false for client-only commands so they can never launch the app.
     * @param onCommand handler for forwarded commands; its return value is sent back to the client.
     */
    fun acquire(
        action: String,
        allowPrimary: Boolean,
        onCommand: (String) -> String = { "OK" },
        dir: Path = stateDir(),
    ): Acquire {
        val lockPath = dir.resolve(LOCK_FILE_NAME)
        val portPath = dir.resolve(PORT_FILE_NAME)
        val deadline = System.nanoTime() + FORWARD_WAIT_MS * 1_000_000L
        while (true) {
            val claimed = when (val lockAttempt = tryClaimLock(lockPath)) {
                is LockAttempt.Failed -> {
                    DesktopTrackLog.log("single-instance lock failed (${lockAttempt.failure.javaClass.simpleName}); continuing")
                    return if (allowPrimary) Acquire.Primary else Acquire.NotRunning
                }
                LockAttempt.Busy -> null
                is LockAttempt.Acquired -> lockAttempt
            }
            if (claimed == null) {
                // The lock is held by another process: forward to it. If it is only a transient
                // client-only probe (no listener published), retry the lock until the deadline so
                // an app launch racing with `--status` can still become the primary instance.
                val response = forwardOnce(portPath, action)
                if (response != null) return Acquire.Forwarded(response)
                if (System.nanoTime() >= deadline) return Acquire.Forwarded(null)
                runCatching { Thread.sleep(FORWARD_DELAY_MS) }
                continue
            }
            if (!allowPrimary) {
                runCatching { claimed.lock.release() }
                runCatching { claimed.channel.close() }
                return Acquire.NotRunning
            }
            released.set(false)
            lockChannel = claimed.channel
            fileLock = claimed.lock
            return try {
                startListener(portPath, onCommand)
                Acquire.Primary
            } catch (error: Throwable) {
                DesktopTrackLog.log("single-instance listener failed (${error.javaClass.simpleName}); continuing")
                Acquire.Primary
            }
        }
    }

    private sealed interface LockAttempt {
        class Acquired(val channel: FileChannel, val lock: FileLock) : LockAttempt
        data object Busy : LockAttempt
        class Failed(val failure: Throwable) : LockAttempt
    }

    private fun tryClaimLock(lockPath: Path): LockAttempt {
        val prepared = runCatching {
            Files.createDirectories(lockPath.parent)
            val channel = FileChannel.open(
                lockPath,
                StandardOpenOption.CREATE,
                StandardOpenOption.WRITE,
            )
            val lock = try {
                channel.tryLock()
            } catch (_: Throwable) {
                null
            }
            if (lock == null) {
                runCatching { channel.close() }
                null
            } else {
                LockAttempt.Acquired(channel, lock)
            }
        }
        prepared.exceptionOrNull()?.let { return LockAttempt.Failed(it) }
        return prepared.getOrNull() ?: LockAttempt.Busy
    }

    private fun forwardOnce(portPath: Path, action: String): String? {
        val port = runCatching {
            if (Files.isRegularFile(portPath)) {
                Files.readString(portPath).trim().toIntOrNull()
            } else {
                null
            }
        }.getOrNull()
        if (port == null || port !in 1..65535) return null
        return runCatching {
            Socket().use { socket ->
                socket.connect(InetSocketAddress(InetAddress.getLoopbackAddress(), port), CONNECT_TIMEOUT_MS)
                socket.soTimeout = CONNECT_TIMEOUT_MS
                val out = socket.getOutputStream()
                out.write("$action\n".toByteArray(Charsets.UTF_8))
                out.flush()
                runCatching { socket.shutdownOutput() }
                val text = socket.getInputStream().readBytes().toString(Charsets.UTF_8).trim()
                text.ifEmpty { null }
            }
        }.getOrNull()
    }

    private fun startListener(portPath: Path, onCommand: (String) -> String) {
        val server = ServerSocket(0, 8, InetAddress.getLoopbackAddress())
        serverSocket = server
        runCatching { Files.writeString(portPath, server.localPort.toString()) }
        publishedPortFile = portPath
        val thread = Thread({
            while (!released.get() && !server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                runCatching {
                    client.use { socket ->
                        socket.soTimeout = CONNECT_TIMEOUT_MS
                        val line = BufferedReader(
                            InputStreamReader(socket.getInputStream(), Charsets.UTF_8),
                        ).readLine()?.trim()?.uppercase(Locale.ROOT)
                        val command = line
                            ?.takeIf { it.isNotEmpty() && it.length <= MAX_COMMAND_LENGTH }
                            ?: "SHOW"
                        val response = runCatching { onCommand(command) }.getOrElse { failure ->
                            DesktopTrackLog.log("command $command failed: ${failure.javaClass.simpleName}")
                            "ERR ${failure.message ?: "command failed"}"
                        }
                        val out = socket.getOutputStream()
                        out.write("$response\n".toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
            }
        }, "bitchord-single-instance").apply {
            isDaemon = true
            start()
        }
        listenerThread = thread
    }

    /** Releases the lock and closes the activation socket (safe to call multiple times). */
    fun release() {
        if (!released.compareAndSet(false, true)) return
        runCatching { serverSocket?.close() }
        serverSocket = null
        listenerThread = null
        publishedPortFile?.let { runCatching { Files.deleteIfExists(it) } }
        publishedPortFile = null
        runCatching { fileLock?.release() }
        fileLock = null
        runCatching { lockChannel?.close() }
        lockChannel = null
    }
}
