#include "assistant/offline_asr.hpp"
#include "sherpa_onnx/c-api.h"
#include "utils/logger.hpp"

#include <algorithm>
#include <dlfcn.h>
#include <type_traits>
#include <unistd.h>

namespace openstation {
namespace {

constexpr const char* kLibOrtData = "/data/local/openstation/lib/libonnxruntime.so";
constexpr const char* kLibSherpaData = "/data/local/openstation/lib/libsherpa-onnx-c-api.so";

bool file_readable(const std::string& p) {
    return ::access(p.c_str(), R_OK) == 0;
}

std::string find_sensevoice_dir(const char* data_dir, const char* sys_dir) {
    for (const char* d : {data_dir, sys_dir}) {
        const std::string dir(d);
        if (file_readable(dir + "/encoder.int8.onnx") || file_readable(dir + "/joiner.int8.onnx")) {
            continue;
        }
        if ((file_readable(dir + "/model.int8.onnx") || file_readable(dir + "/model.onnx")) &&
            file_readable(dir + "/tokens.txt")) {
            return dir;
        }
    }
    return {};
}

std::string find_transducer_dir(const char* data_dir, const char* sys_dir) {
    for (const char* d : {data_dir, sys_dir}) {
        const std::string dir(d);
        if (file_readable(dir + "/encoder.int8.onnx") &&
            file_readable(dir + "/decoder.onnx") &&
            file_readable(dir + "/joiner.int8.onnx") &&
            file_readable(dir + "/tokens.txt")) {
            return dir;
        }
    }
    return {};
}

const SherpaOnnxOnlineStream* as_online_stream(const void* p) {
    return static_cast<const SherpaOnnxOnlineStream*>(p);
}

} // namespace

struct OfflineAsr::Impl {
    void* ort = nullptr;
    void* lib = nullptr;
    bool use_offline = false;

    // Online (streaming) recognizer — ru-vosk-small fallback
    const SherpaOnnxOnlineRecognizer* recognizer = nullptr;
    decltype(&SherpaOnnxCreateOnlineRecognizer) create = nullptr;
    decltype(&SherpaOnnxDestroyOnlineRecognizer) destroy = nullptr;
    decltype(&SherpaOnnxCreateOnlineStream) create_stream = nullptr;
    decltype(&SherpaOnnxDestroyOnlineStream) destroy_stream = nullptr;
    decltype(&SherpaOnnxOnlineStreamAcceptWaveform) accept = nullptr;
    decltype(&SherpaOnnxOnlineStreamInputFinished) finish = nullptr;
    decltype(&SherpaOnnxIsOnlineStreamReady) ready = nullptr;
    decltype(&SherpaOnnxDecodeOnlineStream) decode = nullptr;
    decltype(&SherpaOnnxGetOnlineStreamResult) result = nullptr;
    decltype(&SherpaOnnxDestroyOnlineRecognizerResult) destroy_result = nullptr;

    // Offline (non-streaming) recognizer — sensevoice & zipformer-ru primary
    const SherpaOnnxOfflineRecognizer* off_recognizer = nullptr;
    decltype(&SherpaOnnxCreateOfflineRecognizer) off_create = nullptr;
    decltype(&SherpaOnnxDestroyOfflineRecognizer) off_destroy = nullptr;
    decltype(&SherpaOnnxCreateOfflineStream) off_create_stream = nullptr;
    decltype(&SherpaOnnxDestroyOfflineStream) off_destroy_stream = nullptr;
    decltype(&SherpaOnnxAcceptWaveformOffline) off_accept = nullptr;
    decltype(&SherpaOnnxDecodeOfflineStream) off_decode = nullptr;
    decltype(&SherpaOnnxGetOfflineStreamResult) off_result = nullptr;
    decltype(&SherpaOnnxDestroyOfflineRecognizerResult) off_destroy_result = nullptr;

