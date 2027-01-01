package com.music.bitchord.desktop

import com.music.bitchord.data.Http
import com.music.bitchord.data.model.SearchResult
import com.music.bitchord.data.model.Song
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import okhttp3.Request

internal data class DesktopSoundCloudComment(
    val id: Long,
    val body: String,
    val author: String,
    val avatarUrl: String?,
    val timestampMs: Long,
    val createdAt: String,
    val userUrl: String?,
)

internal data class DesktopSoundCloudTrackInfo(
    val id: Long,
    val title: String,
    val artist: String,
    val artistUrl: String?,
    val description: String,
    val genre: String?,
    val playbackCount: Long,
    val likesCount: Long,
    val commentCount: Long,
    val createdAt: String,
    val permalinkUrl: String,
    val artworkUrl: String?,
    val durationMs: Long,
)

@Serializable
private data class ScUser(
    val id: Long = 0,
    val username: String = "",
    val permalink_url: String = "",
    val avatar_url: String? = null,
    val followers_count: Int = 0,
    val track_count: Int = 0,
)

@Serializable
private data class ScFormat(
    val protocol: String = "",
    val mime_type: String = "",
)

@Serializable
private data class ScTranscoding(
    val url: String = "",
    val preset: String = "",
    val duration: Long = 0,
    val snipped: Boolean = false,
    val format: ScFormat = ScFormat(),
    val quality: String = "",
)

@Serializable
private data class ScMedia(val transcodings: List<ScTranscoding> = emptyList())

@Serializable
private data class ScTrack(
    val id: Long = 0,
    val title: String = "",
    val duration: Long = 0,
    @SerialName("full_duration") val fullDuration: Long = 0,
    val artwork_url: String? = null,
    val permalink_url: String = "",
    val description: String = "",
    val genre: String = "",
    val playback_count: Long = 0,
    val likes_count: Long = 0,
    val comment_count: Long = 0,
    val created_at: String = "",
    val streamable: Boolean = false,
    val policy: String = "",
    val user: ScUser = ScUser(),
    @SerialName("track_authorization") val trackAuthorization: String = "",
    val media: ScMedia = ScMedia(),
)

@Serializable
private data class ScTrackList(
    val collection: List<ScTrack> = emptyList(),
    @SerialName("next_href") val nextHref: String? = null,
)

@Serializable
private data class ScComment(
    val id: Long = 0,
    val body: String = "",
    val created_at: String = "",
    val timestamp: Long = 0,
    val user: ScUser? = null,
)

@Serializable
private data class ScCommentList(val collection: List<ScComment> = emptyList())

@Serializable
private data class ScStreamUrl(val url: String = "")

/**
 * SoundCloud catalogue and streaming through SoundCloud's public v2 web API.
 *
 * The web `client_id` is discovered from SoundCloud's own front-end bundle, cached for a
 * day, and refreshed once if the API rejects it. Streams are SoundCloud's HLS AAC
 * transcodings, handed to the same FFmpeg decoder as every other source.
 */
