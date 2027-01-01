package com.n2k02.pbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressEtaTest {
    @Test fun estimatesASteadyDownload() {
        val eta = ProgressEta()
        for (percent in 0..20) eta.add(percent * 1_000L, percent)
        assertEquals(80_000L, eta.remainingMs(20_000L))
        assertEquals(79_500L, eta.remainingMs(20_500L))
    }

    @Test fun waitsForEvidenceUnlessTheAppIsKnown() {
        val unknown = ProgressEta()
        unknown.add(0L, 1)
        unknown.add(1_000L, 2)
        assertNull(unknown.remainingMs(1_000L))
        val known = ProgressEta(learnedMsPerPercent = 2_000.0)
        known.add(0L, 0)
        assertEquals(200_000L, known.remainingMs(0L))
    }

    @Test fun followsASlowingConnection() {
        val eta = ProgressEta()
        for (percent in 0..10) eta.add(percent * 1_000L, percent)
        val before = eta.remainingMs(10_000L)!!
        for (step in 1..10) eta.add(10_000L + step * 5_000L, 10 + step)
        assertTrue(eta.remainingMs(60_000L)!! > before * 3)
    }

    @Test fun aStalledDownloadNeverShowsNothingLeft() {
        val eta = ProgressEta()
        for (percent in 0..10) eta.add(percent * 1_000L, percent)
        assertEquals(1_000L, eta.remainingMs(3_600_000L))
    }

    @Test fun aNewFileUnderTheSameNotificationStartsOver() {
        val eta = ProgressEta()
        for (percent in 0..90) eta.add(percent * 1_000L, percent)
        assertNotNull(eta.observedMsPerPercent())
        eta.add(100_000L, 0)
        assertNull(eta.remainingMs(100_000L))
        assertNull(eta.observedMsPerPercent())
    }

    @Test fun learnsThePaceOfDownloadsItFollowed() {
        val eta = ProgressEta()
        for (percent in 20..95) eta.add(percent * 500L, percent)
        assertEquals(500.0, eta.observedMsPerPercent()!!, 0.001)
        assertEquals(500.0, ProgressEta.learn(null, 500.0), 0.001)
        assertEquals(800.0, ProgressEta.learn(1_000.0, 500.0), 0.001)
        assertEquals(500.0, ProgressEta.learn(Double.NaN, 500.0), 0.001)
    }

    @Test fun writesTimesPeopleCanRead() {
        assertEquals("Less than a minute left", TimeText.left(59_000L))
        assertEquals("About 5 min left", TimeText.left(5 * 60_000L))
        assertEquals("About 2 h left", TimeText.left(115 * 60_000L))
        assertEquals("UPDATED JUST NOW", TimeText.ago(59_999L))
        assertEquals("UPDATED 2 MIN AGO", TimeText.ago(125_000L))
        assertEquals("UPDATED 3 H AGO", TimeText.ago(3 * 3_600_000L))
        assertEquals("3:07", TimeText.clock(187_000L))
        assertEquals("1:02:45", TimeText.clock(3_765_000L))
        assertEquals("0:00", TimeText.clock(-5L))
    }

    @Test fun malformedLearnedPaceAndClockCannotPoisonFreshEstimate() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0, 0.0)) {
            val eta = ProgressEta(bad)
            eta.add(0,0)
            assertNull(eta.remainingMs(0))
            eta.add(1_000,1); eta.add(2_000,2); eta.add(3_000,3)
            assertEquals(97_000L,eta.remainingMs(3_000))
            eta.add(4_000,101)
            assertEquals(96_000L,eta.remainingMs(4_000))
            assertNull(eta.remainingMs(1_000))
            eta.add(500,4)
            assertNull(eta.remainingMs(500))
        }
        assertEquals(100.0,ProgressEta.learn(100.0,Double.NaN),0.0)
        assertTrue(ProgressEta.learn(null,-1.0).isNaN())
    }
    @Test fun nativeSessionMatchesPortableAcrossRestartsAndStalls() {
        if (java.lang.Boolean.getBoolean("n2k02.native.required")) assertTrue(NativeApp.AVAILABLE)
        val random = java.util.Random(139)
        for (seed in listOf(null, 1000.0, Double.NaN, Double.MAX_VALUE)) {
            val a = ProgressEta(seed)
            val b = ProgressEta(seed, useNative = false)
            var now = 0L
            var percent = 0
            repeat(10_000) {
                when(random.nextInt(15)) {
                    0 -> now = 0
                    1 -> percent = -1
                    2 -> percent = 101
                    3 -> percent = 0
                    else -> { now += random.nextInt(2000); percent = (percent + random.nextInt(4)).coerceIn(0,100) }
                }
                a.add(now,percent); b.add(now,percent)
                assertEquals(b.remainingMs(now),a.remainingMs(now))
                assertEquals(b.endingAt(now),a.endingAt(now))
                assertEquals(b.observedMsPerPercent(),a.observedMsPerPercent())
            }
        }
    }
}
