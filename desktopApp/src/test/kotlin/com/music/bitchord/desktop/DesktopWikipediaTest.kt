package com.music.bitchord.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DesktopWikipediaTest {

    @Test
    fun titleNormalizationDropsParentheticalsAndPunctuation() {
        assertEquals("bohemian rhapsody", DesktopWikipedia.normalizedTitle("Bohemian Rhapsody (song)"))
        assertEquals("dont stop me now", DesktopWikipedia.normalizedTitle("Don't Stop Me Now"))
        assertEquals("hello", DesktopWikipedia.normalizedTitle("  Hello  "))
    }

    @Test
    fun pickMatchingTitleRejectsDisambiguationListsAndWrongSongs() {
        val candidates = listOf(
            "Hello, Dolly! (musical)",
            "Hello (Adele song)",
            "List of songs named Hello",
            "Hello (disambiguation)",
        )
        assertEquals("Hello (Adele song)", DesktopWikipedia.pickMatchingTitle("Hello", candidates))
        assertNull(DesktopWikipedia.pickMatchingTitle("Hello", candidates.take(1)))
        assertNull(DesktopWikipedia.pickMatchingTitle("Hello", listOf("Hello (disambiguation)")))
    }

    @Test
    fun parseSearchTitlesReadsActionApiShape() {
        val body = """
            {"batchcomplete":"","query":{"search":[
              {"ns":0,"title":"Bohemian Rhapsody","pageid":41953},
              {"ns":0,"title":"List of Bohemian Rhapsody cover versions","pageid":25276640}
            ]}}
        """.trimIndent()
        assertEquals(
            listOf("Bohemian Rhapsody", "List of Bohemian Rhapsody cover versions"),
            DesktopWikipedia.parseSearchTitles(body),
        )
        assertEquals(emptyList(), DesktopWikipedia.parseSearchTitles("not json"))
    }

    @Test
    fun parseSummaryReadsStandardPageAndRejectsDisambiguation() {
        val standard = """
            {"type":"standard","title":"Bohemian Rhapsody",
             "description":"1975 song by Queen",
             "extract":"Bohemian Rhapsody is a song by the British rock band Queen.",
             "thumbnail":{"source":"https://upload.wikimedia.org/example.jpg"},
             "content_urls":{"desktop":{"page":"https://en.wikipedia.org/wiki/Bohemian_Rhapsody"}}}
        """.trimIndent()
        val article = DesktopWikipedia.parseSummary(standard)
        assertNotNull(article)
        assertEquals("Bohemian Rhapsody", article.title)
        assertEquals("1975 song by Queen", article.description)
        assertEquals("https://upload.wikimedia.org/example.jpg", article.thumbnailUrl)
        assertEquals("https://en.wikipedia.org/wiki/Bohemian_Rhapsody", article.url)

        val disambiguation = """{"type":"disambiguation","title":"Hello (disambiguation)","extract":"x"}"""
        assertNull(DesktopWikipedia.parseSummary(disambiguation))

        val noTypeButDisambiguationTitle = """{"title":"Mercury (disambiguation)","extract":"x"}"""
        assertNull(DesktopWikipedia.parseSummary(noTypeButDisambiguationTitle))

        assertNull(DesktopWikipedia.parseSummary("""{"type":"standard","title":"Empty"}"""))
    }

    @Test
    fun parseSummaryFallsBackToWikiUrlWhenDesktopUrlMissing() {
        val body = """
            {"type":"standard","title":"Queen (band)","description":"British rock band",
             "extract":"Queen are a British rock band formed in London in 1970."}
        """.trimIndent()
        val article = DesktopWikipedia.parseSummary(body)
        assertNotNull(article)
        assertEquals("https://en.wikipedia.org/wiki/Queen_%28band%29", article.url)
        assertNull(article.thumbnailUrl)
    }
}
