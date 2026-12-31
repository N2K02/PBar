package com.n2k02.pbar

import org.junit.Assert.*
import org.junit.Test

/** Synthetic native-load test runs against the actual signed release APK, without phone data. */
class NativeAppDeviceTest {
    @Test fun nativeKernelLoadsAndMatchesExpectedOutput() {
        assertTrue("native library must load in minified Android app", NativeApp.AVAILABLE)
        assertEquals(130.0, NativeApp.etaUpdate(100.0, 1000L, 5), 0.0)
        assertEquals(11500L, NativeApp.etaRemaining(200.0, 40, 500L))
        assertEquals(140.0, NativeApp.etaLearn(100.0, 200.0), 0.0)
        assertEquals(-1L, NativeApp.etaRemaining(1.0, 101, 0L))
    }
}
