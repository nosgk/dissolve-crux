#pragma once

#include "dsp/AudioMixerEngine.h"

#include <oboe/Oboe.h>
#include <atomic>
#include <condition_variable>
#include <memory>
#include <mutex>
#include <queue>
#include <string>
#include <thread>
#include <unordered_map>

namespace dissolve {

/**
 * Hardware Oboe audio driver hosting AudioMixerEngine + background Reverb IR builder.
 */
class OboeAudioDriver final
        : public oboe::AudioStreamDataCallback,
          public oboe::AudioStreamErrorCallback {
public:
    OboeAudioDriver() : engine_(48000.0f) {
        startReverbWorker();
    }

    ~OboeAudioDriver() override {
        shutdown();
    }

    bool initStream() {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (stream_) {
            return true;
        }
        return openStreamLocked();
    }

    void shutdown() {
        stopReverbWorker();
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (stream_) {
            stream_->stop();
            stream_->close();
            stream_.reset();
        }
    }

    bool startPlayback() {
        {
            std::lock_guard<std::mutex> lock(streamMutex_);
            if (!stream_ && !openStreamLocked()) {
                return false;
            }
            if (stream_->getState() != oboe::StreamState::Started) {
                const auto result = stream_->requestStart();
                if (result != oboe::Result::OK) {
                    return false;
                }
            }
        }
        engine_.setPlaying(true, 0.08f);
        return true;
    }

    void pausePlayback() {
        engine_.setPlaying(false, 0.08f);
    }

    bool triggerPreview(const std::string& key, float gain) {
        {
            std::lock_guard<std::mutex> lock(streamMutex_);
            if (!stream_ && !openStreamLocked()) {
                return false;
            }
            if (stream_->getState() != oboe::StreamState::Started) {
                const auto result = stream_->requestStart();
                if (result != oboe::Result::OK) {
                    return false;
                }
            }
        }
        return engine_.triggerPreviewByKey(key, gain);
    }

    void stopPreview() {
        engine_.stopPreview();
    }

    void pauseHardwareStream() {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (engine_.isPreviewActive()) {
            return;
        }
        if (stream_ && stream_->getState() == oboe::StreamState::Started) {
            stream_->requestPause();
        }
    }

    int getStreamSampleRate() const {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (stream_) {
            return stream_->getSampleRate();
        }
        return static_cast<int>(engine_.sampleRate());
    }

    int getXRunCount() const {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (stream_) {
            const auto res = stream_->getXRunCount();
            return res ? res.value() : 0;
        }
        return 0;
    }

    dsp::AudioMixerEngine& engine() { return engine_; }

    void registerReverbTarget(
            const std::string& filterId,
            std::shared_ptr<dsp::PartitionedReverbFilter> filter) {
        std::lock_guard<std::mutex> lock(reverbTargetMutex_);
        reverbTargets_[filterId] = std::move(filter);
    }

    void clearReverbTargets() {
        std::lock_guard<std::mutex> lock(reverbTargetMutex_);
        reverbTargets_.clear();
    }

    void scheduleReverbRebuild(const std::string& filterId, float timeSec, float decayRate) {
        const float sr = engine_.sampleRate();
        {
            std::lock_guard<std::mutex> lock(reverbQueueMutex_);
            reverbQueue_.push(ReverbJob{filterId, sr, timeSec, decayRate});
        }
        reverbCv_.notify_one();
    }

    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream* /* audioStream */,
            void* audioData,
            int32_t numFrames) override {
        engine_.renderFrames(static_cast<float*>(audioData), numFrames);
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream* /* audioStream */, oboe::Result error) override {
        if (error != oboe::Result::ErrorDisconnected) {
            return;
        }
        std::lock_guard<std::mutex> lock(streamMutex_);
        stream_.reset();
        if (openStreamLocked() && engine_.isPlaying()) {
            stream_->requestStart();
        }
    }

private:
    struct ReverbJob {
        std::string filterId;
        float sampleRate;
        float timeSec;
        float decayRate;
    };

