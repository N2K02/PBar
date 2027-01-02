package com.n2k02.pbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressFramePacerTest {
    private fun delay(
        demo: Boolean = false, indeterminate: Boolean = false,
        playing: Boolean = false, duration: Long = 0L, speed: Float = 1f,
        timer: Boolean = false, timerDuration: Long = 0L,
        px: Int = 1080, correcting: Boolean = false
    ) = ProgressFramePacer.nextDelayMs(
        demo, indeterminate, playing, duration, speed,
        timer, timerDuration, px, correcting)

    @Test fun animationsKeepSmoothOriginalThirtyFpsCap() {
        assertEquals(33L, delay(demo = true))
        assertEquals(33L, delay(indeterminate = true))
        assertEquals(33L, delay(playing = true, duration = 240000, correcting = true))
    }

    @Test fun longMediaUsesFarFewerDrawsWithoutSkippingMoreThanPixelStep() {
        val result = delay(playing = true, duration = 240000L)!!
        // One draw for each pixel the bar moves, never fewer.
        assertEquals(240000L / 1080L, result)
        assertEquals(33L, delay(playing = true, duration = 15000L))
        val fast = delay(playing = true, duration = 240000L, speed = 2f)!!
        assertTrue(fast < result)
    }

    @Test fun onlyVisibleCorrectionsAreEased() {
        // A pixel is 180 ms of a 194-second song on 1,080 pixels.
        assertEquals(0f, ProgressFramePacer.easedCorrectionMs(40f, 194_400L, 1080), 0f)
        assertEquals(0f, ProgressFramePacer.easedCorrectionMs(-179f, 194_400L, 1080), 0f)
        assertEquals(400f, ProgressFramePacer.easedCorrectionMs(400f, 194_400L, 1080), 0f)
        assertEquals(-400f, ProgressFramePacer.easedCorrectionMs(-400f, 194_400L, 1080), 0f)
        assertEquals("a seek snaps", 0f, ProgressFramePacer.easedCorrectionMs(1501f, 194_400L, 1080), 0f)
        assertEquals("not laid out yet", 0f, ProgressFramePacer.easedCorrectionMs(500f, 194_400L, 0), 0f)
    }

    @Test fun saturatedEndpointsStopCallbacksUntilNextMovement() {
        assertTrue(!ProgressFramePacer.mediaAdvancing(100f, 1f))
        assertTrue(!ProgressFramePacer.mediaAdvancing(0f, -1f))
        assertTrue(ProgressFramePacer.mediaAdvancing(80f, 1f))
        assertTrue(ProgressFramePacer.mediaAdvancing(100f, -1f))
        assertTrue(!ProgressFramePacer.timerAdvancing(100f))
        assertTrue(ProgressFramePacer.timerAdvancing(85f))
        assertNull(delay(playing = ProgressFramePacer.mediaAdvancing(100f, 1f), duration = 30000L))
        assertNull(delay(timer = ProgressFramePacer.timerAdvancing(100f), timerDuration = 30000L))
        assertEquals(33L, delay(indeterminate = true))
    }

    @Test fun timerAndMissingAnimationStopOrBoundPacing() {
        assertEquals(1000L, delay(timer = true, timerDuration = 3600000L))
        assertEquals(1000L, delay(playing = true, duration = 7200000L))
        assertNull(delay())
        assertNull(delay(playing = false, duration = 200000L))
        assertNull(delay(playing = true, duration = 0L))
        assertNull(delay(playing = true, duration = 200000L, speed = 0f))
        assertEquals(delay(playing = true, duration = 100000L, speed = 1f),
            delay(playing = true, duration = 100000L, speed = -1f))
    }
}
