package com.music.bitchord.desktop

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopSoundCloudTest {

    @Test
    fun trackIdParsesPrefixedAndBareIds() {
        assertEquals(771853039L, DesktopSoundCloud.trackId("soundcloud:771853039"))
        assertEquals(42L, DesktopSoundCloud.trackId("42"))
        assertNull(DesktopSoundCloud.trackId("soundcloud:not-a-number"))
        assertNull(DesktopSoundCloud.trackId("soundcloud:0"))
        assertNull(DesktopSoundCloud.trackId("youtube:abc"))
        assertNull(DesktopSoundCloud.trackId(""))
    }

    @Test
    fun qualityRankPrefersHqThenSqThenLq() {
        assertTrue(DesktopSoundCloud.qualityRank("hq") > DesktopSoundCloud.qualityRank("sq"))
        assertTrue(DesktopSoundCloud.qualityRank("sq") > DesktopSoundCloud.qualityRank("lq"))
        assertTrue(DesktopSoundCloud.qualityRank("lq") > DesktopSoundCloud.qualityRank("unknown"))
    }

    @Test
    fun durationFormatsMinutesAndHours() {
        assertEquals("3:08", DesktopSoundCloud.formatDuration(188_029L))
        assertEquals("0:00", DesktopSoundCloud.formatDuration(-5L))
        assertEquals("1:02:03", DesktopSoundCloud.formatDuration(3_723_000L))
    }

    @Test
    fun parseTrackInfoMapsRealApiShape() {
        val body = """
            {"id":771853039,"title":"Lain's Theme","duration":188046,"full_duration":188029,
             "artwork_url":"https://i1.sndcdn.com/artworks-Ts3WWrPIWIGQ8rlg-ojVdZA-large.jpg",
             "permalink_url":"https://soundcloud.com/user083058483848/lains-theme",
             "description":"  A track about Lain  ","genre":"Electronic",
             "playback_count":62294,"likes_count":1139,"comment_count":18,
             "created_at":"2020-03-06T18:18:15Z","streamable":true,"policy":"ALLOW",
             "user":{"id":1,"username":"user083058483848","permalink_url":"https://soundcloud.com/user083058483848",
                     "avatar_url":"https://i1.sndcdn.com/avatars-1-large.jpg"},
             "track_authorization":"auth-token",
             "media":{"transcodings":[
               {"url":"https://api-v2.soundcloud.com/media/1/hls","quality":"hq","format":{"protocol":"hls","mime_type":"audio/mp4"}},
               {"url":"https://api-v2.soundcloud.com/media/2/hls","quality":"sq","format":{"protocol":"hls","mime_type":"audio/mp4"}}
             ]}}
        """.trimIndent()
        val info = DesktopSoundCloud.parseTrackInfo(body)
        assertNotNull(info)
        assertEquals(771853039L, info.id)
        assertEquals("Lain's Theme", info.title)
        assertEquals("user083058483848", info.artist)
        assertEquals("https://i1.sndcdn.com/artworks-Ts3WWrPIWIGQ8rlg-ojVdZA-t500x500.jpg", info.artworkUrl)
        assertEquals("https://soundcloud.com/user083058483848/lains-theme", info.permalinkUrl)
        assertEquals("A track about Lain", info.description)
        assertEquals("Electronic", info.genre)
        assertEquals(62294L, info.playbackCount)
        assertEquals(1139L, info.likesCount)
        assertEquals(18L, info.commentCount)
        assertEquals(188029L, info.durationMs)
    }

    @Test
    fun parseSongsMapsPlayableTracksWithPrefixAndArtwork() {
        val body = """
            {"collection":[
              {"id":10,"title":"First","duration":120000,"full_duration":120000,
               "artwork_url":null,"genre":"","user":{"username":"Alice","avatar_url":"http://i1.sndcdn.com/a-large.jpg"}},
              {"id":0,"title":"Broken"},
              {"id":11,"title":"","duration":1000}
            ]}
        """.trimIndent()
        val songs = DesktopSoundCloud.parseSongs(body)
        assertEquals(1, songs.size)
        val song = songs.single()
        assertEquals("soundcloud:10", song.videoId)
        assertEquals("First", song.title)
        assertEquals("Alice", song.artist)
        assertEquals("2:00", song.durationText)
        assertEquals("https://i1.sndcdn.com/a-t500x500.jpg", song.thumbnailUrl)
        assertEquals("HIGH", song.sourceQuality)
    }

    @Test
    fun parseCommentsMapsRealShapeAndSkipsBlankBodies() {
        val body = """
            {"collection":[
              {"id":2566160456,"body":"  I think it describes her a lot  ","created_at":"2026-07-12T19:24:55Z",
               "timestamp":111705,
               "user":{"id":1658830478,"username":"A.K",
                       "avatar_url":"http://i1.sndcdn.com/avatars-1-large.jpg",
                       "permalink_url":"https://soundcloud.com/arii-p-2672725"}},
              {"id":2,"body":"   ","timestamp":5},
              {"id":3,"body":"Anonymous comment","timestamp":-10}
            ]}
        """.trimIndent()
        val comments = DesktopSoundCloud.parseComments(body)
        assertEquals(2, comments.size)
        val first = comments[0]
        assertEquals("I think it describes her a lot", first.body)
        assertEquals("A.K", first.author)
        assertEquals(111705L, first.timestampMs)
        assertEquals("https://i1.sndcdn.com/avatars-1-t300x300.jpg", first.avatarUrl)
        assertEquals("https://soundcloud.com/arii-p-2672725", first.userUrl)
        val second = comments[1]
        assertEquals("SoundCloud listener", second.author)
        assertEquals(0L, second.timestampMs)
    }

    @Test
    fun parseFunctionsSurviveBrokenJson() {
        assertNull(DesktopSoundCloud.parseTrackInfo("{"))
        assertTrue(DesktopSoundCloud.parseComments("nope").isEmpty())
        assertTrue(DesktopSoundCloud.parseSongs("nope").isEmpty())
    }
}
