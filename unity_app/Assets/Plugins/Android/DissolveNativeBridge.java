package com.dissolvecrux.unity;

/**
 * Direct JNI entrypoints into libdissolve_dsp.so shared between Unity C# and Android Java services.
 */
public final class DissolveNativeBridge {
    static {
        System.loadLibrary("dissolve_dsp");
    }

    private DissolveNativeBridge() {}

    public static native void registerClipDirect(String key, short[] samples, int sampleRateHz, int channels);
    public static native void pauseFromNotification();
    public static native boolean resumeFromNotification();
}
