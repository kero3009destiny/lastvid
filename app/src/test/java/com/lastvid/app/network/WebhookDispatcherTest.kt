package com.lastvid.app.network

import com.lastvid.app.model.RecordedVideoInfo
import com.lastvid.app.model.WebhookConfig
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WebhookDispatcherTest {

    private lateinit var mockServer: MockWebServer
    private lateinit var dispatcher: WebhookDispatcher

    private val sampleVideo = RecordedVideoInfo(
        filePath = "/tmp/lastvid_test.mp4",
        fileName = "lastvid_test.mp4",
        sizeBytes = 5_242_880L,
        durationSeconds = 125L,
        resolutionLabel = "1080p",
        fps = 30,
        muted = false,
        targetBitrateBps = 2_000_000L
    )

    private val sampleLinks = listOf(
        "Uguu.me" to "https://a.uguu.se/abc.mp4",
        "Anon.cat" to "https://up.anon.cat/xyz.mp4"
    )

    @Before
    fun setup() {
        mockServer = MockWebServer()
        mockServer.start()
        dispatcher = WebhookDispatcher(OkHttpClient())
    }

    @After
    fun teardown() {
        mockServer.shutdown()
    }

    @Test
    fun `generic webhook posts structured json payload`() = runTest {
        mockServer.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
        val webhook = WebhookConfig(
            id = "wh1",
            name = "My Server",
            url = mockServer.url("/hook").toString(),
            enabled = true
        )

        val result = dispatcher.sendUploadAlert(webhook, sampleVideo, sampleLinks)
        assertTrue(result.isSuccess)
        assertEquals(200, result.getOrNull())

        val request = mockServer.takeRequest()
        assertTrue(request.getHeader("Content-Type")?.contains("application/json") == true)

        val json = Json.parseToJsonElement(request.body.readUtf8()).jsonObject
        assertEquals("lastvid_uploaded", json["event"]?.jsonPrimitive?.content)
        assertEquals("lastvid_test.mp4", json["filename"]?.jsonPrimitive?.content)
        assertEquals(5_242_880L, json["sizeBytes"]?.jsonPrimitive?.long)
        assertEquals(125L, json["durationSeconds"]?.jsonPrimitive?.long)
        assertEquals("1080p", json["resolution"]?.jsonPrimitive?.content)
        assertEquals(30, json["fps"]?.jsonPrimitive?.int)
        assertEquals(false, json["muted"]?.jsonPrimitive?.boolean)
        assertEquals(2, json["urls"]?.jsonArray?.size)
        assertEquals(2, json["links"]?.jsonArray?.size)
        assertEquals("https://a.uguu.se/abc.mp4", json["links"]?.jsonArray?.get(0)?.jsonPrimitive?.content)
    }

    @Test
    fun `discord payload builder includes content and embed links`() {
        val payload = dispatcher.buildDiscordPayload(
            video = sampleVideo,
            uploadedLinks = sampleLinks,
            timestampIso = "2026-12-23T12:00:00Z"
        )

        val content = payload["content"]?.jsonPrimitive?.content.orEmpty()
        assertTrue(content.contains("2 links"))

        val embed = payload["embeds"]?.jsonArray?.firstOrNull()?.jsonObject
        assertEquals("LastVid Recording Uploaded", embed?.get("title")?.jsonPrimitive?.content)
        val description = embed?.get("description")?.jsonPrimitive?.content.orEmpty()
        assertTrue(description.contains("Uguu.me"))
        assertTrue(description.contains("https://a.uguu.se/abc.mp4"))
        assertTrue(description.contains("Anon.cat"))
        assertTrue(description.contains("https://up.anon.cat/xyz.mp4"))
        assertEquals("2026-12-23T12:00:00Z", embed?.get("timestamp")?.jsonPrimitive?.content)
    }
}
