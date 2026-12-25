#pragma once

#include "config.hpp"
#include "net/http_client.hpp"
#include "utils/json_min.hpp"
#include "utils/text.hpp"

#include <atomic>
#include <cmath>
#include <string>

namespace openstation {

struct HaResult {
    json::Value body = json::Value::make_obj();
    int http_status = 200;
};

inline bool ha_is_supported_domain(const std::string& domain, bool include_assistant_domains) {
    static const char* kUiDomains[] = {
        "light", "switch", "fan", "cover", "climate", "vacuum",
        "media_player", "scene", "script", "sensor", "binary_sensor"
    };
    for (const char* d : kUiDomains) {
        if (domain == d) return true;
    }
    if (include_assistant_domains) {
        static const char* kExtraDomains[] = {
            "automation", "input_boolean", "button", "lock", "humidifier", "water_heater"
        };
        for (const char* d : kExtraDomains) {
            if (domain == d) return true;
        }
    }
    return false;
}

inline bool ha_charset_ok(const std::string& s, bool allow_dot_digits) {
    if (s.empty() || s.size() > 128) return false;
    for (char ch : s) {
        bool ok = (ch >= 'a' && ch <= 'z') || ch == '_' ||
                  (allow_dot_digits && ((ch >= '0' && ch <= '9') || ch == '.'));
        if (!ok) return false;
    }
    return true;
}

inline std::string ha_utf8_lower(const std::string& s) {
    std::string out;
    out.reserve(s.size());
    size_t i = 0;
    while (i < s.size()) {
        unsigned char c = static_cast<unsigned char>(s[i]);
        if (c < 0x80) {
            if (c >= 'A' && c <= 'Z') out.push_back(static_cast<char>(c - 'A' + 'a'));
            else out.push_back(static_cast<char>(c));
            ++i;
            continue;
        }
        // Decode 2-byte UTF-8 Cyrillic (А-Я: U+0410..U+042F, Ё: U+0401)
        if ((c == 0xD0 || c == 0xD1) && i + 1 < s.size()) {
            unsigned char c2 = static_cast<unsigned char>(s[i + 1]);
            uint32_t cp = ((static_cast<uint32_t>(c) & 0x1Fu) << 6) | (static_cast<uint32_t>(c2) & 0x3Fu);
            if (cp == 0x0401u) cp = 0x0451u; // Ё -> ё
            else if (cp >= 0x0410u && cp <= 0x042Fu) cp += 0x20u; // А..Я -> а..я
            out.push_back(static_cast<char>(0xC0u | (cp >> 6)));
            out.push_back(static_cast<char>(0x80u | (cp & 0x3Fu)));
            i += 2;
            continue;
        }
        out.push_back(static_cast<char>(c));
        ++i;
    }
    return out;
}

inline bool ha_contains_ci(const std::string& haystack, const std::string& needle_lower) {
    if (needle_lower.empty()) return true;
    return ha_utf8_lower(haystack).find(needle_lower) != std::string::npos;
}

inline std::string ha_trim_copy(const std::string& s) {
    size_t b = 0;
    while (b < s.size() && (s[b] == ' ' || s[b] == '\t' || s[b] == '\r' || s[b] == '\n')) ++b;
    size_t e = s.size();
    while (e > b && (s[e - 1] == ' ' || s[e - 1] == '\t' || s[e - 1] == '\r' || s[e - 1] == '\n')) --e;
    return s.substr(b, e - b);
}

inline bool ha_assistant_sensor_allowed(const std::string& domain, const std::string& dc, bool has_explicit_filter) {
    if (has_explicit_filter) return true;
    if (domain == "sensor") {
        return dc == "temperature" || dc == "humidity" || dc == "illuminance" ||
               dc == "battery" || dc == "power" || dc == "energy";
    }
    if (domain == "binary_sensor") {
        return dc == "door" || dc == "window" || dc == "motion" ||
               dc == "occupancy" || dc == "presence" || dc == "smoke" || dc == "gas" || dc == "moisture";
    }
    return true;
}

inline bool ha_parse_entities(const std::string& raw_body,
                              bool body_truncated,
                              const std::string& domain_filter,
                              const std::string& query_filter,
                              bool for_assistant,
                              size_t max_items,
                              json::Value& out_entities,
                              size_t& out_total_matched,
                              std::string& out_error,
                              std::string& out_detail) {
    out_entities = json::Value::make_arr();
    out_total_matched = 0;
    out_error.clear();
    out_detail.clear();

    json::Value states;
    if (!json::Parser::parse(raw_body, states) || !states.is_arr()) {
        out_error = "bad_response";
        out_detail = body_truncated ? "response too large" : "";
        return false;
    }

    const std::string dfilt = ha_utf8_lower(ha_trim_copy(domain_filter));
    const std::string qfilt = ha_utf8_lower(ha_trim_copy(query_filter));
    const bool has_explicit_filter = !dfilt.empty() || !qfilt.empty();

    for (const auto& st : states.arr_val) {
        const auto* eid = st.get("entity_id");
        if (!eid || !eid->is_str()) continue;
        std::string id = eid->as_str();
        size_t dot = id.find('.');
        if (dot == std::string::npos) continue;
        std::string domain = id.substr(0, dot);
        if (!ha_is_supported_domain(domain, for_assistant)) continue;
        if (!dfilt.empty() && ha_utf8_lower(domain) != dfilt) continue;

        static const json::Value kEmptyObj = json::Value::make_obj();
        const json::Value* attrs = st.get("attributes");
        if (!attrs || !attrs->is_obj()) attrs = &kEmptyObj;
        auto attr_str = [&](const char* k) {
            const auto* x = attrs->get(k);
            return (x && x->is_str()) ? x->as_str() : std::string();
        };

        std::string dc = attr_str("device_class");
        if (!for_assistant) {
            if (domain == "sensor" && dc != "temperature" && dc != "humidity") continue;
            if (domain == "binary_sensor" && dc != "door" && dc != "window" && dc != "motion") continue;
        } else {
            if (!ha_assistant_sensor_allowed(domain, dc, has_explicit_filter)) continue;
        }

        std::string friendly = attr_str("friendly_name");
        std::string name = friendly.empty() ? id : friendly;
        std::string area = attr_str("area");
        if (area.empty()) area = attr_str("area_id");

        if (!qfilt.empty()) {
            if (!ha_contains_ci(id, qfilt) &&
                !ha_contains_ci(name, qfilt) &&
                !ha_contains_ci(area, qfilt) &&
                !ha_contains_ci(domain, qfilt) &&
                !ha_contains_ci(dc, qfilt)) {
                continue;
            }
        }

        ++out_total_matched;
        if (max_items > 0 && out_entities.arr_val.size() >= max_items) continue;

        json::Value e = json::Value::make_obj();
        e["entity_id"] = json::Value::make_str(id);
        e["domain"] = json::Value::make_str(domain);
        e["name"] = json::Value::make_str(name);
        e["state"] = json::Value::make_str(st.get("state") ? st.get("state")->as_str() : "");
        e["area"] = json::Value::make_str(area);
        if (const auto* b = attrs->get("brightness"); domain == "light" && b && b->is_num()) {
            e["brightness_pct"] = json::Value::make_int(std::lround(b->as_double(0.0) / 255.0 * 100.0));
        }
        if (domain == "climate") {
            if (const auto* t = attrs->get("temperature"); t && t->is_num()) {
                e["temperature"] = json::Value::make_num(t->as_double(0.0));
            }
            if (const auto* ct = attrs->get("current_temperature"); ct && ct->is_num()) {
                e["current_temperature"] = json::Value::make_num(ct->as_double(0.0));
            }
        }
        std::string unit = attr_str("unit_of_measurement");
        if (!unit.empty()) e["unit"] = json::Value::make_str(unit);
        e["device_class"] = json::Value::make_str(dc);
        out_entities.push(std::move(e));
    }
    return true;
}

inline HaResult ha_make_error(const std::string& code, const std::string& detail, int http_status) {
    HaResult r;
    r.http_status = http_status;
    r.body["ok"] = json::Value::make_bool(false);
    r.body["error"] = json::Value::make_str(code);
    if (!detail.empty()) r.body["detail"] = json::Value::make_str(detail);
    return r;
}

inline bool ha_validate_config(const HomeAssistantConfig& ha, HaResult& err_out) {
    if (ha.url.empty() || ha.token.empty()) {
        err_out = ha_make_error("not_configured", "Home Assistant URL or token is empty", 200);
        return false;
    }
    if (ha.url.rfind("http://", 0) != 0 && ha.url.rfind("https://", 0) != 0) {
        err_out = ha_make_error("bad_url", "homeAssistant.url must start with http:// or https://", 200);
        return false;
    }
    return true;
}

inline std::string ha_normalized_base_url(const std::string& url) {
    std::string base = url;
    while (!base.empty() && base.back() == '/') base.pop_back();
    return base;
}

template <typename HttpFn>
inline HaResult ha_fetch_states_with(const HomeAssistantConfig& ha,
                                     HttpFn&& http_fn,
                                     const std::string& domain_filter = "",
                                     const std::string& query_filter = "",
                                     bool for_assistant = false,
                                     size_t max_items = 0,
                                     const std::atomic<bool>* abort_req = nullptr) {
    HaResult cfg_err;
    if (!ha_validate_config(ha, cfg_err)) return cfg_err;

    HttpClientRequest hreq;
    hreq.method = "GET";
    hreq.url = ha_normalized_base_url(ha.url) + "/api/states";
    hreq.timeout_ms = 5000;
    hreq.max_redirects = 0; // never forward the bearer token elsewhere
    hreq.max_body_bytes = 4 * 1024 * 1024;
    hreq.abort_req = abort_req;
    hreq.headers["Authorization"] = "Bearer " + ha.token;
    hreq.headers["Accept"] = "application/json";

    HttpClientResponse hres = http_fn(hreq);
    if (!hres.ok) return ha_make_error("network", hres.error, 502);
    if (hres.status_code == 401 || hres.status_code == 403) return ha_make_error("unauthorized", "", 502);
    if (hres.status_code < 200 || hres.status_code >= 300) {
        return ha_make_error("http_" + std::to_string(hres.status_code), utf8_prefix(hres.body, 200), 502);
    }

    json::Value ents;
    size_t total_matched = 0;
    std::string perr, pdet;
    if (!ha_parse_entities(hres.body, hres.truncated, domain_filter, query_filter,
                           for_assistant, max_items, ents, total_matched, perr, pdet)) {
        return ha_make_error(perr, pdet, 502);
    }

    HaResult r;
    r.http_status = 200;
    r.body["ok"] = json::Value::make_bool(true);
    if (for_assistant) {
        r.body["totalMatched"] = json::Value::make_int(static_cast<int64_t>(total_matched));
        r.body["truncated"] = json::Value::make_bool(max_items > 0 && total_matched > ents.arr_val.size());
    }
    r.body["entities"] = std::move(ents);
    return r;
}

template <typename HttpFn>
inline HaResult ha_call_service_with(const HomeAssistantConfig& ha,
                                     HttpFn&& http_fn,
                                     const std::string& domain,
                                     const std::string& service,
                                     const std::string& entity_id,
                                     const json::Value* data_obj = nullptr,
                                     bool allow_assistant_domains = false,
                                     const std::atomic<bool>* abort_req = nullptr) {
    HaResult cfg_err;
    if (!ha_validate_config(ha, cfg_err)) return cfg_err;

    if (!(ha_is_supported_domain(domain, allow_assistant_domains) || domain == "homeassistant")) {
        return ha_make_error("domain not allowed", "", 400);
    }
    if (!ha_charset_ok(service, false)) {
        return ha_make_error("invalid service", "", 400);
    }
    if (!ha_charset_ok(entity_id, true) || entity_id.find('.') == std::string::npos) {
        return ha_make_error("invalid entity_id", "", 400);
    }

    json::Value body = json::Value::make_obj();
    if (data_obj && data_obj->is_obj()) body = *data_obj;
    body["entity_id"] = json::Value::make_str(entity_id);

    HttpClientRequest hreq;
    hreq.method = "POST";
    hreq.url = ha_normalized_base_url(ha.url) + "/api/services/" + domain + "/" + service;
    hreq.body = body.dump(-1);
    hreq.timeout_ms = 5000;
    hreq.max_redirects = 0; // never forward the bearer token elsewhere
    hreq.max_body_bytes = 512 * 1024;
    hreq.abort_req = abort_req;
    hreq.headers["Authorization"] = "Bearer " + ha.token;
    hreq.headers["Accept"] = "application/json";
    hreq.headers["Content-Type"] = "application/json";

    HttpClientResponse hres = http_fn(hreq);
    if (!hres.ok) return ha_make_error("network", hres.error, 502);
    if (hres.status_code == 401 || hres.status_code == 403) return ha_make_error("unauthorized", "", 502);
    if (hres.status_code < 200 || hres.status_code >= 300) {
        return ha_make_error("http_" + std::to_string(hres.status_code), utf8_prefix(hres.body, 200), 502);
    }

    HaResult r;
    r.http_status = 200;
    r.body["ok"] = json::Value::make_bool(true);
    r.body["status"] = json::Value::make_int(hres.status_code);
    r.body["domain"] = json::Value::make_str(domain);
    r.body["service"] = json::Value::make_str(service);
    r.body["entity_id"] = json::Value::make_str(entity_id);
    return r;
}

inline std::string ha_url_encode(const std::string& s) {
    std::string out;
    out.reserve(s.size() * 2);
    for (unsigned char c : s) {
        if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') ||
            (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.' || c == '~') {
            out.push_back(static_cast<char>(c));
        } else {
            char buf[8];
            std::snprintf(buf, sizeof(buf), "%%%02X", static_cast<unsigned int>(c));
            out += buf;
        }
    }
    return out;
}

inline std::string ha_time_to_iso(int64_t t) {
    std::time_t tt = static_cast<std::time_t>(t);
    std::tm gbuf{};
#if defined(_WIN32)
    ::gmtime_s(&gbuf, &tt);
#else
    ::gmtime_r(&tt, &gbuf);
#endif
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%04d-%02d-%02dT%02d:%02d:%02dZ",
                  gbuf.tm_year + 1900, gbuf.tm_mon + 1, gbuf.tm_mday,
                  gbuf.tm_hour, gbuf.tm_min, gbuf.tm_sec);
    return buf;
}

