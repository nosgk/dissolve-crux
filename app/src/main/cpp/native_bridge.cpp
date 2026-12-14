#include "OboeAudioDriver.h"

#include <jni.h>
#include <oboe/Oboe.h>
#include <cmath>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <unordered_set>
#include <vector>

namespace {

std::mutex gControlMutex;
std::unique_ptr<dissolve::OboeAudioDriver> gDriver;

// Live node registries for lock-free/fast parameter updates and state preservation across edits.
std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::SoundscapeNode>> gSoundscapes;
std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::IntervalSourceNode>> gIntervalNodes;
std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::LoopingSourceNode>> gLoopingNodes;
std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::DspFilter>> gFilterNodes;

// Staged scene graph constructed between nativeBeginSceneUpdate() and nativeCommitSceneUpdate().
struct StagedScene {
    std::vector<std::shared_ptr<dissolve::dsp::SoundscapeNode>> soundscapes;
    std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::SoundscapeNode>> soundscapeMap;
    std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::IntervalSourceNode>> intervalMap;
    std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::LoopingSourceNode>> loopingMap;
    std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::DspFilter>> filterMap;
    std::vector<dissolve::dsp::IntervalClipUpdate> intervalClipUpdates;
    std::vector<dissolve::dsp::LoopingClipUpdate> loopingClipUpdates;
    std::vector<std::pair<std::string, std::shared_ptr<dissolve::dsp::PartitionedReverbFilter>>> reverbTargets;
};

std::unique_ptr<StagedScene> gStaged;

// Dedicated isolated offline render session for faster-than-real-time ASMR audio export.
// Uses its own mutex and AudioMixerEngine instance so live playback is never stalled.
struct OfflineRenderSession {
    dissolve::dsp::AudioMixerEngine engine;
    std::vector<std::shared_ptr<dissolve::dsp::SoundscapeNode>> soundscapes;
    std::unordered_map<std::string, std::shared_ptr<dissolve::dsp::SoundscapeNode>> soundscapeMap;
    bool prepared = false;

