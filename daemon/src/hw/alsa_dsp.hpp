#pragma once

#include "hw/aec_filter.hpp"
#include "hw/loopback_channels.hpp"

#include <algorithm>
#include <array>
#include <cmath>
#include <cstddef>
#include <cstdint>
#include <cstring>
#include <string>
#include <vector>

#if defined(__aarch64__)
#include <arm_neon.h>
#endif

namespace openstation {

enum class DspBeamMode {
    Adaptive = 0, // 7-mic TDOA Delay-and-Sum + per-mic noise-floor weighting
    Omni = 1,     // 7-mic 0-delay SNR-weighted sum
    Single = 2    // Single cleanest or user-selected mic channel
};

inline DspBeamMode parse_dsp_beam_mode(const std::string& s) {
    if (s == "omni") return DspBeamMode::Omni;
    if (s == "single") return DspBeamMode::Single;
    return DspBeamMode::Adaptive;
}

inline const char* dsp_beam_mode_str(DspBeamMode m) {
    switch (m) {
        case DspBeamMode::Omni: return "omni";
        case DspBeamMode::Single: return "single";
        case DspBeamMode::Adaptive:
        default: return "adaptive";
    }
}

struct AlsaDspConfig {
    DspBeamMode beam_mode = DspBeamMode::Adaptive;
    int primary_mic_channel = -1; // -1 = auto / 7-mic array, 0..15 = explicit channel
    int loopback_channel = 8;     // first loopback channel in 16ch frame
    int hpf_hz = 95;              // 0 (off), 75, 95, 130
    bool aec_enable = true;
    int aec_strength = 65;        // 0..100 (AES post-NLMS residual echo suppression)
    bool ns_enable = true;
    int ns_level = 55;            // 0..100 (STFT Wiener spectral NS depth)
    int voice_clarity = 25;       // 0..100 (presence high-shelf boost)
    bool agc_enable = true;
    int agc_target = 1800;        // 800..4000 target RMS
    int mic_sensitivity = 85;     // 10..100%
    bool mic_muted = false;
};

struct AlsaDspTelemetry {
    bool active = false;
    std::string beam_mode = "adaptive";
    int hpf_hz = 95;
    int ns_level = 55;
    int aec_strength = 65;
    int voice_clarity = 25;
    bool agc_enable = true;
    int agc_target = 1800;
    bool aec_active = false;
    float ref_rms = 0.0f;
    float erle_db = 0.0f;
    float beam_lag_samples = 0.0f;
    float snr_db = 0.0f;
    float ns_gain = 1.0f;
    float pre_agc_rms = 0.0f;
    int active_mics = 7;
};

/**
 * Configurable 2-stage 1st-order cascade High-Pass Filter (@ 16 kHz).
 * Supports 0 Hz (bypass), 75 Hz, 95 Hz, 130 Hz (or any clamped cutoff).
 */
class DspHighPass {
public:
    void set_cutoff_hz(int hz) {
        hz = std::clamp(hz, 0, 250);
        if (hz == hz_) return;
        const bool was_bypass = (hz_ == 0);
        hz_ = hz;
        if (hz_ == 0) {
            alpha_ = 1.0f;
            reset();
            return;
        }
        // Match Hpf95State exact coefficient (0.964) at 95 Hz; bilinear alpha otherwise.
        if (hz_ == 95) {
            alpha_ = 0.964f;
        } else {
            const float wc = std::tan(3.14159265f * static_cast<float>(hz_) / 16000.0f);
            alpha_ = 1.0f / (1.0f + wc);
        }
        if (was_bypass) reset();
    }

    int cutoff_hz() const { return hz_; }

    void reset() {
        x1_ = y1_ = x2_ = y2_ = 0.0f;
    }

    float process(float x) {
        if (hz_ == 0) return x;
        const float out1 = alpha_ * (y1_ + x - x1_);
        x1_ = x;
        y1_ = out1;
        const float out2 = alpha_ * (y2_ + out1 - x2_);
        x2_ = out1;
        y2_ = out2;
        return out2;
    }

    void process_block(float* data, size_t count) {
        if (!data || count == 0 || hz_ == 0) return;
        for (size_t i = 0; i < count; ++i) {
            data[i] = process(data[i]);
        }
    }

private:
    int hz_ = 95;
    float alpha_ = 0.964f;
    float x1_ = 0.0f;
    float y1_ = 0.0f;
    float x2_ = 0.0f;
    float y2_ = 0.0f;
};

/**
 * 36-tap Blackman-windowed Sinc FIR /3 Decimator (48 kHz -> 16 kHz) for up to 8 aligned channels.
 * Provides >55 dB stopband aliasing rejection above 9.5 kHz with unity DC gain and shared phase
 * across all 7 microphones and the loopback reference.
 */
class PolyphaseDecimator3 {
public:
    static constexpr size_t kTaps = 36;
    static constexpr size_t kMaxCh = 8;

    PolyphaseDecimator3() {
        constexpr double kPi = 3.14159265358979323846;
        constexpr double fc_norm = 6900.0 / 48000.0;
        constexpr double center = 0.5 * static_cast<double>(kTaps - 1);
        double sum = 0.0;
        for (size_t n = 0; n < kTaps; ++n) {
            const double d = static_cast<double>(n) - center;
            double sinc = 2.0 * fc_norm;
            if (std::abs(d) > 1e-9) {
                const double x = 2.0 * kPi * fc_norm * d;
                sinc = std::sin(x) / (kPi * d);
            }
            const double w = 0.42 - 0.5 * std::cos(2.0 * kPi * n / (kTaps - 1))
                                  + 0.08 * std::cos(4.0 * kPi * n / (kTaps - 1));
            coeffs_[n] = static_cast<float>(sinc * w);
            sum += sinc * w;
        }
        const float inv = (sum > 0.0) ? static_cast<float>(1.0 / sum) : 1.0f;
        for (size_t n = 0; n < kTaps; ++n) {
            coeffs_[n] *= inv;
        }
        reset();
    }

    void reset() {
        for (auto& r : ring_) r.fill(0.0f);
        pos_ = kTaps - 1;
        phase_ = 0;
    }

