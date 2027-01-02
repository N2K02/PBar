package com.n2k02.pbar

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import dev.n2k02.theme.N2K02PlatformPalette

/**
 * Owns the on-screen progress line.
 *
 * It is hosted by [ProgressNotificationListener]. Android binds that service and restarts it
 * on its own (the same way Noti's overlay lives inside its AccessibilityService), so the bar
 * no longer depends on MainActivity having started a separate background service that the
 * system or an OEM battery manager can silently kill.
 */
class OverlayController(private val host: Context) {
    private val wm = host.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private var overlay: IndicatorView? = null
    private var fullscreen = false
    // Updated from screen broadcasts, not polled on each rendered frame.
    private var screenInteractive = (host.getSystemService(Context.POWER_SERVICE) as PowerManager).isInteractive
    private var receiverRegistered = false
    private var demoStartedAt = 0L
    private var platformPalette: N2K02PlatformPalette? = null
    // Resolve lazily on first visible render, not on each progress/animation event.
    private fun palette(): N2K02PlatformPalette =
        platformPalette ?: N2K02PlatformPalette.resolve(host).also { platformPalette = it }
    private fun demoActive(now: Long = SystemClock.elapsedRealtime()) = demoStartedAt > 0L &&
        now - demoStartedAt < TEST_DURATION_MS

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                PBarAccessibilityService.ACTION_FULLSCREEN_CHANGED ->
                    fullscreen = intent.getBooleanExtra(PBarAccessibilityService.EXTRA_FULLSCREEN, false)
                Intent.ACTION_SCREEN_OFF -> { fullscreen = false; screenInteractive = false }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    fullscreen = false
                    screenInteractive = true
                }
                Intent.ACTION_CONFIGURATION_CHANGED, Intent.ACTION_WALLPAPER_CHANGED -> platformPalette = null
                ACTION_TEST_PROGRESS -> demoStartedAt = SystemClock.elapsedRealtime()
            }
            render()
        }
    }

    /** Start listening for signal/fullscreen/screen events and draw the current state. */
    fun start() {
        AppLog.init(host.applicationContext)
        AppLog.add("OVERLAY", "LISTENER_STARTED")
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction(ProgressNotificationListener.ACTION_SIGNAL)
                addAction(Intent.ACTION_CONFIGURATION_CHANGED)
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
                addAction(ACTION_TEST_PROGRESS)
                addAction(PBarAccessibilityService.ACTION_FULLSCREEN_CHANGED)
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= 33) host.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            else @Suppress("UnspecifiedRegisterReceiverFlag") host.registerReceiver(receiver, filter)
            receiverRegistered = true
        }
        render()
    }

    /** Stop listening and take the bar off screen. */
    fun stop() {
        AppLog.add("OVERLAY", "LISTENER_STOPPED")
        if (receiverRegistered) {
            runCatching { host.unregisterReceiver(receiver) }
            receiverRegistered = false
        }
        demoStartedAt = 0L
        platformPalette = null
        removeOverlay()
    }

    fun render() {
        if (!Settings.canDrawOverlays(host)) { removeOverlay(); return }
        val prefs = host.getSharedPreferences("pbar", Context.MODE_PRIVATE)
        val keyguard = host.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        val locked = keyguard.isKeyguardLocked
        if (!prefs.getBoolean("overlay_enabled", false) ||
            (!prefs.getBoolean("has_signal", false) && !demoActive()) ||
            (prefs.getBoolean("hide_fullscreen", false) && fullscreen) ||
            (locked && !prefs.getBoolean("show_on_lock_screen", false))) {
            removeOverlay()
            return
        }
        // Demo deliberately uses the global style, not an app-specific override.
        val sourcePackage = if (demoActive()) "" else prefs.getString("signal_package", "").orEmpty()
        // Both portrait and landscape render a horizontal line, with their own positions.
        val landscape = host.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val thickness = prefs.getInt("app_${sourcePackage}_thickness", prefs.getInt("thickness", 4)).coerceIn(2, 12)
        val suffix = if (landscape) "landscape" else "portrait"
        val globalRaw = prefs.getString("position_$suffix", prefs.getString("position", PBarPositions.TOP))
        val globalPosition = if (landscape) PBarPositions.landscape(globalRaw) else PBarPositions.portrait(globalRaw)
        val appRaw = if (sourcePackage.isBlank()) null else prefs.getString(
            "app_${sourcePackage}_position_$suffix",
            prefs.getString("app_${sourcePackage}_position", globalPosition),
        )
        val appPosition = if (appRaw == null) globalPosition else if (landscape)
            PBarPositions.landscape(appRaw, globalPosition) else PBarPositions.portrait(appRaw, globalPosition)
        val (statusBarPx, navigationBarPx) = systemBarInsetsPx()
        val offsetPx = PBarPositions.horizontalOffsetPx(
            appPosition, statusBarPx, navigationBarPx,
        )
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            dp(thickness),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                (if (prefs.getBoolean("show_on_lock_screen", false)) @Suppress("DEPRECATION") WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED else 0),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = if (PBarPositions.anchoredAtBottom(appPosition))
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.TOP or Gravity.CENTER_HORIZONTAL
            x = 0
            // Edge choices sit at the display boundary; inset choices avoid currently visible bars.
            y = offsetPx
            if (Build.VERSION.SDK_INT >= 28) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        val current = overlay
        if (current != null) {
            current.updateFrom(prefs)
            // Media tick broadcasts update the pixels, not window geometry. Avoid
            // a WindowManager relayout on every tick (which can drop animation frames).
            val old = current.layoutParams as? WindowManager.LayoutParams
            if (old != null && old.width == params.width && old.height == params.height &&
                old.gravity == params.gravity && old.flags == params.flags &&
                old.x == params.x && old.y == params.y &&
                (Build.VERSION.SDK_INT < 28 ||
                    old.layoutInDisplayCutoutMode == params.layoutInDisplayCutoutMode)) return
            val updated = runCatching { wm.updateViewLayout(current, params) }
                .onFailure {
                    AppLog.add("OVERLAY", "LAYOUT_UPDATE_FAILED")
                    Log.w(TAG, "updateViewLayout failed; recreating overlay", it)
                }
                .isSuccess
            if (updated) return
            // Fall through and add a fresh view instead of leaving the bar gone.
            removeOverlay()
        }
        val view = IndicatorView(host).apply { updateFrom(prefs) }
        runCatching { wm.addView(view, params) }
            .onSuccess { overlay = view }
            .onFailure {
                AppLog.add("OVERLAY", "ATTACH_FAILED")
                Log.e(TAG, "addView failed", it)
            }
    }

    private fun removeOverlay() {
        overlay?.let { runCatching { wm.removeView(it) } }
        overlay = null
    }

    /** Returns *visible* top/bottom system-bar insets, not permanent gesture margins. */
    private fun systemBarInsetsPx(): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val measured = runCatching {
                val windowInsets = wm.currentWindowMetrics.windowInsets
                val status = windowInsets.getInsets(android.view.WindowInsets.Type.statusBars()).top
                val nav = windowInsets.getInsets(android.view.WindowInsets.Type.navigationBars()).bottom
                status to nav
            }.getOrNull()
            if (measured != null) return measured
        }
        // API 26–29 fallback: use real-vs-app display bounds to avoid applying a
        // navigation offset when the phone has no visible software navigation bar.
        @Suppress("DEPRECATION")
        val display = wm.defaultDisplay
        val real = android.graphics.Point()
        val usable = android.graphics.Point()
        @Suppress("DEPRECATION")
        display.getRealSize(real)
        @Suppress("DEPRECATION")
        display.getSize(usable)
        val statusRes = host.resources.getIdentifier("status_bar_height", "dimen", "android")
        val status = if (statusRes > 0) host.resources.getDimensionPixelSize(statusRes) else 0
        val navRes = host.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val navHeight = if (navRes > 0) host.resources.getDimensionPixelSize(navRes) else 0
        val diff = (real.y - usable.y).coerceAtLeast(0)
        val visibleNav = if (diff > status + dp(2)) navHeight else 0
        return (if (diff >= status) status else 0) to visibleNav
    }

    private fun dp(value: Int) = (value * host.resources.displayMetrics.density).toInt()

    private inner class IndicatorView(context: Context) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var progress = 0
        private var mediaPositionMs = 0L
        private var mediaDurationMs = 0L
        private var mediaPlaying = false
        private var mediaSpeed = 1f
        private var mediaAnchorElapsed = 0L
        private var indeterminate = false
        private var media = false
        private var signal = false
        private var sourcePackage = ""
        private var mediaTitle = ""
        private var timerActive = false
        private var timerRemainingMs = 0L
        private var timerDurationMs = 0L
        private var timerAnchorElapsed = 0L
        private var positionCorrectionMs = 0f
        private var correctionAnchorElapsed = 0L
        private var primaryColor = 0
        private var trackColor = 0
        private var markerColor = 0
        private var markerRole = 0
        private var opacity = 255
        private var rounded = true
        private var emphasiseProgress = true
        private var animationAllowed = true
        /** The next step of a moving bar. Only one may wait: each draw plans the one after it. */
        private val nextStep = Runnable { invalidate() }

        private var thermalFlags = 0
        private var unsubscribeThermal: (() -> Unit)? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (Build.VERSION.SDK_INT >= 29 && unsubscribeThermal == null) {
                unsubscribeThermal = runCatching { subscribeThermal() }.getOrNull()
            }
        }

        @android.annotation.TargetApi(29)
        private fun subscribeThermal(): () -> Unit {
            val manager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
            var active = true
            val listener = PowerManager.OnThermalStatusChangedListener { status ->
                if (active) {
                    val next = OverlayFramePlanner.thermalFlags(status)
                    if (next != thermalFlags) {
                        thermalFlags = next
                        if (animationAllowed) invalidate()
                    }
                }
            }
            manager.addThermalStatusListener(context.mainExecutor, listener)
            return {
                active = false
                manager.removeThermalStatusListener(listener)
            }
        }

        override fun onDetachedFromWindow() {
            runCatching { unsubscribeThermal?.invoke() }
            unsubscribeThermal = null
            thermalFlags = 0
            removeCallbacks(nextStep)
            super.onDetachedFromWindow()
        }

        fun updateFrom(prefs: SharedPreferences) {
            animationAllowed = screenInteractive
            val nextPackage = if (demoActive()) "" else prefs.getString("signal_package", "").orEmpty()
            val nextTitle = if (demoActive()) "" else prefs.getString("signal_title", "").orEmpty()
            val nextMedia = !demoActive() && prefs.getBoolean("signal_media", false)
            val nextPosition = prefs.getLong(
                "signal_raw_position", prefs.getLong("signal_position", 0L)
            ).coerceAtLeast(0L)
            val nextDuration = prefs.getLong("signal_duration", 0L).coerceAtLeast(0L)
            val nextPlaying = prefs.getBoolean("signal_playing", false)
            val nextSpeed = prefs.getFloat("signal_speed", 1f).takeIf(Float::isFinite)?.coerceIn(-4f, 4f) ?: 1f
            val playerAnchor = prefs.getLong("signal_anchor_elapsed", 0L)
            val now = SystemClock.elapsedRealtime()
            val previousPosition = interpolatedMediaPosition(now)
            // Android playback timestamps are expressed in elapsed-realtime milliseconds.
            // Preserve the clock between reports and only fall back to our own when absent.
            val nextAnchor = if (nextMedia && playerAnchor in 1L..now) playerAnchor
                else if (nextPackage != sourcePackage || nextTitle != mediaTitle || nextMedia != media ||
                    nextPosition != mediaPositionMs || nextDuration != mediaDurationMs ||
                    nextPlaying != mediaPlaying || nextSpeed != mediaSpeed) now
                else mediaAnchorElapsed
            // Tiny player corrections should ease into place; real seeks or track changes
            // must snap immediately to the new position (no misleading slow catch-up).
            val newPosition = (nextPosition +
                (if (nextPlaying) (now - nextAnchor).coerceAtLeast(0L) * nextSpeed else 0f))
                .coerceIn(0f, nextDuration.toFloat())
            val continuous = nextMedia && media && nextPlaying && mediaPlaying &&
                nextPackage == sourcePackage && nextTitle == mediaTitle && nextDuration == mediaDurationMs
            val delta = previousPosition - newPosition
            positionCorrectionMs = if (continuous)
                ProgressFramePacer.easedCorrectionMs(delta, nextDuration, maxOf(width, height)) else 0f
            correctionAnchorElapsed = now
            mediaAnchorElapsed = nextAnchor
            progress = prefs.getInt("signal_progress", 0).coerceIn(0, 100)
            mediaPositionMs = nextPosition
            mediaDurationMs = nextDuration
            mediaPlaying = nextPlaying
            mediaSpeed = nextSpeed
            timerActive = !demoActive() && prefs.getBoolean("signal_timer", false)
            timerRemainingMs = prefs.getLong("signal_timer_remaining_ms", 0L).coerceAtLeast(0L)
            timerDurationMs = prefs.getLong("signal_timer_total_ms", 0L).coerceAtLeast(0L)
            timerAnchorElapsed = prefs.getLong("signal_timer_anchor_elapsed", 0L)
            indeterminate = !demoActive() && prefs.getBoolean("signal_indeterminate", false)
            media = nextMedia
            signal = demoActive() || prefs.getBoolean("has_signal", false)
            val roles = palette()
            sourcePackage = nextPackage
            mediaTitle = nextTitle
            val sourceColor = if (demoActive()) 0 else prefs.getInt("signal_color", 0)
            val appOverride = prefs.getStringSet("app_color_overrides", emptySet()).orEmpty()
                .firstOrNull { it.startsWith("$nextPackage=") }
                ?.substringAfter("=")
                ?.let { runCatching { Color.parseColor(it) }.getOrNull() }
            val customColor = prefs.getString("indicator_custom_color", null)
                ?.let { runCatching { Color.parseColor(it) }.getOrNull() }
            val nextFill = OverlayPalettePolicy.fill(appOverride, prefs.getBoolean("app_color", true),
                sourceColor, customColor, roles.primary)
            if (primaryColor != nextFill || trackColor != roles.onSurfaceVariant || markerRole != roles.onPrimary || markerColor == 0) {
                primaryColor = nextFill
                trackColor = roles.onSurfaceVariant
                markerRole = roles.onPrimary
                markerColor = OverlayPalettePolicy.marker(nextFill, markerRole)
            }
            opacity = OverlayPalettePolicy.opacity(prefs.getInt("indicator_opacity", 100))
            rounded = prefs.getBoolean("rounded_corners", true)
            emphasiseProgress = prefs.getBoolean("emphasise_progress", true)
            invalidate()
        }

        private fun interpolatedMediaPosition(now: Long): Float = if (media)
            OverlayFramePlanner.mediaPosition(now,mediaPositionMs,mediaDurationMs,mediaAnchorElapsed,
                mediaPlaying,mediaSpeed,positionCorrectionMs,correctionAnchorElapsed) else 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            // A player's report draws the bar as well. Without this, every report would leave one more
            // row of redraws running beside the others, until the bar is drawn in every frame.
            removeCallbacks(nextStep)
            val now = SystemClock.elapsedRealtime()
            val demo = demoActive(now)
            val flags = thermalFlags or (if (demo) OverlayFramePlanner.DEMO else 0) or
                (if (timerActive) OverlayFramePlanner.TIMER else 0) or (if (media) OverlayFramePlanner.MEDIA else 0) or
                (if (mediaPlaying) OverlayFramePlanner.PLAYING else 0) or (if (indeterminate) OverlayFramePlanner.INDETERMINATE else 0) or
                (if (signal) OverlayFramePlanner.SIGNAL else 0) or (if (animationAllowed) OverlayFramePlanner.ANIMATION else 0)
            val plan = OverlayFramePlanner.plan(flags,now,demoStartedAt,progress,timerRemainingMs,timerDurationMs,timerAnchorElapsed,
                mediaPositionMs,mediaDurationMs,mediaAnchorElapsed,mediaSpeed,positionCorrectionMs,correctionAnchorElapsed,maxOf(width,height),native = false)
            val displayProgress = OverlayFramePlanner.progress(plan)
            paint.style = Paint.Style.FILL
            // Keep the inactive track subtle so the coloured, played portion stands out.
            paint.color = Color.argb(OverlayPalettePolicy.trackAlpha(opacity, emphasiseProgress), Color.red(trackColor), Color.green(trackColor), Color.blue(trackColor))
            if (rounded) canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), height / 2f, height / 2f, paint)
            else canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            if (signal) {
                paint.color = Color.argb(opacity, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor))
                if (width < height) {
                    val segment = if (indeterminate) height * 0.35f else height * displayProgress / 100f
                    val start = if (indeterminate) ((SystemClock.uptimeMillis() % 1400L) / 1400f) * (height - segment) else height - segment
                    if (rounded) canvas.drawRoundRect(0f, start, width.toFloat(), start + segment, width / 2f, width / 2f, paint)
                    else canvas.drawRect(0f, start, width.toFloat(), start + segment, paint)
                } else {
                    val segment = if (indeterminate) width * 0.12f else width * displayProgress / 100f
                    val start = if (indeterminate) ((SystemClock.uptimeMillis() % 1400L) / 1400f) * (width - segment) else 0f
                    if (rounded) canvas.drawRoundRect(start, 0f, start + segment, height.toFloat(), height / 2f, height / 2f, paint)
                    else canvas.drawRect(start, 0f, start + segment, height.toFloat(), paint)
                }
                // Small neutral tip clearly marks the current playback position.
                // It stays within the existing overlay bounds and respects opacity.
                if (emphasiseProgress && !indeterminate && displayProgress > 0f && displayProgress < 100f) {
                    paint.color = Color.argb(opacity, Color.red(markerColor), Color.green(markerColor), Color.blue(markerColor))
                    if (width < height) {
                        val end = height * (1f - displayProgress / 100f)
                        val markerHeight = dp(2).toFloat().coerceAtMost(height.toFloat())
                        canvas.drawRect(0f, end, width.toFloat(),
                            (end + markerHeight).coerceAtMost(height.toFloat()), paint)
                    } else {
                        val end = width * displayProgress / 100f
                        val markerWidth = dp(2).toFloat().coerceAtMost(width.toFloat())
                        canvas.drawRect((end - markerWidth).coerceAtLeast(0f), 0f,
                            end, height.toFloat(), paint)
                    }
                }
            }
            if (demoStartedAt > 0L && !demo) {
                // The preview never modifies real signals; resume the original overlay state.
                demoStartedAt = 0L
                post { render() }
            } else if (animationAllowed) {
                // Planner treats endpoints/screen-off as no next frame, same clock as displayed progress.
                val nextDelay = OverlayFramePlanner.delay(plan)
                if (nextDelay != null) postDelayed(nextStep, nextDelay)
            }
        }
    }

    companion object {
        const val ACTION_TEST_PROGRESS = "com.n2k02.pbar.TEST_PROGRESS"
        const val TEST_DURATION_MS = 10_000L
        private const val TAG = "PBar"
    }
}
