package com.lastvid.app.network

import com.lastvid.app.model.ServerProtocol
import com.lastvid.app.model.UploadServer
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class VideoUploaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var mockServer: MockWebServer
    private lateinit var uploader: VideoUploader
    private lateinit var sampleFile: File

    @Before
    fun setup() {
        mockServer = MockWebServer()
        mockServer.start()
        uploader = VideoUploader(OkHttpClient())
        sampleFile = tempFolder.newFile("sample.mp4").apply {
            writeBytes(ByteArray(1024) { 0x42 })
        }
    }

    @After
    fun teardown() {
        mockServer.shutdown()
    }

    @Test
    fun `uguu pomf json response uploads with files array field and parses url`() = runTest {
        mockServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":true,"files":[{"name":"sample.mp4","url":"https://a.uguu.se/test.mp4"}]}""")
        )
        val server = UploadServer(
            id = "uguu",
            name = "Uguu",
            uploadUrl = mockServer.url("/upload").toString(),
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 128L * 1024L * 1024L,
            enabled = true
        )

        var lastProgress = 0f
        val result = uploader.upload(sampleFile, server) { lastProgress = it }

        assertTrue(result.isSuccess)
        assertEquals("https://a.uguu.se/test.mp4", result.getOrNull())
        assertEquals(1f, lastProgress, 0.01f)

        val request = mockServer.takeRequest()
        val body = request.body.readUtf8()
        assertTrue(body.contains("name=\"files[]\""))
        assertTrue(body.contains("filename=\"sample.mp4\""))
    }

    @Test
    fun `uguu pomf plaintext url response is accepted`() = runTest {
        mockServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("https://a.uguu.se/plain.mp4\n")
        )
        val server = UploadServer(
            id = "uguu",
            name = "Uguu",
            uploadUrl = mockServer.url("/upload").toString(),
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 128L * 1024L * 1024L,
            enabled = true
        )

        val result = uploader.upload(sampleFile, server) {}
        assertTrue(result.isSuccess)
        assertEquals("https://a.uguu.se/plain.mp4", result.getOrNull())
    }

    @Test
    fun `temp sh uses file field and parses plaintext url`() = runTest {
        mockServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("https://temp.sh/xyz/sample.mp4")
        )
        val server = UploadServer(
            id = "temp_sh",
            name = "Temp.sh",
            uploadUrl = mockServer.url("/upload").toString(),
            protocol = ServerProtocol.TEMP_SH,
            maxSizeBytes = 4_000_000_000L,
            enabled = true
        )

        val result = uploader.upload(sampleFile, server) {}
        assertTrue(result.isSuccess)
        assertEquals("https://temp.sh/xyz/sample.mp4", result.getOrNull())

        val body = mockServer.takeRequest().body.readUtf8()
        assertTrue(body.contains("name=\"file\""))
    }

    @Test
    fun `catbox sends reqtype fileupload and optional userhash`() = runTest {
        mockServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("https://files.catbox.moe/abc123.mp4")
        )
        val withHash = UploadServer(
            id = "catbox",
            name = "Catbox",
            uploadUrl = mockServer.url("/user/api.php").toString(),
            protocol = ServerProtocol.CATBOX,
            maxSizeBytes = 200_000_000L,
            enabled = true,
            userHash = "my_secret_hash"
        )

        val result1 = uploader.upload(sampleFile, withHash) {}
        assertTrue(result1.isSuccess)
        assertEquals("https://files.catbox.moe/abc123.mp4", result1.getOrNull())
        val body1 = mockServer.takeRequest().body.readUtf8()
        assertTrue(body1.contains("name=\"reqtype\""))
        assertTrue(body1.contains("fileupload"))
        assertTrue(body1.contains("name=\"userhash\""))
        assertTrue(body1.contains("my_secret_hash"))
        assertTrue(body1.contains("name=\"fileToUpload\""))

        mockServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("https://files.catbox.moe/def456.mp4")
        )
        val withoutHash = withHash.copy(userHash = "")
        val result2 = uploader.upload(sampleFile, withoutHash) {}
        assertTrue(result2.isSuccess)
        val body2 = mockServer.takeRequest().body.readUtf8()
        assertFalse(body2.contains("name=\"userhash\""))
    }

    @Test
    fun `http 413 and json success false return failure`() = runTest {
        val server = UploadServer(
            id = "uguu",
            name = "Uguu",
            uploadUrl = mockServer.url("/upload").toString(),
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 128L * 1024L * 1024L,
            enabled = true
        )

        mockServer.enqueue(MockResponse().setResponseCode(413).setBody("Payload Too Large"))
        val res1 = uploader.upload(sampleFile, server) {}
        assertTrue(res1.isFailure)
        assertTrue(res1.exceptionOrNull()?.message?.contains("413") == true)

        mockServer.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"success":false,"description":"File too big"}""")
        )
        val res2 = uploader.upload(sampleFile, server) {}
        assertTrue(res2.isFailure)
        assertTrue(res2.exceptionOrNull()?.message?.contains("File too big") == true)
    }
}
