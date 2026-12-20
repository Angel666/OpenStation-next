#pragma once

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include "plugins/plugin_manager.hpp"
#include "plugins/rss_logic.hpp"

namespace openstation {

// Built-in native plugin: RSS News feed aggregator for the TV home ticker & Web UI.
class RssPlugin final : public INativePlugin {
public:
    RssPlugin() = default;
    ~RssPlugin() override;

    std::string id() const override { return "rss"; }
    bool default_enabled() const override { return true; }
    json::Value manifest_json() const override;

    void attach_host(PluginHost host) override { host_ = std::move(host); }
    bool on_init(const std::map<std::string, json::Value>& settings, bool enabled) override;
    bool on_set_enabled(bool enabled, std::string& out_error) override;
    bool on_settings_changed(std::map<std::string, json::Value>& io_settings, std::string& out_error) override;
    json::Value on_action(const std::string& action_id,
                          const json::Value& args,
                          std::map<std::string, json::Value>& io_settings) override;
    json::Value on_tool(const std::string& tool_name,
                        const json::Value& args,
                        std::map<std::string, json::Value>& io_settings) override;
    json::Value get_runtime_json() const override;

private:
    void start_worker();
    void stop_worker();
    void wake_worker(bool force_poll);
    void worker_loop();
    void poll_once();
    void save_cache_locked() const;
    void load_cache_locked();
    void emit_updated_event() const;
    json::Value feed_payload_locked() const;
    HttpResponse handle_feed_http(const HttpRequest& req);
    HttpResponse handle_article_http(const HttpRequest& req);

    PluginHost host_;
    mutable std::mutex mu_;
    std::mutex cv_mu_;
    std::condition_variable cv_;

    rss::Settings s_;
    bool enabled_ = true;
    bool http_registered_ = false;
    bool article_http_registered_ = false;
    bool refreshing_ = false;
    bool force_poll_ = false;
    int64_t last_poll_ms_ = 0;
    int64_t updated_at_ = 0;

    std::vector<rss::Item> items_;
    std::vector<rss::SourceStatus> statuses_;
    std::map<std::string, std::string> article_cache_;
    std::vector<std::string> article_cache_order_;

    std::thread worker_;
    std::atomic<bool> stop_{false};
};

} // namespace openstation
