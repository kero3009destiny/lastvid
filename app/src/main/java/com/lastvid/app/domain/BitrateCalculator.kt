package com.lastvid.app.domain

import com.lastvid.app.model.BitrateRecommendation
import com.lastvid.app.model.UploadServer
import com.lastvid.app.model.VideoResolution
import java.util.Locale
import kotlin.math.roundToLong

object BitrateCalculator {
    const val SAFETY_MARGIN = 0.95
    const val DEFAULT_AUDIO_BPS = 128_000L
    const val MIN_VIDEO_BPS = 100_000L

    fun qualityCeilingBps(resolution: VideoResolution, fps: Int): Long {
        val fpsFactor = (fps / 30.0).coerceIn(0.5, 1.8)
        return (resolution.nominalMbpsAt30Fps * 1_000_000.0 * fpsFactor).roundToLong()
    }

    fun calculate(
        durationMinutes: Double,
        muted: Boolean,
        resolution: VideoResolution,
        fps: Int,
        enabledServers: List<UploadServer>,
        overrideVideoBps: Long? = null
    ): BitrateRecommendation {
        val durationSeconds = (durationMinutes.coerceAtLeast(0.1) * 60.0)
        val audioBps = if (muted) 0L else DEFAULT_AUDIO_BPS
        val qualityCeiling = qualityCeilingBps(resolution, fps)

        if (enabledServers.isEmpty()) {
            val activeVideoBps = (overrideVideoBps ?: qualityCeiling).coerceAtLeast(MIN_VIDEO_BPS)
            val estimatedSizeBytes = estimateSizeBytes(activeVideoBps, audioBps, durationSeconds)
            return BitrateRecommendation(
                recommendedVideoBps = qualityCeiling,
                maxFittingVideoBps = qualityCeiling,
                audioBps = audioBps,
                limitingServerName = null,
                limitingMaxSizeBytes = null,
                estimatedSizeBytes = estimatedSizeBytes,
                isLimitedByServer = false,
                exceedsLimit = false,
                warningMessage = "No upload servers selected. Tick at least one server in Config."
            )
        }

        val limiting = enabledServers.minBy { it.maxSizeBytes }
        val effectiveBudgetBytes = (limiting.maxSizeBytes * SAFETY_MARGIN).toLong()
        val totalBudgetBps = ((effectiveBudgetBytes * 8.0) / durationSeconds).toLong()
        val maxFittingVideoBps = (totalBudgetBps - audioBps).coerceAtLeast(0L)

        val recommendedVideoBps = if (maxFittingVideoBps < MIN_VIDEO_BPS) {
            MIN_VIDEO_BPS
        } else {
            minOf(maxFittingVideoBps, qualityCeiling)
        }

        val activeVideoBps = overrideVideoBps ?: recommendedVideoBps
        val estimatedSizeBytes = estimateSizeBytes(activeVideoBps, audioBps, durationSeconds)
        val isLimitedByServer = maxFittingVideoBps < qualityCeiling
        val cannotFitMinimum = maxFittingVideoBps < MIN_VIDEO_BPS
        val exceedsLimit = estimatedSizeBytes > limiting.maxSizeBytes ||
            (overrideVideoBps == null && cannotFitMinimum)

        val warningMessage = when {
            cannotFitMinimum && overrideVideoBps == null ->
                "Even at minimum bitrate (${formatBitrate(MIN_VIDEO_BPS)}), this length exceeds ${limiting.name}'s ${formatSize(limiting.maxSizeBytes)} limit."
            exceedsLimit ->
                "Estimated size (${formatSize(estimatedSizeBytes)}) exceeds ${limiting.name}'s ${formatSize(limiting.maxSizeBytes)} limit."
            else -> null
        }

        return BitrateRecommendation(
            recommendedVideoBps = recommendedVideoBps,
            maxFittingVideoBps = maxFittingVideoBps,
            audioBps = audioBps,
            limitingServerName = limiting.name,
            limitingMaxSizeBytes = limiting.maxSizeBytes,
            estimatedSizeBytes = estimatedSizeBytes,
            isLimitedByServer = isLimitedByServer,
            exceedsLimit = exceedsLimit,
            warningMessage = warningMessage
        )
    }

    private fun estimateSizeBytes(videoBps: Long, audioBps: Long, durationSeconds: Double): Long {
        val rawBytes = ((videoBps + audioBps) * durationSeconds) / 8.0
        // Inverse of safety margin represents ~5% container/muxing overhead.
        return (rawBytes / SAFETY_MARGIN).roundToLong()
    }

    fun formatBitrate(bps: Long): String {
        return if (bps >= 1_000_000L) {
            String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
        } else {
            String.format(Locale.US, "%d kbps", (bps / 1_000.0).roundToLong())
        }
    }

    fun formatSize(bytes: Long): String {
        val mib = 1024.0 * 1024.0
        val gib = 1024.0 * mib
        return when {
            bytes >= 1_000_000_000L && bytes % 1_000_000_000L == 0L ->
                String.format(Locale.US, "%d GB", bytes / 1_000_000_000L)
            bytes >= 1_000_000L && bytes % 1_000_000L == 0L ->
                String.format(Locale.US, "%d MB", bytes / 1_000_000L)
            bytes >= gib ->
                String.format(Locale.US, "%.2f GiB", bytes / gib)
            bytes >= mib ->
                String.format(Locale.US, "%.1f MiB", bytes / mib)
            bytes >= 1024L ->
                String.format(Locale.US, "%.1f KiB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val hours = safe / 3600L
        val minutes = (safe % 3600L) / 60L
        val seconds = safe % 60L
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }
}