inline int64_t ha_parse_time_param(const std::string& param, int default_hours_ago = 24) {
    const int64_t now = static_cast<int64_t>(std::time(nullptr));
    std::string p = ha_utf8_lower(ha_trim_copy(param));
    if (p.empty()) {
        return now - default_hours_ago * 3600;
    }
    if (p == "today") {
        std::time_t tt = static_cast<std::time_t>(now);
        std::tm lbuf{};
#if defined(_WIN32)
        ::localtime_s(&lbuf, &tt);
#else
        ::localtime_r(&tt, &lbuf);
#endif
        lbuf.tm_hour = 0; lbuf.tm_min = 0; lbuf.tm_sec = 0;
        return static_cast<int64_t>(std::mktime(&lbuf));
    }
    if (p == "yesterday") {
        std::time_t tt = static_cast<std::time_t>(now - 86400);
        std::tm lbuf{};
#if defined(_WIN32)
        ::localtime_s(&lbuf, &tt);
#else
        ::localtime_r(&tt, &lbuf);
#endif
        lbuf.tm_hour = 0; lbuf.tm_min = 0; lbuf.tm_sec = 0;
        return static_cast<int64_t>(std::mktime(&lbuf));
    }
    if (p == "1d" || p == "1d_ago" || p == "24h" || p == "24h_ago" || p == "day") {
        return now - 86400;
    }
    if (p == "7d" || p == "7d_ago" || p == "week" || p == "1w") {
        return now - 7 * 86400;
    }
    if (p == "30d" || p == "30d_ago" || p == "month" || p == "1m") {
        return now - 30 * 86400;
    }
    bool all_digits = true;
    for (char c : p) if (c < '0' || c > '9') { all_digits = false; break; }
    if (all_digits && !p.empty()) {
        try {
            int64_t val = std::stoll(p);
            if (val > 1000000000LL) return val;
            if (val > 0 && val <= 8760) return now - val * 3600;
        } catch (...) {}
    }
    return 0;
}

