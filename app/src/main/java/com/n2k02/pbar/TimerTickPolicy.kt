package com.n2k02.pbar

/** Timer overlay animates independently. One bounded plan owns the next
 * whole-percent update and scheduling delay; Android keeps the handler/lifecycle. */
internal object TimerTickPolicy {
    fun remainingAt(anchorRemaining: Long, anchorElapsed: Long, now: Long): Long {
        val elapsed = when {
            now <= anchorElapsed -> 0L
            anchorElapsed < 0 && now > Long.MAX_VALUE + anchorElapsed -> Long.MAX_VALUE
            else -> now - anchorElapsed
        }
        return (anchorRemaining.coerceAtLeast(0L) - elapsed).coerceAtLeast(0L)
    }

    fun plan(anchorRemaining:Long, anchorElapsed:Long, total:Long, now:Long,
             interactive:Boolean=true, native:Boolean=true): Long {
        if (native && NativeApp.AVAILABLE) {
            val result = try { NativeApp.planTimerTick(anchorRemaining,anchorElapsed,total,now,interactive) }
                catch (_: LinkageError) { -1L }
            if (result >= 0L) return result
        }
        val remaining=remainingAt(anchorRemaining,anchorElapsed,now)
        val percent=TimerNotification.percent(remaining,total)
        val next=if(!interactive || remaining<=0 || total<=0) -1 else {
            val elapsed=total-remaining.coerceAtMost(total)
            val nextBoundary=total.toDouble()*(percent.coerceAtMost(99)+1)/100.0
            (nextBoundary-elapsed).toLong().coerceIn(1000L,30_000L).toInt()
        }
        return (percent.toLong() shl 32) or (next.toLong() and 0xffffffffL)
    }
    fun percent(plan:Long):Int=(plan ushr 32).toInt()
    fun delay(plan:Long):Long?=plan.toInt().takeIf{it>=0}?.toLong()
    fun nextReportDelayMs(remainingMs: Long, totalMs: Long, interactive: Boolean = true): Long? =
        delay(plan(remainingMs,0,totalMs,0,interactive))
}
