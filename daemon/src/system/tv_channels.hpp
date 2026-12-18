#pragma once

#include "utils/json_min.hpp"

#include <cstdint>
#include <map>
#include <mutex>
#include <set>
#include <string>
#include <vector>

namespace openstation {

struct TvProgramItem {
    std::string id;
    int64_t channel_db_id = -1;
    std::string title;
    std::string subtitle;
    std::string poster_uri;
    std::string thumbnail_uri;
    std::string intent_uri;
    int program_type = 0;
    int aspect_ratio = 0;
    bool live = false;
    int64_t duration_ms = 0;
    int64_t position_ms = 0;
    int weight = 0;

    json::Value to_json() const;
};

struct TvChannelEntry {
    std::string key;
    int64_t db_id = -1;
    std::string package_name;
    std::string title;
    std::string description;
    std::string type;
    bool system_browsable = false;
    bool enabled = true;
    std::string app_link_intent_uri;
    std::string logo_url;
    std::vector<TvProgramItem> programs;

    json::Value to_json() const;
};

struct TvChannelsPrefs {
    std::set<std::string> disabled;
    std::set<std::string> enabled;
    std::vector<std::string> order;

    bool is_enabled(const std::string& key, bool default_enabled = true) const;
    void set_enabled(const std::string& key, bool on);
    json::Value to_json() const;
    static TvChannelsPrefs from_json(const json::Value& v);
};

// Builds a stable channel key from package name, internal_provider_id and display_name,
// disambiguating collisions within the same package using seen_keys.
std::string make_tv_channel_key(const std::string& package_name,
                                  const std::string& internal_provider_id,
                                  const std::string& display_name,
                                  int64_t db_id,
                                  std::set<std::string>& seen_keys);

class TvChannelsManager {
public:
    TvChannelsManager() = default;

    json::Value get_channels_json(bool force_refresh = false);
    bool get_channel_logo(int64_t channel_id, std::vector<uint8_t>& out_png);
    json::Value update_config(const json::Value& body);
    json::Value force_refresh_providers();

private:
    bool load_prefs_locked();
    bool save_prefs_locked() const;
    bool refresh_snapshot_locked(bool force_refresh);
    void sync_browsable_and_init_locked();
    json::Value build_response_locked() const;

    mutable std::mutex mu_;
    bool prefs_loaded_ = false;
    TvChannelsPrefs prefs_;

    int64_t last_db_mtime_ns_ = -1;
    int64_t last_db_size_ = -1;
    int64_t last_wal_mtime_ns_ = -1;
    int64_t last_wal_size_ = -1;
    int64_t last_read_steady_ms_ = 0;

    std::vector<TvChannelEntry> channels_;
    std::map<int64_t, std::vector<uint8_t>> logos_by_id_;
    std::string last_error_;

    std::set<int64_t> synced_browsable_ids_;
    std::set<std::string> initialized_pkgs_;
};

} // namespace openstation
