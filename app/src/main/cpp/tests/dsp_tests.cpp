#include "dsp/AudioMixerEngine.h"

#include <algorithm>
#include <cassert>
#include <cmath>
#include <cstdio>
#include <memory>
#include <vector>

using namespace dissolve::dsp;

namespace {

std::shared_ptr<PcmClip> makeSineClip(
        const std::string& key,
        int sampleRate,
        int channels,
        int frameCount,
        float freqHz,
        float amplitude = 0.5f,
        int cyclesForSeamlessLoop = 0) {
    auto clip = std::make_shared<PcmClip>();
    clip->key = key;
    clip->sampleRateHz = sampleRate;
    clip->channels = channels;
    clip->frameCount = frameCount;
    clip->samples.resize(static_cast<size_t>(frameCount * channels));

    constexpr double kTwoPi = 6.28318530717958647692;
    for (int i = 0; i < frameCount; ++i) {
        const double phase = cyclesForSeamlessLoop > 0
                ? kTwoPi * static_cast<double>(cyclesForSeamlessLoop) * static_cast<double>(i) / frameCount
                : kTwoPi * freqHz * static_cast<double>(i) / sampleRate;
        const float val = amplitude * static_cast<float>(std::sin(phase));
        const auto s16 = static_cast<int16_t>(std::clamp(val * 32767.0f, -32768.0f, 32767.0f));
        if (channels == 1) {
            clip->samples[static_cast<size_t>(i)] = s16;
        } else {
            clip->samples[static_cast<size_t>(i * 2)] = s16;
            clip->samples[static_cast<size_t>(i * 2 + 1)] = s16;
        }
    }
    return clip;
}

void testGainRampsAndSmoothers() {
    LinearRamp ramp;
    ramp.reset(0.0f);
    ramp.rampTo(1.0f, 0.1f, 48000.0f);  // 4800 samples
    assert(ramp.isRamping());
    float prev = ramp.current();
    for (int i = 0; i < 4800; ++i) {
        const float v = ramp.next();
        assert(v >= prev - 1e-6f);
        prev = v;
    }
    assert(!ramp.isRamping());
    assert(std::abs(ramp.current() - 1.0f) < 1e-5f);

    ExpSmoother exp;
    exp.configure(0.05f, 48000.0f);
    exp.reset(0.0f);
    exp.setTarget(1.0f);
    for (int i = 0; i < 24000; ++i) exp.next();
    assert(std::abs(exp.current() - 1.0f) < 1e-3f);
    std::printf("[PASS] testGainRampsAndSmoothers\n");
}

void testStereoPannerBoundaries() {
    float l = 0.0f, r = 0.0f;

    // Mono equal-power law checks
    applyStereoPan(1.0f, 1.0f, 1, -1.0f, l, r);
    assert(std::abs(l - 1.0f) < 1e-5f && std::abs(r) < 1e-5f);

    applyStereoPan(1.0f, 1.0f, 1, 0.0f, l, r);
    assert(std::abs(l - 0.7071067f) < 1e-4f && std::abs(r - 0.7071067f) < 1e-4f);
    assert(std::abs(l * l + r * r - 1.0f) < 1e-4f);

    applyStereoPan(1.0f, 1.0f, 1, 1.0f, l, r);
    assert(std::abs(l) < 1e-5f && std::abs(r - 1.0f) < 1e-5f);

    // Stereo balance boundaries (-1, -0, +0, +1)
    applyStereoPan(0.8f, 0.3f, 2, -1.0f, l, r);
    assert(std::abs(l - 1.1f) < 1e-5f && std::abs(r) < 1e-5f);

    applyStereoPan(0.8f, 0.3f, 2, 0.0f, l, r);
    assert(std::abs(l - 0.8f) < 1e-5f && std::abs(r - 0.3f) < 1e-5f);

    applyStereoPan(0.8f, 0.3f, 2, 0.0001f, l, r);
    assert(std::abs(l - 0.8f) < 1e-3f && std::abs(r - 0.3f) < 1e-3f);

    applyStereoPan(0.8f, 0.3f, 2, 1.0f, l, r);
    assert(std::abs(l) < 1e-5f && std::abs(r - 1.1f) < 1e-5f);
    std::printf("[PASS] testStereoPannerBoundaries\n");
}

void testSeamlessLoopingContinuity() {
    // 44100 Hz integer-cycle periodic clip: exact seamless loop across wrap boundary.
    auto clip = makeSineClip("loop", 44100, 2, 4410, 0.0f, 0.8f, 44);
    LoopingSourceNode node("l1", "Rumble", {clip}, 123);
    node.prepare(48000.0f);
    node.setParameters(1.0f, 1.0f, true, false);

    // Render 2 seconds (~20 loop wraps) and check maximum sample-to-sample jump.
    constexpr int kFrames = 96000;
    std::vector<float> outL(kFrames, 0.0f), outR(kFrames, 0.0f);
    node.render(outL.data(), outR.data(), kFrames);

    float maxStepDelta = 0.0f;
    for (int i = 1; i < kFrames; ++i) {
        maxStepDelta = std::max(maxStepDelta, std::abs(outL[i] - outL[i - 1]));
    }
    // 440 Hz @ 48 kHz max step = 0.8 * 2*pi*440/48000 ≈ 0.046; a discontinuity would jump > 0.5.
    assert(maxStepDelta < 0.06f);
    std::printf("[PASS] testSeamlessLoopingContinuity (maxStepDelta=%.4f)\n", maxStepDelta);
}

void testIntervalSchedulerBoundsAndPolyphony() {
    auto clip = makeSineClip("gurgle_1", 44100, 1, 22050, 300.0f, 0.5f);  // 0.5s mono clip
    IntervalSourceNode node("i1", "Gurgles", {clip}, 42);
    node.prepare(48000.0f);
    node.setParameters(
            1.0f,
            0.25f, 0.60f,  // interval [0.25s, 0.60s]
            0.70f, 1.30f,  // pitch [0.7, 1.3]
            -0.70f, 0.70f, // pan [-0.7, 0.7]
            true, false);

    // Trigger immediately and run for 10 seconds to test overlap & parameter bounds.
    node.triggerNowForTest();
    std::vector<float> outL(1024), outR(1024);
    int maxSimultaneousVoices = 0;
    for (int blk = 0; blk < 470; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        node.render(outL.data(), outR.data(), 1024);
        maxSimultaneousVoices = std::max(maxSimultaneousVoices, node.activeVoiceCount());
        assert(node.lastSampledIntervalSec() >= 0.25f && node.lastSampledIntervalSec() <= 0.60f);
        assert(node.lastSampledPitch() >= 0.70f && node.lastSampledPitch() <= 1.30f);
        assert(node.lastSampledPan() >= -0.70f && node.lastSampledPan() <= 0.70f);
    }
    assert(maxSimultaneousVoices >= 2);
    assert(maxSimultaneousVoices <= static_cast<int>(IntervalSourceNode::kMaxPolyphony));
    std::printf("[PASS] testIntervalSchedulerBoundsAndPolyphony (maxPoly=%d)\n", maxSimultaneousVoices);
}

void testFiltersAndReverb() {
    constexpr float kSr = 48000.0f;
    constexpr int kN = 4096;

    // 1. Lowpass attenuates 8kHz far more than 100Hz
    BiquadFilter lpf(BiquadFilter::Mode::Lowpass, 500.0f);
    lpf.prepare(kSr);
    std::vector<float> lowL(kN), lowR(kN), highL(kN), highR(kN);
    for (int i = 0; i < kN; ++i) {
        lowL[i] = lowR[i] = std::sin(6.2831853f * 100.0f * i / kSr);
        highL[i] = highR[i] = std::sin(6.2831853f * 8000.0f * i / kSr);
    }
    lpf.process(lowL.data(), lowR.data(), kN);
    lpf.resetState();
    lpf.process(highL.data(), highR.data(), kN);
    float rmsLow = 0.0f, rmsHigh = 0.0f;
    for (int i = 1024; i < kN; ++i) {
        rmsLow += lowL[i] * lowL[i];
        rmsHigh += highL[i] * highL[i];
    }
    assert(rmsLow > rmsHigh * 100.0f);

    // 2. StereoWidth Mid/Side exactness
    StereoWidthFilter width0(0.0f);
    width0.prepare(kSr);
    std::vector<float> wL{1.0f, -0.4f}, wR{-0.2f, 0.8f};
    width0.process(wL.data(), wR.data(), 2);
    assert(std::abs(wL[0] - 0.4f) < 1e-5f && std::abs(wR[0] - 0.4f) < 1e-5f);
    assert(std::abs(wL[1] - 0.2f) < 1e-5f && std::abs(wR[1] - 0.2f) < 1e-5f);

    // 3. DelayFilter offset check (L=0ms, R=10ms = 480 samples)
    DelayFilter delay(0.0f, 10.0f);
    delay.prepare(kSr);
    std::vector<float> dL(1024, 0.0f), dR(1024, 0.0f);
    dL[10] = 1.0f;
    dR[10] = 1.0f;
    delay.process(dL.data(), dR.data(), 1024);
    assert(std::abs(dL[10] - 1.0f) < 1e-4f);
    assert(std::abs(dR[490] - 1.0f) < 1e-4f);

    // 4. PartitionedReverb produces non-zero wet tail & safe finite output + IR swap
    PartitionedReverbFilter reverb(0.5f, 1.0f, 0.0f, 1.0f);
    reverb.prepare(kSr);
    std::vector<float> rL(4096, 0.0f), rR(4096, 0.0f);
    rL[0] = 1.0f;
    rR[0] = 1.0f;
    reverb.process(rL.data(), rR.data(), 4096);
    float tailEnergy = 0.0f;
    for (int i = 512; i < 4096; ++i) {
        assert(std::isfinite(rL[i]) && std::isfinite(rR[i]));
        tailEnergy += rL[i] * rL[i] + rR[i] * rR[i];
    }
    assert(tailEnergy > 1e-6f);

    auto newIr = buildReverbIr(kSr, 1.2f, 2.0f);
    reverb.setPreparedIr(newIr);
    reverb.process(rL.data(), rR.data(), 1024);
    assert(std::abs(reverb.timeSec() - 1.2f) < 1e-4f);
    std::printf("[PASS] testFiltersAndReverb (tailEnergy=%.6f)\n", tailEnergy);
}

void testEngineStressAndLimiter() {
    AudioMixerEngine engine(48000.0f);
    auto loudClip = makeSineClip("loud", 44100, 2, 44100, 220.0f, 0.95f);
    engine.registerClip(loudClip);

    auto sc = std::make_shared<SoundscapeNode>("sc1", "Stress");
    for (int k = 0; k < 4; ++k) {
        auto loop = std::make_shared<LoopingSourceNode>(
                "l" + std::to_string(k), "Squishing", engine.resolveClips({"loud"}), k + 1);
        loop->setParameters(1.0f, 1.0f, true, false);
        sc->loopingSources_.push_back(loop);
    }
    engine.replaceSoundscapes({sc});
    engine.setMasterVolume(1.5f);
    engine.setPlaying(true, 0.05f);

    std::vector<float> buf(1024 * 2, 0.0f);
    for (int b = 0; b < 50; ++b) {
        engine.renderFrames(buf.data(), 1024);
        for (float s : buf) {
            assert(std::isfinite(s));
            assert(s >= -1.0f && s <= 1.0f);
        }
    }
    std::printf("[PASS] testEngineStressAndLimiter\n");
}

void testStrictTrackMuteDisableAndActivation() {
    auto clip = makeSineClip("tone", 44100, 1, 22050, 440.0f, 0.5f);

    // 1. Track starting active=false emits exact zeros and spawns 0 voices even with long interval
    IntervalSourceNode disabledNode("i_off", "Guts", {clip}, 77);
    disabledNode.setParameters(1.0f, 5.0f, 12.0f, 1.0f, 1.0f, 0.0f, 0.0f, false, false);
    disabledNode.prepare(48000.0f);

    std::vector<float> outL(4096, 0.0f), outR(4096, 0.0f);
    for (int blk = 0; blk < 20; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        disabledNode.render(outL.data(), outR.data(), 4096);
        assert(disabledNode.activeVoiceCount() == 0);
        for (float s : outL) assert(std::abs(s) < 1e-6f);
    }

    // 2. Enabling active=true wakes promptly (<= 0.12s countdown cap) rather than waiting 12s
    disabledNode.setParameters(1.0f, 5.0f, 12.0f, 1.0f, 1.0f, 0.0f, 0.0f, true, false);
    float energy = 0.0f;
    for (int blk = 0; blk < 10; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        disabledNode.render(outL.data(), outR.data(), 4096);
        for (float s : outL) energy += s * s;
    }
    assert(energy > 1e-2f);

    // 3. Muted track spawns zero new voices once muted
    IntervalSourceNode mutedNode("i_muted", "Guts", {clip}, 88);
    mutedNode.setParameters(1.0f, 0.1f, 0.2f, 1.0f, 1.0f, 0.0f, 0.0f, true, true);
    mutedNode.prepare(48000.0f);
    mutedNode.triggerNowForTest();
    for (int blk = 0; blk < 8; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        mutedNode.render(outL.data(), outR.data(), 4096);
        assert(mutedNode.activeVoiceCount() == 0);
        for (float s : outL) assert(std::abs(s) < 1e-6f);
    }
    std::printf("[PASS] testStrictTrackMuteDisableAndActivation\n");
}

void testStrictPresetSwapVariantUpdateAndPreview() {
    constexpr float kSr = 48000.0f;
    AudioMixerEngine engine(kSr);
    auto clipLow = makeSineClip("clip_low", 44100, 2, 4410, 0.0f, 0.25f, 10);
    auto clipHigh = makeSineClip("clip_high", 44100, 2, 4410, 0.0f, 0.80f, 44);
    engine.registerClip(clipLow);
    engine.registerClip(clipHigh);

    // Build Scene A with looping clipLow (active=true) + Lowpass 500Hz bypassed (active=false)
    auto scA = std::make_shared<SoundscapeNode>("scA", "Scene A");
    auto loopNode = std::make_shared<LoopingSourceNode>("loop_1", "SetLoop", engine.resolveClips({"clip_low"}), 1);
    loopNode->setParameters(1.0f, 1.0f, true, false);
    scA->loopingSources_.push_back(loopNode);

    auto lpf = std::make_shared<BiquadFilter>(BiquadFilter::Mode::Lowpass, 500.0f);
    lpf->setActive(false);  // Bypassed!
    scA->filters_.push_back({"flt_1", "LowpassFilter", lpf});

    engine.commitScene({scA});
    engine.setMasterVolume(1.0f);
    engine.setPlaying(true, 0.01f);

    std::vector<float> buf(1024 * 2, 0.0f);
    // Re-prepare idempotency check
    scA->prepare(kSr);

    for (int b = 0; b < 5; ++b) engine.renderFrames(buf.data(), 1024);
    float peakA = 0.0f;
    for (float s : buf) peakA = std::max(peakA, std::abs(s));
    assert(peakA > 0.15f && peakA < 0.35f);

    // Swap variant live from clip_low (amp 0.25) -> clip_high (amp 0.80) via commitScene update
    auto scA2 = std::make_shared<SoundscapeNode>("scA", "Scene A");
    scA2->loopingSources_.push_back(loopNode);
    scA2->filters_.push_back({"flt_1", "LowpassFilter", lpf});
    engine.commitScene({scA2}, {}, {{loopNode, engine.resolveClips({"clip_high"})}});

    for (int b = 0; b < 5; ++b) engine.renderFrames(buf.data(), 1024);
    float peakHigh = 0.0f;
    for (float s : buf) peakHigh = std::max(peakHigh, std::abs(s));
    assert(peakHigh > 0.60f);

    // Swap to Scene B with no active tracks -> settles to strict silence
    auto scB = std::make_shared<SoundscapeNode>("scB", "Scene B");
    auto offLoop = std::make_shared<LoopingSourceNode>("loop_b", "SetLoop", engine.resolveClips({"clip_high"}), 2);
    offLoop->setParameters(1.0f, 1.0f, false, false);
    scB->loopingSources_.push_back(offLoop);
    engine.commitScene({scB});

    engine.renderFrames(buf.data(), 1024);
    float silentEnergy = 0.0f;
    for (float s : buf) silentEnergy += s * s;
    assert(silentEnergy < 1e-6f);

    // Pause main engine and verify PreviewVoice renders cleanly even while main playback is paused
    engine.setPlaying(false, 0.01f);
    for (int b = 0; b < 3; ++b) engine.renderFrames(buf.data(), 1024);
    assert(!engine.isPreviewActive());

    assert(engine.triggerPreviewByKey("clip_high", 0.9f));
    assert(engine.isPreviewActive());
    float prevPeak = 0.0f;
    for (int b = 0; b < 3; ++b) {
        engine.renderFrames(buf.data(), 1024);
        for (float s : buf) prevPeak = std::max(prevPeak, std::abs(s));
    }
    assert(prevPeak > 0.40f);
    engine.stopPreview();
    for (int b = 0; b < 5; ++b) engine.renderFrames(buf.data(), 1024);
    assert(!engine.isPreviewActive());

    // Prune retaining only clip_low drops clip_high from registry without crashing
    engine.retainClips({"clip_low"});
    assert(engine.resolveClip("clip_low") != nullptr);
    assert(engine.resolveClip("clip_high") == nullptr);

    std::printf("[PASS] testStrictPresetSwapVariantUpdateAndPreview (peakA=%.3f, peakHigh=%.3f, prev=%.3f)\n",
                peakA, peakHigh, prevPeak);
}

void testIntervalNudgeTriggerSoon() {
    auto clip = makeSineClip("nudge_tone", 44100, 1, 22050, 440.0f, 0.5f);
    IntervalSourceNode node("i_nudge", "Guts", {clip}, 99);
    node.setParameters(1.0f, 15.0f, 30.0f, 1.0f, 1.0f, 0.0f, 0.0f, true, false);
    node.prepare(48000.0f);

    // Even when initially active with a long interval, nudging (e.g. Solo) triggers within ~80ms
    node.nudgeTriggerSoon();
    std::vector<float> outL(4096, 0.0f), outR(4096, 0.0f);
    float energy = 0.0f;
    for (int blk = 0; blk < 2; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        node.render(outL.data(), outR.data(), 4096);
        for (float s : outL) energy += s * s;
    }
    assert(energy > 1e-2f);
    std::printf("[PASS] testIntervalNudgeTriggerSoon\n");
}

void testChannelTrimAndLockFreeTelemetry() {
    constexpr float kSr = 48000.0f;
    AudioMixerEngine engine(kSr);
    auto clip = makeSineClip("trim_tone", 44100, 2, 4410, 0.0f, 0.7f, 44);
    engine.registerClip(clip);

    auto sc = std::make_shared<SoundscapeNode>("sc_trim", "TrimTest");
    auto loop = std::make_shared<LoopingSourceNode>("loop_trim", "Rumble", engine.resolveClips({"trim_tone"}), 7);
    loop->setParameters(1.0f, 1.0f, true, false);
    sc->loopingSources_.push_back(loop);

    engine.commitScene({sc});
    engine.setMasterVolume(1.0f);
    // Simulate pillow-mode asymmetric attenuation: Left ear -12 dB (~0.25x), Right ear 0 dB (1.0x)
    engine.setChannelTrim(0.25f, 1.0f);
    engine.setPlaying(true, 0.01f);

    std::vector<float> buf(1024 * 2, 0.0f);
    // Let exponential trim smoother settle (~200ms = 10 blocks)
    for (int b = 0; b < 14; ++b) {
        engine.renderFrames(buf.data(), 1024);
    }

    float telemetry[AudioMixerEngine::kTelemetryFloats] = {0.0f};
    engine.pollTelemetry(telemetry, AudioMixerEngine::kTelemetryFloats);

    const float peakL = telemetry[0];
    const float peakR = telemetry[1];
    const float rmsL = telemetry[2];
    const float rmsR = telemetry[3];
    const int voices = static_cast<int>(telemetry[4]);

    assert(peakR > 0.45f);
    assert(peakL > 0.08f && peakL < peakR * 0.45f);
    assert(rmsR > rmsL * 2.5f);
    assert(voices >= 1);

    float scopeEnergy = 0.0f;
    for (int k = 0; k < AudioMixerEngine::kScopePoints; ++k) {
        scopeEnergy += std::abs(telemetry[6 + k]) + std::abs(telemetry[6 + AudioMixerEngine::kScopePoints + k]);
    }
    assert(scopeEnergy > 0.5f);

    // Pause and verify telemetry decays cleanly toward silence without freezing stale peaks
    engine.setPlaying(false, 0.01f);
    for (int b = 0; b < 4; ++b) engine.renderFrames(buf.data(), 1024);
    for (int p = 0; p < 30; ++p) {
        engine.pollTelemetry(telemetry, AudioMixerEngine::kTelemetryFloats);
    }
    assert(telemetry[0] < 0.01f && telemetry[1] < 0.01f);
    assert(static_cast<int>(telemetry[4]) == 0);

    std::printf("[PASS] testChannelTrimAndLockFreeTelemetry (peakL=%.3f, peakR=%.3f, voices=%d)\n",
                peakL, peakR, voices);
}

}  // namespace

int main() {
    testGainRampsAndSmoothers();
    testStereoPannerBoundaries();
    testSeamlessLoopingContinuity();
    testIntervalSchedulerBoundsAndPolyphony();
    testFiltersAndReverb();
    testEngineStressAndLimiter();
    testStrictTrackMuteDisableAndActivation();
    testStrictPresetSwapVariantUpdateAndPreview();
    testIntervalNudgeTriggerSoon();
    testChannelTrimAndLockFreeTelemetry();
    std::printf("ALL C++ DSP & SCHEDULER TESTS PASSED.\n");
    return 0;
}
