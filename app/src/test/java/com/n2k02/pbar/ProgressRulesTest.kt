package com.n2k02.pbar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressRulesTest {
    private fun read(
        max: Int = 0, progress: Int = 0, indeterminate: Boolean = false, ongoing: Boolean = true,
        category: Boolean = false, text: Int? = null, timer: Boolean = false, timerPercent: Int? = null,
    ) = ProgressRules.read(max, progress, indeterminate, ongoing, category, text, timer, timerPercent)

    @Test fun readsNativeProgress() {
        assertEquals(ReadProgress(25, false), read(max = 200, progress = 50))
        assertEquals(ReadProgress(100, false), read(max = 100, progress = 250))
        assertEquals(ReadProgress(50, false), read(max = Int.MAX_VALUE, progress = Int.MAX_VALUE / 2 + 1))
    }

    @Test fun anIndeterminateBarIsNotZeroPercent() {
        assertEquals(ReadProgress(0, true), read(max = 100, progress = 0, indeterminate = true))
    }

    @Test fun aFinishedDownloadLeavesNoBar() {
        assertNull(read(max = 100, progress = 100, ongoing = false))
        assertNull(read(ongoing = false))
        assertEquals(ReadProgress(99, false), read(max = 100, progress = 99, ongoing = false))
    }

    @Test fun textPercentagesCountOnlyForRunningWork() {
        assertNull(read(ongoing = false, text = 50))
        assertEquals(ReadProgress(50, false), read(ongoing = true, text = 50))
        assertEquals(ReadProgress(50, false), read(ongoing = false, category = true, text = 50))
    }

    @Test fun timersKeepRunningWithoutKnownDurations() {
        assertEquals(ReadProgress(40, false), read(timer = true, timerPercent = 40))
        assertEquals(ReadProgress(0, true), read(timer = true))
    }

    @Test fun findsPercentagesInText() {
        assertEquals(42, ProgressRules.percentIn(listOf("File.zip", "42% of 1.2 GB")))
        assertEquals(100, ProgressRules.percentIn(listOf("100 %")))
        assertNull(ProgressRules.percentIn(listOf("250%", "no number")))
    }

    @Test fun playingMediaKeepsTheBar() {
        val media = CurrentSignal("", playingMedia = true, timer = false, live = false)
        assertFalse(SignalChoice.mayShow(media, "download", timer = false))
        assertFalse(SignalChoice.mayShow(media, "timer", timer = true))
    }

    @Test fun oneDownloadDoesNotPushOutAnother() {
        val first = CurrentSignal("first", playingMedia = false, timer = false, live = true)
        assertTrue(SignalChoice.mayShow(first, "first", timer = false))
        assertFalse(SignalChoice.mayShow(first, "second", timer = false))
        assertTrue(SignalChoice.mayShow(first, "timer", timer = true))
        assertTrue(SignalChoice.mayShow(first.copy(live = false), "second", timer = false))
        assertTrue(SignalChoice.mayShow(null, "second", timer = false))
        assertFalse(SignalChoice.mayShow(first.copy(key = "timer", timer = true), "second", timer = false))
    }

    @Test fun findsAppsWithoutOverridingTheUser() {
        val byDefault = setOf("browser")
        fun decide(source: String, dismissed: Set<String> = emptySet(), automatic: Boolean = true) =
            AppDiscovery.decide(source, byDefault, dismissed, automatic)
        assertEquals(AppDiscovery.Action.TRACK, decide("browser"))
        assertEquals(AppDiscovery.Action.SUGGEST, decide("browser", automatic = false))
        assertEquals(AppDiscovery.Action.SUGGEST, decide("switched.off"))
        assertEquals(AppDiscovery.Action.NOTHING, decide("switched.off", dismissed = setOf("switched.off")))
        assertEquals(AppDiscovery.Action.NOTHING, decide("com.android.systemui"))
    }
}
