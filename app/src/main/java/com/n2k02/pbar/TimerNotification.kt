package com.n2k02.pbar

/** A single checked parse of Android Clock's running-timer sort key. */
internal data class TimerNotification(val remainingMs: Long, val totalMs: Long, val percent: Int) {
    companion object {
        private const val MAX_KEY = 4096

        fun parse(key: String, native: Boolean = true): TimerNotification? {
            if (key.length > MAX_KEY) return null
            if (native && NativeApp.AVAILABLE) {
                val out = LongArray(3)
                val status = try { NativeApp.parseTimer(key, out) } catch (_: LinkageError) { -1 }
                if (status == 0) return null
                if (status == 1 && out[0] >= 0 && out[1] > 0 && out[2] in 0..100) {
                    return TimerNotification(out[0], out[1], out[2].toInt())
                }
            }
            if (!key.contains("RUNNING")) return null
            val fields = key.split('|')
            val remaining = fields.firstOrNull { it.contains('⏳') }?.substringAfter('⏳')?.let(::clock) ?: return null
            val total = fields.firstOrNull { it.contains('Σ') }?.substringAfter('Σ')?.let(::clock) ?: return null
            if (remaining < 0 || total <= 0) return null
            return TimerNotification(remaining, total, percent(remaining,total))
        }

        internal fun percent(remaining: Long, total: Long): Int {
            if (total <= 0L) return 0
            val elapsed = total - remaining.coerceIn(0,total)
            return (if (elapsed <= Long.MAX_VALUE / 100L) elapsed * 100L / total
                else java.math.BigInteger.valueOf(elapsed).multiply(java.math.BigInteger.valueOf(100L))
                    .divide(java.math.BigInteger.valueOf(total)).toLong()).toInt()
        }

        private fun clock(value: String): Long? {
            val parts = value.trim().split(':')
            if (parts.size !in 1..3) return null
            return try {
                var seconds = 0L
                for (part in parts) {
                    val component = part.toLongOrNull() ?: return null
                    seconds = Math.addExact(Math.multiplyExact(seconds, 60L), component)
                }
                Math.multiplyExact(seconds, 1000L)
            } catch (_: ArithmeticException) { null }
        }
    }
}
