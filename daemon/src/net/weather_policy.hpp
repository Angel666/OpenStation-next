#pragma once

#include "utils/json_min.hpp"

#include <algorithm>
#include <cmath>
#include <string>
#include <string_view>
#include <vector>

namespace openstation {

inline std::string normalize_weather_provider(std::string_view p) {
    if (p == "open_meteo" || p == "open-meteo") return "open_meteo";
    if (p == "met_no" || p == "met.no") return "met_no";
    if (p == "wttr" || p == "wttr.in") return "wttr";
    return "auto";
}

inline std::vector<std::string> weather_provider_order(std::string_view provider) {
    const std::string norm = normalize_weather_provider(provider);
    if (norm == "open_meteo") return {"open_meteo"};
    if (norm == "met_no") return {"met_no"};
    if (norm == "wttr") return {"wttr"};
    return {"open_meteo", "met_no", "wttr"};
}

inline std::string classify_wmo_code(int wmo) {
    if (wmo == 0) return "clear";
    if (wmo == 1 || wmo == 2) return "partly_cloudy";
    if (wmo == 3) return "cloudy";
    if (wmo == 45 || wmo == 48) return "fog";
    if ((wmo >= 51 && wmo <= 67) || (wmo >= 80 && wmo <= 82)) return "rain";
    if ((wmo >= 71 && wmo <= 77) || wmo == 85 || wmo == 86) return "snow";
    if (wmo >= 95 && wmo <= 99) return "storm";
    return "clear";
}

inline const char* translate_wmo_code_ru(int wmo) {
    switch (wmo) {
        case 0: return "ясно";
        case 1: return "малооблачно";
        case 2: return "переменная облачность";
        case 3: return "пасмурно";
        case 45:
        case 48: return "туман";
        case 51:
        case 53:
        case 55: return "морось";
        case 56:
        case 57:
        case 66:
        case 67: return "ледяной дождь";
        case 61:
        case 63: return "дождь";
        case 65: return "сильный дождь";
        case 71:
        case 73:
        case 77: return "снег";
        case 75: return "сильный снег";
        case 80:
        case 81:
        case 82: return "ливень";
        case 85:
        case 86: return "снегопад";
        case 95:
        case 96:
        case 99: return "гроза";
        default: return "ясно";
    }
}

inline bool parse_open_meteo_weather(const json::Value& doc,
                                     const std::string& city_name,
                                     const std::string& country,
                                     bool station_location,
                                     int n_days,
                                     json::Value& out_res) {
    using json::Value;
    const auto* cur = doc.get("current");
    if (!cur || !cur->is_obj()) return false;
    const auto* temp_v = cur->get("temperature_2m");
    if (!temp_v || !temp_v->is_num()) return false;

    const int temp_i = static_cast<int>(std::lround(temp_v->as_double(0.0)));
    const int wmo = cur->get("weather_code") ? cur->get("weather_code")->as_int(0) : 0;
    const std::string cond_code = classify_wmo_code(wmo);
    const std::string cond_desc = translate_wmo_code_ru(wmo);

    out_res = Value::make_obj();
    out_res["ok"] = Value::make_bool(true);
    out_res["provider"] = Value::make_str("open-meteo");
    out_res["city"] = Value::make_str(city_name);
    out_res["stationLocation"] = Value::make_bool(station_location);
    if (!country.empty()) out_res["country"] = Value::make_str(country);

    Value cur_out = Value::make_obj();
    cur_out["tempC"] = Value::make_str(std::to_string(temp_i));
    cur_out["tempNum"] = Value::make_int(temp_i);
    if (const auto* app = cur->get("apparent_temperature"); app && app->is_num()) {
        const int fl = static_cast<int>(std::lround(app->as_double(0.0)));
        cur_out["feelsLikeC"] = Value::make_str(std::to_string(fl));
        cur_out["feelsLikeNum"] = Value::make_int(fl);
    } else {
        cur_out["feelsLikeC"] = Value::make_str(std::to_string(temp_i));
        cur_out["feelsLikeNum"] = Value::make_int(temp_i);
    }
    if (const auto* hum = cur->get("relative_humidity_2m"); hum && hum->is_num()) {
        cur_out["humidityPct"] = Value::make_str(std::to_string(static_cast<int>(std::lround(hum->as_double(0.0)))));
    }
    if (const auto* pr = cur->get("surface_pressure"); pr && pr->is_num()) {
        cur_out["pressureHpa"] = Value::make_num(std::round(pr->as_double(0.0) * 10.0) / 10.0);
    }
    if (const auto* ws = cur->get("wind_speed_10m"); ws && ws->is_num()) {
        cur_out["windMs"] = Value::make_num(std::round(ws->as_double(0.0) * 10.0) / 10.0);
    }
    cur_out["condition"] = Value::make_str(cond_desc);
    cur_out["conditionCode"] = Value::make_str(cond_code);
    out_res["current"] = std::move(cur_out);

    Value fc = Value::make_arr();
    if (const auto* daily = doc.get("daily"); daily && daily->is_obj()) {
        const auto* dates = daily->get("time");
        const auto* mins = daily->get("temperature_2m_min");
        const auto* maxs = daily->get("temperature_2m_max");
        const auto* codes = daily->get("weather_code");
        const size_t avail = (dates && dates->is_arr()) ? dates->arr_val.size() : 0;
        const size_t want = std::min(avail, static_cast<size_t>(std::clamp(n_days, 1, 3)));
        for (size_t i = 0; i < want; ++i) {
            Value item = Value::make_obj();
            item["date"] = Value::make_str(dates->arr_val[i].as_str());
            if (mins && mins->is_arr() && i < mins->arr_val.size() && mins->arr_val[i].is_num()) {
                item["minC"] = Value::make_str(std::to_string(static_cast<int>(std::lround(mins->arr_val[i].as_double(0.0)))));
            }
            if (maxs && maxs->is_arr() && i < maxs->arr_val.size() && maxs->arr_val[i].is_num()) {
                item["maxC"] = Value::make_str(std::to_string(static_cast<int>(std::lround(maxs->arr_val[i].as_double(0.0)))));
            }
            int d_wmo = (codes && codes->is_arr() && i < codes->arr_val.size()) ? codes->arr_val[i].as_int(0) : wmo;
            item["dayCondition"] = Value::make_str(translate_wmo_code_ru(d_wmo));
            item["conditionCode"] = Value::make_str(classify_wmo_code(d_wmo));
            fc.push(std::move(item));
        }
    }
    out_res["forecast"] = std::move(fc);
    return true;
}

inline int weather_refresh_retry_sec(int failed_attempts, int configured_refresh_min) {
    const int base_cap = std::max(30, std::clamp(configured_refresh_min, 1, 1440) * 60);
    const int shift = std::clamp(failed_attempts - 1, 0, 4);
    const int backoff = std::min(300, 30 << shift);
    return std::min(backoff, base_cap);
}

} // namespace openstation