    dsp::AudioMixerEngine engine_;
    mutable std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;

    std::mutex reverbTargetMutex_;
    std::unordered_map<std::string, std::weak_ptr<dsp::PartitionedReverbFilter>> reverbTargets_;

    std::mutex reverbQueueMutex_;
    std::condition_variable reverbCv_;
    std::queue<ReverbJob> reverbQueue_;
    bool reverbStop_ = false;
    std::thread reverbWorker_;

    bool openStreamLocked() {
        auto configureBuilder = [this](oboe::AudioStreamBuilder& builder, oboe::PerformanceMode mode) {
            builder.setDirection(oboe::Direction::Output)
                    ->setPerformanceMode(mode)
                    ->setSharingMode(oboe::SharingMode::Shared)
                    ->setFormat(oboe::AudioFormat::Float)
                    ->setChannelCount(oboe::ChannelCount::Stereo)
                    ->setUsage(oboe::Usage::Media)
                    ->setContentType(oboe::ContentType::Music)
                    ->setDataCallback(this)
                    ->setErrorCallback(this);
        };

        // Prefer PowerSaving mode to cut audio-thread CPU wakeups and device heating.
        oboe::AudioStreamBuilder builder;
        configureBuilder(builder, oboe::PerformanceMode::PowerSaving);
        oboe::Result result = builder.openStream(stream_);
        if (result != oboe::Result::OK || !stream_) {
            stream_.reset();
            oboe::AudioStreamBuilder fallbackBuilder;
            configureBuilder(fallbackBuilder, oboe::PerformanceMode::None);
            result = fallbackBuilder.openStream(stream_);
        }
        if (result != oboe::Result::OK || !stream_) {
            stream_.reset();
            return false;
        }
        // Use a thermal-friendly buffer size (4x burst, capped to capacity) to minimize callback wakeups.
        const int32_t burst = stream_->getFramesPerBurst();
        const int32_t capacity = stream_->getBufferCapacityInFrames();
        if (burst > 0 && capacity > burst) {
            const int32_t targetBuffer = std::min(capacity, burst * 4);
            if (targetBuffer > stream_->getBufferSizeInFrames()) {
                stream_->setBufferSizeInFrames(targetBuffer);
            }
        }
        engine_.setSampleRate(static_cast<float>(stream_->getSampleRate()));
        return true;
    }

    void startReverbWorker() {
        reverbStop_ = false;
        reverbWorker_ = std::thread([this]() {
            while (true) {
                ReverbJob job;
                {
                    std::unique_lock<std::mutex> lock(reverbQueueMutex_);
                    reverbCv_.wait(lock, [this]() { return reverbStop_ || !reverbQueue_.empty(); });
                    if (reverbStop_) break;
                    // Coalesce rapid slider drags for the same filterId.
                    job = std::move(reverbQueue_.front());
                    reverbQueue_.pop();
                    while (!reverbQueue_.empty() && reverbQueue_.front().filterId == job.filterId) {
                        job = std::move(reverbQueue_.front());
                        reverbQueue_.pop();
                    }
                }
                auto ir = dsp::buildReverbIr(job.sampleRate, job.timeSec, job.decayRate);
                std::lock_guard<std::mutex> tlock(reverbTargetMutex_);
                auto it = reverbTargets_.find(job.filterId);
                if (it != reverbTargets_.end()) {
                    if (auto target = it->second.lock()) {
                        target->setPreparedIr(std::move(ir));
                    }
                }
            }
        });
    }

    void stopReverbWorker() {
        {
            std::lock_guard<std::mutex> lock(reverbQueueMutex_);
            reverbStop_ = true;
        }
        reverbCv_.notify_all();
        if (reverbWorker_.joinable()) {
            reverbWorker_.join();
        }
    }
};

}  // namespace dissolve
