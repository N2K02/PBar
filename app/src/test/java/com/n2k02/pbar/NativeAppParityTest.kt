package com.n2k02.pbar

import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

class NativeAppParityTest {
    @Test fun paceNumericsMatchKotlinForSyntheticTraces() {
        if (java.lang.Boolean.getBoolean("n2k02.native.required")) assertTrue("native library must load", NativeApp.AVAILABLE)
        assumeTrue(NativeApp.AVAILABLE)
        val rng = java.util.Random(42)
        repeat(10000) {
            val old = rng.nextDouble() * 10_000
            val elapsed = rng.nextInt(60_000).toLong() + 1
            val delta = rng.nextInt(100) + 1
            val percent = rng.nextInt(101)
            val step = elapsed.toDouble() / delta
            assertEquals(old * 0.7 + step * 0.3, NativeApp.etaUpdate(old, elapsed, delta), 0.0)
            val left = (old * (100 - percent) - elapsed).coerceAtLeast(if (percent >= 100) 0.0 else old).toLong()
            assertEquals(left, NativeApp.etaRemaining(old, percent, elapsed))
            assertEquals(old * 0.6 + step * 0.4, NativeApp.etaLearn(old, step), 0.0)
        }
        assertTrue(NativeApp.etaUpdate(Double.NaN, 1L, 1).isNaN())
        assertEquals(-1L, NativeApp.etaRemaining(1.0, 101, 0L))
    }
}
