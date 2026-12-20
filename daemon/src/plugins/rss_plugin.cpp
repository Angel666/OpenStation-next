#include "plugins/rss_plugin.hpp"

#include "net/http_client.hpp"
#include "system/station_helpers.hpp"
#include "utils/logger.hpp"

#include <algorithm>
#include <chrono>
#include <ctime>

namespace openstation {
using json::Value;

namespace {

int64_t steady_now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
               std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

int64_t wall_now_s() {
    return static_cast<int64_t>(std::time(nullptr));
}

Value settings_map_to_obj(const std::map<std::string, Value>& m) {
    Value obj = Value::make_obj();
    for (const auto& kv : m) obj[kv.first] = kv.second;
    return obj;
}

void write_settings_to_map(const rss::Settings& s, std::map<std::string, Value>& io_map) {
    Value norm = rss::settings_to_json(s);
    for (const auto& kv : norm.obj_val) io_map[kv.first] = kv.second;
}

} // namespace

RssPlugin::~RssPlugin() { stop_worker(); }

json::Value RssPlugin::manifest_json() const {
    Value m = Value::make_obj();
    m["schemaVersion"] = Value::make_int(2);
    m["apiVersion"] = Value::make_int(3);
    m["id"] = Value::make_str("rss");
    m["name"] = Value::make_str("RSS Новости");
    m["version"] = Value::make_str("1.0.0");
    m["author"] = Value::make_str("OpenStation");
    m["category"] = Value::make_str("Новости");
    m["icon"] = Value::make_str("/sprites/rss.svg");
    m["uiMode"] = Value::make_str("rss");
    m["builtin"] = Value::make_bool(true);
    m["description"] = Value::make_str(
        "Бегущая строка RSS-новостей на главном экране ТВ и управление источниками в веб-пульте.");
    m["assistantHint"] = Value::make_str("Спроси «какие новости» — плагин прочитает свежие заголовки из RSS.");

    Value perms = Value::make_arr();
    for (const char* p : {plugin_perm::kStorageKv, plugin_perm::kNetOutbound, plugin_perm::kHttpRoute}) {
        perms.push(Value::make_str(p));
    }
    m["permissions"] = std::move(perms);

    auto opt = [](const char* key, const char* label, const char* type, const Value& def) {
        Value o = Value::make_obj();
        o["key"] = Value::make_str(key);
        o["label"] = Value::make_str(label);
        o["type"] = Value::make_str(type);
        o["default"] = def;
        return o;
    };
    const rss::Settings defs = rss::default_settings();
    Value def_sources = Value::make_arr();
    for (const auto& src : defs.sources) def_sources.push(rss::source_to_json(src));

    Value schema = Value::make_arr();
    schema.push(opt("refreshMin", "Интервал обновления, мин", "number", Value::make_int(defs.refresh_min)));
    schema.push(opt("maxItemsPerSource", "Новостей с источника", "number", Value::make_int(defs.max_items_per_source)));
    schema.push(opt("maxTotalItems", "Максимум заголовков", "number", Value::make_int(defs.max_total_items)));
    schema.push(opt("showSource", "Показывать источник в строке", "bool", Value::make_bool(defs.show_source)));
    schema.push(opt("tickerSpeed", "Скорость строки (slow|normal|fast)", "text", Value::make_str(defs.ticker_speed)));
    schema.push(opt("sources", "Источники RSS", "json", std::move(def_sources)));
    m["settingsSchema"] = std::move(schema);

    auto action = [](const char* id, const char* label) {
        Value a = Value::make_obj();
        a["id"] = Value::make_str(id);
        a["label"] = Value::make_str(label);
        Value r = Value::make_obj();
        r["type"] = Value::make_str("native");
        a["runner"] = std::move(r);
        return a;
    };
    Value acts = Value::make_arr();
    acts.push(action("refresh", "Обновить ленту сейчас"));
    acts.push(action("add_source", "Добавить источник"));
    acts.push(action("toggle_source", "Вкл/выкл источник"));
    acts.push(action("remove_source", "Удалить источник"));
    acts.push(action("reset_sources", "Сбросить к стандартным"));
    m["actions"] = std::move(acts);

    auto prop = [](const char* type, const char* desc) {
        Value p = Value::make_obj();
        p["type"] = Value::make_str(type);
        p["description"] = Value::make_str(desc);
        return p;
    };
    Value tools = Value::make_arr();
    {
        Value t = Value::make_obj();
        t["name"] = Value::make_str("get_rss_news");
        t["description"] = Value::make_str("Получить свежие заголовки новостей из подключённых RSS-источников.");
        Value params = Value::make_obj();
        params["limit"] = prop("INTEGER", "Сколько заголовков вернуть (по умолчанию 6)");
        t["parameters"] = std::move(params);
        Value r = Value::make_obj();
        r["type"] = Value::make_str("native");
        t["runner"] = std::move(r);
        tools.push(std::move(t));
    }
    m["tools"] = std::move(tools);
    return m;
}

bool RssPlugin::on_init(const std::map<std::string, json::Value>& settings, bool enabled) {
    {
        std::lock_guard<std::mutex> lk(mu_);
        s_ = rss::settings_from_json(settings_map_to_obj(settings), rss::default_settings());
        enabled_ = enabled;
        load_cache_locked();
    }
    if (host_.register_http && !http_registered_) {
        http_registered_ = host_.register_http(
            "GET", "/api/plugins/rss/feed", [this](const HttpRequest& req) { return handle_feed_http(req); });
        if (http_registered_) LOGI("RssPlugin", "Feed route registered at /api/plugins/rss/feed");
    }
    if (host_.register_http && !article_http_registered_) {
        article_http_registered_ = host_.register_http(
            "GET", "/api/plugins/rss/article", [this](const HttpRequest& req) { return handle_article_http(req); });
        if (article_http_registered_) LOGI("RssPlugin", "Article route registered at /api/plugins/rss/article");
    }
    if (enabled) start_worker();
    LOGI("RssPlugin", "Init: enabled=%d sources=%zu refresh=%dmin cached=%zu",
         enabled ? 1 : 0, s_.sources.size(), s_.refresh_min, items_.size());
    return true;
}

void RssPlugin::start_worker() {
    if (worker_.joinable()) return;
    stop_.store(false);
    {
        std::lock_guard<std::mutex> lk(mu_);
        force_poll_ = true;
    }
    worker_ = std::thread(&RssPlugin::worker_loop, this);
}

void RssPlugin::stop_worker() {
    stop_.store(true);
    cv_.notify_all();
    if (worker_.joinable()) worker_.join();
}

void RssPlugin::wake_worker(bool force_poll) {
    {
        std::lock_guard<std::mutex> lk(mu_);
        if (force_poll) force_poll_ = true;
    }
    cv_.notify_all();
}

void RssPlugin::worker_loop() {
    // Brief initial delay after startup so network/DNS settles.
    {
        std::unique_lock<std::mutex> lk(cv_mu_);
        cv_.wait_for(lk, std::chrono::milliseconds(1500), [&] { return stop_.load(); });
    }
    while (!stop_.load()) {
        bool do_poll = false;
        int refresh_min = 15;
        {
            std::lock_guard<std::mutex> lk(mu_);
            refresh_min = std::clamp(s_.refresh_min, 5, 240);
            const int64_t now = steady_now_ms();
            const int64_t interval_ms = static_cast<int64_t>(refresh_min) * 60LL * 1000LL;
            if (enabled_ && (force_poll_ || last_poll_ms_ == 0 || (now - last_poll_ms_) >= interval_ms)) {
                do_poll = true;
                force_poll_ = false;
                last_poll_ms_ = now;
            }
        }
        if (do_poll) {
            poll_once();
        }
        std::unique_lock<std::mutex> lk(cv_mu_);
        cv_.wait_for(lk, std::chrono::seconds(5), [&] {
            if (stop_.load()) return true;
            std::lock_guard<std::mutex> m_lk(mu_);
            return force_poll_;
        });
    }
}

void RssPlugin::poll_once() {
    rss::Settings s;
    {
        std::lock_guard<std::mutex> lk(mu_);
        if (!enabled_) return;
        refreshing_ = true;
        s = s_;
    }

    std::vector<rss::Item> collected;
    std::vector<rss::SourceStatus> statuses;
    const int64_t ts_now = wall_now_s();

    for (const auto& src : s.sources) {
        if (stop_.load()) break;
        if (!src.enabled) continue;

        rss::SourceStatus st;
        st.id = src.id;
        st.name = src.name;
        st.updated_at = ts_now;

        if (!host_.http) {
            st.ok = false;
            st.error = "http недоступен";
            statuses.push_back(std::move(st));
            continue;
        }

        HttpClientRequest req;
        req.url = src.url;
        req.timeout_ms = 8500;
        req.max_redirects = 5;
        req.max_body_bytes = 512 * 1024;
        req.headers["Accept"] = "application/rss+xml, application/atom+xml, application/xml, text/xml;q=0.9, */*;q=0.8";

        HttpClientResponse resp = host_.http(req);
        if (!resp.ok || resp.status_code < 200 || resp.status_code >= 300) {
            st.ok = false;
            st.error = resp.error.empty() ? ("HTTP " + std::to_string(resp.status_code)) : resp.error;
            statuses.push_back(std::move(st));
            continue;
        }

        std::vector<rss::Item> parsed = rss::parse_feed_xml(
            resp.body, src, static_cast<size_t>(s.max_items_per_source), resp.content_type);
        st.ok = !parsed.empty();
        st.item_count = static_cast<int>(parsed.size());
        if (parsed.empty()) {
            st.error = "лента не содержит записей";
        }
        statuses.push_back(std::move(st));
        collected.insert(collected.end(),
                         std::make_move_iterator(parsed.begin()),
                         std::make_move_iterator(parsed.end()));
    }

    std::vector<rss::Item> merged = rss::merge_and_sort_items(
        std::move(collected), static_cast<size_t>(s.max_total_items));

    {
        std::lock_guard<std::mutex> lk(mu_);
        refreshing_ = false;
        // Keep previous cached headlines if all sources transiently failed and there are no enabled successes,
        // unless user disabled all sources.
        const bool any_enabled = std::any_of(s.sources.begin(), s.sources.end(), [](const rss::Source& x) {
            return x.enabled;
        });
        const bool any_ok = std::any_of(statuses.begin(), statuses.end(), [](const rss::SourceStatus& x) {
            return x.ok;
        });
        if (!any_enabled || any_ok || items_.empty()) {
            items_ = std::move(merged);
        }
        statuses_ = std::move(statuses);
        updated_at_ = ts_now;
        save_cache_locked();
    }

    LOGI("RssPlugin", "Poll finished: items=%zu sources=%zu", items_.size(), statuses_.size());
    emit_updated_event();
}

void RssPlugin::save_cache_locked() const {
    if (!host_.kv_set) return;
    Value c = Value::make_obj();
    c["updatedAt"] = Value::make_int(updated_at_);
    Value arr = Value::make_arr();
    for (const auto& it : items_) arr.push(rss::item_to_json(it));
    c["items"] = std::move(arr);
    host_.kv_set("feed_cache", c);
}

void RssPlugin::load_cache_locked() {
    if (!host_.kv_get) return;
    Value c;
    if (!host_.kv_get("feed_cache", c) || !c.is_obj()) return;
    if (const auto* u = c.get("updatedAt")) updated_at_ = u->as_i64(0);
    if (const auto* arr = c.get("items")) {
        items_ = rss::items_from_json(*arr);
    }
}

void RssPlugin::emit_updated_event() const {
    if (!host_.emit_event) return;
    Value payload = Value::make_obj();
    {
        std::lock_guard<std::mutex> lk(mu_);
        payload["enabled"] = Value::make_bool(enabled_);
        payload["itemCount"] = Value::make_int(static_cast<int64_t>(items_.size()));
        payload["updatedAt"] = Value::make_int(updated_at_);
    }
    host_.emit_event("rss_updated", payload);
}

json::Value RssPlugin::feed_payload_locked() const {
    Value out = Value::make_obj();
    out["ok"] = Value::make_bool(true);
    out["enabled"] = Value::make_bool(enabled_);
    out["refreshing"] = Value::make_bool(refreshing_);
    out["updatedAt"] = Value::make_int(updated_at_);
    out["showSource"] = Value::make_bool(s_.show_source);
    out["tickerSpeed"] = Value::make_str(s_.ticker_speed);
    out["refreshMin"] = Value::make_int(s_.refresh_min);

    Value items_arr = Value::make_arr();
    for (const auto& it : items_) items_arr.push(rss::item_to_json(it));
    out["items"] = std::move(items_arr);

    Value st_arr = Value::make_arr();
    for (const auto& st : statuses_) st_arr.push(rss::status_to_json(st));
    out["sourcesStatus"] = std::move(st_arr);

    int enabled_sources = 0;
    for (const auto& src : s_.sources) {
        if (src.enabled) ++enabled_sources;
    }
    out["enabledSourcesCount"] = Value::make_int(enabled_sources);
    out["totalSourcesCount"] = Value::make_int(static_cast<int64_t>(s_.sources.size()));
    return out;
}

json::Value RssPlugin::get_runtime_json() const {
    std::lock_guard<std::mutex> lk(mu_);
    Value rt = feed_payload_locked();
    rt["settings"] = rss::settings_to_json(s_);
    return rt;
}

bool RssPlugin::on_set_enabled(bool enabled, std::string& out_error) {
    {
        std::lock_guard<std::mutex> lk(mu_);
        enabled_ = enabled;
    }
    if (enabled) {
        start_worker();
        wake_worker(true);
    } else {
        stop_worker();
    }
    emit_updated_event();
    out_error.clear();
    return true;
}

bool RssPlugin::on_settings_changed(std::map<std::string, json::Value>& io_settings, std::string& out_error) {
    {
        std::lock_guard<std::mutex> lk(mu_);
        s_ = rss::settings_from_json(settings_map_to_obj(io_settings), s_);
        write_settings_to_map(s_, io_settings);
    }
    wake_worker(true);
    emit_updated_event();
    out_error.clear();
    return true;
}

json::Value RssPlugin::on_action(const std::string& action_id,
                                 const json::Value& args,
                                 std::map<std::string, json::Value>& io_settings) {
    Value out = Value::make_obj();
    if (action_id == "refresh") {
        // Trigger immediate synchronous poll if called directly by user action so UI receives fresh items right away.
        poll_once();
        std::lock_guard<std::mutex> lk(mu_);
        out = feed_payload_locked();
        out["message"] = Value::make_str("Заголовков: " + std::to_string(items_.size()));
        return out;
    }

    if (action_id == "add_source") {
        const std::string url = rss::trim_copy(args.get("url") ? args.get("url")->as_str() : "");
        if (!rss::is_valid_feed_url(url)) {
            out["ok"] = Value::make_bool(false);
            out["error"] = Value::make_str("Укажите корректный http:// или https:// адрес RSS/Atom ленты");
            return out;
        }
        std::string name = rss::trim_copy(args.get("name") ? args.get("name")->as_str() : "");
        if (name.empty()) name = rss::host_from_url(url);
        name = utf8_prefix(utf8_sanitize(name), 64);

        {
            std::lock_guard<std::mutex> lk(mu_);
            if (s_.sources.size() >= 30) {
                out["ok"] = Value::make_bool(false);
                out["error"] = Value::make_str("Максимум 30 источников");
                return out;
            }
            const std::string low_url = rss::lower_ascii(url);
            for (const auto& existing : s_.sources) {
                if (rss::lower_ascii(existing.url) == low_url) {
                    out["ok"] = Value::make_bool(false);
                    out["error"] = Value::make_str("Такой источник уже добавлен");
                    return out;
                }
            }
            std::string base_id = rss::sanitize_source_id(name);
            if (base_id.empty()) base_id = "custom";
            std::string cand_id = "custom_" + base_id;
            int suffix = 1;
            while (std::any_of(s_.sources.begin(), s_.sources.end(),
                               [&](const rss::Source& x) { return x.id == cand_id; })) {
                cand_id = "custom_" + base_id + "_" + std::to_string(++suffix);
            }
            rss::Source src;
            src.id = cand_id;
            src.name = name;
            src.url = url;
            src.enabled = true;
            src.builtin = false;
            s_.sources.push_back(std::move(src));
            write_settings_to_map(s_, io_settings);
        }
        poll_once();
        std::lock_guard<std::mutex> lk(mu_);
        out["ok"] = Value::make_bool(true);
        out["settings"] = rss::settings_to_json(s_);
        out["message"] = Value::make_str("Источник «" + name + "» добавлен");
        return out;
    }

    if (action_id == "toggle_source") {
        const std::string sid = args.get("id") ? args.get("id")->as_str() : "";
        bool found = false;
        bool next_enabled = false;
        {
            std::lock_guard<std::mutex> lk(mu_);
            for (auto& src : s_.sources) {
                if (src.id == sid) {
                    next_enabled = args.get("enabled") ? args.get("enabled")->as_bool(!src.enabled) : !src.enabled;
                    src.enabled = next_enabled;
                    found = true;
                    break;
                }
            }
            if (found) write_settings_to_map(s_, io_settings);
        }
        if (!found) {
            out["ok"] = Value::make_bool(false);
            out["error"] = Value::make_str("Источник не найден");
            return out;
        }
        wake_worker(true);
        emit_updated_event();
        out["ok"] = Value::make_bool(true);
        out["id"] = Value::make_str(sid);
        out["enabled"] = Value::make_bool(next_enabled);
        return out;
    }

    if (action_id == "remove_source") {
        const std::string sid = args.get("id") ? args.get("id")->as_str() : "";
        bool removed = false;
        {
            std::lock_guard<std::mutex> lk(mu_);
            auto it = std::find_if(s_.sources.begin(), s_.sources.end(),
                                   [&](const rss::Source& x) { return x.id == sid; });
            if (it != s_.sources.end()) {
                s_.sources.erase(it);
                removed = true;
                write_settings_to_map(s_, io_settings);
            }
        }
        if (!removed) {
            out["ok"] = Value::make_bool(false);
            out["error"] = Value::make_str("Источник не найден");
            return out;
        }
        wake_worker(true);
        emit_updated_event();
        out["ok"] = Value::make_bool(true);
        out["id"] = Value::make_str(sid);
        return out;
    }

    if (action_id == "reset_sources") {
        {
            std::lock_guard<std::mutex> lk(mu_);
            s_.sources = rss::default_sources();
            write_settings_to_map(s_, io_settings);
        }
        poll_once();
        std::lock_guard<std::mutex> lk(mu_);
        out["ok"] = Value::make_bool(true);
        out["settings"] = rss::settings_to_json(s_);
        out["message"] = Value::make_str("Источники сброшены к стандартным");
        return out;
    }

    out["ok"] = Value::make_bool(false);
    out["error"] = Value::make_str("Unknown RSS action: " + action_id);
    return out;
}

json::Value RssPlugin::on_tool(const std::string& tool_name,
                               const json::Value& args,
                               std::map<std::string, json::Value>& io_settings) {
    (void)io_settings;
    if (tool_name == "get_rss_news") {
        const int limit = std::clamp(args.get("limit") ? args.get("limit")->as_int(6) : 6, 1, 15);
        std::lock_guard<std::mutex> lk(mu_);
        Value out = Value::make_obj();
        out["ok"] = Value::make_bool(true);
        Value arr = Value::make_arr();
        for (size_t i = 0; i < items_.size() && i < static_cast<size_t>(limit); ++i) {
            Value row = Value::make_obj();
            row["source"] = Value::make_str(items_[i].source_name);
            row["title"] = Value::make_str(items_[i].title);
            if (!items_[i].pub_date.empty()) row["time"] = Value::make_str(items_[i].pub_date);
            arr.push(std::move(row));
        }
        out["count"] = Value::make_int(static_cast<int64_t>(arr.arr_val.size()));
        out["headlines"] = std::move(arr);
        return out;
    }
    Value out = Value::make_obj();
    out["ok"] = Value::make_bool(false);
    out["error"] = Value::make_str("Unknown RSS tool: " + tool_name);
    return out;
}

HttpResponse RssPlugin::handle_feed_http(const HttpRequest& req) {
    (void)req;
    std::lock_guard<std::mutex> lk(mu_);
    return HttpResponse::json(feed_payload_locked().dump(-1));
}

HttpResponse RssPlugin::handle_article_http(const HttpRequest& req) {
    const std::string raw_url = get_query_param(req.query, "url");
    const std::string url = rss::trim_copy(url_decode_str(raw_url));
    if (!rss::is_valid_feed_url(url)) {
        Value err = Value::make_obj();
        err["ok"] = Value::make_bool(false);
        err["error"] = Value::make_str("Некорректный адрес статьи");
        return HttpResponse::json(err.dump(-1), 400);
    }

    std::string rss_summary;
    {
        std::lock_guard<std::mutex> lk(mu_);
        bool found = false;
        for (const auto& it : items_) {
            if (it.link == url) {
                found = true;
                rss_summary = it.summary;
                break;
            }
        }
        if (!found) {
            Value err = Value::make_obj();
            err["ok"] = Value::make_bool(false);
            err["error"] = Value::make_str("Новость не найдена в текущей ленте");
            return HttpResponse::json(err.dump(-1), 404);
        }
        auto cit = article_cache_.find(url);
        if (cit != article_cache_.end()) {
            Value out = Value::make_obj();
            out["ok"] = Value::make_bool(true);
            out["url"] = Value::make_str(url);
            out["cached"] = Value::make_bool(true);
            out["text"] = Value::make_str(cit->second);
            return HttpResponse::json(out.dump(-1));
        }
    }

    if (!host_.http) {
        Value out = Value::make_obj();
        if (!rss_summary.empty()) {
            out["ok"] = Value::make_bool(true);
            out["url"] = Value::make_str(url);
            out["fallback"] = Value::make_bool(true);
            out["text"] = Value::make_str(rss_summary);
            return HttpResponse::json(out.dump(-1));
        }
        out["ok"] = Value::make_bool(false);
        out["error"] = Value::make_str("HTTP-клиент недоступен");
        return HttpResponse::json(out.dump(-1), 503);
    }

    HttpClientRequest hreq;
    hreq.url = url;
    hreq.timeout_ms = 7500;
    hreq.max_redirects = 5;
    hreq.max_body_bytes = 768 * 1024;
    hreq.headers["Accept"] = "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8";
    hreq.headers["Accept-Language"] = "ru-RU,ru;q=0.9,en;q=0.5";

    HttpClientResponse resp = host_.http(hreq);
    std::string text;
    if (resp.ok && resp.status_code >= 200 && resp.status_code < 300) {
        text = rss::extract_html_article_text(resp.body, resp.content_type, 6000);
    }

    bool used_fallback = false;
    if (text.size() < rss_summary.size()) {
        text = rss_summary;
        used_fallback = true;
    }

    if (text.empty()) {
        Value err = Value::make_obj();
        err["ok"] = Value::make_bool(false);
        err["url"] = Value::make_str(url);
        err["error"] = Value::make_str(
            resp.ok ? "Источник не передал текст статьи"
                    : (resp.error.empty() ? ("HTTP " + std::to_string(resp.status_code)) : resp.error));
        return HttpResponse::json(err.dump(-1), resp.ok ? 200 : 502);
    }

    {
        std::lock_guard<std::mutex> lk(mu_);
        if (article_cache_.find(url) == article_cache_.end()) {
            if (article_cache_order_.size() >= 40) {
                const std::string& oldest = article_cache_order_.front();
                article_cache_.erase(oldest);
                article_cache_order_.erase(article_cache_order_.begin());
            }
            article_cache_order_.push_back(url);
        }
        article_cache_[url] = text;
    }

    Value out = Value::make_obj();
    out["ok"] = Value::make_bool(true);
    out["url"] = Value::make_str(url);
    out["cached"] = Value::make_bool(false);
    out["fallback"] = Value::make_bool(used_fallback);
    out["text"] = Value::make_str(text);
    return HttpResponse::json(out.dump(-1));
}

} // namespace openstation