internal object DesktopSoundCloud {
    const val TRACK_PREFIX = "soundcloud:"
    private const val API_BASE = "https://api-v2.soundcloud.com"
    private const val WEB_BASE = "https://soundcloud.com"
    private const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
    private const val KEY_CLIENT_ID = "soundcloud_client_id"
    private const val KEY_CLIENT_ID_AT = "soundcloud_client_id_at"
    private const val CLIENT_ID_TTL_MS = 12 * 60 * 60 * 1000L
    private const val CACHE_TTL_MS = 10 * 60 * 1000L
    private const val CACHE_SIZE = 48

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        // SoundCloud sends "genre": null and similar explicit nulls for some
        // tracks; without coercion the whole search page decodes as empty.
        coerceInputValues = true
    }

    private class CacheEntry<T>(val value: T, val at: Long = System.currentTimeMillis()) {
        fun fresh(): Boolean = System.currentTimeMillis() - at < CACHE_TTL_MS
    }

    private val trackCache = object : LinkedHashMap<String, CacheEntry<ScTrack>>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry<ScTrack>>) = size > CACHE_SIZE
    }
    private val commentsCache = object : LinkedHashMap<String, CacheEntry<List<DesktopSoundCloudComment>>>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry<List<DesktopSoundCloudComment>>>) = size > CACHE_SIZE
    }

    // ---- keys ----------------------------------------------------------------

    private suspend fun clientId(forceRefresh: Boolean = false): String = withContext(Dispatchers.IO) {
        val persistence = DesktopPersistence()
        if (!forceRefresh) {
            val cached = persistence.string(KEY_CLIENT_ID)
            val savedAt = persistence.string(KEY_CLIENT_ID_AT).toLongOrNull() ?: 0L
            if (cached.isNotBlank() && System.currentTimeMillis() - savedAt < CLIENT_ID_TTL_MS) {
                return@withContext cached
            }
        }
        val fresh = discoverClientId()
            ?: error("SoundCloud did not hand out a client id")
        persistence.saveString(KEY_CLIENT_ID, fresh)
        persistence.saveString(KEY_CLIENT_ID_AT, System.currentTimeMillis().toString())
        fresh
    }

    private fun discoverClientId(): String? {
        val home = httpGet("$WEB_BASE/").body
        val assets = Regex("https://a-v2\\.sndcdn\\.com/assets/[A-Za-z0-9._-]+\\.js")
            .findAll(home)
            .map { it.value }
            .distinct()
            .take(24)
            .toList()
        val patterns = listOf(
            Regex(""",client_id:"([A-Za-z0-9_-]{16,64})""""),
            Regex("""client_id:"([A-Za-z0-9_-]{16,64})""""),
            Regex("""client_id=([A-Za-z0-9_-]{16,64})"""),
        )
        for (asset in assets) {
            val body = runCatching { httpGet(asset, mapOf("Range" to "bytes=0-200000")).body }.getOrNull() ?: continue
            for (pattern in patterns) {
                pattern.find(body)?.groupValues?.getOrNull(1)?.let { return it }
            }
        }
        return null
    }

    // ---- http ----------------------------------------------------------------

    private data class HttpAnswer(val code: Int, val body: String)

    private fun httpGet(url: String, headers: Map<String, String> = emptyMap()): HttpAnswer {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .header("Accept-Language", "en-US,en;q=0.9")
            .get()
        headers.forEach { (name, value) -> builder.header(name, value) }
        Http.client.newCall(builder.build()).execute().use { response ->
            return HttpAnswer(response.code, response.body?.string().orEmpty())
        }
    }

    private fun urlWithParams(base: String, params: List<Pair<String, String>>): String {
        if (params.isEmpty()) return base
        val query = params.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, StandardCharsets.UTF_8)}=${URLEncoder.encode(value, StandardCharsets.UTF_8)}"
        }
        return if ("?" in base) "$base&$query" else "$base?$query"
    }

    private suspend fun apiGet(
        path: String,
        params: List<Pair<String, String>> = emptyList(),
        allowRetry: Boolean = true,
    ): JsonObject = withContext(Dispatchers.IO) {
        var id = clientId()
        var answer = httpGet(urlWithParams("$API_BASE$path", params + ("client_id" to id)))
        if (answer.code == 401 || answer.code == 403) {
            if (!allowRetry) error("SoundCloud refused the request (HTTP ${answer.code})")
            id = clientId(forceRefresh = true)
            answer = httpGet(urlWithParams("$API_BASE$path", params + ("client_id" to id)))
        }
        check(answer.code == 200) { soundCloudError(answer.code, answer.body) }
        runCatching { json.parseToJsonElement(answer.body) as JsonObject }
            .getOrElse { error("SoundCloud sent an unreadable answer") }
    }

    private fun soundCloudError(code: Int, body: String): String {
        val message = runCatching {
            val root = json.parseToJsonElement(body) as JsonObject
            (root["errors"] as? kotlinx.serialization.json.JsonArray)
                ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.contentOrNull }
                ?.joinToString("; ")
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
        return when (code) {
            401, 403 -> "SoundCloud rejected access${message?.let { ": $it" } ?: ""}"
            404 -> "SoundCloud could not find that track"
            429 -> "SoundCloud rate-limited the request; try again in a minute"
            else -> "SoundCloud returned HTTP $code${message?.let { ": $it" } ?: ""}"
        }
    }

    // ---- catalogue -----------------------------------------------------------

    suspend fun search(query: String, limit: Int = 25): Result<List<SearchResult>> = runCatching {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@runCatching emptyList()
        val root = apiGet(
            "/search/tracks",
            listOf("q" to trimmed, "limit" to limit.toString(), "app_locale" to "en"),
        )
        val tracks = runCatching {
            json.decodeFromString(ScTrackList.serializer(), root.toString()).collection
        }.getOrDefault(emptyList())
        tracks
            .filter { it.id > 0 && it.title.isNotBlank() }
            .take(limit)
            .map { SearchResult.Track(it.toSong()) }
    }

    suspend fun searchSongs(query: String, limit: Int = 25): List<Song> =
        search(query, limit).getOrDefault(emptyList()).mapNotNull { (it as? SearchResult.Track)?.song }

    suspend fun matches(song: Song): List<Song> {
        if (song.title.isBlank() || song.isVideo) return emptyList()
        for (query in DesktopTrackMatcher.queries(song)) {
            val candidates = searchSongs(query, 25)
            DesktopTrackMatcher.ranked(candidates, song).ifEmpty { null }?.let { return it }
        }
        return emptyList()
    }

    suspend fun track(trackKey: String): Result<DesktopSoundCloudTrackInfo> = runCatching {
        val id = trackId(trackKey) ?: error("Not a SoundCloud track")
        val raw = trackData(id)
        DesktopSoundCloudTrackInfo(
            id = raw.id,
            title = raw.title,
            artist = raw.user.username.ifBlank { "SoundCloud" },
            artistUrl = raw.user.permalink_url.takeIf(String::isNotBlank),
            description = raw.description.trim(),
            genre = raw.genre.trim().takeIf(String::isNotBlank),
            playbackCount = raw.playback_count,
            likesCount = raw.likes_count,
            commentCount = raw.comment_count,
            createdAt = raw.created_at,
            permalinkUrl = raw.permalink_url,
            artworkUrl = raw.artwork(),
            durationMs = (raw.fullDuration.takeIf { it > 0 } ?: raw.duration),
        )
    }

    suspend fun comments(trackKey: String, limit: Int = 50): Result<List<DesktopSoundCloudComment>> = runCatching {
        val id = trackId(trackKey) ?: error("Not a SoundCloud track")
        synchronized(commentsCache) { commentsCache[id.toString()] }?.takeIf { it.fresh() }?.let { return@runCatching it.value }
        val root = apiGet(
            "/tracks/$id/comments",
            listOf("threaded" to "0", "limit" to limit.toString(), "offset" to "0"),
        )
        val decoded = runCatching {
            json.decodeFromString(ScCommentList.serializer(), root.toString()).collection
        }.getOrDefault(emptyList())
        val comments = decoded
            .filter { it.body.isNotBlank() }
            .map { comment ->
                DesktopSoundCloudComment(
                    id = comment.id,
                    body = comment.body.trim(),
                    author = comment.user?.username?.takeIf(String::isNotBlank) ?: "SoundCloud listener",
                    avatarUrl = comment.user?.avatar_url?.replace("-large.", "-t300x300.")?.replace(Regex("^http://"), "https://"),
                    timestampMs = comment.timestamp.coerceAtLeast(0L),
                    createdAt = comment.created_at,
                    userUrl = comment.user?.permalink_url?.takeIf(String::isNotBlank),
                )
            }
        synchronized(commentsCache) { commentsCache[id.toString()] = CacheEntry(comments) }
        comments
    }

    private suspend fun trackData(id: Long): ScTrack {
        synchronized(trackCache) { trackCache[id.toString()] }?.takeIf { it.fresh() }?.let { return it.value }
        val root = apiGet("/tracks/$id")
        val track = json.decodeFromString(ScTrack.serializer(), root.toString())
        check(track.id > 0) { "SoundCloud did not return the track" }
        synchronized(trackCache) { trackCache[id.toString()] = CacheEntry(track) }
        return track
    }

    // ---- playback ------------------------------------------------------------

    suspend fun resolve(trackKey: String): Result<DesktopStream?> = runCatching {
        val id = trackId(trackKey) ?: return@runCatching null
        synchronized(trackCache) { trackCache.remove(id.toString()) }
        val track = trackData(id)
        val policy = track.policy.uppercase(Locale.ROOT)
        if (!track.streamable || (policy.isNotBlank() && policy != "ALLOW" && policy != "MONETIZE")) {
            error(
                when (policy) {
                    "SNIP", "BLOCK" -> "This track needs SoundCloud Go+"
                    else -> "This SoundCloud track is not streamable"
                },
            )
        }
        val transcodings = track.media.transcodings
        // `audio/mp4` entries are SoundCloud's AAC HLS renditions. The `audio/mpegurl`
        // entries answer 404 on the current API, so they are only a last resort.
        val aac = transcodings.filter {
            it.url.isNotBlank() && it.format.protocol.equals("hls", ignoreCase = true) &&
                it.format.mime_type.startsWith("audio/mp4", ignoreCase = true)
        }
        val chosen = aac.sortedByDescending { qualityRank(it.quality) }.firstOrNull()
            ?: transcodings.firstOrNull { it.url.isNotBlank() && it.format.protocol.equals("hls", ignoreCase = true) }
            ?: error("SoundCloud offered no stream for this track")
        val auth = track.trackAuthorization
        // The transcoding URL is absolute; keep its own path and any signed query it carries so
        // apiGet can append the client id and authorization whether or not the host changes.
        val streamPath = runCatching {
            val uri = java.net.URI(chosen.url)
            val query = uri.rawQuery?.takeIf(String::isNotBlank)
            if (query != null) "${uri.rawPath}?$query" else uri.rawPath
        }.getOrNull()?.takeIf(String::isNotBlank)
            ?: chosen.url.removePrefix(API_BASE)
        val answer = apiGet(
            streamPath,
            listOf("track_authorization" to auth),
        )
        val streamUrl = runCatching {
            json.decodeFromString(ScStreamUrl.serializer(), answer.toString()).url
        }.getOrDefault("")
        check(streamUrl.isNotBlank()) { "SoundCloud did not return a playable stream" }
        val kbps = when (chosen.quality.lowercase(Locale.ROOT)) {
            "hq" -> 256
            "sq" -> 160
            else -> 96
        }
        DesktopStream(
            url = streamUrl,
            format = DesktopStreamFormat(codec = "aac", kbps = kbps, sampleRateHz = 44_100, channels = 2),
            sourceId = "soundcloud",
            transport = DesktopAddonStream.HLS,
            durationSec = ((track.fullDuration.takeIf { it > 0 } ?: track.duration) / 1000L).toInt(),
        )
    }

    internal fun parseTrackInfo(body: String): DesktopSoundCloudTrackInfo? = runCatching {
        val raw = json.decodeFromString(ScTrack.serializer(), body)
        if (raw.id <= 0L) return@runCatching null
        DesktopSoundCloudTrackInfo(
            id = raw.id,
            title = raw.title,
            artist = raw.user.username.ifBlank { "SoundCloud" },
            artistUrl = raw.user.permalink_url.takeIf(String::isNotBlank),
            description = raw.description.trim(),
            genre = raw.genre.trim().takeIf(String::isNotBlank),
            playbackCount = raw.playback_count,
            likesCount = raw.likes_count,
            commentCount = raw.comment_count,
            createdAt = raw.created_at,
            permalinkUrl = raw.permalink_url,
            artworkUrl = raw.artwork(),
            durationMs = (raw.fullDuration.takeIf { it > 0 } ?: raw.duration),
        )
    }.getOrNull()

    internal fun parseComments(body: String): List<DesktopSoundCloudComment> = runCatching {
        json.decodeFromString(ScCommentList.serializer(), body).collection
            .filter { it.body.isNotBlank() }
            .map { comment ->
                DesktopSoundCloudComment(
                    id = comment.id,
                    body = comment.body.trim(),
                    author = comment.user?.username?.takeIf(String::isNotBlank) ?: "SoundCloud listener",
                    avatarUrl = comment.user?.avatar_url?.replace("-large.", "-t300x300.")?.replace(Regex("^http://"), "https://"),
                    timestampMs = comment.timestamp.coerceAtLeast(0L),
                    createdAt = comment.created_at,
                    userUrl = comment.user?.permalink_url?.takeIf(String::isNotBlank),
                )
            }
    }.getOrDefault(emptyList())

    internal fun parseSongs(body: String, limit: Int = 25): List<Song> = runCatching {
        json.decodeFromString(ScTrackList.serializer(), body).collection
            .filter { it.id > 0 && it.title.isNotBlank() }
            .take(limit)
            .map { it.toSong() }
    }.getOrDefault(emptyList())

    internal fun qualityRank(quality: String): Int = when (quality.lowercase(Locale.ROOT)) {
        "hq" -> 3
        "sq" -> 2
        "lq" -> 1
        else -> 0
    }

    // ---- mapping -------------------------------------------------------------

    internal fun trackId(key: String): Long? {
        val raw = key.removePrefix(TRACK_PREFIX).trim()
        if (!raw.matches(Regex("[0-9]{1,19}"))) return null
        return raw.toLongOrNull()?.takeIf { it > 0 }
    }

    private fun ScTrack.artwork(): String? =
        (artwork_url ?: user.avatar_url)
            ?.replace("-large.", "-t500x500.")
            ?.replace("-badge.", "-t500x500.")
            ?.replace(Regex("^http://"), "https://")

    private fun ScTrack.toSong(): Song = Song(
        videoId = TRACK_PREFIX + id,
        title = title.trim(),
        artist = user.username.ifBlank { "SoundCloud" },
        thumbnailUrl = artwork(),
        durationText = formatDuration((fullDuration.takeIf { it > 0 } ?: duration)),
        albumName = genre.trim().takeIf(String::isNotBlank),
        sourceQuality = "HIGH",
    )

    internal fun formatDuration(millis: Long): String {
        val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0) {
            "$hours:${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}"
        } else {
            "$minutes:${seconds.toString().padStart(2, '0')}"
        }
    }
}
