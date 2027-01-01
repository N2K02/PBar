package com.n2k02.pbar;

/** Optional native implementation; callers retain their checked Kotlin fallback. */
public final class NativeApp {
    private NativeApp() {}
    public static final boolean AVAILABLE;
    static { boolean ok; try { System.loadLibrary("n2k02_app_native"); ok = true; }
        catch (LinkageError | SecurityException e) { ok = false; } AVAILABLE = ok; }
    public static native int readProgress(int max, int progress, int flags, int timerPercent, String[] texts);
    public static native long planFrame(int flags, long now, long demoStarted, int progress,
        long timerRemaining, long timerDuration, long timerAnchor,
        long mediaPosition, long mediaDuration, long mediaAnchor, float speed, float correction, long correctionAnchor, int pixels);
    public static native double etaUpdate(double old, long elapsed, int delta);
    public static native long etaRemaining(double speed, int percent, long elapsed);
    public static native double etaLearn(double previous, double observed);
}
