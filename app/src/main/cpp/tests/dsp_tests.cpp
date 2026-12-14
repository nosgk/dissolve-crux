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
            0.25f, 0.60f,  // interval [0.25s, 0.60s] measured AFTER last material finishes
            0.70f, 1.30f,  // pitch [0.7, 1.3]
            -0.70f, 0.70f, // pan [-0.7, 0.7]
            true, false);

    // Trigger immediately and run for 10 seconds to test non-overlap & parameter bounds.
    node.triggerNowForTest();
    std::vector<float> outL(1024), outR(1024);
    int maxSimultaneousVoices = 0;
    int retriggerTransitions = 0;
    int prevVoices = 0;
    for (int blk = 0; blk < 470; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        node.render(outL.data(), outR.data(), 1024);
        const int curVoices = node.activeVoiceCount();
        if (prevVoices == 0 && curVoices > 0) ++retriggerTransitions;
        prevVoices = curVoices;
        maxSimultaneousVoices = std::max(maxSimultaneousVoices, curVoices);
        assert(node.lastSampledIntervalSec() >= 0.25f && node.lastSampledIntervalSec() <= 0.60f);
        assert(node.lastSampledPitch() >= 0.70f && node.lastSampledPitch() <= 1.30f);
        assert(node.lastSampledPan() >= -0.70f && node.lastSampledPan() <= 0.70f);
    }
    // Without overlay, interval starts after previous material ends -> strictly 1 voice at a time.
    assert(maxSimultaneousVoices == 1);
    assert(retriggerTransitions >= 6);
    std::printf("[PASS] testIntervalSchedulerBoundsAndPolyphony (maxPoly=%d, triggers=%d)\n",
                maxSimultaneousVoices, retriggerTransitions);
}

void testIntervalPostFinishTimingAndOverlayBurst() {
    constexpr float kSr = 48000.0f;
    // 1. Single material (1.0s @ 48kHz) with fixed interval [0.50s, 0.50s]:
    //    Play [0.0s..1.0s], wait silently [1.0s..1.5s], next trigger starts at ~1.50s (NOT 0.50s!).
    auto clip1s = makeSineClip("one_sec", 48000, 1, 48000, 440.0f, 0.6f, 440);
    IntervalSourceNode node("i_post", "PostFinish", {clip1s}, 101);
    node.setParameters(1.0f, 0.50f, 0.50f, 1.0f, 1.0f, 0.0f, 0.0f, true, false, 1.0f, false, 2, 2);
    node.prepare(kSr);
    node.triggerNowForTest();

    constexpr int kTotalFrames = 96000;  // 2.0s
    std::vector<float> outL(kTotalFrames, 0.0f), outR(kTotalFrames, 0.0f);
    // Render in realistic 512-frame chunks
    for (int off = 0; off < kTotalFrames; off += 512) {
        const int n = std::min(512, kTotalFrames - off);
        node.render(outL.data() + off, outR.data() + off, n);
    }

    // Check active energy in [0.10s..0.90s]
    float firstPlayEnergy = 0.0f;
    for (int i = 4800; i < 43200; ++i) firstPlayEnergy += outL[i] * outL[i];
    assert(firstPlayEnergy > 100.0f);

    // Check strict silence during post-finish wait [1.02s..1.48s]
    float gapPeak = 0.0f;
    for (int i = 48960; i < 71040; ++i) gapPeak = std::max(gapPeak, std::abs(outL[i]));
    assert(gapPeak < 1e-5f);

    // Find exact sample where second trigger begins (should be ~72002 = 1.500s)
    int secondStart = -1;
    for (int i = 50000; i < kTotalFrames; ++i) {
        if (std::abs(outL[i]) > 1e-3f) {
            secondStart = i;
            break;
        }
    }
    assert(secondStart >= 71950 && secondStart <= 72100);

    // 2. Overlay burst with clipShort (0.4s) + clipLong (1.1s), overlay=[2,2], interval=[0.4s, 0.4s]:
    //    Next burst must wait until the LAST (1.1s) clip finishes -> starts at ~1.50s (72000 frames)!
    auto clipShort = makeSineClip("short_04", 48000, 1, 19200, 440.0f, 0.5f, 176);
    auto clipLong = makeSineClip("long_11", 48000, 1, 52800, 300.0f, 0.5f, 330);
    IntervalSourceNode burstNode("i_burst", "BurstPostFinish", {clipShort, clipLong}, 202);
    burstNode.setParameters(1.0f, 0.40f, 0.40f, 1.0f, 1.0f, 0.0f, 0.0f, true, false, 1.0f, true, 2, 2);
    burstNode.prepare(kSr);
    burstNode.triggerNowForTest();

    std::fill(outL.begin(), outL.end(), 0.0f);
    std::fill(outR.begin(), outR.end(), 0.0f);
    int voicesAt02s = 0, voicesAt07s = 0, voicesAt13s = 0, voicesAt16s = 0;
    for (int off = 0; off < kTotalFrames; off += 480) {  // 10ms steps
        const int n = std::min(480, kTotalFrames - off);
        burstNode.render(outL.data() + off, outR.data() + off, n);
        if (off == 9600) voicesAt02s = burstNode.activeVoiceCount();   // 0.2s: both playing
        if (off == 33600) voicesAt07s = burstNode.activeVoiceCount();  // 0.7s: short ended, long still playing
        if (off == 62400) voicesAt13s = burstNode.activeVoiceCount();  // 1.3s: both ended, waiting 0.4s
        if (off == 76800) voicesAt16s = burstNode.activeVoiceCount();  // 1.6s: second burst active (2 voices)
    }
    assert(voicesAt02s == 2);
    assert(voicesAt07s == 1);
    assert(voicesAt13s == 0);
    assert(voicesAt16s == 2);

    float burstGapPeak = 0.0f;
    for (int i = 53280; i < 71520; ++i) {  // [1.11s..1.49s] must be silent
        burstGapPeak = std::max(burstGapPeak, std::abs(outL[i]));
    }
    assert(burstGapPeak < 1e-5f);

    std::printf("[PASS] testIntervalPostFinishTimingAndOverlayBurst (secondStart=%d, v02=%d, v07=%d, v13=%d, v16=%d)\n",
                secondStart, voicesAt02s, voicesAt07s, voicesAt13s, voicesAt16s);
}

