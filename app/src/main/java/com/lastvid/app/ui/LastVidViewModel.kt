package com.lastvid.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.lastvid.app.data.ConfigRepository
import com.lastvid.app.domain.BitrateCalculator
import com.lastvid.app.domain.WebhookDetector
import com.lastvid.app.model.AppConfig
import com.lastvid.app.model.BitrateRecommendation
import com.lastvid.app.model.DefaultServers
import com.lastvid.app.model.RecordedVideoInfo
import com.lastvid.app.model.ServerProtocol
import com.lastvid.app.model.SessionParams
import com.lastvid.app.model.UploadItemState
import com.lastvid.app.model.UploadServer
import com.lastvid.app.model.UploadStatus
import com.lastvid.app.model.VideoResolution
import com.lastvid.app.model.WebhookConfig
import com.lastvid.app.model.WebhookItemState
import com.lastvid.app.model.WebhookStatus
import com.lastvid.app.network.VideoUploader
import com.lastvid.app.network.WebhookDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

sealed interface AppScreen {
    data object Loading : AppScreen
    data class Config(val isInitial: Boolean) : AppScreen
    data object SessionSetup : AppScreen
    data object Recording : AppScreen
    data object UploadStatus : AppScreen
}

sealed interface WebhookTestResult {
    data object Testing : WebhookTestResult
    data class Success(val httpCode: Int) : WebhookTestResult
    data class Error(val message: String) : WebhookTestResult
}

