#pragma once
#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

namespace openstation {
class OfflineAsrStream;

// Local Russian speech recognition; never sends microphone samples to a server.
class OfflineAsr {
public:
    OfflineAsr();
    ~OfflineAsr();
    OfflineAsr(const OfflineAsr&) = delete;
    OfflineAsr& operator=(const OfflineAsr&) = delete;

    // One process-wide recogniser: quick commands and keyboard dictation share the loaded model.
    static OfflineAsr& shared();

    bool initialize(std::string& error, const std::string& preferred_model = "auto");
    bool reinitialize(std::string& error, const std::string& preferred_model = "auto");
    std::string loaded_model_label() const;
    bool is_ready() const { return ready_.load(std::memory_order_acquire); }
    bool is_offline_model() const { return offline_model_.load(std::memory_order_acquire); }
    bool recognize(const std::vector<int16_t>& pcm, std::string& text, std::string& error);

    // Live recognition: feed audio as it arrives and read the running transcript.
    std::unique_ptr<OfflineAsrStream> open_stream(std::string& error);

    // Marks an active wake/manual capture stream so background quick-command recognition yields mutex_.
    struct PriorityGuard {
        explicit PriorityGuard(OfflineAsr& owner) : owner_(owner) {
            owner_.priority_requests_.fetch_add(1, std::memory_order_acq_rel);
        }
        ~PriorityGuard() {
            owner_.priority_requests_.fetch_sub(1, std::memory_order_acq_rel);
        }
        PriorityGuard(const PriorityGuard&) = delete;
        PriorityGuard& operator=(const PriorityGuard&) = delete;
    private:
        OfflineAsr& owner_;
    };

private:
    friend class OfflineAsrStream;
    bool initialize_unlocked(std::string& error, const std::string& preferred_model = "auto");
    struct Impl;
    std::unique_ptr<Impl> impl_;
    std::mutex mutex_;
    // Lock-free readiness: loading the model holds mutex_ for ~20 s, status checks must not wait.
    std::atomic<bool> ready_{false};
    std::atomic<bool> offline_model_{false};
    std::atomic<int> priority_requests_{0};
    std::string loaded_label_;
};

class OfflineAsrStream {
public:
    ~OfflineAsrStream();
    OfflineAsrStream(const OfflineAsrStream&) = delete;
    OfflineAsrStream& operator=(const OfflineAsrStream&) = delete;

    bool is_offline() const { return offline_; }
    void accept(const int16_t* pcm, size_t count);  // 16 kHz mono
    std::string text();                             // current hypothesis (empty for offline models)
    std::string finish(bool skip_tail = false);     // flush the tail and return the final text

private:
    friend class OfflineAsr;
    OfflineAsrStream(OfflineAsr& owner, const void* stream, bool offline)
        : owner_(owner), stream_(stream), offline_(offline) {}
    OfflineAsr& owner_;
    const void* stream_ = nullptr;
    bool offline_ = false;
    bool leading_fed_ = false;
    bool finished_ = false;
    std::vector<float> scratch_;
    std::vector<float> offline_pcm_;
    std::string cached_text_;
};
}