    explicit OfflineRenderSession(float sampleRate) : engine(sampleRate) {
        engine.setTelemetryEnabled(false);
    }
};

std::mutex gOfflineMutex;
std::unique_ptr<OfflineRenderSession> gOfflineSession;

std::shared_ptr<dissolve::dsp::SoundscapeNode> findOfflineSoundscapeLocked(const std::string& id) {
    if (!gOfflineSession) return nullptr;
    auto it = gOfflineSession->soundscapeMap.find(id);
    return (it != gOfflineSession->soundscapeMap.end()) ? it->second : nullptr;
}

std::string jstringToStd(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* chars = env->GetStringUTFChars(s, nullptr);
    if (!chars) return {};
    std::string out(chars);
    env->ReleaseStringUTFChars(s, chars);
    return out;
}

std::vector<std::string> jstringArrayToVec(JNIEnv* env, jobjectArray arr) {
    std::vector<std::string> out;
    if (!arr) return out;
    const jsize len = env->GetArrayLength(arr);
    out.reserve(static_cast<size_t>(len));
    for (jsize i = 0; i < len; ++i) {
        auto s = static_cast<jstring>(env->GetObjectArrayElement(arr, i));
        out.push_back(jstringToStd(env, s));
        if (s) env->DeleteLocalRef(s);
    }
    return out;
}

dissolve::OboeAudioDriver& ensureDriverLocked() {
    if (!gDriver) {
        gDriver = std::make_unique<dissolve::OboeAudioDriver>();
    }
    return *gDriver;
}

std::shared_ptr<dissolve::dsp::SoundscapeNode> findStagedSoundscape(const std::string& id) {
    if (!gStaged) return nullptr;
    auto it = gStaged->soundscapeMap.find(id);
    return (it != gStaged->soundscapeMap.end()) ? it->second : nullptr;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeGetEngineBanner(
        JNIEnv* env,
        jobject /* thiz */) {
    const bool aaudioSupported = oboe::AudioStreamBuilder::isAAudioRecommended();
    const std::string banner =
            std::string("Oboe ") + OBOE_VERSION_TEXT +
            (aaudioSupported ? " · AAudio" : " · OpenSL ES");
    return env->NewStringUTF(banner.c_str());
}

JNIEXPORT jboolean JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeInitEngine(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto& driver = ensureDriverLocked();
    return driver.initStream() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeShutdownEngine(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    gSoundscapes.clear();
    gIntervalNodes.clear();
    gLoopingNodes.clear();
    gFilterNodes.clear();
    gStaged.reset();
    if (gDriver) {
        gDriver->shutdown();
        gDriver.reset();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeStartPlayback(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto& driver = ensureDriverLocked();
    return driver.startPlayback() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativePausePlayback(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->pausePlayback();
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativePauseHardwareStream(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->pauseHardwareStream();
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeRegisterClip(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jKey,
        jshortArray jSamples,
        jint sampleRateHz,
        jint channels) {
    if (!jSamples || sampleRateHz <= 0 || (channels != 1 && channels != 2)) return;
    const std::string key = jstringToStd(env, jKey);
    const jsize len = env->GetArrayLength(jSamples);
    if (len <= 0) return;

    auto clip = std::make_shared<dissolve::dsp::PcmClip>();
    clip->key = key;
    clip->sampleRateHz = sampleRateHz;
    clip->channels = channels;
    clip->frameCount = len / channels;
    clip->samples.resize(static_cast<size_t>(len));
    env->GetShortArrayRegion(jSamples, 0, len, clip->samples.data());

    std::lock_guard<std::mutex> lock(gControlMutex);
    ensureDriverLocked().engine().registerClip(std::move(clip));
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeSetMasterVolume(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat volume) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->engine().setMasterVolume(volume);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeSetChannelTrim(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat leftGain,
        jfloat rightGain) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto& driver = ensureDriverLocked();
    driver.engine().setChannelTrim(leftGain, rightGain);
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeSetSleepTimerGain(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jfloat gain) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->engine().setSleepTimerGain(gain);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeSetRandomAlgorithm(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jint mode) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    const auto randomMode = dissolve::dsp::randomModeFromInt(mode);
    auto& driver = ensureDriverLocked();
    driver.engine().setRandomMode(randomMode);
    for (auto& pair : gIntervalNodes) {
        if (pair.second) pair.second->setRandomMode(randomMode);
    }
    for (auto& pair : gLoopingNodes) {
        if (pair.second) pair.second->setRandomMode(randomMode);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeSetNativePitch(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jboolean enabled) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    const bool nativePitch = (enabled == JNI_TRUE);
    auto& driver = ensureDriverLocked();
    driver.engine().setNativePitch(nativePitch);
    for (auto& pair : gIntervalNodes) {
        if (pair.second) pair.second->setNativePitch(nativePitch);
    }
    for (auto& pair : gLoopingNodes) {
        if (pair.second) pair.second->setNativePitch(nativePitch);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeBeginSceneUpdate(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    ensureDriverLocked();
    gStaged = std::make_unique<StagedScene>();
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddSoundscape(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jId,
        jstring jName,
        jfloat volume,
        jboolean effectiveMuted) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (!gStaged) return;
    const std::string id = jstringToStd(env, jId);
    const std::string name = jstringToStd(env, jName);

    auto sc = std::make_shared<dissolve::dsp::SoundscapeNode>(id, name);
    sc->setMixState(volume, effectiveMuted == JNI_TRUE);
    gStaged->soundscapes.push_back(sc);
    gStaged->soundscapeMap[id] = sc;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddIntervalSource(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jNodeId,
        jstring jSoundSetId,
        jobjectArray jClipKeys,
        jfloat volume,
        jfloat pitch,
        jfloat intervalMinSec,
        jfloat intervalMaxSec,
        jfloat pitchMin,
        jfloat pitchMax,
        jfloat panMin,
        jfloat panMax,
        jboolean overlayEnabled,
        jint overlayMin,
        jint overlayMax,
        jboolean active,
        jboolean effectiveMuted) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string nodeId = jstringToStd(env, jNodeId);
    const std::string setId = jstringToStd(env, jSoundSetId);
    const auto keys = jstringArrayToVec(env, jClipKeys);

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    auto& engine = ensureDriverLocked().engine();
    std::shared_ptr<dissolve::dsp::IntervalSourceNode> node;
    auto clips = engine.resolveClips(keys);
    auto existing = gIntervalNodes.find(nodeId);
    if (existing != gIntervalNodes.end() && existing->second->soundSetId() == setId) {
        node = existing->second;
        if (!node->clipsMatch(clips)) {
            gStaged->intervalClipUpdates.push_back({node, std::move(clips)});
        }
    } else {
        node = std::make_shared<dissolve::dsp::IntervalSourceNode>(nodeId, setId, std::move(clips));
    }
    node->setRandomMode(engine.randomMode());
    node->setNativePitch(engine.nativePitch());
    node->setParameters(
            volume, intervalMinSec, intervalMaxSec,
            pitchMin, pitchMax, panMin, panMax,
            active == JNI_TRUE, effectiveMuted == JNI_TRUE, pitch,
            overlayEnabled == JNI_TRUE, overlayMin, overlayMax);

    sc->intervalSources_.push_back(node);
    gStaged->intervalMap[nodeId] = node;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddLoopingSource(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jNodeId,
        jstring jSoundSetId,
        jobjectArray jClipKeys,
        jfloat volume,
        jfloat pitch,
        jfloat intervalMinSec,
        jfloat intervalMaxSec,
        jfloat pitchMin,
        jfloat pitchMax,
        jfloat panMin,
        jfloat panMax,
        jboolean overlayEnabled,
        jint overlayMin,
        jint overlayMax,
        jboolean active,
        jboolean effectiveMuted) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string nodeId = jstringToStd(env, jNodeId);
    const std::string setId = jstringToStd(env, jSoundSetId);
    const auto keys = jstringArrayToVec(env, jClipKeys);

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    auto& engine = ensureDriverLocked().engine();
    std::shared_ptr<dissolve::dsp::LoopingSourceNode> node;
    auto clips = engine.resolveClips(keys);
    auto existing = gLoopingNodes.find(nodeId);
    if (existing != gLoopingNodes.end() && existing->second->soundSetId() == setId) {
        node = existing->second;
        if (!node->clipsMatch(clips)) {
            gStaged->loopingClipUpdates.push_back({node, std::move(clips)});
        }
    } else {
        node = std::make_shared<dissolve::dsp::LoopingSourceNode>(nodeId, setId, std::move(clips));
    }
    node->setRandomMode(engine.randomMode());
    node->setNativePitch(engine.nativePitch());
    node->setParameters(
            volume, pitch, intervalMinSec, intervalMaxSec,
            pitchMin, pitchMax, panMin, panMax,
            active == JNI_TRUE, effectiveMuted == JNI_TRUE,
            overlayEnabled == JNI_TRUE, overlayMin, overlayMax);

    sc->loopingSources_.push_back(node);
    gStaged->loopingMap[nodeId] = node;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddBiquadFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jboolean isHighpass,
        jfloat cutoffHz,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    const bool highpass = (isHighpass == JNI_TRUE);
    const auto desiredMode = highpass
            ? dissolve::dsp::BiquadFilter::Mode::Highpass
            : dissolve::dsp::BiquadFilter::Mode::Lowpass;
    const std::string typeName = highpass ? "HighpassFilter" : "LowpassFilter";

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    std::shared_ptr<dissolve::dsp::BiquadFilter> dsp;
    auto existing = gFilterNodes.find(filterId);
    if (existing != gFilterNodes.end()) {
        auto candidate = std::dynamic_pointer_cast<dissolve::dsp::BiquadFilter>(existing->second);
        if (candidate && candidate->mode() == desiredMode) {
            dsp = candidate;
        }
    }
    if (!dsp) {
        dsp = std::make_shared<dissolve::dsp::BiquadFilter>(desiredMode, cutoffHz);
    }
    dsp->setCutoffHz(cutoffHz);
    dsp->setActive(active == JNI_TRUE);

    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, typeName, dsp});
    gStaged->filterMap[filterId] = dsp;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddStereoWidthFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jfloat width,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    std::shared_ptr<dissolve::dsp::StereoWidthFilter> dsp;
    auto existing = gFilterNodes.find(filterId);
    if (existing != gFilterNodes.end()) {
        dsp = std::dynamic_pointer_cast<dissolve::dsp::StereoWidthFilter>(existing->second);
    }
    if (!dsp) {
        dsp = std::make_shared<dissolve::dsp::StereoWidthFilter>(width);
    }
    dsp->setWidth(width);
    dsp->setActive(active == JNI_TRUE);

    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, "StereoWidthFilter", dsp});
    gStaged->filterMap[filterId] = dsp;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddDelayFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jfloat leftDelayMs,
        jfloat rightDelayMs,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    std::shared_ptr<dissolve::dsp::DelayFilter> dsp;
    auto existing = gFilterNodes.find(filterId);
    if (existing != gFilterNodes.end()) {
        dsp = std::dynamic_pointer_cast<dissolve::dsp::DelayFilter>(existing->second);
    }
    if (!dsp) {
        dsp = std::make_shared<dissolve::dsp::DelayFilter>(leftDelayMs, rightDelayMs);
    }
    dsp->setDelaysMs(leftDelayMs, rightDelayMs);
    dsp->setActive(active == JNI_TRUE);

    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, "DelayFilter", dsp});
    gStaged->filterMap[filterId] = dsp;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddReverbFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jfloat timeSec,
        jfloat decayRate,
        jfloat dryMix,
        jfloat wetMix,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    std::shared_ptr<dissolve::dsp::PartitionedReverbFilter> dsp;
    bool irChanged = false;
    auto existing = gFilterNodes.find(filterId);
    if (existing != gFilterNodes.end()) {
        dsp = std::dynamic_pointer_cast<dissolve::dsp::PartitionedReverbFilter>(existing->second);
    }
    if (!dsp) {
        dsp = std::make_shared<dissolve::dsp::PartitionedReverbFilter>(timeSec, decayRate, dryMix, wetMix);
    } else if (std::abs(dsp->timeSec() - timeSec) > 1e-3f || std::abs(dsp->decayRate() - decayRate) > 1e-3f) {
        irChanged = true;
    }
    dsp->setMix(dryMix, wetMix);
    dsp->setActive(active == JNI_TRUE);

    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, "ReverbFilter", dsp});
    gStaged->filterMap[filterId] = dsp;
    gStaged->reverbTargets.emplace_back(filterId, dsp);
    if (irChanged) {
        ensureDriverLocked().scheduleReverbRebuild(filterId, timeSec, decayRate);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeAddAsmrFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jstring jFilterType,
        jfloat p0,
        jfloat p1,
        jfloat p2,
        jfloat p3,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    const std::string filterType = jstringToStd(env, jFilterType);

    std::lock_guard<std::mutex> lock(gControlMutex);
    auto sc = findStagedSoundscape(scId);
    if (!sc) return;

    std::shared_ptr<dissolve::dsp::AsmrDspFilter> dsp;
    auto existing = gFilterNodes.find(filterId);
    if (existing != gFilterNodes.end()) {
        auto candidate = std::dynamic_pointer_cast<dissolve::dsp::AsmrDspFilter>(existing->second);
        if (candidate && filterType == candidate->asmrType()) {
            dsp = candidate;
        }
    }
    if (!dsp) {
        dsp = dissolve::dsp::createAsmrFilter(filterType, p0, p1, p2, p3);
    }
    if (!dsp) return;

    dsp->setParams(p0, p1, p2, p3);
    dsp->setActive(active == JNI_TRUE);

    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, filterType, dsp});
    gStaged->filterMap[filterId] = dsp;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeCommitSceneUpdate(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (!gStaged) return;
    auto& driver = ensureDriverLocked();

    driver.clearReverbTargets();
    for (const auto& pair : gStaged->reverbTargets) {
        driver.registerReverbTarget(pair.first, pair.second);
    }

    driver.engine().commitScene(
            std::move(gStaged->soundscapes),
            std::move(gStaged->intervalClipUpdates),
            std::move(gStaged->loopingClipUpdates));
    gSoundscapes = std::move(gStaged->soundscapeMap);
    gIntervalNodes = std::move(gStaged->intervalMap);
    gLoopingNodes = std::move(gStaged->loopingMap);
    gFilterNodes = std::move(gStaged->filterMap);
    gStaged.reset();
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateSoundscapeMix(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jfloat volume,
        jboolean effectiveMuted) {
    const std::string id = jstringToStd(env, jSoundscapeId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gSoundscapes.find(id);
    if (it != gSoundscapes.end()) {
        it->second->setMixState(volume, effectiveMuted == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateIntervalNode(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jNodeId,
        jfloat volume,
        jfloat pitch,
        jfloat intervalMinSec,
        jfloat intervalMaxSec,
        jfloat pitchMin,
        jfloat pitchMax,
        jfloat panMin,
        jfloat panMax,
        jboolean overlayEnabled,
        jint overlayMin,
        jint overlayMax,
        jboolean active,
        jboolean effectiveMuted) {
    const std::string id = jstringToStd(env, jNodeId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gIntervalNodes.find(id);
    if (it != gIntervalNodes.end()) {
        it->second->setParameters(
                volume, intervalMinSec, intervalMaxSec,
                pitchMin, pitchMax, panMin, panMax,
                active == JNI_TRUE, effectiveMuted == JNI_TRUE, pitch,
                overlayEnabled == JNI_TRUE, overlayMin, overlayMax);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeNudgeIntervalNode(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jNodeId) {
    const std::string id = jstringToStd(env, jNodeId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gIntervalNodes.find(id);
    if (it != gIntervalNodes.end()) {
        it->second->nudgeTriggerSoon();
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateLoopingNode(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jNodeId,
        jfloat volume,
        jfloat pitch,
        jfloat intervalMinSec,
        jfloat intervalMaxSec,
        jfloat pitchMin,
        jfloat pitchMax,
        jfloat panMin,
        jfloat panMax,
        jboolean overlayEnabled,
        jint overlayMin,
        jint overlayMax,
        jboolean active,
        jboolean effectiveMuted) {
    const std::string id = jstringToStd(env, jNodeId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gLoopingNodes.find(id);
    if (it != gLoopingNodes.end()) {
        it->second->setParameters(
                volume, pitch, intervalMinSec, intervalMaxSec,
                pitchMin, pitchMax, panMin, panMax,
                active == JNI_TRUE, effectiveMuted == JNI_TRUE,
                overlayEnabled == JNI_TRUE, overlayMin, overlayMax);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateBiquadFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jFilterId,
        jfloat cutoffHz,
        jboolean active) {
    const std::string id = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gFilterNodes.find(id);
    if (it != gFilterNodes.end()) {
        if (auto f = std::dynamic_pointer_cast<dissolve::dsp::BiquadFilter>(it->second)) {
            f->setCutoffHz(cutoffHz);
            f->setActive(active == JNI_TRUE);
        }
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateStereoWidthFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jFilterId,
        jfloat width,
        jboolean active) {
    const std::string id = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gFilterNodes.find(id);
    if (it != gFilterNodes.end()) {
        if (auto f = std::dynamic_pointer_cast<dissolve::dsp::StereoWidthFilter>(it->second)) {
            f->setWidth(width);
            f->setActive(active == JNI_TRUE);
        }
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateDelayFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jFilterId,
        jfloat leftDelayMs,
        jfloat rightDelayMs,
        jboolean active) {
    const std::string id = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gFilterNodes.find(id);
    if (it != gFilterNodes.end()) {
        if (auto f = std::dynamic_pointer_cast<dissolve::dsp::DelayFilter>(it->second)) {
            f->setDelaysMs(leftDelayMs, rightDelayMs);
            f->setActive(active == JNI_TRUE);
        }
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateReverbFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jFilterId,
        jfloat timeSec,
        jfloat decayRate,
        jfloat dryMix,
        jfloat wetMix,
        jboolean active) {
    const std::string id = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gFilterNodes.find(id);
    if (it != gFilterNodes.end()) {
        if (auto f = std::dynamic_pointer_cast<dissolve::dsp::PartitionedReverbFilter>(it->second)) {
            f->setMix(dryMix, wetMix);
            f->setActive(active == JNI_TRUE);
            if (std::abs(f->timeSec() - timeSec) > 1e-3f || std::abs(f->decayRate() - decayRate) > 1e-3f) {
                ensureDriverLocked().scheduleReverbRebuild(id, timeSec, decayRate);
            }
        }
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeUpdateAsmrFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jFilterId,
        jfloat p0,
        jfloat p1,
        jfloat p2,
        jfloat p3,
        jboolean active) {
    const std::string id = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto it = gFilterNodes.find(id);
    if (it != gFilterNodes.end()) {
        if (auto f = std::dynamic_pointer_cast<dissolve::dsp::AsmrDspFilter>(it->second)) {
            f->setParams(p0, p1, p2, p3);
            f->setActive(active == JNI_TRUE);
        }
    }
}

JNIEXPORT jint JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeGetStreamSampleRate(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    return gDriver ? gDriver->getStreamSampleRate() : 48000;
}

JNIEXPORT jint JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeGetActiveVoiceCount(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    return gDriver ? gDriver->engine().totalActiveVoices() : 0;
}

JNIEXPORT jint JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeGetXRunCount(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    return gDriver ? gDriver->getXRunCount() : 0;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeRetainClips(
        JNIEnv* env,
        jobject /* thiz */,
        jobjectArray jKeptKeys) {
    const auto keys = jstringArrayToVec(env, jKeptKeys);
    std::unordered_set<std::string> kept(keys.begin(), keys.end());
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->engine().retainClips(kept);
    }
}

JNIEXPORT jboolean JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeTriggerPreview(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jKey,
        jfloat gain) {
    const std::string key = jstringToStd(env, jKey);
    std::lock_guard<std::mutex> lock(gControlMutex);
    auto& driver = ensureDriverLocked();
    return driver.triggerPreview(key, gain) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeStopPreview(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->stopPreview();
    }
}

JNIEXPORT jboolean JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeIsPreviewActive(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    return (gDriver && gDriver->engine().isPreviewActive()) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeSetTelemetryEnabled(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jboolean enabled) {
    std::lock_guard<std::mutex> lock(gControlMutex);
    if (gDriver) {
        gDriver->engine().setTelemetryEnabled(enabled == JNI_TRUE);
    }
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativePollAudioTelemetry(
        JNIEnv* env,
        jobject /* thiz */,
        jfloatArray jOutArray) {
    if (!jOutArray) return;
    const jsize len = env->GetArrayLength(jOutArray);
    if (len < dissolve::dsp::AudioMixerEngine::kTelemetryFloats) return;

    float localBuf[dissolve::dsp::AudioMixerEngine::kTelemetryFloats] = {0.0f};
    {
        std::lock_guard<std::mutex> lock(gControlMutex);
        if (gDriver) {
            gDriver->engine().pollTelemetry(
                    localBuf,
                    dissolve::dsp::AudioMixerEngine::kTelemetryFloats);
        }
    }
    env->SetFloatArrayRegion(
            jOutArray,
            0,
            dissolve::dsp::AudioMixerEngine::kTelemetryFloats,
            localBuf);
}

// ============================================================================
// Offline Faster-Than-Real-Time ASMR Audio Render Session
// ============================================================================

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineBegin(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jint sampleRateHz,
        jint randomMode,
        jboolean nativePitch,
        jfloat leftGain,
        jfloat rightGain,
        jfloat masterVolume) {
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    const float sr = (sampleRateHz >= 8000 && sampleRateHz <= 192000)
            ? static_cast<float>(sampleRateHz)
            : 48000.0f;
    gOfflineSession = std::make_unique<OfflineRenderSession>(sr);
    gOfflineSession->engine.setRandomMode(dissolve::dsp::randomModeFromInt(randomMode));
    gOfflineSession->engine.setNativePitch(nativePitch == JNI_TRUE);
    gOfflineSession->engine.setChannelTrim(leftGain, rightGain);
    gOfflineSession->engine.setMasterVolume(masterVolume);
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddSoundscape(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jId,
        jstring jName,
        jfloat volume,
        jboolean effectiveMuted) {
    const std::string id = jstringToStd(env, jId);
    const std::string name = jstringToStd(env, jName);
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    if (!gOfflineSession) return;
    auto sc = std::make_shared<dissolve::dsp::SoundscapeNode>(id, name);
    sc->setMixState(volume, effectiveMuted == JNI_TRUE);
    gOfflineSession->soundscapes.push_back(sc);
    gOfflineSession->soundscapeMap[id] = sc;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddIntervalSource(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jNodeId,
        jstring jSoundSetId,
        jobjectArray jClipKeys,
        jfloat volume,
        jfloat pitch,
        jfloat intervalMinSec,
        jfloat intervalMaxSec,
        jfloat pitchMin,
        jfloat pitchMax,
        jfloat panMin,
        jfloat panMax,
        jboolean overlayEnabled,
        jint overlayMin,
        jint overlayMax,
        jboolean active,
        jboolean effectiveMuted) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string nodeId = jstringToStd(env, jNodeId);
    const std::string setId = jstringToStd(env, jSoundSetId);
    const auto keys = jstringArrayToVec(env, jClipKeys);

    std::vector<std::shared_ptr<const dissolve::dsp::PcmClip>> clips;
    {
        std::lock_guard<std::mutex> ctrlLock(gControlMutex);
        clips = ensureDriverLocked().engine().resolveClips(keys);
    }

    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto node = std::make_shared<dissolve::dsp::IntervalSourceNode>(nodeId, setId, std::move(clips));
    node->setRandomMode(gOfflineSession->engine.randomMode());
    node->setNativePitch(gOfflineSession->engine.nativePitch());
    node->setParameters(
            volume, intervalMinSec, intervalMaxSec,
            pitchMin, pitchMax, panMin, panMax,
            active == JNI_TRUE, effectiveMuted == JNI_TRUE, pitch,
            overlayEnabled == JNI_TRUE, overlayMin, overlayMax);
    sc->intervalSources_.push_back(std::move(node));
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddLoopingSource(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jNodeId,
        jstring jSoundSetId,
        jobjectArray jClipKeys,
        jfloat volume,
        jfloat pitch,
        jfloat intervalMinSec,
        jfloat intervalMaxSec,
        jfloat pitchMin,
        jfloat pitchMax,
        jfloat panMin,
        jfloat panMax,
        jboolean overlayEnabled,
        jint overlayMin,
        jint overlayMax,
        jboolean active,
        jboolean effectiveMuted) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string nodeId = jstringToStd(env, jNodeId);
    const std::string setId = jstringToStd(env, jSoundSetId);
    const auto keys = jstringArrayToVec(env, jClipKeys);

    std::vector<std::shared_ptr<const dissolve::dsp::PcmClip>> clips;
    {
        std::lock_guard<std::mutex> ctrlLock(gControlMutex);
        clips = ensureDriverLocked().engine().resolveClips(keys);
    }

    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto node = std::make_shared<dissolve::dsp::LoopingSourceNode>(nodeId, setId, std::move(clips));
    node->setRandomMode(gOfflineSession->engine.randomMode());
    node->setNativePitch(gOfflineSession->engine.nativePitch());
    node->setParameters(
            volume, pitch, intervalMinSec, intervalMaxSec,
            pitchMin, pitchMax, panMin, panMax,
            active == JNI_TRUE, effectiveMuted == JNI_TRUE,
            overlayEnabled == JNI_TRUE, overlayMin, overlayMax);
    sc->loopingSources_.push_back(std::move(node));
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddBiquadFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jboolean isHighpass,
        jfloat cutoffHz,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    const bool highpass = (isHighpass == JNI_TRUE);
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto dsp = std::make_shared<dissolve::dsp::BiquadFilter>(
            highpass ? dissolve::dsp::BiquadFilter::Mode::Highpass : dissolve::dsp::BiquadFilter::Mode::Lowpass,
            cutoffHz);
    dsp->setActive(active == JNI_TRUE);
    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, highpass ? "HighpassFilter" : "LowpassFilter", dsp});
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddStereoWidthFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jfloat width,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto dsp = std::make_shared<dissolve::dsp::StereoWidthFilter>(width);
    dsp->setActive(active == JNI_TRUE);
    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, "StereoWidthFilter", dsp});
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddDelayFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jfloat leftDelayMs,
        jfloat rightDelayMs,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto dsp = std::make_shared<dissolve::dsp::DelayFilter>(leftDelayMs, rightDelayMs);
    dsp->setActive(active == JNI_TRUE);
    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, "DelayFilter", dsp});
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddReverbFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jfloat timeSec,
        jfloat decayRate,
        jfloat dryMix,
        jfloat wetMix,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto dsp = std::make_shared<dissolve::dsp::PartitionedReverbFilter>(timeSec, decayRate, dryMix, wetMix);
    dsp->setActive(active == JNI_TRUE);
    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, "ReverbFilter", dsp});
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineAddAsmrFilter(
        JNIEnv* env,
        jobject /* thiz */,
        jstring jSoundscapeId,
        jstring jFilterId,
        jstring jFilterType,
        jfloat p0,
        jfloat p1,
        jfloat p2,
        jfloat p3,
        jboolean active) {
    const std::string scId = jstringToStd(env, jSoundscapeId);
    const std::string filterId = jstringToStd(env, jFilterId);
    const std::string filterType = jstringToStd(env, jFilterType);
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    auto sc = findOfflineSoundscapeLocked(scId);
    if (!sc) return;
    auto dsp = dissolve::dsp::createAsmrFilter(filterType, p0, p1, p2, p3);
    if (!dsp) return;
    dsp->setActive(active == JNI_TRUE);
    sc->filters_.push_back(dissolve::dsp::FilterSlot{filterId, filterType, dsp});
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflinePrepare(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    if (!gOfflineSession) return;
    gOfflineSession->engine.commitScene(std::move(gOfflineSession->soundscapes));
    gOfflineSession->soundscapeMap.clear();
    gOfflineSession->engine.setPlaying(true, 0.005f);
    gOfflineSession->prepared = true;
}

JNIEXPORT jboolean JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineRenderChunk(
        JNIEnv* env,
        jobject /* thiz */,
        jfloatArray jOutInterleaved,
        jint numFrames) {
    if (!jOutInterleaved || numFrames <= 0) return JNI_FALSE;
    const jsize len = env->GetArrayLength(jOutInterleaved);
    if (len < numFrames * 2) return JNI_FALSE;

    std::vector<float> localBuf(static_cast<size_t>(numFrames) * 2, 0.0f);
    {
        std::lock_guard<std::mutex> lock(gOfflineMutex);
        if (!gOfflineSession || !gOfflineSession->prepared) return JNI_FALSE;
        gOfflineSession->engine.renderFrames(localBuf.data(), numFrames);
    }
    env->SetFloatArrayRegion(jOutInterleaved, 0, numFrames * 2, localBuf.data());
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_dissolvecrux_app_audio_NativeAudioBridge_nativeOfflineEnd(
        JNIEnv* /* env */,
        jobject /* thiz */) {
    std::lock_guard<std::mutex> lock(gOfflineMutex);
    gOfflineSession.reset();
}

}  // extern "C"