template <typename HttpFn>
inline HaResult ha_fetch_history_with(const HomeAssistantConfig& ha,
                                      HttpFn&& http_fn,
                                      const std::string& entity_id,
                                      const std::string& start_time = "",
                                      const std::string& end_time = "",
                                      int hours = 24,
                                      size_t max_points = 40,
                                      const std::atomic<bool>* abort_req = nullptr) {
    HaResult cfg_err;
    if (!ha_validate_config(ha, cfg_err)) return cfg_err;

    if (!ha_charset_ok(entity_id, true) || entity_id.find('.') == std::string::npos) {
        return ha_make_error("invalid_entity_id", "entity_id must be domain.name", 400);
    }

    std::string start_iso;
    int64_t start_sec = ha_parse_time_param(start_time, hours > 0 ? hours : 24);
    if (start_sec > 0) {
        start_iso = ha_time_to_iso(start_sec);
    } else if (!start_time.empty()) {
        start_iso = start_time;
    } else {
        start_iso = ha_time_to_iso(std::time(nullptr) - (hours > 0 ? hours : 24) * 3600);
    }

    std::string url = ha_normalized_base_url(ha.url) + "/api/history/period/" + start_iso +
                      "?filter_entity_id=" + ha_url_encode(entity_id) + "&minimal_response=1&no_attributes=1";
    if (!end_time.empty()) {
        int64_t end_sec = ha_parse_time_param(end_time, 0);
        std::string end_iso = (end_sec > 0) ? ha_time_to_iso(end_sec) : end_time;
        url += "&end_time=" + ha_url_encode(end_iso);
    }

    HttpClientRequest hreq;
    hreq.method = "GET";
    hreq.url = url;
    hreq.timeout_ms = 7000;
    hreq.max_redirects = 0;
    hreq.max_body_bytes = 2 * 1024 * 1024;
    hreq.abort_req = abort_req;
    hreq.headers["Authorization"] = "Bearer " + ha.token;
    hreq.headers["Accept"] = "application/json";

    HttpClientResponse hres = http_fn(hreq);
    if (!hres.ok) return ha_make_error("network", hres.error, 502);
    if (hres.status_code == 401 || hres.status_code == 403) return ha_make_error("unauthorized", "", 502);
    if (hres.status_code < 200 || hres.status_code >= 300) {
        return ha_make_error("http_" + std::to_string(hres.status_code), utf8_prefix(hres.body, 200), 502);
    }

    json::Value parsed;
    if (!json::Parser::parse(hres.body, parsed) || !parsed.is_arr() || parsed.arr_val.empty()) {
        HaResult r;
        r.http_status = 200;
        r.body["ok"] = json::Value::make_bool(true);
        r.body["entity_id"] = json::Value::make_str(entity_id);
        r.body["count"] = json::Value::make_int(0);
        r.body["message"] = json::Value::make_str("No history records found for specified period");
        return r;
    }

    const json::Value* list = &parsed.arr_val[0];
    if (!list->is_arr()) {
        list = &parsed;
    }

    if (!list->is_arr() || list->arr_val.empty()) {
        HaResult r;
        r.http_status = 200;
        r.body["ok"] = json::Value::make_bool(true);
        r.body["entity_id"] = json::Value::make_str(entity_id);
        r.body["count"] = json::Value::make_int(0);
        r.body["message"] = json::Value::make_str("No state entries found in history");
        return r;
    }

    const auto& entries = list->arr_val;
    size_t count = entries.size();

    double min_val = 1e18, max_val = -1e18, sum_val = 0.0;
    size_t num_count = 0;
    std::string min_time, max_time;
    std::string first_state, last_state;

    json::Value history_arr = json::Value::make_arr();
    size_t step = (count > max_points && max_points > 0) ? (count / max_points) : 1;

    for (size_t i = 0; i < count; ++i) {
        const auto& item = entries[i];
        const auto* st_p = item.get("state");
        std::string st_str = (st_p && st_p->is_str()) ? st_p->as_str() : "";
        const auto* ch_p = item.get("last_changed");
        if (!ch_p) ch_p = item.get("last_updated");
        std::string ch_str = (ch_p && ch_p->is_str()) ? ch_p->as_str() : "";

        if (i == 0) first_state = st_str;
        if (i == count - 1) last_state = st_str;

        char* endptr = nullptr;
        double val = std::strtod(st_str.c_str(), &endptr);
        if (endptr && endptr != st_str.c_str() && *endptr == '\0') {
            if (val < min_val) { min_val = val; min_time = ch_str; }
            if (val > max_val) { max_val = val; max_time = ch_str; }
            sum_val += val;
            ++num_count;
        }

        if (i == 0 || i == count - 1 || (step > 0 && i % step == 0)) {
            json::Value point = json::Value::make_obj();
            point["state"] = json::Value::make_str(st_str);
            if (!ch_str.empty()) point["time"] = json::Value::make_str(ch_str);
            history_arr.push(std::move(point));
        }
    }

    HaResult r;
    r.http_status = 200;
    r.body["ok"] = json::Value::make_bool(true);
    r.body["entity_id"] = json::Value::make_str(entity_id);
    r.body["count"] = json::Value::make_int(static_cast<int64_t>(count));
    r.body["firstState"] = json::Value::make_str(first_state);
    r.body["lastState"] = json::Value::make_str(last_state);

    if (num_count > 0) {
        r.body["isNumeric"] = json::Value::make_bool(true);
        r.body["min"] = json::Value::make_num(min_val);
        r.body["max"] = json::Value::make_num(max_val);
        r.body["avg"] = json::Value::make_num(sum_val / static_cast<double>(num_count));
        r.body["change"] = json::Value::make_num(std::strtod(last_state.c_str(), nullptr) - std::strtod(first_state.c_str(), nullptr));
        if (!min_time.empty()) r.body["minTime"] = json::Value::make_str(min_time);
        if (!max_time.empty()) r.body["maxTime"] = json::Value::make_str(max_time);
    } else {
        r.body["isNumeric"] = json::Value::make_bool(false);
    }

    r.body["history"] = std::move(history_arr);
    return r;
}

