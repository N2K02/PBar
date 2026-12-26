package com.n2k02.pbar

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Restores PBar after a reboot when startup is enabled, and after an app update unless it was quit. */
class PBarBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("pbar", Context.MODE_PRIVATE)
        when (intent.action) {
            // An update keeps PBar as it was: running stays running, Quit stays Quit.
            Intent.ACTION_MY_PACKAGE_REPLACED -> if (prefs.getBoolean("quit_requested", false)) return
            Intent.ACTION_BOOT_COMPLETED -> {
                if (!prefs.getBoolean("start_on_boot", true)) {
                    // Android binds the notification listener again after every restart, so
                    // leaving startup off needs the same stop as Quit. Opening PBar resumes it.
                    prefs.edit().putBoolean("quit_requested", true).putBoolean("overlay_enabled", false).apply()
                    PBarPowerRecovery.cancel(context)
                    context.sendBroadcast(Intent(ProgressNotificationListener.ACTION_QUIT).setPackage(context.packageName))
                    return
                }
            }
            else -> return
        }
        // An enabled boot preference explicitly opts back in after a device restart,
        // even if the previous session was stopped with Quit.
        prefs.edit().putBoolean("quit_requested", false).putBoolean("overlay_enabled", true).apply()
        if (PBarForegroundService.hasNotificationListenerAccess(context) && android.provider.Settings.canDrawOverlays(context)) {
            PBarPowerRecovery.schedule(context)
            PBarForegroundService.start(context)
        }
    }
}
