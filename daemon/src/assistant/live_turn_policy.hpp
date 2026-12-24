#pragma once

#include "hw/voice_gain_policy.hpp"
#include "utils/json_min.hpp"
#include "utils/text.hpp"

#include <algorithm>
#include <cctype>
#include <cstdint>
#include <string>
#include <string_view>
#include <vector>

namespace openstation {

// Adaptive voice-activity check for closing a Gemini Live audio stream.
// Uses the tracked noise floor so quiet speech / whispers still trigger
// audioStreamEnd while steady room noise does not hold turns open forever.
inline bool should_update_live_voice_ms(float rms, float noise_rms, bool playback_active) {
    if (playback_active) return false;
    return rms >= dialogue_activity_threshold(noise_rms);
}

// Client-side end of speech. The server runs its own VAD with
// silenceDurationMs == vad_silence_ms, so this end must lead it comfortably
// across proxy RTT (~180-300 ms): an audioStreamEnd arriving after the server
// already started the reply is taken as a new turn and cuts generation short.
// model_audio_ms: when the model last produced audio; no end is sent unless the
// user spoke after that, so room noise after a reply never opens a turn.
inline bool should_send_audio_stream_end(bool audio_sent_since_end,
                                         bool listening_state,
                                         bool playback_active,
                                         int64_t activity_ms,
                                         int64_t last_audio_end_ms,
                                         int64_t model_audio_ms,
                                         int64_t now_ms,
                                         int vad_silence_ms) {
    if (!audio_sent_since_end || !listening_state || playback_active) return false;
    if (activity_ms <= last_audio_end_ms) return false;
    if (activity_ms <= model_audio_ms) return false;
    const int silence_ms = std::clamp(vad_silence_ms, 600, 2000);
    return (now_ms - activity_ms) >= std::max(400, silence_ms - 500);
}

// Hold Echo Guard across both active audio playback/tail AND Thinking (e.g.
// during synchronous tool calls) so ambient noise or background music never
// streams into Gemini mid-turn and triggers START_OF_ACTIVITY_INTERRUPTS.
inline bool is_playback_or_reply_guard_active(bool playback_or_tail_active, bool reply_active) {
    return playback_or_tail_active || reply_active;
}

// Initial activity baseline when opening a Live session. Bounding the wake-word
// lookback window prevents a larger pre-roll ring (e.g. 900 ms covering the tail
// of the wake word itself) from letting wake-word speech trigger an immediate
// audioStreamEnd before the user starts speaking their follow-up command.
inline int64_t initial_live_audio_end_ms(int64_t now_ms, bool is_wake_word, int pre_roll_ms) {
    if (!is_wake_word) return now_ms;
    return now_ms - std::min(std::max(0, pre_roll_ms), 450);
}

// Defer the wake chime briefly when speech is still active at wake detection so it does
// not play on top of a continuous phrase ("Алиса домой").
// Returns 0 if the user has already paused (>= 200 ms silent), otherwise <= 200 ms.
inline int64_t wake_chime_wait_ms(int64_t wake_ms, int64_t last_speech_ms) {
    if (last_speech_ms <= 0) return 0;
    if (wake_ms <= last_speech_ms) return 200;
    const int64_t silent_ms = wake_ms - last_speech_ms;
    return silent_ms >= 200 ? 0 : (200 - silent_ms);
}

enum class DeferredWakeChimeAction { Wait, PlayNow, Cancel };

// Decides what to do with a deferred wake chime while monitoring post-wake speech:
// - Cancel if a command after the wake word is already recognized, or if active
//   speech continues past wake_ms + 60 ms (continuous utterance), or after 280 ms.
// - PlayNow once silence has held >= 200 ms (and >= 80 ms since wake_ms so a brief
//   inter-word gap does not fire right before the next word starts).
inline DeferredWakeChimeAction decide_deferred_wake_chime(int64_t wake_ms,
                                                         int64_t now_ms,
                                                         int64_t last_speech_ms,
                                                         bool has_command_after_wake) {
    if (has_command_after_wake) return DeferredWakeChimeAction::Cancel;
    if (last_speech_ms > wake_ms + 60) return DeferredWakeChimeAction::Cancel;
    if (now_ms - wake_ms >= 280) return DeferredWakeChimeAction::Cancel;
    const int64_t silent_ms = (last_speech_ms > 0) ? (now_ms - last_speech_ms) : 200;
    if (silent_ms >= 200 && (now_ms - wake_ms) >= 80) {
        return DeferredWakeChimeAction::PlayNow;
    }
    return DeferredWakeChimeAction::Wait;
}

// Health & automatic Sherpa KWS fallback tracker for the chroot stock spotter.
struct StockSpotterHealth {
    static constexpr int64_t kFailoverDelayMs = 5000;

    bool healthy = false;
    bool fallback_to_kws = false;
    int64_t unhealthy_since_ms = 0;

    // Returns true if fallback_to_kws state changed and KWS settings must refresh.
    bool record_write_ok() {
        healthy = true;
        unhealthy_since_ms = 0;
        if (fallback_to_kws) {
            fallback_to_kws = false;
            return true;
        }
        return false;
    }