void testMutedSoundscapeSkipAndTelemetryToggle() {
    constexpr float kSr = 48000.0f;
    AudioMixerEngine engine(kSr);
    auto clip = makeSineClip("opt_tone", 48000, 2, 4800, 440.0f, 0.6f, 44);
    engine.registerClip(clip);

    auto scMuted = std::make_shared<SoundscapeNode>("sc_muted", "MutedLayer");
    scMuted->setMixState(1.0f, true);
    auto loopMuted = std::make_shared<LoopingSourceNode>("l_m", "Rumble", engine.resolveClips({"opt_tone"}), 11);
    loopMuted->setParameters(1.0f, 1.0f, true, false);
    scMuted->loopingSources_.push_back(loopMuted);
    scMuted->filters_.push_back({"rev_m", "ReverbFilter", std::make_shared<PartitionedReverbFilter>(1.0f, 1.0f, 0.8f, 0.5f)});

    auto scLive = std::make_shared<SoundscapeNode>("sc_live", "LiveLayer");
    scLive->setMixState(1.0f, false);
    auto loopLive = std::make_shared<LoopingSourceNode>("l_l", "Rumble", engine.resolveClips({"opt_tone"}), 12);
    loopLive->setParameters(1.0f, 1.0f, true, false);
    scLive->loopingSources_.push_back(loopLive);

    engine.commitScene({scMuted, scLive});
    engine.setTelemetryEnabled(false);
    engine.setPlaying(true, 0.01f);

    std::vector<float> buf(1024 * 2, 0.0f);
    for (int b = 0; b < 6; ++b) engine.renderFrames(buf.data(), 1024);

    // Muted soundscape skipped rendering -> its looping voice readPos never advanced!
    assert(loopMuted->readPos() == 0.0);
    assert(loopLive->readPos() > 100.0);

    // Telemetry disabled -> peak/RMS stay 0 while audio output is full amplitude
    float audioPeak = 0.0f;
    for (float s : buf) audioPeak = std::max(audioPeak, std::abs(s));
    assert(audioPeak > 0.4f);

    float tel[AudioMixerEngine::kTelemetryFloats] = {0.0f};
    engine.pollTelemetry(tel, AudioMixerEngine::kTelemetryFloats);
    assert(tel[0] == 0.0f && tel[1] == 0.0f);

    // Re-enable telemetry -> peak immediately reports non-zero
    engine.setTelemetryEnabled(true);
    engine.renderFrames(buf.data(), 1024);
    engine.pollTelemetry(tel, AudioMixerEngine::kTelemetryFloats);
    assert(tel[0] > 0.3f && tel[1] > 0.3f);

    std::printf("[PASS] testMutedSoundscapeSkipAndTelemetryToggle (audioPeak=%.3f, telPeakL=%.3f)\n",
                audioPeak, tel[0]);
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

void testAll15AsmrFilters() {
    constexpr float kSr = 48000.0f;
    constexpr int kN = 4096;

    struct Case {
        const char* type;
        float p0, p1, p2, p3;
    };
    const Case cases[] = {
            {"BinauralOrbit", 0.25f, 0.90f, 0.80f, 1.0f},
            {"ProximityPull", 0.30f, 0.70f, 0.15f, 0.50f},
            {"OrganicDrift", 0.50f, 0.85f, 0.40f, 0.65f},
            {"DopplerSweep", 0.35f, 0.60f, 0.85f, 0.90f},
            {"OcclusionFilter", 0.85f, 0.60f, 0.20f, 1.0f},
            {"BoneConduction", 0.50f, 0.70f, 0.55f, 0.75f},
            {"MicroSpaceReverb", 2.0f, 0.50f, 0.60f, 0.18f},
            {"ParallelIntimateComp", 0.65f, 0.50f, 0.50f, 0.55f},
            {"SilkyDeEsser", 0.75f, 6500.0f, 0.20f, 0.30f},
            {"TactileSubBass", 0.60f, 0.50f, 65.0f, 0.80f},
            {"PingPongEcho", 200.0f, 0.40f, 2200.0f, 0.45f},
            {"GranularMelt", 0.72f, 100.0f, 0.50f, 0.70f},
            {"BreathingModulator", 6.0f, 0.40f, 0.65f, 0.75f},
            {"BinauralBeats", 180.0f, 5.5f, 0.10f, 0.35f},
            {"Whisperizer", 0.75f, 0.50f, 0.65f, 0.40f},
    };

    for (const auto& c : cases) {
        auto f = createAsmrFilter(c.type, c.p0, c.p1, c.p2, c.p3);
        assert(f != nullptr);
        assert(std::string(f->asmrType()) == c.type);
        f->prepare(kSr);

        std::vector<float> l(kN), r(kN);
        for (int i = 0; i < kN; ++i) {
            const float t = static_cast<float>(i) / kSr;
            l[i] = 0.25f * std::sin(6.2831853f * 220.0f * t) + 0.15f * std::sin(6.2831853f * 6500.0f * t);
            r[i] = 0.25f * std::sin(6.2831853f * 220.0f * t) + 0.15f * std::sin(6.2831853f * 6500.0f * t);
        }

        f->process(l.data(), r.data(), kN);
        float energy = 0.0f;
        for (int i = 0; i < kN; ++i) {
            assert(std::isfinite(l[i]) && std::isfinite(r[i]));
            assert(std::abs(l[i]) < 10.0f && std::abs(r[i]) < 10.0f);
            energy += l[i] * l[i] + r[i] * r[i];
        }
        assert(energy > 1e-4f);

        // Verify live parameter update + bypass stability
        f->setParams(c.p0, c.p1 * 0.8f, c.p2, c.p3);
        f->setActive(false);
        f->process(l.data(), r.data(), kN);
        for (int i = 0; i < kN; ++i) {
            assert(std::isfinite(l[i]) && std::isfinite(r[i]));
        }
    }

    // Specific acoustic check: OcclusionFilter strongly attenuates 7kHz vs 100Hz at depth=0.95
    auto occ = createAsmrFilter("OcclusionFilter", 0.95f, 0.5f, 0.0f, 1.0f);
    occ->prepare(kSr);
    std::vector<float> loL(kN), loR(kN), hiL(kN), hiR(kN);
    for (int i = 0; i < kN; ++i) {
        loL[i] = loR[i] = 0.5f * std::sin(6.2831853f * 100.0f * i / kSr);
        hiL[i] = hiR[i] = 0.5f * std::sin(6.2831853f * 7000.0f * i / kSr);
    }
    occ->process(loL.data(), loR.data(), kN);
    auto occ2 = createAsmrFilter("OcclusionFilter", 0.95f, 0.5f, 0.0f, 1.0f);
    occ2->prepare(kSr);
    occ2->process(hiL.data(), hiR.data(), kN);
    float eLo = 0.0f, eHi = 0.0f;
    for (int i = 1024; i < kN; ++i) {
        eLo += loL[i] * loL[i];
        eHi += hiL[i] * hiL[i];
    }
    assert(eLo > eHi * 500.0f);

    // Specific acoustic check: BinauralBeats generates non-zero stereo carrier even on silent input
    auto bb = createAsmrFilter("BinauralBeats", 180.0f, 6.0f, 0.12f, 0.2f);
    bb->prepare(kSr);
    std::vector<float> silL(kN, 0.0f), silR(kN, 0.0f);
    bb->process(silL.data(), silR.data(), kN);
    float beatDiff = 0.0f;
    for (int i = 0; i < kN; ++i) beatDiff += std::abs(silL[i] - silR[i]);
    assert(beatDiff > 5.0f);

    std::printf("[PASS] testAll15AsmrFilters\n");
}

void testUnifiedLoopingSourceAndUnboundedTrim() {
    constexpr float kSr = 48000.0f;
    auto clipA = makeSineClip("loop_a", 44100, 1, 4410, 0.0f, 0.4f, 22);
    auto clipB = makeSineClip("loop_b", 44100, 1, 4410, 0.0f, 0.6f, 44);

    // Test LoopingSourceNode panning to hard left [-0.9, -0.9] and multi-clip crossfading
    LoopingSourceNode loop("u_loop", "CustomFolder", {clipA, clipB}, 55);
    loop.setParameters(1.0f, 1.0f, 0.25f, 0.30f, 0.95f, 1.05f, -0.90f, -0.90f, true, false);
    loop.prepare(kSr);

    std::vector<float> outL(4096, 0.0f), outR(4096, 0.0f);
    float sumL = 0.0f, sumR = 0.0f;
    for (int b = 0; b < 8; ++b) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        loop.render(outL.data(), outR.data(), 4096);
        for (int i = 0; i < 4096; ++i) {
            assert(std::isfinite(outL[i]) && std::isfinite(outR[i]));
            sumL += outL[i] * outL[i];
            sumR += outR[i] * outR[i];
        }
    }
    assert(sumL > sumR * 8.0f);

    // Test unbounded high channel trim (+30dB = ~31.6x) safely soft-limited
    AudioMixerEngine engine(kSr);
    engine.registerClip(clipA);
    auto sc = std::make_shared<SoundscapeNode>("sc_ub", "Unbounded");
    auto lNode = std::make_shared<LoopingSourceNode>("l_ub", "Set", engine.resolveClips({"loop_a"}), 9);
    lNode->setParameters(0.05f, 1.0f, true, false);
    sc->loopingSources_.push_back(lNode);
    engine.commitScene({sc});
    engine.setChannelTrim(31.6227f, 0.001f);  // L = +30dB, R = -60dB
    engine.setPlaying(true, 0.01f);

    std::vector<float> buf(1024 * 2, 0.0f);
    for (int b = 0; b < 14; ++b) engine.renderFrames(buf.data(), 1024);
    float maxL = 0.0f, maxR = 0.0f;
    for (int i = 0; i < 1024; ++i) {
        assert(std::isfinite(buf[i * 2]) && std::isfinite(buf[i * 2 + 1]));
        assert(std::abs(buf[i * 2]) <= 1.0f && std::abs(buf[i * 2 + 1]) <= 1.0f);
        maxL = std::max(maxL, std::abs(buf[i * 2]));
        maxR = std::max(maxR, std::abs(buf[i * 2 + 1]));
    }
    assert(maxL > 0.50f && maxR < 0.01f);
    std::printf("[PASS] testUnifiedLoopingSourceAndUnboundedTrim (maxL=%.3f, maxR=%.5f)\n", maxL, maxR);
}