    // Push 1 sample for `active_ch` (<= kMaxCh) channels; returns true and writes 16 kHz output
    // to `out[0..active_ch-1]` every 3rd input sample.
    bool push_frame(const float* in_ch, size_t active_ch, float* out_ch) {
        const size_t nch = std::min(active_ch, kMaxCh);
        pos_ = (pos_ == 0) ? (kTaps - 1) : (pos_ - 1);
        for (size_t c = 0; c < nch; ++c) {
            ring_[c][pos_] = in_ch[c];
            ring_[c][pos_ + kTaps] = in_ch[c];
        }
        if (++phase_ < 3) {
            return false;
        }
        phase_ = 0;
        const float* cp = coeffs_.data();
        for (size_t c = 0; c < nch; ++c) {
            const float* xp = &ring_[c][pos_];
#if defined(__aarch64__)
            float32x4_t a0 = vdupq_n_f32(0.0f);
            float32x4_t a1 = vdupq_n_f32(0.0f);
            for (size_t k = 0; k < kTaps; k += 8) {
                if (k + 8 <= kTaps) {
                    a0 = vfmaq_f32(a0, vld1q_f32(cp + k), vld1q_f32(xp + k));
                    a1 = vfmaq_f32(a1, vld1q_f32(cp + k + 4), vld1q_f32(xp + k + 4));
                }
            }
            float sum = vaddvq_f32(vaddq_f32(a0, a1));
            for (size_t k = 32; k < kTaps; ++k) {
                sum += cp[k] * xp[k];
            }
            out_ch[c] = sum;
#else
            float s0 = 0.0f, s1 = 0.0f, s2 = 0.0f, s3 = 0.0f;
            for (size_t k = 0; k < kTaps; k += 4) {
                s0 += cp[k] * xp[k];
                s1 += cp[k + 1] * xp[k + 1];
                s2 += cp[k + 2] * xp[k + 2];
                s3 += cp[k + 3] * xp[k + 3];
            }
            out_ch[c] = (s0 + s1) + (s2 + s3);
#endif
        }
        return true;
    }

private:
    std::array<float, kTaps> coeffs_{};
    std::array<std::array<float, kTaps * 2>, kMaxCh> ring_{};
    size_t pos_ = kTaps - 1;
    int phase_ = 0;
};

/**
 * 7-Mic Adaptive TDOA Delay-and-Sum Beamformer + Noise-Floor Weighting (@ 16 kHz).
 * Estimates fractional inter-mic time delays in [-4.0 .. +4.0] samples (0.5-sample resolution)
 * purely from normalized cross-correlation during confident speech, so it works regardless of
 * physical PDM pinout permutation and suppresses uncorrelated self-noise by ~8.4 dB.
 */
class MultiMicBeamformer {
public:
    static constexpr size_t kMics = 7;
    static constexpr size_t kDelayLen = 16;
    static constexpr int kBaseDelay = 4; // causal offset: total read delay = 4 + tau in [0..8]

    MultiMicBeamformer() { reset(); }

    void reset() {
        mic_floor_.fill(60.0f);
        mic_rms_.fill(0.0f);
        tau_.fill(0.0f);
        for (auto& d : delay_ring_) d.fill(0.0f);
        ring_pos_ = 0;
        last_lag_spread_ = 0.0f;
        last_active_mics_ = static_cast<int>(kMics);
        last_snr_db_ = 0.0f;
    }

