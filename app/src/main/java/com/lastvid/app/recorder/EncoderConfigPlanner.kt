package com.lastvid.app.recorder

import kotlin.math.abs

object EncoderConfigPlanner {
    // Mirrors android.media.MediaCodecInfo.EncoderCapabilities constants for pure-JVM testing.
    const val MODE_VBR = 1
    const val MODE_CBR = 2
    const val MODE_CBR_FD = 3

    fun bitsPerPixelPerFrame(width: Int, height: Int, fps: Int, bitrateBps: Long): Double {
        val pixelsPerSecond = width.coerceAtLeast(1).toDouble() *
            height.coerceAtLeast(1).toDouble() *
            fps.coerceAtLeast(1).toDouble()
        return bitrateBps.toDouble() / pixelsPerSecond
    }

    fun chooseIFrameIntervalSeconds(width: Int, height: Int, fps: Int, targetBitrateBps: Int): Int {
        val bpp = bitsPerPixelPerFrame(width, height, fps, targetBitrateBps.toLong())
        return when {
            bpp < 0.03 -> 5
            bpp < 0.08 -> 4
            else -> 2
        }
    }

    fun chooseBitrateMode(
        supportsCbr: Boolean,
        supportsCbrFd: Boolean,
        bpp: Double,
        apiLevel: Int
    ): Int {
        return when {
            apiLevel >= 31 && supportsCbrFd && bpp < 0.04 -> MODE_CBR_FD
            supportsCbr -> MODE_CBR
            else -> MODE_VBR
        }
    }

    fun bitrateModeLabel(mode: Int): String = when (mode) {
        MODE_CBR_FD -> "CBR-FD"
        MODE_CBR -> "CBR"
        else -> "VBR"
    }
}

class ClosedLoopBitrateController(
    val targetBitrateBps: Int,
    val minBitrateBps: Int = maxOf(32_000, targetBitrateBps / 4)
) {
    var commandedBitrateBps: Int = targetBitrateBps
        private set

    private var totalBytes: Long = 0L
    private var firstPtsUs: Long = -1L
    private var lastPtsUs: Long = 0L
    private var windowBytes: Long = 0L
    private var windowStartPtsUs: Long = -1L

    fun onFrameEncoded(bytes: Int, ptsUs: Long): Int? {
        if (firstPtsUs < 0L) {
            firstPtsUs = ptsUs
            windowStartPtsUs = ptsUs
            lastPtsUs = ptsUs
        } else if (ptsUs > lastPtsUs) {
            lastPtsUs = ptsUs
        }

        val safeBytes = bytes.coerceAtLeast(0).toLong()
        totalBytes += safeBytes
        windowBytes += safeBytes

        val totalDurationUs = lastPtsUs - firstPtsUs
        val windowDurationUs = lastPtsUs - windowStartPtsUs
        if (totalDurationUs < MIN_TOTAL_DURATION_US || windowDurationUs < MIN_WINDOW_DURATION_US) {
            return null
        }

        val overallBps = totalBytes * 8_000_000.0 / totalDurationUs.toDouble()
        val windowBps = windowBytes * 8_000_000.0 / windowDurationUs.toDouble()
        windowBytes = 0L
        windowStartPtsUs = lastPtsUs

        if (overallBps > targetBitrateBps * OVER_TOTAL_RATIO || windowBps > targetBitrateBps * OVER_WINDOW_RATIO) {
            val observed = maxOf(overallBps, windowBps)
            val ratio = (targetBitrateBps.toDouble() / observed).coerceIn(0.65, 0.95)
            val next = (commandedBitrateBps * ratio).toInt().coerceIn(minBitrateBps, targetBitrateBps)
            val minStep = maxOf(8_000, targetBitrateBps / 25)
            if (abs(next - commandedBitrateBps) >= minStep) {
                commandedBitrateBps = next
                return next
            }
        } else if (
            overallBps < targetBitrateBps * UNDER_TOTAL_RATIO &&
            windowBps < targetBitrateBps * UNDER_WINDOW_RATIO &&
            commandedBitrateBps < targetBitrateBps
        ) {
            val next = (commandedBitrateBps * 1.12).toInt().coerceAtMost(targetBitrateBps)
            if (next > commandedBitrateBps) {
                commandedBitrateBps = next
                return next
            }
        }

        return null
    }

    fun averageBitrateBps(): Long {
        if (firstPtsUs < 0L) return 0L
        val totalDurationUs = lastPtsUs - firstPtsUs
        if (totalDurationUs < 1_000_000L) return 0L
        return (totalBytes * 8_000_000L) / totalDurationUs
    }

    private companion object {
        const val MIN_TOTAL_DURATION_US = 4_000_000L
        const val MIN_WINDOW_DURATION_US = 3_000_000L
        const val OVER_TOTAL_RATIO = 1.08
        const val OVER_WINDOW_RATIO = 1.12
        const val UNDER_TOTAL_RATIO = 0.90
        const val UNDER_WINDOW_RATIO = 0.92
    }
}
