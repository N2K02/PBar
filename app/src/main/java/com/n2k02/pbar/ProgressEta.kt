package com.n2k02.pbar

/**
 * Estimates the time left from how fast the percentage moves. Recent steps count more, so it
 * follows a slowing connection. [learnedMsPerPercent] is what earlier downloads of the same app
 * taught PBar on this phone; it gives a first estimate before this download has moved far.
 */
internal class ProgressEta(private val learnedMsPerPercent: Double? = null) {
    private var lastPercent = -1
    private var lastAt = 0L
    private var firstPercent = 0
    private var firstAt = 0L
    private var steps = 0
    private var msPerPercent: Double? = learnedMsPerPercent

    fun add(nowMs: Long, percent: Int) {
        if (lastPercent < 0 || percent < lastPercent) {
            // First reading, or the notification moved on to another file.
            firstPercent = percent
            firstAt = nowMs
            steps = 0
            msPerPercent = learnedMsPerPercent
        } else if (percent > lastPercent && nowMs > lastAt) {
            val elapsed = nowMs - lastAt
            val delta = percent - lastPercent
            val old = msPerPercent
            val native = if (NativeApp.AVAILABLE && (old == null || old.isFinite() && old >= 0.0)) {
                try { NativeApp.etaUpdate(old ?: -1.0, elapsed, delta) } catch (_: LinkageError) { Double.NaN }
            } else Double.NaN
            msPerPercent = if (native.isFinite()) native else {
                val step = elapsed.toDouble() / delta
                old?.let { it * 0.7 + step * 0.3 } ?: step
            }
            steps++
        } else return
        lastPercent = percent
        lastAt = nowMs
    }

    fun remainingMs(nowMs: Long): Long? {
        val speed = msPerPercent ?: return null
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
        return if (steps < MIN_STEPS || covered < MIN_COVERED) null else (lastAt - firstAt).toDouble() / covered
    }

    companion object {
        private const val MIN_STEPS = 3
        private const val MIN_COVERED = 50

        fun learn(previous: Double?, observed: Double): Double {
            if (NativeApp.AVAILABLE && observed.isFinite()) {
                val native = try { NativeApp.etaLearn(previous ?: Double.NaN, observed) } catch (_: LinkageError) { Double.NaN }
                if (native.isFinite()) return native
            }
            return if (previous == null || previous <= 0.0 || !previous.isFinite()) observed else previous * 0.6 + observed * 0.4
        }
    }
}

internal object TimeText {
    fun left(ms: Long): String {
        val minutes = (ms + 30_000L) / 60_000L
        return when {
            ms < 60_000L -> "Less than a minute left"
            minutes < 60L -> "About $minutes min left"
            else -> "About ${(minutes + 30) / 60} h left"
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
