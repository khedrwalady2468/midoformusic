package com.music.bitchord.data.sources

import com.music.bitchord.data.TrackLog
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.soundcloud.SoundCloud
import com.music.bitchord.playback.StreamContainer

private const val TAG = "MedoForMusic"

/**
 * A [MusicSource] backed by SoundCloud's public web API.
 *
 * The one instance per [SourceConfig]; there is no address to configure,
 * because the API answers to a client id that the engine discovers from
 * SoundCloud's front-end bundle and caches (see
 * [com.music.bitchord.data.soundcloud.SoundCloud]).
 */
class SoundCloudSource(
    override val config: SourceConfig,
) : MusicSource, SourceRegistry.ConfigBacked {

    override val configId: String get() = config.id
    override val kind: SourceKind get() = SourceKind.SOUNDCLOUD
    override val displayName: String get() = config.label.ifBlank { SourceKind.SOUNDCLOUD.label }

    /** Always Ok: the only thing the API needs is the client id, discovered on first use. */
    override suspend fun health(): SourceHealth = SourceHealth.Ok()

    /**
     * [waitForAll] and [request] are moot: one endpoint, one catalogue, no tiers
     * to ask at.
     */
    override suspend fun search(
        query: String,
        limit: Int,
        waitForAll: Boolean,
        request: StreamRequest?,
    ): List<Song> {
        TrackLog.d(TAG, "▶ SoundCloud searchSongs() query=\"$query\" limit=$limit")
        // The engine's rows carry videoId = TRACK_PREFIX + id; re-key them to
        // this source's track key so playing one resolves back here.
        val results = SoundCloud.searchSongs(query, limit)
        return results
            .map { raw ->
                raw.copy(videoId = SourceRegistry.trackKey(config.id, raw.videoId.removePrefix(SoundCloud.TRACK_PREFIX)))
            }
            .take(limit)
    }

    /**
     * The engine resolves a track by its id; it also accepts the
     * `TRACK_PREFIX`-prefixed form. The request's quality ceiling cannot be
     * applied (the engine picks the rendition itself), so the best lossy
     * answer is returned whatever was asked for.
     */
    override suspend fun stream(trackId: String, request: StreamRequest): SourceStream? {
        TrackLog.d(TAG, "▶ SoundCloud resolve() trackId=$trackId request=$request")
        val stream = SoundCloud.resolve(trackId.removePrefix(SoundCloud.TRACK_PREFIX)).getOrNull()
            ?: return null
        // The stream is an HLS rendition; say so, or the URL's extension
        // (usually none) makes Media3 treat the playlist as audio.
        StreamContainer.declare(stream.url, stream.transport.ifBlank { "hls" })
        return SourceStream(
            url = stream.url,
            format = StreamFormat(
                codec = stream.codec.ifBlank { "aac" },
                kbps = stream.kbps,
                sampleRateHz = stream.sampleRateHz,
            ),
            durationSec = stream.durationSec.takeIf { it > 0 },
        )
    }
}
