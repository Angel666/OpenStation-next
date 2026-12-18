#include "system/tv_channels.hpp"

#ifdef __ANDROID__
#include "system/station_helpers.hpp"
#endif
#include "utils/logger.hpp"

#include <algorithm>
#include <cctype>
#include <chrono>
#include <cstdio>
#include <cstring>
#include <errno.h>
#include <fcntl.h>
#include <sys/stat.h>
#ifdef __ANDROID__
#include <dlfcn.h>
#include <unistd.h>
#endif

namespace openstation {

namespace {

#ifdef __ANDROID__
constexpr const char* kTvDbPath = "/data/data/com.android.providers.tv/databases/tv.db";
constexpr const char* kTvDbWalPath = "/data/data/com.android.providers.tv/databases/tv.db-wal";
constexpr const char* kTvDbShmPath = "/data/data/com.android.providers.tv/databases/tv.db-shm";
constexpr const char* kSnapDir = "/data/local/tmp/openstation_tv_snap";
constexpr const char* kSnapDbPath = "/data/local/tmp/openstation_tv_snap/tv.db";
constexpr const char* kSnapWalPath = "/data/local/tmp/openstation_tv_snap/tv.db-wal";
constexpr const char* kSnapShmPath = "/data/local/tmp/openstation_tv_snap/tv.db-shm";
constexpr size_t kMaxProgramsPerChannel = 40;
#endif
constexpr const char* kPrefsPath = "/data/local/openstation/tv_channels.json";

#ifdef __ANDROID__
int64_t steady_ms_now_tv() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
               std::chrono::steady_clock::now().time_since_epoch())
        .count();
}

int64_t unix_ms_now_tv() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(
               std::chrono::system_clock::now().time_since_epoch())
        .count();
}

bool stat_file_meta(const char* path, int64_t& mtime_ns, int64_t& size_bytes) {
    struct stat st {};
    if (::stat(path, &st) != 0) {
        mtime_ns = -1;
        size_bytes = -1;
        return false;
    }
    mtime_ns = static_cast<int64_t>(st.st_mtime) * 1000000000LL;
    mtime_ns += static_cast<int64_t>(st.st_mtim.tv_nsec);
    size_bytes = static_cast<int64_t>(st.st_size);
    return true;
}

