#include "assistant/open_wake_word.hpp"
#include "onnxruntime/onnxruntime_c_api.h"
#include "utils/logger.hpp"

#include <algorithm>
#include <array>
#include <cstring>
#include <dlfcn.h>
#include <unistd.h>

namespace openstation {
namespace {

constexpr const char* kLibOrtData = "/data/local/openstation/lib/libonnxruntime.so";
constexpr const char* kOwwDirData = "/data/local/openstation/models/openwakeword";
constexpr const char* kOwwDirSys = "/system/openstation/models/openwakeword";

bool file_readable(const std::string& p) {
    return ::access(p.c_str(), R_OK) == 0;
}

bool dir_has_oww_models(const std::string& dir) {
    return file_readable(dir + "/melspectrogram.onnx") &&
           file_readable(dir + "/embedding_model.onnx") &&
           file_readable(dir + "/alisa.onnx");
}

struct OrtSessionHolder {
    const OrtApi* api = nullptr;
    OrtSession* session = nullptr;
    std::string input_name;
    std::string output_name;

    void reset() {
        if (api && session) {
            api->ReleaseSession(session);
        }
        session = nullptr;
        api = nullptr;
        input_name.clear();
        output_name.clear();
    }

    ~OrtSessionHolder() { reset(); }
};

bool check_status(const OrtApi* api, OrtStatus* st, const char* ctx, std::string& error) {
    if (!st) return true;
    const char* msg = api->GetErrorMessage(st);
    error = std::string(ctx) + ": " + (msg ? msg : "unknown ORT error");
    api->ReleaseStatus(st);
    return false;
}

bool load_session(const OrtApi* api,
                  OrtEnv* env,
                  OrtAllocator* alloc,
                  const std::string& path,
                  int num_threads,
                  OrtSessionHolder& out,
                  std::string& error) {
    out.reset();
    OrtSessionOptions* opts = nullptr;
    if (!check_status(api, api->CreateSessionOptions(&opts), "CreateSessionOptions", error)) {
        return false;
    }
    auto release_opts = [&]() {
        if (opts) {
            api->ReleaseSessionOptions(opts);
            opts = nullptr;
        }
    };

    if (!check_status(api, api->SetIntraOpNumThreads(opts, std::clamp(num_threads, 1, 2)),
                      "SetIntraOpNumThreads", error) ||
        !check_status(api, api->SetInterOpNumThreads(opts, 1),
                      "SetInterOpNumThreads", error) ||
        !check_status(api, api->SetSessionGraphOptimizationLevel(opts, ORT_ENABLE_ALL),
                      "SetSessionGraphOptimizationLevel", error)) {
        release_opts();
        return false;
    }

    OrtSession* sess = nullptr;
    if (!check_status(api, api->CreateSession(env, path.c_str(), opts, &sess),
                      ("CreateSession(" + path + ")").c_str(), error)) {
        release_opts();
        return false;
    }
    release_opts();

    out.api = api;
    out.session = sess;

    char* in_nm = nullptr;
    char* out_nm = nullptr;
    if (!check_status(api, api->SessionGetInputName(sess, 0, alloc, &in_nm),
                      "SessionGetInputName", error)) {
        out.reset();
        return false;
    }
    if (in_nm) {
        out.input_name = in_nm;
        (void)api->AllocatorFree(alloc, in_nm);
    }
    if (!check_status(api, api->SessionGetOutputName(sess, 0, alloc, &out_nm),
                      "SessionGetOutputName", error)) {
        out.reset();
        return false;
    }
    if (out_nm) {
        out.output_name = out_nm;
        (void)api->AllocatorFree(alloc, out_nm);
    }
    if (out.input_name.empty() || out.output_name.empty()) {
        error = "Empty tensor name in model: " + path;
        out.reset();
        return false;
    }
    return true;
}

bool run_f32_tensor(const OrtApi* api,
                    const OrtMemoryInfo* mem_info,
                    OrtSessionHolder& holder,
                    float* input_data,
                    size_t input_elems,
                    const int64_t* input_shape,
                    size_t input_rank,
                    std::vector<float>& out_data,
                    std::string& error) {
    OrtValue* in_val = nullptr;
    if (!check_status(api,
                      api->CreateTensorWithDataAsOrtValue(
                          mem_info, input_data, input_elems * sizeof(float),
                          input_shape, input_rank, ONNX_TENSOR_ELEMENT_DATA_TYPE_FLOAT, &in_val),
                      "CreateTensorWithDataAsOrtValue", error)) {
        return false;
    }

    const char* in_names[1] = {holder.input_name.c_str()};
    const char* out_names[1] = {holder.output_name.c_str()};
    OrtValue* out_val = nullptr;
    OrtStatus* run_st = api->Run(holder.session, nullptr,
                                 in_names, &in_val, 1,
                                 out_names, 1, &out_val);
    api->ReleaseValue(in_val);
    if (!check_status(api, run_st, "OrtRun", error)) {
        if (out_val) api->ReleaseValue(out_val);
        return false;
    }
    if (!out_val) {
        error = "OrtRun returned null output tensor";
        return false;
    }

    OrtTensorTypeAndShapeInfo* info = nullptr;
    if (!check_status(api, api->GetTensorTypeAndShape(out_val, &info),
                      "GetTensorTypeAndShape", error)) {
        api->ReleaseValue(out_val);
        return false;
    }
    size_t out_elems = 0;
    const bool cnt_ok = check_status(api, api->GetTensorShapeElementCount(info, &out_elems),
                                     "GetTensorShapeElementCount", error);
    api->ReleaseTensorTypeAndShapeInfo(info);
    if (!cnt_ok || out_elems == 0) {
        if (cnt_ok) error = "Empty output tensor";
        api->ReleaseValue(out_val);
        return false;
    }

    void* raw_out = nullptr;
    if (!check_status(api, api->GetTensorMutableData(out_val, &raw_out),
                      "GetTensorMutableData", error) || !raw_out) {
        if (!raw_out && error.empty()) error = "Null output tensor buffer";
        api->ReleaseValue(out_val);
        return false;
    }

    out_data.resize(out_elems);
    std::memcpy(out_data.data(), raw_out, out_elems * sizeof(float));
    api->ReleaseValue(out_val);
    return true;
}

} // namespace

struct OpenWakeWord::Impl {
    void* ort_handle = nullptr;
    const OrtApi* api = nullptr;
    OrtEnv* env = nullptr;
    OrtAllocator* alloc = nullptr;
    OrtMemoryInfo* mem_info = nullptr;
    OrtSessionHolder mel;
    OrtSessionHolder emb;
    OrtSessionHolder cls;
    std::vector<float> mel_out_scratch;
    std::vector<float> emb_out_scratch;
    std::vector<float> cls_out_scratch;
    bool ready = false;