    void process(const std::array<const float*, kMics>& mics, size_t count,
                 DspBeamMode mode, int single_ch, bool freeze_tdoa, float* out) {
        if (!out || count == 0) return;

        // 1. Measure per-mic RMS and update per-mic noise floors
        std::array<float, kMics> frame_rms{};
        std::array<float, kMics> snr_ratio{};
        for (size_t m = 0; m < kMics; ++m) {
            const float* p = mics[m];
            if (!p) continue;
            double sq = 0.0;
            for (size_t i = 0; i < count; ++i) {
                const double v = p[i];
                sq += v * v;
            }
            const float r = static_cast<float>(std::sqrt(sq / static_cast<double>(count)));
            frame_rms[m] = r;
            mic_rms_[m] = mic_rms_[m] * 0.55f + r * 0.45f;

            // Asymmetric slow tracker for idle mic self-noise floor
            if (r < mic_floor_[m] * 1.9f + 15.0f) {
                const float rate = (r < mic_floor_[m]) ? 0.08f : 0.015f;
                mic_floor_[m] = std::clamp(
                    mic_floor_[m] * (1.0f - rate) + r * rate,
                    12.0f, 1500.0f);
            }
            snr_ratio[m] = r / std::max(mic_floor_[m], 12.0f);
        }

        // Compute median noise floor to detect dead/faulty mics
        std::array<float, kMics> sorted_floors = mic_floor_;
        std::sort(sorted_floors.begin(), sorted_floors.end());
        const float med_floor = std::max(sorted_floors[kMics / 2], 12.0f);

        // Inverse-noise-variance weighting with health gate
        std::array<float, kMics> weights{};
        float w_sum = 0.0f;
        int best_mic = 0;
        float best_snr = -1.0f;
        int active_count = 0;
        for (size_t m = 0; m < kMics; ++m) {
            if (!mics[m]) continue;
            const bool healthy = (mic_floor_[m] < med_floor * 3.5f + 40.0f) &&
                                 (mic_rms_[m] > 0.5f || mic_floor_[m] > 5.0f);
            if (!healthy) continue;
            ++active_count;
            const float nf = std::max(mic_floor_[m], 15.0f);
            weights[m] = 1.0f / (nf * nf);
            w_sum += weights[m];
            if (snr_ratio[m] > best_snr) {
                best_snr = snr_ratio[m];
                best_mic = static_cast<int>(m);
            }
        }
        last_active_mics_ = active_count > 0 ? active_count : static_cast<int>(kMics);
        const float avg_snr = std::max(best_snr, 1.0f);
        last_snr_db_ = std::clamp(20.0f * std::log10(avg_snr), 0.0f, 45.0f);

        if (w_sum <= 0.0f) {
            for (size_t m = 0; m < kMics; ++m) weights[m] = 1.0f / static_cast<float>(kMics);
        } else {
            const float inv = 1.0f / w_sum;
            for (size_t m = 0; m < kMics; ++m) weights[m] *= inv;
        }

        if (mode == DspBeamMode::Single) {
            const int chosen = (single_ch >= 0 && single_ch < static_cast<int>(kMics) && mics[single_ch])
                                   ? single_ch
                                   : best_mic;
            const float* src = mics[chosen];
            if (src) {
                std::memcpy(out, src, count * sizeof(float));
            } else {
                std::fill(out, out + count, 0.0f);
            }
            last_lag_spread_ = 0.0f;
            return;
        }

        if (mode == DspBeamMode::Omni) {
            std::fill(out, out + count, 0.0f);
            for (size_t m = 0; m < kMics; ++m) {
                const float w = weights[m];
                if (w <= 0.0f || !mics[m]) continue;
                const float* p = mics[m];
                for (size_t i = 0; i < count; ++i) {
                    out[i] += p[i] * w;
                }
            }
            last_lag_spread_ = 0.0f;
            return;
        }

        // Adaptive TDOA estimation (only update during confident near-end speech)
        const size_t anchor = static_cast<size_t>(best_mic);
        if (!freeze_tdoa && count >= 64 && best_snr > 2.1f && mics[anchor]) {
            const float* ref_p = mics[anchor];
            // Anchor itself has lag 0 relative to itself
            double ref_e = 0.0;
            for (size_t i = 4; i + 4 < count; ++i) {
                ref_e += static_cast<double>(ref_p[i]) * ref_p[i];
            }
            if (ref_e > 1e-3) {
                std::array<float, kMics> target_tau = tau_;
                for (size_t m = 0; m < kMics; ++m) {
                    if (m == anchor || weights[m] <= 0.0f || !mics[m]) {
                        target_tau[m] = 0.0f;
                        continue;
                    }
                    const float* mp = mics[m];
                    // Search integer lags [-4..+4], then refine +/- 0.5 sample
                    int best_int_lag = 0;
                    double best_ncc = -1.0;
                    for (int lag = -4; lag <= 4; ++lag) {
                        double xy = 0.0;
                        double yy = 0.0;
                        for (size_t i = 4; i + 4 < count; ++i) {
                            const float r_val = ref_p[i];
                            const float m_val = mp[static_cast<ptrdiff_t>(i) + lag];
                            xy += static_cast<double>(r_val) * m_val;
                            yy += static_cast<double>(m_val) * m_val;
                        }
                        const double ncc = xy / std::sqrt(std::max(1e-6, ref_e * yy));
                        if (ncc > best_ncc) {
                            best_ncc = ncc;
                            best_int_lag = lag;
                        }
                    }

                    // Refine half-sample lag around best_int_lag
                    float best_frac_lag = static_cast<float>(best_int_lag);
                    if (best_ncc > 0.35) {
                        for (int half = -1; half <= 1; half += 2) {
                            const float cand = static_cast<float>(best_int_lag) + 0.5f * static_cast<float>(half);
                            if (cand < -4.0f || cand > 4.0f) continue;
                            const int i0 = static_cast<int>(std::floor(cand));
                            const float f = cand - static_cast<float>(i0);
                            double xy = 0.0;
                            double yy = 0.0;
                            for (size_t i = 4; i + 5 < count; ++i) {
                                const ptrdiff_t idx = static_cast<ptrdiff_t>(i) + i0;
                                const float m_val = mp[idx] * (1.0f - f) + mp[idx + 1] * f;
                                const float r_val = ref_p[i];
                                xy += static_cast<double>(r_val) * m_val;
                                yy += static_cast<double>(m_val) * m_val;
                            }
                            const double ncc = xy / std::sqrt(std::max(1e-6, ref_e * yy));
                            if (ncc > best_ncc) {
                                best_ncc = ncc;
                                best_frac_lag = cand;
                            }
                        }
                        target_tau[m] = best_frac_lag;
                    }
                }

                // Subtract weighted mean lag so effective delay stays centered around 0
                float mean_tau = 0.0f;
                for (size_t m = 0; m < kMics; ++m) {
                    mean_tau += weights[m] * target_tau[m];
                }
                for (size_t m = 0; m < kMics; ++m) {
                    const float desired = std::clamp(target_tau[m] - mean_tau, -4.0f, 4.0f);
                    const float delta = std::clamp(desired - tau_[m], -0.25f, 0.25f);
                    tau_[m] = std::clamp(tau_[m] + delta * 0.6f, -4.0f, 4.0f);
                }
            }
        }

        // Compute lag spread telemetry
        float min_tau = tau_[0], max_tau = tau_[0];
        for (size_t m = 1; m < kMics; ++m) {
            min_tau = std::min(min_tau, tau_[m]);
            max_tau = std::max(max_tau, tau_[m]);
        }
        last_lag_spread_ = max_tau - min_tau;

        // Causal fractional delay-and-sum over 16-sample ring buffer per mic
        for (size_t i = 0; i < count; ++i) {
            float sum = 0.0f;
            for (size_t m = 0; m < kMics; ++m) {
                const float* p = mics[m];
                const float sample = p ? p[i] : 0.0f;
                delay_ring_[m][ring_pos_] = sample;
                const float w = weights[m];
                if (w <= 0.0f) continue;

                // Positive tau_[m] means mic m arrives later relative to anchor, so read with smaller delay.
                const float d = std::clamp(static_cast<float>(kBaseDelay) - tau_[m], 0.0f, 8.0f);
                const int d0 = static_cast<int>(std::floor(d));
                const int d1 = d0 + 1;
                const float frac = d - static_cast<float>(d0);
                const size_t idx0 = (ring_pos_ + kDelayLen - static_cast<size_t>(d0)) & (kDelayLen - 1);
                const size_t idx1 = (ring_pos_ + kDelayLen - static_cast<size_t>(d1)) & (kDelayLen - 1);
                const float aligned = delay_ring_[m][idx0] * (1.0f - frac) + delay_ring_[m][idx1] * frac;
                sum += w * aligned;
            }
            out[i] = sum;
            ring_pos_ = (ring_pos_ + 1) & (kDelayLen - 1);
        }
    }

