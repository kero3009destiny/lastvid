package com.lastvid.app.domain

import com.lastvid.app.model.DefaultServers
import com.lastvid.app.model.VideoResolution
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BitrateCalculatorTest {

    private val uguu = DefaultServers.list.first { it.id == "uguu" }
    private val anonCat = DefaultServers.list.first { it.id == "anon_cat" }

    @Test
    fun `single uguu server 10 min unmuted vs muted fits limit`() {
        val unmuted = BitrateCalculator.calculate(
            durationMinutes = 10.0,
            muted = false,
            resolution = VideoResolution.FHD_1080P,
            fps = 30,
            enabledServers = listOf(uguu)
        )
        val muted = BitrateCalculator.calculate(
            durationMinutes = 10.0,
            muted = true,
            resolution = VideoResolution.FHD_1080P,
            fps = 30,
            enabledServers = listOf(uguu)
        )

        assertEquals("Uguu.me", unmuted.limitingServerName)
        assertEquals(BitrateCalculator.DEFAULT_AUDIO_BPS, unmuted.audioBps)
        assertEquals(0L, muted.audioBps)
        assertTrue(muted.recommendedVideoBps > unmuted.recommendedVideoBps)
        assertEquals(BitrateCalculator.DEFAULT_AUDIO_BPS, muted.recommendedVideoBps - unmuted.recommendedVideoBps)
        assertTrue(unmuted.estimatedSizeBytes <= uguu.maxSizeBytes)
        assertTrue(muted.estimatedSizeBytes <= uguu.maxSizeBytes)
        assertFalse(unmuted.exceedsLimit)
        assertFalse(muted.exceedsLimit)
        assertNull(unmuted.warningMessage)
    }

    @Test
    fun `multiple servers selects smallest as bottleneck`() {
        val result = BitrateCalculator.calculate(
            durationMinutes = 15.0,
            muted = false,
            resolution = VideoResolution.FHD_1080P,
            fps = 30,
            enabledServers = listOf(anonCat, uguu)
        )

        assertEquals("Uguu.me", result.limitingServerName)
        assertEquals(uguu.maxSizeBytes, result.limitingMaxSizeBytes)
        assertTrue(result.isLimitedByServer)
        assertTrue(result.estimatedSizeBytes <= uguu.maxSizeBytes)
    }

    @Test
    fun `short clip on large server is capped by quality ceiling`() {
        val result = BitrateCalculator.calculate(
            durationMinutes = 1.0,
            muted = true,
            resolution = VideoResolution.HD_720P,
            fps = 30,
            enabledServers = listOf(anonCat)
        )

        val expectedCeiling = BitrateCalculator.qualityCeilingBps(VideoResolution.HD_720P, 30)
        assertEquals(expectedCeiling, result.recommendedVideoBps)
        assertFalse(result.isLimitedByServer)
        assertTrue(result.maxFittingVideoBps > expectedCeiling)
        assertFalse(result.exceedsLimit)
    }

    @Test
    fun `manual override above limit triggers exceedsLimit warning`() {
        val result = BitrateCalculator.calculate(
            durationMinutes = 10.0,
            muted = false,
            resolution = VideoResolution.FHD_1080P,
            fps = 30,
            enabledServers = listOf(uguu),
            overrideVideoBps = 10_000_000L
        )

        assertTrue(result.exceedsLimit)
        assertNotNull(result.warningMessage)
        assertTrue(result.estimatedSizeBytes > uguu.maxSizeBytes)
    }

    @Test
    fun `no servers enabled returns warning message`() {
        val result = BitrateCalculator.calculate(
            durationMinutes = 5.0,
            muted = false,
            resolution = VideoResolution.FHD_1080P,
            fps = 30,
            enabledServers = emptyList()
        )

        assertNull(result.limitingServerName)
        assertNotNull(result.warningMessage)
        assertFalse(result.exceedsLimit)
    }
}
