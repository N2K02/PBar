package dev.n2k02.probe

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock

/**
 * `am start -n dev.n2k02.probe/.ProbeActivity --ei id 1 --ei percent 42 --es title File` posts a
 * notification; `--es song Name` starts a three-minute song without sound. With `--ez chatty true`
 * the player tells its place four times a second, a little off each time, as players in a web page do;
 * `--ei length 20000` makes it that long, and `--ei hop 200` jumps that far, once, after three seconds.
 * `--ei at 90000` starts it there and `--ez paused true` pauses it.
 */
class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("probe", "Probe", NotificationManager.IMPORTANCE_LOW))
        intent.getStringExtra("song")?.let {
            play(it)
            // A chatty player stays on the screen: Android stops the clock of apps that are put away.
            if (!intent.getBooleanExtra("chatty", false) && !intent.hasExtra("hop")) finish()
            return
        }
        val id = intent.getIntExtra("id", 0)
        val percent = intent.getIntExtra("percent", -1)
        if (id == 0) manager.cancelAll()
        else manager.notify(id, Notification.Builder(this, "probe")
            .setSmallIcon(dev.n2k02.probe.R.drawable.ic_stat_app)
            .setContentTitle(intent.getStringExtra("title"))
            .setContentText(intent.getStringExtra("text"))
            .setOngoing(percent >= 0)
            .apply { if (percent >= 0) setProgress(100, percent, false) }
            .build())
        finish()
    }

    private fun play(title: String) {
        val player = session ?: MediaSession(applicationContext, "probe").also { session = it }
        player.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, "Probe artist")
            .putLong(MediaMetadata.METADATA_KEY_DURATION, intent.getIntExtra("length", 180_000).toLong())
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,
                Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888))
            .build())
        clock.removeCallbacksAndMessages(null)
        val at = intent.getIntExtra("at", 0).toLong()
        val paused = intent.getBooleanExtra("paused", false)
        val began = SystemClock.elapsedRealtime()
        fun tell(off: Long) = player.setPlaybackState(PlaybackState.Builder().setState(
            if (paused) PlaybackState.STATE_PAUSED else PlaybackState.STATE_PLAYING,
            at + (if (paused) 0L else SystemClock.elapsedRealtime() - began) + off, 1f).build())
        tell(0L)
        player.isActive = true
        val hop = intent.getIntExtra("hop", 0).toLong()
        if (hop > 0) clock.postDelayed({ tell(hop) }, 3_000L)
        if (!paused && intent.getBooleanExtra("chatty", false)) {
            var count = 0
            clock.postDelayed(object : Runnable {
                override fun run() {
                    tell((count++ % 5) * 40L)
                    clock.postDelayed(this, 250L)
                }
            }, 250L)
        }
    }

    private companion object {
        /** Kept for the life of the process, like a real player's session. */
        var session: MediaSession? = null
        val clock = Handler(Looper.getMainLooper())
    }
}
