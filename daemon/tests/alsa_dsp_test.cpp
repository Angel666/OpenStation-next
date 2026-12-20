#include "hw/alsa_dsp.hpp"

#include <algorithm>
#include <array>
#include <cassert>
#include <cmath>
#include <cstdint>
#include <iostream>
#include <vector>

namespace {

constexpr float kPi = 3.14159265358979323846f;

float lcg_noise(uint32_t& state) {
    state = state * 1664525U + 1013904223U;
    return (static_cast<float>((state >> 8) & 0xFFFFU) / 32768.0f) - 1.0f;
}

double rms_range(const std::vector<float>& v, size_t start, size_t end) {
    double s = 0.0;
    for (size_t i = start; i < end; ++i) {
        s += static_cast<double>(v[i]) * v[i];
    }
    return std::sqrt(s / static_cast<double>(std::max<size_t>(1, end - start)));
}

double rms_range_i16(const std::vector<int16_t>& v, size_t start, size_t end) {
    double s = 0.0;
    for (size_t i = start; i < end; ++i) {
        const double x = static_cast<double>(v[i]);
        s += x * x;
    }
    return std::sqrt(s / static_cast<double>(std::max<size_t>(1, end - start)));
}

double correlation(const std::vector<float>& a, const std::vector<float>& b, size_t start, size_t end) {
    double sa = 0.0, sb = 0.0, sab = 0.0;
    for (size_t i = start; i < end; ++i) {
        sa += static_cast<double>(a[i]) * a[i];
        sb += static_cast<double>(b[i]) * b[i];
        sab += static_cast<double>(a[i]) * b[i];
    }
    return sab / std::sqrt(std::max(1e-9, sa * sb));
}

void test_high_pass() {
    using namespace openstation;
    DspHighPass hpf;
    hpf.set_cutoff_hz(95);

    std::vector<float> hum(16000, 0.0f);
    std::vector<float> voice(16000, 0.0f);
    for (size_t i = 0; i < 16000; ++i) {
        const float t = static_cast<float>(i) / 16000.0f;
        hum[i] = 1000.0f * std::sin(2.0f * kPi * 35.0f * t);
        voice[i] = 1000.0f * std::sin(2.0f * kPi * 500.0f * t);
    }
    hpf.process_block(hum.data(), hum.size());
    hpf.reset();
    hpf.process_block(voice.data(), voice.size());

    const double hum_rms = rms_range(hum, 4000, 16000);
    const double voice_rms = rms_range(voice, 4000, 16000);
    const double hum_db = 20.0 * std::log10(hum_rms / 707.1);
    const double voice_db = 20.0 * std::log10(voice_rms / 707.1);
    std::cout << "[HPF] 35Hz=" << hum_db << " dB, 500Hz=" << voice_db << " dB\n";
    assert(hum_db <= -16.0);
    assert(voice_db >= -1.5);

    hpf.set_cutoff_hz(0);
    std::vector<float> dc(1000, 500.0f);
    hpf.process_block(dc.data(), dc.size());
    assert(std::abs(dc.back() - 500.0f) < 1e-3f);
}

void test_polyphase_decimator() {
    using namespace openstation;
    PolyphaseDecimator3 dec;

    // DC unity check
    float in[2]{1000.0f, -400.0f};
    float out[2]{};
    std::vector<float> ch0, ch1;
    for (int f = 0; f < 300; ++f) {
        if (dec.push_frame(in, 2, out)) {
            ch0.push_back(out[0]);
            ch1.push_back(out[1]);
        }
    }
    assert(ch0.size() == 100);
    assert(std::abs(ch0.back() - 1000.0f) < 2.0f);
    assert(std::abs(ch1.back() + 400.0f) < 2.0f);

    // Alias rejection at 18 kHz (would fold to 2 kHz in naive boxcar)
    dec.reset();
    std::vector<float> pass1k, alias18k;
    for (int f = 0; f < 4800; ++f) {
        const float t = static_cast<float>(f) / 48000.0f;
        float row[2]{
            1000.0f * std::sin(2.0f * kPi * 1000.0f * t),
            1000.0f * std::sin(2.0f * kPi * 18000.0f * t),
        };
        if (dec.push_frame(row, 2, out)) {
            pass1k.push_back(out[0]);
            alias18k.push_back(out[1]);
        }
    }
    const double pass_rms = rms_range(pass1k, 200, pass1k.size());
    const double alias_rms = rms_range(alias18k, 200, alias18k.size());
    const double rej_db = 20.0 * std::log10(pass_rms / std::max(1e-6, alias_rms));
    std::cout << "[Decimator] pass1k=" << pass_rms << ", alias18k=" << alias_rms
              << ", rej=" << rej_db << " dB\n";
    assert(pass_rms >= 670.0);
    assert(rej_db >= 45.0);
}

void test_spectral_ns() {
    using namespace openstation;
    SpectralNs16k ns;

    // 1) Unity COLA reconstruction check at ns_level = 0
    constexpr size_t kN = 4096;
    std::vector<float> orig(kN), out(kN);
    for (size_t i = 0; i < kN; ++i) {
        const float t = static_cast<float>(i) / 16000.0f;
        orig[i] = 1500.0f * std::sin(2.0f * kPi * 440.0f * t) +
                  700.0f * std::cos(2.0f * kPi * 1320.0f * t);
    }
    out = orig;
    ns.process_block(out.data(), out.size(), 0, false);
    // Exact 256-sample (kFftSize) STFT WOLA latency; align orig[i] with out[i + 256]
    std::vector<float> orig_aligned(kN - 512), out_aligned(kN - 512);
    for (size_t i = 0; i < orig_aligned.size(); ++i) {
        orig_aligned[i] = orig[i + 256];
        out_aligned[i] = out[i + 256 + SpectralNs16k::kFftSize];
    }
    const double unity_corr = correlation(orig_aligned, out_aligned, 0, orig_aligned.size());
    const double ratio = rms_range(out_aligned, 0, out_aligned.size()) /
                         std::max(1e-6, rms_range(orig_aligned, 0, orig_aligned.size()));
    std::cout << "[SpectralNS] unity_corr=" << unity_corr << ", rms_ratio=" << ratio << "\n";
    assert(unity_corr >= 0.999);
    assert(std::abs(ratio - 1.0) < 0.02);

    // 2) Noise suppression check at ns_level = 65
    ns.reset();
    uint32_t rng = 0xCAFEBABEU;
    constexpr size_t kTot = 16000 * 2;
    std::vector<float> noisy(kTot), clean_ref(kTot);
    for (size_t i = 0; i < kTot; ++i) {
        const float noise = 220.0f * lcg_noise(rng);
        float speech = 0.0f;
        if (i >= 16000) {
            const float t = static_cast<float>(i) / 16000.0f;
            speech = 1800.0f * (0.6f * std::sin(2.0f * kPi * 300.0f * t) +
                                0.4f * std::sin(2.0f * kPi * 900.0f * t));
        }
        clean_ref[i] = speech;
        noisy[i] = noise + speech;
    }
    const double noise_before = rms_range(noisy, 8000, 15000);
    for (size_t pos = 0; pos < kTot; pos += 320) {
        ns.process_block(noisy.data() + pos, 320, 65, false);
    }
    const double noise_after = rms_range(noisy, 8000, 15000);
    const double ns_red_db = 20.0 * std::log10(noise_before / std::max(1e-6, noise_after));

    // Align speech correlation (+256 samples WOLA latency)
    std::vector<float> sp_ref(12000), sp_out(12000);
    for (size_t i = 0; i < 12000; ++i) {
        sp_ref[i] = clean_ref[18000 + i];
        sp_out[i] = noisy[18000 + i + SpectralNs16k::kFftSize];
    }
    const double sp_corr = correlation(sp_ref, sp_out, 0, sp_ref.size());
    std::cout << "[SpectralNS] red=" << ns_red_db << " dB, speech_corr=" << sp_corr << std::endl;
    assert(ns_red_db >= 7.0);
    assert(sp_corr >= 0.85);
}

void test_beamformer() {
    using namespace openstation;
    MultiMicBeamformer bf;

    constexpr size_t kTot = 16000 * 2;
    uint32_t rng = 0x99887766U;
    std::vector<float> src(kTot);
    for (size_t i = 0; i < kTot; ++i) {
        const float t = static_cast<float>(i) / 16000.0f;
        src[i] = (i >= 4000)
                     ? (2200.0f * (0.5f * std::sin(2.0f * kPi * 380.0f * t) +
                                   0.3f * std::sin(2.0f * kPi * 1250.0f * t) +
                                   0.2f * std::sin(2.0f * kPi * 2400.0f * t)))
                     : 0.0f;
    }

    // Channel shifts relative to ch0 (within [-4..+4] range), plus ch6 faulty noisy mic
    const int shifts[7] = {0, 2, 2, 1, -1, -2, 0};
    std::array<std::vector<float>, 7> mics;
    for (int m = 0; m < 7; ++m) {
        mics[m].resize(kTot);
        const float noise_amp = (m == 6) ? 1800.0f : 120.0f;
        for (size_t i = 0; i < kTot; ++i) {
            const ptrdiff_t si = static_cast<ptrdiff_t>(i) - shifts[m];
            const float s = (si >= 0 && si < static_cast<ptrdiff_t>(kTot)) ? src[static_cast<size_t>(si)] : 0.0f;
            mics[m][i] = s + noise_amp * lcg_noise(rng);
        }
    }

    std::vector<float> out_adapt(kTot), out_omni(kTot);
    for (size_t pos = 0; pos < kTot; pos += 320) {
        std::array<const float*, 7> ptrs{};
        for (int m = 0; m < 7; ++m) ptrs[m] = mics[m].data() + pos;
        bf.process(ptrs, 320, DspBeamMode::Adaptive, -1, false, out_adapt.data() + pos);
    }
    bf.reset();
    for (size_t pos = 0; pos < kTot; pos += 320) {
        std::array<const float*, 7> ptrs{};
        for (int m = 0; m < 7; ++m) ptrs[m] = mics[m].data() + pos;
        bf.process(ptrs, 320, DspBeamMode::Omni, -1, false, out_omni.data() + pos);
    }

    // Adaptive beamformer aligns delayed speech (kBaseDelay = 4 samples)
    std::vector<float> ref_al(12000), ad_al(12000), om_al(12000);
    for (size_t i = 0; i < 12000; ++i) {
        ref_al[i] = src[16000 + i];
        ad_al[i] = out_adapt[16000 + i + 4];
        om_al[i] = out_omni[16000 + i];
    }
    const double corr_adapt = correlation(ref_al, ad_al, 0, ref_al.size());
    const double corr_omni = correlation(ref_al, om_al, 0, ref_al.size());
    const double snr_db = bf.snr_db();
    std::cout << "[Beamformer] adapt_corr=" << corr_adapt << ", omni_corr=" << corr_omni
              << ", snr=" << snr_db << " dB\n";
    assert(corr_adapt >= 0.90);
    assert(corr_adapt > corr_omni);
    assert(snr_db >= 10.0);
}

void test_pipeline_aec_and_hum_gate() {
    using namespace openstation;

    // 1) Idle loopback <95 Hz hum must NOT false-trigger AEC
    {
        AlsaDspPipeline dsp;
        AlsaDspConfig cfg;
        cfg.aec_enable = true;
        cfg.loopback_channel = 8;
        cfg.hpf_hz = 95;
        dsp.configure(cfg);
        dsp.set_warmup_frames(10);

        std::vector<float> buf48(960 * 16, 0.0f);
        std::vector<int16_t> out16;
        for (int blk = 0; blk < 50; ++blk) {
            for (size_t f = 0; f < 960; ++f) {
                const float t = static_cast<float>(blk * 960 + f) / 48000.0f;
                const float hum = 500.0f * std::sin(2.0f * kPi * 50.0f * t);
                buf48[f * 16 + 8] = hum;
                buf48[f * 16 + 9] = hum;
                for (int m = 0; m < 7; ++m) buf48[f * 16 + m] = 20.0f;
            }
            dsp.process(buf48.data(), 960, 16, 48000, false, false, out16);
        }
        const auto tel = dsp.telemetry();
        std::cout << "[Pipeline HumGate] ref_rms=" << tel.ref_rms << ", aec_active=" << tel.aec_active << std::endl;
        assert(!tel.aec_active);
    }

    // 2) Full 48k 16ch AEC + Beamforming + NS + Clarity + AGC during playback + double-talk
    {
        AlsaDspPipeline dsp;
        AlsaDspConfig cfg;
        cfg.beam_mode = DspBeamMode::Adaptive;
        cfg.hpf_hz = 95;
        cfg.aec_enable = true;
        cfg.aec_strength = 65;
        cfg.ns_enable = true;
        cfg.ns_level = 35;
        cfg.voice_clarity = 20;
        cfg.agc_enable = false; // keep linear gain for clean ERLE & speech corr measurement
        cfg.loopback_channel = 8;
        dsp.configure(cfg);
        dsp.set_warmup_frames(4);

        constexpr size_t kBlk48 = 960; // 20 ms
        constexpr size_t kBlocks = 180; // 3.6 s
        constexpr size_t kTotal48 = kBlk48 * kBlocks;
        uint32_t rng = 0x55AA1234U;

        std::vector<float> ref48(kTotal48, 0.0f);
        std::vector<float> near48(kTotal48, 0.0f);
        for (size_t f = 0; f < kTotal48; ++f) {
            const float t = static_cast<float>(f) / 48000.0f;
            ref48[f] = 3500.0f * (0.55f * lcg_noise(rng) +
                                  0.25f * std::sin(2.0f * kPi * 360.0f * t) +
                                  0.20f * std::sin(2.0f * kPi * 1150.0f * t));
            if (f >= 48000 * 24 / 10 && f < 48000 * 33 / 10) {
                near48[f] = 3200.0f * (0.65f * std::sin(2.0f * kPi * 240.0f * t) +
                                       0.35f * std::sin(2.0f * kPi * 720.0f * t));
            }
        }

        std::vector<float> blk48(kBlk48 * 16, 0.0f);
        std::vector<int16_t> out16;
        std::vector<int16_t> all_out16;
        std::vector<float> echo_only16;
        std::vector<float> near_only16;

        for (size_t b = 0; b < kBlocks; ++b) {
            for (size_t f = 0; f < kBlk48; ++f) {
                const size_t idx = b * kBlk48 + f;
                float e = 0.0f;
                if (idx >= 144) e += 0.45f * ref48[idx - 144]; // 3.0 ms acoustic lag @ 48k
                if (idx >= 240) e += 0.16f * ref48[idx - 240];
                for (int m = 0; m < 7; ++m) {
                    blk48[f * 16 + m] = e + near48[idx] + 15.0f * lcg_noise(rng);
                }
                blk48[f * 16 + 8] = ref48[idx];
                blk48[f * 16 + 9] = ref48[idx];
                if (f % 3 == 0) {
                    echo_only16.push_back(e);
                    near_only16.push_back(near48[idx]);
                }
            }
            dsp.process(blk48.data(), kBlk48, 16, 48000, true, true, out16);
            all_out16.insert(all_out16.end(), out16.begin(), out16.end());
        }

        const auto tel = dsp.telemetry();
        // Pure echo convergence region [1.6s .. 2.3s]
        const size_t c_s = 16000 * 16 / 10;
        const size_t c_e = 16000 * 23 / 10;
        const double e_bef = rms_range(echo_only16, c_s, c_e);
        const double e_aft = rms_range_i16(all_out16, c_s, c_e);
        const double erle_db = 20.0 * std::log10(e_bef / std::max(1.0, e_aft));

        // Double-talk speech preservation [2.5s .. 3.1s]: align across decimator + beamformer + 256-pt STFT (~266 samples)
        double best_dt_corr = -1.0;
        for (size_t lag = 250; lag <= 280; ++lag) {
            std::vector<float> ref_dt(8000), out_dt(8000);
            for (size_t i = 0; i < 8000; ++i) {
                ref_dt[i] = near_only16[16000 * 25 / 10 + i];
                out_dt[i] = static_cast<float>(all_out16[16000 * 25 / 10 + i + lag]);
            }
            best_dt_corr = std::max(best_dt_corr, correlation(ref_dt, out_dt, 0, ref_dt.size()));
        }
        const double dt_corr = best_dt_corr;
        std::cout << "[Pipeline Full] meas_ERLE=" << erle_db << " dB, tel_ERLE=" << tel.erle_db
                  << " dB, DT_corr=" << dt_corr << ", active=" << tel.active << "\n";
        assert(tel.active);
        assert(tel.aec_active);
        assert(erle_db >= 12.0);
        assert(dt_corr >= 0.80);
    }
}

} // namespace

int main() {
    test_high_pass();
    test_polyphase_decimator();
    test_spectral_ns();
    test_beamformer();
    test_pipeline_aec_and_hum_gate();
    std::cout << "All alsa_dsp_test checks passed!" << std::endl;
    return 0;
}
