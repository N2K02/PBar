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
        assertEquals(ReadProgress(100, false), read(max = 1, progress = Int.MAX_VALUE))
        assertEquals(ReadProgress(0, false), read(max = 1, progress = Int.MIN_VALUE))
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
    @Test fun nativeNotificationInferenceMatchesKotlinAcrossTextAndStructuredFields() {
        if (java.lang.Boolean.getBoolean("n2k02.native.required")) assertTrue(NativeApp.AVAILABLE)
        val texts = listOf("42%", "100 %", "250%, 7%", "01%", "5\u00a0%", "😀10%", "٢٠%", "no progress", "9\t%")
        val rng = java.util.Random(42)
        repeat(4000) {
            val max = listOf(0,1,100,Int.MAX_VALUE)[rng.nextInt(4)]
            val progress = rng.nextInt()
            val indeterminate = rng.nextBoolean()
            val ongoing = rng.nextBoolean()
            val category = rng.nextBoolean()
            val timer = rng.nextBoolean()
            val timerPercent = if (rng.nextBoolean()) rng.nextInt(200)-50 else null
            val fields = List(rng.nextInt(5)) { texts[rng.nextInt(texts.size)] }
            val expected = ProgressRules.read(max,progress,indeterminate,ongoing,category,ProgressRules.percentIn(fields),timer,timerPercent)
            assertEquals(expected,ProgressRules.readNotification(max,progress,indeterminate,ongoing,category,timer,timerPercent) { fields })
        }
        assertEquals(ReadProgress(50,false),ProgressRules.readNotification(100,50,false,true,false,false,null) { error("structured progress must not read text") })
        assertEquals(ReadProgress(42,false),ProgressRules.readNotification(0,0,false,true,false,false,null) { listOf("x".repeat(4097), "42%") })
    }
}
