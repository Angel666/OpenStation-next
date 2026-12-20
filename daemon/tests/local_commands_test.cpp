#include "assistant/local_commands.hpp"
#include <cassert>
#include <cstdio>
#include <sys/stat.h>
#include <unistd.h>

int main() {
    using namespace openstation;
    using namespace openstation::local_voice;
    const auto timer = parse("алиса, поставь таймер на пять минут!", "алиса");
    assert(timer.kind == Kind::Timer && timer.number == 300);
    assert(parse("таймер на 25 часов").kind == Kind::Invalid);
    assert(parse("таймер на ноль секунд").kind == Kind::Invalid);
    assert(parse("сколько осталось на таймере").kind == Kind::Remaining);
    assert(parse("отмени таймер").kind == Kind::CancelTimer);
    assert(parse("громкость двадцать пять процентов").number == 25);
    assert(parse("громкость 0%").kind == Kind::Volume);
    assert(parse("громкость сто").number == 100);
    assert(parse("громкость 101").kind == Kind::Invalid);
    assert(parse("выключи лампу").kind == Kind::ZigbeeOff);
    assert(parse("не выключи лампу").kind == Kind::Unknown);
    assert(parse("включи музыку с колонки").kind == Kind::Library);
    assert(parse("включи из библиотеки кино").text == "кино");
    assert(parse("запомни я люблю зелёный чай").text == "я люблю зелёный чай");
    assert(parse("какая погода завтра").kind == Kind::Unknown);
    for (auto phrase : {"сделай потише","сделай тише","следующий трек"})
        assert(parse(phrase).kind == Kind::Media);
    for (auto addr : {"10.0.0.5:8080","192.168.1.8:1234","172.31.0.8:65535"}) assert(valid_pc(addr));
    for (auto addr : {"example.org:8080","172.32.0.1:8080","192.168.1.8:1234/","192.168.1.8:0",
                      "127.0.0.1:80","10.0.0.1:65536","10.256.0.1:8080"}) assert(!valid_pc(addr));
    DaemonConfig c;
    c.assistant.memory_notes = {"note_only"};
    c.assistant.gemini_api_key = "private_key";
    c.assistant.pc_model = "test_model";
    const auto body = chat_body(c.assistant,"привет").dump(-1);
    assert(body.find("test_model") != body.npos && body.find("привет") != body.npos);
    assert(body.find("note_only") == body.npos && body.find("private_key") == body.npos);
    {
        DaemonConfig test;
        auto& a = test.assistant;
        a.routing="cloud";
        a.cloud_model="test-model";
        a.cloud_api_key="test-key";
        a.gemini_api_key="other-key";
        a.memory_notes={"private-note"};
        HttpClientRequest req;
        assert(make_chat_request(a,"привет",req));
        assert(req.url=="https://api.deepseek.com/chat/completions" && req.verify_tls && req.max_redirects==0);
        assert(req.headers.at("Authorization")=="Bearer test-key" && req.method=="POST");
        for (auto v:{"private-note","other-key","test-key"}) assert(req.body.find(v)==body.npos);
        assert(req.body.find("test-model")!=body.npos);
        json::Value update;
        assert(json::Parser::parse(R"({"assistant":{"cloudProvider":"glm"}})",update));
        test.from_json(update);
        assert(a.cloud_api_key.empty() && !make_chat_request(a,"hi",req));
        a.cloud_api_key="test-key";
        assert(make_chat_request(a,"hi",req) && req.url=="https://api.z.ai/api/paas/v4/chat/completions");
        a.cloud_provider="qwen";
        for (auto v:{"","foo","a.b.cn-beijing","foo@bar.cn-beijing","/test.cn-beijing","x.example"}) {
            a.cloud_workspace=v;
            assert(!make_chat_request(a,"hi",req));
        }
        a.cloud_workspace="ws-test.ap-southeast-1";
        assert(make_chat_request(a,"hi",req) && req.url=="https://ws-test.ap-southeast-1.maas.aliyuncs.com/compatible-mode/v1/chat/completions");
        a.cloud_provider="openai";
        assert(make_chat_request(a,"hi",req) && req.body.find("max_completion_tokens")!=body.npos);
        a.cloud_api_key="bad\r\nvalue";
        assert(!make_chat_request(a,"hi",req));
        a.cloud_api_key="test-key";
        a.routing="pc"; a.pc_model="local"; a.pc_address="192.168.1.12:8000";
        assert(make_chat_request(a,"hi",req) && !req.headers.count("Authorization"));
        a.routing="offline";
        assert(!make_chat_request(a,"hi",req));
        assert(json::Parser::parse(R"({"assistant":{"clearCloudKey":true}})",update));
        test.from_json(update);
        assert(a.cloud_api_key.empty());
    }
    json::Value reply;
    assert(chat_answer(reply).empty());
    assert(json::Parser::parse(R"({"choices":[{"message":{"content":"Привет!"}}]})",reply));
    assert(chat_answer(reply) == "Привет!");
    assert(c.change_listener("create","Маша"));
    assert(c.assistant.memory_notes.empty() && c.to_json().dump(-1).find("note_only")==body.npos);
    assert(!c.change_listener("delete","Общий"));
    assert(!c.change_listener("create","Маша"));
    c.assistant.voice_name="Kore";
    c.assistant.memory_notes={"вторая заметка"};
    c.assistant.routing="offline";
    c.path="listener_test_"+std::to_string(getpid())+".json";
    assert(c.save());
    DaemonConfig d;
    d.path=c.path;
    bool ok=d.load();
    std::remove(c.path.c_str());
    assert(ok && d.assistant.listener=="Маша" && d.assistant.routing=="offline");
    assert(d.change_listener("select","Общий") && d.assistant.memory_notes.at(0)=="note_only");
    assert(d.change_listener("select","Маша") && d.assistant.memory_notes.at(0)=="вторая заметка");
    assert(d.assistant.voice_name=="Kore");
    assert(d.change_listener("select","Общий") && d.change_listener("delete","Маша"));
    assert(!d.change_listener("select","Маша"));

    // Config overwrite protection: malformed JSON or unreadable permissions must block save().
    {
        const std::string corrupt_path = "corrupt_cfg_test_" + std::to_string(getpid()) + ".json";
        FILE* fp = std::fopen(corrupt_path.c_str(), "wb");
        assert(fp != nullptr);
        const char* raw = "{broken_json";
        assert(std::fwrite(raw, 1, 12, fp) == 12);
        std::fclose(fp);

        DaemonConfig bad;
        bad.path = corrupt_path;
        assert(!bad.load());
        assert(bad.save_blocked());
        assert(!bad.save());

        FILE* check = std::fopen(corrupt_path.c_str(), "rb");
        assert(check != nullptr);
        char buf[32]{};
        size_t n = std::fread(buf, 1, sizeof(buf) - 1, check);
        std::fclose(check);
        std::remove(corrupt_path.c_str());
        assert(std::string(buf, n) == raw);
    }

#ifndef _WIN32
    if (geteuid() != 0) {
        const std::string ro_path = "perm_cfg_test_" + std::to_string(getpid()) + ".json";
        DaemonConfig seed;
        seed.path = ro_path;
        seed.assistant.gemini_api_key = "keep_me";
        assert(seed.save());
        assert(chmod(ro_path.c_str(), 0000) == 0);

        DaemonConfig unpriv;
        unpriv.path = ro_path;
        assert(!unpriv.load());
        assert(unpriv.save_blocked());
        assert(!unpriv.save());

        DaemonConfig blind;
        blind.path = ro_path;
        assert(!blind.save());

        chmod(ro_path.c_str(), 0600);
        DaemonConfig verify;
        verify.path = ro_path;
        assert(verify.load() && verify.assistant.gemini_api_key == "keep_me");
        std::remove(ro_path.c_str());
    }
#endif

    // Location weather provider & refresh interval defaults, serialization, and sanitization
    {
        DaemonConfig wcfg;
        assert(wcfg.location.weather_provider == "auto");
        assert(wcfg.location.weather_refresh_min == 30);

        json::Value patch = json::Value::make_obj();
        json::Value loc = json::Value::make_obj();
        loc["weatherProvider"] = json::Value::make_str("open_meteo");
        loc["weatherRefreshMin"] = json::Value::make_int(60);
        patch["location"] = std::move(loc);
        wcfg.from_json(patch);
        wcfg.sanitize_and_validate();
        assert(wcfg.location.weather_provider == "open_meteo");
        assert(wcfg.location.weather_refresh_min == 60);

        json::Value dumped = wcfg.to_json();
        assert(dumped["location"]["weatherProvider"].as_str() == "open_meteo");
        assert(dumped["location"]["weatherRefreshMin"].as_int() == 60);

        // Invalid values fall back safely
        json::Value bad_patch = json::Value::make_obj();
        json::Value bad_loc = json::Value::make_obj();
        bad_loc["weatherProvider"] = json::Value::make_str("bogus_provider");
        bad_loc["weatherRefreshMin"] = json::Value::make_int(-50);
        bad_patch["location"] = std::move(bad_loc);
        wcfg.from_json(bad_patch);
        wcfg.sanitize_and_validate();
        assert(wcfg.location.weather_provider == "auto");
        assert(wcfg.location.weather_refresh_min == 0);
    }

    // Wake prefix stripping for continuous/clipped wake-word ASR transcripts
    {
        assert(strip_wake_prefix("алиса домой", "алиса", true) == "домой");
        assert(strip_wake_prefix("а лиса домой", "алиса", true) == "домой");
        assert(strip_wake_prefix("лиса домой", "алиса", true) == "домой");
        assert(strip_wake_prefix("алис включи свет", "алиса", true) == "включи свет");
        assert(strip_wake_prefix("иса домой", "алиса", true) == "домой");
        assert(strip_wake_prefix("вот алиса домой", "алиса", true) == "домой");
        assert(strip_wake_prefix("вот алиса", "алиса", true).empty());
        assert(strip_wake_prefix("алиса, кто такая алиса", "алиса", true) == "кто такая алиса");
        assert(strip_wake_prefix("алиса", "алиса", true).empty());
        assert(strip_wake_prefix("алиса, включи радио", "алиса", false) == "включи радио");
        assert(strip_wake_prefix("кто такая алиса", "алиса", false) == "кто такая алиса");
        assert(strip_wake_prefix("лиса домой", "алиса", false) == "лиса домой");
        assert(parse("лиса домой", "алиса", true).kind == Kind::Media);
        assert(parse("лиса домой", "алиса", true).media.command == QuickCommand::Home);
        assert(parse("лиса домой", "алиса", false).kind == Kind::Unknown);
        assert(parse("ндекс домой", "яндекс", true).media.command == QuickCommand::Home);
    }

    // Local TV HDMI-CEC voice commands (safe from Zigbee collision and negation)
    {
        assert(parse("алиса, включи телевизор!", "алиса").kind == Kind::TvOn);
        assert(parse("включи тв").kind == Kind::TvOn);
        assert(parse("вруби телек").kind == Kind::TvOn);
        assert(parse("телевизор включи").kind == Kind::TvOn);
        assert(parse("алиса, выключи телевизор!", "алиса").kind == Kind::TvOff);
        assert(parse("отключи тв").kind == Kind::TvOff);
        assert(parse("выруби телик").kind == Kind::TvOff);
        assert(parse("включи телевизо").kind == Kind::TvOn);
        assert(parse("выключи телевизо").kind == Kind::TvOff);
        assert(parse("тв выключи").kind == Kind::TvOff);
        assert(parse("не выключи телевизор").kind == Kind::Unknown);
        const auto lamp = parse("выключи лампу у телевизора");
        assert(lamp.kind == Kind::ZigbeeOff && lamp.text == "лампу у телевизора");
        const auto vstop = parse("останови видео");
        assert(vstop.kind == Kind::Media && vstop.media.command == QuickCommand::VideoStop);

        // Terminal intent classification for instant local capture completion
        assert(is_terminal_local_intent(parse("выключи телевизор")));
        assert(is_terminal_local_intent(parse("включи тв")));
        assert(is_terminal_local_intent(parse("останови видео")));
        assert(is_terminal_local_intent(parse("стоп")));
        assert(is_terminal_local_intent(parse("который час")));
        assert(!is_terminal_local_intent(parse("громкость 20")));
        assert(!is_terminal_local_intent(parse("выключи свет")));
        assert(!is_terminal_local_intent(parse("выключи")));
        assert(!is_terminal_local_intent(parse("включи радио")));
    }
}