void testTrueRandomAndAntiRepeatModes() {
    // 1. OS-seeded TrueRandomEngine produces distinct streams and hits all buckets uniformly.
    TrueRandomEngine osA(0);
    TrueRandomEngine osB(0);
    bool anyDiff = false;
    std::array<int, 10> buckets{};
    for (int i = 0; i < 1000; ++i) {
        const uint64_t a = osA.nextU64();
        const uint64_t b = osB.nextU64();
        if (a != b) anyDiff = true;
        buckets[osA.nextIndex(10)]++;
    }
    assert(anyDiff);
    for (int c : buckets) {
        assert(c > 40 && c < 180);
    }

    // 2. ReduceRepeat shuffle bag covers all N items per cycle and avoids immediate repeats across boundaries.
    TrueRandomEngine rng(1337);
    AntiRepeatSelector selector;
    selector.reset(6);
    std::array<bool, 6> seenFirstCycle{};
    size_t prev = 999;
    for (int i = 0; i < 60; ++i) {
        size_t idx = 0;
        const size_t n = selector.draw(1, RandomMode::ReduceRepeat, rng, &idx, 1);
        assert(n == 1 && idx < 6);
        if (i < 6) seenFirstCycle[idx] = true;
        if (i > 0) assert(idx != prev);
        prev = idx;
    }
    for (bool s : seenFirstCycle) assert(s);

    // 3. Standard mode is independent & memoryless (exhibits natural consecutive repeats over 200 draws on N=4).
    selector.reset(4);
    int consecutiveRepeats = 0;
    std::array<int, 4> stdCounts{};
    prev = 999;
    for (int i = 0; i < 200; ++i) {
        size_t idx = 0;
        const size_t n = selector.draw(1, RandomMode::Standard, rng, &idx, 1);
        assert(n == 1 && idx < 4);
        stdCounts[idx]++;
        if (i > 0 && idx == prev) ++consecutiveRepeats;
        prev = idx;
    }
    for (int c : stdCounts) assert(c > 15);
    assert(consecutiveRepeats > 10);

    // 4. Multi-item draw (overlay burst) returns strictly distinct indices.
    selector.reset(6);
    for (int i = 0; i < 30; ++i) {
        std::array<size_t, 4> burst{};
        const size_t n = selector.draw(4, RandomMode::ReduceRepeat, rng, burst.data(), 4);
        assert(n == 4);
        for (size_t a = 0; a < n; ++a) {
            for (size_t b = a + 1; b < n; ++b) {
                assert(burst[a] != burst[b]);
            }
        }
    }
    std::printf("[PASS] testTrueRandomAndAntiRepeatModes (stdRepeats=%d)\n", consecutiveRepeats);
}

