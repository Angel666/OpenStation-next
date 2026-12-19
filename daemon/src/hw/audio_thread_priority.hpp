#pragma once

#include <cerrno>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

#if defined(__linux__) || defined(__ANDROID__)
#include <dirent.h>
#include <sys/resource.h>
#include <unistd.h>
#endif

namespace openstation {

constexpr int kAudioHalTargetNice = -19;

// Parse `owner_pid   : <tid>` from /proc/asound/card*/pcm*p/sub*/status.
// Returns 0 if the stream is closed or no owner_pid is present.
inline int parse_pcm_status_owner_pid(const std::string& status_text) {
    if (status_text.empty() || status_text.find("closed") == 0) {
        return 0;
    }
    size_t pos = 0;
    while (pos < status_text.size()) {
        size_t end = status_text.find('\n', pos);
        if (end == std::string::npos) end = status_text.size();
        const std::string line = status_text.substr(pos, end - pos);
        const size_t key_pos = line.find("owner_pid");
        if (key_pos != std::string::npos) {
            const size_t colon = line.find(':', key_pos);
            if (colon != std::string::npos) {
                const char* p = line.c_str() + colon + 1;
                while (*p == ' ' || *p == '\t') ++p;
                long val = 0;
                if (*p >= '0' && *p <= '9') {
                    while (*p >= '0' && *p <= '9') {
                        val = val * 10 + (*p - '0');
                        if (val > 4194304) return 0;
                        ++p;
                    }
                    return static_cast<int>(val);
                }
            }
        }
        pos = end + 1;
    }
    return 0;
}

inline std::string trim_proc_comm(std::string s) {
    while (!s.empty() && (s.back() == '\n' || s.back() == '\r' || s.back() == '\0' || s.back() == ' ')) {
        s.pop_back();
    }
    return s;
}

inline bool is_audio_hal_process_cmdline(const std::string& cmdline_raw) {
    if (cmdline_raw.empty()) return false;
    // cmdline separates argv by '\0'; match executable basename or full HAL binary name.
    size_t end = cmdline_raw.find('\0');
    std::string argv0 = (end == std::string::npos) ? cmdline_raw : cmdline_raw.substr(0, end);
    return argv0.find("android.hardware.audio@") != std::string::npos;
}

inline bool should_boost_audio_hal_thread(const std::string& comm_raw) {
    const std::string comm = trim_proc_comm(comm_raw);
    if (comm.empty()) return false;
    if (comm.rfind("amlAudioMixer", 0) == 0) return true;
    if (comm == "writer") return true;
    return false;
}

struct AudioHalBoostEvent {
    int tid = 0;
    int old_nice = 0;
    int new_nice = kAudioHalTargetNice;
    std::string comm;
};

#if defined(__linux__) || defined(__ANDROID__)
namespace detail {

inline bool read_small_proc_file(const char* path, std::string& out, size_t max_bytes = 2048) {
    out.clear();
    FILE* f = std::fopen(path, "rb");
    if (!f) return false;
    char buf[512];
    while (out.size() < max_bytes) {
        size_t n = std::fread(buf, 1, sizeof(buf), f);
        if (n == 0) break;
        out.append(buf, n);
    }
    std::fclose(f);
    return !out.empty();
}

inline int parse_positive_dir_id(const char* name) {
    if (!name || *name < '1' || *name > '9') return 0;
    long val = 0;
    for (const char* p = name; *p; ++p) {
        if (*p < '0' || *p > '9') return 0;
        val = val * 10 + (*p - '0');
        if (val > 4194304) return 0;
    }
    return static_cast<int>(val);
}

} // namespace detail

class AudioHalPriorityEnforcer {
public:
    // Finds android.hardware.audio@* PID, checks its mixer/writer threads + active ALSA
    // playback owner_pid TIDs, and raises nice priority to -19 if currently > -19.
    // Returns newly boosted threads (usually empty once already at -19).
    std::vector<AudioHalBoostEvent> enforce() {
        std::vector<AudioHalBoostEvent> boosted;
        int hal_pid = resolve_hal_pid();
        if (hal_pid <= 0) return boosted;

        // 1. Collect active PCM playback owner_pid TIDs from ALSA status nodes.
        static constexpr const char* kPcmStatusPaths[] = {
            "/proc/asound/card0/pcm0p/sub0/status",
            "/proc/asound/card0/pcm2p/sub0/status",
            "/proc/asound/card0/pcm3p/sub0/status",
        };
        std::vector<int> owner_tids;
        std::string status_buf;
        for (const char* p : kPcmStatusPaths) {
            if (detail::read_small_proc_file(p, status_buf, 1024)) {
                int tid = parse_pcm_status_owner_pid(status_buf);
                if (tid > 0) owner_tids.push_back(tid);
            }
        }

        // 2. Enumerate tasks in /proc/<hal_pid>/task and boost matching threads + owner_pid.
        char task_dir_path[64];
        std::snprintf(task_dir_path, sizeof(task_dir_path), "/proc/%d/task", hal_pid);
        DIR* dir = ::opendir(task_dir_path);
        if (!dir) {
            cached_hal_pid_ = 0;
            return boosted;
        }

        std::string comm;
        struct dirent* ent = nullptr;
        while ((ent = ::readdir(dir)) != nullptr) {
            int tid = detail::parse_positive_dir_id(ent->d_name);
            if (tid <= 0) continue;

            bool is_owner = false;
            for (int ot : owner_tids) {
                if (ot == tid) {
                    is_owner = true;
                    break;
                }
            }

            char comm_path[96];
            std::snprintf(comm_path, sizeof(comm_path), "/proc/%d/task/%d/comm", hal_pid, tid);
            if (!detail::read_small_proc_file(comm_path, comm, 128)) {
                comm.clear();
            } else {
                comm = trim_proc_comm(std::move(comm));
            }

            if (!is_owner && !should_boost_audio_hal_thread(comm)) {
                continue;
            }

            errno = 0;
            int cur_nice = ::getpriority(PRIO_PROCESS, static_cast<id_t>(tid));
            if (errno != 0) continue;
            if (cur_nice > kAudioHalTargetNice) {
                if (::setpriority(PRIO_PROCESS, static_cast<id_t>(tid), kAudioHalTargetNice) == 0) {
                    boosted.push_back(AudioHalBoostEvent{
                        tid, cur_nice, kAudioHalTargetNice, comm.empty() ? "unknown" : comm
                    });
                }
            }
        }
        ::closedir(dir);
        return boosted;
    }

private:
    int resolve_hal_pid() {
        if (cached_hal_pid_ > 0) {
            char cmd_path[64];
            std::snprintf(cmd_path, sizeof(cmd_path), "/proc/%d/cmdline", cached_hal_pid_);
            std::string cmd;
            if (detail::read_small_proc_file(cmd_path, cmd, 512) && is_audio_hal_process_cmdline(cmd)) {
                return cached_hal_pid_;
            }
            cached_hal_pid_ = 0;
        }

        DIR* proc = ::opendir("/proc");
        if (!proc) return 0;
        std::string cmd;
        struct dirent* ent = nullptr;
        while ((ent = ::readdir(proc)) != nullptr) {
            int pid = detail::parse_positive_dir_id(ent->d_name);
            if (pid <= 0) continue;
            char cmd_path[64];
            std::snprintf(cmd_path, sizeof(cmd_path), "/proc/%d/cmdline", pid);
            if (detail::read_small_proc_file(cmd_path, cmd, 512) && is_audio_hal_process_cmdline(cmd)) {
                cached_hal_pid_ = pid;
                break;
            }
        }
        ::closedir(proc);
        return cached_hal_pid_;
    }

    int cached_hal_pid_ = 0;
};
#else
class AudioHalPriorityEnforcer {
public:
    std::vector<AudioHalBoostEvent> enforce() { return {}; }
};
#endif

} // namespace openstation
