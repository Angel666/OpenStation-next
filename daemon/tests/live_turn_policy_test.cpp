#include "assistant/live_turn_policy.hpp"

#include <cassert>

int main() {
    using namespace openstation;

    // Quiet speech / whisper must still advance last voice activity in a quiet room
    // (fixed from the overly high 650 RMS threshold).
    assert(should_update_live_voice_ms(120.0f, 45.0f, false) == true);
    assert(should_update_live_voice_ms(80.0f, 45.0f, false) == false);

    // Higher ambient room noise raises the adaptive threshold above 550.
    assert(should_update_live_voice_ms(400.0f, 300.0f, false) == false);
    assert(should_update_live_voice_ms(560.0f, 300.0f, false) == true);

    // Assistant playback never refreshes user speech activity.
    assert(should_update_live_voice_ms(5000.0f, 45.0f, true) == false);

    // audioStreamEnd gates: require active listening, unsent audio, no playback,
    // fresh speech activity after last audioStreamEnd and after model's last audio,
    // and silence timeout that leads server VAD comfortably across proxy RTT ([400, 1500] ms).
    assert(should_send_audio_stream_end(false, true, false, 2000, 1000, 0, 3000, 900) == false);
    assert(should_send_audio_stream_end(true, false, false, 2000, 1000, 0, 3000, 900) == false);
    assert(should_send_audio_stream_end(true, true, true, 2000, 1000, 0, 3000, 900) == false);
    assert(should_send_audio_stream_end(true, true, false, 1000, 1000, 0, 3000, 900) == false);
    // User spoke after model's last audio: end leads 900 ms server VAD at 400 ms.
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 1500, 2399, 900) == false);
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 1500, 2400, 900) == true);
    // Only room noise after reply (activity not newer than model audio): never send.
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 2000, 9000, 900) == false);
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 2500, 9000, 900) == false);
    assert(should_send_audio_stream_end(true, true, false, 3000, 1000, 2500, 9000, 900) == true);
    // Silence clamping: 200 -> 400 ms floor, 5000 -> 2000 ms (end at 1500 ms).
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 0, 2399, 200) == false);
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 0, 2400, 200) == true);
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 0, 3499, 5000) == false);
    assert(should_send_audio_stream_end(true, true, false, 2000, 1000, 0, 3500, 5000) == true);

    assert(!is_playback_or_reply_guard_active(false, false));
    assert(is_playback_or_reply_guard_active(true, false));
    assert(is_playback_or_reply_guard_active(false, true));
    assert(is_playback_or_reply_guard_active(true, true));

    // Stock spotter health: 5s failover to Sherpa KWS + automatic recovery when FIFO writes resume.
    StockSpotterHealth health;
    assert(!health.healthy && !health.fallback_to_kws);
    assert(health.record_unavailable(1000) == false);
    assert(!health.fallback_to_kws);
    assert(health.record_unavailable(5999) == false);
    assert(!health.fallback_to_kws);
    assert(health.record_unavailable(6000) == true);
    assert(health.fallback_to_kws);
    assert(health.record_unavailable(7000) == false);
    assert(health.record_write_ok() == true);
    assert(health.healthy && !health.fallback_to_kws);
    assert(health.record_write_ok() == false);

    // Recovery resets unhealthy timer cleanly for any later outage.
    assert(health.record_unavailable(10000) == false);
    assert(health.record_write_ok() == false);
    assert(health.record_unavailable(10500) == false);
    assert(health.record_unavailable(15499) == false);
    assert(health.record_unavailable(15500) == true);
    assert(health.fallback_to_kws);
    health.reset();
    assert(!health.healthy && !health.fallback_to_kws && health.unhealthy_since_ms == 0);

    // Safe Echo Guard default: blocks mic during playback even on VQE input when free_barge_in=false
    // so speaker self-echo never self-interrupts; wake-word / button interruption remains active.
    BargeInGate barge;
    assert(barge.feed(50.0f, 40.0f, false, true, true) == BargeInGate::Result::Pass);
    for (int i = 0; i < 12; ++i) {
        assert(barge.feed(3000.0f, 50.0f, true, true, true, false) == BargeInGate::Result::Drop);
        assert(barge.feed(3000.0f, 50.0f, true, false, true, true) == BargeInGate::Result::Drop);
    }
    // Opt-in free_barge_in=true on VQE: drops moderate residual echo, triggers after sustained loud speech.
    assert(barge.feed(400.0f, 80.0f, true, true, true, true) == BargeInGate::Result::Drop);
    for (int i = 0; i < BargeInGate::kTriggerFrames - 1; ++i) {
        assert(barge.feed(900.0f, 80.0f, true, true, true, true) == BargeInGate::Result::Drop);
    }
    assert(barge.feed(900.0f, 80.0f, true, true, true, true) == BargeInGate::Result::TriggerBargeIn);
    // Subsequent playback frames stay unlocked until playback ends.
    assert(barge.feed(100.0f, 80.0f, true, true, true, true) == BargeInGate::Result::Pass);
    assert(barge.feed(100.0f, 80.0f, false, true, true, true) == BargeInGate::Result::Pass);
    assert(!barge.latched);

    // AI mic mute guard: block spontaneous mute on unrelated chatter, allow explicit request or unmute.
    assert(should_allow_ai_mic_mute(false, "", ""));
    assert(!should_allow_ai_mic_mute(true, "", ""));
    assert(!should_allow_ai_mic_mute(true, "хватит говорить", "включи микроволновку"));
    assert(should_allow_ai_mic_mute(true, "Выключи МИКРОФОН пожалуйста", ""));
    assert(should_allow_ai_mic_mute(true, "", "mute the mic"));

    // AI persona/name/voice guards: block spontaneous switching on misheard names or chatter.
    assert(!should_allow_ai_persona_switch("", ""));
    assert(!should_allow_ai_persona_switch("Алиса включи свет", "Лиза привет"));
    assert(should_allow_ai_persona_switch("Смени персонажа на Джарвиса", ""));
    assert(should_allow_ai_persona_switch("", "позови Алису"));
    assert(should_allow_ai_persona_switch("Переключись на Макса", ""));
    assert(!should_allow_ai_rename("", ""));
    assert(!should_allow_ai_rename("Алиса, ты Полина?", "Вот как разрешили"));
    assert(should_allow_ai_rename("Тебя теперь зовут Пятница", ""));
    assert(should_allow_ai_rename("", "смени имя на Джарвис"));
    assert(!should_allow_ai_voice_change("Погромче пожалуйста", "Лиза"));
    assert(should_allow_ai_voice_change("Поменяй голос на мужской", ""));

    // Wake-word interruption requires VQE audio during Speaking/Thinking,
    // without depending on an idle-mic silence window.
    assert(!should_allow_wake_interrupt(false, true));
    assert(!should_allow_wake_interrupt(true, false));
    assert(should_allow_wake_interrupt(true, true));

    // Bounding initial audioStreamEnd baseline keeps a 900 ms pre-roll ring from letting
    // the wake-word utterance itself immediately close the turn before user speech.
    assert(initial_live_audio_end_ms(10000, false, 900) == 10000);
    assert(initial_live_audio_end_ms(10000, true, 900) == 9550);
    assert(initial_live_audio_end_ms(10000, true, 300) == 9700);
    assert(initial_live_audio_end_ms(10000, true, -100) == 10000);

    // During a wake chime (not a TTS/media reply), playback_active stays false so
    // the opening syllables of a continuous command ("включи...") pass cleanly even
    // when free_barge_in=false and advance voice activity immediately.
    BargeInGate chime_gate;
    assert(chime_gate.feed(140.0f, 50.0f, false, true, true, false) == BargeInGate::Result::Pass);
    assert(should_update_live_voice_ms(140.0f, 50.0f, false) == true);

    // Local reply feedback policy: "screen" shows text silently on normal commands,
    // plays an alert chime on unclear/error phrases, while "clips"/"tts" select audio mode.
    assert(is_local_unclear_or_error_answer("Не расслышала команду.") == true);
    assert(is_local_unclear_or_error_answer("Локально доступны громкость, таймеры, музыка с колонки, заметки и устройства Zigbee.") == true);
    assert(is_local_unclear_or_error_answer("Уточните длительность таймера.") == true);
    assert(is_local_unclear_or_error_answer("Таймер на 5 мин") == false);
    assert(is_local_unclear_or_error_answer("Громкость 35%") == false);
    assert(is_local_unclear_or_error_answer("Нет таймеров") == false);

    assert(decide_local_reply_action("screen", true, true) == LocalReplyAction::ScreenOnly);
    assert(decide_local_reply_action("screen", false, false) == LocalReplyAction::ScreenOnly);
    assert(decide_local_reply_action("screen", false, true) == LocalReplyAction::ScreenWithAlertChime);
    assert(decide_local_reply_action("", false, true) == LocalReplyAction::ScreenWithAlertChime);
    assert(decide_local_reply_action("clips", false, false) == LocalReplyAction::SpeakClips);
    assert(decide_local_reply_action("clips", true, false) == LocalReplyAction::ScreenOnly);
    assert(decide_local_reply_action("tts", false, false) == LocalReplyAction::SpeakTts);
    assert(decide_local_reply_action("tts", false, true) == LocalReplyAction::SpeakTts);

    return 0;
}
