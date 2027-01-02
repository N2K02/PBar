package com.n2k02.pbar

import kotlin.math.pow

/** User and source colors remain authoritative; shared system roles are only fallback/chrome. */
internal object OverlayPalettePolicy {
    fun fill(appOverride: Int?, appColor: Boolean, source: Int, custom: Int?, system: Int): Int =
        appOverride ?: if (appColor && source != 0) source else custom ?: system

    fun opacity(percent: Int): Int = percent.coerceIn(20, 100) * 255 / 100
    fun trackAlpha(opacity: Int, emphasise: Boolean): Int = opacity * (if (emphasise) 40 else 80) / 255

    /** Marker is separate chrome, not part of the chosen foreground tint.
     * Choose readable ink against the configured fill; the actual arbitrary
     * screen backdrop at deliberately low opacity remains user-controlled. */
    fun marker(fill: Int, preferred: Int): Int =
        if (contrast(fill, preferred) >= 3.0) preferred else
            if (contrast(fill, 0xFF000000.toInt()) >= contrast(fill, 0xFFFFFFFF.toInt()))
                0xFF000000.toInt() else 0xFFFFFFFF.toInt()

    internal fun contrast(a: Int, b: Int): Double {
        fun luminance(c: Int): Double {
            fun linear(shift: Int): Double {
                val v = ((c ushr shift) and 255) / 255.0
                return if (v <= .04045) v / 12.92 else ((v + .055) / 1.055).pow(2.4)
            }
            return .2126 * linear(16) + .7152 * linear(8) + .0722 * linear(0)
        }
        val x = luminance(a); val y = luminance(b)
        return (maxOf(x, y) + .05) / (minOf(x, y) + .05)
    }
}
