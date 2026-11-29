package com.dissolvecrux.app.audio

/**
 * JNI entrypoint wrapper for the C++20 Oboe native audio engine (`libdissolve_engine.so`).
 */
object NativeAudioBridge {
    init {
        System.loadLibrary("dissolve_engine")
    }

    external fun nativeGetEngineBanner(): String
}