bool copy_file_plain(const char* src, const char* dst) {
    int in_fd = ::open(src, O_RDONLY | O_CLOEXEC);
    if (in_fd < 0) return false;
    int out_fd = ::open(dst, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (out_fd < 0) {
        ::close(in_fd);
        return false;
    }
    char buf[16384];
    bool ok = true;
    for (;;) {
        ssize_t r = ::read(in_fd, buf, sizeof(buf));
        if (r == 0) break;
        if (r < 0) {
            if (errno == EINTR) continue;
            ok = false;
            break;
        }
        size_t off = 0;
        while (off < static_cast<size_t>(r)) {
            ssize_t w = ::write(out_fd, buf + off, static_cast<size_t>(r) - off);
            if (w <= 0) {
                if (w < 0 && errno == EINTR) continue;
                ok = false;
                break;
            }
            off += static_cast<size_t>(w);
        }
        if (!ok) break;
    }
    ::close(out_fd);
    ::close(in_fd);
    return ok;
}
#endif

std::string trim_copy_tv(const std::string& s) {
    size_t b = 0;
    while (b < s.size() && std::isspace(static_cast<unsigned char>(s[b]))) ++b;
    size_t e = s.size();
    while (e > b && std::isspace(static_cast<unsigned char>(s[e - 1]))) --e;
    return s.substr(b, e - b);
}

#ifdef __ANDROID__

struct sqlite3;
struct sqlite3_stmt;

constexpr int kSqliteOk = 0;
constexpr int kSqliteRow = 100;
constexpr int kSqliteNull = 5;
constexpr int kSqliteOpenReadonly = 0x00000001;

struct SqliteApi {
    void* handle = nullptr;
    int (*open_v2)(const char*, sqlite3**, int, const char*) = nullptr;
    int (*close_v2)(sqlite3*) = nullptr;
    int (*close_v1)(sqlite3*) = nullptr;
    int (*prepare_v2)(sqlite3*, const char*, int, sqlite3_stmt**, const char**) = nullptr;
    int (*step)(sqlite3_stmt*) = nullptr;
    int (*finalize)(sqlite3_stmt*) = nullptr;
    int (*column_type)(sqlite3_stmt*, int) = nullptr;
    int64_t (*column_int64)(sqlite3_stmt*, int) = nullptr;
    int (*column_int)(sqlite3_stmt*, int) = nullptr;
    const unsigned char* (*column_text)(sqlite3_stmt*, int) = nullptr;
    const void* (*column_blob)(sqlite3_stmt*, int) = nullptr;
    int (*column_bytes)(sqlite3_stmt*, int) = nullptr;
    bool loaded = false;

    bool ensure_loaded() {
        if (loaded) return open_v2 && prepare_v2 && step && finalize;
        loaded = true;
        handle = dlopen("/system/lib64/libsqlite.so", RTLD_LAZY);
        if (!handle) handle = dlopen("libsqlite.so", RTLD_LAZY);
        if (!handle) {
            LOGW("TvChannels", "Failed to dlopen libsqlite.so: %s", dlerror() ? dlerror() : "unknown");
            return false;
        }
        open_v2 = reinterpret_cast<decltype(open_v2)>(dlsym(handle, "sqlite3_open_v2"));
        close_v2 = reinterpret_cast<decltype(close_v2)>(dlsym(handle, "sqlite3_close_v2"));
        close_v1 = reinterpret_cast<decltype(close_v1)>(dlsym(handle, "sqlite3_close"));
        prepare_v2 = reinterpret_cast<decltype(prepare_v2)>(dlsym(handle, "sqlite3_prepare_v2"));
        step = reinterpret_cast<decltype(step)>(dlsym(handle, "sqlite3_step"));
        finalize = reinterpret_cast<decltype(finalize)>(dlsym(handle, "sqlite3_finalize"));
        column_type = reinterpret_cast<decltype(column_type)>(dlsym(handle, "sqlite3_column_type"));
        column_int64 = reinterpret_cast<decltype(column_int64)>(dlsym(handle, "sqlite3_column_int64"));
        column_int = reinterpret_cast<decltype(column_int)>(dlsym(handle, "sqlite3_column_int"));
        column_text = reinterpret_cast<decltype(column_text)>(dlsym(handle, "sqlite3_column_text"));
        column_blob = reinterpret_cast<decltype(column_blob)>(dlsym(handle, "sqlite3_column_blob"));
        column_bytes = reinterpret_cast<decltype(column_bytes)>(dlsym(handle, "sqlite3_column_bytes"));
        const bool ok = open_v2 && (close_v2 || close_v1) && prepare_v2 && step && finalize &&
                        column_type && column_int64 && column_int && column_text &&
                        column_blob && column_bytes;
        if (!ok) {
            LOGW("TvChannels", "libsqlite.so missing required sqlite3 symbols");
        }
        return ok;
    }
};

SqliteApi& sqlite_api() {
    static SqliteApi api;
    return api;
}

std::string col_str(SqliteApi& api, sqlite3_stmt* st, int idx) {
    if (api.column_type(st, idx) == kSqliteNull) return {};
    const unsigned char* txt = api.column_text(st, idx);
    if (!txt) return {};
    const int n = api.column_bytes(st, idx);
    if (n <= 0) return {};
    return std::string(reinterpret_cast<const char*>(txt), static_cast<size_t>(n));
}

int64_t col_i64(SqliteApi& api, sqlite3_stmt* st, int idx, int64_t def = 0) {
    if (api.column_type(st, idx) == kSqliteNull) return def;
    return api.column_int64(st, idx);
}

int col_int(SqliteApi& api, sqlite3_stmt* st, int idx, int def = 0) {
    if (api.column_type(st, idx) == kSqliteNull) return def;
    return api.column_int(st, idx);
}

#endif

} // namespace

json::Value TvProgramItem::to_json() const {
    using json::Value;
    Value o = Value::make_obj();
    o["id"] = Value::make_str(id);
    o["channelDbId"] = Value::make_int(channel_db_id);
    o["title"] = Value::make_str(title);
    o["subtitle"] = Value::make_str(subtitle);
    o["posterUri"] = Value::make_str(poster_uri);
    o["thumbnailUri"] = Value::make_str(thumbnail_uri);
    o["intentUri"] = Value::make_str(intent_uri);
    o["programType"] = Value::make_int(program_type);
    o["aspectRatio"] = Value::make_int(aspect_ratio);
    o["live"] = Value::make_bool(live);
    o["durationMs"] = Value::make_int(duration_ms);
    o["positionMs"] = Value::make_int(position_ms);
    o["weight"] = Value::make_int(weight);
    return o;
}

