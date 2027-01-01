package com.music.bitchord.desktop

import com.music.bitchord.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

internal data class DesktopYouTubeComment(
    val id: String,
    val author: String,
    val avatarUrl: String?,
    val text: String,
    val publishedTime: String,
    val likeCount: String?,
    val replyCount: String?,
    val isCreator: Boolean,
    val isPinned: Boolean,
)

internal data class DesktopYouTubeCommentsPage(
    val comments: List<DesktopYouTubeComment>,
    val nextToken: String?,
    val countText: String?,
)

/**
 * YouTube's public web comments via the InnerTube `next` endpoint. The first request finds the
 * comments-section continuation token; each page then returns either the current
 * `commentEntityPayload` entities (frameworkUpdates, 2025+ web client) or the older
 * `commentThreadRenderer` shape.
 */
internal object DesktopYouTubeComments {
    private const val USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
    private const val ENDPOINT = "https://www.youtube.com/youtubei/v1/next?prettyPrint=false"
    private const val CLIENT_VERSION = "2.20250101.00.00"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        // SoundCloud sends "genre": null and similar explicit nulls for some
        // tracks; without coercion the whole search page decodes as empty.
        coerceInputValues = true
    }
    private val mediaType = "application/json".toMediaType()

    private fun context() = buildJsonObject {
        putJsonObject("client") {
            put("clientName", "WEB")
            put("clientVersion", CLIENT_VERSION)
            put("hl", "en")
            put("gl", "US")
        }
    }

    private suspend fun post(body: JsonObject): JsonObject = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(ENDPOINT)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .header("Accept-Language", "en-US,en;q=0.9")
            .header("Origin", "https://www.youtube.com")
            .header("Referer", "https://www.youtube.com/")
            .post(body.toString().toRequestBody(mediaType))
            .build()
        Http.client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "YouTube comments returned HTTP ${response.code}" }
            val text = response.body?.string().orEmpty()
            json.parseToJsonElement(text) as JsonObject
        }
    }

    suspend fun fetch(videoId: String, continuation: String? = null): Result<DesktopYouTubeCommentsPage> = runCatching {
        val token = continuation ?: initialToken(videoId)
            ?: return@runCatching DesktopYouTubeCommentsPage(emptyList(), null, null)
        val body = buildJsonObject {
            put("context", context())
            if (continuation == null) put("videoId", videoId)
            put("continuation", token)
        }
        val root = post(body)
        parsePage(root)
    }

    private suspend fun initialToken(videoId: String): String? {
        val body = buildJsonObject {
            put("context", context())
            put("videoId", videoId)
        }
        return findCommentsSectionToken(post(body))
    }

    internal fun findCommentsSectionToken(root: JsonObject): String? {
        val section = findFirst(root) { it["targetId"]?.jsonPrimitive?.contentOrNull == "comments-section" }
            ?: return null
        return findFirst(section) { obj ->
            (obj["continuationCommand"] as? JsonObject)?.get("token")?.jsonPrimitive?.contentOrNull
                ?.takeIf(String::isNotBlank) != null
        }?.let {
            (it["continuationCommand"] as? JsonObject)?.get("token")?.jsonPrimitive?.contentOrNull
        }
    }

    internal fun parsePage(root: JsonObject): DesktopYouTubeCommentsPage {
        val commentCount = findFirst(root) { it["commentsHeaderRenderer"] != null }
            ?.let { it["commentsHeaderRenderer"] as? JsonObject }
            ?.let { header ->
                val countText = header["countText"] as? JsonObject
                val runs = countText?.get("runs") as? JsonArray
                val fromRuns = runs?.joinToString("") { run ->
                    (run as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                }?.trim()
                fromRuns?.takeIf(String::isNotBlank)
                    ?: (countText?.get("simpleText") as? JsonPrimitive)?.contentOrNull
                    ?: header["countText"]?.let { element ->
                        (element as? JsonPrimitive)?.contentOrNull
                    }
            }
            ?.substringBefore(" Comments", missingDelimiterValue = "")?.takeIf(String::isNotBlank)

        val entities = mutableListOf<DesktopYouTubeComment>()
        collectEntityPayloads(root, entities)
        val legacy = mutableListOf<DesktopYouTubeComment>()
        collectLegacyThreads(root, legacy)
        val comments = (entities + legacy)
            .filter { it.text.isNotBlank() }
            .distinctBy { it.id.ifBlank { it.author + it.text } }

        return DesktopYouTubeCommentsPage(
            comments = comments,
            nextToken = nextContinuationToken(root),
            countText = commentCount,
        )
    }

    private fun collectEntityPayloads(node: JsonElement, out: MutableList<DesktopYouTubeComment>) {
        when (node) {
            is JsonObject -> {
                val payload = node["commentEntityPayload"] as? JsonObject
                if (payload != null) {
                    val props = payload["properties"] as? JsonObject
                    val author = payload["author"] as? JsonObject
                    val toolbar = payload["toolbar"] as? JsonObject
                    val replyLevel = props?.get("replyLevel")?.jsonPrimitive?.intOrNull ?: 0
                    if (replyLevel <= 0) {
                        val text = when (val content = props?.get("content")) {
                            is JsonObject -> content["content"]?.jsonPrimitive?.contentOrNull
                            is JsonPrimitive -> content.contentOrNull
                            else -> null
                        }.orEmpty()
                        val id = props?.get("commentId")?.jsonPrimitive?.contentOrNull.orEmpty()
                        val authorName = author?.get("displayName")?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (text.isNotBlank() && id.isNotBlank()) {
                            // Avoid duplicate entity payloads from separate framework sections.
                            if (out.none { it.id == id }) {
                                out += DesktopYouTubeComment(
                                    id = id,
                                    author = authorName.ifBlank { "YouTube user" },
                                    avatarUrl = author?.get("avatarThumbnailUrl")?.jsonPrimitive?.contentOrNull,
                                    text = text.trim(),
                                    publishedTime = props?.get("publishedTime")?.jsonPrimitive?.contentOrNull.orEmpty(),
                                    likeCount = toolbar?.get("likeCountNotliked")?.jsonPrimitive?.contentOrNull
                                        ?: toolbar?.get("likeCountLiked")?.jsonPrimitive?.contentOrNull,
                                    replyCount = toolbar?.get("replyCount")?.jsonPrimitive?.contentOrNull,
                                    isCreator = author?.get("isCreator")?.jsonPrimitive?.contentOrNull == "true",
                                    isPinned = toolbar?.get("heartActiveTooltip")?.jsonPrimitive?.contentOrNull != null,
                                )
                            }
                        }
                    }
                }
                node.values.forEach { collectEntityPayloads(it, out) }
            }
            is JsonArray -> node.forEach { collectEntityPayloads(it, out) }
            else -> Unit
        }
    }

    private fun collectLegacyThreads(node: JsonElement, out: MutableList<DesktopYouTubeComment>) {
        when (node) {
            is JsonObject -> {
                val thread = node["commentThreadRenderer"] as? JsonObject
                if (thread != null) {
                    val renderer = (thread["comment"] as? JsonObject)?.get("commentRenderer") as? JsonObject
                    if (renderer != null) {
                        val text = renderer["contentText"]?.let(::textOf).orEmpty()
                        val id = renderer["commentId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val author = renderer["authorText"]?.let(::textOf).orEmpty()
                        if (text.isNotBlank()) {
                            out += DesktopYouTubeComment(
                                id = id,
                                author = author.ifBlank { "YouTube user" },
                                avatarUrl = lastThumbnailUrl(renderer["authorThumbnail"]),
                                text = text.trim(),
                                publishedTime = renderer["publishedTimeText"]?.let(::textOf).orEmpty(),
                                likeCount = renderer["voteCount"]?.let(::textOf),
                                replyCount = renderer["replyCount"]?.jsonPrimitive?.contentOrNull,
                                isCreator = renderer["authorIsChannelOwner"]?.jsonPrimitive?.contentOrNull == "true",
                                isPinned = renderer["pinnedCommentBadge"] != null,
                            )
                        }
                    }
                }
                node.values.forEach { collectLegacyThreads(it, out) }
            }
            is JsonArray -> node.forEach { collectLegacyThreads(it, out) }
            else -> Unit
        }
    }

    private fun textOf(element: JsonElement): String? {
        if (element is JsonPrimitive) return element.contentOrNull
        val obj = element as? JsonObject ?: return null
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return null
        return runs.joinToString("") { run ->
            (run as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
        }.takeIf(String::isNotBlank)
    }

    private fun lastThumbnailUrl(element: JsonElement?): String? {
        val thumbs = (element as? JsonObject)?.get("thumbnails") as? JsonArray ?: return null
        return thumbs.mapNotNull { (it as? JsonObject)?.get("url")?.jsonPrimitive?.contentOrNull }.lastOrNull()
    }

    private fun nextContinuationToken(root: JsonObject): String? {
        val endpoints = root["onResponseReceivedEndpoints"] as? JsonArray ?: return null
        for (endpoint in endpoints) {
            val obj = endpoint as? JsonObject ?: continue
            val action = (obj["reloadContinuationItemsCommand"] as? JsonObject)
                ?: (obj["appendContinuationItemsAction"] as? JsonObject)
                ?: continue
            val items = action["continuationItems"] as? JsonArray ?: continue
            for (item in items) {
                val renderer = (item as? JsonObject)?.get("continuationItemRenderer") as? JsonObject
                    ?: continue
                val command = ((renderer["continuationEndpoint"] as? JsonObject)
                    ?.get("continuationCommand") as? JsonObject)
                    ?: continue
                val token = command["token"]?.jsonPrimitive?.contentOrNull
                if (!token.isNullOrBlank()) return token
            }
        }
        return null
    }

    private fun findFirst(root: JsonElement, predicate: (JsonObject) -> Boolean): JsonObject? {
        when (root) {
            is JsonObject -> {
                if (predicate(root)) return root
                for (value in root.values) findFirst(value, predicate)?.let { return it }
            }
            is JsonArray -> {
                for (value in root) findFirst(value, predicate)?.let { return it }
            }
            else -> Unit
        }
        return null
    }
}
