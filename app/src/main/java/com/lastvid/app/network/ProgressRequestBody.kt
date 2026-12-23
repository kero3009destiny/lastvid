package com.lastvid.app.network

import okhttp3.MediaType
import okhttp3.RequestBody
import okio.BufferedSink
import okio.source
import java.io.File

class ProgressRequestBody(
    private val file: File,
    private val contentType: MediaType?,
    private val onProgress: (bytesWritten: Long, totalBytes: Long) -> Unit
) : RequestBody() {

    override fun contentType(): MediaType? = contentType

    override fun contentLength(): Long = file.length()

    override fun writeTo(sink: BufferedSink) {
        val totalBytes = contentLength()
        if (totalBytes <= 0L) {
            onProgress(0L, 0L)
            return
        }

        var bytesWritten = 0L
        var lastReportedPercent = -1
        var lastReportedTimeMs = 0L

        file.source().use { source ->
            val buffer = okio.Buffer()
            while (true) {
                val read = source.read(buffer, CHUNK_SIZE_BYTES)
                if (read == -1L) break
                sink.write(buffer, read)
                bytesWritten += read

                val now = System.currentTimeMillis()
                val percent = ((bytesWritten * 100L) / totalBytes).toInt()
                if (percent != lastReportedPercent && (now - lastReportedTimeMs >= MIN_REPORT_INTERVAL_MS || bytesWritten == totalBytes)) {
                    lastReportedPercent = percent
                    lastReportedTimeMs = now
                    onProgress(bytesWritten, totalBytes)
                }
            }
        }

        if (lastReportedPercent < 100) {
            onProgress(totalBytes, totalBytes)
        }
    }

    private companion object {
        const val CHUNK_SIZE_BYTES = 32L * 1024L
        const val MIN_REPORT_INTERVAL_MS = 100L
    }
}