    float lag_spread_samples() const { return last_lag_spread_; }
    float snr_db() const { return last_snr_db_; }
    int active_mics() const { return last_active_mics_; }

private:
    std::array<float, kMics> mic_floor_{};
    std::array<float, kMics> mic_rms_{};
    std::array<float, kMics> tau_{};
    std::array<std::array<float, kDelayLen>, kMics> delay_ring_{};
    size_t ring_pos_ = 0;
    float last_lag_spread_ = 0.0f;
    float last_snr_db_ = 0.0f;
    int last_active_mics_ = static_cast<int>(kMics);
};

/**
 * 256-pt Root-Hann WOLA STFT Wiener/MMSE Spectral Noise Suppressor (@ 16 kHz).
 * Guarantees exact COLA unity reconstruction at level=0 and smooth musical-noise-free
 * attenuation up to -20 dB at level=100. Latency: 256 samples (16 ms).
 */
class SpectralNs16k {
public:
    static constexpr size_t kFftSize = 256;
    static constexpr size_t kHop = 128;
    static constexpr size_t kBins = kFftSize / 2 + 1;

    SpectralNs16k() {
        constexpr double kPi = 3.14159265358979323846;
        for (size_t n = 0; n < kFftSize; ++n) {
            win_[n] = static_cast<float>(std::sin(kPi * (static_cast<double>(n) + 0.5) / static_cast<double>(kFftSize)));
        }
        // Precompute bit-reversal table
        for (size_t i = 0; i < kFftSize; ++i) {
            size_t r = 0;
            size_t x = i;
            for (int b = 0; b < 8; ++b) {
                r = (r << 1) | (x & 1U);
                x >>= 1;
            }
            bitrev_[i] = static_cast<uint8_t>(r);
        }
        // Precompute twiddle factors for stages len = 2, 4, ..., 256
        for (size_t k = 0; k < kFftSize / 2; ++k) {
            const double ang = -2.0 * kPi * static_cast<double>(k) / static_cast<double>(kFftSize);
            tw_cos_[k] = static_cast<float>(std::cos(ang));
            tw_sin_[k] = static_cast<float>(std::sin(ang));
        }
        reset();
    }

    void reset() {
        ana_buf_.fill(0.0f);
        ola_buf_.fill(0.0f);
        in_hop_.fill(0.0f);
        out_hop_.fill(0.0f);
        in_pos_ = 0;
        noise_psd_.fill(1e4f);
        prev_psd_.fill(0.0f);
        prev_gain_.fill(1.0f);
        warmup_frames_ = 0;
        last_avg_gain_ = 1.0f;
    }

    void process_block(float* data, size_t count, int ns_level, bool freeze_noise) {
        if (!data || count == 0) return;
        const int lvl = std::clamp(ns_level, 0, 100);
        for (size_t i = 0; i < count; ++i) {
            const float x = data[i];
            const float y = out_hop_[in_pos_];
            in_hop_[in_pos_] = x;
            data[i] = y;
            if (++in_pos_ == kHop) {
                in_pos_ = 0;
                process_hop(lvl, freeze_noise);
            }
        }
    }

    float last_avg_gain() const { return last_avg_gain_; }

private:
    void fft(float* re, float* im, bool inverse) const {
        for (size_t i = 0; i < kFftSize; ++i) {
            const size_t j = bitrev_[i];
            if (i < j) {
                std::swap(re[i], re[j]);
                std::swap(im[i], im[j]);
            }
        }
        const float sin_sign = inverse ? -1.0f : 1.0f;
        for (size_t len = 2; len <= kFftSize; len <<= 1) {
            const size_t half = len >> 1;
            const size_t step = kFftSize / len;
            for (size_t i = 0; i < kFftSize; i += len) {
                for (size_t k = 0; k < half; ++k) {
                    const float wr = tw_cos_[k * step];
                    const float wi = tw_sin_[k * step] * sin_sign;
                    const size_t e = i + k;
                    const size_t o = e + half;
                    const float tr = wr * re[o] - wi * im[o];
                    const float ti = wr * im[o] + wi * re[o];
                    re[o] = re[e] - tr;
                    im[o] = im[e] - ti;
                    re[e] += tr;
                    im[e] += ti;
                }
            }
        }
        if (inverse) {
            constexpr float inv_n = 1.0f / static_cast<float>(kFftSize);
            for (size_t i = 0; i < kFftSize; ++i) {
                re[i] *= inv_n;
                im[i] *= inv_n;
            }
        }
    }

