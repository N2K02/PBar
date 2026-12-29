package com.n2k02.pbar

import kotlin.math.abs

/** The song a player names, without its cover: each read of the whole thing copies the picture too. */
internal data class Song(val title: String?, val artist: String?, val durationMs: Long)

/** Where a player says it is. Between two reports the bar moves on by itself. */
internal data class PlaybackReport(
    val packageName: String,
    val song: Song?,
    val state: Int,
    val moving: Boolean,
    val speed: Float,
    val positionMs: Long,
    val atElapsed: Long,
) {
    private fun positionAt(now: Long): Double =
        positionMs + if (moving) (now - atElapsed).coerceAtLeast(0L) * speed.toDouble() else 0.0

    /**
     * Players repeat themselves, some of them several times a second. When the bar is already where
     * this report would put it, there is nothing to store, tell or draw. [barPixels] is the length of the
     * bar: in a short clip a quarter of a second is many pixels, so there every small jump counts.
     */
    fun addsNothingTo(shown: PlaybackReport?, now: Long, barPixels: Int): Boolean =
        shown != null && packageName == shown.packageName && song == shown.song && state == shown.state &&
            moving == shown.moving && speed == shown.speed &&
            abs(positionAt(now) - shown.positionAt(now)) < noticeableMs(song?.durationMs ?: 0L, barPixels)

    companion object {
        /** Never more than this, also where it is far less than a pixel. */
        const val NOTICEABLE_MS = 250.0

        /** One pixel of the bar. Measured from what is shown, so it can't add up. */
        fun noticeableMs(durationMs: Long, barPixels: Int): Double =
            if (durationMs <= 0L) NOTICEABLE_MS
            else (durationMs.toDouble() / barPixels.coerceAtLeast(1)).coerceAtMost(NOTICEABLE_MS)
    }
}
