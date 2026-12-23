package com.lastvid.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class ServerProtocol(val displayName: String) {
    UGUU_POMF("Uguu / Pomf"),
    TEMP_SH("Temp.sh"),
    CATBOX("Catbox")
}

@Serializable
data class UploadServer(
    val id: String,
    val name: String,
    val uploadUrl: String,
    val protocol: ServerProtocol,
    val maxSizeBytes: Long,
    val retentionNote: String = "",
    val docsUrl: String = "",
    val enabled: Boolean,
    val userHash: String = "",
    val isCustom: Boolean = false
)

object DefaultServers {
    private const val MIB = 1024L * 1024L
    private const val GB = 1_000_000_000L
    private const val MB = 1_000_000L

    /**
     * All 6 working hosts from the user-provided list (excluding SSL-broken share.mogul.mn).
     * The 4 Uguu/Pomf instances are ticked by default.
     */
    val list: List<UploadServer> = listOf(
        UploadServer(
            id = "uguu",
            name = "Uguu.me",
            uploadUrl = "https://uguu.me/upload",
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 128L * MIB,
            retentionNote = "3 hours",
            docsUrl = "https://uguu.me/api.html",
            enabled = true
        ),
        UploadServer(
            id = "anon_cat",
            name = "Anon.cat",
            uploadUrl = "https://up.anon.cat/upload",
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 1L * GB,
            retentionNote = "1 GB max",
            docsUrl = "https://anon.cat/api",
            enabled = true
        ),
        UploadServer(
            id = "pone_rs",
            name = "Pone.rs",
            uploadUrl = "https://pone.rs/upload.php",
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 1L * GB,
            retentionNote = "1 GB max",
            docsUrl = "https://pone.rs/api",
            enabled = true
        ),
        UploadServer(
            id = "pomf_lain",
            name = "Pomf Lain",
            uploadUrl = "https://pomf.lain.la/upload.php",
            protocol = ServerProtocol.UGUU_POMF,
            maxSizeBytes = 1L * GB,
            retentionNote = "1 GB max",
            docsUrl = "https://pomf.lain.la/",
            enabled = true
        ),
        UploadServer(
            id = "temp_sh",
            name = "Temp.sh",
            uploadUrl = "https://temp.sh/upload",
            protocol = ServerProtocol.TEMP_SH,
            maxSizeBytes = 4L * GB,
            retentionNote = "3 days",
            docsUrl = "https://temp.sh/",
            enabled = false
        ),
        UploadServer(
            id = "catbox",
            name = "Catbox.moe",
            uploadUrl = "https://catbox.moe/user/api.php",
            protocol = ServerProtocol.CATBOX,
            maxSizeBytes = 200L * MB,
            retentionNote = "200 MB max",
            docsUrl = "https://catbox.moe/sharexcode.txt",
            enabled = false
        )
    )
}

@Serializable
data class WebhookConfig(
    val id: String,
    val name: String,
    val url: String,
    val enabled: Boolean = true
)

@Serializable
data class AppConfig(
    val isConfigured: Boolean = false,
    val servers: List<UploadServer> = DefaultServers.list,
    val webhooks: List<WebhookConfig> = emptyList()
)

enum class VideoResolution(
    val label: String,
    val width: Int,
    val height: Int,
    val nominalMbpsAt30Fps: Double
) {
    SD_480P("480p", 854, 480, 2.5),
    HD_720P("720p", 1280, 720, 5.0),
    FHD_1080P("1080p", 1920, 1080, 10.0),
    UHD_4K("4K", 3840, 2160, 35.0)
}

data class SessionParams(
    val durationMinutes: Double = 5.0,
    val muted: Boolean = false,
    val resolution: VideoResolution = VideoResolution.FHD_1080P,
    val fps: Int = 30,
    val customVideoBitrateBps: Long? = null
)

data class BitrateRecommendation(
    val recommendedVideoBps: Long,
    val maxFittingVideoBps: Long,
    val audioBps: Long,
    val limitingServerName: String?,
    val limitingMaxSizeBytes: Long?,
    val estimatedSizeBytes: Long,
    val isLimitedByServer: Boolean,
    val exceedsLimit: Boolean,
    val warningMessage: String?
)

data class RecordedVideoInfo(
    val filePath: String,
    val fileName: String,
    val sizeBytes: Long,
    val durationSeconds: Long,
    val resolutionLabel: String,
    val fps: Int,
    val muted: Boolean,
    val targetBitrateBps: Long
)

enum class UploadStatus {
    QUEUED,
    UPLOADING,
    SUCCESS,
    FAILED
}

data class UploadItemState(
    val server: UploadServer,
    val status: UploadStatus = UploadStatus.QUEUED,
    val progress: Float = 0f,
    val url: String? = null,
    val error: String? = null
)

enum class WebhookStatus {
    WAITING,
    SENDING,
    SENT,
    FAILED
}

data class WebhookItemState(
    val webhook: WebhookConfig,
    val isDiscord: Boolean,
    val status: WebhookStatus = WebhookStatus.WAITING,
    val httpCode: Int? = null,
    val error: String? = null
)
