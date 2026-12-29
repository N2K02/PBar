package com.n2k02.pbar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackReportTest {
    private val song = Song("Song", "Artist", 180_000L)
    private fun report(
        position: Long, at: Long, moving: Boolean = true, speed: Float = 1f, state: Int = 3,
        song: Song? = this.song, app: String = "player",
    ) = PlaybackReport(app, song, state, moving, speed, position, at)

    private val shown = report(position = 10_000, at = 1_000)

    @Test fun aPlayerThatRepeatsItselfAddsNothing() {
        assertTrue(report(10_000, 1_000).addsNothingTo(shown, 1_000))
        assertTrue(report(15_000, 6_000).addsNothingTo(shown, 6_020))
        assertTrue("small differences can't be seen", report(15_200, 6_000).addsNothingTo(shown, 6_000))
        assertTrue(report(14_800, 6_000).addsNothingTo(shown, 6_000))
        // Reported a moment ago or just now: only the place on the line counts.
        assertTrue(report(14_000, 5_000).addsNothingTo(shown, 6_000))
    }

    @Test fun smallDifferencesDoNotAddUp() {
        // Each report is 100 ms further off than the one before, against what is shown.
        assertTrue(report(11_100, 2_000).addsNothingTo(shown, 2_000))
        assertTrue(report(12_200, 3_000).addsNothingTo(shown, 3_000))
        assertFalse(report(13_300, 4_000).addsNothingTo(shown, 4_000))
    }

    @Test fun whateverTheBarHasToFollowCounts() {
        assertFalse("nothing shown yet", report(10_000, 1_000).addsNothingTo(null, 1_000))
        assertFalse("a jump", report(90_000, 6_000).addsNothingTo(shown, 6_000))
        assertFalse("a pause", report(15_000, 6_000, moving = false, state = 2).addsNothingTo(shown, 6_000))
        assertFalse("another speed", report(15_000, 6_000, speed = 2f).addsNothingTo(shown, 6_000))
        assertFalse("the next song", report(15_000, 6_000, song = song.copy(title = "Next")).addsNothingTo(shown, 6_000))
        assertFalse("its length is known now", report(15_000, 6_000, song = song.copy(durationMs = 200_000)).addsNothingTo(shown, 6_000))
        assertFalse("another app", report(15_000, 6_000, app = "other").addsNothingTo(shown, 6_000))
    }

    @Test fun aStandingBarStaysWhereItIs() {
        val paused = report(10_000, 1_000, moving = false, state = 6)
        assertTrue(report(10_000, 60_000, moving = false, state = 6).addsNothingTo(paused, 60_000))
        assertFalse(report(11_000, 60_000, moving = false, state = 6).addsNothingTo(paused, 60_000))
    }

    @Test fun doubleSpeedIsFollowed() {
        val fast = report(10_000, 1_000, speed = 2f)
        assertTrue(report(20_000, 6_000, speed = 2f).addsNothingTo(fast, 6_000))
        assertFalse(report(15_000, 6_000, speed = 2f).addsNothingTo(fast, 6_000))
    }
}