    void release() {
        ready = false;
        mel.reset();
        emb.reset();
        cls.reset();
        if (api) {
            if (mem_info) {
                api->ReleaseMemoryInfo(mem_info);
                mem_info = nullptr;
            }
            if (env) {
                api->ReleaseEnv(env);
                env = nullptr;
            }
        }
        alloc = nullptr;
        api = nullptr;
        if (ort_handle) {
            dlclose(ort_handle);
            ort_handle = nullptr;
        }
    }

    ~Impl() { release(); }
};

OpenWakeWord::OpenWakeWord() : impl_(new Impl) {}
OpenWakeWord::~OpenWakeWord() = default;

std::string OpenWakeWord::find_model_dir() {
    if (dir_has_oww_models(kOwwDirData)) return kOwwDirData;
    if (dir_has_oww_models(kOwwDirSys)) return kOwwDirSys;
    return {};
}

bool OpenWakeWord::is_ready() const {
    return impl_ && impl_->ready;
}

void OpenWakeWord::unload() {
    if (impl_) impl_->release();
    model_dir_.clear();
}

bool OpenWakeWord::load(const std::string& model_dir, int num_threads, std::string& error) {
    unload();
    if (!dir_has_oww_models(model_dir)) {
        error = "OpenWakeWord models missing in " + model_dir;
        return false;
    }

    const char* ort_cand = file_readable(kLibOrtData) ? kLibOrtData : "libonnxruntime.so";
    impl_->ort_handle = dlopen(ort_cand, RTLD_NOW | RTLD_GLOBAL);
    if (!impl_->ort_handle) {
        const char* de = dlerror();
        error = std::string("dlopen libonnxruntime.so: ") + (de ? de : "unknown");
        return false;
    }

    using GetApiBaseFn = const OrtApiBase*(ORT_API_CALL*)();
    auto get_base = reinterpret_cast<GetApiBaseFn>(dlsym(impl_->ort_handle, "OrtGetApiBase"));
    if (!get_base) {
        error = "Missing OrtGetApiBase in libonnxruntime.so";
        unload();
        return false;
    }
    const OrtApiBase* base = get_base();
    if (!base || !base->GetApi) {
        error = "Invalid OrtApiBase";
        unload();
        return false;
    }
    impl_->api = base->GetApi(ORT_API_VERSION);
    if (!impl_->api) {
        error = "Unsupported ORT_API_VERSION";
        unload();
        return false;
    }

    const OrtApi* api = impl_->api;
    if (!check_status(api, api->CreateEnv(ORT_LOGGING_LEVEL_WARNING, "openstation_oww", &impl_->env),
                      "CreateEnv", error) ||
        !check_status(api, api->GetAllocatorWithDefaultOptions(&impl_->alloc),
                      "GetAllocatorWithDefaultOptions", error) ||
        !check_status(api, api->CreateCpuMemoryInfo(OrtArenaAllocator, OrtMemTypeDefault, &impl_->mem_info),
                      "CreateCpuMemoryInfo", error)) {
        unload();
        return false;
    }

    if (!load_session(api, impl_->env, impl_->alloc,
                      model_dir + "/melspectrogram.onnx", num_threads, impl_->mel, error) ||
        !load_session(api, impl_->env, impl_->alloc,
                      model_dir + "/embedding_model.onnx", num_threads, impl_->emb, error) ||
        !load_session(api, impl_->env, impl_->alloc,
                      model_dir + "/alisa.onnx", num_threads, impl_->cls, error)) {
        unload();
        return false;
    }

    model_dir_ = model_dir;
    impl_->ready = true;
    error.clear();
    return true;
}

bool OpenWakeWord::step_chunk(OpenWakeWordState& state, const float* chunk_1280, float& out_score) {
    out_score = 0.0f;
    if (!is_ready()) return false;

    std::array<float, kOwwMelInputSamples> mel_in{};
    state.bufs.prepare_mel_input(chunk_1280, mel_in.data());

    const int64_t mel_shape[2] = {1, static_cast<int64_t>(kOwwMelInputSamples)};
    std::string err;
    if (!run_f32_tensor(impl_->api, impl_->mem_info, impl_->mel,
                        mel_in.data(), mel_in.size(), mel_shape, 2,
                        impl_->mel_out_scratch, err)) {
        LOGW("OpenWakeWord", "melspectrogram failed: %s", err.c_str());
        return false;
    }
    const size_t n_frames = impl_->mel_out_scratch.size() / kOwwMelBins;
    if (n_frames == 0 || (impl_->mel_out_scratch.size() % kOwwMelBins) != 0) {
        LOGW("OpenWakeWord", "Unexpected mel output size: %zu", impl_->mel_out_scratch.size());
        return false;
    }
    state.bufs.push_mel_frames(impl_->mel_out_scratch.data(), n_frames);

    const int64_t emb_in_shape[4] = {
        1, static_cast<int64_t>(kOwwMelWindowFrames), static_cast<int64_t>(kOwwMelBins), 1};
    if (!run_f32_tensor(impl_->api, impl_->mem_info, impl_->emb,
                        state.bufs.mel_buf.data(), state.bufs.mel_buf.size(), emb_in_shape, 4,
                        impl_->emb_out_scratch, err)) {
        LOGW("OpenWakeWord", "embedding failed: %s", err.c_str());
        return false;
    }
    if (impl_->emb_out_scratch.size() < kOwwEmbDim) {
        LOGW("OpenWakeWord", "Unexpected emb output size: %zu", impl_->emb_out_scratch.size());
        return false;
    }
    state.bufs.push_embedding(impl_->emb_out_scratch.data());

    if (!state.bufs.embedding_ready()) {
        return true;
    }

    const int64_t cls_in_shape[3] = {
        1, static_cast<int64_t>(kOwwEmbWindowFrames), static_cast<int64_t>(kOwwEmbDim)};
    if (!run_f32_tensor(impl_->api, impl_->mem_info, impl_->cls,
                        state.bufs.emb_buf.data(), state.bufs.emb_buf.size(), cls_in_shape, 3,
                        impl_->cls_out_scratch, err)) {
        LOGW("OpenWakeWord", "classifier failed: %s", err.c_str());
        return false;
    }
    if (impl_->cls_out_scratch.empty()) {
        return false;
    }

    out_score = impl_->cls_out_scratch[0];
    state.last_score = out_score;
    state.max_score = std::max(state.max_score, out_score);
    return true;
}

bool OpenWakeWord::process_norm(OpenWakeWordState& state,
                                const float* samples_norm,
                                size_t count,
                                float eff_thr,
                                bool strict_mode,
                                float* out_peak_score) {
    if (!is_ready() || !samples_norm || count == 0) {
        if (out_peak_score) *out_peak_score = 0.0f;
        return false;
    }
    scratch_i16_.resize(count);
    for (size_t i = 0; i < count; ++i) {
        scratch_i16_[i] = samples_norm[i] * 32768.0f;
    }
    return process_i16_scale(state, scratch_i16_.data(), count, eff_thr, strict_mode, out_peak_score);
}

bool OpenWakeWord::process_i16_scale(OpenWakeWordState& state,
                                     const float* samples_i16,
                                     size_t count,
                                     float eff_thr,
                                     bool strict_mode,
                                     float* out_peak_score) {
    float peak = 0.0f;
    if (!is_ready() || !samples_i16 || count == 0) {
        if (out_peak_score) *out_peak_score = 0.0f;
        return false;
    }

    constexpr size_t kMaxAcc = kOwwSampleRate * 2;
    auto& acc = state.bufs.pcm_acc;
    size_t& head = state.bufs.pcm_acc_head;
    if ((acc.size() - head) + count > kMaxAcc) {
        acc.clear();
        head = 0;
    }
    acc.insert(acc.end(), samples_i16, samples_i16 + count);

    bool triggered = false;
    while ((acc.size() - head) >= kOwwChunkSamples) {
        float score = 0.0f;
        if (step_chunk(state, acc.data() + head, score)) {
            peak = std::max(peak, score);
            if (state.bufs.embedding_ready() && state.gate.feed(score, eff_thr, strict_mode)) {
                head += kOwwChunkSamples;
                triggered = true;
                break;
            }
        }
        head += kOwwChunkSamples;
    }

    const size_t rem = acc.size() - head;
    if (rem == 0) {
        acc.clear();
        head = 0;
    } else if (head > 0) {
        std::memmove(acc.data(), acc.data() + head, rem * sizeof(float));
        acc.resize(rem);
        head = 0;
    }

    if (out_peak_score) *out_peak_score = peak;
    return triggered;
}

} // namespace openstation
