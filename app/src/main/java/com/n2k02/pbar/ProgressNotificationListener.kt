package com.n2k02.pbar

import android.app.Notification
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class ProgressNotificationListener : NotificationListenerService() {
    private lateinit var mediaSessions: MediaSessionManager
    // One controller + callback per media session, keyed by session token. getActiveSessions()
    // returns brand-new MediaController objects on every call, so keying by the object made every
    // refresh unregister and re-register every callback.
    private val registeredControllers = mutableMapOf<MediaSession.Token, FollowedSession>()
    /** What the bar shows of a player now; null when it shows something else or nothing. */
    private var shownReport: PlaybackReport? = null
    private var lastActiveTokens: Set<MediaSession.Token> = emptySet()
    private val notificationControllers = mutableMapOf<String, MediaController>()
    /** Keys of notifications that show running progress now, and the pace of each. */
    private val activeProgress = mutableSetOf<String>()
    private val etas = mutableMapOf<String, ProgressEta>()
    // The overlay lives here because Android binds and restarts this service itself.
    private var overlayController: OverlayController? = null
    private val progressHandler = Handler(Looper.getMainLooper())
    private val timerHandler = Handler(Looper.getMainLooper())
    private var timerPackage = ""
    private var timerRemainingAtStart = 0L
    private var timerTotalMs = 0L
    private var timerStartElapsed = 0L
    private val timerTicker = object : Runnable {
        override fun run() {
            if (!refreshGate.interactive) return
            val remaining = TimerTickPolicy.remainingAt(timerRemainingAtStart, timerStartElapsed, SystemClock.elapsedRealtime())
            val total = timerTotalMs
            val percent = if (total > 0L) (((total - remaining).coerceIn(0L, total) * 100L) / total).toInt() else 0
            val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
            if (isQuitRequested() ||
                prefs.getString("signal_package", null) != timerPackage ||
                !prefs.getBoolean("signal_timer", false)) {
                stopTimerTicker()
                return
            }
            // IndicatorView interpolates timer progress independently. Update
            // preferences/broadcast only when the visible whole percent changes.
            if (percent != prefs.getInt("signal_progress", -1)) {
                prefs.edit().putInt("signal_progress", percent)
                    .putBoolean("signal_indeterminate", false).apply()
                sendBroadcast(Intent(ACTION_SIGNAL).setPackage(packageName))
            }
            val next = TimerTickPolicy.nextReportDelayMs(remaining, total, refreshGate.interactive)
            if (next != null) timerHandler.postDelayed(this, next)
            else stopTimerTicker()
        }
    }
    // Errors are kept so the Home screen can show why Android reported no sessions,
    // instead of silently treating a failed query as "no sessions".
    private var sessionQueryError = ""
    private var sessionSetupError = ""
    private var refreshReceiverRegistered = false
    private val refreshReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == ACTION_QUIT) {
                stopForQuit()
                return
            }
            val action = intent?.action
            if (action == Intent.ACTION_SCREEN_OFF) {
                refreshGate.screenOff()
                // Preserve the elapsed-time anchor, but never poll it while display is dark.
                timerHandler.removeCallbacks(timerTicker)
                return
            }
            if (action == Intent.ACTION_SCREEN_ON) {
                if (refreshGate.screenOn() && !isQuitRequested() && ::mediaSessions.isInitialized)
                    refreshMediaSessions(currentMediaControllers())
                if (timerPackage.isNotEmpty() && !isQuitRequested()) {
                    timerHandler.removeCallbacks(timerTicker)
                    timerTicker.run()
                }
                return
            }
            if (action == Intent.ACTION_POWER_CONNECTED ||
                action == Intent.ACTION_BATTERY_OKAY ||
                action == PowerManager.ACTION_POWER_SAVE_MODE_CHANGED) {
                if (!isQuitRequested() && PBarPowerRecovery.shouldRestore(this@ProgressNotificationListener)) {
                    PBarPowerRecovery.restore(this@ProgressNotificationListener)
                    overlayController?.render()
                    requestRefresh()
                }
                return
            }
            // Sent by "Refresh status"; never resume timers after explicit Quit.
            if (!isQuitRequested() && ::mediaSessions.isInitialized)
                refreshMediaSessions(currentMediaControllers())
        }
    }
    // Media position is extrapolated in IndicatorView from PlaybackState's timestamp.
    // A per-second full MediaSession query was redundant with media callbacks and
    // caused unnecessary preferences writes, notification scans and broadcasts.
    private var refreshScheduled = false
    // Nobody sees the bar while the screen is off; one refresh when it comes back is enough.
    private val refreshGate = RefreshGate()
    private val refreshRunnable = Runnable {
        refreshScheduled = false
        if (!isQuitRequested() && ::mediaSessions.isInitialized)
            refreshMediaSessions(currentMediaControllers())
    }

    /** Coalesce ranking/media callback bursts without postponing refresh forever. */
    private fun requestRefresh() {
        if (isQuitRequested() || refreshScheduled) return
        if (!refreshGate.mayRun()) return
        refreshScheduled = true
        progressHandler.postDelayed(refreshRunnable, 100L)
    }

    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
        refreshMediaSessions((controllers.orEmpty() + notificationControllers.values).distinctBy { it.sessionToken })
    }

    private fun isQuitRequested(): Boolean =
        getSharedPreferences("pbar", MODE_PRIVATE).getBoolean("quit_requested", false)

    /** Release all active work both on Quit and on transient OS disconnection. */
    private fun releaseResources() {
        progressHandler.removeCallbacksAndMessages(null)
        timerHandler.removeCallbacksAndMessages(null)
        refreshScheduled = false
        unregisterRefreshReceiver()
        overlayController?.stop()
        overlayController = null
        registeredControllers.values.forEach { followed ->
            followed.callback?.let { callback -> runCatching { followed.controller.unregisterCallback(callback) } }
        }
        registeredControllers.clear()
        notificationControllers.clear()
        activeProgress.clear()
        etas.clear()
        lastActiveTokens = emptySet()
        shownReport = null
        timerPackage = ""
        if (::mediaSessions.isInitialized)
            runCatching { mediaSessions.removeOnActiveSessionsChangedListener(sessionsChanged) }
        isConnectedInProcess = false
        getSharedPreferences("pbar", MODE_PRIVATE).edit()
            .putBoolean("diagnostic_listener_connected", false).apply()
    }

    /** Explicit Quit also unbinds the OS listener; no automatic reconnect. */
    private fun stopForQuit() {
        PBarPowerRecovery.cancel(this)
        releaseResources()
        runCatching { requestUnbind() }
    }

    override fun onListenerConnected() {
        if (isQuitRequested()) { stopForQuit(); return }
        isConnectedInProcess = true
        refreshGate.start((getSystemService(POWER_SERVICE) as PowerManager).isInteractive)
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        prefs.edit().putBoolean("diagnostic_listener_connected", true)
            .putLong("diagnostic_listener_connected_at", System.currentTimeMillis()).apply()
        seedDefaultIgnoredPackages(prefs)
        // Start the overlay first so it still works if media-session setup below fails.
        overlayController = (overlayController ?: OverlayController(this)).also { it.start() }
        PBarPowerRecovery.schedule(this)
        mediaSessions = getSystemService(MEDIA_SESSION_SERVICE) as MediaSessionManager
        if (!refreshReceiverRegistered) {
            val filter = IntentFilter(ACTION_REFRESH).apply {
                addAction(ACTION_QUIT)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_POWER_CONNECTED)
                addAction(Intent.ACTION_BATTERY_OKAY)
                addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            }
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(refreshReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(refreshReceiver, filter)
            refreshReceiverRegistered = true
        }
        sessionSetupError = ""
        runCatching {
            mediaSessions.addOnActiveSessionsChangedListener(sessionsChanged, ComponentName(this, ProgressNotificationListener::class.java))
        }.onFailure { error ->
            sessionSetupError = "listener setup: " + error.javaClass.simpleName + ": " + (error.message ?: "no details")
        }
        runCatching {
            postedNotifications().forEach(::consume)
        }
        // Always run a first query, even if registering the change listener failed above.
        refreshMediaSessions(currentMediaControllers())
    }

    /**
     * System UI posts battery/charging notifications whose text contains a percentage ("8%").
     * Those were read as a download and left a bar stuck on screen, so they are ignored by
     * default. This runs once; the apps stay in the Apps list so they can be turned back on.
     */
    private fun seedDefaultIgnoredPackages(prefs: android.content.SharedPreferences) {
        if (prefs.getBoolean("default_ignored_v1", false)) return
        val ignored = prefs.getStringSet("ignored_packages", emptySet()).orEmpty().toMutableSet()
        ignored.addAll(DEFAULT_IGNORED_PACKAGES)
        prefs.edit().putStringSet("ignored_packages", ignored).putBoolean("default_ignored_v1", true).apply()
    }

    private fun queryActiveSessions(): List<MediaController> {
        if (!::mediaSessions.isInitialized) return emptyList()
        return runCatching {
            mediaSessions.getActiveSessions(ComponentName(this, ProgressNotificationListener::class.java))
        }.onSuccess { sessions ->
            sessionQueryError = ""
            lastActiveTokens = sessions.map { it.sessionToken }.toSet()
        }.onFailure {
            sessionQueryError = "session query: " + it.javaClass.simpleName + ": " + (it.message ?: "no details")
            lastActiveTokens = emptySet()
        }.getOrDefault(emptyList())
    }

    private fun currentMediaControllers(): List<MediaController> {
        // With the screen off refreshMediaSessions does nothing, so don't ask Android either.
        if (!refreshGate.mayRun()) return emptyList()
        return (queryActiveSessions() + notificationControllers.values).distinctBy { it.sessionToken }
    }

    @Suppress("DEPRECATION")
    private fun rememberNotificationSession(sbn: StatusBarNotification) {
        val extras = sbn.notification.extras ?: return
        val token = extras.getParcelable<MediaSession.Token>(Notification.EXTRA_MEDIA_SESSION) ?: return
        runCatching { MediaController(this, token) }.getOrNull()?.let { controller ->
            notificationControllers[sbn.key] = controller
        }
    }

    /** Never let a failure while reading sessions take the listener down; surface it instead. */
    private fun refreshMediaSessions(incoming: List<MediaController>) {
        if (!refreshGate.mayRun()) return
        runCatching { refreshMediaSessionsUnsafe(incoming) }.onFailure { error ->
            getSharedPreferences("pbar", MODE_PRIVATE).edit()
                .putString("diagnostic_session_error", "refresh failed: " + error.javaClass.simpleName + ": " + (error.message ?: "no details"))
                .apply()
        }
    }

    private fun playbackStateName(state: Int?): String = when (state) {
        null -> "none published"
        PlaybackState.STATE_NONE -> "none (0)"
        PlaybackState.STATE_STOPPED -> "stopped"
        PlaybackState.STATE_PAUSED -> "paused"
        PlaybackState.STATE_PLAYING -> "playing"
        PlaybackState.STATE_FAST_FORWARDING -> "fast-forwarding"
        PlaybackState.STATE_REWINDING -> "rewinding"
        PlaybackState.STATE_BUFFERING -> "buffering"
        PlaybackState.STATE_ERROR -> "error"
        else -> "state $state"
    }

    /** Lists the media/progress notifications currently posted, so lookups can be checked by eye. */
    private fun notificationProbe(): String = runCatching {
        postedNotifications()
            .filter { !isIgnoredPackage(it.packageName) && (isMediaNotification(it) || isIndicatorNotification(it)) }
            .take(6)
            .joinToString("\n") { sbn ->
                val kind = if (isMediaNotification(sbn)) {
                    val hasToken = sbn.notification.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true
                    "media notification (" + (if (hasToken) "has" else "no") + " session token)"
                } else "progress notification"
                sbn.packageName + ": " + kind
            }
            .ifBlank { "No media or progress notifications are posted right now" }
    }.getOrElse { "Could not read notifications: " + it.javaClass.simpleName }

    private fun refreshMediaSessionsUnsafe(incoming: List<MediaController>) {
        val fresh = incoming.distinctBy { it.sessionToken }
        val tokens = fresh.map { it.sessionToken }.toSet()
        registeredControllers.keys.filter { it !in tokens }.forEach { token ->
            registeredControllers.remove(token)?.let { followed ->
                followed.callback?.let { callback -> runCatching { followed.controller.unregisterCallback(callback) } }
            }
        }
        // Reuse the already-registered controller for a session; only register new sessions.
        val sessions = fresh.map { candidate ->
            registeredControllers[candidate.sessionToken] ?: run {
                val followed = FollowedSession(candidate)
                val callback = object : MediaController.Callback() {
                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        if (state == null || !alreadyShown(followed.report(state))) requestRefresh()
                    }
                    override fun onMetadataChanged(metadata: android.media.MediaMetadata?) {
                        followed.songChanged(metadata)
                        requestRefresh()
                    }
                    override fun onSessionDestroyed() {
                        // A destroyed session left behind by an old notification would otherwise
                        // linger as a dead "no state" entry until that notification is removed.
                        notificationControllers.entries.removeAll { it.value.sessionToken == candidate.sessionToken }
                        requestRefresh()
                    }
                }
                followed.callback = callback
                followed.hearsChanges = runCatching { candidate.registerCallback(callback, progressHandler) }.isSuccess
                registeredControllers[candidate.sessionToken] = followed
                followed
            }
        }.map(::MediaSnapshot)
        sessions.forEach { rememberSourcePackage(it.packageName) }
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        // Only Home shows these details, and collecting them reads every posted notification.
        if (homeVisible) writeTrackingDetails(sessions, prefs)
        // Only active playback should create a media progress overlay. A paused
        // media session often remains registered for a long time after playback stops.
        val playingCandidates = sessions.filter { session ->
            prefs.getBoolean("show_for_media", true) &&
                (!isIgnoredPackage(session.packageName) || discoverPlayer(session, prefs)) && when (session.state?.state) {
                PlaybackState.STATE_PLAYING, PlaybackState.STATE_BUFFERING,
                PlaybackState.STATE_FAST_FORWARDING, PlaybackState.STATE_REWINDING -> true
                else -> false
            }
        }
        // Prefer a session that exposes usable timing data; stale browser/system
        // sessions can otherwise win and leave the indicator apparently stuck.
        val playing = playingCandidates.firstOrNull { it.durationMs > 0L && (it.state?.position ?: -1L) >= 0L }
            ?: playingCandidates.firstOrNull()
        if (playing != null) {
            val state = playing.state
            val report = state?.let(playing.followed::report)
            if (report != null && alreadyShown(report)) return
            shownReport = report
            val duration = playing.durationMs
            val position = state?.position ?: 0L
            val estimatedPosition = if (state?.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0L) position + ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime) * state.playbackSpeed).toLong() else position
            val percent = if (duration > 0L) ((estimatedPosition.coerceIn(0L, duration) * 100L) / duration).toInt() else 0
            prefs.edit()
                .putBoolean("has_signal", true)
                .putBoolean("signal_media", true)
                .putBoolean("signal_playing", state?.state == PlaybackState.STATE_PLAYING || state?.state == PlaybackState.STATE_FAST_FORWARDING || state?.state == PlaybackState.STATE_REWINDING)
                .putFloat("signal_speed", state?.playbackSpeed ?: 1f)
                .putBoolean("signal_timer", false)
                .putBoolean("signal_download", false)
                .putBoolean("signal_indeterminate", duration <= 0L)
                .putInt("signal_progress", percent)
                .putLong("signal_duration", duration)
                .putLong("signal_position", estimatedPosition.coerceAtLeast(0L))
                // Use the player's original position timestamp for frame-accurate overlay
                // interpolation; the estimated position above is for Home diagnostics.
                .putLong("signal_raw_position", position.coerceAtLeast(0L))
                .putLong("signal_anchor_elapsed", state?.lastPositionUpdateTime?.takeIf { it > 0L } ?: 0L)
                .putInt("signal_color", 0)
                .putString("signal_key", "")
                .putLong("signal_ends_elapsed", 0L)
                .putString("signal_package", playing.packageName)
                .putString("signal_title", playing.song?.title ?: playing.packageName)
                .putString("signal_text", playing.song?.artist.orEmpty())
                .putLong("signal_updated", System.currentTimeMillis())
                .apply()
            sendBroadcast(android.content.Intent(ACTION_SIGNAL).setPackage(packageName))
        } else {
            // A paused/finished media session must not keep the overlay visible.
            // Preserve genuinely active timer/download progress notifications only.
            val pausedMediaPackages = sessions.filter { session ->
                session.state?.state == PlaybackState.STATE_PAUSED ||
                    session.state?.state == PlaybackState.STATE_STOPPED ||
                    session.state?.state == PlaybackState.STATE_NONE
            }.map { it.packageName }.toSet()
            val remainingSignals = postedNotifications().filter { notification ->
                !isIgnoredPackage(notification.packageName) &&
                    notification.packageName !in pausedMediaPackages &&
                    !isMediaNotification(notification) &&
                    isIndicatorNotification(notification)
            }
            // Playback has stopped, so the media signal may give way to a download or timer.
            if (remainingSignals.isEmpty() || prefs.getBoolean("signal_media", false)) clearSignal(prefs)
            remainingSignals.forEach(::consume)
        }
    }

    /** A song or episode in an app that PBar ignored by default; short clips and calls don't count. */
    private fun discoverPlayer(session: MediaSnapshot, prefs: android.content.SharedPreferences): Boolean {
        val source = session.packageName
        if (session.state?.state != PlaybackState.STATE_PLAYING) return false
        if (source !in prefs.getStringSet("ignored_by_default", emptySet()).orEmpty()) return false
        val named = !session.song?.artist.isNullOrBlank()
        return named && session.durationMs >= 60_000L && discover(source, prefs)
    }

    /** The bar, or Home while it is open, already says what [report] says. */
    private fun alreadyShown(report: PlaybackReport): Boolean {
        if (homeVisible ||
            !report.addsNothingTo(shownReport, SystemClock.elapsedRealtime(), resources.displayMetrics.widthPixels)) return false
        // A download, a timer or a change in the settings can have taken the bar since.
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        return prefs.getBoolean("has_signal", false) && prefs.getBoolean("signal_media", false) &&
            prefs.getString("signal_package", null) == report.packageName
    }

    /** One player and what it last named as its song. */
    private class FollowedSession(val controller: MediaController) {
        var callback: MediaController.Callback? = null
        /** False when Android refused the callback: then the song has to be asked for each time. */
        var hearsChanges = false
        private var song: Song? = null
        private var songKnown = false

        fun songChanged(metadata: android.media.MediaMetadata?) {
            song = metadata?.let {
                Song(
                    it.getString(android.media.MediaMetadata.METADATA_KEY_TITLE),
                    it.getString(android.media.MediaMetadata.METADATA_KEY_ARTIST),
                    it.getLong(android.media.MediaMetadata.METADATA_KEY_DURATION),
                )
            }
            songKnown = hearsChanges
        }

        fun song(): Song? {
            if (!songKnown) songChanged(controller.metadata)
            return song
        }

        fun report(state: PlaybackState) = PlaybackReport(
            controller.packageName, song(), state.state,
            moving = state.state == PlaybackState.STATE_PLAYING ||
                state.state == PlaybackState.STATE_FAST_FORWARDING || state.state == PlaybackState.STATE_REWINDING,
            speed = state.playbackSpeed, positionMs = state.position,
            atElapsed = state.lastPositionUpdateTime.takeIf { it > 0L } ?: SystemClock.elapsedRealtime(),
        )
    }

    /** One look at a session. Each question to a controller asks its app again. */
    private class MediaSnapshot(val followed: FollowedSession) {
        val token: MediaSession.Token = followed.controller.sessionToken
        val packageName: String = followed.controller.packageName
        val state: PlaybackState? = followed.controller.playbackState
        val song: Song? get() = followed.song()
        val durationMs: Long get() = song?.durationMs ?: 0L
    }

    private fun writeTrackingDetails(sessions: List<MediaSnapshot>, prefs: android.content.SharedPreferences) {
        val summary = sessions.take(8).joinToString("\n") { session ->
            val source = if (session.token in lastActiveTokens) "active session" else "from notification"
            session.packageName + " [" + source + "] state: " + playbackStateName(session.state?.state) +
                ", position " + (session.state?.position ?: -1L) + " ms, duration " + session.durationMs + " ms"
        }.ifBlank { "No active media sessions returned by Android" }
        prefs.edit()
            .putInt("diagnostic_session_count", sessions.size)
            .putString("diagnostic_session_summary", summary)
            .putString("diagnostic_notification_summary", notificationProbe())
            .putString("diagnostic_session_error", listOf(sessionSetupError, sessionQueryError).filter { it.isNotBlank() }.joinToString(" | "))
            .putLong("diagnostic_last_session_check", System.currentTimeMillis())
            .apply()
    }

    private fun unregisterRefreshReceiver() {
        if (refreshReceiverRegistered) {
            runCatching { unregisterReceiver(refreshReceiver) }
            refreshReceiverRegistered = false
        }
    }

    override fun onListenerDisconnected() {
        releaseResources()
        // Rebind only after cleanup; a new listener connection rebuilds state.
        if (!isQuitRequested())
            runCatching { NotificationListenerService.requestRebind(ComponentName(this, ProgressNotificationListener::class.java)) }
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        releaseResources()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (!isQuitRequested()) consume(sbn)
    }
    override fun onNotificationRankingUpdate(rankingMap: RankingMap?) {
        // Ranking updates fire constantly. Re-consuming every notification here ran a full media
        // session query per media notification and let a download overwrite an active media signal.
        // One coalesced refresh covers it (it re-reads remaining progress notifications itself).
        requestRefresh()
    }

    private fun consume(sbn: StatusBarNotification) {
        rememberSourcePackage(sbn.packageName)
        if (isMediaNotification(sbn)) {
            // The media branch below performs exactly one session refresh.
            rememberNotificationSession(sbn)
        }
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        if (isIgnoredPackage(sbn.packageName)) {
            val realWork = !isMediaNotification(sbn) && (isGoogleTimerNotification(sbn) ||
                (sbn.isOngoing && (sbn.notification?.extras?.getInt(Notification.EXTRA_PROGRESS_MAX, 0) ?: 0) > 0))
            if (!realWork || !discover(sbn.packageName, prefs)) {
                if (prefs.getBoolean("has_signal", false) &&
                    prefs.getString("signal_package", null) == sbn.packageName) clearSignal(prefs)
                return
            }
        }
        val n = sbn.notification ?: return
        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        // Media notification refreshes often carry no playback position. Let the
        // MediaSession path own the progress value instead of resetting it to 0.
        if (isMediaNotification(sbn)) {
            if (!prefs.getBoolean("show_for_media", true)) return
            if (::mediaSessions.isInitialized) {
                refreshMediaSessions(currentMediaControllers())
            }
            // A media-style notification alone is not proof of playback. Only the
            // active MediaSession path may show a media bar; otherwise clear a stale
            // signal for this app and wait for an actual playing session.
            if (prefs.getString("signal_package", null) == sbn.packageName &&
                prefs.getBoolean("signal_media", false) &&
                !prefs.getBoolean("signal_playing", false)) clearSignal(prefs)
            return
        }
        val timer = isGoogleTimerNotification(sbn)
        if (!timer && prefs.getBoolean("signal_timer", false) && prefs.getString("signal_package", null) == sbn.packageName) {
            stopTimerTicker()
            clearSignal(prefs)
        }
        if (!prefs.getBoolean(if (timer) "show_for_timers" else "show_for_downloads", true)) return

        val timerDurations = parseGoogleTimerDurations(sbn)
        val progress = readProgress(sbn)
        if (progress == null) {
            // "Download complete" often replaces the running notification under the same key.
            finishProgress(sbn.key, sbn.packageName, prefs)
            return
        }
        activeProgress.add(sbn.key)
        val now = SystemClock.elapsedRealtime()
        val eta = if (timer || progress.indeterminate) null else etas.getOrPut(sbn.key) {
            ProgressEta(prefs.getFloat("pace_" + sbn.packageName, 0f).toDouble().takeIf { it.isFinite() && it > 0.0 })
        }
        eta?.add(now, progress.percent)
        if (!SignalChoice.mayShow(currentSignal(prefs), sbn.key, timer)) return

        // Apps repeat the same notification many times a second; an unchanged one needs no work.
        val unchanged = !timer && prefs.getBoolean("has_signal", false) &&
            prefs.getString("signal_key", null) == sbn.key &&
            prefs.getInt("signal_progress", -1) == progress.percent &&
            prefs.getBoolean("signal_indeterminate", false) == progress.indeterminate &&
            prefs.getString("signal_title", null) == title.ifBlank { sbn.packageName } &&
            prefs.getInt("signal_color", 0) == n.color
        if (unchanged) return
        prefs.edit()
            .putBoolean("has_signal", true)
            .putBoolean("signal_media", false)
            .putBoolean("signal_playing", false)
            .putBoolean("signal_timer", timer)
            .putBoolean("signal_download", !timer)
            .putBoolean("signal_indeterminate", progress.indeterminate)
            .putInt("signal_progress", progress.percent)
            .putInt("signal_color", n.color)
            .putString("signal_key", sbn.key)
            .putString("signal_package", sbn.packageName)
            .putString("signal_title", title.ifBlank { sbn.packageName })
            .putString("signal_text", text)
            .putLong("signal_ends_elapsed", eta?.remainingMs(now)?.let { now + it } ?: 0L)
            .putLong("signal_updated", System.currentTimeMillis())
            .apply()
        sendBroadcast(android.content.Intent(ACTION_SIGNAL).setPackage(packageName))
        if (timer && timerDurations != null) startTimerTicker(sbn.packageName, timerDurations.first, timerDurations.second)
        else if (timer) stopTimerTicker()
    }

    private fun currentSignal(prefs: android.content.SharedPreferences): CurrentSignal? {
        if (!prefs.getBoolean("has_signal", false)) return null
        val key = prefs.getString("signal_key", null).orEmpty()
        return CurrentSignal(
            key = key,
            playingMedia = prefs.getBoolean("signal_media", false) && prefs.getBoolean("signal_playing", false),
            timer = prefs.getBoolean("signal_timer", false),
            live = key in activeProgress,
        )
    }

    private fun clearSignal(prefs: android.content.SharedPreferences) {
        shownReport = null
        prefs.edit()
            .putBoolean("has_signal", false)
            .putBoolean("signal_media", false)
            .putBoolean("signal_playing", false)
            .putBoolean("signal_indeterminate", false)
            .putBoolean("signal_timer", false)
            .putBoolean("signal_download", false)
            .putInt("signal_progress", 0)
            .putLong("signal_duration", 0L)
            .putLong("signal_position", 0L)
            .putLong("signal_ends_elapsed", 0L)
            .putString("signal_key", "")
            .apply()
        sendBroadcast(android.content.Intent(ACTION_SIGNAL).setPackage(packageName))
    }

    /** Remembers the pace of a followed download, and frees the bar if it was showing this one. */
    private fun finishProgress(key: String, source: String, prefs: android.content.SharedPreferences) {
        etas.remove(key)?.observedMsPerPercent()?.let { observed ->
            val name = "pace_$source"
            val previous = prefs.getFloat(name, 0f).toDouble().takeIf { it > 0.0 }
            val learned = ProgressEta.learn(previous, observed).toFloat()
            if (learned.isFinite() && learned > 0f) prefs.edit().putFloat(name, learned).apply()
        }
        activeProgress.remove(key)
        if (key.isNotEmpty() && prefs.getBoolean("has_signal", false) &&
            !prefs.getBoolean("signal_media", false) && prefs.getString("signal_key", null) == key) {
            clearSignal(prefs)
            // Another download or timer may still be running.
            requestRefresh()
        }
    }

    /** An ignored app that shows real progress: follow it, suggest it on Home, or leave it. */
    private fun discover(source: String, prefs: android.content.SharedPreferences): Boolean {
        val byDefault = prefs.getStringSet("ignored_by_default", emptySet()).orEmpty()
        val action = AppDiscovery.decide(
            source, byDefault, prefs.getStringSet("dismissed_packages", emptySet()).orEmpty(),
            prefs.getBoolean("auto_track_apps", true),
        )
        when (action) {
            AppDiscovery.Action.TRACK -> prefs.edit()
                .putStringSet("ignored_packages", prefs.getStringSet("ignored_packages", emptySet()).orEmpty() - source)
                .putStringSet("ignored_by_default", byDefault - source)
                .apply()
            AppDiscovery.Action.SUGGEST -> {
                val suggested = prefs.getStringSet("suggested_packages", emptySet()).orEmpty()
                if (source !in suggested) prefs.edit().putStringSet("suggested_packages", suggested + source).apply()
            }
            AppDiscovery.Action.NOTHING -> Unit
        }
        return action == AppDiscovery.Action.TRACK
    }

    private fun readProgress(sbn: StatusBarNotification): ReadProgress? {
        val notification = sbn.notification ?: return null
        val extras = notification.extras ?: return null
        val timer = isGoogleTimerNotification(sbn)
        return ProgressRules.read(
            max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0),
            progress = extras.getInt(Notification.EXTRA_PROGRESS, 0),
            indeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
            ongoing = sbn.isOngoing,
            progressCategory = notification.category == Notification.CATEGORY_PROGRESS,
            textPercent = ProgressRules.percentIn(texts(extras)),
            timer = timer,
            timerPercent = if (timer) parseGoogleTimerProgress(sbn) else null,
        )
    }

    /** Reading the posted notifications fails while Android is unbinding the listener. */
    private fun postedNotifications(): List<StatusBarNotification> =
        runCatching { activeNotifications?.toList() }.getOrNull().orEmpty()

    private fun startTimerTicker(sourcePackage: String, remainingMs: Long, totalMs: Long) {
        timerHandler.removeCallbacks(timerTicker)
        val now = SystemClock.elapsedRealtime()
        val projectedRemaining = TimerTickPolicy.remainingAt(timerRemainingAtStart, timerStartElapsed, now)
        // Clock notifications are frequently rounded to seconds. Ignore those small
        // corrections, so the 60 fps overlay never jerks backward on every update.
        val sameTimer = timerPackage == sourcePackage && timerTotalMs == totalMs && timerStartElapsed > 0L
        if (!sameTimer || kotlin.math.abs(projectedRemaining - remainingMs) > 1500L) {
            timerPackage = sourcePackage
            timerRemainingAtStart = remainingMs
            timerTotalMs = totalMs
            timerStartElapsed = now
        }
        getSharedPreferences("pbar", MODE_PRIVATE).edit()
            .putLong("signal_timer_remaining_ms", timerRemainingAtStart)
            .putLong("signal_timer_total_ms", timerTotalMs)
            .putLong("signal_timer_anchor_elapsed", timerStartElapsed)
            .apply()
        sendBroadcast(Intent(ACTION_SIGNAL).setPackage(packageName))
        if (refreshGate.interactive) timerHandler.postDelayed(timerTicker,
            TimerTickPolicy.nextReportDelayMs(remainingMs, totalMs, refreshGate.interactive) ?: 1000L)
    }

    private fun stopTimerTicker() {
        timerHandler.removeCallbacks(timerTicker)
        timerPackage = ""
        timerRemainingAtStart = 0L
        timerTotalMs = 0L
        timerStartElapsed = 0L
    }

    private fun texts(extras: android.os.Bundle): List<String> =
        listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT, Notification.EXTRA_SUB_TEXT, Notification.EXTRA_BIG_TEXT)
            .mapNotNull { extras.getCharSequence(it)?.toString() } +
            extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES).orEmpty().map { it.toString() }

    private fun isGoogleTimerNotification(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != "com.google.android.deskclock") return false
        val key = sbn.notification.sortKey.orEmpty()
        return key.contains("RUNNING")
    }

    private fun parseGoogleTimerDurations(sbn: StatusBarNotification): Pair<Long, Long>? {
        if (!isGoogleTimerNotification(sbn)) return null
        val fields = sbn.notification.sortKey.orEmpty().split("|")
        val remaining = fields.firstOrNull { it.contains("⏳") }?.substringAfter("⏳")?.let(::parseClockMillis) ?: return null
        val total = fields.firstOrNull { it.contains("Σ") }?.substringAfter("Σ")?.let(::parseClockMillis) ?: return null
        if (total <= 0L || remaining < 0L) return null
        return remaining to total
    }

    private fun parseGoogleTimerProgress(sbn: StatusBarNotification): Int? {
        val (remaining, total) = parseGoogleTimerDurations(sbn) ?: return null
        return (((total - remaining).coerceIn(0L, total) * 100L) / total).toInt()
    }

    private fun parseClockMillis(value: String): Long? {
        val parts = value.trim().split(":").map { it.toLongOrNull() ?: return null }
        if (parts.isEmpty() || parts.size > 3) return null
        val seconds = when (parts.size) {
            1 -> parts[0]
            2 -> parts[0] * 60 + parts[1]
            else -> parts[0] * 3600 + parts[1] * 60 + parts[2]
        }
        return seconds * 1000L
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        notificationControllers.remove(sbn.key)
        if (isGoogleTimerNotification(sbn)) stopTimerTicker()
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        finishProgress(sbn.key, sbn.packageName, prefs)
        if (isQuitRequested()) return

        // Notification lifetimes and MediaSession lifetimes are not identical. Some
        // players replace/remove their media notification while playback continues.
        // Re-query sessions before clearing the overlay signal so a live session wins.
        if (::mediaSessions.isInitialized) {
            refreshMediaSessions(currentMediaControllers())
        }

        // Media notifications are handled exclusively through MediaSession state.
        // Re-consuming them here would call refreshMediaSessions recursively and can
        // cause a stack overflow when a stale media notification remains posted.
        val remaining = postedNotifications().filter {
            !isIgnoredPackage(it.packageName) &&
                !isMediaNotification(it) &&
                isIndicatorNotification(it)
        }
        if (remaining.isEmpty()) {
            // refreshMediaSessions already clears stale media sessions. If it left a
            // media signal, that signal is still backed by an active session; retain it.
            val activeMediaSignal = prefs.getBoolean("has_signal", false) && prefs.getBoolean("signal_media", false)
            if (!activeMediaSignal && prefs.getBoolean("has_signal", false)) clearSignal(prefs)
        } else {
            remaining.forEach(::consume)
        }
    }

    private fun rememberSourcePackage(sourcePackage: String) {
        if (sourcePackage.isBlank() || sourcePackage == packageName) return
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        val known = prefs.getStringSet("known_packages", emptySet()).orEmpty()
        if (sourcePackage !in known) prefs.edit().putStringSet("known_packages", known + sourcePackage).apply()
    }

    private fun isIgnoredPackage(sourcePackage: String): Boolean {
        return getSharedPreferences("pbar", MODE_PRIVATE)
            .getStringSet("ignored_packages", emptySet())
            ?.contains(sourcePackage) == true
    }

    private fun isMediaNotification(sbn: StatusBarNotification): Boolean {
        val notification = sbn.notification ?: return false
        val extras = notification.extras ?: return false
        val template = extras.getString("android.template").orEmpty()
        return notification.category == Notification.CATEGORY_TRANSPORT ||
            extras.containsKey("android.mediaSession") ||
            template.contains("MediaStyle", true)
    }

    private fun isIndicatorNotification(sbn: StatusBarNotification): Boolean {
        val hasProgress = readProgress(sbn) != null
        val media = isMediaNotification(sbn)
        val timer = isGoogleTimerNotification(sbn)
        val prefs = getSharedPreferences("pbar", MODE_PRIVATE)
        return (hasProgress && !timer && prefs.getBoolean("show_for_downloads", true)) ||
            (media && prefs.getBoolean("show_for_media", true)) ||
            (timer && prefs.getBoolean("show_for_timers", true))
    }

    companion object {
        /** Process-local truth: stored connection flags can be stale after an abrupt kill. */
        @Volatile var isConnectedInProcess: Boolean = false
            private set
        /** Home is on the screen in this process, so its tracking details are worth collecting. */
        @Volatile var homeVisible: Boolean = false

        const val ACTION_QUIT = "com.n2k02.pbar.QUIT"
        const val ACTION_SIGNAL = "com.n2k02.pbar.SIGNAL_UPDATED"
        private val DEFAULT_IGNORED_PACKAGES = setOf("com.android.systemui", "android")
        /** Asks the listener to re-query media sessions now (sent by "Refresh status"). */
        const val ACTION_REFRESH = "com.n2k02.pbar.REFRESH_SESSIONS"
    }
}