json::Value TvChannelEntry::to_json() const {
    using json::Value;
    Value o = Value::make_obj();
    o["key"] = Value::make_str(key);
    o["dbId"] = Value::make_int(db_id);
    o["packageName"] = Value::make_str(package_name);
    o["title"] = Value::make_str(title);
    o["description"] = Value::make_str(description);
    o["type"] = Value::make_str(type);
    o["systemBrowsable"] = Value::make_bool(system_browsable);
    o["enabled"] = Value::make_bool(enabled);
    o["appLinkIntentUri"] = Value::make_str(app_link_intent_uri);
    o["logoUrl"] = Value::make_str(logo_url);
    o["programCount"] = Value::make_int(static_cast<int64_t>(programs.size()));
    Value arr = Value::make_arr();
    for (const auto& p : programs) {
        arr.push(p.to_json());
    }
    o["programs"] = std::move(arr);
    return o;
}

bool TvChannelsPrefs::is_enabled(const std::string& key, bool default_enabled) const {
    if (disabled.count(key)) return false;
    if (enabled.count(key)) return true;
    return default_enabled;
}

void TvChannelsPrefs::set_enabled(const std::string& key, bool on) {
    if (key.empty()) return;
    if (on) {
        disabled.erase(key);
        enabled.insert(key);
    } else {
        enabled.erase(key);
        disabled.insert(key);
    }
}

json::Value TvChannelsPrefs::to_json() const {
    using json::Value;
    Value o = Value::make_obj();
    Value d = Value::make_arr();
    for (const auto& k : disabled) d.push(Value::make_str(k));
    Value e = Value::make_arr();
    for (const auto& k : enabled) e.push(Value::make_str(k));
    Value ord = Value::make_arr();
    for (const auto& k : order) ord.push(Value::make_str(k));
    o["disabled"] = std::move(d);
    o["enabled"] = std::move(e);
    o["order"] = std::move(ord);
    return o;
}

TvChannelsPrefs TvChannelsPrefs::from_json(const json::Value& v) {
    TvChannelsPrefs prefs;
    if (!v.is_obj()) return prefs;
    if (const auto* d = v.get("disabled"); d && d->is_arr()) {
        for (const auto& item : d->arr_val) {
            if (item.is_str() && !item.str_val.empty()) {
                prefs.disabled.insert(item.str_val);
            }
        }
    }
    if (const auto* e = v.get("enabled"); e && e->is_arr()) {
        for (const auto& item : e->arr_val) {
            if (item.is_str() && !item.str_val.empty() && !prefs.disabled.count(item.str_val)) {
                prefs.enabled.insert(item.str_val);
            }
        }
    }
    if (const auto* ord = v.get("order"); ord && ord->is_arr()) {
        for (const auto& item : ord->arr_val) {
            if (item.is_str() && !item.str_val.empty()) {
                prefs.order.push_back(item.str_val);
            }
        }
    }
    return prefs;
}

std::string make_tv_channel_key(const std::string& package_name,
                                  const std::string& internal_provider_id,
                                  const std::string& display_name,
                                  int64_t db_id,
                                  std::set<std::string>& seen_keys) {
    std::string suffix = trim_copy_tv(internal_provider_id);
    if (suffix.empty()) suffix = trim_copy_tv(display_name);
    if (suffix.empty()) suffix = "ch_" + std::to_string(db_id);

    std::string base = package_name + ":" + suffix;
    std::string candidate = base;
    int n = 2;
    while (seen_keys.count(candidate)) {
        candidate = base + "#" + std::to_string(n++);
    }
    seen_keys.insert(candidate);
    return candidate;
}

bool TvChannelsManager::load_prefs_locked() {
    if (prefs_loaded_) return true;
    prefs_loaded_ = true;
    FILE* f = ::fopen(kPrefsPath, "rb");
    if (!f) return false;
    std::string body;
    char buf[4096];
    while (true) {
        size_t n = ::fread(buf, 1, sizeof(buf), f);
        if (n > 0) body.append(buf, n);
        if (n < sizeof(buf)) break;
    }
    ::fclose(f);
    json::Value v;
    if (json::Parser::parse(body, v) && v.is_obj()) {
        prefs_ = TvChannelsPrefs::from_json(v);
        return true;
    }
    return false;
}

bool TvChannelsManager::save_prefs_locked() const {
#ifdef __ANDROID__
    ::mkdir("/data/local/openstation", 0755);
    return write_text_file_atomic(kPrefsPath, prefs_.to_json().dump(2) + "\n");
#else
    return false;
#endif
}

