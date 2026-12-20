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

    // Live command confirmation policy:
    // - Info/query tools and unknown tools always classify as InfoOrChat.
    {
        json::Value empty_args = json::Value::make_obj();
        for (const char* info_tool : {"get_weather", "web_search", "fetch_url", "http_request",
                                      "ha_get_states", "zigbee_list_devices", "list_apps",
                                      "system_info", "get_device_status", "check_safety_alerts",
                                      "list_personas", "shell_exec", "adb_exec", "stop_assistant",
                                      "unknown_custom_tool"}) {
            assert(classify_live_tool(info_tool, empty_args) == LiveToolRole::InfoOrChat);
        }

        auto make_cmd = [](const char* cmd) {
            json::Value v = json::Value::make_obj();
            v["command"] = json::Value::make_str(cmd);
            return v;
        };

        // adb_exec / shell_exec action commands must classify as Action so liveCommandReply works
        // in agent mode (e.g. launching TV channels / movies / apps or pressing remote keys).
        const char* action_cmds[] = {
            "am start -a android.media.action.MEDIA_PLAY_FROM_SEARCH -p com.iptv.televizor -e android.media.extra.SEARCH_QUERY \"СТС\"",
            "/system/bin/am force-stop com.iptv.televizor",
            "am start -n com.google.android.youtube.tv/.MainActivity && sleep 1 && input keyevent 23",
            "monkey -p com.netflix.ninja -c android.intent.category.LAUNCHER 1",
            "settings put system screen_brightness 120",
            "svc bluetooth enable",
            "pm clear com.example.app"
        };
        for (const char* cmd : action_cmds) {
            assert(classify_live_tool("adb_exec", make_cmd(cmd)) == LiveToolRole::Action);
            assert(classify_live_tool("shell_exec", make_cmd(cmd)) == LiveToolRole::Action);
        }
        assert(classify_live_tool("adb_exec", make_cmd(
                   "adb shell am start -n com.tv.torwall/.SearchMoviesActivity --es query \"Человек-паук новый день\"")) == LiveToolRole::Action);
        assert(classify_live_tool("adb_exec", make_cmd(
                   "adb -s localhost:5555 shell input keyevent 3")) == LiveToolRole::Action);

        // Read-only / diagnostic adb_exec and shell_exec commands stay InfoOrChat so Gemini answers by voice.
        const char* info_cmds[] = {
            "dumpsys audio",
            "adb shell settings list system",
            "logcat -d -t 50",
            "dumpsys audio | grep foo",
            "ls -la /data",
            "pm list packages -3",
            "getprop ro.build.version.release",
            "adb devices",
            "adb shell",
            "am start -n com.foo/.Bar && dumpsys activity top"
        };
        for (const char* cmd : info_cmds) {
            assert(classify_live_tool("adb_exec", make_cmd(cmd)) == LiveToolRole::InfoOrChat);
            assert(classify_live_tool("shell_exec", make_cmd(cmd)) == LiveToolRole::InfoOrChat);
        }

        assert(format_live_tool_summary(
                   "adb_exec",
                   make_cmd("am start -a android.media.action.MEDIA_PLAY_FROM_SEARCH -p com.iptv.televizor -e android.media.extra.SEARCH_QUERY \"СТС\""),
                   json::Value::make_obj()) == "Запуск: СТС");
        assert(format_live_tool_summary(
                   "adb_exec",
                   make_cmd("adb shell am start -n com.tv.torwall/.SearchMoviesActivity --es query \"Человек-паук новый день\""),
                   json::Value::make_obj()) == "Запуск: Человек-паук новый день");
        assert(format_live_tool_summary(
                   "adb_exec",
                   make_cmd("am start -n com.google.android.youtube.tv/.MainActivity"),
                   json::Value::make_obj()) == "Запущено");
        assert(format_live_tool_summary(
                   "adb_exec",
                   make_cmd("am force-stop com.iptv.televizor"),
                   json::Value::make_obj()) == "Приложение закрыто");
        assert(format_live_tool_summary(
                   "shell_exec",
                   make_cmd("input keyevent 3"),
                   json::Value::make_obj()) == "Команда выполнена");
        assert(format_live_tool_summary(
                   "adb_exec",
                   make_cmd("settings put system screen_brightness 120"),
                   json::Value::make_obj()) == "Настройка применена");

        json::Value list_args = json::Value::make_obj();
        list_args["action"] = json::Value::make_str("list");
        assert(classify_live_tool("manage_timer", list_args) == LiveToolRole::InfoOrChat);
        assert(classify_live_tool("manage_timer", empty_args) == LiveToolRole::InfoOrChat);
        assert(classify_live_tool("manage_apps", list_args) == LiveToolRole::InfoOrChat);
        assert(classify_live_tool("manage_memory", list_args) == LiveToolRole::InfoOrChat);
        assert(classify_live_tool("radio_control", list_args) == LiveToolRole::InfoOrChat);

        json::Value search_args = json::Value::make_obj();
        search_args["action"] = json::Value::make_str("search");
        assert(classify_live_tool("radio_control", search_args) == LiveToolRole::InfoOrChat);

        json::Value status_args = json::Value::make_obj();
        status_args["action"] = json::Value::make_str("status");
        assert(classify_live_tool("bluetooth_control", status_args) == LiveToolRole::InfoOrChat);
        assert(classify_live_tool("plugin_dsp", status_args) == LiveToolRole::InfoOrChat);

        json::Value restart_args = json::Value::make_obj();
        restart_args["action"] = json::Value::make_str("restart_daemon");
        assert(classify_live_tool("device_power", restart_args) == LiveToolRole::InfoOrChat);

        assert(classify_live_tool("draw_led_icon", empty_args) == LiveToolRole::VisualDecorator);

        json::Value set_args = json::Value::make_obj();
        set_args["action"] = json::Value::make_str("set");
        assert(classify_live_tool("manage_timer", set_args) == LiveToolRole::Action);
        json::Value launch_args = json::Value::make_obj();
        launch_args["action"] = json::Value::make_str("launch");
        assert(classify_live_tool("manage_apps", launch_args) == LiveToolRole::Action);
        json::Value play_args = json::Value::make_obj();
        play_args["action"] = json::Value::make_str("play");
        assert(classify_live_tool("radio_control", play_args) == LiveToolRole::Action);
        json::Value wake_args = json::Value::make_obj();
        wake_args["action"] = json::Value::make_str("screen_wake");
        assert(classify_live_tool("device_power", wake_args) == LiveToolRole::Action);
        for (const char* act_tool : {"set_volume", "set_eq_preset", "ha_call_service",
                                     "zigbee_control", "launch_app", "music_control",
                                     "tv_hdmi_cec", "remote_control"}) {
            assert(classify_live_tool(act_tool, empty_args) == LiveToolRole::Action);
        }
    }

    // Decision logic across routing modes, batch composition, and errors.
    assert(decide_live_command_reply("screen", "live", false, true, true, false, true) == LiveCommandReplyAction::ScreenOnly);
    assert(decide_live_command_reply("screen", "hybrid", false, true, true, false, true) == LiveCommandReplyAction::ScreenOnly);
    assert(decide_live_command_reply("screen_chime", "live", false, true, true, false, true) == LiveCommandReplyAction::ScreenWithChime);
    assert(decide_live_command_reply("screen_chime", "hybrid", false, true, true, false, true) == LiveCommandReplyAction::ScreenWithChime);
    assert(decide_live_command_reply("silent", "live", false, true, true, false, true) == LiveCommandReplyAction::Silent);
    assert(decide_live_command_reply("silent", "hybrid", false, true, true, false, true) == LiveCommandReplyAction::Silent);
    assert(decide_live_command_reply("voice", "live", false, true, true, false, true) == LiveCommandReplyAction::SpeakVoice);
    // Offline/pc/cloud or announcements or non-normal styles keep voice.
    assert(decide_live_command_reply("silent", "offline", false, true, true, false, true) == LiveCommandReplyAction::SpeakVoice);
    assert(decide_live_command_reply("silent", "live", true, true, true, false, true) == LiveCommandReplyAction::SpeakVoice);
    assert(decide_live_command_reply("silent", "live", false, false, true, false, true) == LiveCommandReplyAction::SpeakVoice);
    // Mixed info+action, info-only, or failed tool calls always speak.
    assert(decide_live_command_reply("silent", "live", false, true, true, true, true) == LiveCommandReplyAction::SpeakVoice);
    assert(decide_live_command_reply("silent", "live", false, true, false, true, true) == LiveCommandReplyAction::SpeakVoice);
    assert(decide_live_command_reply("silent", "live", false, true, true, false, false) == LiveCommandReplyAction::SpeakVoice);

    // Summary formatting & screen ownership checks.
    {
        json::Value vargs = json::Value::make_obj();
        json::Value vres = json::Value::make_obj();
        vres["volumePercent"] = json::Value::make_int(45);
        assert(format_live_tool_summary("set_volume", vargs, vres) == "Громкость 45%");

        json::Value targs = json::Value::make_obj();
        targs["action"] = json::Value::make_str("set");
        json::Value tres = json::Value::make_obj();
        tres["seconds"] = json::Value::make_int(300);
        assert(format_live_tool_summary("manage_timer", targs, tres) == "Таймер на 5 мин");

        json::Value zargs = json::Value::make_obj();
        zargs["device"] = json::Value::make_str("Лампа");
        zargs["command"] = json::Value::make_str("on");
        assert(format_live_tool_summary("zigbee_control", zargs, json::Value::make_obj()) == "Лампа вкл");

        json::Value aargs = json::Value::make_obj();
        aargs["app"] = json::Value::make_str("YouTube");
        assert(format_live_tool_summary("launch_app", aargs, json::Value::make_obj()) == "YouTube");

        assert(live_tool_owns_led_screen("show_screen_banner") == true);
        assert(live_tool_owns_led_screen("set_led_screen") == true);
        assert(live_tool_owns_led_screen("set_volume") == false);
    }

    // Deferred wake chime policy:
    // - Already paused >= 200 ms at wake detection -> play immediately (0 ms wait).
    // - Active/recent speech at wake detection -> defer chime; cancel if speech continues
    //   past wake + 60 ms or a command is already recognized ("Алиса домой"),
    //   or play once silence >= 200 ms holds ("Алиса ... домой").
    assert(wake_chime_wait_ms(10000, 0) == 0);
    assert(wake_chime_wait_ms(10000, 9750) == 0);
    assert(wake_chime_wait_ms(10000, 9800) == 0);
    assert(wake_chime_wait_ms(10000, 9900) == 100);
    assert(wake_chime_wait_ms(10000, 10000) == 200);
    assert(wake_chime_wait_ms(10000, 10020) == 200);

    assert(decide_deferred_wake_chime(10000, 10040, 9900, false) == DeferredWakeChimeAction::Wait);
    assert(decide_deferred_wake_chime(10000, 10100, 9900, false) == DeferredWakeChimeAction::PlayNow);
    assert(decide_deferred_wake_chime(10000, 10090, 10070, false) == DeferredWakeChimeAction::Cancel);
    assert(decide_deferred_wake_chime(10000, 10120, 9900, true) == DeferredWakeChimeAction::Cancel);
    assert(decide_deferred_wake_chime(10000, 10280, 10050, false) == DeferredWakeChimeAction::Cancel);

    // Local capture endpointing policy
    {
        // Terminal intent finishes after 380ms of stable transcript even if background TV keeps last_word_ms fresh.
        LocalCaptureEndInput term{2000, 1000, 1000, 1950, 1600, true, true};
        assert(decide_local_capture_end(term) == LocalCaptureEnd::TerminalIntent);

        // Before 380ms stability, wait so multi-part utterances aren't clipped.
        term.last_text_change_ms = 1750;
        assert(decide_local_capture_end(term) == LocalCaptureEnd::Continue);

        // Regular non-terminal command finishes after 550ms VAD silence.
        LocalCaptureEndInput vad{2500, 1000, 1000, 1900, 1800, true, false};
        assert(decide_local_capture_end(vad) == LocalCaptureEnd::VadSilence);

        // Chime echo / brief noise before any command word must not prematurely close before 1800ms.
        LocalCaptureEndInput pre_cmd_noise{2200, 1000, 1000, 1550, 0, false, false};
        assert(decide_local_capture_end(pre_cmd_noise) == LocalCaptureEnd::Continue);
        pre_cmd_noise.now_ms = 2850;
        assert(decide_local_capture_end(pre_cmd_noise) == LocalCaptureEnd::VadSilence);

        // Regular command with TV background noise keeping last_word_ms fresh still completes via text_stable after 1100ms.
        LocalCaptureEndInput stable{3000, 1000, 1000, 2950, 1850, true, false};
        assert(decide_local_capture_end(stable) == LocalCaptureEnd::TextStable);

        // Empty wake trigger without speech exits via no_speech at 3200ms.
        LocalCaptureEndInput empty{4250, 1000, 1000, 0, 0, false, false};
        assert(decide_local_capture_end(empty) == LocalCaptureEnd::NoSpeech);

        // Hard ceiling at 9500ms.
        LocalCaptureEndInput maxd{10500, 1000, 1000, 10400, 10300, true, false};
        assert(decide_local_capture_end(maxd) == LocalCaptureEnd::MaxDuration);

        // Offline non-streaming mode (zipformer-ru): VAD endpointing ignores partial text flags.
        LocalCaptureEndInput off_early_listen{1700, 1000, 1000, 1050, 0, false, false, true};
        assert(decide_local_capture_end(off_early_listen) == LocalCaptureEnd::Continue);

        LocalCaptureEndInput off_early_sil{1800, 1000, 1000, 1300, 0, false, false, true};
        assert(decide_local_capture_end(off_early_sil) == LocalCaptureEnd::Continue);

        LocalCaptureEndInput off_term_ignored{1500, 1000, 1000, 1450, 1050, true, true, true};
        assert(decide_local_capture_end(off_term_ignored) == LocalCaptureEnd::Continue);

        LocalCaptureEndInput off_vad{1800, 1000, 1000, 1200, 0, false, false, true};
        assert(decide_local_capture_end(off_vad) == LocalCaptureEnd::VadSilence);

        LocalCaptureEndInput off_empty{4200, 1000, 1000, 0, 0, false, false, true};
        assert(decide_local_capture_end(off_empty) == LocalCaptureEnd::NoSpeech);

        LocalCaptureEndInput off_max{10500, 1000, 1000, 10400, 0, false, false, true};
        assert(decide_local_capture_end(off_max) == LocalCaptureEnd::MaxDuration);
    }

    return 0;
}
