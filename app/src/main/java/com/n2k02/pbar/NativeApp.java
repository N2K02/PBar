package com.n2k02.pbar;

/** Optional native implementation; callers retain their checked Kotlin fallback. */
public final class NativeApp {
    private NativeApp() {}
    public static final boolean AVAILABLE;
    static { boolean ok; try { System.loadLibrary("n2k02_app_native"); ok = true; }
        catch (LinkageError | SecurityException e) { ok = false; } AVAILABLE = ok; }
    public static native int readProgress(int max, int progress, int flags, int timerPercent, String[] texts);
    /** 1 valid, 0 absent/invalid, -1 portable fallback; exactly 3 output longs. */
    public static native int parseTimer(String key, long[] output);
    /** Whole percent in high bits, delay or -1 in low bits. */
    public static native long planTimerTick(long remaining, long anchor, long total, long now, boolean interactive);
    public static native long planFrame(int flags, long now, long demoStarted, int progress,
        long timerRemaining, long timerDuration, long timerAnchor,
        long mediaPosition, long mediaDuration, long mediaAnchor, float speed, float correction, long correctionAnchor, int pixels);
    public static native long etaSessionRemaining(long[] state, long now, boolean seeded);
    public static native double etaSessionObserved(long[] state);
    public static native int etaSessionAdd(long[] state, double learned, long now, int percent);
    public static native double etaUpdate(double old, long elapsed, int delta);
    public static native long etaRemaining(double speed, int percent, long elapsed);
    public static native double etaLearn(double previous, double observed);
}
