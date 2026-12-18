#include "system/tv_channels.hpp"

#include <cassert>
#include <iostream>
#include <set>

using namespace openstation;

int main() {
    // 1. Default enabled for newly discovered channels, explicit disable/re-enable
    TvChannelsPrefs prefs;
    assert(prefs.is_enabled("com.tv.torwall:top_week", true));
    prefs.set_enabled("com.tv.torwall:top_week", false);
    assert(!prefs.is_enabled("com.tv.torwall:top_week", true));
    assert(prefs.is_enabled("com.tv.torwall:new_movies", true));
    prefs.set_enabled("com.tv.torwall:top_week", true);
    assert(prefs.is_enabled("com.tv.torwall:top_week", true));

    // 2. JSON roundtrip
    prefs.set_enabled("com.iptv.televizor:fav", false);
    prefs.order = {"com.tv.torwall:top_week", "com.iptv.televizor:fav"};
    auto parsed = TvChannelsPrefs::from_json(prefs.to_json());
    assert(!parsed.is_enabled("com.iptv.televizor:fav", true));
    assert(parsed.is_enabled("com.tv.torwall:top_week", true));
    assert(parsed.order.size() == 2);
    assert(parsed.order[0] == "com.tv.torwall:top_week");

    // 3. Channel key stability & collision disambiguation
    std::set<std::string> seen;
    const std::string k1 = make_tv_channel_key("com.tv.torwall", "top", "ТОП недели", 1, seen);
    const std::string k2 = make_tv_channel_key("com.tv.torwall", "popular", "Популярное", 2, seen);
    const std::string k3 = make_tv_channel_key("com.tv.torwall", "", "Новинки", 3, seen);
    const std::string k4 = make_tv_channel_key("com.tv.torwall", "", "Новинки", 4, seen);
    assert(k1 == "com.tv.torwall:top");
    assert(k2 == "com.tv.torwall:popular");
    assert(k3 == "com.tv.torwall:Новинки");
    assert(k4 == "com.tv.torwall:Новинки#2");

    std::cout << "tv_channels_test passed\n";
    return 0;
}
