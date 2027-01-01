package com.music.bitchord.desktop

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DesktopYouTubeCommentsTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false }

    private fun parse(body: String) = json.parseToJsonElement(body).jsonObject

    @Test
    fun findsCommentsSectionToken() {
        val root = parse(
            """{"contents":{"twoColumnWatchNextResults":{"results":{"results":{"contents":[{"itemSectionRenderer":{"sectionIdentifier":"comment-item-section","targetId":"comments-section","contents":[{"continuationItemRenderer":{"continuationEndpoint":{"commandMetadata":{"webCommandMetadata":{"sendPost":true,"apiUrl":"/youtubei/v1/next"}},"continuationCommand":{"token":"TOKEN_ABC","request":"CONTINUATION_REQUEST_TYPE_WATCH_NEXT"}}}}]}}]}}}}}""",
        )
        assertEquals("TOKEN_ABC", DesktopYouTubeComments.findCommentsSectionToken(root))
    }

    @Test
    fun parsesModernCommentEntityPayloads() {
        val root = parse(
            """
            {"frameworkUpdates":{"entityBatchUpdate":{"mutations":[
              {"payload":{"commentEntityPayload":{
                "key":"k1",
                "properties":{"commentId":"UgyyEqaBXOKgoi4cf7l4AaABAg","content":{"content":"Great song"},
                  "publishedTime":"7 years ago","replyLevel":0},
                "author":{"displayName":"@JetpackGamer456","channelId":"UC123","isCreator":false,
                  "isVerified":false,"avatarThumbnailUrl":"https://yt3.ggpht.com/a.jpg"},
                "toolbar":{"likeCountNotliked":"79K","replyCount":"814","likeCountLiked":"79K"}
              }}},
              {"payload":{"commentEntityPayload":{
                "key":"k2",
                "properties":{"commentId":"reply1","content":{"content":"A reply"},
                  "publishedTime":"6 years ago","replyLevel":1},
                "author":{"displayName":"@Replier"},
                "toolbar":{}
              }}}
            ]}}}
            """.trimIndent(),
        )
        val page = DesktopYouTubeComments.parsePage(root)
        assertEquals(1, page.comments.size)
        val comment = page.comments.single()
        assertEquals("UgyyEqaBXOKgoi4cf7l4AaABAg", comment.id)
        assertEquals("@JetpackGamer456", comment.author)
        assertEquals("Great song", comment.text)
        assertEquals("79K", comment.likeCount)
        assertEquals("814", comment.replyCount)
        assertEquals("7 years ago", comment.publishedTime)
        assertTrue(comment.avatarUrl?.startsWith("https://") == true)
    }

    @Test
    fun parsesLegacyCommentThreadRenderer() {
        val root = parse(
            """
            {"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"targetId":"comments-section","continuationItems":[
              {"commentThreadRenderer":{"comment":{"commentRenderer":{
                "commentId":"Ug123",
                "contentText":{"runs":[{"text":"Legacy "},{"text":"comment"}]},
                "authorText":{"simpleText":"Old Timer"},
                "authorThumbnail":{"thumbnails":[{"url":"https://example.com/t.jpg"}]},
                "publishedTimeText":{"runs":[{"text":"3 years ago"}]},
                "voteCount":{"simpleText":"12"},
                "replyCount":"4",
                "authorIsChannelOwner":true
              }},"replies":{"commentRepliesRenderer":{}}}},
              {"continuationItemRenderer":{"continuationEndpoint":{"continuationCommand":{"token":"NEXT_TOKEN","request":"CONTINUATION_REQUEST_TYPE_WATCH_NEXT"}}}}
            ]}}]}
            """.trimIndent(),
        )
        val page = DesktopYouTubeComments.parsePage(root)
        assertEquals(1, page.comments.size)
        val comment = page.comments.single()
        assertEquals("Legacy comment", comment.text)
        assertEquals("Old Timer", comment.author)
        assertEquals("12", comment.likeCount)
        assertEquals("4", comment.replyCount)
        assertTrue(comment.isCreator)
        assertEquals("NEXT_TOKEN", page.nextToken)
    }

    @Test
    fun parsesCountTextHeader() {
        val root = parse(
            """
            {"onResponseReceivedEndpoints":[{"reloadContinuationItemsCommand":{"continuationItems":[
              {"commentsHeaderRenderer":{"countText":{"runs":[{"text":"2,464,584"},{"text":" Comments"}]}}}
            ]}}]}
            """.trimIndent(),
        )
        val page = DesktopYouTubeComments.parsePage(root)
        assertEquals("2,464,584", page.countText)
        assertNull(page.nextToken)
    }

    @Test
    fun emptyOrBrokenResponseIsEmptyPage() {
        val page = DesktopYouTubeComments.parsePage(parse("""{"trackingParams":"x"}"""))
        assertTrue(page.comments.isEmpty())
        assertNull(page.nextToken)
    }
}
