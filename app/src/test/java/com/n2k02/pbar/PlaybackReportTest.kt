package com.n2k02.pbar

import org.junit.Assert.assertEquals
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
        assertTrue(report(10_000, 1_000).addsNothingTo(shown, 1_000, BAR))
        assertTrue(report(15_000, 6_000).addsNothingTo(shown, 6_020, BAR))
        assertTrue("small differences can't be seen", report(15_150, 6_000).addsNothingTo(shown, 6_000, BAR))
        assertTrue(report(14_850, 6_000).addsNothingTo(shown, 6_000, BAR))
        // Reported a moment ago or just now: only the place on the line counts.
        assertTrue(report(14_000, 5_000).addsNothingTo(shown, 6_000, BAR))
    }

    @Test fun smallDifferencesDoNotAddUp() {
        // Each report is further off than the one before, against what is shown.
        assertTrue(report(11_050, 2_000).addsNothingTo(shown, 2_000, BAR))
        assertTrue(report(12_120, 3_000).addsNothingTo(shown, 3_000, BAR))
        assertFalse(report(13_300, 4_000).addsNothingTo(shown, 4_000, BAR))
    }

    @Test fun whateverTheBarHasToFollowCounts() {
        assertFalse("nothing shown yet", report(10_000, 1_000).addsNothingTo(null, 1_000, BAR))
        assertFalse("a jump", report(90_000, 6_000).addsNothingTo(shown, 6_000, BAR))
        assertFalse("a pause", report(15_000, 6_000, moving = false, state = 2).addsNothingTo(shown, 6_000, BAR))
        assertFalse("another speed", report(15_000, 6_000, speed = 2f).addsNothingTo(shown, 6_000, BAR))
        assertFalse("the next song", report(15_000, 6_000, song = song.copy(title = "Next")).addsNothingTo(shown, 6_000, BAR))
        assertFalse("its length is known now", report(15_000, 6_000, song = song.copy(durationMs = 200_000)).addsNothingTo(shown, 6_000, BAR))
        assertFalse("another app", report(15_000, 6_000, app = "other").addsNothingTo(shown, 6_000, BAR))
    }

    @Test fun aSmallJumpInAShortClipIsSeen() {
        val clip = song.copy(durationMs = 20_000)
        val shown = report(5_000, 1_000, song = clip)
        // 200 ms are 11 pixels of this clip.
        assertFalse(report(7_200, 3_000, song = clip).addsNothingTo(shown, 3_000, BAR))
        assertFalse(report(6_970, 3_000, song = clip).addsNothingTo(shown, 3_000, BAR))
        assertTrue("less than a pixel", report(7_010, 3_000, song = clip).addsNothingTo(shown, 3_000, BAR))
    }

    @Test fun nothingLargerThanAPixelIsEverHidden() {
        for (minutes in listOf(1L, 3L, 4L)) {
            val pixel = minutes * 60_000.0 / BAR
            assertTrue(PlaybackReport.noticeableMs(minutes * 60_000, BAR) <= pixel)
        }
        // In a film a pixel is seconds; Home and the stored place still follow.
        assertEquals(250.0, PlaybackReport.noticeableMs(7_200_000, BAR), 0.0)
        assertEquals("length not known", 250.0, PlaybackReport.noticeableMs(0, BAR), 0.0)
        assertTrue(PlaybackReport.noticeableMs(20_000, 0) <= 250.0)
    }

    @Test fun aStandingBarStaysWhereItIs() {
        val paused = report(10_000, 1_000, moving = false, state = 6)
        assertTrue(report(10_000, 60_000, moving = false, state = 6).addsNothingTo(paused, 60_000, BAR))
        assertFalse(report(11_000, 60_000, moving = false, state = 6).addsNothingTo(paused, 60_000, BAR))
    }

    @Test fun doubleSpeedIsFollowed() {
        val fast = report(10_000, 1_000, speed = 2f)
        assertTrue(report(20_000, 6_000, speed = 2f).addsNothingTo(fast, 6_000, BAR))
        assertFalse(report(15_000, 6_000, speed = 2f).addsNothingTo(fast, 6_000, BAR))
    }

    private companion object { const val BAR = 1080 }
}
