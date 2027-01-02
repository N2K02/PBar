package com.n2k02.pbar

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class OverlayAnimationEfficiencyTest {
    @Test fun activeProgressRedrawsAreCapped() {
        val file = listOf(
            File("src/main/java/com/n2k02/pbar/OverlayController.kt"),
            File("app/src/main/java/com/n2k02/pbar/OverlayController.kt")
        ).first { it.exists() }
        val source = file.readText()
        assertTrue(source.contains("OverlayFramePlanner.plan("))
        // Avoid a 14-argument JNI transition on every Canvas draw; native parity remains separately tested.
        assertTrue(source.substringAfter("OverlayFramePlanner.plan(").substringBefore("val displayProgress").contains("native = false"))
        assertTrue(source.contains("if (nextDelay != null) postDelayed(nextStep, nextDelay)"))
        // Every draw plans the next one, so each has to drop the one still waiting.
        assertFalse(source.contains("postInvalidateDelayed("))
        assertTrue(source.substringAfter("override fun onDraw(").substringBefore("OverlayFramePlanner.plan(")
            .contains("removeCallbacks(nextStep)"))
        assertTrue(source.contains("animationAllowed = screenInteractive"))
        assertTrue(source.contains("else if (animationAllowed)"))
        assertTrue(source.contains("if (animationAllowed) OverlayFramePlanner.ANIMATION"))
        assertTrue(source.contains("Intent.ACTION_SCREEN_OFF -> { fullscreen = false; screenInteractive = false }"))
        assertTrue(source.contains("Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT ->"))
        assertFalse(source.contains("postInvalidateOnAnimation()"))
        assertTrue(source.contains("if (mediaPlaying) OverlayFramePlanner.PLAYING"))
    }
}
