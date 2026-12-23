package com.lastvid.app.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.lastvid.app.domain.BitrateCalculator
import com.lastvid.app.domain.WebhookDetector
import com.lastvid.app.model.AppConfig
import com.lastvid.app.model.BitrateRecommendation
import com.lastvid.app.model.SessionParams
import com.lastvid.app.model.VideoResolution
import com.lastvid.app.recorder.EncoderConfigPlanner
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SessionSetupScreen(
    config: AppConfig,
    params: SessionParams,
    recommendation: BitrateRecommendation,
    onDurationChange: (Double) -> Unit,
    onMutedChange: (Boolean) -> Unit,
    onResolutionChange: (VideoResolution) -> Unit,
    onFpsChange: (Int) -> Unit,
    onCustomBitrateChange: (Long?) -> Unit,
    onResetBitrate: () -> Unit,
    onOpenConfig: () -> Unit,
    onStartCamera: () -> Unit
) {
    val context = LocalContext.current
    var permissionDeniedMessage by remember { mutableStateOf<String?>(null) }

    var durationText by remember {
        mutableStateOf(formatMinutes(params.durationMinutes))
    }

    var bitrateKbpsText by remember {
        val activeBps = params.customVideoBitrateBps ?: recommendation.recommendedVideoBps
        mutableStateOf((activeBps / 1000L).toString())
    }

    LaunchedEffect(recommendation.recommendedVideoBps, params.customVideoBitrateBps) {
        if (params.customVideoBitrateBps == null) {
            bitrateKbpsText = (recommendation.recommendedVideoBps / 1000L).toString()
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val cameraGranted = results[Manifest.permission.CAMERA] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        val audioGranted = params.muted ||
            results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        if (cameraGranted && audioGranted) {
            permissionDeniedMessage = null
            onStartCamera()
        } else {
            permissionDeniedMessage = if (!cameraGranted) {
                "Camera permission is required to record video."
            } else {
                "Microphone permission is required for unmuted recording."
            }
        }
    }

    val enabledServers = config.servers.filter { it.enabled }
    val enabledWebhooks = config.webhooks.filter { it.enabled }
    val discordCount = enabledWebhooks.count { WebhookDetector.isDiscordWebhook(it.url) }
    val activeBitrateBps = params.customVideoBitrateBps ?: recommendation.recommendedVideoBps

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("LastVid") },
                actions = {
                    IconButton(onClick = onOpenConfig) {
                        Icon(Icons.Default.Settings, contentDescription = "Configure servers and webhooks")
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                ) {
                    if (permissionDeniedMessage != null) {
                        Text(
                            text = permissionDeniedMessage!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                    }
                    Button(
                        onClick = {
                            val required = buildList {
                                add(Manifest.permission.CAMERA)
                                if (!params.muted) add(Manifest.permission.RECORD_AUDIO)
                            }
                            val missing = required.filter {
                                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
                            }
                            if (missing.isEmpty()) {
                                permissionDeniedMessage = null
                                onStartCamera()
                            } else {
                                permissionLauncher.launch(missing.toTypedArray())
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                    ) {
                        Icon(Icons.Default.Videocam, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Start Camera")
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Active config summary card (tap to edit)
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenConfig),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                )
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    val serverLine = if (enabledServers.isEmpty()) {
                        "No upload servers ticked (tap to configure)"
                    } else {
                        val limit = recommendation.limitingMaxSizeBytes?.let { BitrateCalculator.formatSize(it) } ?: ""
                        val name = recommendation.limitingServerName ?: ""
                        "${enabledServers.size} server${if (enabledServers.size == 1) "" else "s"} ticked • Smallest limit: $limit ($name)"
                    }
                    Text(
                        text = serverLine,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    val webhookLine = if (enabledWebhooks.isEmpty()) {
                        "No webhooks selected"
                    } else {
                        val discordSuffix = if (discordCount > 0) " ($discordCount Discord)" else ""
                        "${enabledWebhooks.size} webhook${if (enabledWebhooks.size == 1) "" else "s"}$discordSuffix"
                    }
                    Text(
                        text = webhookLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // 1. Video Length (minutes)
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "1. Video Length (minutes)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(
                        value = durationText,
                        onValueChange = { raw ->
                            val filtered = raw.filter { it.isDigit() || it == '.' }
                            durationText = filtered
                            filtered.toDoubleOrNull()?.let { value ->
                                if (value > 0.0) onDurationChange(value)
                            }
                        },
                        label = { Text("Minutes") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(1.0, 5.0, 10.0, 15.0, 30.0, 60.0).forEach { preset ->
                            FilterChip(
                                selected = params.durationMinutes == preset,
                                onClick = {
                                    durationText = formatMinutes(preset)
                                    onDurationChange(preset)
                                },
                                label = { Text("${formatMinutes(preset)}m") }
                            )
                        }
                    }
                }
            }

            // 2. Audio (Muted or not)
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "2. Audio",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = if (params.muted) "Muted (saves 128 kbps for video)" else "Record audio (128 kbps AAC)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = params.muted,
                        onCheckedChange = onMutedChange
                    )
                }
            }

            // 3. Resolution
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "3. Resolution",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        VideoResolution.entries.forEach { res ->
                            FilterChip(
                                selected = params.resolution == res,
                                onClick = { onResolutionChange(res) },
                                label = { Text(res.label) }
                            )
                        }
                    }
                }
            }

            // 4. FPS
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(
                        text = "4. Frame Rate (FPS)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(15, 24, 30, 60).forEach { fpsOption ->
                            FilterChip(
                                selected = params.fps == fpsOption,
                                onClick = { onFpsChange(fpsOption) },
                                label = { Text("$fpsOption FPS") }
                            )
                        }
                    }
                }
            }

            // Recommended Video Bitrate
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (recommendation.exceedsLimit) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    }
                )
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Recommended Video Bitrate",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (params.customVideoBitrateBps != null) {
                            TextButton(onClick = {
                                onResetBitrate()
                                bitrateKbpsText = (recommendation.recommendedVideoBps / 1000L).toString()
                            }) {
                                Text("Use Recommended")
                            }
                        }
                    }

                    Text(
                        text = BitrateCalculator.formatBitrate(activeBitrateBps),
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold
                    )

                    if (params.customVideoBitrateBps != null) {
                        Text(
                            text = "Custom override (recommended: ${BitrateCalculator.formatBitrate(recommendation.recommendedVideoBps)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else if (!recommendation.isLimitedByServer && recommendation.limitingServerName != null) {
                        Text(
                            text = "Capped for ${params.resolution.label} @ ${params.fps} FPS quality (server allows up to ${BitrateCalculator.formatBitrate(recommendation.maxFittingVideoBps)}).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(6.dp))
                    val limitPart = recommendation.limitingMaxSizeBytes?.let {
                        " / ${BitrateCalculator.formatSize(it)} (${recommendation.limitingServerName})"
                    }.orEmpty()
                    Text(
                        text = "Est. file size: ${BitrateCalculator.formatSize(recommendation.estimatedSizeBytes)}$limitPart",
                        style = MaterialTheme.typography.bodyMedium
                    )

                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = bitrateKbpsText,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }
                            bitrateKbpsText = digits
                            val kbps = digits.toLongOrNull()
                            if (kbps != null && kbps >= 100L) {
                                val bps = kbps * 1000L
                                if (bps == (recommendation.recommendedVideoBps / 1000L) * 1000L) {
                                    onCustomBitrateChange(null)
                                } else {
                                    onCustomBitrateChange(bps)
                                }
                            }
                        },
                        label = { Text("Override video bitrate (kbps)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (recommendation.warningMessage != null) {
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = recommendation.warningMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    val bpp = EncoderConfigPlanner.bitsPerPixelPerFrame(
                        width = params.resolution.width,
                        height = params.resolution.height,
                        fps = params.fps,
                        bitrateBps = activeBitrateBps
                    )
                    if (bpp < 0.025) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Very low bits/pixel for ${params.resolution.label} @ ${params.fps} FPS — lowering resolution or FPS will look sharper and hold bitrate more tightly.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun formatMinutes(minutes: Double): String {
    return if (minutes == minutes.roundToLong().toDouble()) {
        minutes.roundToLong().toString()
    } else {
        minutes.toString()
    }
}
