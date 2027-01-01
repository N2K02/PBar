package com.n2k02.pbar

/** What one notification says about its progress. */
internal data class ReadProgress(val percent: Int, val indeterminate: Boolean)

internal object ProgressRules {
    private val percentPattern = Regex("""(?:^|\D)(100|[1-9]?\d)\s*%""")

    fun percentIn(texts: List<String>): Int? =
        texts.firstNotNullOfOrNull { percentPattern.find(it)?.groupValues?.getOrNull(1)?.toIntOrNull() }

    /** Single native pass over the notification's bounded UTF-16 texts and numeric progress.
     * Don't even extract titles/messages when the structured fields are authoritative. */
    fun readNotification(max: Int, progress: Int, indeterminate: Boolean, ongoing: Boolean,
                         progressCategory: Boolean, timer: Boolean, timerPercent: Int?,
                         native: Boolean = true, texts: () -> List<String>): ReadProgress? {
        val needsText = !timer && !indeterminate && max <= 0 && (ongoing || progressCategory)
        val fields = if (needsText) texts() else emptyList()
        if (native && NativeApp.AVAILABLE && fields.size <= 16 && fields.all { it.length <= 4096 }) {
            val flags = (if (indeterminate) 1 else 0) or (if (ongoing) 2 else 0) or
                (if (progressCategory) 4 else 0) or (if (timer) 8 else 0) or (if (timerPercent != null) 16 else 0)
            val result = try { NativeApp.readProgress(max, progress, flags, timerPercent ?: 0, fields.toTypedArray()) }
                catch (_: LinkageError) { -2 }
            when (result) {
                -1 -> return null
                101 -> return ReadProgress(0, true)
                in 0..100 -> return ReadProgress(result, false)
            }
        }
        return read(max, progress, indeterminate, ongoing, progressCategory, percentIn(fields), timer, timerPercent)
    }

    /**
     * Null when the notification shows no running progress.
     * - A finished one ("100%", no longer ongoing) must not leave a full bar behind.
     * - A percentage in plain text counts only for running work. "50% off" is an advert.
     */
    fun read(
        max: Int,
        progress: Int,
        indeterminate: Boolean,
        ongoing: Boolean,
        progressCategory: Boolean,
        textPercent: Int?,
        timer: Boolean = false,
        timerPercent: Int? = null,
    ): ReadProgress? {
        if (timer) return ReadProgress(timerPercent?.coerceIn(0, 100) ?: 0, timerPercent == null)
        if (indeterminate) return ReadProgress(0, true)
        val percent = when {
            max > 0 -> (progress.toLong() * 100L / max).coerceIn(0L, 100L).toInt()
            textPercent != null && (ongoing || progressCategory) -> textPercent.coerceIn(0, 100)
            else -> return null
        }
        return if (percent >= 100 && !ongoing) null else ReadProgress(percent, false)
    }
}

/** The signal on screen now. [live] is false once its notification is gone or finished. */
internal data class CurrentSignal(val key: String, val playingMedia: Boolean, val timer: Boolean, val live: Boolean)

/** One bar, several sources: keeps it from jumping between them. */
internal object SignalChoice {
    fun mayShow(current: CurrentSignal?, key: String, timer: Boolean): Boolean = when {
        current == null -> true
        current.playingMedia -> false
        !current.live || current.key == key -> true
        else -> timer && !current.timer
    }
}

/** Finds the apps worth following without a trip to the Apps list. */
internal object AppDiscovery {
    enum class Action { TRACK, SUGGEST, NOTHING }

    /** Their "progress" is the battery level and similar status, never work to follow. */
    private val system = setOf("android", "com.android.systemui")

    /**
     * [ignoredByDefault] holds apps that PBar switched off itself on a new install. Apps that the
     * user switched off are only suggested, and never again after "Not now".
     */
    fun decide(
        source: String, ignoredByDefault: Set<String>, dismissed: Set<String>, automatic: Boolean,
    ): Action = when {
        source in system -> Action.NOTHING
        automatic && source in ignoredByDefault -> Action.TRACK
        source in dismissed -> Action.NOTHING
        else -> Action.SUGGEST
    }
}
