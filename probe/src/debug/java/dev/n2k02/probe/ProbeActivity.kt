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

/**
 * `am start -n dev.n2k02.probe/.ProbeActivity --ei id 1 --ei percent 42 --es title File` posts a
 * notification; `--es song Name` starts a three-minute song without sound.
 */
class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("probe", "Probe", NotificationManager.IMPORTANCE_LOW))
        intent.getStringExtra("song")?.let {
            play(it)
            finish()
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
            .putLong(MediaMetadata.METADATA_KEY_DURATION, 180_000L)
            .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART,
                Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888))
            .build())
        player.setPlaybackState(PlaybackState.Builder()
            .setState(PlaybackState.STATE_PLAYING, 0L, 1f).build())
        player.isActive = true
    }

    private companion object {
        /** Kept for the life of the process, like a real player's session. */
        var session: MediaSession? = null
    }
}
