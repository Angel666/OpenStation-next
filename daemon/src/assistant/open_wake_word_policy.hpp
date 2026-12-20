#pragma once

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstring>
#include <vector>

namespace openstation {

constexpr int kOwwSampleRate = 16000;
constexpr size_t kOwwChunkSamples = 1280;      // 80 ms @ 16 kHz
constexpr size_t kOwwRawHistSamples = 480;     // 30 ms mel context overlap -> 1760 input
constexpr size_t kOwwMelInputSamples = kOwwRawHistSamples + kOwwChunkSamples;
constexpr size_t kOwwMelBins = 32;
constexpr size_t kOwwMelWindowFrames = 76;
constexpr size_t kOwwMelStepFrames = 8;
constexpr size_t kOwwEmbDim = 96;
constexpr size_t kOwwEmbWindowFrames = 16;

// Maps the shared kwsThreshold setting (default 0.30, UI range 0.15..0.55) to an OpenWakeWord
// probability cutoff. In quiet room tests 0.45 gives high recall with zero false positives,
// while active playback/TTS raises the bar by +0.08 to reject residual speaker echo.
inline float effective_oww_threshold(float configured_threshold,
                                     int mic_sensitivity,
                                     bool strict_mode) {
    const float base = std::isfinite(configured_threshold) ? configured_threshold : 0.35f;
    float eff = (base <= 0.60f) ? (base + 0.28f) : base;
    const float sens = static_cast<float>(std::clamp(mic_sensitivity, 10, 100));
    if (sens < 75.0f) {
        eff += ((75.0f - sens) / 65.0f) * 0.08f;
    }
    if (strict_mode) {
        eff += 0.08f;
    }
    return std::clamp(eff, 0.45f, 0.92f);
}

// Requires at least 3 consecutive frames >= eff_thr in idle mode (240 ms continuous utterance)
// or 4 consecutive frames in strict mode (320 ms during playback/TTS). Single-frame and double-frame
// short acoustic spikes in general conversation are rejected.
struct OwwTriggerGate {
    int consec_hits = 0;

    void reset() { consec_hits = 0; }

    bool feed(float score, float eff_thr, bool strict_mode) {
        if (!std::isfinite(score)) {
            consec_hits = 0;
            return false;
        }
        if (score >= eff_thr) {
            ++consec_hits;
        } else {
            consec_hits = 0;
            return false;
        }
        const int required_hits = strict_mode ? 4 : 3;
        if (consec_hits >= required_hits) {
            consec_hits = 0;
            return true;
        }
        return false;
    }
};

// Streaming ring buffers matching the OpenWakeWord ONNX preprocessing pipeline:
//   PCM (int16 float range [-32768..32767]) -> 1760-sample window -> melspectrogram.onnx
//   -> scale (v / 10 + 2) -> 76x32 sliding mel window -> embedding_model.onnx
//   -> 16x96 sliding embedding window -> alisa.onnx probability.
struct OwwStreamBuffers {
    std::array<float, kOwwRawHistSamples> raw_hist{};
    std::array<float, kOwwMelWindowFrames * kOwwMelBins> mel_buf{};
    std::array<float, kOwwEmbWindowFrames * kOwwEmbDim> emb_buf{};
    size_t emb_count = 0;
    std::vector<float> pcm_acc;
    size_t pcm_acc_head = 0;

    OwwStreamBuffers() { reset(); }

    void reset() {
        raw_hist.fill(0.0f);
        mel_buf.fill(1.0f);
        emb_buf.fill(0.0f);
        emb_count = 0;
        pcm_acc.clear();
        pcm_acc_head = 0;
    }

    void prepare_mel_input(const float* chunk_1280, float* out_1760) {
        std::memcpy(out_1760, raw_hist.data(), kOwwRawHistSamples * sizeof(float));
        std::memcpy(out_1760 + kOwwRawHistSamples, chunk_1280, kOwwChunkSamples * sizeof(float));
        std::memcpy(raw_hist.data(),
                    chunk_1280 + (kOwwChunkSamples - kOwwRawHistSamples),
                    kOwwRawHistSamples * sizeof(float));
    }

    void push_mel_frames(const float* raw_mel, size_t n_frames) {
        if (!raw_mel || n_frames == 0) return;
        size_t src_offset_frames = 0;
        if (n_frames > kOwwMelWindowFrames) {
            src_offset_frames = n_frames - kOwwMelWindowFrames;
            n_frames = kOwwMelWindowFrames;
        }
        const size_t shift_frames = kOwwMelWindowFrames - n_frames;
        if (shift_frames > 0) {
            std::memmove(mel_buf.data(),
                         mel_buf.data() + n_frames * kOwwMelBins,
                         shift_frames * kOwwMelBins * sizeof(float));
        }
        float* dst = mel_buf.data() + shift_frames * kOwwMelBins;
        const float* src = raw_mel + src_offset_frames * kOwwMelBins;
        const size_t count = n_frames * kOwwMelBins;
        for (size_t i = 0; i < count; ++i) {
            dst[i] = src[i] / 10.0f + 2.0f;
        }
    }

    void push_embedding(const float* emb_96) {
        if (!emb_96) return;
        constexpr size_t kShiftElems = (kOwwEmbWindowFrames - 1) * kOwwEmbDim;
        std::memmove(emb_buf.data(),
                     emb_buf.data() + kOwwEmbDim,
                     kShiftElems * sizeof(float));
        std::memcpy(emb_buf.data() + kShiftElems, emb_96, kOwwEmbDim * sizeof(float));
        if (emb_count < kOwwEmbWindowFrames) {
            ++emb_count;
        }
    }

    bool embedding_ready() const {
        return emb_count >= kOwwEmbWindowFrames;
    }
};

} // namespace openstation
