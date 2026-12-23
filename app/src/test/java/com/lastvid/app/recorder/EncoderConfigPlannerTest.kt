package com.lastvid.app.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderConfigPlannerTest {

    @Test
    fun `chooseIFrameIntervalSeconds adapts to bits per pixel`() {
        // 425 kbps @ 1280x720x25fps -> ~0.0184 bpp -> 5s
        assertEquals(
            5,
            EncoderConfigPlanner.chooseIFrameIntervalSeconds(1280, 720, 25, 425_000)
        )
        // 1.2 Mbps @ 1280x720x30fps -> ~0.0434 bpp -> 4s
        assertEquals(
            4,
            EncoderConfigPlanner.chooseIFrameIntervalSeconds(1280, 720, 30, 1_200_000)
        )
        // 5 Mbps @ 1280x720x30fps -> ~0.18 bpp -> 2s
        assertEquals(
            2,
            EncoderConfigPlanner.chooseIFrameIntervalSeconds(1280, 720, 30, 5_000_000)
        )
    }

    @Test
    fun `chooseBitrateMode selects CBR_FD on API 31+ for low bpp when supported`() {
        assertEquals(
            EncoderConfigPlanner.MODE_CBR_FD,
            EncoderConfigPlanner.chooseBitrateMode(
                supportsCbr = true,
                supportsCbrFd = true,
                bpp = 0.018,
                apiLevel = 31
            )
        )
        assertEquals(
            EncoderConfigPlanner.MODE_CBR,
            EncoderConfigPlanner.chooseBitrateMode(
                supportsCbr = true,
                supportsCbrFd = true,
                bpp = 0.018,
                apiLevel = 30
            )
        )
        assertEquals(
            EncoderConfigPlanner.MODE_CBR,
            EncoderConfigPlanner.chooseBitrateMode(
                supportsCbr = true,
                supportsCbrFd = false,
                bpp = 0.018,
                apiLevel = 34
            )
        )
        assertEquals(
            EncoderConfigPlanner.MODE_CBR,
            EncoderConfigPlanner.chooseBitrateMode(
                supportsCbr = true,
                supportsCbrFd = true,
                bpp = 0.10,
                apiLevel = 34
            )
        )
        assertEquals(
            EncoderConfigPlanner.MODE_VBR,
            EncoderConfigPlanner.chooseBitrateMode(
                supportsCbr = false,
                supportsCbrFd = false,
                bpp = 0.02,
                apiLevel = 34
            )
        )
    }

    @Test
    fun `closed loop controller throttles down when encoder emits 2488 kbps for 425 kbps target`() {
        val controller = ClosedLoopBitrateController(targetBitrateBps = 425_000)
        val fps = 25
        val frameIntervalUs = 1_000_000L / fps
        val bytesPerFrameAt2488Kbps = (2_488_000 / 8) / fps

        var adjustment: Int? = null
        for (i in 0 until 150) {
            val res = controller.onFrameEncoded(bytesPerFrameAt2488Kbps, i * frameIntervalUs)
            if (res != null) {
                adjustment = res
                break
            }
        }

        assertNotNull(adjustment)
        assertTrue("Expected bitrate to step down below 425 kbps, got $adjustment", adjustment!! < 425_000)
        assertTrue("Expected bitrate >= minBitrateBps", adjustment >= controller.minBitrateBps)
    }

    @Test
    fun `closed loop controller does not thrash within tolerance`() {
        val controller = ClosedLoopBitrateController(targetBitrateBps = 425_000)
        val fps = 25
        val frameIntervalUs = 1_000_000L / fps
        // ~440 kbps (+3.5%, well within 8% tolerance)
        val bytesPerFrame = (440_000 / 8) / fps

        var anyAdjustment: Int? = null
        for (i in 0 until 300) {
            val res = controller.onFrameEncoded(bytesPerFrame, i * frameIntervalUs)
            if (res != null) anyAdjustment = res
        }

        assertNull(anyAdjustment)
    }

    @Test
    fun `closed loop controller recovers upward without exceeding target`() {
        val controller = ClosedLoopBitrateController(targetBitrateBps = 425_000)
        val fps = 25
        val frameIntervalUs = 1_000_000L / fps
        val highBytesPerFrame = (1_200_000 / 8) / fps

        // Drive bitrate down first
        for (i in 0 until 150) {
            controller.onFrameEncoded(highBytesPerFrame, i * frameIntervalUs)
        }
        val throttled = controller.commandedBitrateBps
        assertTrue(throttled < 425_000)

        // Now simulate encoder emitting well below target for long enough to pull overall avg < 90%
        val lowBytesPerFrame = (100_000 / 8) / fps
        var recovered: Int? = null
        for (i in 150 until 1200) {
            val res = controller.onFrameEncoded(lowBytesPerFrame, i * frameIntervalUs)
            if (res != null && res > throttled) {
                recovered = res
                break
            }
        }

        assertNotNull(recovered)
        assertTrue("Expected recovery above $throttled, got $recovered", recovered!! > throttled)
        assertTrue("Expected recovery <= target 425000, got $recovered", recovered <= 425_000)
    }
}
