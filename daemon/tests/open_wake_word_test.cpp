#include "assistant/open_wake_word_policy.hpp"

#include <array>
#include <cassert>
#include <cmath>
#include <limits>
#include <vector>

int main() {
    using namespace openstation;

    // 1. Threshold mapping: base +0.15 for <= 0.60, sensitivity boost below 75, +0.08 strict playback margin.
    assert(std::fabs(effective_oww_threshold(0.30f, 85, false) - 0.45f) < 1e-4f);
    assert(std::fabs(effective_oww_threshold(0.30f, 85, true) - 0.53f) < 1e-4f);
    assert(effective_oww_threshold(0.30f, 42, false) > 0.49f);
    assert(std::fabs(effective_oww_threshold(0.70f, 85, false) - 0.70f) < 1e-4f);
    assert(std::fabs(effective_oww_threshold(std::numeric_limits<float>::quiet_NaN(), 85, false) - 0.45f) < 1e-4f);
    assert(std::fabs(effective_oww_threshold(0.05f, 100, false) - 0.25f) < 1e-4f);
    assert(std::fabs(effective_oww_threshold(0.95f, 10, true) - 0.92f) < 1e-4f);

    // 2. Trigger gate: 2 consecutive frames >= eff_thr, quiet single-frame spike, strict mode blocks spike.
    {
        OwwTriggerGate gate;
        const float eff = 0.45f;
        assert(!gate.feed(0.46f, eff, false));
        assert(gate.consec_hits == 1);
        assert(!gate.feed(0.44f, eff, false));
        assert(gate.consec_hits == 0);

        assert(!gate.feed(0.46f, eff, false));
        assert(gate.feed(0.46f, eff, false));
        assert(gate.consec_hits == 0);

        // Quiet single-frame spike (>= min(0.92, 0.45 + 0.30) = 0.75) triggers immediately.
        assert(gate.feed(0.76f, eff, false));
        assert(gate.consec_hits == 0);

        // Strict mode (playback/TTS) suppresses single-frame spike and requires 2 consecutive frames.
        const float strict_eff = 0.53f;
        assert(!gate.feed(0.95f, strict_eff, true));
        assert(gate.consec_hits == 1);
        assert(gate.feed(0.54f, strict_eff, true));
        assert(gate.consec_hits == 0);

        // NaN clears consecutive hit streak safely.
        assert(!gate.feed(0.50f, eff, false));
        assert(gate.consec_hits == 1);
        assert(!gate.feed(std::numeric_limits<float>::quiet_NaN(), eff, false));
        assert(gate.consec_hits == 0);
    }

    // 3. Stream buffers: mel init 1.0f, 480-sample overlap, (v/10)+2 scaling, 16-frame embedding gate.
    {
        OwwStreamBuffers bufs;
        for (float v : bufs.mel_buf) {
            assert(std::fabs(v - 1.0f) < 1e-6f);
        }
        for (float v : bufs.raw_hist) {
            assert(v == 0.0f);
        }
        assert(bufs.emb_count == 0);
        assert(!bufs.embedding_ready());

        std::array<float, kOwwChunkSamples> chunk1{};
        for (size_t i = 0; i < chunk1.size(); ++i) {
            chunk1[i] = static_cast<float>(i + 1);
        }
        std::array<float, kOwwMelInputSamples> mel_in{};
        bufs.prepare_mel_input(chunk1.data(), mel_in.data());
        for (size_t i = 0; i < kOwwRawHistSamples; ++i) {
            assert(mel_in[i] == 0.0f);
        }
        for (size_t i = 0; i < kOwwChunkSamples; ++i) {
            assert(mel_in[kOwwRawHistSamples + i] == static_cast<float>(i + 1));
        }

        std::array<float, kOwwChunkSamples> chunk2{};
        for (size_t i = 0; i < chunk2.size(); ++i) {
            chunk2[i] = static_cast<float>(2000 + i);
        }
        bufs.prepare_mel_input(chunk2.data(), mel_in.data());
        for (size_t i = 0; i < kOwwRawHistSamples; ++i) {
            const float expected = static_cast<float>((kOwwChunkSamples - kOwwRawHistSamples) + i + 1);
            assert(mel_in[i] == expected);
        }
        assert(mel_in[kOwwRawHistSamples] == 2000.0f);

        // Push 8 mel frames with value 10.0f -> transformed to 10/10 + 2 = 3.0f at tail.
        std::vector<float> raw_mel(kOwwMelStepFrames * kOwwMelBins, 10.0f);
        bufs.push_mel_frames(raw_mel.data(), kOwwMelStepFrames);
        const size_t head_elems = (kOwwMelWindowFrames - kOwwMelStepFrames) * kOwwMelBins;
        for (size_t i = 0; i < head_elems; ++i) {
            assert(std::fabs(bufs.mel_buf[i] - 1.0f) < 1e-6f);
        }
        for (size_t i = head_elems; i < bufs.mel_buf.size(); ++i) {
            assert(std::fabs(bufs.mel_buf[i] - 3.0f) < 1e-6f);
        }

        // Embeddings: ready only after 16 frames, sliding window retains newest at the end.
        std::array<float, kOwwEmbDim> emb{};
        for (size_t step = 1; step <= kOwwEmbWindowFrames - 1; ++step) {
            emb.fill(static_cast<float>(step));
            bufs.push_embedding(emb.data());
            assert(!bufs.embedding_ready());
            assert(bufs.emb_count == step);
        }
        emb.fill(16.0f);
        bufs.push_embedding(emb.data());
        assert(bufs.embedding_ready());
        assert(bufs.emb_count == kOwwEmbWindowFrames);
        assert(std::fabs(bufs.emb_buf[0] - 1.0f) < 1e-6f);
        assert(std::fabs(bufs.emb_buf[(kOwwEmbWindowFrames - 1) * kOwwEmbDim] - 16.0f) < 1e-6f);

        emb.fill(17.0f);
        bufs.push_embedding(emb.data());
        assert(bufs.embedding_ready());
        assert(std::fabs(bufs.emb_buf[0] - 2.0f) < 1e-6f);
        assert(std::fabs(bufs.emb_buf[(kOwwEmbWindowFrames - 1) * kOwwEmbDim] - 17.0f) < 1e-6f);

        bufs.pcm_acc.push_back(1.0f);
        bufs.reset();
        assert(bufs.emb_count == 0);
        assert(!bufs.embedding_ready());
        assert(bufs.pcm_acc.empty());
        assert(std::fabs(bufs.mel_buf.back() - 1.0f) < 1e-6f);
    }

    return 0;
}