    void process_hop(int ns_level, bool freeze_noise) {
        // Shift analysis frame left by kHop and append new kHop samples
        std::memmove(ana_buf_.data(), ana_buf_.data() + kHop, kHop * sizeof(float));
        std::memcpy(ana_buf_.data() + kHop, in_hop_.data(), kHop * sizeof(float));

        for (size_t n = 0; n < kFftSize; ++n) {
            fft_re_[n] = ana_buf_[n] * win_[n];
            fft_im_[n] = 0.0f;
        }
        fft(fft_re_.data(), fft_im_.data(), false);

        std::array<float, kBins> psd{};
        double total_psd = 0.0;
        double total_noise = 0.0;
        for (size_t k = 0; k < kBins; ++k) {
            const float p = fft_re_[k] * fft_re_[k] + fft_im_[k] * fft_im_[k];
            psd[k] = p;
            total_psd += p;
            total_noise += noise_psd_[k];
        }

        // Track stationary noise PSD per bin without adapting upward into speech
        if (warmup_frames_ < 12) {
            if (warmup_frames_ == 0) {
                for (size_t k = 0; k < kBins; ++k) noise_psd_[k] = std::max(psd[k], 1.0f);
            } else {
                for (size_t k = 0; k < kBins; ++k) {
                    noise_psd_[k] = noise_psd_[k] * 0.75f + std::max(psd[k], 1.0f) * 0.25f;
                }
            }
            ++warmup_frames_;
        } else if (!freeze_noise) {
            const bool frame_quiet = total_psd < total_noise * 2.2 + 1e4;
            for (size_t k = 0; k < kBins; ++k) {
                const float np = noise_psd_[k];
                const float cur = std::max(psd[k], 1.0f);
                if (frame_quiet && cur < np * 3.5f) {
                    // Symmetric EMA during quiet frames -> unbiased noise PSD estimate
                    noise_psd_[k] = np * 0.94f + cur * 0.06f;
                } else if (cur < np) {
                    noise_psd_[k] = np * 0.95f + cur * 0.05f;
                } else {
                    // Ultra-slow floor drift recovery if room HVAC turns on permanently
                    noise_psd_[k] = np * 0.9995f + cur * 0.0005f;
                }
            }
        }

        if (ns_level <= 0) {
            prev_gain_.fill(1.0f);
            prev_psd_ = psd;
            last_avg_gain_ = 1.0f;
        } else {
            const float depth = static_cast<float>(ns_level) / 100.0f;
            // dB-linear floor: 0% -> 0 dB, 55% -> -12 dB, 100% -> -22 dB
            const float g_min = std::clamp(std::pow(0.08f, depth), 0.08f, 1.0f);
            const float beta = 0.45f + depth * 1.55f; // Wiener over-subtraction factor
            constexpr float alpha_dd = 0.92f;

            std::array<float, kBins> raw_g{};
            for (size_t k = 0; k < kBins; ++k) {
                const float np = std::max(noise_psd_[k], 1.0f);
                const float gamma = psd[k] / np;
                const float post_term = std::max(gamma - 1.0f, 0.0f);
                const float prior_term = (prev_gain_[k] * prev_gain_[k] * prev_psd_[k]) / np;
                const float xi = alpha_dd * prior_term + (1.0f - alpha_dd) * post_term;
                const float wiener = xi / (xi + beta);
                raw_g[k] = std::clamp(wiener, g_min, 1.0f);
            }

            // 3-bin spectral smoothing to eliminate musical-noise tones
            std::array<float, kBins> smooth_g{};
            smooth_g[0] = raw_g[0];
            smooth_g[kBins - 1] = raw_g[kBins - 1];
            float g_sum = smooth_g[0] + smooth_g[kBins - 1];
            for (size_t k = 1; k + 1 < kBins; ++k) {
                smooth_g[k] = 0.2f * raw_g[k - 1] + 0.6f * raw_g[k] + 0.2f * raw_g[k + 1];
                g_sum += smooth_g[k];
            }
            last_avg_gain_ = g_sum / static_cast<float>(kBins);

            fft_re_[0] *= smooth_g[0];
            fft_im_[0] = 0.0f;
            fft_re_[kFftSize / 2] *= smooth_g[kBins - 1];
            fft_im_[kFftSize / 2] = 0.0f;
            for (size_t k = 1; k < kFftSize / 2; ++k) {
                const float g = smooth_g[k];
                fft_re_[k] *= g;
                fft_im_[k] *= g;
                fft_re_[kFftSize - k] = fft_re_[k];
                fft_im_[kFftSize - k] = -fft_im_[k];
            }

            prev_gain_ = smooth_g;
            prev_psd_ = psd;
        }

        fft(fft_re_.data(), fft_im_.data(), true);

        for (size_t n = 0; n < kFftSize; ++n) {
            ola_buf_[n] += fft_re_[n] * win_[n];
        }
        std::memcpy(out_hop_.data(), ola_buf_.data(), kHop * sizeof(float));
        std::memmove(ola_buf_.data(), ola_buf_.data() + kHop, kHop * sizeof(float));
        std::fill(ola_buf_.data() + kHop, ola_buf_.data() + kFftSize, 0.0f);
    }

    std::array<float, kFftSize> win_{};
    std::array<uint8_t, kFftSize> bitrev_{};
    std::array<float, kFftSize / 2> tw_cos_{};
    std::array<float, kFftSize / 2> tw_sin_{};
    std::array<float, kFftSize> ana_buf_{};
    std::array<float, kFftSize> ola_buf_{};
    std::array<float, kFftSize> fft_re_{};
    std::array<float, kFftSize> fft_im_{};
    std::array<float, kHop> in_hop_{};
    std::array<float, kHop> out_hop_{};
    size_t in_pos_ = 0;
    std::array<float, kBins> noise_psd_{};
    std::array<float, kBins> prev_psd_{};
    std::array<float, kBins> prev_gain_{};
    int warmup_frames_ = 0;
    float last_avg_gain_ = 1.0f;
};

/**
 * 1st-order High-Shelf Voice Presence Filter (@ 16 kHz, ~1.7 kHz knee).
 * Gently boosts speech consonants (+0..+4.3 dB) for improved ASR & Gemini clarity at distance.
 */
class VoiceClarityShelf {
public:
    void reset() {
        x_prev_ = 0.0f;
        hp_prev_ = 0.0f;
    }

    void process_block(float* data, size_t count, int clarity_pct) {
        const int pct = std::clamp(clarity_pct, 0, 100);
        if (!data || count == 0 || pct == 0) return;
        const float k = (static_cast<float>(pct) / 100.0f) * 0.65f;
        for (size_t i = 0; i < count; ++i) {
            const float x = data[i];
            const float hp = 0.68f * (hp_prev_ + x - x_prev_);
            x_prev_ = x;
            hp_prev_ = hp;
            data[i] = x + k * hp;
        }
    }

private:
    float x_prev_ = 0.0f;
    float hp_prev_ = 0.0f;
};

/**
 * Full Custom Multi-Mic ALSA 16ch DSP Pipeline:
 * 1. Polyphase 48->16 kHz FIR decimation across 7 mics + loopback ref
 * 2. Configurable 2-stage HPF (0/75/95/130 Hz) on each mic + ref
 * 3. Loopback-gated 7-mic 1024-tap NEON NLMS AEC (tracked against post-HPF ref floor)
 * 4. 7-mic TDOA Delay-and-Sum / Omni / Single beamformer
 * 5. 256-pt STFT Wiener/MMSE spectral noise suppressor
 * 6. High-shelf speech presence clarity filter
 * 7. Far-field AGC + soft-knee limiter -> 16 kHz PCM16
 */
class AlsaDspPipeline {
public:
    static constexpr size_t kMics = MultiMicBeamformer::kMics;

