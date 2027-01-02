package com.n2k02.pbar

/**
 * Media apps and the notification ranking report changes all the time, also with the screen off,
 * when nobody can see the bar. Those reports only mark that a refresh is due; it runs once when
 * the screen comes back. Main thread only.
 */
internal class RefreshGate {
    private var screenOn = true
    private var due = false
    val interactive: Boolean get() = screenOn

    fun start(interactive: Boolean) {
        screenOn = interactive
        due = false
    }

    fun screenOff() {
        screenOn = false
    }

    /** True when something changed while the screen was off. */
    fun screenOn(): Boolean {
        screenOn = true
        return due.also { due = false }
    }

    /** False with the screen off; the skipped refresh is then due at screen on. */
    fun mayRun(): Boolean {
        if (!screenOn) due = true
        return screenOn
    }
}
