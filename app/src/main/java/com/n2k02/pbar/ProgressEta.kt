package com.n2k02.pbar

/**
 * Estimates the time left from how fast the percentage moves. Recent steps count more, so it
 * follows a slowing connection. [learnedMsPerPercent] is what earlier downloads of the same app
 * taught PBar on this phone; it gives a first estimate before this download has moved far.
 */
internal class ProgressEta(learnedMsPerPercent: Double? = null, private val useNative: Boolean = true) {
    private val learnedMsPerPercent = learnedMsPerPercent?.takeIf { it.isFinite() && it > 0.0 }
    // One fixed snapshot is authoritative for either engine. No duplicated native state or handles.
    var nativeApplied = false
        private set
    private val state = longArrayOf(-1, 0, 0, 0, 0, (this.learnedMsPerPercent ?: Double.NaN).toRawBits())
    private val lastPercent get() = state[0].toInt()
    private val lastAt get() = state[1]
    private val firstPercent get() = state[2].toInt()
    private val firstAt get() = state[3]
    private val steps get() = state[4].toInt()
    private val msPerPercent get() = Double.fromBits(state[5]).takeIf { it.isFinite() && it > 0.0 }

    fun add(nowMs: Long, percent: Int) {
        if (percent !in 0..100 || nowMs < 0L) return
        // Ignore duplicate progress without crossing JNI.
        if (lastPercent >= 0 && percent >= lastPercent && nowMs >= lastAt &&
            (percent == lastPercent || nowMs == lastAt)) return
        if (useNative && NativeApp.AVAILABLE) {
            val result = try { NativeApp.etaSessionAdd(state, learnedMsPerPercent ?: Double.NaN, nowMs, percent) }
                catch (_: LinkageError) { -1 }
            if (result == 1) { nativeApplied = true; return }
        }
        if (lastPercent < 0 || percent < lastPercent || nowMs < lastAt) {
            state[2] = percent.toLong()
            state[3] = nowMs
            state[4] = 0
            state[5] = (learnedMsPerPercent ?: Double.NaN).toRawBits()
        } else if (percent > lastPercent && nowMs > lastAt) {
            val step = (nowMs - lastAt).toDouble() / (percent - lastPercent)
            state[5] = (msPerPercent?.let { it * 0.7 + step * 0.3 } ?: step).toRawBits()
            state[4]++
        } else return
        state[0] = percent.toLong()
        state[1] = nowMs
    }

    fun remainingMs(nowMs: Long): Long? {
        if (useNative && NativeApp.AVAILABLE) {
            val result = try { NativeApp.etaSessionRemaining(state,nowMs,learnedMsPerPercent != null) } catch (_: LinkageError) {-2L}
            if (result == -1L) return null
            if (result >= 0L) return result
        }
        val speed = msPerPercent?.takeIf { it.isFinite() && it > 0.0 } ?: return null
        if (nowMs < lastAt) return null
        if (lastPercent < 0 || (steps < MIN_STEPS && learnedMsPerPercent == null)) return null
        val left = speed * (100 - lastPercent) - (nowMs - lastAt)
        // Waiting longer than expected for the next percent: at least that one is still to come.
        return left.coerceAtLeast(if (lastPercent >= 100) 0.0 else speed).toLong()
    }

    /** Overflow-safe persisted absolute deadline, zero means unavailable. */
    fun endingAt(nowMs: Long): Long = remainingMs(nowMs)?.let { if (nowMs > Long.MAX_VALUE-it) Long.MAX_VALUE else nowMs+it } ?: 0L

    /** The average pace of a download that was followed for most of its way, else null. */
    fun observedMsPerPercent(): Double? {
        if (useNative && NativeApp.AVAILABLE) {
            val result = try { NativeApp.etaSessionObserved(state) } catch (_: LinkageError) {-1.0}
            if (result.isNaN()) return null
            if (result.isFinite() && result > 0) return result
        }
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
