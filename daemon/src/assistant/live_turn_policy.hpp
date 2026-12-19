#pragma once

#include "hw/voice_gain_policy.hpp"
#include "utils/text.hpp"

#include <algorithm>
#include <cctype>
#include <cstdint>
#include <string>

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

} // namespace openstation
