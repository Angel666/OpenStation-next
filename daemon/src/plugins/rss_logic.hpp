#pragma once

#include <algorithm>
#include <cctype>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <set>
#include <string>
#include <vector>

#include "utils/json_min.hpp"
#include "utils/text.hpp"

namespace openstation {
namespace rss {

struct Source {
    std::string id;
    std::string name;
    std::string url;
    bool enabled = true;
    bool builtin = false;
};

struct Item {
    std::string title;
    std::string summary;
    std::string link;
    std::string source_id;
    std::string source_name;
    std::string pub_date;
    int64_t pub_ts = 0;
};

struct SourceStatus {
    std::string id;
    std::string name;
    bool ok = false;
    int item_count = 0;
    std::string error;
    int64_t updated_at = 0;
};

struct Settings {
    int refresh_min = 15;
    int max_items_per_source = 8;
    int max_total_items = 24;
    bool show_source = true;
    std::string ticker_speed = "normal"; // slow | normal | fast
    std::vector<Source> sources;
};

inline std::string trim_copy(std::string s) {
    while (!s.empty() && std::isspace(static_cast<unsigned char>(s.back()))) s.pop_back();
    size_t i = 0;
    while (i < s.size() && std::isspace(static_cast<unsigned char>(s[i]))) ++i;
    if (i > 0) s.erase(0, i);
    return s;
}

inline std::string lower_ascii(std::string s) {
    for (char& c : s) c = static_cast<char>(std::tolower(static_cast<unsigned char>(c)));
    return s;
}

inline bool is_valid_feed_url(const std::string& raw) {
    const std::string s = trim_copy(raw);
    if (s.size() < 10 || s.size() > 512) return false;
    const std::string low = lower_ascii(s);
    if (low.rfind("http://", 0) != 0 && low.rfind("https://", 0) != 0) return false;
    for (unsigned char c : s) {
        if (c <= 0x20 || c == 0x7f || c == '"' || c == '<' || c == '>') return false;
    }
    const size_t host_start = low.find("://") + 3;
    const size_t host_end = low.find_first_of("/?#", host_start);
    const std::string host = low.substr(host_start, host_end == std::string::npos ? std::string::npos : host_end - host_start);
    return !host.empty() && host.find('.') != std::string::npos;
}

inline std::string sanitize_source_id(const std::string& raw) {
    std::string out;
    out.reserve(raw.size());
    for (unsigned char c : raw) {
        if (c >= 'a' && c <= 'z') out.push_back(static_cast<char>(c));
        else if (c >= 'A' && c <= 'Z') out.push_back(static_cast<char>(std::tolower(c)));
        else if ((c >= '0' && c <= '9') || c == '-' || c == '_') out.push_back(static_cast<char>(c));
    }
    if (out.size() > 48) out.resize(48);
    return out;
}

inline std::string host_from_url(const std::string& url) {
    const size_t sc = url.find("://");
    if (sc == std::string::npos) return "";
    const size_t start = sc + 3;
    const size_t end = url.find_first_of("/?#:@", start);
    std::string h = url.substr(start, end == std::string::npos ? std::string::npos : end - start);
    if (h.rfind("www.", 0) == 0 && h.size() > 4) h = h.substr(4);
    return h;
}

inline std::vector<Source> default_sources() {
    return {
        {"lenta", "Lenta.ru", "https://lenta.ru/rss/news", true, true},
        {"ria", "РИА Новости", "https://ria.ru/export/rss2/archive/index.xml", true, true},
        {"habr", "Хабр", "https://habr.com/ru/rss/news/?fl=ru", true, true},
        {"tass", "ТАСС", "https://tass.ru/rss/v2.xml", false, true},
        {"kommersant", "Коммерсантъ", "https://www.kommersant.ru/RSS/news.xml", false, true},
        {"3dnews", "3DNews", "https://3dnews.ru/news/rss/", false, true},
    };
}

inline std::string normalize_ticker_speed(const std::string& s) {
    const std::string low = lower_ascii(trim_copy(s));
    if (low == "slow" || low == "fast") return low;
    return "normal";
}

inline json::Value source_to_json(const Source& src) {
    json::Value o = json::Value::make_obj();
    o["id"] = json::Value::make_str(src.id);
    o["name"] = json::Value::make_str(src.name);
    o["url"] = json::Value::make_str(src.url);
    o["enabled"] = json::Value::make_bool(src.enabled);
    o["builtin"] = json::Value::make_bool(src.builtin);
    return o;
}

inline std::vector<Source> parse_sources_json(const json::Value& arr, bool fallback_to_defaults = true) {
    std::vector<Source> out;
    if (!arr.is_arr()) {
        return fallback_to_defaults ? default_sources() : out;
    }
    std::set<std::string> seen_ids;
    std::set<std::string> seen_urls;
    for (const auto& it : arr.arr_val) {
        if (!it.is_obj()) continue;
        std::string url = trim_copy(it.get("url") ? it.get("url")->as_str() : "");
        if (!is_valid_feed_url(url)) continue;
        const std::string low_url = lower_ascii(url);
        if (!seen_urls.insert(low_url).second) continue;

        std::string id = sanitize_source_id(it.get("id") ? it.get("id")->as_str() : "");
        if (id.empty()) id = "src_" + std::to_string(out.size() + 1);
        while (!seen_ids.insert(id).second) {
            id += "_";
        }
        std::string name = trim_copy(it.get("name") ? it.get("name")->as_str() : "");
        if (name.empty()) name = host_from_url(url);
        if (name.empty()) name = id;
        name = utf8_prefix(utf8_sanitize(name), 64);

        Source s;
        s.id = id;
        s.name = name;
        s.url = url;
        s.enabled = it.get("enabled") ? it.get("enabled")->as_bool(true) : true;
        s.builtin = it.get("builtin") ? it.get("builtin")->as_bool(false) : false;
        out.push_back(std::move(s));
        if (out.size() >= 30) break;
    }
    if (out.empty() && fallback_to_defaults) return default_sources();
    return out;
}

inline Settings default_settings() {
    Settings s;
    s.sources = default_sources();
    return s;
}

inline Settings settings_from_json(const json::Value& obj, const Settings& base = default_settings()) {
    Settings s = base;
    if (s.sources.empty()) s.sources = default_sources();
    if (!obj.is_obj()) return s;
    if (const auto* v = obj.get("refreshMin")) s.refresh_min = std::clamp(v->as_int(s.refresh_min), 5, 240);
    if (const auto* v = obj.get("maxItemsPerSource")) {
        s.max_items_per_source = std::clamp(v->as_int(s.max_items_per_source), 1, 25);
    }
    if (const auto* v = obj.get("maxTotalItems")) {
        s.max_total_items = std::clamp(v->as_int(s.max_total_items), 5, 60);
    }
    if (const auto* v = obj.get("showSource")) s.show_source = v->as_bool(s.show_source);
    if (const auto* v = obj.get("tickerSpeed")) s.ticker_speed = normalize_ticker_speed(v->as_str(s.ticker_speed));
    if (const auto* v = obj.get("sources"); v && v->is_arr()) {
        // Explicit empty array clears sources only if caller intentionally passed [] -> keep defaults if empty
        // unless allowEmpty isn't needed; fall back to empty list if array is explicitly empty?
        // Better: preserve an explicit empty list so user can remove all or reset.
        s.sources = parse_sources_json(*v, /*fallback_to_defaults=*/false);
    }
    return s;
}

inline json::Value settings_to_json(const Settings& s) {
    json::Value o = json::Value::make_obj();
    o["refreshMin"] = json::Value::make_int(s.refresh_min);
    o["maxItemsPerSource"] = json::Value::make_int(s.max_items_per_source);
    o["maxTotalItems"] = json::Value::make_int(s.max_total_items);
    o["showSource"] = json::Value::make_bool(s.show_source);
    o["tickerSpeed"] = json::Value::make_str(normalize_ticker_speed(s.ticker_speed));
    json::Value arr = json::Value::make_arr();
    for (const auto& src : s.sources) arr.push(source_to_json(src));
    o["sources"] = std::move(arr);
    return o;
}

inline std::string cp_to_utf8(uint32_t cp) {
    std::string out;
    if (cp <= 0x7F) {
        out.push_back(static_cast<char>(cp));
    } else if (cp <= 0x7FF) {
        out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0xFFFF) {
        out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    } else if (cp <= 0x10FFFF) {
        out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
        out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
    }
    return out;
}

inline std::string cp1251_to_utf8(const std::string& in) {
    static constexpr uint16_t kUpper[128] = {
        0x0402, 0x0403, 0x201A, 0x0453, 0x201E, 0x2026, 0x2020, 0x2021,
        0x20AC, 0x2030, 0x0409, 0x2039, 0x040A, 0x040C, 0x040B, 0x040F,
        0x0452, 0x2018, 0x2019, 0x201C, 0x201D, 0x2022, 0x2013, 0x2014,
        0x0020, 0x2122, 0x0459, 0x203A, 0x045A, 0x045C, 0x045B, 0x045F,
        0x00A0, 0x040E, 0x045E, 0x0408, 0x00A4, 0x0490, 0x00A6, 0x00A7,
        0x0401, 0x00A9, 0x0404, 0x00AB, 0x00AC, 0x00AD, 0x00AE, 0x0407,
        0x00B0, 0x00B1, 0x0406, 0x0456, 0x0491, 0x00B5, 0x00B6, 0x00B7,
        0x0451, 0x2116, 0x0454, 0x00BB, 0x0458, 0x0405, 0x0455, 0x0457,
        0x0410, 0x0411, 0x0412, 0x0413, 0x0414, 0x0415, 0x0416, 0x0417,
        0x0418, 0x0419, 0x041A, 0x041B, 0x041C, 0x041D, 0x041E, 0x041F,
        0x0420, 0x0421, 0x0422, 0x0423, 0x0424, 0x0425, 0x0426, 0x0427,
        0x0428, 0x0429, 0x042A, 0x042B, 0x042C, 0x042D, 0x042E, 0x042F,
        0x0430, 0x0431, 0x0432, 0x0433, 0x0434, 0x0435, 0x0436, 0x0437,
        0x0438, 0x0439, 0x043A, 0x043B, 0x043C, 0x043D, 0x043E, 0x043F,
        0x0440, 0x0441, 0x0442, 0x0443, 0x0444, 0x0445, 0x0446, 0x0447,
        0x0448, 0x0449, 0x044A, 0x044B, 0x044C, 0x044D, 0x044E, 0x044F
    };
    std::string out;
    out.reserve(in.size() * 2);
    for (unsigned char c : in) {
        if (c < 0x80) out.push_back(static_cast<char>(c));
        else out += cp_to_utf8(kUpper[c - 128]);
    }
    return out;
}

inline std::string ensure_feed_utf8(const std::string& raw, const std::string& content_type = "") {
    if (utf8_is_valid(raw)) return raw;
    const std::string ct = lower_ascii(content_type);
    const std::string head = lower_ascii(raw.substr(0, std::min<size_t>(512, raw.size())));
    if (ct.find("1251") != std::string::npos ||
        head.find("windows-1251") != std::string::npos ||
        head.find("cp1251") != std::string::npos) {
        return cp1251_to_utf8(raw);
    }
    // Fallback for Cyrillic feeds missing explicit charset declaration.
    return utf8_sanitize(cp1251_to_utf8(raw));
}

inline std::string decode_entities(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    size_t i = 0;
    while (i < in.size()) {
        if (in[i] == '&') {
            const size_t semi = in.find(';', i + 1);
            if (semi != std::string::npos && semi - i <= 12) {
                const std::string ent = in.substr(i + 1, semi - i - 1);
                const std::string low = lower_ascii(ent);
                if (low == "amp") { out += '&'; i = semi + 1; continue; }
                if (low == "lt") { out += '<'; i = semi + 1; continue; }
                if (low == "gt") { out += '>'; i = semi + 1; continue; }
                if (low == "quot") { out += '"'; i = semi + 1; continue; }
                if (low == "apos" || low == "#39") { out += '\''; i = semi + 1; continue; }
                if (low == "nbsp") { out += ' '; i = semi + 1; continue; }
                if (low == "mdash") { out += "\xE2\x80\x94"; i = semi + 1; continue; }
                if (low == "ndash") { out += "\xE2\x80\x93"; i = semi + 1; continue; }
                if (low == "laquo") { out += "\xC2\xAB"; i = semi + 1; continue; }
                if (low == "raquo") { out += "\xC2\xBB"; i = semi + 1; continue; }
                if (low == "hellip") { out += "\xE2\x80\xA6"; i = semi + 1; continue; }
                if (!ent.empty() && ent[0] == '#') {
                    uint32_t cp = 0;
                    if (ent.size() > 1 && (ent[1] == 'x' || ent[1] == 'X')) {
                        cp = static_cast<uint32_t>(std::strtoul(ent.c_str() + 2, nullptr, 16));
                    } else {
                        cp = static_cast<uint32_t>(std::strtoul(ent.c_str() + 1, nullptr, 10));
                    }
                    if (cp > 0 && cp <= 0x10FFFF) {
                        out += cp_to_utf8(cp);
                        i = semi + 1;
                        continue;
                    }
                }
            }
        }
        out.push_back(in[i++]);
    }
    return out;
}

inline std::string strip_cdata(std::string s) {
    s = trim_copy(std::move(s));
    for (;;) {
        const size_t a = s.find("<![CDATA[");
        if (a == std::string::npos) break;
        const size_t b = s.find("]]>", a + 9);
        if (b == std::string::npos) {
            s = s.substr(0, a) + s.substr(a + 9);
            break;
        }
        s = s.substr(0, a) + s.substr(a + 9, b - (a + 9)) + s.substr(b + 3);
    }
    return trim_copy(std::move(s));
}

inline std::string strip_html_tags(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    bool in_tag = false;
    bool prev_space = true;
    for (size_t i = 0; i < in.size(); ++i) {
        const char c = in[i];
        if (!in_tag && c == '<') {
            in_tag = true;
            if (!prev_space) {
                out.push_back(' ');
                prev_space = true;
            }
            continue;
        }
        if (in_tag) {
            if (c == '>') in_tag = false;
            continue;
        }
        if (c == '\r' || c == '\n' || c == '\t' || c == ' ') {
            if (!prev_space) {
                out.push_back(' ');
                prev_space = true;
            }
        } else {
            out.push_back(c);
            prev_space = false;
        }
    }
    return trim_copy(std::move(out));
}

inline std::string strip_html_blocks(const std::string& in) {
    // Strip HTML comments and non-article blocks (<script>, <style>, <noscript>, <svg>, <nav>, <header>, <footer>, <aside>).
    std::string out;
    out.reserve(in.size());
    const std::string low = lower_ascii(in);
    size_t i = 0;
    while (i < in.size()) {
        if (in.compare(i, 4, "<!--") == 0) {
            const size_t end = in.find("-->", i + 4);
            if (end == std::string::npos) break;
            i = end + 3;
            continue;
        }
        if (low[i] == '<') {
            static const char* kSkipTags[] = {
                "script", "style", "noscript", "svg", "nav", "header", "footer", "aside", "form"
            };
            bool skipped = false;
            for (const char* tag : kSkipTags) {
                const size_t tlen = std::strlen(tag);
                if (low.compare(i + 1, tlen, tag) == 0) {
                    const size_t after = i + 1 + tlen;
                    const char next = after < low.size() ? low[after] : '\0';
                    if (next == '>' || next == ' ' || next == '\t' || next == '\r' || next == '\n' || next == '/') {
                        const std::string close_pat = std::string("</") + tag + ">";
                        const size_t close_pos = low.find(close_pat, after);
                        if (close_pos != std::string::npos) {
                            i = close_pos + close_pat.size();
                        } else {
                            const size_t gt = low.find('>', after);
                            i = (gt == std::string::npos) ? in.size() : gt + 1;
                        }
                        out.push_back(' ');
                        skipped = true;
                        break;
                    }
                }
            }
            if (skipped) continue;
        }
        out.push_back(in[i++]);
    }
    return out;
}

inline std::string html_to_paragraphs_raw(const std::string& in) {
    std::string out;
    out.reserve(in.size());
    bool in_tag = false;
    std::string tag_buf;
    bool prev_space = true;
    int newline_run = 2; // suppress leading newlines

    auto push_newlines = [&](int count) {
        while (!out.empty() && out.back() == ' ') out.pop_back();
        while (newline_run < count) {
            out.push_back('\n');
            ++newline_run;
        }
        prev_space = true;
    };

    for (size_t i = 0; i < in.size(); ++i) {
        const char c = in[i];
        if (!in_tag && c == '<') {
            in_tag = true;
            tag_buf.clear();
            continue;
        }
        if (in_tag) {
            if (c == '>') {
                in_tag = false;
                const std::string low_tag = lower_ascii(trim_copy(tag_buf));
                if (!low_tag.empty()) {
                    const bool is_close = (low_tag[0] == '/');
                    size_t start = is_close ? 1 : 0;
                    while (start < low_tag.size() && std::isspace(static_cast<unsigned char>(low_tag[start]))) ++start;
                    size_t end = start;
                    while (end < low_tag.size() && !std::isspace(static_cast<unsigned char>(low_tag[end])) && low_tag[end] != '/') {
                        ++end;
                    }
                    const std::string name = low_tag.substr(start, end - start);
                    if (!is_close && name == "br") {
                        push_newlines(1);
                    } else if (!is_close && name == "hr") {
                        push_newlines(2);
                    } else if (is_close && (name == "p" || name == "div" || name == "li" || name == "blockquote" ||
                                            name == "tr" || name == "h1" || name == "h2" || name == "h3" ||
                                            name == "h4" || name == "h5" || name == "h6")) {
                        push_newlines(2);
                    } else if (!prev_space && newline_run == 0) {
                        out.push_back(' ');
                        prev_space = true;
                    }
                }
            } else if (tag_buf.size() < 256) {
                tag_buf.push_back(c);
            }
            continue;
        }
        if (c == '\r' || c == '\n' || c == '\t' || c == ' ') {
            if (!prev_space && newline_run == 0) {
                out.push_back(' ');
                prev_space = true;
            }
        } else {
            out.push_back(c);
            prev_space = false;
            newline_run = 0;
        }
    }
    while (!out.empty() && (out.back() == ' ' || out.back() == '\n')) out.pop_back();
    return out;
}

inline std::string clean_xml_paragraphs(const std::string& raw, size_t max_bytes) {
    std::string s = strip_cdata(raw);
    s = decode_entities(s);
    s = strip_html_blocks(s);
    s = html_to_paragraphs_raw(s);
    s = decode_entities(s);

    std::string norm;
    norm.reserve(s.size());
    bool prev_space = true;
    int newline_run = 2;
    for (unsigned char c : s) {
        if (c == '\n') {
            while (!norm.empty() && norm.back() == ' ') norm.pop_back();
            if (newline_run < 2) {
                norm.push_back('\n');
                ++newline_run;
            }
            prev_space = true;
        } else if (c == '\r' || c == '\t' || c == ' ') {
            if (!prev_space && newline_run == 0) {
                norm.push_back(' ');
                prev_space = true;
            }
        } else if (c < 0x20 || c == 0x7f) {
            continue;
        } else {
            norm.push_back(static_cast<char>(c));
            prev_space = false;
            newline_run = 0;
        }
    }
    while (!norm.empty() && (norm.back() == ' ' || norm.back() == '\n')) norm.pop_back();
    return utf8_prefix(utf8_sanitize(norm), max_bytes);
}

inline std::string clean_xml_text(const std::string& raw, size_t max_bytes) {
    // Decode entities twice to turn "&lt;p&gt;Text&lt;/p&gt;" from RSS descriptions into clean text.
    std::string s = strip_cdata(raw);
    s = decode_entities(s);
    s = strip_html_tags(s);
    s = decode_entities(s);
    // Collapse any spaces introduced by second decode pass.
    std::string collapsed;
    collapsed.reserve(s.size());
    bool prev_space = true;
    for (unsigned char c : s) {
        if (c == '\r' || c == '\n' || c == '\t' || c == ' ') {
            if (!prev_space) {
                collapsed.push_back(' ');
                prev_space = true;
            }
        } else if (c < 0x20 || c == 0x7f) {
            continue;
        } else {
            collapsed.push_back(static_cast<char>(c));
            prev_space = false;
        }
    }
    return utf8_prefix(utf8_sanitize(trim_copy(std::move(collapsed))), max_bytes);
}

inline bool has_sentence_punctuation(const std::string& s) {
    if (s.find('.') != std::string::npos ||
        s.find('!') != std::string::npos ||
        s.find('?') != std::string::npos) {
        return true;
    }
    return s.find("\xE2\x80\xA6") != std::string::npos; // UTF-8 ellipsis
}

inline std::string find_article_body_in_json(const json::Value& v) {
    if (v.is_obj()) {
        if (const auto* body = v.get("articleBody"); body && body->is_str() && !body->str_val.empty()) {
            return body->str_val;
        }
        for (const auto& kv : v.obj_val) {
            std::string found = find_article_body_in_json(kv.second);
            if (!found.empty()) return found;
        }
    } else if (v.is_arr()) {
        for (const auto& item : v.arr_val) {
            std::string found = find_article_body_in_json(item);
            if (!found.empty()) return found;
        }
    }
    return "";
}

inline std::string extract_json_ld_article_body(const std::string& html, const std::string& low_html) {
    size_t pos = 0;
    while (pos < low_html.size()) {
        const size_t start = low_html.find("<script", pos);
        if (start == std::string::npos) break;
        const size_t gt = low_html.find('>', start);
        if (gt == std::string::npos) break;
        const size_t end = low_html.find("</script>", gt + 1);
        if (end == std::string::npos) break;
        const std::string open_tag = low_html.substr(start, gt - start + 1);
        if (open_tag.find("ld+json") != std::string::npos) {
            json::Value parsed;
            if (json::Parser::parse(html.substr(gt + 1, end - (gt + 1)), parsed)) {
                const std::string body = find_article_body_in_json(parsed);
                if (!body.empty()) return clean_xml_paragraphs(body, 6000);
            }
        }
        pos = end + 9;
    }
    return "";
}

inline std::string extract_meta_description(const std::string& html, const std::string& low_html) {
    auto read_attr = [](const std::string& tag, const std::string& low_tag, const char* attr) -> std::string {
        const std::string pat = std::string(attr) + "=";
        size_t pos = 0;
        while (pos < low_tag.size()) {
            const size_t p = low_tag.find(pat, pos);
            if (p == std::string::npos) return "";
            if (p > 0 && !std::isspace(static_cast<unsigned char>(low_tag[p - 1]))) {
                pos = p + pat.size();
                continue;
            }
            size_t vstart = p + pat.size();
            if (vstart >= tag.size()) return "";
            const char q = tag[vstart];
            if (q != '"' && q != '\'') {
                pos = vstart;
                continue;
            }
            ++vstart;
            const size_t vend = tag.find(q, vstart);
            if (vend == std::string::npos) return "";
            return trim_copy(tag.substr(vstart, vend - vstart));
        }
        return "";
    };

    std::string best;
    size_t pos = 0;
    while (pos < low_html.size()) {
        const size_t start = low_html.find("<meta", pos);
        if (start == std::string::npos) break;
        const size_t after = start + 5;
        if (after < low_html.size() &&
            !std::isspace(static_cast<unsigned char>(low_html[after]))) {
            pos = after;
            continue;
        }
        const size_t gt = low_html.find('>', after);
        if (gt == std::string::npos) break;
        const std::string tag = html.substr(start, gt - start + 1);
        const std::string low_tag = low_html.substr(start, gt - start + 1);
        const std::string prop = lower_ascii(read_attr(tag, low_tag, "property"));
        const std::string name = lower_ascii(read_attr(tag, low_tag, "name"));
        if (prop == "og:description" || name == "description" || name == "twitter:description") {
            const std::string content = clean_xml_text(read_attr(tag, low_tag, "content"), 1200);
            if (content.size() > best.size()) best = content;
        }
        pos = gt + 1;
    }
    return best;
}

inline std::vector<std::string> collect_article_paragraphs(const std::string& html_scope) {
    const std::string low = lower_ascii(html_scope);
    std::vector<std::string> out;
    std::set<std::string> seen;

    auto push_clean_blocks = [&](const std::string& raw_block) {
        const std::string cleaned = clean_xml_paragraphs(raw_block, 2400);
        if (cleaned.empty()) return;
        size_t start = 0;
        while (start < cleaned.size()) {
            const size_t nl = cleaned.find("\n\n", start);
            const std::string para = trim_copy(nl == std::string::npos
                                                   ? cleaned.substr(start)
                                                   : cleaned.substr(start, nl - start));
            if (para.size() >= 35 && has_sentence_punctuation(para)) {
                const std::string low_p = ascii_and_ru_lower(para);
                if (low_p.find("cookie") == std::string::npos &&
                    seen.insert(para).second) {
                    out.push_back(para);
                }
            }
            if (nl == std::string::npos) break;
            start = nl + 2;
        }
    };

    size_t pos = 0;
    while (pos < low.size()) {
        const size_t p_pos = low.find("<p", pos);
        const size_t d_pos = low.find("<div", pos);
        if (p_pos == std::string::npos && d_pos == std::string::npos) break;

        if (p_pos != std::string::npos && (d_pos == std::string::npos || p_pos < d_pos)) {
            const size_t after = p_pos + 2;
            if (after < low.size() &&
                low[after] != '>' &&
                !std::isspace(static_cast<unsigned char>(low[after]))) {
                pos = after;
                continue;
            }
            const size_t gt = low.find('>', after);
            if (gt == std::string::npos) break;
            if (gt > after && low[gt - 1] == '/') {
                pos = gt + 1;
                continue;
            }
            const size_t end = low.find("</p>", gt + 1);
            if (end == std::string::npos) {
                pos = gt + 1;
                continue;
            }
            push_clean_blocks(html_scope.substr(gt + 1, end - (gt + 1)));
            pos = end + 4;
        } else {
            const size_t after = d_pos + 4;
            if (after < low.size() &&
                low[after] != '>' &&
                !std::isspace(static_cast<unsigned char>(low[after]))) {
                pos = after;
                continue;
            }
            const size_t gt = low.find('>', after);
            if (gt == std::string::npos) break;
            const std::string open_tag = low.substr(d_pos, gt - d_pos + 1);
            const bool is_text_div =
                open_tag.find("article__text") != std::string::npos ||
                open_tag.find("topic-body__content-text") != std::string::npos ||
                open_tag.find("article_text") != std::string::npos ||
                open_tag.find("article-body") != std::string::npos ||
                open_tag.find("entry-content") != std::string::npos;
            if (!is_text_div) {
                pos = gt + 1;
                continue;
            }
            // Match balanced <div>...</div> so nested <div> tags don't cut off the block early.
            int depth = 1;
            size_t scan = gt + 1;
            size_t close_pos = std::string::npos;
            while (scan < low.size() && depth > 0) {
                const size_t next_open = low.find("<div", scan);
                const size_t next_close = low.find("</div>", scan);
                if (next_close == std::string::npos) break;
                if (next_open != std::string::npos && next_open < next_close) {
                    const size_t na = next_open + 4;
                    if (na < low.size() && (low[na] == '>' || std::isspace(static_cast<unsigned char>(low[na])))) {
                        ++depth;
                    }
                    scan = na;
                } else {
                    --depth;
                    if (depth == 0) {
                        close_pos = next_close;
                        break;
                    }
                    scan = next_close + 6;
                }
            }
            if (close_pos == std::string::npos) {
                pos = gt + 1;
                continue;
            }
            const std::string inner_low = low.substr(gt + 1, close_pos - (gt + 1));
            // If this container wraps <p> tags, let the <p> branch handle them cleanly;
            // otherwise (e.g. RIA's <div class="article__text">) extract its text directly.
            if (inner_low.find("<p>") != std::string::npos || inner_low.find("<p ") != std::string::npos) {
                pos = gt + 1;
            } else {
                push_clean_blocks(html_scope.substr(gt + 1, close_pos - (gt + 1)));
                pos = close_pos + 6;
            }
        }
    }
    return out;
}

inline std::string join_paragraphs_capped(const std::vector<std::string>& paras, size_t max_bytes) {
    std::string out;
    for (const auto& p : paras) {
        if (out.empty()) {
            if (p.size() <= max_bytes) out = p;
            else out = utf8_prefix(p, max_bytes);
        } else if (out.size() + 2 + p.size() <= max_bytes) {
            out += "\n\n";
            out += p;
        } else {
            break;
        }
    }
    return utf8_sanitize(out);
}

inline std::string extract_html_article_text(const std::string& raw_html,
                                             const std::string& content_type = "",
                                             size_t max_bytes = 6000) {
    if (raw_html.empty()) return "";
    const std::string html = ensure_feed_utf8(raw_html, content_type);
    const std::string low_full = lower_ascii(html);

    const std::string json_ld_body = extract_json_ld_article_body(html, low_full);
    const std::string meta_desc = extract_meta_description(html, low_full);

    const std::string stripped = strip_html_blocks(html);
    const std::string low_stripped = lower_ascii(stripped);

    std::string best_text;
    const size_t art_start = low_stripped.find("<article");
    if (art_start != std::string::npos) {
        const size_t after = art_start + 8;
        if (after < low_stripped.size() &&
            (low_stripped[after] == '>' || std::isspace(static_cast<unsigned char>(low_stripped[after])))) {
            const size_t gt = low_stripped.find('>', after);
            const size_t art_end = (gt != std::string::npos) ? low_stripped.find("</article>", gt + 1) : std::string::npos;
            if (gt != std::string::npos && art_end != std::string::npos) {
                const auto art_paras = collect_article_paragraphs(stripped.substr(gt + 1, art_end - (gt + 1)));
                const std::string art_text = join_paragraphs_capped(art_paras, max_bytes);
                if (art_text.size() >= 120) best_text = art_text;
            }
        }
    }

    if (best_text.empty()) {
        const auto all_paras = collect_article_paragraphs(stripped);
        best_text = join_paragraphs_capped(all_paras, max_bytes);
    }

    if (best_text.size() < 120 && json_ld_body.size() > best_text.size()) {
        best_text = utf8_prefix(json_ld_body, max_bytes);
    }
    if (best_text.size() < 80 && meta_desc.size() > best_text.size()) {
        best_text = utf8_prefix(meta_desc, max_bytes);
    }
    return best_text;
}

// Extract inner text of the first <tag ...>...</tag> (case-insensitive tag name).
inline std::string extract_tag_inner(const std::string& xml,
                                     const std::string& low_xml,
                                     const std::string& tag_lower) {
    const std::string open_pat = "<" + tag_lower;
    size_t pos = 0;
    while (pos < low_xml.size()) {
        const size_t start = low_xml.find(open_pat, pos);
        if (start == std::string::npos) return "";
        const size_t after = start + open_pat.size();
        if (after >= low_xml.size()) return "";
        const char ch = low_xml[after];
        if (ch != '>' && ch != ' ' && ch != '\t' && ch != '\r' && ch != '\n' && ch != '/') {
            pos = after;
            continue;
        }
        const size_t gt = low_xml.find('>', after);
        if (gt == std::string::npos) return "";
        if (gt > after && low_xml[gt - 1] == '/') {
            pos = gt + 1;
            continue;
        }
        const std::string close_pat = "</" + tag_lower + ">";
        const size_t end = low_xml.find(close_pat, gt + 1);
        if (end == std::string::npos) return "";
        return xml.substr(gt + 1, end - (gt + 1));
    }
    return "";
}

inline std::string extract_atom_link_href(const std::string& entry_xml, const std::string& low_xml) {
    size_t pos = 0;
    std::string fallback;
    while (pos < low_xml.size()) {
        const size_t start = low_xml.find("<link", pos);
        if (start == std::string::npos) break;
        const size_t after = start + 5;
        if (after < low_xml.size() &&
            (low_xml[after] == ' ' || low_xml[after] == '\t' || low_xml[after] == '>' || low_xml[after] == '/')) {
            const size_t gt = low_xml.find('>', after);
            if (gt == std::string::npos) break;
            const std::string tag = entry_xml.substr(start, gt - start + 1);
            const std::string low_tag = low_xml.substr(start, gt - start + 1);
            auto read_attr = [&](const char* attr) -> std::string {
                const std::string pat = std::string(attr) + "=";
                const size_t p = low_tag.find(pat);
                if (p == std::string::npos) return "";
                size_t vstart = p + pat.size();
                if (vstart >= tag.size()) return "";
                const char q = tag[vstart];
                if (q != '"' && q != '\'') return "";
                ++vstart;
                const size_t vend = tag.find(q, vstart);
                if (vend == std::string::npos) return "";
                return trim_copy(tag.substr(vstart, vend - vstart));
            };
            const std::string href = decode_entities(read_attr("href"));
            const std::string rel = lower_ascii(read_attr("rel"));
            if (!href.empty()) {
                if (rel.empty() || rel == "alternate") return href;
                if (fallback.empty()) fallback = href;
            }
            pos = gt + 1;
            continue;
        }
        pos = after;
    }
    return fallback;
}

// Portable UTC calendar conversion (Howard Hinnant's civil-from-days inverse) to avoid
// platform/timezone quirks of timegm/mktime.
inline int64_t utc_seconds_from_civil(int year, int month, int day, int hour, int minute, int second) {
    int64_t y = year;
    y -= (month <= 2) ? 1 : 0;
    const int64_t era = (y >= 0 ? y : y - 399) / 400;
    const uint64_t yoe = static_cast<uint64_t>(y - era * 400);
    const uint64_t doy = (153 * static_cast<uint64_t>(month + (month > 2 ? -3 : 9)) + 2) / 5 +
                         static_cast<uint64_t>(day) - 1;
    const uint64_t doe = yoe * 365 + yoe / 4 - yoe / 100 + doy;
    const int64_t days = era * 146097 + static_cast<int64_t>(doe) - 719468;
    return days * 86400 + static_cast<int64_t>(hour) * 3600 + static_cast<int64_t>(minute) * 60 + second;
}

inline int parse_month_abbr(const std::string& m) {
    const std::string low = lower_ascii(m);
    if (low == "jan") return 1;
    if (low == "feb") return 2;
    if (low == "mar") return 3;
    if (low == "apr") return 4;
    if (low == "may") return 5;
    if (low == "jun") return 6;
    if (low == "jul") return 7;
    if (low == "aug") return 8;
    if (low == "sep") return 9;
    if (low == "oct") return 10;
    if (low == "nov") return 11;
    if (low == "dec") return 12;
    return 0;
}

// Parses RFC 2822 ("Sun, 20 Dec 2026 12:30:00 +0300") and ISO 8601 ("2026-12-20T12:30:00+03:00" / "Z").
inline int64_t parse_pub_timestamp(const std::string& raw) {
    std::string s = trim_copy(raw);
    if (s.empty()) return 0;

    // ISO 8601: YYYY-MM-DD[T ]HH:MM[:SS][Z|±HH:MM]
    if (s.size() >= 10 && std::isdigit(static_cast<unsigned char>(s[0])) && s[4] == '-' && s[7] == '-') {
        const int year = std::atoi(s.substr(0, 4).c_str());
        const int month = std::atoi(s.substr(5, 2).c_str());
        const int day = std::atoi(s.substr(8, 2).c_str());
        int hour = 0, minute = 0, second = 0;
        int tz_offset_sec = 0;
        if (s.size() >= 16 && (s[10] == 'T' || s[10] == 't' || s[10] == ' ')) {
            hour = std::atoi(s.substr(11, 2).c_str());
            minute = std::atoi(s.substr(14, 2).c_str());
            size_t pos = 16;
            if (pos < s.size() && s[pos] == ':' && pos + 3 <= s.size()) {
                second = std::atoi(s.substr(pos + 1, 2).c_str());
                pos += 3;
            }
            while (pos < s.size() && (s[pos] == '.' || std::isdigit(static_cast<unsigned char>(s[pos])))) ++pos;
            if (pos < s.size() && (s[pos] == '+' || s[pos] == '-')) {
                const int sign = (s[pos] == '-') ? -1 : 1;
                int tzh = 0, tzm = 0;
                if (pos + 3 <= s.size()) tzh = std::atoi(s.substr(pos + 1, 2).c_str());
                if (pos + 6 <= s.size() && s[pos + 3] == ':') tzm = std::atoi(s.substr(pos + 4, 2).c_str());
                else if (pos + 5 <= s.size()) tzm = std::atoi(s.substr(pos + 3, 2).c_str());
                tz_offset_sec = sign * (tzh * 3600 + tzm * 60);
            }
        }
        if (year >= 1970 && month >= 1 && month <= 12 && day >= 1 && day <= 31) {
            return utc_seconds_from_civil(year, month, day, hour, minute, second) - tz_offset_sec;
        }
    }

    // RFC 2822: optional "Day, ", then "DD Mon YYYY HH:MM[:SS] [TZ]"
    const size_t comma = s.find(',');
    if (comma != std::string::npos) s = trim_copy(s.substr(comma + 1));
    std::vector<std::string> tok;
    size_t i = 0;
    while (i < s.size()) {
        while (i < s.size() && std::isspace(static_cast<unsigned char>(s[i]))) ++i;
        if (i >= s.size()) break;
        size_t j = i;
        while (j < s.size() && !std::isspace(static_cast<unsigned char>(s[j]))) ++j;
        tok.push_back(s.substr(i, j - i));
        i = j;
    }
    if (tok.size() >= 4) {
        const int day = std::atoi(tok[0].c_str());
        const int month = parse_month_abbr(tok[1]);
        int year = std::atoi(tok[2].c_str());
        if (year > 0 && year < 100) year += 2000;
        int hour = 0, minute = 0, second = 0;
        if (tok[3].size() >= 5 && tok[3][2] == ':') {
            hour = std::atoi(tok[3].substr(0, 2).c_str());
            minute = std::atoi(tok[3].substr(3, 2).c_str());
            if (tok[3].size() >= 8 && tok[3][5] == ':') {
                second = std::atoi(tok[3].substr(6, 2).c_str());
            }
        }
        int tz_offset_sec = 0;
        if (tok.size() >= 5) {
            const std::string& tz = tok[4];
            if ((tz[0] == '+' || tz[0] == '-') && tz.size() >= 5) {
                const int sign = (tz[0] == '-') ? -1 : 1;
                const int tzh = std::atoi(tz.substr(1, 2).c_str());
                const int tzm = std::atoi(tz.substr(3, 2).c_str());
                tz_offset_sec = sign * (tzh * 3600 + tzm * 60);
            } else if (lower_ascii(tz) == "msk") {
                tz_offset_sec = 3 * 3600;
            }
        }
        if (year >= 1970 && month >= 1 && month <= 12 && day >= 1 && day <= 31) {
            return utc_seconds_from_civil(year, month, day, hour, minute, second) - tz_offset_sec;
        }
    }
    return 0;
}

inline std::string format_pub_time_short(int64_t ts, const std::string& fallback_raw) {
    if (ts <= 0) return utf8_prefix(utf8_sanitize(trim_copy(fallback_raw)), 24);
    std::time_t tt = static_cast<std::time_t>(ts);
    std::tm tm_val{};
#ifdef _WIN32
    if (::localtime_s(&tm_val, &tt) != 0) return "";
#else
    if (!::localtime_r(&tt, &tm_val)) return "";
#endif
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%02d.%02d %02d:%02d",
                  tm_val.tm_mday, tm_val.tm_mon + 1, tm_val.tm_hour, tm_val.tm_min);
    return std::string(buf);
}

inline std::vector<Item> parse_feed_xml(const std::string& raw_body,
                                        const Source& src,
                                        size_t max_items,
                                        const std::string& content_type = "") {
    std::vector<Item> out;
    if (raw_body.empty() || max_items == 0) return out;
    const std::string xml = ensure_feed_utf8(raw_body, content_type);
    const std::string low = lower_ascii(xml);

    auto parse_block = [&](const std::string& block, bool is_atom) {
        const std::string low_block = lower_ascii(block);
        std::string title = clean_xml_text(extract_tag_inner(block, low_block, "title"), 240);
        if (title.empty()) return;

        std::string summary;
        for (const char* tag : {"yandex:full-text", "full-text", "content:encoded", "description", "summary", "content"}) {
            const std::string cand = clean_xml_paragraphs(extract_tag_inner(block, low_block, tag), 4096);
            if (cand.size() > summary.size()) summary = cand;
        }

        std::string link;
        if (is_atom) link = extract_atom_link_href(block, low_block);
        if (link.empty()) link = clean_xml_text(extract_tag_inner(block, low_block, "link"), 400);
        if (!link.empty() && !is_valid_feed_url(link)) link.clear();

        std::string date_raw = extract_tag_inner(block, low_block, "pubdate");
        if (date_raw.empty()) date_raw = extract_tag_inner(block, low_block, "dc:date");
        if (date_raw.empty()) date_raw = extract_tag_inner(block, low_block, "published");
        if (date_raw.empty()) date_raw = extract_tag_inner(block, low_block, "updated");
        date_raw = clean_xml_text(date_raw, 64);

        Item item;
        item.title = std::move(title);
        item.summary = std::move(summary);
        item.link = std::move(link);
        item.source_id = src.id;
        item.source_name = src.name;
        item.pub_ts = parse_pub_timestamp(date_raw);
        item.pub_date = format_pub_time_short(item.pub_ts, date_raw);
        out.push_back(std::move(item));
    };

    // RSS 2.0 / RDF <item>
    size_t pos = 0;
    while (out.size() < max_items) {
        const size_t start = low.find("<item", pos);
        if (start == std::string::npos) break;
        const size_t after = start + 5;
        if (after < low.size() && low[after] != '>' && !std::isspace(static_cast<unsigned char>(low[after]))) {
            pos = after;
            continue;
        }
        const size_t end = low.find("</item>", after);
        if (end == std::string::npos) break;
        parse_block(xml.substr(start, end + 7 - start), false);
        pos = end + 7;
    }

    // Atom <entry> fallback
    if (out.empty()) {
        pos = 0;
        while (out.size() < max_items) {
            const size_t start = low.find("<entry", pos);
            if (start == std::string::npos) break;
            const size_t after = start + 6;
            if (after < low.size() && low[after] != '>' && !std::isspace(static_cast<unsigned char>(low[after]))) {
                pos = after;
                continue;
            }
            const size_t end = low.find("</entry>", after);
            if (end == std::string::npos) break;
            parse_block(xml.substr(start, end + 8 - start), true);
            pos = end + 8;
        }
    }

    return out;
}

inline std::vector<Item> merge_and_sort_items(std::vector<Item> items, size_t max_total) {
    // Stable sort newest-first; items without timestamps stay at the end in source order.
    std::stable_sort(items.begin(), items.end(), [](const Item& a, const Item& b) {
        if (a.pub_ts != b.pub_ts) return a.pub_ts > b.pub_ts;
        return false;
    });

    std::vector<Item> out;
    out.reserve(std::min(items.size(), max_total));
    std::set<std::string> seen_titles;
    for (auto& it : items) {
        const std::string key = ascii_and_ru_lower(trim_copy(it.title));
        if (key.empty() || !seen_titles.insert(key).second) continue;
        out.push_back(std::move(it));
        if (out.size() >= max_total) break;
    }
    return out;
}

inline json::Value item_to_json(const Item& it) {
    json::Value o = json::Value::make_obj();
    o["title"] = json::Value::make_str(it.title);
    o["summary"] = json::Value::make_str(it.summary);
    o["link"] = json::Value::make_str(it.link);
    o["sourceId"] = json::Value::make_str(it.source_id);
    o["sourceName"] = json::Value::make_str(it.source_name);
    o["pubDate"] = json::Value::make_str(it.pub_date);
    o["pubTs"] = json::Value::make_int(it.pub_ts);
    return o;
}

inline std::vector<Item> items_from_json(const json::Value& arr) {
    std::vector<Item> out;
    if (!arr.is_arr()) return out;
    for (const auto& v : arr.arr_val) {
        if (!v.is_obj()) continue;
        Item it;
        it.title = v.get("title") ? v.get("title")->as_str() : "";
        if (it.title.empty()) continue;
        it.summary = v.get("summary") ? v.get("summary")->as_str() : "";
        it.link = v.get("link") ? v.get("link")->as_str() : "";
        it.source_id = v.get("sourceId") ? v.get("sourceId")->as_str() : "";
        it.source_name = v.get("sourceName") ? v.get("sourceName")->as_str() : "";
        it.pub_date = v.get("pubDate") ? v.get("pubDate")->as_str() : "";
        it.pub_ts = v.get("pubTs") ? v.get("pubTs")->as_i64(0) : 0;
        out.push_back(std::move(it));
    }
    return out;
}

inline json::Value status_to_json(const SourceStatus& st) {
    json::Value o = json::Value::make_obj();
    o["id"] = json::Value::make_str(st.id);
    o["name"] = json::Value::make_str(st.name);
    o["ok"] = json::Value::make_bool(st.ok);
    o["itemCount"] = json::Value::make_int(st.item_count);
    o["error"] = json::Value::make_str(st.error);
    o["updatedAt"] = json::Value::make_int(st.updated_at);
    return o;
}

} // namespace rss
} // namespace openstation