    AlsaDspPipeline() {
        for (auto& b : mic16_) b.reserve(512);
        ref16_.reserve(512);
        beam16_.reserve(512);
        reset();
    }

    void reset() {
        decimator_.reset();
        for (size_t m = 0; m < kMics; ++m) {
            hp_mics_[m].reset();
            aec_mics_[m].reset(true);
            mic16_[m].clear();
        }
        hp_ref_.reset();
        beamformer_.reset();
        ns_.reset();
        clarity_.reset();
        ref16_.clear();
        beam16_.clear();
        resamp_phase_ = 0.0;
        aec_hangover_ = 0;
        aec_x_clean_ = true;
        ref_idle_floor_ = 12.0f;
        erle_db_ = 0.0f;
        last_ref_rms_ = 0.0f;
        last_pre_agc_rms_ = 0.0f;
        last_agc_gain_ = 1.0f;
        last_noise_floor_ = 55.0f;
        agc_hold_frames_ = 0;
        warmup_frames_ = 48; // ~1.02s for hardware PDM DC transient settling
    }

    void configure(const AlsaDspConfig& cfg) {
        const bool lb_changed = (cfg.loopback_channel != cfg_.loopback_channel) ||
                                (!cfg_.aec_enable && cfg.aec_enable);
        cfg_ = cfg;
        for (size_t m = 0; m < kMics; ++m) {
            hp_mics_[m].set_cutoff_hz(cfg.hpf_hz);
        }
        hp_ref_.set_cutoff_hz(cfg.hpf_hz);
        if (lb_changed) {
            for (size_t m = 0; m < kMics; ++m) {
                aec_mics_[m].reset(true);
            }
            hp_ref_.reset();
            aec_hangover_ = 0;
            aec_x_clean_ = true;
            erle_db_ = 0.0f;
        }
    }

    // Set initial noise floor after warmup
    void set_warmup_frames(int frames) {
        warmup_frames_ = std::max(0, frames);
    }