bool TvChannelsManager::refresh_snapshot_locked(bool force_refresh) {
    load_prefs_locked();

#ifndef __ANDROID__
    (void)force_refresh;
    return false;
#else
    int64_t db_mt = -1, db_sz = -1;
    int64_t wal_mt = -1, wal_sz = -1;
    if (!stat_file_meta(kTvDbPath, db_mt, db_sz)) {
        channels_.clear();
        logos_by_id_.clear();
        last_error_ = "tv.db not found";
        return false;
    }
    const bool has_wal = stat_file_meta(kTvDbWalPath, wal_mt, wal_sz);
    const int64_t now_steady = steady_ms_now_tv();
    if (!force_refresh &&
        last_read_steady_ms_ > 0 &&
        (now_steady - last_read_steady_ms_) < 15000 &&
        db_mt == last_db_mtime_ns_ && db_sz == last_db_size_ &&
        wal_mt == last_wal_mtime_ns_ && wal_sz == last_wal_size_) {
        return true;
    }

    auto& sq = sqlite_api();
    if (!sq.ensure_loaded()) {
        last_error_ = "libsqlite.so unavailable";
        return false;
    }

    ::mkdir(kSnapDir, 0700);
    if (!copy_file_plain(kTvDbPath, kSnapDbPath)) {
        last_error_ = "failed to snapshot tv.db";
        return false;
    }
    if (has_wal && copy_file_plain(kTvDbWalPath, kSnapWalPath)) {
        if (file_exists_plain(kTvDbShmPath)) {
            copy_file_plain(kTvDbShmPath, kSnapShmPath);
        } else {
            ::unlink(kSnapShmPath);
        }
    } else {
        ::unlink(kSnapWalPath);
        ::unlink(kSnapShmPath);
    }

    sqlite3* db = nullptr;
    if (sq.open_v2(kSnapDbPath, &db, kSqliteOpenReadonly, nullptr) != kSqliteOk || !db) {
        if (db) {
            if (sq.close_v2) sq.close_v2(db);
            else sq.close_v1(db);
        }
        last_error_ = "sqlite3_open_v2 failed";
        return false;
    }

    struct RawChannel {
        int64_t id = -1;
        std::string package_name;
        std::string display_name;
        std::string display_number;
        std::string description;
        std::string type;
        bool browsable = false;
        std::string app_link_intent_uri;
        std::string app_link_poster_art_uri;
        std::string app_link_icon_uri;
        std::string internal_provider_id;
        bool has_logo = false;
    };

    std::vector<RawChannel> raw_channels;
    std::map<int64_t, size_t> raw_idx_by_id;
    std::map<int64_t, std::vector<uint8_t>> new_logos;

    {
        const char* sql =
            "SELECT _id, package_name, display_name, display_number, description, type, "
            "browsable, app_link_intent_uri, app_link_poster_art_uri, app_link_icon_uri, "
            "internal_provider_id, logo "
            "FROM channels ORDER BY _id ASC";
        sqlite3_stmt* st = nullptr;
        if (sq.prepare_v2(db, sql, -1, &st, nullptr) == kSqliteOk && st) {
            while (sq.step(st) == kSqliteRow) {
                RawChannel rc;
                rc.id = col_i64(sq, st, 0, -1);
                rc.package_name = col_str(sq, st, 1);
                rc.display_name = col_str(sq, st, 2);
                rc.display_number = col_str(sq, st, 3);
                rc.description = col_str(sq, st, 4);
                rc.type = col_str(sq, st, 5);
                rc.browsable = col_int(sq, st, 6, 0) != 0;
                rc.app_link_intent_uri = col_str(sq, st, 7);
                rc.app_link_poster_art_uri = col_str(sq, st, 8);
                rc.app_link_icon_uri = col_str(sq, st, 9);
                rc.internal_provider_id = col_str(sq, st, 10);
                if (sq.column_type(st, 11) != kSqliteNull) {
                    const void* blob = sq.column_blob(st, 11);
                    const int blen = sq.column_bytes(st, 11);
                    if (blob && blen > 0 && blen <= 1024 * 1024) {
                        const auto* p = static_cast<const uint8_t*>(blob);
                        new_logos[rc.id].assign(p, p + blen);
                        rc.has_logo = true;
                    }
                }
                if (rc.id >= 0 && !rc.package_name.empty()) {
                    raw_idx_by_id[rc.id] = raw_channels.size();
                    raw_channels.push_back(std::move(rc));
                }
            }
            sq.finalize(st);
        }
    }

    std::map<int64_t, std::vector<TvProgramItem>> preview_by_channel;
    {
        const char* sql =
            "SELECT _id, channel_id, package_name, type, title, episode_title, short_description, "
            "poster_art_uri, thumbnail_uri, intent_uri, poster_art_aspect_ratio, live, "
            "duration_millis, last_playback_position_millis, weight "
            "FROM preview_programs "
            "WHERE browsable != 0 AND title IS NOT NULL AND length(trim(title)) > 0 "
            "ORDER BY weight DESC, _id ASC";
        sqlite3_stmt* st = nullptr;
        if (sq.prepare_v2(db, sql, -1, &st, nullptr) == kSqliteOk && st) {
            while (sq.step(st) == kSqliteRow) {
                const int64_t pid = col_i64(sq, st, 0, -1);
                const int64_t ch_id = col_i64(sq, st, 1, -1);
                auto& list = preview_by_channel[ch_id];
                if (list.size() >= kMaxProgramsPerChannel) continue;

                TvProgramItem item;
                item.id = "pp_" + std::to_string(pid);
                item.channel_db_id = ch_id;
                item.program_type = col_int(sq, st, 3, 0);
                item.title = trim_copy_tv(col_str(sq, st, 4));
                const std::string ep = trim_copy_tv(col_str(sq, st, 5));
                const std::string desc = trim_copy_tv(col_str(sq, st, 6));
                item.subtitle = !ep.empty() ? ep : desc;
                item.poster_uri = col_str(sq, st, 7);
                item.thumbnail_uri = col_str(sq, st, 8);
                item.intent_uri = col_str(sq, st, 9);
                item.aspect_ratio = col_int(sq, st, 10, -1);
                item.live = col_int(sq, st, 11, 0) != 0;
                item.duration_ms = col_i64(sq, st, 12, 0);
                item.position_ms = col_i64(sq, st, 13, 0);
                item.weight = col_int(sq, st, 14, 0);
                if (!item.title.empty()) {
                    list.push_back(std::move(item));
                }
            }
            sq.finalize(st);
        }
    }

    // Current EPG for live TV channels (non-TYPE_PREVIEW)
    struct EpgNow {
        std::string title;
        std::string subtitle;
        std::string poster_uri;
        std::string thumbnail_uri;
    };
    std::map<int64_t, EpgNow> epg_by_channel;
    {
        const int64_t now_ms = unix_ms_now_tv();
        char sql[256];
        snprintf(sql, sizeof(sql),
                 "SELECT channel_id, title, episode_title, short_description, poster_art_uri, thumbnail_uri "
                 "FROM programs WHERE start_time_utc_millis <= %lld AND end_time_utc_millis >= %lld",
                 static_cast<long long>(now_ms), static_cast<long long>(now_ms));
        sqlite3_stmt* st = nullptr;
        if (sq.prepare_v2(db, sql, -1, &st, nullptr) == kSqliteOk && st) {
            while (sq.step(st) == kSqliteRow) {
                const int64_t ch_id = col_i64(sq, st, 0, -1);
                if (ch_id < 0 || epg_by_channel.count(ch_id)) continue;
                EpgNow epg;
                epg.title = trim_copy_tv(col_str(sq, st, 1));
                const std::string ep = trim_copy_tv(col_str(sq, st, 2));
                const std::string desc = trim_copy_tv(col_str(sq, st, 3));
                epg.subtitle = !ep.empty() ? ep : desc;
                epg.poster_uri = col_str(sq, st, 4);
                epg.thumbnail_uri = col_str(sq, st, 5);
                if (!epg.title.empty()) {
                    epg_by_channel[ch_id] = std::move(epg);
                }
            }
            sq.finalize(st);
        }
    }

    // Watch Next (only meaningful entries with non-empty title)
    std::vector<TvProgramItem> watch_next_items;
    std::string watch_next_pkg;
    {
        const char* sql =
            "SELECT _id, package_name, type, title, episode_title, short_description, "
            "poster_art_uri, thumbnail_uri, intent_uri, poster_art_aspect_ratio, live, "
            "duration_millis, last_playback_position_millis "
            "FROM watch_next_programs "
            "WHERE browsable != 0 AND title IS NOT NULL AND length(trim(title)) > 0 "
            "ORDER BY last_engagement_time_utc_millis DESC, _id DESC";
        sqlite3_stmt* st = nullptr;
        if (sq.prepare_v2(db, sql, -1, &st, nullptr) == kSqliteOk && st) {
            while (sq.step(st) == kSqliteRow && watch_next_items.size() < kMaxProgramsPerChannel) {
                const int64_t wid = col_i64(sq, st, 0, -1);
                const std::string pkg = col_str(sq, st, 1);
                TvProgramItem item;
                item.id = "wn_" + std::to_string(wid);
                item.program_type = col_int(sq, st, 2, 0);
                item.title = trim_copy_tv(col_str(sq, st, 3));
                const std::string ep = trim_copy_tv(col_str(sq, st, 4));
                const std::string desc = trim_copy_tv(col_str(sq, st, 5));
                item.subtitle = !ep.empty() ? ep : desc;
                item.poster_uri = col_str(sq, st, 6);
                item.thumbnail_uri = col_str(sq, st, 7);
                item.intent_uri = col_str(sq, st, 8);
                item.aspect_ratio = col_int(sq, st, 9, -1);
                item.live = col_int(sq, st, 10, 0) != 0;
                item.duration_ms = col_i64(sq, st, 11, 0);
                item.position_ms = col_i64(sq, st, 12, 0);
                if (!item.title.empty()) {
                    if (watch_next_pkg.empty()) watch_next_pkg = pkg;
                    watch_next_items.push_back(std::move(item));
                }
            }
            sq.finalize(st);
        }
    }

    if (sq.close_v2) sq.close_v2(db);
    else sq.close_v1(db);

    std::vector<TvChannelEntry> built;
    std::set<std::string> seen_keys;
    std::map<std::string, std::vector<const RawChannel*>> live_channels_by_pkg;

    for (const auto& rc : raw_channels) {
        if (rc.type == "TYPE_PREVIEW") {
            TvChannelEntry ch;
            ch.db_id = rc.id;
            ch.package_name = rc.package_name;
            ch.title = !trim_copy_tv(rc.display_name).empty()
                           ? trim_copy_tv(rc.display_name)
                           : rc.package_name;
            ch.description = rc.description;
            ch.type = rc.type;
            ch.system_browsable = rc.browsable;
            ch.app_link_intent_uri = rc.app_link_intent_uri;
            ch.key = make_tv_channel_key(
                rc.package_name, rc.internal_provider_id, rc.display_name, rc.id, seen_keys);
            ch.enabled = prefs_.is_enabled(ch.key, true);
            if (rc.has_logo) {
                ch.logo_url = "http://127.0.0.1:8080/api/tv/logo?id=" + std::to_string(rc.id);
            } else if (!rc.app_link_icon_uri.empty()) {
                ch.logo_url = rc.app_link_icon_uri;
            } else {
                ch.logo_url = rc.app_link_poster_art_uri;
            }
            auto pit = preview_by_channel.find(rc.id);
            if (pit != preview_by_channel.end()) {
                ch.programs = std::move(pit->second);
            }
            built.push_back(std::move(ch));
        } else {
            // Group live / tuner channels per package as a shelf of channel cards
            live_channels_by_pkg[rc.package_name].push_back(&rc);
        }
    }

    for (const auto& [pkg, pkg_channels] : live_channels_by_pkg) {
        TvChannelEntry grp;
        grp.db_id = -2;
        grp.package_name = pkg;
        grp.title = "ТВ каналы";
        grp.type = "LIVE_TV_GROUP";
        grp.system_browsable = true;
        grp.key = pkg + ":__live_tv__";
        seen_keys.insert(grp.key);
        grp.enabled = prefs_.is_enabled(grp.key, true);

        for (const RawChannel* rc : pkg_channels) {
            if (grp.programs.size() >= kMaxProgramsPerChannel) break;
            const std::string ch_name = trim_copy_tv(rc->display_name);
            if (ch_name.empty()) continue;
            TvProgramItem item;
            item.id = "ch_" + std::to_string(rc->id);
            item.channel_db_id = rc->id;
            item.program_type = 6; // TYPE_CHANNEL
            item.live = true;
            item.title = ch_name;
            auto epg_it = epg_by_channel.find(rc->id);
            if (epg_it != epg_by_channel.end()) {
                item.subtitle = epg_it->second.title;
                item.poster_uri = !epg_it->second.poster_uri.empty()
                                      ? epg_it->second.poster_uri
                                      : epg_it->second.thumbnail_uri;
            } else if (!rc->display_number.empty()) {
                item.subtitle = "Канал " + rc->display_number;
            } else {
                item.subtitle = rc->description;
            }
            if (item.poster_uri.empty()) {
                if (rc->has_logo) {
                    item.poster_uri = "http://127.0.0.1:8080/api/tv/logo?id=" + std::to_string(rc->id);
                } else {
                    item.poster_uri = rc->app_link_poster_art_uri;
                }
            }
            item.intent_uri = rc->app_link_intent_uri;
            grp.programs.push_back(std::move(item));
        }
        if (!grp.programs.empty()) {
            built.push_back(std::move(grp));
        }
    }

    if (!watch_next_items.empty()) {
        TvChannelEntry wn;
        wn.db_id = -3;
        wn.package_name = watch_next_pkg.empty() ? "android.media.tv" : watch_next_pkg;
        wn.title = "Смотреть далее";
        wn.type = "WATCH_NEXT";
        wn.system_browsable = true;
        wn.key = "__system__:watch_next";
        seen_keys.insert(wn.key);
        wn.enabled = prefs_.is_enabled(wn.key, true);
        wn.programs = std::move(watch_next_items);
        built.push_back(std::move(wn));
    }

    if (!prefs_.order.empty()) {
        std::map<std::string, size_t> rank;
        for (size_t i = 0; i < prefs_.order.size(); ++i) {
            rank[prefs_.order[i]] = i;
        }
        std::stable_sort(built.begin(), built.end(), [&](const TvChannelEntry& a, const TvChannelEntry& b) {
            auto ia = rank.find(a.key);
            auto ib = rank.find(b.key);
            const size_t ra = ia != rank.end() ? ia->second : prefs_.order.size() + 1000;
            const size_t rb = ib != rank.end() ? ib->second : prefs_.order.size() + 1000;
            return ra < rb;
        });
    }

    channels_ = std::move(built);
    logos_by_id_ = std::move(new_logos);
    last_db_mtime_ns_ = db_mt;
    last_db_size_ = db_sz;
    last_wal_mtime_ns_ = has_wal ? wal_mt : -1;
    last_wal_size_ = has_wal ? wal_sz : -1;
    last_read_steady_ms_ = now_steady;
    last_error_.clear();

    sync_browsable_and_init_locked();
    return true;
#endif
}

