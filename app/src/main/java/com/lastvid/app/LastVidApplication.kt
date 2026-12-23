package com.lastvid.app

import android.app.Application
import com.lastvid.app.data.ConfigRepository
import com.lastvid.app.network.VideoUploader
import com.lastvid.app.network.WebhookDispatcher
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

class LastVidApplication : Application() {
    lateinit var configRepository: ConfigRepository
        private set
    lateinit var okHttpClient: OkHttpClient
        private set
    lateinit var videoUploader: VideoUploader
        private set
    lateinit var webhookDispatcher: WebhookDispatcher
        private set

    override fun onCreate() {
        super.onCreate()
        configRepository = ConfigRepository(this)
        okHttpClient = OkHttpClient.Builder()
            .connectTimeout(30, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.MINUTES)
            .writeTimeout(0, TimeUnit.SECONDS)
            .build()
        videoUploader = VideoUploader(okHttpClient)
        webhookDispatcher = WebhookDispatcher(okHttpClient)
        cleanupOldRecordings()
    }

    private fun cleanupOldRecordings() {
        val dir = File(cacheDir, RECORDINGS_DIR)
        if (!dir.exists()) return
        val cutoffMs = System.currentTimeMillis() - STALE_AGE_MS
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.lastModified() < cutoffMs) {
                runCatching { file.delete() }
            }
        }
    }

    companion object {
        const val RECORDINGS_DIR = "recordings"
        private const val STALE_AGE_MS = 24L * 60L * 60L * 1000L
    }
}
