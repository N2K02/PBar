package com.n2k02.pbar

import kotlin.math.abs

/**
 * Avoid repainting a thin bar more often than its visible pixel can change.
 * Indeterminate and demo animations retain the original smooth 30 fps cap.
 * A long item moves less than a pixel per second, so its bar is drawn once a second.
 */
internal object ProgressFramePacer {
    /**
     * Players repeat their position with small differences, often every second. Easing one takes
     * 650 ms at 30 fps, so ease only what moves the bar by a pixel or more. Real seeks snap.
     */
    fun easedCorrectionMs(deltaMs: Float, durationMs: Long, pixelLength: Int): Float {
        val onePixelMs = durationMs.toFloat() / pixelLength.coerceAtLeast(1)
        return if (abs(deltaMs) >= onePixelMs && abs(deltaMs) <= 1500f) deltaMs else 0f
    }

    /** A clamped endpoint cannot move until a new media/timer report invalidates the view. */
    fun mediaAdvancing(progress: Float, speed: Float): Boolean =
        speed.isFinite() && ((speed > 0f && progress < 100f) || (speed < 0f && progress > 0f))

    fun timerAdvancing(progress: Float): Boolean = progress < 100f

    fun nextDelayMs(
        demo: Boolean, indeterminate: Boolean,
        mediaPlaying: Boolean, mediaDurationMs: Long, mediaSpeed: Float,
        timerActive: Boolean, timerDurationMs: Long,
        pixelLength: Int, correctingPosition: Boolean
    ): Long? {
        if (demo || indeterminate || correctingPosition) return 33L
        val fullDuration = when {
            mediaPlaying && mediaDurationMs > 0L && abs(mediaSpeed) > 0.001f ->
                mediaDurationMs / abs(mediaSpeed).toDouble()
            timerActive && timerDurationMs > 0L -> timerDurationMs.toDouble()
            else -> return null
        }
        // One update per display pixel: a second draw inside the same pixel shows nothing new.
        // Capped to 30fps for short progress and at least one draw a second for long progress.
        return (fullDuration / pixelLength.coerceAtLeast(1))
            .toLong().coerceIn(33L, 1000L)
    }
}
