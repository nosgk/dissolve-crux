#include <jni.h>
#include <oboe/Oboe.h>
#include <string>

extern "C" JNIEXPORT jstring JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeGetEngineBanner(
        JNIEnv* env,
        jobject /* thiz */) {
    const bool aaudioSupported = oboe::AudioStreamBuilder::isAAudioRecommended();
    const std::string banner =
            std::string("Oboe ") + OBOE_VERSION_TEXT +
            (aaudioSupported ? " · AAudio" : " · OpenSL ES");
    return env->NewStringUTF(banner.c_str());
}