void TvChannelsManager::sync_browsable_and_init_locked() {
#ifdef __ANDROID__
    for (const auto& ch : channels_) {
        if (ch.db_id < 0 || ch.type != "TYPE_PREVIEW") continue;
        if (!is_valid_package_name(ch.package_name)) continue;

        const bool want_browsable = ch.enabled;
        if (want_browsable && !ch.system_browsable && !synced_browsable_ids_.count(ch.db_id)) {
            synced_browsable_ids_.insert(ch.db_id);
            const std::string uri = "content://android.media.tv/channel/" + std::to_string(ch.db_id);
            spawn_detached({
                "/system/bin/content", "update",
                "--uri", uri,
                "--bind", "browsable:i:1"
            });
            spawn_detached({
                "/system/bin/am", "broadcast",
                "-a", "android.media.tv.action.CHANNEL_BROWSABLE_CHANGED",
                "--ei", "android.media.tv.extra.CHANNEL_ID", std::to_string(ch.db_id),
                "--ez", "android.media.tv.extra.BROWSABLE", "true",
                "-p", ch.package_name
            });
        }
        if (want_browsable && ch.programs.empty() && !initialized_pkgs_.count(ch.package_name)) {
            initialized_pkgs_.insert(ch.package_name);
            spawn_detached({
                "/system/bin/am", "broadcast",
                "-a", "android.media.tv.action.INITIALIZE_PROGRAMS",
                "-p", ch.package_name
            });
        }
    }
#endif
}

