package com.lastvid.app.network

import com.lastvid.app.domain.BitrateCalculator
import com.lastvid.app.domain.WebhookDetector
import com.lastvid.app.model.RecordedVideoInfo
import com.lastvid.app.model.WebhookConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.time.Instant

class WebhookDispatcher(
    private val client: OkHttpClient
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendUploadAlert(
        webhook: WebhookConfig,
        video: RecordedVideoInfo,
        uploadedLinks: List<Pair<String, String>>
    ): Result<Int> = withContext(Dispatchers.IO) {
        val timestampIso = Instant.now().toString()
        val payload = if (WebhookDetector.isDiscordWebhook(webhook.url)) {
            buildDiscordPayload(video, uploadedLinks, timestampIso)
        } else {
            buildGenericPayload(video, uploadedLinks, timestampIso)
        }
        postJson(webhook.url, payload.toString())
    }

    suspend fun sendTestAlert(webhook: WebhookConfig): Result<Int> = withContext(Dispatchers.IO) {
        val timestampIso = Instant.now().toString()
        val payload = if (WebhookDetector.isDiscordWebhook(webhook.url)) {
            buildJsonObject {
                put("content", "LastVid test webhook succeeded.")
                put("embeds", buildJsonArray {
                    add(buildJsonObject {
                        put("title", "LastVid Webhook Test")
                        put("description", "This Discord webhook is connected and ready for LastVid alerts.")
                        put("color", DISCORD_EMBED_COLOR)
                        put("timestamp", timestampIso)
                    })
                })
            }
        } else {
            buildJsonObject {
                put("event", "lastvid_test")
                put("message", "LastVid test webhook succeeded.")
                put("timestamp", timestampIso)
                put("urls", JsonArray(emptyList()))
                put("links", JsonArray(emptyList()))
            }
        }
        postJson(webhook.url, payload.toString())
    }

    internal fun buildDiscordPayload(
        video: RecordedVideoInfo,
        uploadedLinks: List<Pair<String, String>>,
        timestampIso: String
    ): JsonObject {
        val linksMarkdown = uploadedLinks.joinToString("\n") { (serverName, url) ->
            "• **$serverName**: $url"
        }
        val audioLabel = if (video.muted) "Muted" else "With Audio"
        val durationLabel = BitrateCalculator.formatDuration(video.durationSeconds)
        val sizeLabel = BitrateCalculator.formatSize(video.sizeBytes)

        return buildJsonObject {
            put("content", "New LastVid recording uploaded (${uploadedLinks.size} link${if (uploadedLinks.size == 1) "" else "s"}).")
            put("embeds", buildJsonArray {
                add(buildJsonObject {
                    put("title", "LastVid Recording Uploaded")
                    put("description", linksMarkdown)
                    put("color", DISCORD_EMBED_COLOR)
                    put("fields", buildJsonArray {
                        add(buildJsonObject {
                            put("name", "Size")
                            put("value", sizeLabel)
                            put("inline", true)
                        })
                        add(buildJsonObject {
                            put("name", "Duration")
                            put("value", durationLabel)
                            put("inline", true)
                        })
                        add(buildJsonObject {
                            put("name", "Video")
                            put("value", "${video.resolutionLabel} @ ${video.fps} FPS")
                            put("inline", true)
                        })
                        add(buildJsonObject {
                            put("name", "Audio")
                            put("value", audioLabel)
                            put("inline", true)
                        })
                    })
                    put("footer", buildJsonObject {
                        put("text", video.fileName)
                    })
                    put("timestamp", timestampIso)
                })
            })
        }
    }

    internal fun buildGenericPayload(
        video: RecordedVideoInfo,
        uploadedLinks: List<Pair<String, String>>,
        timestampIso: String
    ): JsonObject {
        val audioLabel = if (video.muted) "muted" else "with audio"
        val linksText = uploadedLinks.joinToString("\n") { (name, url) -> "$name: $url" }
        val message = "LastVid uploaded ${video.fileName} " +
            "(${BitrateCalculator.formatSize(video.sizeBytes)}, " +
            "${BitrateCalculator.formatDuration(video.durationSeconds)}, " +
            "${video.resolutionLabel}@${video.fps}fps, $audioLabel):\n$linksText"

        return buildJsonObject {
            put("event", "lastvid_uploaded")
            put("message", message)
            put("filename", video.fileName)
            put("sizeBytes", video.sizeBytes)
            put("durationSeconds", video.durationSeconds)
            put("resolution", video.resolutionLabel)
            put("fps", video.fps)
            put("muted", video.muted)
            put("timestamp", timestampIso)
            put("urls", buildJsonArray {
                uploadedLinks.forEach { (serverName, url) ->
                    add(buildJsonObject {
                        put("server", serverName)
                        put("url", url)
                    })
                }
            })
            put("links", buildJsonArray {
                uploadedLinks.forEach { (_, url) ->
                    add(JsonPrimitive(url))
                }
            })
        }
    }

    private fun postJson(url: String, jsonBody: String): Result<Int> {
        return runCatching {
            val request = Request.Builder()
                .url(url.trim())
                .header("User-Agent", USER_AGENT)
                .post(jsonBody.toRequestBody(jsonMediaType))
                .build()

            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val snippet = response.body?.string().orEmpty().trim().take(200)
                    val detail = if (snippet.isNotEmpty()) ": $snippet" else ""
                    throw IOException("HTTP ${response.code} ${response.message}$detail")
                }
                response.code
            }
        }
    }

    private companion object {
        const val DISCORD_EMBED_COLOR = 0x5865F2
        const val USER_AGENT = "LastVid-Android/1.0"
    }
}
