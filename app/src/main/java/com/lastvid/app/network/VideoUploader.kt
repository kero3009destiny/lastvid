package com.lastvid.app.network

import com.lastvid.app.model.ServerProtocol
import com.lastvid.app.model.UploadServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException

class VideoUploader(
    private val client: OkHttpClient
) {
    private val videoMediaType = "video/mp4".toMediaType()
    private val json = Json { ignoreUnknownKeys = true }

    suspend fun upload(
        file: File,
        server: UploadServer,
        onProgress: (Float) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(file.exists() && file.length() > 0L) { "Recorded file is missing or empty" }

            val progressBody = ProgressRequestBody(file, videoMediaType) { written, total ->
                val ratio = if (total > 0L) (written.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                onProgress(ratio)
            }

            val multipartBuilder = MultipartBody.Builder().setType(MultipartBody.FORM)
            when (server.protocol) {
                ServerProtocol.UGUU_POMF -> {
                    multipartBuilder.addFormDataPart("files[]", file.name, progressBody)
                }

                ServerProtocol.TEMP_SH -> {
                    multipartBuilder.addFormDataPart("file", file.name, progressBody)
                }

                ServerProtocol.CATBOX -> {
                    multipartBuilder.addFormDataPart("reqtype", "fileupload")
                    if (server.userHash.isNotBlank()) {
                        multipartBuilder.addFormDataPart("userhash", server.userHash.trim())
                    }
                    multipartBuilder.addFormDataPart("fileToUpload", file.name, progressBody)
                }
            }

            val request = Request.Builder()
                .url(server.uploadUrl.trim())
                .header("User-Agent", USER_AGENT)
                .post(multipartBuilder.build())
                .build()

            client.newCall(request).execute().use { response ->
                val bodyString = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val snippet = bodyString.trim().take(200)
                    val detail = if (snippet.isNotEmpty()) ": $snippet" else ""
                    throw IOException("HTTP ${response.code} ${response.message}$detail")
                }
                parseUploadUrl(bodyString, server)
            }
        }
    }

    internal fun parseUploadUrl(responseBody: String, server: UploadServer): String {
        val trimmed = responseBody.trim()
        if (trimmed.isEmpty()) {
            throw IOException("Server returned an empty response")
        }

        return when (server.protocol) {
            ServerProtocol.TEMP_SH, ServerProtocol.CATBOX -> {
                if (isHttpUrl(trimmed) && !trimmed.contains('\n')) {
                    trimmed
                } else {
                    throw IOException("Unexpected response: ${trimmed.take(200)}")
                }
            }

            ServerProtocol.UGUU_POMF -> {
                if (isHttpUrl(trimmed) && !trimmed.contains('\n')) {
                    return trimmed
                }
                val root = try {
                    json.parseToJsonElement(trimmed).jsonObject
                } catch (e: Exception) {
                    throw IOException("Invalid JSON response: ${trimmed.take(200)}", e)
                }

                val success = root["success"]?.jsonPrimitive?.booleanOrNull
                if (success == false) {
                    val desc = root["description"]?.jsonPrimitive?.content
                        ?: root["error"]?.jsonPrimitive?.content
                        ?: "Upload rejected by server"
                    throw IOException(desc)
                }

                val candidate = root["files"]?.jsonArray
                    ?.firstOrNull()?.jsonObject
                    ?.get("url")?.jsonPrimitive?.content
                    ?: root["url"]?.jsonPrimitive?.content
                    ?: root["data"]?.jsonObject?.get("url")?.jsonPrimitive?.content
                    ?: throw IOException("Response JSON missing upload URL: ${trimmed.take(200)}")

                resolveUrl(candidate.trim(), server.uploadUrl)
            }
        }
    }

    private fun resolveUrl(rawUrl: String, uploadEndpoint: String): String {
        if (isHttpUrl(rawUrl)) return rawUrl
        val base = uploadEndpoint.toHttpUrlOrNull() ?: return rawUrl
        return base.resolve(rawUrl)?.toString() ?: rawUrl
    }

    private fun isHttpUrl(value: String): Boolean {
        return value.startsWith("https://", ignoreCase = true) ||
            value.startsWith("http://", ignoreCase = true)
    }

    private companion object {
        const val USER_AGENT = "LastVid-Android/1.0"
    }
}
