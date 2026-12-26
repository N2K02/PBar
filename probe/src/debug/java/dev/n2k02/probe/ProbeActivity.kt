package dev.n2k02.probe

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Bundle

/** `am start -n dev.n2k02.probe/.ProbeActivity --ei id 1 --ei percent 42 --es title File`. */
class ProbeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel("probe", "Probe", NotificationManager.IMPORTANCE_LOW))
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
}