template <typename HttpFn>
inline HaResult ha_fetch_statistics_with(const HomeAssistantConfig& ha,
                                        HttpFn&& http_fn,
                                        const std::string& entity_id,
                                        const std::string& period = "day",
                                        const std::string& start_time = "",
                                        const std::string& end_time = "",
                                        const std::atomic<bool>* abort_req = nullptr) {
    int default_hours = 24;
    std::string p = ha_utf8_lower(ha_trim_copy(period));
    if (p == "week" || p == "7d") default_hours = 168;
    else if (p == "month" || p == "30d") default_hours = 720;
    else if (p == "year" || p == "365d") default_hours = 8760;

    HaResult hres = ha_fetch_history_with(ha, http_fn, entity_id, start_time, end_time, default_hours, 60, abort_req);
    if (!hres.body.get("ok") || !hres.body.get("ok")->as_bool(false)) {
        return hres;
    }

    hres.body["period"] = json::Value::make_str(p.empty() ? "day" : p);
    return hres;
}

template <typename HttpFn>
inline HaResult ha_render_template_with(const HomeAssistantConfig& ha,
                                       HttpFn&& http_fn,
                                       const std::string& template_str,
                                       const std::atomic<bool>* abort_req = nullptr) {
    HaResult cfg_err;
    if (!ha_validate_config(ha, cfg_err)) return cfg_err;

    if (template_str.empty()) {
        return ha_make_error("empty_template", "Template string is required", 400);
    }

    json::Value body = json::Value::make_obj();
    body["template"] = json::Value::make_str(template_str);

    HttpClientRequest hreq;
    hreq.method = "POST";
    hreq.url = ha_normalized_base_url(ha.url) + "/api/template";
    hreq.body = body.dump(-1);
    hreq.timeout_ms = 5000;
    hreq.max_redirects = 0;
    hreq.max_body_bytes = 256 * 1024;
    hreq.abort_req = abort_req;
    hreq.headers["Authorization"] = "Bearer " + ha.token;
    hreq.headers["Content-Type"] = "application/json";

    HttpClientResponse hres = http_fn(hreq);
    if (!hres.ok) return ha_make_error("network", hres.error, 502);
    if (hres.status_code == 401 || hres.status_code == 403) return ha_make_error("unauthorized", "", 502);
    if (hres.status_code < 200 || hres.status_code >= 300) {
        return ha_make_error("http_" + std::to_string(hres.status_code), utf8_prefix(hres.body, 200), 502);
    }

    HaResult r;
    r.http_status = 200;
    r.body["ok"] = json::Value::make_bool(true);
    r.body["rendered"] = json::Value::make_str(ha_trim_copy(hres.body));
    return r;
}