json::Value TvChannelsManager::build_response_locked() const {
    using json::Value;
    Value out = Value::make_obj();
    out["ok"] = Value::make_bool(last_error_.empty());
    if (!last_error_.empty()) {
        out["error"] = Value::make_str(last_error_);
    }
    Value arr = Value::make_arr();
    for (const auto& ch : channels_) {
        arr.push(ch.to_json());
    }
    out["channels"] = std::move(arr);
    out["prefs"] = prefs_.to_json();
    return out;
}

json::Value TvChannelsManager::get_channels_json(bool force_refresh) {
    std::lock_guard<std::mutex> lk(mu_);
    refresh_snapshot_locked(force_refresh);
    return build_response_locked();
}

bool TvChannelsManager::get_channel_logo(int64_t channel_id, std::vector<uint8_t>& out_png) {
    std::lock_guard<std::mutex> lk(mu_);
    if (channels_.empty()) {
        refresh_snapshot_locked(false);
    }
    auto it = logos_by_id_.find(channel_id);
    if (it == logos_by_id_.end() || it->second.empty()) return false;
    out_png = it->second;
    return true;
}

json::Value TvChannelsManager::update_config(const json::Value& body) {
    std::lock_guard<std::mutex> lk(mu_);
    load_prefs_locked();

    if (body.is_obj()) {
        if (const auto* k = body.get("key"); k && k->is_str() && !k->str_val.empty()) {
            const bool on = body.get("enabled") ? body.get("enabled")->as_bool(true) : true;
            prefs_.set_enabled(k->str_val, on);
            for (const auto& ch : channels_) {
                if (ch.key == k->str_val && ch.db_id >= 0 && ch.type == "TYPE_PREVIEW") {
#ifdef __ANDROID__
                    if (is_valid_package_name(ch.package_name)) {
                        const std::string uri = "content://android.media.tv/channel/" + std::to_string(ch.db_id);
                        spawn_detached({
                            "/system/bin/content", "update",
                            "--uri", uri,
                            "--bind", std::string("browsable:i:") + (on ? "1" : "0")
                        });
                        spawn_detached({
                            "/system/bin/am", "broadcast",
                            "-a", "android.media.tv.action.CHANNEL_BROWSABLE_CHANGED",
                            "--ei", "android.media.tv.extra.CHANNEL_ID", std::to_string(ch.db_id),
                            "--ez", "android.media.tv.extra.BROWSABLE", on ? "true" : "false",
                            "-p", ch.package_name
                        });
                    }
#endif
                    if (on) synced_browsable_ids_.insert(ch.db_id);
                    else synced_browsable_ids_.erase(ch.db_id);
                }
            }
        }
        if (const auto* em = body.get("enabledMap"); em && em->is_obj()) {
            for (const auto& [k, v] : em->obj_val) {
                prefs_.set_enabled(k, v.as_bool(true));
            }
        }
        if (const auto* ord = body.get("order"); ord && ord->is_arr()) {
            prefs_.order.clear();
            for (const auto& item : ord->arr_val) {
                if (item.is_str() && !item.str_val.empty()) {
                    prefs_.order.push_back(item.str_val);
                }
            }
        }
        save_prefs_locked();
    }

    last_read_steady_ms_ = 0;
    refresh_snapshot_locked(true);
    return build_response_locked();
}