    /**
     * Process an interleaved clean float32 multi-channel buffer (already DC-blocked).
     * Writes processed 16 kHz mono int16 PCM into `out_pcm16`.
     * Note: bypasses DSP and returns raw pre-AGC beamformed float in `out_pre_agc_16k` if requested
     * (used by RoomMeasurement).
     */
    void process(const float* clean_interleaved, size_t frames, int ch_count, int sample_rate,
                 bool playback_active, bool playback_tail_active,
                 std::vector<int16_t>& out_pcm16,
                 std::vector<float>* out_pre_agc_16k = nullptr) {
        out_pcm16.clear();
        if (out_pre_agc_16k) out_pre_agc_16k->clear();
        if (!clean_interleaved || frames == 0 || ch_count <= 0 || sample_rate <= 0) return;

        const size_t avail_mics = std::min(kMics, static_cast<size_t>(ch_count));
        const int lb_ch = cfg_.loopback_channel;
        const bool can_lb = cfg_.aec_enable && ch_count >= 10 && lb_ch >= 0 && lb_ch < ch_count;
        const bool stereo_lb = can_lb && is_stereo_loopback(lb_ch, ch_count);

        for (size_t m = 0; m < kMics; ++m) mic16_[m].clear();
        ref16_.clear();

        // 1. Decimate all active mics (and loopback ref) simultaneously with shared phase
        const size_t dec_ch = avail_mics + (can_lb ? 1U : 0U);
        float in_row[PolyphaseDecimator3::kMaxCh]{};
        float out_row[PolyphaseDecimator3::kMaxCh]{};

        if (sample_rate == 48000) {
            for (size_t f = 0; f < frames; ++f) {
                const float* s = clean_interleaved + f * static_cast<size_t>(ch_count);
                for (size_t m = 0; m < avail_mics; ++m) in_row[m] = s[m];
                if (can_lb) {
                    in_row[avail_mics] = stereo_lb ? 0.5f * (s[lb_ch] + s[lb_ch + 1]) : s[lb_ch];
                }
                if (decimator_.push_frame(in_row, dec_ch, out_row)) {
                    for (size_t m = 0; m < avail_mics; ++m) mic16_[m].push_back(out_row[m]);
                    if (can_lb) ref16_.push_back(out_row[avail_mics]);
                }
            }
        } else if (sample_rate == 16000) {
            for (size_t f = 0; f < frames; ++f) {
                const float* s = clean_interleaved + f * static_cast<size_t>(ch_count);
                for (size_t m = 0; m < avail_mics; ++m) mic16_[m].push_back(s[m]);
                if (can_lb) {
                    ref16_.push_back(stereo_lb ? 0.5f * (s[lb_ch] + s[lb_ch + 1]) : s[lb_ch]);
                }
            }
        } else {
            const double ratio = static_cast<double>(sample_rate) / 16000.0;
            while (resamp_phase_ < static_cast<double>(frames)) {
                const size_t idx = static_cast<size_t>(resamp_phase_);
                const float* s = clean_interleaved + idx * static_cast<size_t>(ch_count);
                for (size_t m = 0; m < avail_mics; ++m) mic16_[m].push_back(s[m]);
                if (can_lb) {
                    ref16_.push_back(stereo_lb ? 0.5f * (s[lb_ch] + s[lb_ch + 1]) : s[lb_ch]);
                }
                resamp_phase_ += ratio;
            }
            resamp_phase_ -= static_cast<double>(frames);
        }

        const size_t n16 = mic16_[0].size();
        if (n16 == 0) return;

        // If user selected explicit mic channel >= 7 (e.g. diagnostic ch 7..15)
        const DspBeamMode effective_beam =
            (cfg_.primary_mic_channel >= 0) ? DspBeamMode::Single : cfg_.beam_mode;

        if (effective_beam == DspBeamMode::Single && cfg_.primary_mic_channel >= static_cast<int>(kMics) &&
            cfg_.primary_mic_channel < ch_count) {
            mic16_[0].resize(n16);
            const int step = (sample_rate == 48000) ? 3 : 1;
            for (size_t i = 0; i < n16; ++i) {
                const size_t f = std::min(frames - 1, i * static_cast<size_t>(step));
                mic16_[0][i] = clean_interleaved[f * static_cast<size_t>(ch_count) + cfg_.primary_mic_channel];
            }
        }

        if (out_pre_agc_16k) {
            // Pre-AEC omni average for RoomMeasurement sweep calibration
            out_pre_agc_16k->resize(n16);
            for (size_t i = 0; i < n16; ++i) {
                float s = 0.0f;
                for (size_t m = 0; m < avail_mics; ++m) s += mic16_[m][i];
                (*out_pre_agc_16k)[i] = s / static_cast<float>(std::max<size_t>(1, avail_mics));
            }
        }

        if (cfg_.mic_muted) {
            out_pcm16.assign(n16, 0);
            return;
        }

        // 2. High-Pass Filter on each mic + loopback ref (removes <95 Hz PDM/ADC hum BEFORE gating!)
        for (size_t m = 0; m < avail_mics; ++m) {
            hp_mics_[m].process_block(mic16_[m].data(), n16);
        }

        bool use_aec = false;
        float ref_hp_rms = 0.0f;
        if (can_lb && ref16_.size() >= n16) {
            hp_ref_.process_block(ref16_.data(), n16);
            double ref_sq = 0.0;
            for (size_t i = 0; i < n16; ++i) {
                ref_sq += static_cast<double>(ref16_[i]) * ref16_[i];
            }
            ref_hp_rms = static_cast<float>(std::sqrt(ref_sq / static_cast<double>(n16)));
            last_ref_rms_ = last_ref_rms_ * 0.5f + ref_hp_rms * 0.5f;

            if (!playback_active) {
                if (warmup_frames_ > 0) {
                    ref_idle_floor_ = std::clamp(ref_idle_floor_ * 0.80f + ref_hp_rms * 0.20f, 8.0f, 350.0f);
                } else if (ref_hp_rms < ref_idle_floor_ * 2.4f + 35.0f) {
                    const float r = (ref_hp_rms < ref_idle_floor_) ? 0.08f : 0.02f;
                    ref_idle_floor_ = std::clamp(ref_idle_floor_ * (1.0f - r) + ref_hp_rms * r, 8.0f, 350.0f);
                }
            }
            const bool ref_signal_present =
                playback_active ||
                (warmup_frames_ == 0 && ref_hp_rms > std::max(55.0f, ref_idle_floor_ * 2.4f));
            if (ref_signal_present) {
                aec_hangover_ = 30; // ~600 ms tail
                aec_x_clean_ = false;
                use_aec = true;
            } else if (aec_hangover_ > 0) {
                --aec_hangover_;
                use_aec = true;
            } else if (!aec_x_clean_) {
                for (size_t m = 0; m < kMics; ++m) aec_mics_[m].reset_history();
                hp_ref_.reset();
                aec_x_clean_ = true;
            }
        } else {
            last_ref_rms_ = 0.0f;
        }

        // 3. Per-Mic NLMS AEC (with ERLE measurement)
        if (use_aec) {
            double pre_e = 0.0;
            double post_e = 0.0;
            const float aes = (static_cast<float>(std::clamp(cfg_.aec_strength, 0, 100)) / 100.0f) * 0.90f;
            const size_t active_aec_mics =
                (effective_beam == DspBeamMode::Single && cfg_.primary_mic_channel >= 0 &&
                 cfg_.primary_mic_channel < static_cast<int>(avail_mics))
                    ? 1U
                    : avail_mics;

            for (size_t m = 0; m < avail_mics; ++m) {
                if (effective_beam == DspBeamMode::Single && cfg_.primary_mic_channel >= 0 &&
                    cfg_.primary_mic_channel < static_cast<int>(avail_mics) &&
                    static_cast<int>(m) != cfg_.primary_mic_channel) {
                    continue;
                }
                float* mp = mic16_[m].data();
                for (size_t i = 0; i < n16; ++i) pre_e += static_cast<double>(mp[i]) * mp[i];
                aec_mics_[m].process_block(mp, ref16_.data(), n16, aes);
                for (size_t i = 0; i < n16; ++i) post_e += static_cast<double>(mp[i]) * mp[i];
            }
            if (active_aec_mics > 0 && ref_hp_rms > 60.0f && pre_e > post_e * 1.01) {
                const float inst_erle = std::clamp(
                    static_cast<float>(10.0 * std::log10(pre_e / std::max(1e-3, post_e))),
                    0.0f, 35.0f);
                erle_db_ = erle_db_ * 0.85f + inst_erle * 0.15f;
            }
        } else {
            erle_db_ *= 0.85f;
        }
        last_aec_active_ = use_aec;

        // 4. Multi-Mic Beamforming (Adaptive TDOA / Omni / Single)
        beam16_.resize(n16);
        std::array<const float*, kMics> mic_ptrs{};
        for (size_t m = 0; m < avail_mics; ++m) mic_ptrs[m] = mic16_[m].data();
        const int single_idx = (cfg_.primary_mic_channel >= 0 && cfg_.primary_mic_channel < static_cast<int>(avail_mics))
                                   ? cfg_.primary_mic_channel
                                   : -1;
        beamformer_.process(mic_ptrs, n16, effective_beam, single_idx,
                            use_aec && (ref_hp_rms > 80.0f), beam16_.data());

        // 5. STFT Wiener/MMSE Spectral Noise Suppression
        const int effective_ns = cfg_.ns_enable ? std::clamp(cfg_.ns_level, 0, 100) : 0;
        ns_.process_block(beam16_.data(), n16, effective_ns, use_aec && (ref_hp_rms > 70.0f));

        // 6. Voice Clarity Presence Shelf
        clarity_.process_block(beam16_.data(), n16, cfg_.voice_clarity);

        // 7. AGC + Soft-Knee Limiter -> int16
        double raw_sq = 0.0;
        for (size_t i = 0; i < n16; ++i) {
            raw_sq += static_cast<double>(beam16_[i]) * beam16_[i];
        }
        const float raw_rms = static_cast<float>(std::sqrt(raw_sq / static_cast<double>(n16)));
        last_pre_agc_rms_ = raw_rms;

        out_pcm16.resize(n16);
        if (warmup_frames_ > 0) {
            --warmup_frames_;
            std::fill(out_pcm16.begin(), out_pcm16.end(), 0);
            if (warmup_frames_ == 1) {
                last_noise_floor_ = std::clamp(raw_rms, 12.0f, 350.0f);
            }
            return;
        }

        const float sens_norm = std::clamp(cfg_.mic_sensitivity, 10, 100) / 100.0f;
        const float min_gain = 0.50f;
        const float max_gain = (8.0f + sens_norm * 20.0f); // up to ~28x for quiet far-field speech
        const float base_target = static_cast<float>(std::clamp(cfg_.agc_target, 800, 4000));
        const float target_rms = base_target * (0.80f + sens_norm * 0.35f);
        const float idle_noise_cap = 110.0f + sens_norm * 85.0f;

        if (raw_rms < last_noise_floor_ * 2.2f + 12.0f &&
            ((!use_aec && !playback_tail_active) || raw_rms < last_noise_floor_)) {
            const float nf_rate = (raw_rms < last_noise_floor_) ? 0.08f : 0.015f;
            last_noise_floor_ = std::clamp(
                last_noise_floor_ * (1.0f - nf_rate) + raw_rms * nf_rate,
                10.0f, 1200.0f);
        }

        const float prev_gain = last_agc_gain_;
        float next_gain = prev_gain;
        if (!cfg_.agc_enable) {
            next_gain = 1.0f;
            agc_hold_frames_ = 0;
        } else {
            const float ready_gain = std::clamp(
                idle_noise_cap / std::max(last_noise_floor_, 12.0f),
                1.5f,
                max_gain * 0.65f);
            const float speech_trig = last_noise_floor_ * (1.35f - sens_norm * 0.15f) + 12.0f;
            const bool speech_present = (raw_rms > speech_trig);

            if (speech_present) {
                const float desired = std::clamp(target_rms / std::max(raw_rms, 20.0f), min_gain, max_gain);
                const float alpha = (desired < last_agc_gain_) ? 0.45f : 0.38f;
                next_gain = last_agc_gain_ * (1.0f - alpha) + desired * alpha;
                agc_hold_frames_ = 25;
            } else if (agc_hold_frames_ > 0) {
                --agc_hold_frames_;
                next_gain = last_agc_gain_ * 0.98f + ready_gain * 0.02f;
            } else {
                next_gain = last_agc_gain_ * 0.90f + ready_gain * 0.10f;
            }
            next_gain = std::clamp(next_gain, min_gain, max_gain);
        }

        const float dg = (n16 > 0) ? ((next_gain - prev_gain) / static_cast<float>(n16)) : 0.0f;
        constexpr float kKnee = 28000.0f;
        constexpr float kHead = 4767.0f;
        for (size_t i = 0; i < n16; ++i) {
            const float g = prev_gain + dg * static_cast<float>(i);
            float y = beam16_[i] * g;
            if (y > kKnee) {
                y = kKnee + kHead * std::tanh((y - kKnee) / kHead);
            } else if (y < -kKnee) {
                y = -kKnee - kHead * std::tanh((-y - kKnee) / kHead);
            }
            out_pcm16[i] = static_cast<int16_t>(std::clamp(std::lround(y), -32768L, 32767L));
        }
        last_agc_gain_ = next_gain;
    }