class LastVidViewModel(
    private val configRepository: ConfigRepository,
    private val videoUploader: VideoUploader,
    private val webhookDispatcher: WebhookDispatcher
) : ViewModel() {

    private val _screen = MutableStateFlow<AppScreen>(AppScreen.Loading)
    val screen: StateFlow<AppScreen> = _screen.asStateFlow()

    private val _appConfig = MutableStateFlow(AppConfig())
    val appConfig: StateFlow<AppConfig> = _appConfig.asStateFlow()

    private val _sessionParams = MutableStateFlow(SessionParams())
    val sessionParams: StateFlow<SessionParams> = _sessionParams.asStateFlow()

    val bitrateRecommendation: StateFlow<BitrateRecommendation> = combine(
        _sessionParams,
        _appConfig
    ) { params, config ->
        BitrateCalculator.calculate(
            durationMinutes = params.durationMinutes,
            muted = params.muted,
            resolution = params.resolution,
            fps = params.fps,
            enabledServers = config.servers.filter { it.enabled },
            overrideVideoBps = params.customVideoBitrateBps
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BitrateCalculator.calculate(
            durationMinutes = SessionParams().durationMinutes,
            muted = SessionParams().muted,
            resolution = SessionParams().resolution,
            fps = SessionParams().fps,
            enabledServers = DefaultServers.list.filter { it.enabled }
        )
    )

    private val _webhookTestResults = MutableStateFlow<Map<String, WebhookTestResult>>(emptyMap())
    val webhookTestResults: StateFlow<Map<String, WebhookTestResult>> = _webhookTestResults.asStateFlow()

    private val _activeVideo = MutableStateFlow<RecordedVideoInfo?>(null)
    val activeVideo: StateFlow<RecordedVideoInfo?> = _activeVideo.asStateFlow()

    private val _uploadStates = MutableStateFlow<List<UploadItemState>>(emptyList())
    val uploadStates: StateFlow<List<UploadItemState>> = _uploadStates.asStateFlow()

    private val _webhookStates = MutableStateFlow<List<WebhookItemState>>(emptyList())
    val webhookStates: StateFlow<List<WebhookItemState>> = _webhookStates.asStateFlow()

    private val _localFileDeleted = MutableStateFlow(false)
    val localFileDeleted: StateFlow<Boolean> = _localFileDeleted.asStateFlow()

    init {
        viewModelScope.launch {
            val loaded = configRepository.configFlow.first()
            _appConfig.value = loaded
            _screen.value = if (loaded.isConfigured) {
                AppScreen.SessionSetup
            } else {
                AppScreen.Config(isInitial = true)
            }
        }
    }

    fun openConfig() {
        _screen.value = AppScreen.Config(isInitial = false)
    }

    fun openSessionSetup() {
        _screen.value = AppScreen.SessionSetup
    }

    fun openRecording() {
        _screen.value = AppScreen.Recording
    }

    fun toggleServer(serverId: String, enabled: Boolean) {
        _appConfig.update { config ->
            config.copy(
                servers = config.servers.map { server ->
                    if (server.id == serverId) server.copy(enabled = enabled) else server
                }
            )
        }
    }

    fun addCustomServer(
        name: String,
        uploadUrl: String,
        protocol: ServerProtocol,
        maxSizeMiB: Long,
        userHash: String
    ) {
        val cleanedUrl = uploadUrl.trim()
        val cleanedName = name.trim().ifEmpty { cleanedUrl }
        val maxBytes = maxSizeMiB.coerceAtLeast(1L) * 1024L * 1024L
        val server = UploadServer(
            id = "custom_${UUID.randomUUID()}",
            name = cleanedName,
            uploadUrl = cleanedUrl,
            protocol = protocol,
            maxSizeBytes = maxBytes,
            retentionNote = "${maxSizeMiB.coerceAtLeast(1L)} MiB limit",
            enabled = true,
            userHash = userHash.trim(),
            isCustom = true
        )
        _appConfig.update { config ->
            config.copy(servers = config.servers + server)
        }
    }

    fun removeServer(serverId: String) {
        _appConfig.update { config ->
            config.copy(servers = config.servers.filterNot { it.id == serverId })
        }
    }

    fun resetDefaultServers() {
        _appConfig.update { config ->
            val customServers = config.servers.filter { it.isCustom }
            config.copy(servers = DefaultServers.list + customServers)
        }
    }

    fun toggleWebhook(webhookId: String, enabled: Boolean) {
        _appConfig.update { config ->
            config.copy(
                webhooks = config.webhooks.map { webhook ->
                    if (webhook.id == webhookId) webhook.copy(enabled = enabled) else webhook
                }
            )
        }
    }

    fun addWebhook(name: String, url: String) {
        val cleanedUrl = url.trim()
        val defaultName = if (WebhookDetector.isDiscordWebhook(cleanedUrl)) {
            "Discord Webhook"
        } else {
            "Webhook"
        }
        val webhook = WebhookConfig(
            id = "wh_${UUID.randomUUID()}",
            name = name.trim().ifEmpty { defaultName },
            url = cleanedUrl,
            enabled = true
        )
        _appConfig.update { config ->
            config.copy(webhooks = config.webhooks + webhook)
        }
    }

    fun removeWebhook(webhookId: String) {
        _appConfig.update { config ->
            config.copy(webhooks = config.webhooks.filterNot { it.id == webhookId })
        }
        _webhookTestResults.update { it - webhookId }
    }

    fun testWebhook(webhook: WebhookConfig) {
        _webhookTestResults.update { it + (webhook.id to WebhookTestResult.Testing) }
        viewModelScope.launch {
            val result = webhookDispatcher.sendTestAlert(webhook)
            _webhookTestResults.update { map ->
                val state = result.fold(
                    onSuccess = { code -> WebhookTestResult.Success(code) },
                    onFailure = { err -> WebhookTestResult.Error(err.message ?: "Request failed") }
                )
                map + (webhook.id to state)
            }
        }
    }

    fun saveConfigAndContinue() {
        val updated = _appConfig.value.copy(isConfigured = true)
        _appConfig.value = updated
        viewModelScope.launch {
            configRepository.saveConfig(updated)
            _screen.value = AppScreen.SessionSetup
        }
    }

    fun updateDurationMinutes(minutes: Double) {
        _sessionParams.update {
            it.copy(durationMinutes = minutes.coerceIn(0.1, 720.0))
        }
    }

    fun updateMuted(muted: Boolean) {
        _sessionParams.update { it.copy(muted = muted) }
    }

    fun updateResolution(resolution: VideoResolution) {
        _sessionParams.update { it.copy(resolution = resolution) }
    }

    fun updateFps(fps: Int) {
        _sessionParams.update { it.copy(fps = fps) }
    }

    fun updateCustomBitrateBps(bps: Long?) {
        _sessionParams.update {
            it.copy(customVideoBitrateBps = bps?.coerceAtLeast(BitrateCalculator.MIN_VIDEO_BPS))
        }
    }

    fun resetBitrateToRecommended() {
        _sessionParams.update { it.copy(customVideoBitrateBps = null) }
    }

    fun onRecordingCompleted(video: RecordedVideoInfo) {
        val enabledServers = _appConfig.value.servers.filter { it.enabled }
        val enabledWebhooks = _appConfig.value.webhooks.filter { it.enabled }

        _activeVideo.value = video
        _localFileDeleted.value = false
        _uploadStates.value = enabledServers.map { UploadItemState(server = it) }
        _webhookStates.value = enabledWebhooks.map {
            WebhookItemState(
                webhook = it,
                isDiscord = WebhookDetector.isDiscordWebhook(it.url)
            )
        }
        _screen.value = AppScreen.UploadStatus

        val file = File(video.filePath)
        viewModelScope.launch {
            coroutineScope {
                enabledServers.map { server ->
                    async { runUploadForServer(file, server) }
                }.awaitAll()
            }
            dispatchPendingWebhooks(video)
        }
    }

    fun retryUpload(serverId: String) {
        val video = _activeVideo.value ?: return
        val server = _uploadStates.value.firstOrNull { it.server.id == serverId }?.server ?: return
        val file = File(video.filePath)

        viewModelScope.launch {
            val succeeded = runUploadForServer(file, server)
            if (succeeded) {
                val hasUnsentWebhooks = _webhookStates.value.any {
                    it.status == WebhookStatus.WAITING || it.status == WebhookStatus.FAILED
                }
                if (hasUnsentWebhooks) {
                    dispatchPendingWebhooks(video)
                }
            }
        }
    }

    fun retryWebhook(webhookId: String) {
        val video = _activeVideo.value ?: return
        val links = succeededLinks()
        if (links.isEmpty()) return
        val state = _webhookStates.value.firstOrNull { it.webhook.id == webhookId } ?: return
        viewModelScope.launch {
            runWebhook(state.webhook, video, links)
        }
    }

    fun deleteLocalRecording() {
        val video = _activeVideo.value ?: return
        val file = File(video.filePath)
        if (file.exists()) {
            runCatching { file.delete() }
        }
        _localFileDeleted.value = !file.exists()
    }

    private suspend fun runUploadForServer(file: File, server: UploadServer): Boolean {
        updateUploadState(server.id) {
            it.copy(status = UploadStatus.UPLOADING, progress = 0f, error = null)
        }
        val result = videoUploader.upload(file, server) { progress ->
            updateUploadState(server.id) {
                if (it.status == UploadStatus.UPLOADING) it.copy(progress = progress) else it
            }
        }
        return result.fold(
            onSuccess = { url ->
                updateUploadState(server.id) {
                    it.copy(status = UploadStatus.SUCCESS, progress = 1f, url = url, error = null)
                }
                true
            },
            onFailure = { error ->
                updateUploadState(server.id) {
                    it.copy(
                        status = UploadStatus.FAILED,
                        error = error.message ?: "Upload failed"
                    )
                }
                false
            }
        )
    }

    private suspend fun dispatchPendingWebhooks(video: RecordedVideoInfo) {
        val links = succeededLinks()
        val pending = _webhookStates.value.filter {
            it.status == WebhookStatus.WAITING || it.status == WebhookStatus.FAILED
        }
        if (pending.isEmpty()) return

        if (links.isEmpty()) {
            pending.forEach { state ->
                updateWebhookState(state.webhook.id) {
                    it.copy(
                        status = WebhookStatus.FAILED,
                        error = "No uploads succeeded, so no links were sent."
                    )
                }
            }
            return
        }

        coroutineScope {
            pending.map { state ->
                async { runWebhook(state.webhook, video, links) }
            }.awaitAll()
        }
    }

    private suspend fun runWebhook(
        webhook: WebhookConfig,
        video: RecordedVideoInfo,
        links: List<Pair<String, String>>
    ) {
        updateWebhookState(webhook.id) {
            it.copy(status = WebhookStatus.SENDING, error = null)
        }
        val result = webhookDispatcher.sendUploadAlert(webhook, video, links)
        result.fold(
            onSuccess = { code ->
                updateWebhookState(webhook.id) {
                    it.copy(status = WebhookStatus.SENT, httpCode = code, error = null)
                }
            },
            onFailure = { err ->
                updateWebhookState(webhook.id) {
                    it.copy(status = WebhookStatus.FAILED, error = err.message ?: "Webhook failed")
                }
            }
        )
    }

    private fun succeededLinks(): List<Pair<String, String>> {
        return _uploadStates.value.mapNotNull { item ->
            val url = item.url
            if (item.status == UploadStatus.SUCCESS && !url.isNullOrBlank()) {
                item.server.name to url
            } else {
                null
            }
        }
    }

    private fun updateUploadState(serverId: String, transform: (UploadItemState) -> UploadItemState) {
        _uploadStates.update { list ->
            list.map { if (it.server.id == serverId) transform(it) else it }
        }
    }

    private fun updateWebhookState(webhookId: String, transform: (WebhookItemState) -> WebhookItemState) {
        _webhookStates.update { list ->
            list.map { if (it.webhook.id == webhookId) transform(it) else it }
        }
    }

    class Factory(
        private val configRepository: ConfigRepository,
        private val videoUploader: VideoUploader,
        private val webhookDispatcher: WebhookDispatcher
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return LastVidViewModel(configRepository, videoUploader, webhookDispatcher) as T
        }
    }
}