    // Returns true if fallback_to_kws state changed and KWS settings must refresh.
    bool record_unavailable(int64_t now_ms) {
        healthy = false;
        if (unhealthy_since_ms <= 0) {
            unhealthy_since_ms = now_ms;
            return false;
        }
        if (!fallback_to_kws && (now_ms - unhealthy_since_ms) >= kFailoverDelayMs) {
            fallback_to_kws = true;
            return true;
        }
        return false;
    }

    void reset() {
        healthy = false;
        fallback_to_kws = false;
        unhealthy_since_ms = 0;
    }
};

// Hardware-AEC barge-in / Echo Guard gate:
// - If echo_guard is disabled: always passes mic audio (headphones / open mic mode).
// - When echo_guard is enabled (default): strictly blocks mic audio during playback and
//   reply tail unless opt-in free_barge_in is enabled with sustained VQE speech well above
//   residual speaker echo. Interruption by wake word ("Алиса") or button always remains active.
struct BargeInGate {
    static constexpr int kTriggerFrames = 8; // ~160 ms of sustained speech at 20 ms chunks
    enum class Result { Drop, Pass, TriggerBargeIn };

    int speech_frames = 0;
    bool latched = false;

    void reset() {
        speech_frames = 0;
        latched = false;
    }

    Result feed(float rms,
                float noise_rms,
                bool playback_active,
                bool vqe_input,
                bool echo_guard,
                bool free_barge_in = false) {
        if (!echo_guard) {
            reset();
            return Result::Pass;
        }
        if (!playback_active) {
            reset();
            return Result::Pass;
        }
        if (!free_barge_in || !vqe_input) {
            speech_frames = 0;
            return Result::Drop;
        }
        if (latched) {
            return Result::Pass;
        }
        const float thresh = std::max(dialogue_activity_threshold(noise_rms) * 2.2f,
                                      noise_rms + 650.0f);
        if (rms >= thresh) {
            if (++speech_frames >= kTriggerFrames) {
                latched = true;
                return Result::TriggerBargeIn;
            }
        } else if (speech_frames > 0) {
            --speech_frames;
        }
        return Result::Drop;
    }
};

inline bool contains_word_ascii(const std::string& hay, const std::string& word) {
    size_t pos = 0;
    while ((pos = hay.find(word, pos)) != std::string::npos) {
        const bool left_ok = (pos == 0) || !std::isalnum(static_cast<unsigned char>(hay[pos - 1]));
        const size_t end = pos + word.size();
        const bool right_ok = (end >= hay.size()) || !std::isalnum(static_cast<unsigned char>(hay[end]));
        if (left_ok && right_ok) return true;
        pos += 1;
    }
    return false;
}

// Guard against the model spontaneously calling set_mic_mute(true) on background noise
// or "хватит/потише"; unmuting is always allowed, muting requires explicit mic-off phrasing.
inline bool should_allow_ai_mic_mute(bool requested_mute,
                                     const std::string& turn_user_text,
                                     const std::string& last_user_text) {
    if (!requested_mute) return true;
    auto has_explicit_mic = [](const std::string& raw) -> bool {
        if (raw.empty()) return false;
        const std::string lo = ascii_and_ru_lower(raw);
        return lo.find("микрофон") != std::string::npos ||
               lo.find("мьют") != std::string::npos ||
               lo.find("замут") != std::string::npos ||
               contains_word_ascii(lo, "mic") ||
               contains_word_ascii(lo, "mute");
    };
    return has_explicit_mic(turn_user_text) || has_explicit_mic(last_user_text);
}

// Guard against Gemini spontaneously switching personas on misheard names or background chatter.
inline bool should_allow_ai_persona_switch(const std::string& turn_user_text,
                                           const std::string& last_user_text) {
    auto has_explicit_switch = [](const std::string& raw) -> bool {
        if (raw.empty()) return false;
        const std::string lo = ascii_and_ru_lower(raw);
        return lo.find("персонаж") != std::string::npos ||
               lo.find("позови") != std::string::npos ||
               lo.find("переключись на") != std::string::npos ||
               lo.find("переключи на") != std::string::npos ||
               lo.find("верни алису") != std::string::npos ||
               lo.find("верни лизу") != std::string::npos ||
               lo.find("верни джарвиса") != std::string::npos ||
               lo.find("верни макса") != std::string::npos ||
               lo.find("верни демона") != std::string::npos ||
               lo.find("верни комика") != std::string::npos ||
               lo.find("верни симбиота") != std::string::npos ||
               lo.find("switch persona") != std::string::npos ||
               lo.find("change persona") != std::string::npos ||
               lo.find("next persona") != std::string::npos;
    };
    return has_explicit_switch(turn_user_text) || has_explicit_switch(last_user_text);
}

// Guard against Gemini spontaneously renaming the assistant / changing wake word.
inline bool should_allow_ai_rename(const std::string& turn_user_text,
                                   const std::string& last_user_text) {
    auto has_explicit_rename = [](const std::string& raw) -> bool {
        if (raw.empty()) return false;
        const std::string lo = ascii_and_ru_lower(raw);
        return lo.find("тебя зовут") != std::string::npos ||
               lo.find("тебя теперь зовут") != std::string::npos ||
               lo.find("будут звать") != std::string::npos ||
               lo.find("называй себя") != std::string::npos ||
               lo.find("называйся") != std::string::npos ||
               lo.find("откликайся на") != std::string::npos ||
               lo.find("смени имя") != std::string::npos ||
               lo.find("поменяй имя") != std::string::npos ||
               lo.find("измени имя") != std::string::npos ||
               lo.find("новое имя") != std::string::npos ||
               lo.find("переименуй") != std::string::npos ||
               lo.find("слово активации") != std::string::npos ||
               lo.find("ключевое слово") != std::string::npos ||
               lo.find("ключевую фразу") != std::string::npos ||
               lo.find("rename") != std::string::npos ||
               lo.find("change name") != std::string::npos ||
               lo.find("wake word") != std::string::npos;
    };
    return has_explicit_rename(turn_user_text) || has_explicit_rename(last_user_text);
}

// Guard against spontaneous voice changes without explicit user request.
inline bool should_allow_ai_voice_change(const std::string& turn_user_text,
                                         const std::string& last_user_text) {
    auto has_explicit_voice = [](const std::string& raw) -> bool {
        if (raw.empty()) return false;
        const std::string lo = ascii_and_ru_lower(raw);
        return lo.find("голос") != std::string::npos ||
               lo.find("тембр") != std::string::npos ||
               contains_word_ascii(lo, "voice");
    };
    return has_explicit_voice(turn_user_text) || has_explicit_voice(last_user_text);
}

// Wake-word interruption during Speaking/Thinking runs on the VQE-cleaned
// stream (with Sherpa playback-echo suppression) and must not be gated by
// !playback_active on raw energy, while staying disabled without hardware VQE.
inline bool should_allow_wake_interrupt(bool active_reply_state, bool vqe_input) {
    return active_reply_state && vqe_input;
}

// Local-turn feedback policy (hybrid / offline / pc / cloud):
// - "screen": show text on the LED screen and chat without TTS voice; play a
//   short chime only when the local utterance was unclear or failed.
// - "clips": show text on the LED screen and play pre-recorded short audio clips
//   without invoking Android TextToSpeech.
// - "tts": allow Android offline TextToSpeech (falling back to clips if absent).
enum class LocalReplyAction { ScreenOnly, ScreenWithAlertChime, SpeakClips, SpeakTts };

inline LocalReplyAction decide_local_reply_action(const std::string& local_reply_voice,
                                                  bool is_done_only,
                                                  bool is_unclear_or_error) {
    if (is_done_only) return LocalReplyAction::ScreenOnly;
    if (local_reply_voice == "clips") return LocalReplyAction::SpeakClips;
    if (local_reply_voice == "tts") return LocalReplyAction::SpeakTts;
    return is_unclear_or_error ? LocalReplyAction::ScreenWithAlertChime : LocalReplyAction::ScreenOnly;
}

inline bool is_local_unclear_or_error_answer(std::string_view answer) {
    auto starts = [&](std::string_view prefix) {
        return answer.size() >= prefix.size() && answer.substr(0, prefix.size()) == prefix;
    };
    return answer.empty() ||
           starts("Не расслышала") ||
           starts("Локальное распознавание") ||
           starts("Локально доступны") ||
           starts("Эта команда требует интернета") ||
           starts("Уточните ") ||
           starts("Назовите громкость") ||
           starts("Продиктуйте ") ||
           starts("Нет такого") ||
           starts("Нужен лаунчер") ||
           starts("Лаунчер недоступен") ||
           starts("Не удалось ") ||
           starts("Несколько устройств") ||
           starts("Устройство не поддерживает") ||
           starts("В профиле уже 25");
}

enum class LocalCaptureEnd {
    Continue,
    TerminalIntent,
    VadSilence,
    TextStable,
    NoSpeech,
    MaxDuration
};

struct LocalCaptureEndInput {
    int64_t now_ms = 0;
    int64_t loop_start_ms = 0;
    int64_t listen_start_ms = 0;
    int64_t last_word_ms = 0;
    int64_t last_text_change_ms = 0;
    bool saw_command = false;
    bool terminal_intent = false;
    bool offline_mode = false;
};

inline LocalCaptureEnd decide_local_capture_end(const LocalCaptureEndInput& in) {
    if (in.offline_mode) {
        // Non-streaming ASR (zipformer-ru) decodes once at the end of capture, so endpointing
        // relies on VAD speech activity rather than partial transcript updates.
        if (in.last_word_ms > 0 &&
            in.now_ms - in.last_word_ms >= 600 &&
            in.now_ms - in.listen_start_ms >= 750) {
            return LocalCaptureEnd::VadSilence;
        }
        if (in.last_word_ms <= 0 &&
            in.now_ms - in.listen_start_ms >= 3200) {
            return LocalCaptureEnd::NoSpeech;
        }
        if (in.now_ms - in.loop_start_ms >= 9500) {
            return LocalCaptureEnd::MaxDuration;
        }
        return LocalCaptureEnd::Continue;
    }
    if (in.terminal_intent && in.last_text_change_ms > 0 &&
        in.now_ms - in.last_text_change_ms >= 380 &&
        in.now_ms - in.loop_start_ms >= 420) {
        return LocalCaptureEnd::TerminalIntent;
    }
    const int64_t min_vad_listen_ms = in.saw_command ? 750 : 1800;
    if (in.last_word_ms > 0 &&
        in.now_ms - in.last_word_ms >= 550 &&
        in.now_ms - in.listen_start_ms >= min_vad_listen_ms) {
        return LocalCaptureEnd::VadSilence;
    }
    if (in.saw_command && in.last_text_change_ms > 0 &&
        in.now_ms - in.last_text_change_ms >= 1100 &&
        in.now_ms - in.listen_start_ms >= 900) {
        return LocalCaptureEnd::TextStable;
    }
    if (in.last_word_ms <= 0 && !in.saw_command &&
        in.now_ms - in.listen_start_ms >= 3200) {
        return LocalCaptureEnd::NoSpeech;
    }
    if (in.now_ms - in.loop_start_ms >= 9500) {
        return LocalCaptureEnd::MaxDuration;
    }
    return LocalCaptureEnd::Continue;
}

inline const char* local_capture_end_name(LocalCaptureEnd end) {
    switch (end) {
        case LocalCaptureEnd::TerminalIntent: return "terminal_intent";
        case LocalCaptureEnd::VadSilence: return "vad_silence";
        case LocalCaptureEnd::TextStable: return "text_stable";
        case LocalCaptureEnd::NoSpeech: return "no_speech";
        case LocalCaptureEnd::MaxDuration: return "max_duration";
        case LocalCaptureEnd::Continue:
        default: return "continue";
    }
}

// Gemini action-command confirmation policy (applies to both "live" and "hybrid"):
// - Info/query tools and ordinary chat MUST always keep Gemini's voice reply.
// - VisualDecorator ("draw_led_icon") is neutral: Info+Icon stays spoken, Action+Icon follows policy.
// - Successful Action-only batches follow `live_command_reply`:
//     "voice" (default), "screen", "screen_chime", or "silent".
enum class LiveToolRole { InfoOrChat, VisualDecorator, Action };
enum class LiveCommandReplyAction { SpeakVoice, ScreenOnly, ScreenWithChime, Silent };

namespace detail {

inline std::string_view trim_policy_ws(std::string_view sv) {
    while (!sv.empty() && std::isspace(static_cast<unsigned char>(sv.front()))) {
        sv.remove_prefix(1);
    }
    while (!sv.empty() && std::isspace(static_cast<unsigned char>(sv.back()))) {
        sv.remove_suffix(1);
    }
    return sv;
}

inline bool starts_with_token(std::string_view s, std::string_view prefix) {
    if (s.size() < prefix.size() || s.substr(0, prefix.size()) != prefix) return false;
    return s.size() == prefix.size() || std::isspace(static_cast<unsigned char>(s[prefix.size()]));
}

inline std::string normalize_shell_or_adb_command(const std::string& tool_name, std::string_view raw) {
    std::string_view sv = trim_policy_ws(raw);
    if (sv.empty()) return {};

    if (tool_name == "adb_exec") {
        if (starts_with_token(sv, "adb")) {
            sv = trim_policy_ws(sv.substr(3));
            if (sv.size() >= 3 && sv.substr(0, 3) == "-s ") {
                sv = trim_policy_ws(sv.substr(3));
                size_t sp = 0;
                while (sp < sv.size() && !std::isspace(static_cast<unsigned char>(sv[sp]))) ++sp;
                sv = trim_policy_ws(sv.substr(sp));
            } else if (sv.size() >= 3 && (sv.substr(0, 3) == "-d " || sv.substr(0, 3) == "-e ")) {
                sv = trim_policy_ws(sv.substr(3));
            }
        }
        if (sv == "devices" || sv == "devices -l" || sv == "shell") {
            return {};
        }
        if (sv.size() >= 6 && sv.substr(0, 6) == "shell ") {
            sv = trim_policy_ws(sv.substr(6));
        } else if (sv.size() >= 8 && sv.substr(0, 8) == "install ") {
            return "pm install " + std::string(trim_policy_ws(sv.substr(8)));
        } else if (sv.size() >= 10 && sv.substr(0, 10) == "uninstall ") {
            return "pm uninstall " + std::string(trim_policy_ws(sv.substr(10)));
        }
    }

    return std::string(sv);
}

inline std::string_view strip_bin_prefix(std::string_view seg) {
    seg = trim_policy_ws(seg);
    for (std::string_view pfx : {"/system/bin/", "/vendor/bin/", "/system/xbin/"}) {
        if (seg.size() > pfx.size() && seg.substr(0, pfx.size()) == pfx) {
            seg = trim_policy_ws(seg.substr(pfx.size()));
            break;
        }
    }
    return seg;
}

// Splits a command line on unquoted `&&` or `;`, returning false if unquoted pipes
// (`|` or `||`), backticks, or `$(` command substitutions are present.
inline bool split_shell_action_segments(std::string_view cmd, std::vector<std::string_view>& out) {
    out.clear();
    bool in_single = false;
    bool in_double = false;
    size_t seg_start = 0;
    for (size_t i = 0; i < cmd.size(); ++i) {
        const char ch = cmd[i];
        if (in_single) {
            if (ch == '\'') in_single = false;
            continue;
        }
        if (in_double) {
            if (ch == '\\' && i + 1 < cmd.size()) {
                ++i;
            } else if (ch == '"') {
                in_double = false;
            }
            continue;
        }
        if (ch == '\\' && i + 1 < cmd.size()) {
            ++i;
            continue;
        }
        if (ch == '\'') {
            in_single = true;
            continue;
        }
        if (ch == '"') {
            in_double = true;
            continue;
        }
        if (ch == '|' || ch == '`') {
            return false;
        }
        if (ch == '$' && i + 1 < cmd.size() && cmd[i + 1] == '(') {
            return false;
        }
        if (ch == ';') {
            out.push_back(cmd.substr(seg_start, i - seg_start));
            seg_start = i + 1;
        } else if (ch == '&' && i + 1 < cmd.size() && cmd[i + 1] == '&') {
            out.push_back(cmd.substr(seg_start, i - seg_start));
            ++i;
            seg_start = i + 1;
        }
    }
    out.push_back(cmd.substr(seg_start));
    return true;
}

enum class ShellSegmentKind { Empty, Sleep, Action, Other };

inline ShellSegmentKind classify_shell_segment(std::string_view seg) {
    seg = strip_bin_prefix(seg);
    if (seg.empty()) return ShellSegmentKind::Empty;

    for (std::string_view ro : {"dumpsys", "logcat", "getprop", "settings get", "settings list",
                                 "pm list", "pm path", "pm dump", "am stack", "am get-",
                                 "cat", "grep", "ps", "ls", "df", "free", "uptime", "id",
                                 "whoami", "ip", "ifconfig", "ping", "curl", "top", "which"}) {
        if (starts_with_token(seg, ro)) return ShellSegmentKind::Other;
    }

    if (starts_with_token(seg, "sleep")) {
        return ShellSegmentKind::Sleep;
    }

    for (std::string_view act : {"am start", "am start-activity", "am startservice",
                                  "am start-foreground-service", "am broadcast",
                                  "am force-stop", "am kill", "am kill-all",
                                  "monkey", "input",
                                  "settings put", "settings delete",
                                  "pm enable", "pm disable", "pm disable-user", "pm clear",
                                  "pm grant", "pm revoke", "pm install", "pm uninstall",
                                  "svc", "setprop",
                                  "ime set", "ime enable", "ime disable"}) {
        if (starts_with_token(seg, act)) return ShellSegmentKind::Action;
    }

    return ShellSegmentKind::Other;
}

inline bool is_shell_action_command(const std::string& tool_name, std::string_view raw_cmd) {
    const std::string norm = normalize_shell_or_adb_command(tool_name, raw_cmd);
    if (norm.empty()) return false;
    std::vector<std::string_view> segs;
    if (!split_shell_action_segments(norm, segs)) return false;
    bool has_action = false;
    for (std::string_view s : segs) {
        const ShellSegmentKind kind = classify_shell_segment(s);
        if (kind == ShellSegmentKind::Other) return false;
        if (kind == ShellSegmentKind::Action) has_action = true;
    }
    return has_action;
}

inline std::string extract_am_query_value(std::string_view cmd) {
    for (std::string_view flag : {"android.media.extra.SEARCH_QUERY", "SEARCH_QUERY",
                                   "--es query", "-e query"}) {
        size_t pos = cmd.find(flag);
        while (pos != std::string_view::npos) {
            const bool left_ok = (pos == 0) || std::isspace(static_cast<unsigned char>(cmd[pos - 1]));
            const size_t after = pos + flag.size();
            const bool right_ok = (after < cmd.size()) && std::isspace(static_cast<unsigned char>(cmd[after]));
            if (left_ok && right_ok) {
                std::string_view rest = trim_policy_ws(cmd.substr(after));
                if (rest.empty()) break;
                if (rest.front() == '"' || rest.front() == '\'') {
                    const char quote = rest.front();
                    std::string val;
                    for (size_t i = 1; i < rest.size(); ++i) {
                        if (rest[i] == '\\' && quote == '"' && i + 1 < rest.size()) {
                            val.push_back(rest[++i]);
                        } else if (rest[i] == quote) {
                            return val;
                        } else {
                            val.push_back(rest[i]);
                        }
                    }
                    if (!val.empty()) return val;
                } else {
                    size_t end = 0;
                    while (end < rest.size() && !std::isspace(static_cast<unsigned char>(rest[end]))) ++end;
                    return std::string(rest.substr(0, end));
                }
            }
            pos = cmd.find(flag, pos + 1);
        }
    }
    return {};
}

} // namespace detail

inline LiveToolRole classify_live_tool(const std::string& name, const json::Value& args) {
    auto arg_str = [&](const char* key, const char* def = "") -> std::string {
        const auto* v = args.get(key);
        return (v && v->is_str()) ? v->as_str() : std::string(def);
    };

    if (name == "draw_led_icon") {
        return LiveToolRole::VisualDecorator;
    }

    if (name == "adb_exec" || name == "shell_exec") {
        std::string cmd = arg_str("command");
        if (cmd.empty()) cmd = arg_str("cmd");
        return detail::is_shell_action_command(name, cmd)
            ? LiveToolRole::Action : LiveToolRole::InfoOrChat;
    }

    if (name == "web_search" || name == "get_weather" || name == "fetch_url" || name == "http_request" ||
        name == "get_device_status" || name == "system_info" ||
        name == "ha_get_states" || name == "zigbee_list_devices" ||
        name == "list_apps" || name == "check_safety_alerts" || name == "list_personas" ||
        name == "stop_assistant") {
        return LiveToolRole::InfoOrChat;
    }

    if (name == "manage_timer") {
        const std::string act = arg_str("action", "list");
        return (act.empty() || act == "list") ? LiveToolRole::InfoOrChat : LiveToolRole::Action;
    }
    if (name == "manage_apps") {
        const std::string act = arg_str("action", "list");
        return (act.empty() || act == "list") ? LiveToolRole::InfoOrChat : LiveToolRole::Action;
    }
    if (name == "manage_memory") {
        const std::string act = arg_str("action", "list");
        return (act.empty() || act == "list") ? LiveToolRole::InfoOrChat : LiveToolRole::Action;
    }
    if (name == "bluetooth_control") {
        const std::string act = arg_str("action", "discoverable");
        return (act == "status") ? LiveToolRole::InfoOrChat : LiveToolRole::Action;
    }
    if (name == "radio_control") {
        const std::string act = arg_str("action", "play");
        return (act == "list" || act == "search") ? LiveToolRole::InfoOrChat : LiveToolRole::Action;
    }
    if (name == "plugin_dsp") {
        const std::string act = arg_str("action", "");
        return (act == "status" || act == "get") ? LiveToolRole::InfoOrChat : LiveToolRole::Action;
    }
    if (name == "device_power") {
        const std::string act = arg_str("action", "");
        return (act == "screen_wake" || act == "screen_sleep")
            ? LiveToolRole::Action : LiveToolRole::InfoOrChat;
    }

    if (name == "set_volume" || name == "set_eq_preset" || name == "set_audio_route" ||
        name == "set_mic_mute" || name == "set_mic_sensitivity" || name == "play_sound" ||
        name == "set_led_ring" || name == "set_led_screen" || name == "show_screen_banner" ||
        name == "set_styles" || name == "set_location" ||
        name == "tv_hdmi_cec" || name == "remote_control" || name == "media_control" ||
        name == "type_text" || name == "find_remote" || name == "setup_remote" ||
        name == "music_control" || name == "launch_app" ||
        name == "ha_call_service" || name == "zigbee_control" || name == "zigbee_permit_join" ||
        name == "mqtt_publish" || name == "set_face_style" || name == "show_alert_visual" ||
        name == "set_assistant_voice" || name == "set_assistant_name" || name == "switch_persona") {
        return LiveToolRole::Action;
    }

    return LiveToolRole::InfoOrChat;
}

inline LiveCommandReplyAction decide_live_command_reply(const std::string& live_command_reply,
                                                          const std::string& routing,
                                                          bool announcement,
                                                          bool normal_style,
                                                          bool has_action,
                                                          bool has_info,
                                                          bool all_ok_no_reload) {
    if (announcement || !normal_style) return LiveCommandReplyAction::SpeakVoice;
    if (routing != "live" && routing != "hybrid") return LiveCommandReplyAction::SpeakVoice;
    if (!has_action || has_info || !all_ok_no_reload) return LiveCommandReplyAction::SpeakVoice;
    if (live_command_reply == "screen") return LiveCommandReplyAction::ScreenOnly;
    if (live_command_reply == "screen_chime") return LiveCommandReplyAction::ScreenWithChime;
    if (live_command_reply == "silent") return LiveCommandReplyAction::Silent;
    return LiveCommandReplyAction::SpeakVoice;
}

inline bool live_tool_owns_led_screen(const std::string& name) {
    return name == "show_screen_banner" || name == "set_led_screen" ||
           name == "find_remote" || name == "setup_remote" ||
           name == "set_assistant_name" || name == "set_face_style" ||
           name == "show_alert_visual";
}

inline std::string format_live_tool_summary(const std::string& name,
                                            const json::Value& args,
                                            const json::Value& res) {
    auto arg_str = [&](const char* key, const char* def = "") -> std::string {
        const auto* v = args.get(key);
        return (v && v->is_str()) ? v->as_str() : std::string(def);
    };
    auto res_str = [&](const char* key, const char* def = "") -> std::string {
        const auto* v = res.get(key);
        return (v && v->is_str()) ? v->as_str() : std::string(def);
    };

    if (name == "set_volume") {
        if (res_str("action") == "mute") return "Звук выключен";
        if (const auto* vp = res.get("volumePercent"); vp && vp->is_num()) {
            return "Громкость " + std::to_string(vp->as_int()) + "%";
        }
        if (const auto* p = res.get("percent"); p && p->is_num()) {
            return "Громкость " + std::to_string(p->as_int()) + "%";
        }
        return "Громкость обновлена";
    }
    if (name == "set_eq_preset") {
        const std::string p = res_str("preset");
        if (p == "balanced") return "Эквалайзер: Сбалансированный";
        if (p == "flat") return "Эквалайзер: Ровный";
        if (p == "bass_boost") return "Эквалайзер: Усиленный бас";
        if (p == "vocal") return "Эквалайзер: Вокал";
        if (p == "night") return "Эквалайзер: Ночной";
        if (p == "rock") return "Эквалайзер: Рок";
        if (p == "electronic") return "Эквалайзер: Электроника";
        if (p == "custom") return "Эквалайзер: Свой";
        return "Эквалайзер обновлён";
    }
    if (name == "set_audio_route") {
        const std::string r = res_str("route");
        if (r == "auto") return "Выход: Авто";
        if (r == "speakers") return "Выход: Динамики";
        if (r == "headphones") return "Выход: Наушники";
        if (r == "both") return "Выход: Везде";
        if (r == "hdmi") return "Выход: HDMI";
        return "Выход обновлён";
    }
    if (name == "set_mic_mute") {
        const bool muted = res.get("muted") ? res.get("muted")->as_bool(false) : false;
        return muted ? "Микрофон выключен" : "Микрофон включён";
    }
    if (name == "set_mic_sensitivity") {
        if (const auto* s = res.get("micSensitivity"); s && s->is_num()) {
            return "Чувствительность " + std::to_string(s->as_int()) + "%";
        }
        return "Чувствительность обновлена";
    }
    if (name == "play_sound") return "Звуковой сигнал";
    if (name == "set_led_ring") return "Подсветка обновлена";
    if (name == "set_led_screen") return "Экран обновлён";
    if (name == "show_screen_banner") return "Сообщение на экране";
    if (name == "set_styles") return "Стиль обновлён";
    if (name == "set_location") {
        std::string city = res_str("city");
        if (city.empty()) city = res_str("resolvedCity");
        return city.empty() ? "Местоположение обновлено" : ("Город: " + city);
    }
    if (name == "manage_memory") {
        const std::string act = arg_str("action", "add");
        if (act == "delete") return "Удалено из памяти";
        if (act == "clear") return "Память очищена";
        return "Запомнила";
    }
    if (name == "manage_timer") {
        const std::string act = arg_str("action", "list");
        if (act == "set") {
            const int sec = res.get("seconds") ? res.get("seconds")->as_int(0)
                                               : (args.get("seconds") ? args.get("seconds")->as_int(0) : 0);
            if (sec >= 3600 && sec % 3600 == 0) return "Таймер на " + std::to_string(sec / 3600) + " ч";
            if (sec >= 3600) {
                return "Таймер на " + std::to_string(sec / 3600) + " ч " + std::to_string((sec % 3600) / 60) + " мин";
            }
            if (sec >= 60 && sec % 60 == 0) return "Таймер на " + std::to_string(sec / 60) + " мин";
            if (sec > 0) return "Таймер на " + std::to_string(sec) + " сек";
            return "Таймер поставлен";
        }
        const int removed = res.get("removed") ? res.get("removed")->as_int(0) : 0;
        const bool stopped_ring = res.get("stoppedRinging") && res.get("stoppedRinging")->as_bool(false);
        if (stopped_ring && removed == 0) return "Сигнал остановлен";
        return "Таймер остановлен";
    }
    if (name == "bluetooth_control") {
        return res_str("status") == "disabled" ? "Bluetooth выключен" : "Bluetooth включён";
    }
    if (name == "tv_hdmi_cec") {
        const std::string act = res_str("action", arg_str("action").c_str());
        if (act == "wake") return "ТВ включён";
        if (act == "standby") return "ТВ выключен";
        if (act == "vol_up") return "ТВ громче";
        if (act == "vol_down") return "ТВ тише";
        if (act == "mute") return "ТВ без звука";
        return "ТВ: готово";
    }
    if (name == "remote_control" || name == "media_control") {
        const std::string act = arg_str("action");
        if (act == "home") return "Главный экран";
        if (act == "back") return "Назад";
        if (act == "play_pause") return "Пауза / плей";
        if (act == "next") return "Дальше";
        if (act == "prev") return "Назад";
        if (act == "power" || act == "sleep") return "Сон";
        if (act == "wakeup") return "Пробуждение";
        return "Пульт: готово";
    }
    if (name == "type_text") return "Текст введён";
    if (name == "find_remote") return "Поиск пульта";
    if (name == "setup_remote") return "Настройка пульта";
    if (name == "stop_assistant") return "Стоп";
    if (name == "device_power") {
        const std::string act = arg_str("action");
        if (act == "screen_sleep") return "Экран выключен";
        if (act == "screen_wake") return "Экран включён";
        return "Готово";
    }
    if (name == "music_control") {
        const std::string act = res_str("action", arg_str("action").c_str());
        if (act == "play_my_wave") return "Моя волна";
        if (act == "play_liked") return "Мне нравится";
        if (act == "play_query" || act == "queue_query") {
            const std::string title = res_str("title");
            if (!title.empty()) return "Музыка: " + title;
            return "Музыка включена";
        }
        if (act == "pause") return "Пауза";
        if (act == "stop") return "Стоп";
        if (act == "play" || act == "play_pause") return "Воспроизведение";
        if (act == "like") return "Лайк поставлен";
        if (act == "dislike") return "Трек пропущен";
        if (act == "shuffle" || act == "shuffle_on") return "Перемешивание";
        if (act == "shuffle_off") return "По порядку";
        if (act == "open") return "Яндекс Музыка";
        return "Музыка: готово";
    }
    if (name == "radio_control") {
        const std::string act = res_str("action", arg_str("action").c_str());
        if (act == "pause" || act == "stop") return "Радио остановлено";
        if (act == "open") return "Радио";
        const std::string lbl = res_str("sourceLabel");
        return lbl.empty() ? "Радио включено" : ("Радио: " + lbl);
    }
    if (name == "manage_apps" || name == "launch_app") {
        const std::string act = arg_str("action");
        if (name == "manage_apps" && act == "close") return "Приложение закрыто";
        if (name == "manage_apps" && act == "open_url") return "Ссылка открыта";
        const std::string lbl = res_str("label");
        if (!lbl.empty()) return lbl;
        const std::string app = arg_str("app");
        return app.empty() ? "Приложение запущено" : app;
    }
    if (name == "ha_call_service") return "Умный дом: готово";
    if (name == "zigbee_control") {
        const std::string dev = arg_str("device");
        const std::string cmd = arg_str("command");
        if (!dev.empty()) {
            if (cmd == "on") return dev + " вкл";
            if (cmd == "off") return dev + " выкл";
            return dev + ": готово";
        }
        return "Zigbee: готово";
    }
    if (name == "zigbee_permit_join") return "Поиск Zigbee";
    if (name == "mqtt_publish") return "MQTT отправлено";
    if (name == "plugin_dsp") {
        const std::string p = res_str("preset");
        return p.empty() ? "DSP обновлён" : ("DSP: " + p);
    }
    if (name == "set_face_style") return "Лицо обновлено";
    if (name == "show_alert_visual") return "Индикация тревоги";
    if (name == "adb_exec" || name == "shell_exec") {
        std::string raw = arg_str("command");
        if (raw.empty()) raw = arg_str("cmd");
        if (raw.empty()) raw = res_str("command");
        const std::string norm = detail::normalize_shell_or_adb_command(name, raw);
        const std::string q = detail::extract_am_query_value(norm);
        if (!q.empty()) return "Запуск: " + q;

        std::vector<std::string_view> segs;
        if (detail::split_shell_action_segments(norm, segs)) {
            for (std::string_view seg : segs) {
                seg = detail::strip_bin_prefix(seg);
                if (seg.empty() || detail::starts_with_token(seg, "sleep")) continue;
                if (detail::starts_with_token(seg, "am force-stop") ||
                    detail::starts_with_token(seg, "am kill") ||
                    detail::starts_with_token(seg, "am kill-all")) {
                    return "Приложение закрыто";
                }
                if (detail::starts_with_token(seg, "am start") ||
                    detail::starts_with_token(seg, "am start-activity") ||
                    detail::starts_with_token(seg, "monkey")) {
                    return "Запущено";
                }
                if (detail::starts_with_token(seg, "input")) {
                    return "Команда выполнена";
                }
                if (detail::starts_with_token(seg, "settings put") ||
                    detail::starts_with_token(seg, "settings delete") ||
                    detail::starts_with_token(seg, "pm enable") ||
                    detail::starts_with_token(seg, "pm disable") ||
                    detail::starts_with_token(seg, "pm disable-user") ||
                    detail::starts_with_token(seg, "pm clear") ||
                    detail::starts_with_token(seg, "pm grant") ||
                    detail::starts_with_token(seg, "pm revoke") ||
                    detail::starts_with_token(seg, "pm install") ||
                    detail::starts_with_token(seg, "pm uninstall") ||
                    detail::starts_with_token(seg, "svc") ||
                    detail::starts_with_token(seg, "setprop") ||
                    detail::starts_with_token(seg, "ime set") ||
                    detail::starts_with_token(seg, "ime enable") ||
                    detail::starts_with_token(seg, "ime disable")) {
                    return "Настройка применена";
                }
            }
        }
        return "Готово";
    }
    return "Готово";
}

} // namespace openstation
