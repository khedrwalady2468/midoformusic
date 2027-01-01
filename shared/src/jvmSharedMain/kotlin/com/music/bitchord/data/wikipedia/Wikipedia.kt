package com.music.bitchord.data.wikipedia

import com.music.bitchord.data.Http
import com.music.bitchord.data.model.Song
import java.net.URLEncoder
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Request

// ---- Public article DTO -----------------------------------------------------

data class WikiArticle(
    val title: String,
    val description: String,
    val extract: String,
    val thumbnailUrl: String?,
    val url: String,
    val language: String,
)

// ---- Engine ------------------------------------------------------------------

/**
 * Wikipedia's public Action and REST APIs, used to show a short song or artist card in the
 * details panel. Only articles with a matching title and a standard (non-disambiguation)
 * summary are returned, so the card never guesses the wrong work.
 */
object Wikipedia {
    private const val USER_AGENT = "MedoForMusic/1.0"
    private const val CACHE_SIZE = 64
    private const val CACHE_TTL_MS = 6 * 60 * 60 * 1000L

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

    private val searchCache = object : LinkedHashMap<String, CacheEntry<List<String>>>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry<List<String>>>) =
            size > CACHE_SIZE
    }
    private val articleCache = object : LinkedHashMap<String, CacheEntry<WikiArticle?>>(CACHE_SIZE, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CacheEntry<WikiArticle?>>) =
            size > CACHE_SIZE
    }

    fun clearCache() {
        synchronized(searchCache) { searchCache.clear() }
        synchronized(articleCache) { articleCache.clear() }
    }

    private fun encode(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    private fun httpGet(url: String): String? {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        Http.client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            return response.body?.string()
        }
    }

    private fun searchUrl(query: String, language: String, limit: Int): String =
        "https://$language.wikipedia.org/w/api.php?action=query&list=search" +
            "&srsearch=${encode(query)}&srlimit=$limit&format=json&origin=*"

    private fun summaryUrl(title: String, language: String): String =
        "https://$language.wikipedia.org/api/rest_v1/page/summary/${encode(title.replace(' ', '_'))}"

    // ---- pure helpers (tests, Android) ---------------------------------------

    fun normalizedTitle(value: String): String =
        value.substringBefore(" (")
            .lowercase(Locale.ROOT)
            .replace("'", "")
            .replace("\u2019", "")
            .map { if (it.isLetterOrDigit()) it else ' ' }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()

    /**
     * Picks the first search result whose base title is exactly [wantedTitle]. A song called
     * "Hello" can therefore match "Hello (Adele song)" but never "Hello, Dolly!" or a list page.
     */
    fun pickMatchingTitle(wantedTitle: String, candidates: List<String>): String? {
        val wanted = normalizedTitle(wantedTitle)
        if (wanted.isEmpty()) return null
        return candidates.firstOrNull { title ->
            val lower = title.lowercase(Locale.ROOT)
            if ("disambiguation" in lower || lower.startsWith("list of")) return@firstOrNull false
            normalizedTitle(title) == wanted
        }
    }

    fun parseSearchTitles(body: String): List<String> = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        root["query"]?.jsonObject?.get("search")?.jsonArray?.mapNotNull { element ->
            (element as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull
        }.orEmpty()
    }.getOrDefault(emptyList())

    fun parseSummary(body: String, language: String = "en"): WikiArticle? = runCatching {
        val root = json.parseToJsonElement(body).jsonObject
        val type = root.string("type")
        val title = root.string("title")?.takeIf(String::isNotBlank) ?: return null
        if (type != null && type != "standard") return null
        if ("disambiguation" in title.lowercase(Locale.ROOT)) return null
        val description = root.string("description").orEmpty()
        val extract = root.string("extract").orEmpty()
        if (description.isBlank() && extract.isBlank()) return null
        val thumbnail = (root["thumbnail"] as? JsonObject)?.string("source")
        val url = ((root["content_urls"] as? JsonObject)?.get("desktop") as? JsonObject)?.string("page")
            ?: "https://$language.wikipedia.org/wiki/${encode(title.replace(' ', '_'))}"
        WikiArticle(
            title = title,
            description = description,
            extract = extract,
            thumbnailUrl = thumbnail,
            url = url,
            language = language,
        )
    }.getOrNull()

    private fun JsonObject.string(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotBlank)

    // ---- network-backed searches ----------------------------------------------

    private suspend fun search(query: String, language: String = "en", limit: Int = 5): List<String> =
        withContext(Dispatchers.IO) {
            val key = "$language:${limit}:${query.trim().lowercase(Locale.ROOT)}"
            synchronized(searchCache) { searchCache[key] }?.takeIf { it.fresh() }?.let { return@withContext it.value }
            val body = httpGet(searchUrl(query, language, limit)) ?: return@withContext emptyList()
            val titles = parseSearchTitles(body)
            synchronized(searchCache) { searchCache[key] = CacheEntry(titles) }
            titles
        }

    suspend fun summary(title: String, language: String = "en"): WikiArticle? =
        withContext(Dispatchers.IO) {
            val key = "$language:${title.trim().lowercase(Locale.ROOT)}"
            synchronized(articleCache) { articleCache[key] }?.takeIf { it.fresh() }?.let { return@withContext it.value }
            val body = httpGet(summaryUrl(title, language)) ?: return@withContext null
            val article = parseSummary(body, language)
            synchronized(articleCache) { articleCache[key] = CacheEntry(article) }
            article
        }

    suspend fun songArticle(song: Song, language: String = "en"): WikiArticle? {
        if (song.title.isBlank()) return null
        val artist = song.artist.takeIf { it.isNotBlank() && !it.isUnknownArtistName() }
        val queries = buildList {
            add(listOfNotNull(song.title.trim(), artist, "song").joinToString(" "))
            add("${song.title.trim()} song")
        }
        for (query in queries.distinct()) {
            val titles = search(query, language)
            val match = pickMatchingTitle(song.title, titles) ?: continue
            val article = summary(match, language) ?: continue
            if (normalizedTitle(article.title) == normalizedTitle(song.title)) return article
        }
        return null
    }

    suspend fun artistArticle(artistName: String, language: String = "en"): WikiArticle? {
        val name = artistName.trim()
        if (name.isBlank() || name.isUnknownArtistName()) return null
        val queries = listOf("$name singer", "$name band", name)
        for (query in queries.distinct()) {
            val titles = search(query, language)
            val match = pickMatchingTitle(name, titles) ?: continue
            val article = summary(match, language) ?: continue
            if (normalizedTitle(article.title) == normalizedTitle(name)) return article
        }
        return null
    }

    private fun String.isUnknownArtistName(): Boolean = when (trim().lowercase(Locale.ROOT)) {
        "unknown", "unknown artist", "unknown artist(s)", "soundcloud", "various artists" -> true
        else -> false
    }
}
