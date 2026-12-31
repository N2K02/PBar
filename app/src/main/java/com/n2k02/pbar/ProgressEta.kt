package com.n2k02.pbar

/**
 * Estimates the time left from how fast the percentage moves. Recent steps count more, so it
 * follows a slowing connection. [learnedMsPerPercent] is what earlier downloads of the same app
 * taught PBar on this phone; it gives a first estimate before this download has moved far.
 */
internal class ProgressEta(learnedMsPerPercent: Double? = null) {
    private val learnedMsPerPercent = learnedMsPerPercent?.takeIf { it.isFinite() && it > 0.0 }
    private var lastPercent = -1
    private var lastAt = 0L
    private var firstPercent = 0
    private var firstAt = 0L
    private var steps = 0
    private var msPerPercent: Double? = this.learnedMsPerPercent

    fun add(nowMs: Long, percent: Int) {
        if (percent !in 0..100 || nowMs < 0L) return
        if (lastPercent < 0 || percent < lastPercent || nowMs < lastAt) {
            // First reading, or the notification moved on to another file.
            firstPercent = percent
            firstAt = nowMs
            steps = 0
            msPerPercent = learnedMsPerPercent
        } else if (percent > lastPercent && nowMs > lastAt) {
            val elapsed = nowMs - lastAt
            val delta = percent - lastPercent
            val old = msPerPercent
            val native = if (NativeApp.AVAILABLE && (old == null || old.isFinite() && old > 0.0)) {
                try { NativeApp.etaUpdate(old ?: -1.0, elapsed, delta) } catch (_: LinkageError) { Double.NaN }
            } else Double.NaN
            msPerPercent = if (native.isFinite() && native > 0.0) native else {
                val step = elapsed.toDouble() / delta
                old?.takeIf { it.isFinite() && it > 0.0 }?.let { it * 0.7 + step * 0.3 } ?: step
            }
            steps++
        } else return
        lastPercent = percent
        lastAt = nowMs
    }

    fun remainingMs(nowMs: Long): Long? {
        val speed = msPerPercent?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        if (nowMs < lastAt) return null
        if (lastPercent < 0 || (steps < MIN_STEPS && learnedMsPerPercent == null)) return null
        if (NativeApp.AVAILABLE) {
            val native = try { NativeApp.etaRemaining(speed, lastPercent, nowMs - lastAt) } catch (_: LinkageError) { -1L }
            if (native >= 0L) return native
        }
        val left = speed * (100 - lastPercent) - (nowMs - lastAt)
        // Waiting longer than expected for the next percent: at least that one is still to come.
        return left.coerceAtLeast(if (lastPercent >= 100) 0.0 else speed).toLong()
    }

    /** The average pace of a download that was followed for most of its way, else null. */
    fun observedMsPerPercent(): Double? {
        val covered = lastPercent - firstPercent
        if (steps < MIN_STEPS || covered < MIN_COVERED || lastAt <= firstAt) return null
        return ((lastAt - firstAt).toDouble() / covered).takeIf { it.isFinite() && it > 0.0 }
    }

    companion object {
        private const val MIN_STEPS = 3
        private const val MIN_COVERED = 50

        fun learn(previous: Double?, observed: Double): Double {
            if (!observed.isFinite() || observed <= 0.0) return previous?.takeIf { it.isFinite() && it > 0.0 } ?: Double.NaN
            if (NativeApp.AVAILABLE) {
                val native = try { NativeApp.etaLearn(previous ?: Double.NaN, observed) } catch (_: LinkageError) { Double.NaN }
                if (native.isFinite()) return native
            }
            return if (previous == null || previous <= 0.0 || !previous.isFinite()) observed else previous * 0.6 + observed * 0.4
        }
    }
}

internal object TimeText {
    fun left(ms: Long): String {
        val minutes = ms / 60_000L + if (ms % 60_000L >= 30_000L) 1L else 0L
        return when {
            ms < 60_000L -> "Less than a minute left"
            minutes < 60L -> "About $minutes min left"
            else -> "About ${minutes / 60 + if (minutes % 60 >= 30) 1 else 0} h left"
        }
    }

    /** Whole minutes: a count of seconds would redraw Home, and speak up in TalkBack, all the time. */
    fun ago(ms: Long): String {
        val minutes = (ms / 60_000L).coerceAtLeast(0L)
        return when {
            minutes < 1L -> "UPDATED JUST NOW"
            minutes < 60L -> "UPDATED $minutes MIN AGO"
            else -> "UPDATED ${minutes / 60} H AGO"
        }
    }

    /** "3:07", "1:02:45". */
    fun clock(ms: Long): String {
        val seconds = (ms / 1000L).coerceAtLeast(0L)
        val tail = "%02d".format(java.util.Locale.ROOT, seconds % 60)
        return if (seconds < 3600) "${seconds / 60}:$tail"
        else "${seconds / 3600}:${"%02d".format(java.util.Locale.ROOT, seconds / 60 % 60)}:$tail"
    }
}