    float agc_gain() const { return last_agc_gain_; }
    float noise_floor() const { return last_noise_floor_; }
    bool aec_active() const { return last_aec_active_; }

    AlsaDspTelemetry telemetry() const {
        AlsaDspTelemetry t;
        t.active = true;
        t.beam_mode = dsp_beam_mode_str(cfg_.beam_mode);
        t.hpf_hz = cfg_.hpf_hz;
        t.ns_level = cfg_.ns_enable ? cfg_.ns_level : 0;
        t.aec_strength = cfg_.aec_enable ? cfg_.aec_strength : 0;
        t.voice_clarity = cfg_.voice_clarity;
        t.agc_enable = cfg_.agc_enable;
        t.agc_target = cfg_.agc_target;
        t.aec_active = last_aec_active_;
        t.ref_rms = last_ref_rms_;
        t.erle_db = erle_db_;
        t.beam_lag_samples = beamformer_.lag_spread_samples();
        t.snr_db = beamformer_.snr_db();
        t.ns_gain = ns_.last_avg_gain();
        t.pre_agc_rms = last_pre_agc_rms_;
        t.active_mics = beamformer_.active_mics();
        return t;
    }

private:
    AlsaDspConfig cfg_{};
    PolyphaseDecimator3 decimator_;
    std::array<DspHighPass, kMics> hp_mics_{};
    DspHighPass hp_ref_{};
    std::array<Aec16kFilter, kMics> aec_mics_{};
    MultiMicBeamformer beamformer_;
    SpectralNs16k ns_;
    VoiceClarityShelf clarity_;

    std::array<std::vector<float>, kMics> mic16_{};
    std::vector<float> ref16_;
    std::vector<float> beam16_;
    double resamp_phase_ = 0.0;

    int aec_hangover_ = 0;
    bool aec_x_clean_ = true;
    float ref_idle_floor_ = 12.0f;
    bool last_aec_active_ = false;
    float last_ref_rms_ = 0.0f;
    float erle_db_ = 0.0f;
    float last_pre_agc_rms_ = 0.0f;
    float last_agc_gain_ = 1.0f;
    float last_noise_floor_ = 55.0f;
    int agc_hold_frames_ = 0;
    int warmup_frames_ = 48;
};

} // namespace openstation
