#include "net/weather_policy.hpp"

#include <cassert>
#include <string>

int main() {
    using namespace openstation;

    // Provider normalization & order
    assert(normalize_weather_provider("") == "auto");
    assert(normalize_weather_provider("unknown") == "auto");
    assert(normalize_weather_provider("open-meteo") == "open_meteo");
    assert(normalize_weather_provider("open_meteo") == "open_meteo");
    assert(normalize_weather_provider("met.no") == "met_no");
    assert(normalize_weather_provider("met_no") == "met_no");
    assert(normalize_weather_provider("wttr.in") == "wttr");
    assert(normalize_weather_provider("wttr") == "wttr");

    {
        auto ord = weather_provider_order("auto");
        assert(ord.size() == 3);
        assert(ord[0] == "open_meteo" && ord[1] == "met_no" && ord[2] == "wttr");
    }
    {
        auto ord = weather_provider_order("met_no");
        assert(ord.size() == 1 && ord[0] == "met_no");
    }
    {
        auto ord = weather_provider_order("wttr");
        assert(ord.size() == 1 && ord[0] == "wttr");
    }

    // WMO classification & Russian translation
    assert(classify_wmo_code(0) == "clear");
    assert(classify_wmo_code(2) == "partly_cloudy");
    assert(classify_wmo_code(3) == "cloudy");
    assert(classify_wmo_code(45) == "fog");
    assert(classify_wmo_code(61) == "rain");
    assert(classify_wmo_code(73) == "snow");
    assert(classify_wmo_code(95) == "storm");
    assert(std::string(translate_wmo_code_ru(0)) == "ясно");
    assert(std::string(translate_wmo_code_ru(2)) == "переменная облачность");
    assert(std::string(translate_wmo_code_ru(95)) == "гроза");

    // Open-Meteo JSON parsing
    {
        const char* raw = R"({
            "current": {
                "temperature_2m": -4.6,
                "apparent_temperature": -8.2,
                "relative_humidity_2m": 82,
                "surface_pressure": 1012.4,
                "wind_speed_10m": 4.3,
                "weather_code": 71
            },
            "daily": {
                "time": ["2026-12-19", "2026-12-20", "2026-12-21"],
                "weather_code": [71, 3, 0],
                "temperature_2m_min": [-7.1, -5.0, -9.4],
                "temperature_2m_max": [-2.2, 0.4, -3.1]
            }
        })";
        json::Value doc;
        assert(json::Parser::parse(raw, doc));
        json::Value out;
        assert(parse_open_meteo_weather(doc, "Казань", "Россия", true, 3, out));
        assert(out["ok"].as_bool() == true);
        assert(out["provider"].as_str() == "open-meteo");
        assert(out["city"].as_str() == "Казань");
        assert(out["stationLocation"].as_bool() == true);
        auto& cur = out["current"];
        assert(cur["tempNum"].as_int() == -5);
        assert(cur["tempC"].as_str() == "-5");
        assert(cur["feelsLikeNum"].as_int() == -8);
        assert(cur["humidityPct"].as_str() == "82");
        assert(cur["conditionCode"].as_str() == "snow");
        assert(cur["condition"].as_str() == "снег");
        assert(out["forecast"].arr_val.size() == 3);
        assert(out["forecast"].arr_val[0]["minC"].as_str() == "-7");
        assert(out["forecast"].arr_val[0]["maxC"].as_str() == "-2");
        assert(out["forecast"].arr_val[2]["conditionCode"].as_str() == "clear");
    }

    // Retry backoff bounds
    assert(weather_refresh_retry_sec(1, 30) == 30);
    assert(weather_refresh_retry_sec(2, 30) == 60);
    assert(weather_refresh_retry_sec(3, 30) == 120);
    assert(weather_refresh_retry_sec(4, 30) == 240);
    assert(weather_refresh_retry_sec(5, 30) == 300);
    assert(weather_refresh_retry_sec(10, 1) == 60);

    return 0;
}
