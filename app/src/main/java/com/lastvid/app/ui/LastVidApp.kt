package com.lastvid.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier

@Composable
fun LastVidApp(viewModel: LastVidViewModel) {
    val screen by viewModel.screen.collectAsState()
    val appConfig by viewModel.appConfig.collectAsState()
    val sessionParams by viewModel.sessionParams.collectAsState()
    val recommendation by viewModel.bitrateRecommendation.collectAsState()
    val webhookTestResults by viewModel.webhookTestResults.collectAsState()
    val activeVideo by viewModel.activeVideo.collectAsState()
    val uploadStates by viewModel.uploadStates.collectAsState()
    val webhookStates by viewModel.webhookStates.collectAsState()
    val localFileDeleted by viewModel.localFileDeleted.collectAsState()

    when (val current = screen) {
        is AppScreen.Loading -> {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }

        is AppScreen.Config -> {
            ConfigScreen(
                config = appConfig,
                isInitial = current.isInitial,
                webhookTestResults = webhookTestResults,
                onToggleServer = viewModel::toggleServer,
                onAddCustomServer = viewModel::addCustomServer,
                onRemoveServer = viewModel::removeServer,
                onResetDefaultServers = viewModel::resetDefaultServers,
                onToggleWebhook = viewModel::toggleWebhook,
                onAddWebhook = viewModel::addWebhook,
                onRemoveWebhook = viewModel::removeWebhook,
                onTestWebhook = viewModel::testWebhook,
                onSave = viewModel::saveConfigAndContinue,
                onBack = viewModel::openSessionSetup
            )
        }

        is AppScreen.SessionSetup -> {
            SessionSetupScreen(
                config = appConfig,
                params = sessionParams,
                recommendation = recommendation,
                onDurationChange = viewModel::updateDurationMinutes,
                onMutedChange = viewModel::updateMuted,
                onResolutionChange = viewModel::updateResolution,
                onFpsChange = viewModel::updateFps,
                onCustomBitrateChange = viewModel::updateCustomBitrateBps,
                onResetBitrate = viewModel::resetBitrateToRecommended,
                onOpenConfig = viewModel::openConfig,
                onStartCamera = viewModel::openRecording
            )
        }

        is AppScreen.Recording -> {
            RecordingScreen(
                params = sessionParams,
                targetBitrateBps = sessionParams.customVideoBitrateBps ?: recommendation.recommendedVideoBps,
                onRecordingCompleted = viewModel::onRecordingCompleted,
                onBack = viewModel::openSessionSetup
            )
        }

        is AppScreen.UploadStatus -> {
            UploadStatusScreen(
                video = activeVideo,
                uploadStates = uploadStates,
                webhookStates = webhookStates,
                localFileDeleted = localFileDeleted,
                onRetryUpload = viewModel::retryUpload,
                onRetryWebhook = viewModel::retryWebhook,
                onDeleteLocalFile = viewModel::deleteLocalRecording,
                onNewRecording = viewModel::openSessionSetup
            )
        }
    }
}