void testMaterialOverlayIntervalAndLooping() {
    constexpr float kSr = 48000.0f;
    std::vector<std::shared_ptr<const PcmClip>> clips;
    for (int i = 0; i < 6; ++i) {
        clips.push_back(makeSineClip(
                "clip_" + std::to_string(i),
                44100,
                1,
                22050,
                220.0f + 55.0f * static_cast<float>(i),
                0.45f,
                22 + i * 3));
    }

    // 1. IntervalSourceNode defaults to single-random (1 material per trigger)
    IntervalSourceNode iNode("i_ov", "Gurgles", clips, 2026);
    iNode.setParameters(1.0f, 5.0f, 8.0f, 0.9f, 1.1f, -0.5f, 0.5f, true, false, 1.0f, false, 2, 4);
    iNode.prepare(kSr);
    iNode.triggerNowForTest();
    std::vector<float> outL(1024, 0.0f), outR(1024, 0.0f);
    iNode.render(outL.data(), outR.data(), 1024);
    assert(iNode.lastSpawnedCount() == 1);
    assert(iNode.activeVoiceCount() == 1);

    // 2. Enabling overlay [2..4] spawns 2..4 distinct simultaneous voices per trigger
    iNode.setParameters(1.0f, 5.0f, 8.0f, 0.9f, 1.1f, -0.5f, 0.5f, true, false, 1.0f, true, 2, 4);
    int minBurst = 99, maxBurst = 0;
    for (int t = 0; t < 24; ++t) {
        iNode.triggerNowForTest();
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        iNode.render(outL.data(), outR.data(), 512);
        const int spawned = iNode.lastSpawnedCount();
        assert(spawned >= 2 && spawned <= 4);
        minBurst = std::min(minBurst, spawned);
        maxBurst = std::max(maxBurst, spawned);
        for (int s = 0; s < 512; ++s) {
            assert(std::isfinite(outL[s]) && std::isfinite(outR[s]));
        }
    }
    assert(maxBurst > minBurst);

    // 3. LoopingSourceNode defaults to 1 random clip, overlays [2..4] when enabled, and cleanly returns to 1
    LoopingSourceNode lNode("l_ov", "Loops", clips, 2027);
    lNode.setParameters(1.0f, 1.0f, 4.0f, 6.0f, 0.95f, 1.05f, -0.5f, 0.5f, true, false, false, 2, 4);
    lNode.prepare(kSr);
    assert(lNode.nonFadingVoiceCount() == 1);

    lNode.setParameters(1.0f, 1.0f, 4.0f, 6.0f, 0.95f, 1.05f, -0.5f, 0.5f, true, false, true, 2, 4);
    std::fill(outL.begin(), outL.end(), 0.0f);
    std::fill(outR.begin(), outR.end(), 0.0f);
    lNode.render(outL.data(), outR.data(), 1024);
    const int overlaidCount = lNode.nonFadingVoiceCount();
    assert(overlaidCount >= 2 && overlaidCount <= 4);

    // Disable overlay -> fades extra layers down and returns strictly to 1 non-fading loop
    lNode.setParameters(1.0f, 1.0f, 4.0f, 6.0f, 0.95f, 1.05f, -0.5f, 0.5f, true, false, false, 2, 4);
    for (int blk = 0; blk < 20; ++blk) {
        std::fill(outL.begin(), outL.end(), 0.0f);
        std::fill(outR.begin(), outR.end(), 0.0f);
        lNode.render(outL.data(), outR.data(), 1024);
        for (int s = 0; s < 1024; ++s) {
            assert(std::isfinite(outL[s]) && std::isfinite(outR[s]));
        }
    }
    assert(lNode.nonFadingVoiceCount() == 1);
    assert(lNode.activeVoiceCount() == 1);

    std::printf("[PASS] testMaterialOverlayIntervalAndLooping (burst=%d..%d, loopOverlay=%d)\n",
                minBurst, maxBurst, overlaidCount);
}