template <typename HttpFn>
inline HaResult ha_fire_event_with(const HomeAssistantConfig& ha,
                                  HttpFn&& http_fn,
                                  const std::string& event_type,
                                  const json::Value* data_obj = nullptr,
                                  const std::atomic<bool>* abort_req = nullptr) {
    HaResult cfg_err;
    if (!ha_validate_config(ha, cfg_err)) return cfg_err;

    if (!ha_charset_ok(event_type, false)) {
        return ha_make_error("invalid_event_type", "event_type is invalid", 400);
    }

    json::Value body = json::Value::make_obj();
    if (data_obj && data_obj->is_obj()) body = *data_obj;

    HttpClientRequest hreq;
    hreq.method = "POST";
    hreq.url = ha_normalized_base_url(ha.url) + "/api/events/" + event_type;
    hreq.body = body.dump(-1);
    hreq.timeout_ms = 5000;
    hreq.max_redirects = 0;
    hreq.max_body_bytes = 256 * 1024;
    hreq.abort_req = abort_req;
    hreq.headers["Authorization"] = "Bearer " + ha.token;
    hreq.headers["Content-Type"] = "application/json";

    HttpClientResponse hres = http_fn(hreq);
    if (!hres.ok) return ha_make_error("network", hres.error, 502);
    if (hres.status_code == 401 || hres.status_code == 403) return ha_make_error("unauthorized", "", 502);
    if (hres.status_code < 200 || hres.status_code >= 300) {
        return ha_make_error("http_" + std::to_string(hres.status_code), utf8_prefix(hres.body, 200), 502);
    }

    HaResult r;
    r.http_status = 200;
    r.body["ok"] = json::Value::make_bool(true);
    r.body["event_type"] = json::Value::make_str(event_type);
    r.body["message"] = json::Value::make_str("Event " + event_type + " fired successfully");
    return r;
}

} // namespace openstation
