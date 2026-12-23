package com.lastvid.app.ui

import android.annotation.SuppressLint
import android.app.Activity
import android.util.Range
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.VideoCapture
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.lastvid.app.LastVidApplication
import com.lastvid.app.domain.BitrateCalculator
import com.lastvid.app.model.RecordedVideoInfo
import com.lastvid.app.model.SessionParams
import com.lastvid.app.model.VideoResolution
import com.lastvid.app.recorder.StrictBitrateVideoRecorder
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@SuppressLint("MissingPermission")
@Composable
fun RecordingScreen(
    params: SessionParams,
    targetBitrateBps: Long,
    onRecordingCompleted: (RecordedVideoInfo) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val activity = context as? Activity
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var activeRecorder by remember { mutableStateOf<StrictBitrateVideoRecorder?>(null) }
    var isRecording by remember { mutableStateOf(false) }
    var isFinalizing by remember { mutableStateOf(false) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    var recordedBytes by remember { mutableLongStateOf(0L) }
    var actualBitrateBps by remember { mutableLongStateOf(0L) }
    var encoderModeLabel by remember { mutableStateOf<String?>(null) }
    var noticeText by remember { mutableStateOf<String?>(null) }
    var errorText by remember { mutableStateOf<String?>(null) }

    val previewView = remember { PreviewView(context) }
    val durationLimitMillis = (params.durationMinutes * 60_000.0).toLong().coerceAtLeast(1_000L)
    val durationLimitSeconds = (durationLimitMillis / 1000L).coerceAtLeast(1L)

    fun bindPreviewOnly(provider: ProcessCameraProvider) {
        val preview = Preview.Builder().build().also {
            it.setSurfaceProvider(previewView.surfaceProvider)
        }
        val selector = CameraSelector.Builder()
            .requireLensFacing(lensFacing)
            .build()
        try {
            provider.unbindAll()
            provider.bindToLifecycle(lifecycleOwner, selector, preview)
        } catch (e: Exception) {
            errorText = e.message ?: "Failed to bind camera preview"
        }
    }

    // Keep screen on while recording
    DisposableEffect(isRecording) {
        if (isRecording) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // Cleanup active recording if leaving screen unexpectedly
    DisposableEffect(Unit) {
        onDispose {
            activeRecorder?.abort()
            activeRecorder = null
        }
    }

    // Obtain ProcessCameraProvider once
    LaunchedEffect(context) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            cameraProvider = providerFuture.get()
        }, mainExecutor)
    }

    // Bind preview-only when idle or when flipping lens
    LaunchedEffect(cameraProvider, lensFacing) {
        val provider = cameraProvider ?: return@LaunchedEffect
        if (!isRecording && !isFinalizing) {
            bindPreviewOnly(provider)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { previewView },
            modifier = Modifier.fillMaxSize()
        )

        // Top HUD
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(top = 40.dp, bottom = 14.dp, start = 16.dp, end = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFFF3B30))
                    )
                }
                Text(
                    text = "${BitrateCalculator.formatDuration(elapsedSeconds)} / ${BitrateCalculator.formatDuration(durationLimitSeconds)}",
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudPill("${params.resolution.label} • ${params.fps} FPS")
                val modePrefix = encoderModeLabel?.let { "$it " }.orEmpty()
                if (actualBitrateBps > 0L) {
                    val overTarget = actualBitrateBps > (targetBitrateBps * 1.25).toLong()
                    HudPill(
                        text = "$modePrefix${BitrateCalculator.formatBitrate(actualBitrateBps)} / ${BitrateCalculator.formatBitrate(targetBitrateBps)}",
                        containerColor = if (overTarget) {
                            Color(0xFFFFB300).copy(alpha = 0.35f)
                        } else {
                            Color.White.copy(alpha = 0.16f)
                        },
                        textColor = if (overTarget) Color(0xFFFFE082) else Color.White
                    )
                } else {
                    HudPill("$modePrefix${BitrateCalculator.formatBitrate(targetBitrateBps)}")
                }
                HudPill(if (params.muted) "Muted" else "Audio")
                if (recordedBytes > 0L) {
                    HudPill(BitrateCalculator.formatSize(recordedBytes))
                }
            }
            if (isFinalizing) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Finalizing video...",
                    color = Color.White,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (noticeText != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = noticeText!!,
                    color = Color(0xFFFFD54F),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (errorText != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = errorText!!,
                    color = Color(0xFFFF6B6B),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }

        // Bottom HUD
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(vertical = 28.dp, horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(
                onClick = onBack,
                enabled = !isRecording && !isFinalizing,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = if (isRecording || isFinalizing) Color.Gray else Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }

            // Record / Stop button
            Box(
                modifier = Modifier
                    .size(82.dp)
                    .clip(CircleShape)
                    .border(4.dp, if (isFinalizing) Color.Gray else Color.White, CircleShape)
                    .clickable(enabled = cameraProvider != null && !isFinalizing) {
                        val current = activeRecorder
                        if (current != null && isRecording) {
                            isFinalizing = true
                            current.stop()
                        } else {
                            val provider = cameraProvider ?: return@clickable
                            val recordingsDir = File(context.cacheDir, LastVidApplication.RECORDINGS_DIR)
                            recordingsDir.mkdirs()
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                            val outputFile = File(recordingsDir, "lastvid_$stamp.mp4")

                            val quality = params.resolution.toCameraQuality()
                            val qualitySelector = QualitySelector.from(
                                quality,
                                FallbackStrategy.lowerQualityOrHigherThan(quality)
                            )
                            val clampedTarget = targetBitrateBps
                                .coerceIn(32_000L, Int.MAX_VALUE.toLong())
                                .toInt()

                            elapsedSeconds = 0L
                            recordedBytes = 0L
                            actualBitrateBps = 0L
                            encoderModeLabel = null
                            noticeText = null
                            errorText = null
                            isFinalizing = true

                            val recorder = StrictBitrateVideoRecorder(
                                outputFile = outputFile,
                                qualitySelector = qualitySelector,
                                resolutionLabel = params.resolution.label,
                                targetBitrateBps = clampedTarget,
                                fps = params.fps,
                                muted = params.muted,
                                durationLimitMillis = durationLimitMillis,
                                callbackExecutor = mainExecutor,
                                callbacks = object : StrictBitrateVideoRecorder.Callbacks {
                                    override fun onStarted(
                                        modeLabel: String,
                                        configuredBitrateBps: Int,
                                        width: Int,
                                        height: Int
                                    ) {
                                        encoderModeLabel = modeLabel
                                        isRecording = true
                                        isFinalizing = false
                                        if (configuredBitrateBps != clampedTarget) {
                                            noticeText = "Encoder clamped bitrate to ${BitrateCalculator.formatBitrate(configuredBitrateBps.toLong())}"
                                        }
                                    }

                                    override fun onProgress(
                                        elapsedSec: Long,
                                        bytesWritten: Long,
                                        measuredBitrateBps: Long
                                    ) {
                                        elapsedSeconds = elapsedSec
                                        recordedBytes = bytesWritten
                                        actualBitrateBps = measuredBitrateBps
                                    }

                                    override fun onFinalized(video: RecordedVideoInfo) {
                                        isRecording = false
                                        isFinalizing = false
                                        activeRecorder = null
                                        bindPreviewOnly(provider)
                                        onRecordingCompleted(video)
                                    }

                                    override fun onError(message: String) {
                                        isRecording = false
                                        isFinalizing = false
                                        activeRecorder = null
                                        bindPreviewOnly(provider)
                                        errorText = message
                                    }
                                }
                            )

                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            val selector = CameraSelector.Builder()
                                .requireLensFacing(lensFacing)
                                .build()
                            val captureWithFps = VideoCapture.Builder(recorder)
                                .setTargetFrameRate(Range(params.fps, params.fps))
                                .build()

                            activeRecorder = recorder
                            try {
                                provider.unbindAll()
                                provider.bindToLifecycle(lifecycleOwner, selector, preview, captureWithFps)
                            } catch (_: IllegalArgumentException) {
                                val fallbackCapture = VideoCapture.Builder(recorder).build()
                                try {
                                    provider.unbindAll()
                                    provider.bindToLifecycle(lifecycleOwner, selector, preview, fallbackCapture)
                                    noticeText = "${params.fps} FPS not supported on this lens; using device default FPS."
                                } catch (e: Exception) {
                                    recorder.abort()
                                    activeRecorder = null
                                    isRecording = false
                                    isFinalizing = false
                                    bindPreviewOnly(provider)
                                    errorText = e.message ?: "Failed to bind camera for recording"
                                }
                            } catch (e: Exception) {
                                recorder.abort()
                                activeRecorder = null
                                isRecording = false
                                isFinalizing = false
                                bindPreviewOnly(provider)
                                errorText = e.message ?: "Failed to bind camera for recording"
                            }
                        }
                    },
                contentAlignment = Alignment.Center
            ) {
                if (isRecording) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(Color(0xFFFF3B30))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(62.dp)
                            .clip(CircleShape)
                            .background(if (isFinalizing) Color.Gray else Color(0xFFFF3B30))
                    )
                }
            }

            IconButton(
                onClick = {
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                },
                enabled = !isRecording && !isFinalizing,
                modifier = Modifier.size(52.dp)
            ) {
                Icon(
                    Icons.Default.Cameraswitch,
                    contentDescription = "Flip camera",
                    tint = if (isRecording || isFinalizing) Color.Gray else Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }
}

@Composable
private fun HudPill(
    text: String,
    containerColor: Color = Color.White.copy(alpha = 0.16f),
    textColor: Color = Color.White
) {
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(12.dp)
    ) {
        Text(
            text = text,
            color = textColor,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

private fun VideoResolution.toCameraQuality(): Quality = when (this) {
    VideoResolution.SD_480P -> Quality.SD
    VideoResolution.HD_720P -> Quality.HD
    VideoResolution.FHD_1080P -> Quality.FHD
    VideoResolution.UHD_4K -> Quality.UHD
}
