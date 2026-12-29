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
     * this report would put it, there is nothing to store, tell or draw.
     */
    fun addsNothingTo(shown: PlaybackReport?, now: Long): Boolean =
        shown != null && packageName == shown.packageName && song == shown.song && state == shown.state &&
            moving == shown.moving && speed == shown.speed &&
            abs(positionAt(now) - shown.positionAt(now)) < NOTICEABLE_MS

    companion object {
        /** About two pixels in a song of three minutes. Measured from what is shown, so it can't add up. */
        const val NOTICEABLE_MS = 250.0
    }
}