    ~Impl() {
        if (off_recognizer && off_destroy) off_destroy(off_recognizer);
        if (recognizer && destroy) destroy(recognizer);
        if (lib) dlclose(lib);
        if (ort) dlclose(ort);
    }
};

OfflineAsr::OfflineAsr() : impl_(new Impl) {}
OfflineAsr::~OfflineAsr() = default;

OfflineAsr& OfflineAsr::shared() {
    // Intentionally leaked: worker threads may still hold streams while the daemon exits.
    static OfflineAsr* inst = new OfflineAsr();
    return *inst;
}

bool OfflineAsr::initialize(std::string& error, const std::string& preferred_model) {
    std::lock_guard<std::mutex> lock(mutex_);
    return initialize_unlocked(error, preferred_model);
}

bool OfflineAsr::initialize_unlocked(std::string& error, const std::string& preferred_model) {
    if (impl_->recognizer || impl_->off_recognizer) return true;

    auto next = std::make_unique<Impl>();
    const char* ort_cand = file_readable(kLibOrtData) ? kLibOrtData : "libonnxruntime.so";
    next->ort = dlopen(ort_cand, RTLD_NOW | RTLD_GLOBAL);
    if (!next->ort) {
        error = "Не удалось загрузить библиотеку распознавания";
        return false;
    }
    const char* sherpa_cand = file_readable(kLibSherpaData) ? kLibSherpaData : "libsherpa-onnx-c-api.so";
    next->lib = dlopen(sherpa_cand, RTLD_NOW | RTLD_LOCAL);
    if (!next->lib) {
        error = "Не удалось загрузить движок распознавания";
        return false;
    }

    auto symbol = [&](auto& dst, const char* name) {
        dst = reinterpret_cast<std::decay_t<decltype(dst)>>(dlsym(next->lib, name));
        return dst != nullptr;
    };

    const bool off_syms_ok =
        symbol(next->off_create, "SherpaOnnxCreateOfflineRecognizer") &&
        symbol(next->off_destroy, "SherpaOnnxDestroyOfflineRecognizer") &&
        symbol(next->off_create_stream, "SherpaOnnxCreateOfflineStream") &&
        symbol(next->off_destroy_stream, "SherpaOnnxDestroyOfflineStream") &&
        symbol(next->off_accept, "SherpaOnnxAcceptWaveformOffline") &&
        symbol(next->off_decode, "SherpaOnnxDecodeOfflineStream") &&
        symbol(next->off_result, "SherpaOnnxGetOfflineStreamResult") &&
        symbol(next->off_destroy_result, "SherpaOnnxDestroyOfflineRecognizerResult");

    const bool want_sv = (preferred_model == "sensevoice" || preferred_model == "auto");
    const bool want_zip = (preferred_model == "zipformer" || preferred_model == "auto");

    if (off_syms_ok && want_sv) {
        std::string sv_dir = find_sensevoice_dir(
            "/data/local/openstation/models/sensevoice-ru",
            "/system/openstation/models/sensevoice-ru");
        if (sv_dir.empty()) {
            sv_dir = find_sensevoice_dir(
                "/data/local/openstation/models/sensevoice-small-ru",
                "/system/openstation/models/sensevoice-small-ru");
        }
        if (!sv_dir.empty()) {
            const std::string m_path = file_readable(sv_dir + "/model.int8.onnx")
                                            ? (sv_dir + "/model.int8.onnx")
                                            : (sv_dir + "/model.onnx");
            const std::string tok_path = sv_dir + "/tokens.txt";
            SherpaOnnxOfflineRecognizerConfig c{};
            c.feat_config.sample_rate = 16000;
            c.feat_config.feature_dim = 80;
            c.model_config.sense_voice.model = m_path.c_str();
            c.model_config.sense_voice.language = "auto";
            c.model_config.sense_voice.use_itn = 1;
            c.model_config.tokens = tok_path.c_str();
            c.model_config.num_threads = 1;
            c.model_config.provider = "cpu";
            c.model_config.debug = 0;
            c.decoding_method = "greedy_search";

            next->off_recognizer = next->off_create(&c);
            if (next->off_recognizer) {
                next->use_offline = true;
                impl_ = std::move(next);
                loaded_label_ = "SenseVoice Small INT8";
                offline_model_.store(true, std::memory_order_release);
                ready_.store(true, std::memory_order_release);
                error.clear();
                LOGI("OfflineAsr", "Loaded SenseVoice Small INT8 offline ASR from %s", sv_dir.c_str());
                return true;
            }
            LOGW("OfflineAsr", "Failed to create SenseVoice Small INT8 offline recognizer from %s", sv_dir.c_str());
        }
    }

    if (off_syms_ok && (want_zip || preferred_model == "auto" || preferred_model == "sensevoice")) {
        const std::string zip_dir = find_transducer_dir(
            "/data/local/openstation/models/zipformer-ru",
            "/system/openstation/models/zipformer-ru");
        if (!zip_dir.empty()) {
            const std::string enc = zip_dir + "/encoder.int8.onnx";
            const std::string dec = zip_dir + "/decoder.onnx";
            const std::string join = zip_dir + "/joiner.int8.onnx";
            const std::string tok = zip_dir + "/tokens.txt";

            SherpaOnnxOfflineRecognizerConfig c{};
            c.feat_config.sample_rate = 16000;
            c.feat_config.feature_dim = 80;
            c.model_config.transducer.encoder = enc.c_str();
            c.model_config.transducer.decoder = dec.c_str();
            c.model_config.transducer.joiner = join.c_str();
            c.model_config.tokens = tok.c_str();
            c.model_config.num_threads = 1;
            c.model_config.provider = "cpu";
            c.model_config.debug = 0;
            c.decoding_method = "greedy_search";
            c.max_active_paths = 4;

            next->off_recognizer = next->off_create(&c);
            if (next->off_recognizer) {
                next->use_offline = true;
                impl_ = std::move(next);
                loaded_label_ = "Zipformer-RU v2";
                offline_model_.store(true, std::memory_order_release);
                ready_.store(true, std::memory_order_release);
                error.clear();
                LOGI("OfflineAsr", "Loaded zipformer-ru offline ASR from %s", zip_dir.c_str());
                return true;
            }
            LOGW("OfflineAsr", "Failed to create zipformer-ru offline recognizer, falling back to ru-vosk-small");
        } else {
            LOGW("OfflineAsr", "Zipformer-RU model directory not found, falling back to ru-vosk-small");
        }
    }

    const std::string vosk_dir = find_transducer_dir(
        "/data/local/openstation/models/ru-vosk-small",
        "/system/openstation/models/ru-vosk-small");
    if (vosk_dir.empty()) {
        error = "Модели распознавания речи не найдены";
        return false;
    }

    if (!symbol(next->create, "SherpaOnnxCreateOnlineRecognizer") ||
        !symbol(next->destroy, "SherpaOnnxDestroyOnlineRecognizer") ||
        !symbol(next->create_stream, "SherpaOnnxCreateOnlineStream") ||
        !symbol(next->destroy_stream, "SherpaOnnxDestroyOnlineStream") ||
        !symbol(next->accept, "SherpaOnnxOnlineStreamAcceptWaveform") ||
        !symbol(next->finish, "SherpaOnnxOnlineStreamInputFinished") ||
        !symbol(next->ready, "SherpaOnnxIsOnlineStreamReady") ||
        !symbol(next->decode, "SherpaOnnxDecodeOnlineStream") ||
        !symbol(next->result, "SherpaOnnxGetOnlineStreamResult") ||
        !symbol(next->destroy_result, "SherpaOnnxDestroyOnlineRecognizerResult")) {
        error = "Версия движка не поддерживает распознавание речи";
        return false;
    }

    const std::string enc = vosk_dir + "/encoder.int8.onnx";
    const std::string dec = vosk_dir + "/decoder.onnx";
    const std::string join = vosk_dir + "/joiner.int8.onnx";
    const std::string tok = vosk_dir + "/tokens.txt";

    SherpaOnnxOnlineRecognizerConfig c{};
    c.feat_config.sample_rate = 16000;
    c.feat_config.feature_dim = 80;
    c.model_config.transducer.encoder = enc.c_str();
    c.model_config.transducer.decoder = dec.c_str();
    c.model_config.transducer.joiner = join.c_str();
    c.model_config.tokens = tok.c_str();
    c.model_config.num_threads = 1;
    c.model_config.provider = "cpu";
    c.decoding_method = "greedy_search";

    next->recognizer = next->create(&c);
    if (!next->recognizer) {
        error = "Не удалось загрузить модель распознавания речи";
        return false;
    }
    next->use_offline = false;
    impl_ = std::move(next);
    loaded_label_ = "ru-vosk-small";
    offline_model_.store(false, std::memory_order_release);
    ready_.store(true, std::memory_order_release);
    error.clear();
    LOGI("OfflineAsr", "Loaded ru-vosk-small online ASR from %s", vosk_dir.c_str());
    return true;
}

bool OfflineAsr::reinitialize(std::string& error, const std::string& preferred_model) {
    std::lock_guard<std::mutex> lock(mutex_);
    ready_.store(false, std::memory_order_release);
    offline_model_.store(false, std::memory_order_release);
    impl_.reset(new Impl());
    loaded_label_.clear();
    return initialize_unlocked(error, preferred_model);
}

std::string OfflineAsr::loaded_model_label() const {
    std::lock_guard<std::mutex> lock(const_cast<std::mutex&>(mutex_));
    return loaded_label_.empty() ? "uninitialized" : loaded_label_;
}

bool OfflineAsr::recognize(const std::vector<int16_t>& pcm, std::string& text, std::string& error) {
    text.clear();
    if (priority_requests_.load(std::memory_order_acquire) > 0) {
        error = "Прервано приоритетной сессией";
        return false;
    }
    std::lock_guard<std::mutex> lock(mutex_);
    if (!impl_->recognizer && !impl_->off_recognizer) {
        error = "Модель распознавания не загружена";
        return false;
    }
    if (pcm.empty() || pcm.size() > 16000U * 60U) {
        error = "Недопустимая длина записи";
        return false;
    }
    if (priority_requests_.load(std::memory_order_acquire) > 0) {
        error = "Прервано приоритетной сессией";
        return false;
    }

    if (impl_->use_offline && impl_->off_recognizer) {
        const auto* stream = impl_->off_create_stream(impl_->off_recognizer);
        if (!stream) {
            error = "Не удалось начать распознавание";
            return false;
        }
        std::vector<float> samples(pcm.size() + 1600, 0.0f);
        for (size_t i = 0; i < pcm.size(); ++i) {
            samples[i] = static_cast<float>(pcm[i]) / 32768.0f;
        }
        impl_->off_accept(stream, 16000, samples.data(), static_cast<int32_t>(samples.size()));
        impl_->off_decode(impl_->off_recognizer, stream);
        const auto* res = impl_->off_result(stream);
        if (res && res->text) text = res->text;
        if (res) impl_->off_destroy_result(res);
        impl_->off_destroy_stream(stream);
        error.clear();
        return true;
    }

    const auto* stream = impl_->create_stream(impl_->recognizer);
    if (!stream) {
        error = "Не удалось начать распознавание";
        return false;
    }
    std::vector<float> samples(1600);
    for (size_t off = 0; off < pcm.size(); off += samples.size()) {
        if (priority_requests_.load(std::memory_order_acquire) > 0) {
            impl_->destroy_stream(stream);
            error = "Прервано приоритетной сессией";
            return false;
        }
        const size_t count = std::min(samples.size(), pcm.size() - off);
        for (size_t i = 0; i < count; ++i) samples[i] = pcm[off + i] / 32768.0f;
        impl_->accept(stream, 16000, samples.data(), static_cast<int32_t>(count));
        while (impl_->ready(impl_->recognizer, stream)) impl_->decode(impl_->recognizer, stream);
    }
    // The streaming encoder needs trailing context to emit the last syllables.
    const std::vector<float> tail(16000, 0.0f);
    impl_->accept(stream, 16000, tail.data(), static_cast<int32_t>(tail.size()));
    impl_->finish(stream);
    while (impl_->ready(impl_->recognizer, stream)) impl_->decode(impl_->recognizer, stream);
    const auto* result = impl_->result(impl_->recognizer, stream);
    if (result && result->text) text = result->text;
    if (result) impl_->destroy_result(result);
    impl_->destroy_stream(stream);
    error.clear();
    return true;
}

std::unique_ptr<OfflineAsrStream> OfflineAsr::open_stream(std::string& error) {
    std::lock_guard<std::mutex> lock(mutex_);
    if (impl_->use_offline && impl_->off_recognizer) {
        error.clear();
        auto st = std::unique_ptr<OfflineAsrStream>(new OfflineAsrStream(*this, nullptr, true));
        st->offline_pcm_.reserve(16000U * 4U);
        return st;
    }
    if (!impl_->recognizer) {
        error = "Модель распознавания не загружена";
        return nullptr;
    }
    const auto* stream = impl_->create_stream(impl_->recognizer);
    if (!stream) {
        error = "Не удалось начать распознавание";
        return nullptr;
    }
    error.clear();
    return std::unique_ptr<OfflineAsrStream>(new OfflineAsrStream(*this, stream, false));
}

OfflineAsrStream::~OfflineAsrStream() {
    if (offline_ || !stream_) return;
    std::lock_guard<std::mutex> lock(owner_.mutex_);
    if (owner_.impl_->destroy_stream) {
        owner_.impl_->destroy_stream(as_online_stream(stream_));
    }
}

void OfflineAsrStream::accept(const int16_t* pcm, size_t count) {
    if (!pcm || count == 0 || finished_) return;
    if (offline_) {
        constexpr size_t kMaxSamples = 16000U * 60U;
        if (offline_pcm_.size() >= kMaxSamples) return;
        const size_t take = std::min(count, kMaxSamples - offline_pcm_.size());
        const size_t old_sz = offline_pcm_.size();
        offline_pcm_.resize(old_sz + take);
        constexpr float kScale = 1.0f / 32768.0f;
        for (size_t i = 0; i < take; ++i) {
            offline_pcm_[old_sz + i] = static_cast<float>(pcm[i]) * kScale;
        }
        return;
    }

    std::lock_guard<std::mutex> lock(owner_.mutex_);
    auto& im = *owner_.impl_;
    if (!im.recognizer) return;
    if (!leading_fed_) {
        // 150 ms leading silence stabilizes streaming feature extraction when pre-roll begins mid-word.
        const std::vector<float> lead(2400, 0.0f);
        im.accept(as_online_stream(stream_), 16000, lead.data(), static_cast<int32_t>(lead.size()));
        while (im.ready(im.recognizer, as_online_stream(stream_))) im.decode(im.recognizer, as_online_stream(stream_));
        leading_fed_ = true;
    }
    constexpr size_t kChunk = 1600;
    scratch_.resize(std::min(count, kChunk));
    for (size_t off = 0; off < count; off += kChunk) {
        const size_t n = std::min(kChunk, count - off);
        for (size_t i = 0; i < n; ++i) scratch_[i] = pcm[off + i] / 32768.0f;
        im.accept(as_online_stream(stream_), 16000, scratch_.data(), static_cast<int32_t>(n));
        while (im.ready(im.recognizer, as_online_stream(stream_))) im.decode(im.recognizer, as_online_stream(stream_));
    }
}

std::string OfflineAsrStream::text() {
    if (offline_) return {};
    std::lock_guard<std::mutex> lock(owner_.mutex_);
    auto& im = *owner_.impl_;
    std::string out;
    if (!im.recognizer) return out;
    const auto* result = im.result(im.recognizer, as_online_stream(stream_));
    if (result && result->text) out = result->text;
    if (result) im.destroy_result(result);
    return out;
}

std::string OfflineAsrStream::finish(bool skip_tail) {
    if (offline_) {
        if (finished_) return cached_text_;
        finished_ = true;
        if (offline_pcm_.empty()) return {};

        std::lock_guard<std::mutex> lock(owner_.mutex_);
        auto& im = *owner_.impl_;
        if (!im.off_recognizer) return {};

        if (!skip_tail) {
            offline_pcm_.resize(offline_pcm_.size() + 1600, 0.0f);
        }
        const SherpaOnnxOfflineStream* s = im.off_create_stream(im.off_recognizer);
        if (!s) return {};
        im.off_accept(s, 16000, offline_pcm_.data(), static_cast<int32_t>(offline_pcm_.size()));
        im.off_decode(im.off_recognizer, s);
        const SherpaOnnxOfflineRecognizerResult* res = im.off_result(s);
        if (res && res->text) cached_text_ = res->text;
        if (res) im.off_destroy_result(res);
        im.off_destroy_stream(s);
        offline_pcm_.clear();
        offline_pcm_.shrink_to_fit();
        return cached_text_;
    }

    std::lock_guard<std::mutex> lock(owner_.mutex_);
    auto& im = *owner_.impl_;
    if (!im.recognizer) return {};
    if (!finished_) {
        if (!skip_tail) {
            // Trailing context lets the streaming encoder emit the last syllables.
            const std::vector<float> tail(12800, 0.0f);
            im.accept(as_online_stream(stream_), 16000, tail.data(), static_cast<int32_t>(tail.size()));
        }
        im.finish(as_online_stream(stream_));
        while (im.ready(im.recognizer, as_online_stream(stream_))) im.decode(im.recognizer, as_online_stream(stream_));
        finished_ = true;
    }
    std::string out;
    const auto* result = im.result(im.recognizer, as_online_stream(stream_));
    if (result && result->text) out = result->text;
    if (result) im.destroy_result(result);
    return out;
}
}
