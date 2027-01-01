package com.music.bitchord.ui.player

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import com.music.bitchord.data.model.Song
import com.music.bitchord.data.soundcloud.SoundCloud
import com.music.bitchord.data.soundcloud.SoundCloudComment
import com.music.bitchord.data.soundcloud.SoundCloudTrackInfo
import com.music.bitchord.data.sources.SourceKind
import com.music.bitchord.data.sources.SourceRegistry
import com.music.bitchord.data.wikipedia.WikiArticle
import com.music.bitchord.data.wikipedia.Wikipedia
import com.music.bitchord.data.youtube.YouTubeComment
import com.music.bitchord.data.youtube.YouTubeComments
import java.util.Locale
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The Android counterpart of the desktop Now Playing details panel: a
 * collapsible sheet of context about the track — Wikipedia articles, the
 * SoundCloud track and its comments, or the YouTube comments — loaded from
 * the shared engines on demand.
 */
@Composable
fun TrackDetailsSheet(
    song: Song,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
) {
    val context = LocalContext.current
    val soundCloudId = remember(song.videoId) { soundCloudTrackId(song.videoId) }
    val youTubeId = remember(song.videoId) {
        song.videoId.takeIf { YOUTUBE_ID.matches(it) }
    }

    var wikiSong by remember(song.videoId) { mutableStateOf<WikiArticle?>(null) }
    var wikiArtist by remember(song.videoId) { mutableStateOf<WikiArticle?>(null) }
    var wikiLoading by remember(song.videoId) { mutableStateOf(true) }

    var scTrack by remember(song.videoId) { mutableStateOf<SoundCloudTrackInfo?>(null) }
    var scComments by remember(song.videoId) { mutableStateOf<List<SoundCloudComment>>(emptyList()) }
    var scLoading by remember(song.videoId) { mutableStateOf(soundCloudId != null) }

    var ytComments by remember(song.videoId) { mutableStateOf<List<YouTubeComment>>(emptyList()) }
    var ytCountText by remember(song.videoId) { mutableStateOf<String?>(null) }
    var ytNextToken by remember(song.videoId) { mutableStateOf<String?>(null) }
    var ytLoading by remember(song.videoId) { mutableStateOf(youTubeId != null) }
    var ytLoadingMore by remember(song.videoId) { mutableStateOf(false) }
    var ytExpandAll by remember(song.videoId) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun openUrl(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
    }

    LaunchedEffect(song.videoId) {
        wikiLoading = true
        wikiSong = null
        wikiArtist = null
        coroutineScope {
            val songJob = async { runCatching { Wikipedia.songArticle(song) }.getOrNull() }
            val artistJob = async {
                if (song.artist.isBlank()) null
                else runCatching { Wikipedia.artistArticle(song.artist) }.getOrNull()
            }
            wikiSong = songJob.await()
            wikiArtist = artistJob.await()
        }
        wikiLoading = false
    }

    LaunchedEffect(song.videoId, soundCloudId) {
        val id = soundCloudId ?: return@LaunchedEffect
        scLoading = true
        scTrack = null
        scComments = emptyList()
        val trackResult = SoundCloud.track(id)
        scTrack = trackResult.getOrNull()
        if (trackResult.isSuccess) {
            scComments = SoundCloud.comments(id, limit = 50).getOrNull().orEmpty()
        }
        scLoading = false
    }

    LaunchedEffect(song.videoId, youTubeId) {
        val id = youTubeId ?: return@LaunchedEffect
        ytLoading = true
        ytComments = emptyList()
        ytCountText = null
        ytNextToken = null
        ytExpandAll = false
        YouTubeComments.fetch(id).onSuccess { page ->
            ytComments = page.comments
            ytNextToken = page.nextToken
            ytCountText = page.countText
        }
        ytLoading = false
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 4.dp,
            bottom = contentPadding.calculateBottomPadding() + 28.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RemoteArtwork(
                    url = song.thumbnailUrl,
                    size = 56.dp,
                    shape = RoundedCornerShape(10.dp),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = song.title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (song.artist.isNotBlank()) {
                        Text(
                            text = song.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (soundCloudId != null) {
            if (scTrack != null) {
                item(key = "soundcloud") {
                    SoundCloudCard(
                        track = scTrack!!,
                        comments = scComments,
                        onOpen = { openUrl(scTrack!!.permalinkUrl) },
                    )
                }
            } else if (scLoading) {
                item(key = "soundcloud-loading") {
                    CardSurface {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Loading SoundCloud track",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }

        if (youTubeId != null) {
            if (ytLoading || ytComments.isNotEmpty()) {
                item(key = "youtube-comments") {
                    YouTubeCommentsCard(
                        comments = ytComments,
                        countText = ytCountText,
                        loading = ytLoading,
                        loadingMore = ytLoadingMore,
                        nextToken = ytNextToken,
                        expandAll = ytExpandAll,
                        onToggleExpand = { ytExpandAll = !ytExpandAll },
                        onLoadMore = {
                            val token = ytNextToken ?: return@YouTubeCommentsCard
                            if (ytLoadingMore) return@YouTubeCommentsCard
                            ytLoadingMore = true
                            scope.launch {
                                YouTubeComments.fetch(youTubeId, token).onSuccess { page ->
                                    ytComments = (ytComments + page.comments).distinctBy { it.id }
                                    ytNextToken = page.nextToken
                                    if (page.countText != null) ytCountText = page.countText
                                }
                                ytLoadingMore = false
                            }
                        },
                    )
                }
            }
        }

        if (wikiSong != null) {
            item(key = "wiki-song") {
                WikipediaCard(
                    heading = "From Wikipedia",
                    article = wikiSong!!,
                    onOpen = { openUrl(wikiSong!!.url) },
                )
            }
        }
        if (wikiArtist != null) {
            item(key = "wiki-artist") {
                WikipediaCard(
                    heading = "About the artist",
                    article = wikiArtist!!,
                    onOpen = { openUrl(wikiArtist!!.url) },
                )
            }
        }
        if (wikiLoading) {
            item(key = "wiki-loading") {
                CardSurface {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Loading background",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        val nothingToShow = !wikiLoading && wikiSong == null && wikiArtist == null &&
            scTrack == null && !scLoading && ytComments.isEmpty() && !ytLoading
        if (nothingToShow) {
            item(key = "empty") {
                Text(
                    text = "No extra details available for this track.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CardSurface(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) { content() }
    }
}

@Composable
private fun WikipediaCard(
    heading: String,
    article: WikiArticle,
    onOpen: () -> Unit,
) {
    var expanded by remember(article.url) { mutableStateOf(false) }
    CardSurface {
        Text(
            text = heading.uppercase(Locale.ROOT),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.Top) {
            if (!article.thumbnailUrl.isNullOrBlank()) {
                RemoteArtwork(
                    url = article.thumbnailUrl,
                    size = 64.dp,
                    shape = RoundedCornerShape(10.dp),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = article.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                if (article.description.isNotBlank()) {
                    Text(
                        text = article.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        if (article.extract.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = article.extract,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (article.extract.length > 220) {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) "Show less" else "Show more")
                }
            }
        }
        TextButton(onClick = onOpen, contentPadding = PaddingValues(0.dp)) {
            Text("Read article")
        }
    }
}

@Composable
private fun SoundCloudCard(
    track: SoundCloudTrackInfo,
    comments: List<SoundCloudComment>,
    onOpen: () -> Unit,
) {
    var expanded by remember(track.id) { mutableStateOf(false) }
    var showAllComments by remember(track.id) { mutableStateOf(false) }
    val cleanDescription = remember(track.description) {
        track.description.replace(Regex("<[^>]*>"), "").trim()
    }
    val visibleComments = if (showAllComments) comments else comments.take(4)
    CardSurface {
        Text(
            text = "SOUNDCLOUD",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!track.artworkUrl.isNullOrBlank()) {
                RemoteArtwork(
                    url = track.artworkUrl,
                    size = 64.dp,
                    shape = RoundedCornerShape(10.dp),
                )
                Spacer(Modifier.width(12.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = track.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        val meta = buildList {
            add("${formatCount(track.playbackCount)} plays")
            add("${formatCount(track.likesCount)} likes")
            add("${formatCount(track.commentCount)} comments")
            if (!track.genre.isNullOrBlank()) add(track.genre)
            if (track.durationMs > 0) add(SoundCloud.formatDuration(track.durationMs))
            if (track.createdAt.length >= 10) add(track.createdAt.take(10))
        }.joinToString(" · ")
        Text(
            text = meta,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (cleanDescription.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = cleanDescription,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (cleanDescription.length > 220) {
                TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(0.dp)) {
                    Text(if (expanded) "Show less" else "Show more")
                }
            }
        }
        if (comments.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Comments",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            for (comment in visibleComments) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Top) {
                    RemoteArtwork(
                        url = comment.avatarUrl,
                        size = 28.dp,
                        shape = CircleShape,
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = comment.author,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (comment.timestampMs > 0) {
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = SoundCloud.formatDuration(comment.timestampMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = comment.body,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (comments.size > 4) {
                TextButton(
                    onClick = { showAllComments = !showAllComments },
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Text(if (showAllComments) "Show fewer comments" else "Show all ${comments.size} comments")
                }
            }
        }
        TextButton(onClick = onOpen, contentPadding = PaddingValues(0.dp)) {
            Text("Open on SoundCloud")
        }
    }
}

@Composable
private fun YouTubeCommentsCard(
    comments: List<YouTubeComment>,
    countText: String?,
    loading: Boolean,
    loadingMore: Boolean,
    nextToken: String?,
    expandAll: Boolean,
    onToggleExpand: () -> Unit,
    onLoadMore: () -> Unit,
) {
    val visible = if (expandAll) comments else comments.take(3)
    CardSurface {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "COMMENTS",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!countText.isNullOrBlank()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    text = countText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (loading) {
                Spacer(Modifier.width(10.dp))
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            }
        }
        for (comment in visible) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.Top) {
                RemoteArtwork(
                    url = comment.avatarUrl,
                    size = 32.dp,
                    shape = CircleShape,
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = comment.author,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (comment.isCreator) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "♥ creator",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        } else if (comment.isPinned) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "pinned",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (comment.publishedTime.isNotBlank()) {
                        Text(
                            text = comment.publishedTime,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = comment.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    val meta = buildList {
                        comment.likeCount?.takeIf { it.isNotBlank() }?.let { add("$it likes") }
                        comment.replyCount?.takeIf { it.isNotBlank() }?.let { add("$it replies") }
                    }.joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
        if (!loading && comments.size > 3) {
            TextButton(onClick = onToggleExpand, contentPadding = PaddingValues(0.dp)) {
                Text(if (expandAll) "Show fewer comments" else "Show all ${comments.size} comments")
            }
        }
        if (nextToken != null) {
            TextButton(
                onClick = onLoadMore,
                enabled = !loadingMore,
                contentPadding = PaddingValues(0.dp),
            ) {
                if (loadingMore) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Loading comments")
                } else {
                    Text("Load more comments")
                }
            }
        }
    }
}

@Composable
private fun RemoteArtwork(
    url: String?,
    size: Dp,
    shape: Shape,
    modifier: Modifier = Modifier,
) {
    val context = LocalPlatformContext.current
    val request = remember(url, context) {
        url?.takeIf { it.isNotBlank() }?.let {
            ImageRequest.Builder(context).data(it).build()
        }
    }
    if (request != null) {
        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier.size(size).clip(shape),
        )
    } else {
        Box(
            modifier = modifier
                .size(size)
                .clip(shape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
        )
    }
}

private fun soundCloudTrackId(videoId: String): String? {
    if (videoId.startsWith(SoundCloud.TRACK_PREFIX)) {
        return videoId.removePrefix(SoundCloud.TRACK_PREFIX).takeIf { it.isNotBlank() }
    }
    val (configId, trackId) = SourceRegistry.parseTrackKey(videoId) ?: return null
    return trackId.takeIf { SourceRegistry.config(configId)?.kind == SourceKind.SOUNDCLOUD }
}

private fun formatCount(value: Long): String = when {
    value >= 1_000_000 -> String.format(Locale.US, "%.1fM", value / 1_000_000.0)
    value >= 1_000 -> String.format(Locale.US, "%.1fK", value / 1_000.0)
    else -> value.toString()
}

private val YOUTUBE_ID = Regex("^[A-Za-z0-9_-]{11}$")
