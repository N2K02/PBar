package com.n2k02.pbar

/** App-owned frame interpolation and pacing, separate from Android Canvas and lifecycle. */
internal object OverlayFramePlanner {
    const val DEMO = 1
    const val TIMER = 2
    const val MEDIA = 4
    const val PLAYING = 8
    const val INDETERMINATE = 16
    const val SIGNAL = 32
    const val ANIMATION = 64
    fun thermalFlags(status: Int) = if (status in 0..6) status shl 7 else 0
    private const val CORRECTION_MS = 650L
    private const val DEMO_MS = 10_000L

    private fun elapsed(now: Long, anchor: Long): Long = when {
        now <= anchor -> 0L
        anchor < 0L && now > Long.MAX_VALUE + anchor -> Long.MAX_VALUE
        else -> now - anchor
    }
    fun mediaPosition(now: Long, position: Long, duration: Long, anchor: Long, playing: Boolean,
                      speed: Float, correction: Float, correctionAnchor: Long): Float {
        if (duration <= 0L) return 0f
        val safeSpeed = speed.takeIf(Float::isFinite)?.coerceIn(-4f, 4f) ?: 1f
        val raw = position.coerceAtLeast(0L) + (if (playing) elapsed(now,anchor) else 0L) * safeSpeed
        val remaining = if (playing) (correction.takeIf(Float::isFinite) ?: 0f) *
            (1f - elapsed(now,correctionAnchor) / CORRECTION_MS.toFloat()).coerceIn(0f,1f) else 0f
        return (raw + remaining).coerceIn(0f,duration.toFloat())
    }

    /** Packed progress Float bits plus delay (-1 for no more frames), without per-frame objects. */
    fun plan(flags:Int, now:Long, demoStarted:Long, progress:Int, timerRemaining:Long, timerDuration:Long,
             timerAnchor:Long, mediaPosition:Long, mediaDuration:Long, mediaAnchor:Long, speed:Float,
             correction:Float, correctionAnchor:Long, pixels:Int, native:Boolean=true):Long {
        if (native && NativeApp.AVAILABLE) {
            val result = try { NativeApp.planFrame(flags,now,demoStarted,progress,timerRemaining,timerDuration,timerAnchor,
                mediaPosition,mediaDuration,mediaAnchor,speed,correction,correctionAnchor,pixels) } catch (_: LinkageError) { -1L }
            if (result >= 0L) return result
        }
        val demo = flags and DEMO != 0
        val timer = flags and TIMER != 0
        val media = flags and MEDIA != 0
        val playing = flags and PLAYING != 0
        val indeterminate = flags and INDETERMINATE != 0
        val signal = flags and SIGNAL != 0
        val animation = flags and ANIMATION != 0
        val safeSpeed = speed.takeIf(Float::isFinite)?.coerceIn(-4f,4f) ?: 1f
        val safeCorrection = correction.takeIf(Float::isFinite) ?: 0f
        val display = when {
            demo -> (elapsed(now,demoStarted) * 100f / DEMO_MS).coerceIn(0f,100f)
            timer && timerDuration > 0L && timerAnchor > 0L -> {
                val left = (timerRemaining.coerceAtLeast(0L) - elapsed(now,timerAnchor)).coerceIn(0L,timerDuration)
                100f * (timerDuration-left).toFloat()/timerDuration
            }
            media && mediaDuration > 0L -> this.mediaPosition(now,mediaPosition,mediaDuration,mediaAnchor,playing,safeSpeed,safeCorrection,correctionAnchor)*100f/mediaDuration
            else -> progress.coerceIn(0,100).toFloat()
        }
        val correcting = media && playing && safeCorrection != 0f && elapsed(now,correctionAnchor) < CORRECTION_MS
        val delay = if (animation && (demo || (signal && (indeterminate || (media && playing && mediaDuration>0L) || (timer && timerDuration>0L))))) {
            ProgressFramePacer.nextDelayMs(demo,indeterminate,media && playing && ProgressFramePacer.mediaAdvancing(display,safeSpeed),
                mediaDuration,safeSpeed,timer && ProgressFramePacer.timerAdvancing(display),timerDuration,pixels,correcting)
        } else null
        val paced = delay?.coerceAtLeast(when (flags ushr 7) {
            2 -> 66L
            3 -> 125L
            in 4..6 -> 500L
            else -> 33L
        })
        return (display.toRawBits().toLong() shl 32) or ((paced?.toInt() ?: -1).toLong() and 0xffffffffL)
    }
    fun progress(plan:Long):Float = Float.fromBits((plan ushr 32).toInt())
    fun delay(plan:Long):Long? = plan.toInt().takeIf { it >= 0 }?.toLong()
}
