package com.n2k02.pbar

import org.junit.Assert.*
import org.junit.Test

class TimerNotificationTest {
    @Test fun firstMarkerAndCheckedNumericBounds() {
        val cases = listOf(
            "RUNNING|⏳1:20|Σ2:00" to TimerNotification(80_000,120_000,33),
            "RUNNING|⏳0|Σ9223372036854775" to TimerNotification(0,9223372036854775000L,100),
            "RUNNING|⏳10|Σ5" to TimerNotification(10_000,5_000,0),
            "RUNNING|⏳١|Σ5" to TimerNotification(1000,5000,80),
            "RUNNING|⏳1:00|Σ0" to null,
            "RUNNING|⏳9223372036854775807|Σ5" to null,
            "RUNNING|⏳bad|⏳1|Σ5" to null,
            "STOPPED|⏳1|Σ5" to null,
            "RUNNING|⏳1:2:3:4|Σ5" to null,
            "x".repeat(4097) to null
        )
        for ((key, expected) in cases) {
            assertEquals(key, expected, TimerNotification.parse(key, native=false))
            assertEquals(key, expected, TimerNotification.parse(key, native=true))
        }
    }
    @Test fun tickPlanIsBatchedAndHandlesClockOverflow() {
        if(java.lang.Boolean.getBoolean("n2k02.native.required")) assertTrue(NativeApp.AVAILABLE)
        val rng=java.util.Random(77)
        repeat(10000) {
            val remaining=rng.nextLong()
            val anchor=rng.nextLong()
            val total=rng.nextLong()
            val now=rng.nextLong()
            val interactive=rng.nextBoolean()
            assertEquals(TimerTickPolicy.plan(remaining,anchor,total,now,interactive,false),
                TimerTickPolicy.plan(remaining,anchor,total,now,interactive,true))
        }
        val finished=TimerTickPolicy.plan(Long.MAX_VALUE,Long.MIN_VALUE,Long.MAX_VALUE,Long.MAX_VALUE)
        assertEquals(100,TimerTickPolicy.percent(finished))
        assertNull(TimerTickPolicy.delay(finished))
    }
    @Test fun randomTimerParityAndHostBenchmark() {
        if (java.lang.Boolean.getBoolean("n2k02.native.required")) assertTrue(NativeApp.AVAILABLE)
        val rng=java.util.Random(73)
        val keys=List(5000) {
            val total=1+rng.nextInt(86400)
            val rem=rng.nextInt(total+1)
            "RUNNING|example|⏳${rem/3600}:${rem/60%60}:${rem%60}|Σ${total/3600}:${total/60%60}:${total%60}"
        }
        for (key in keys) assertEquals(TimerNotification.parse(key,false),TimerNotification.parse(key,true))
        if (NativeApp.AVAILABLE) {
            fun run(native:Boolean): Long {
                var checksum=0L
                val start=System.nanoTime()
                repeat(5) { for(key in keys) checksum+=(TimerNotification.parse(key,native)?.percent ?: -1) }
                assertTrue(checksum>0L)
                return System.nanoTime()-start
            }
            repeat(2){run(false);run(true)}
            println("Timer host 25000 single parses Kotlin=${run(false)}ns Rust/JNI=${run(true)}ns (no physical battery claim)")
        }
    }
}