json::Value TvChannelsManager::force_refresh_providers() {
    std::lock_guard<std::mutex> lk(mu_);
    load_prefs_locked();
    synced_browsable_ids_.clear();
    initialized_pkgs_.clear();

#ifdef __ANDROID__
    // Query manifest receivers for INITIALIZE_PROGRAMS and invoke each explicitly (Android 8+ safe)
    const std::string comps = run_cmd_capture(
        "/system/bin/cmd package query-receivers --components -a android.media.tv.action.INITIALIZE_PROGRAMS 2>/dev/null");
    size_t pos = 0;
    std::set<std::string> triggered_pkgs;
    while (pos < comps.size()) {
        size_t nl = comps.find('\n', pos);
        std::string line = trim_copy_tv(comps.substr(pos, nl == std::string::npos ? comps.size() - pos : nl - pos));
        pos = (nl == std::string::npos) ? comps.size() : nl + 1;
        if (line.empty()) continue;
        size_t slash = line.find('/');
        if (slash == std::string::npos) continue;
        std::string pkg = line.substr(0, slash);
        if (!is_valid_package_name(pkg)) continue;
        triggered_pkgs.insert(pkg);
        spawn_detached({
            "/system/bin/am", "broadcast",
            "-a", "android.media.tv.action.INITIALIZE_PROGRAMS",
            "-n", line
        });
    }
    for (const auto& ch : channels_) {
        if (!ch.enabled || !is_valid_package_name(ch.package_name)) continue;
        if (!triggered_pkgs.count(ch.package_name)) {
            spawn_detached({
                "/system/bin/am", "broadcast",
                "-a", "android.media.tv.action.INITIALIZE_PROGRAMS",
                "-p", ch.package_name
            });
        }
    }
#endif

    last_read_steady_ms_ = 0;
    refresh_snapshot_locked(true);
    return build_response_locked();
}

} // namespace openstation