int countPositiveZeroCrossings(const std::vector<float>& buf, int startIdx, int endIdx) {
    int crossings = 0;
    const int lo = std::max(1, startIdx);
    const int hi = std::min(static_cast<int>(buf.size()), endIdx);
    for (int i = lo; i < hi; ++i) {
        if (buf[static_cast<size_t>(i - 1)] <= 0.0f && buf[static_cast<size_t>(i)] > 0.0f) {
            ++crossings;
        }
    }
    return crossings;
}

void testNativePitchBypassFakePitchShift() {
    constexpr float kSr = 48000.0f;
    // 480 Hz exact periodic sine at 48 kHz (100 samples/cycle, 480 cycles in 1.0s)
    auto clip = makeSineClip("native_tone", 48000, 1, 48000, 480.0f, 0.7f, 480);

    // 1. IntervalSourceNode: with nativePitch=true, pitch=1.8 & pitchMin/Max=[1.5, 2.0] still plays strictly at 1.0x (480 Hz)
    IntervalSourceNode iNode("i_np", "Gurgles", {clip}, 9001);
    iNode.setNativePitch(true);
    iNode.setParameters(1.0f, 5.0f, 8.0f, 1.5f, 2.0f, 0.0f, 0.0f, true, false, 1.8f, false, 2, 3);
    iNode.prepare(kSr);
    iNode.triggerNowForTest();
    std::vector<float> iOutL(24000, 0.0f), iOutR(24000, 0.0f);  // 0.5s => expect ~240 cycles at 480 Hz
    iNode.render(iOutL.data(), iOutR.data(), 24000);
    assert(std::abs(iNode.lastEffectivePitchRate() - 1.0f) < 1e-5f);
    const int iNativeCrossings = countPositiveZeroCrossings(iOutL, 2000, 22000);  // 20000 frames = 200 cycles @ 480 Hz
    assert(std::abs(iNativeCrossings - 200) <= 3);

    // Turning nativePitch OFF restores configured high pitch rate (>= 2.7x => >= 500 cycles in 20000 frames)
    iNode.setNativePitch(false);
    iNode.triggerNowForTest();
    std::fill(iOutL.begin(), iOutL.end(), 0.0f);
    std::fill(iOutR.begin(), iOutR.end(), 0.0f);
    iNode.render(iOutL.data(), iOutR.data(), 12000);
    assert(iNode.lastEffectivePitchRate() >= 2.5f);

    // 2. LoopingSourceNode: pitch=2.0, pitchMin=1.5, pitchMax=1.5 with nativePitch=true plays strictly at 480 Hz
    LoopingSourceNode lNode("l_np", "Rumble", {clip}, 9002);
    lNode.setNativePitch(true);
    lNode.setParameters(1.0f, 2.0f, 4.0f, 6.0f, 1.5f, 1.5f, 0.0f, 0.0f, true, false, false, 2, 3);
    lNode.prepare(kSr);

    std::vector<float> lOutL(24000, 0.0f), lOutR(24000, 0.0f);
    lNode.render(lOutL.data(), lOutR.data(), 24000);
    const int lNativeCrossings = countPositiveZeroCrossings(lOutL, 2000, 22000);
    assert(std::abs(lNativeCrossings - 200) <= 3);

    // Changing pitch knobs while nativePitch=true ("假变调") keeps output strictly at 480 Hz!
    lNode.setParameters(1.0f, 0.5f, 4.0f, 6.0f, 0.6f, 0.6f, 0.0f, 0.0f, true, false, false, 2, 3);
    std::fill(lOutL.begin(), lOutL.end(), 0.0f);
    std::fill(lOutR.begin(), lOutR.end(), 0.0f);
    lNode.render(lOutL.data(), lOutR.data(), 24000);
    const int lFakeShiftCrossings = countPositiveZeroCrossings(lOutL, 2000, 22000);
    assert(std::abs(lFakeShiftCrossings - 200) <= 3);

    // Turning nativePitch OFF glides to configured 0.5 * 0.6 = 0.30x => ~60 cycles in 20000 frames after settling
    lNode.setNativePitch(false);
    std::vector<float> settleL(48000, 0.0f), settleR(48000, 0.0f);
    lNode.render(settleL.data(), settleR.data(), 48000);
    std::fill(lOutL.begin(), lOutL.end(), 0.0f);
    std::fill(lOutR.begin(), lOutR.end(), 0.0f);
    lNode.render(lOutL.data(), lOutR.data(), 24000);
    const int lRealShiftCrossings = countPositiveZeroCrossings(lOutL, 2000, 22000);
    assert(lRealShiftCrossings >= 52 && lRealShiftCrossings <= 70);

    // 3. AudioMixerEngine propagates nativePitch across commitScene()
    AudioMixerEngine engine(kSr);
    engine.registerClip(clip);
    engine.setNativePitch(true);
    auto sc = std::make_shared<SoundscapeNode>("sc_np", "NativePitchTest");
    auto loopChild = std::make_shared<LoopingSourceNode>("l_eng", "Rumble", engine.resolveClips({"native_tone"}), 77);
    loopChild->setParameters(1.0f, 2.0f, 4.0f, 6.0f, 1.5f, 1.5f, 0.0f, 0.0f, true, false, false, 2, 3);
    sc->loopingSources_.push_back(loopChild);
    engine.commitScene({sc});
    assert(loopChild->nativePitch());

    std::printf("[PASS] testNativePitchBypassFakePitchShift (iNative=%d, lNative=%d, lFake=%d, lReal=%d)\n",
                iNativeCrossings, lNativeCrossings, lFakeShiftCrossings, lRealShiftCrossings);
}

}  // namespace

int main() {
    testGainRampsAndSmoothers();
    testStereoPannerBoundaries();
    testSeamlessLoopingContinuity();
    testIntervalSchedulerBoundsAndPolyphony();
    testIntervalPostFinishTimingAndOverlayBurst();
    testMutedSoundscapeSkipAndTelemetryToggle();
    testFiltersAndReverb();
    testEngineStressAndLimiter();
    testStrictTrackMuteDisableAndActivation();
    testStrictPresetSwapVariantUpdateAndPreview();
    testIntervalNudgeTriggerSoon();
    testChannelTrimAndLockFreeTelemetry();
    testAll15AsmrFilters();
    testUnifiedLoopingSourceAndUnboundedTrim();
    testTrueRandomAndAntiRepeatModes();
    testMaterialOverlayIntervalAndLooping();
    testNativePitchBypassFakePitchShift();
    std::printf("ALL C++ DSP & SCHEDULER TESTS PASSED.\n");
    return 0;
}
