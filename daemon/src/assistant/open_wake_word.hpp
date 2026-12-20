#pragma once

#include "assistant/open_wake_word_policy.hpp"

#include <cstddef>
#include <memory>
#include <string>
#include <vector>

namespace openstation {

struct OpenWakeWordState {
    OwwStreamBuffers bufs;
    OwwTriggerGate gate;
    float last_score = 0.0f;
    float max_score = 0.0f;

    void reset() {
        bufs.reset();
        gate.reset();
        last_score = 0.0f;
        max_score = 0.0f;
    }
};

// Stateless OpenWakeWord ONNX inference wrapper (melspectrogram + embedding + alisa classifier).
// One loaded OpenWakeWord instance can score multiple independent OpenWakeWordState streams
// (e.g. microphone input and TTS playback echo reference) sequentially on the worker thread.
class OpenWakeWord {
public:
    OpenWakeWord();
    ~OpenWakeWord();
    OpenWakeWord(const OpenWakeWord&) = delete;
    OpenWakeWord& operator=(const OpenWakeWord&) = delete;

    // Searches standard runtime model directories for melspectrogram.onnx, embedding_model.onnx,
    // and alisa.onnx. Returns empty string if no complete directory is found.
    static std::string find_model_dir();

    bool load(const std::string& model_dir, int num_threads, std::string& error);
    void unload();
    bool is_ready() const;
    const std::string& model_dir() const { return model_dir_; }

    // Processes normalized [-1.0, 1.0] mono 16 kHz audio. Returns true if the wake word triggered.
    bool process_norm(OpenWakeWordState& state,
                      const float* samples_norm,
                      size_t count,
                      float eff_thr,
                      bool strict_mode,
                      float* out_peak_score = nullptr);

    // Processes int16-scaled [-32768.0, 32767.0] mono 16 kHz audio. Returns true if triggered.
    bool process_i16_scale(OpenWakeWordState& state,
                           const float* samples_i16,
                           size_t count,
                           float eff_thr,
                           bool strict_mode,
                           float* out_peak_score = nullptr);

private:
    bool step_chunk(OpenWakeWordState& state, const float* chunk_1280, float& out_score);

    struct Impl;
    std::unique_ptr<Impl> impl_;
    std::string model_dir_;
    std::vector<float> scratch_i16_;
};

} // namespace openstation
