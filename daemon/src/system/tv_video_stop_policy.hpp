#pragma once

#include <algorithm>
#include <cctype>
#include <charconv>
#include <string>
#include <string_view>
#include <vector>

namespace openstation {

struct AudioFocusInfo {
    std::string package;
    std::string gain;
    std::string loss;
    std::string usage;
    std::string content_type;
};

struct MediaSessionInfo {
    std::string package;
    std::string tag;
    std::string content_type;
    bool active = false;
    int playback_state = -1; // Android PlaybackState int (-1 = null/unknown)
};

struct ForegroundAppInfo {
    std::string package;
    std::string component;
};

struct VideoStopPlan {
    std::string foreground_package;
    std::string foreground_component;
    bool go_home = false;
    std::vector<std::string> packages_to_stop;
};

namespace detail {

inline std::string to_lower_ascii(std::string_view sv) {
    std::string out;
    out.reserve(sv.size());
    for (unsigned char c : sv) {
        out.push_back(static_cast<char>(std::tolower(c)));
    }
    return out;
}

inline std::string_view trim_sv(std::string_view sv) {
    while (!sv.empty() && (sv.front() == ' ' || sv.front() == '\t' || sv.front() == '\r' || sv.front() == '\n')) {
        sv.remove_prefix(1);
    }
    while (!sv.empty() && (sv.back() == ' ' || sv.back() == '\t' || sv.back() == '\r' || sv.back() == '\n')) {
        sv.remove_suffix(1);
    }
    return sv;
}

inline bool starts_with_sv(std::string_view hay, std::string_view prefix) {
    return hay.size() >= prefix.size() && hay.substr(0, prefix.size()) == prefix;
}

inline bool contains_sv(std::string_view hay, std::string_view needle) {
    return !needle.empty() && hay.find(needle) != std::string_view::npos;
}

inline bool has_package_segment(std::string_view lower_pkg, std::string_view seg) {
    size_t i = 0;
    while (i < lower_pkg.size()) {
        while (i < lower_pkg.size() && (lower_pkg[i] == '.' || lower_pkg[i] == '_' || lower_pkg[i] == '-')) {
            ++i;
        }
        size_t j = i;
        while (j < lower_pkg.size() && lower_pkg[j] != '.' && lower_pkg[j] != '_' && lower_pkg[j] != '-') {
            ++j;
        }
        if (j > i && lower_pkg.substr(i, j - i) == seg) {
            return true;
        }
        i = j;
    }
    return false;
}

inline std::string read_token(std::string_view sv, size_t pos, std::string_view extra_delims = "") {
    while (pos < sv.size() && (sv[pos] == ' ' || sv[pos] == '\t')) ++pos;
    size_t end = pos;
    while (end < sv.size()) {
        char c = sv[end];
        if (c == ' ' || c == '\t' || c == '\r' || c == '\n' ||
            extra_delims.find(c) != std::string_view::npos) {
            break;
        }
        ++end;
    }
    return std::string(sv.substr(pos, end - pos));
}

inline void push_unique(std::vector<std::string>& list, const std::string& pkg) {
    if (pkg.empty()) return;
    if (std::find(list.begin(), list.end(), pkg) == list.end()) {
        list.push_back(pkg);
    }
}

} // namespace detail

inline bool is_valid_android_package_id(std::string_view pkg) {
    if (pkg.size() < 3 || pkg.size() > 128) return false;
    unsigned char first = static_cast<unsigned char>(pkg.front());
    if (!std::isalpha(first)) return false;
    bool has_dot = false;
    char prev = '\0';
    for (unsigned char c : pkg) {
        bool ok = std::isalnum(c) || c == '_' || c == '.';
        if (!ok) return false;
        if (c == '.') {
            if (prev == '.') return false;
            has_dot = true;
        }
        prev = static_cast<char>(c);
    }
    return has_dot && pkg.back() != '.';
}

inline bool is_protected_system_or_launcher_package(std::string_view pkg_raw) {
    const std::string pkg = detail::to_lower_ascii(detail::trim_sv(pkg_raw));
    if (pkg.empty()) return true;

    // OpenStation core apps (launcher hosts Yandex Music & Internet Radio services)
    if (detail::starts_with_sv(pkg, "com.openstation.")) return true;

    // Android core & system TV shell
    if (pkg == "android" || pkg == "system" ||
        pkg == "com.android.systemui" ||
        pkg == "com.android.settings" ||
        pkg == "com.android.tv.settings" ||
        pkg == "com.android.bluetooth" ||
        pkg == "com.android.phone" ||
        pkg == "com.android.server.telecom" ||
        pkg == "com.google.android.tvlauncher" ||
        pkg == "com.google.android.tvrecommendations" ||
        pkg == "com.google.android.gms" ||
        pkg == "com.google.android.gsf" ||
        detail::starts_with_sv(pkg, "com.android.providers.") ||
        detail::starts_with_sv(pkg, "com.android.inputmethod.") ||
        detail::starts_with_sv(pkg, "com.google.android.inputmethod.")) {
        return true;
    }

    // Stock Yandex TV core services / launcher / IME (note: video players like
    // com.yandex.tv.live / com.yandex.tv.videoplayer / com.yandex.tv.ytplayer are NOT protected)
    if (pkg == "com.yandex.tv.home" ||
        pkg == "com.yandex.tv.services" ||
        pkg == "com.yandex.tv.service" ||
        pkg == "com.yandex.tv.keyboard" ||
        pkg == "com.yandex.tv.remotechecker" ||
        pkg == "com.yandex.tv.setupwizard" ||
        pkg == "com.yandex.tv.daydream" ||
        pkg == "com.yandex.tv.bugreportsender" ||
        pkg == "com.yandex.tv.updater" ||
        pkg == "com.yandex.tv.settings" ||
        pkg == "com.yandex.launcher" ||
        pkg == "ru.yandex.androidkeyboard") {
        return true;
    }

    return false;
}

inline bool is_audio_only_package(std::string_view pkg_raw) {
    const std::string pkg = detail::to_lower_ascii(detail::trim_sv(pkg_raw));
    if (pkg.empty()) return false;

    // Built-in launcher & Bluetooth A2DP sink
    if (pkg == "com.openstation.launcher" || pkg == "com.android.bluetooth") return true;

    // Explicit music, radio, podcast & audiobook apps (checked BEFORE video/YouTube rules)
    static constexpr std::string_view kExactAudioPrefixes[] = {
        "ru.yandex.music",
        "com.yandex.tv.music",
        "com.yandex.mobile.music",
        "com.spotify.music",
        "com.spotify.tv.android",
        "com.spotify.lite",
        "com.google.android.apps.youtube.music",
        "com.apple.android.music",
        "com.deezer.android.app",
        "deezer.android.tv",
        "com.aspiro.tidal",
        "tunein.player",
        "com.tunein.player",
        "com.soundcloud.android",
        "com.sec.android.app.music",
        "com.maxmpz.audioplayer",
        "com.aimp.player",
        "com.foobar2000.foobar2000",
        "com.gonemad.gmmp",
        "in.krosbits.musicolet",
        "com.neutroncode.mp",
        "ru.zvuk",
        "com.sber.zvuk",
        "ru.sber.zvuk",
        "com.vk.music",
        "ru.mts.music",
        "ru.beeline.music",
        "ru.litres.android",
        "com.storytel.app",
        "ru.yandex.bookmate",
        "ru.bookmate",
        "com.shazam.android",
        "com.google.android.apps.podcasts",
        "de.danoeh.antennapod",
        "au.com.shiftyjelly.pocketcasts",
    };
    for (std::string_view prefix : kExactAudioPrefixes) {
        if (pkg == prefix || detail::starts_with_sv(pkg, prefix)) {
            return true;
        }
    }

    // Segment-level audio heuristics (so unknown music/radio/podcast apps remain untouched)
    static constexpr std::string_view kAudioSegments[] = {
        "music", "muzyka", "audio", "radio", "spotify", "zvuk", "tidal",
        "deezer", "soundcloud", "podcast", "podcasts", "audiobook",
        "audiobooks", "bookmate", "litres", "storytel", "aimp",
        "poweramp", "musicolet", "tunein", "yandexmusic",
    };
    for (std::string_view seg : kAudioSegments) {
        if (detail::has_package_segment(pkg, seg)) return true;
    }

    return false;
}

inline bool is_browser_package(std::string_view pkg_raw) {
    const std::string pkg = detail::to_lower_ascii(detail::trim_sv(pkg_raw));
    if (pkg.empty()) return false;
    static constexpr std::string_view kBrowserPrefixes[] = {
        "com.phlox.tvwebbrowser",
        "com.yandex.browser",
        "com.android.chrome",
        "org.mozilla.",
        "com.opera.",
        "com.duckduckgo.",
        "com.brave.",
        "com.vivaldi.",
        "com.tcl.browser",
        "com.puffin.",
        "com.internet.tv",
    };
    for (std::string_view prefix : kBrowserPrefixes) {
        if (pkg == prefix || detail::starts_with_sv(pkg, prefix)) return true;
    }
    return false;
}

inline bool is_known_video_or_tv_package(std::string_view pkg_raw) {
    const std::string pkg = detail::to_lower_ascii(detail::trim_sv(pkg_raw));
    if (pkg.empty()) return false;
    if (is_protected_system_or_launcher_package(pkg) || is_audio_only_package(pkg)) {
        return false;
    }

    static constexpr std::string_view kVideoPrefixes[] = {
        "com.tv.torwall",
        "com.iptv.televizor",
        "com.google.android.youtube",
        "com.liskovsoft.smarttube",
        "org.smarttube",
        "com.teamsmart.videomanager.tv",
        "app.revanced.android.youtube",
        "com.droidlogic.droidlivetv",
        "com.yandex.tv.live",
        "com.yandex.tv.videoplayer",
        "com.yandex.tv.ytplayer",
        "com.yandex.tv.webplayer",
        "com.yandex.tv.input.efir",
        "com.yandex.devices.player",
        "ru.yandex.tv.live",
        "ru.kinopoisk",
        "ru.rutube",
        "com.vk.vkvideo",
        "com.vk.tv",
        "ru.wink",
        "com.rt.wink",
        "ru.rt.video",
        "ru.okko",
        "ru.more.play",
        "ru.ivi",
        "ru.kion",
        "ru.mts.kion",
        "ru.start.android",
        "ru.premier",
        "ru.ctc",
        "ru.tnt",
        "ru.ntv",
        "tv.smotrim",
        "ru.vgtrk.smotrim",
        "ru.tv1",
        "ru.firstchannel",
        "ru.megogo",
        "com.netflix.",
        "com.amazon.amazonvideo",
        "com.disney.disneyplus",
        "com.hbo.",
        "com.apple.atve",
        "tv.twitch.",
        "com.google.android.videos",
        "com.plexapp.android",
        "org.xbmc.kodi",
        "org.jellyfin",
        "com.emby.",
        "org.videolan.vlc",
        "com.mxtech.videoplayer",
        "is.xyz.mpv",
        "com.brouken.player",
        "com.nova.videoplayer",
        "org.courville.nova",
        "com.spb.tv",
        "com.peers.tv",
        "ru.peers.tv",
        "com.vintera.tv",
        "com.limehd",
        "ru.limehd",
        "studio.scillarium.ottnavigator",
        "ar.tvplayer.tv",
        "com.nathnetwork.xciptv",
        "com.nst.iptvsmarters",
        "top.lampa",
        "tv.lampa",
        "com.lampa",
    };
    for (std::string_view prefix : kVideoPrefixes) {
        if (pkg == prefix || detail::starts_with_sv(pkg, prefix)) return true;
    }

    static constexpr std::string_view kVideoSegments[] = {
        "video", "videoplayer", "iptv", "televizor", "cinema", "kinopoisk",
        "torwall", "torrserve", "lampa", "smarttube", "youtube", "rutube",
        "vkvideo", "twitch", "netflix", "livetv", "droidlivetv", "kodi",
        "vlc", "mpv", "jellyfin", "plex", "ottnavigator", "smotrim",
    };
    for (std::string_view seg : kVideoSegments) {
        if (detail::has_package_segment(pkg, seg)) return true;
    }

    return false;
}

inline bool activity_looks_like_video_player(std::string_view component_or_class) {
    size_t slash = component_or_class.find('/');
    std::string cls = detail::to_lower_ascii(
        slash != std::string_view::npos ? component_or_class.substr(slash + 1) : component_or_class);
    if (cls.empty()) return false;

    static constexpr std::string_view kAudioOrShellTokens[] = {
        "music", "audio", "radio", "settings", "launcher", "home", "keyboard", "ime",
    };
    for (std::string_view tok : kAudioOrShellTokens) {
        if (detail::contains_sv(cls, tok)) return false;
    }

    static constexpr std::string_view kVideoClassTokens[] = {
        "video", "movie", "film", "cinema", "livetv", "tvplayer",
        "internalplayer", "exoplayer", "exoplay", "vlc", "watch",
        "stream", "playback", "playeractivity",
    };
    for (std::string_view tok : kVideoClassTokens) {
        if (detail::contains_sv(cls, tok)) return true;
    }
    return false;
}

inline std::vector<AudioFocusInfo> parse_audio_focus_entries(std::string_view audio_dump) {
    std::vector<AudioFocusInfo> entries;
    size_t start = audio_dump.find("Audio Focus stack entries");
    if (start == std::string_view::npos) {
        start = 0;
    } else {
        size_t nl = audio_dump.find('\n', start);
        start = (nl == std::string_view::npos) ? audio_dump.size() : (nl + 1);
    }

    size_t end = audio_dump.find("Audio event log", start);
    if (end == std::string_view::npos) end = audio_dump.size();
    std::string_view section = audio_dump.substr(start, end - start);

    // Reconstruct logical entries, handling both single-line dump output and
    // column-wrapped PTY continuation lines (which start at column 0).
    std::vector<std::string> lines;
    std::string current;
    size_t pos = 0;
    while (pos < section.size()) {
        size_t nl = section.find('\n', pos);
        if (nl == std::string_view::npos) nl = section.size();
        std::string_view raw = section.substr(pos, nl - pos);
        if (!raw.empty() && raw.back() == '\r') raw.remove_suffix(1);
        pos = nl + 1;

        std::string_view trimmed = detail::trim_sv(raw);
        if (trimmed.empty()) {
            if (!current.empty()) {
                lines.push_back(std::move(current));
                current.clear();
            }
            continue;
        }
        if (detail::starts_with_sv(trimmed, "No external focus policy") ||
            detail::starts_with_sv(trimmed, "Notify on duck") ||
            detail::starts_with_sv(trimmed, "In ring or call")) {
            if (!current.empty()) {
                lines.push_back(std::move(current));
                current.clear();
            }
            break;
        }
        if (detail::starts_with_sv(trimmed, "source:")) {
            if (!current.empty()) {
                lines.push_back(std::move(current));
                current.clear();
            }
            current.assign(trimmed);
        } else if (!current.empty()) {
            if (!raw.empty() && (raw.front() == ' ' || raw.front() == '\t')) {
                current.push_back(' ');
                current.append(trimmed);
            } else {
                // Non-indented continuation (PTY wrap mid-line/word)
                current.append(raw);
            }
        }
    }
    if (!current.empty()) lines.push_back(std::move(current));

    for (const std::string& line : lines) {
        std::string_view sv(line);
        size_t p_pack = sv.find("pack:");
        if (p_pack == std::string_view::npos) continue;
        AudioFocusInfo info;
        info.package = detail::read_token(sv, p_pack + 5, ",;");
        if (info.package == "--") info.package.clear();
        if (!is_valid_android_package_id(info.package)) continue;

        if (size_t p_gain = sv.find("gain:"); p_gain != std::string_view::npos) {
            info.gain = detail::read_token(sv, p_gain + 5, ",;");
        }
        if (size_t p_loss = sv.find("loss:"); p_loss != std::string_view::npos) {
            info.loss = detail::read_token(sv, p_loss + 5, ",;");
        }
        if (size_t p_usage = sv.find("usage="); p_usage != std::string_view::npos) {
            info.usage = detail::read_token(sv, p_usage + 6, ",;");
        }
        if (size_t p_ct = sv.find("content="); p_ct != std::string_view::npos) {
            info.content_type = detail::read_token(sv, p_ct + 8, ",;");
        }
        entries.push_back(std::move(info));
    }

    return entries;
}

inline std::vector<MediaSessionInfo> parse_media_session_entries(std::string_view media_dump) {
    std::vector<MediaSessionInfo> sessions;
    size_t start = media_dump.find("Sessions Stack");
    if (start == std::string_view::npos) return sessions;

    size_t nl0 = media_dump.find('\n', start);
    size_t pos = (nl0 == std::string_view::npos) ? media_dump.size() : (nl0 + 1);

    MediaSessionInfo cur;
    bool in_session = false;
    auto flush_cur = [&]() {
        if (in_session && is_valid_android_package_id(cur.package)) {
            sessions.push_back(cur);
        }
        cur = MediaSessionInfo{};
        in_session = false;
    };

    while (pos < media_dump.size()) {
        size_t nl = media_dump.find('\n', pos);
        if (nl == std::string_view::npos) nl = media_dump.size();
        std::string_view raw = media_dump.substr(pos, nl - pos);
        if (!raw.empty() && raw.back() == '\r') raw.remove_suffix(1);
        pos = nl + 1;

        std::string_view trimmed = detail::trim_sv(raw);
        if (trimmed.empty()) continue;

        // End of active Sessions Stack (never include historical "Audio playback" list!)
        if (!raw.empty() && raw.front() != ' ' && raw.front() != '\t') {
            break;
        }
        if (detail::starts_with_sv(trimmed, "Audio playback") ||
            detail::starts_with_sv(trimmed, "Record for full_user=")) {
            break;
        }

        size_t indent = 0;
        while (indent < raw.size() && raw[indent] == ' ') ++indent;

        if (indent <= 4 && detail::contains_sv(trimmed, "/") && detail::contains_sv(trimmed, "(userId=")) {
            flush_cur();
            in_session = true;
            size_t sp = trimmed.find(' ');
            if (sp != std::string_view::npos) {
                cur.tag = std::string(trimmed.substr(0, sp));
            }
            continue;
        }

        if (!in_session) continue;

        if (detail::starts_with_sv(trimmed, "package=")) {
            cur.package = detail::read_token(trimmed, 8, ",;");
        } else if (detail::starts_with_sv(trimmed, "active=")) {
            cur.active = detail::starts_with_sv(trimmed.substr(7), "true");
        } else if (detail::starts_with_sv(trimmed, "state=PlaybackState")) {
            if (size_t p_st = trimmed.find("state=", 6); p_st != std::string_view::npos) {
                int st = -1;
                const char* b = trimmed.data() + p_st + 6;
                const char* e = trimmed.data() + trimmed.size();
                auto r = std::from_chars(b, e, st);
                if (r.ec == std::errc{}) cur.playback_state = st;
            }
        } else if (size_t p_ct = trimmed.find("content="); p_ct != std::string_view::npos) {
            cur.content_type = detail::read_token(trimmed, p_ct + 8, ",;");
        }
    }
    flush_cur();
    return sessions;
}

inline ForegroundAppInfo parse_foreground_component(std::string_view dump) {
    auto extract_from_marker = [&](std::string_view marker) -> ForegroundAppInfo {
        size_t search_from = 0;
        while (search_from < dump.size()) {
            size_t m = dump.find(marker, search_from);
            if (m == std::string_view::npos) break;
            size_t line_end = dump.find('\n', m);
            if (line_end == std::string_view::npos) line_end = dump.size();
            std::string_view first_line = dump.substr(m, line_end - m);
            if (!first_line.empty() && first_line.back() == '\r') first_line.remove_suffix(1);

            std::string combined(first_line);
            // Join non-indented PTY wrap continuation line seamlessly
            if (line_end + 1 < dump.size()) {
                size_t next_nl = dump.find('\n', line_end + 1);
                if (next_nl == std::string_view::npos) next_nl = dump.size();
                std::string_view next_line = dump.substr(line_end + 1, next_nl - (line_end + 1));
                if (!next_line.empty() && next_line.back() == '\r') next_line.remove_suffix(1);
                if (!next_line.empty() && next_line.front() != ' ' && next_line.front() != '\t') {
                    combined.append(next_line);
                }
            }

            std::string_view slice(combined);
            size_t pos = 0;
            while (pos < slice.size()) {
                size_t slash = slice.find('/', pos);
                if (slash == std::string_view::npos) break;
                size_t tok_start = slash;
                while (tok_start > 0) {
                    char c = slice[tok_start - 1];
                    if (c == ' ' || c == '\t' || c == '{' || c == '=') break;
                    --tok_start;
                }
                size_t tok_end = slash + 1;
                while (tok_end < slice.size()) {
                    char c = slice[tok_end];
                    if (c == ' ' || c == '\t' || c == '}' || c == ',') break;
                    ++tok_end;
                }
                std::string_view pkg_part = slice.substr(tok_start, slash - tok_start);
                std::string_view cls_part = slice.substr(slash + 1, tok_end - (slash + 1));
                if (is_valid_android_package_id(pkg_part) && !cls_part.empty()) {
                    ForegroundAppInfo info;
                    info.package = std::string(pkg_part);
                    info.component = std::string(slice.substr(tok_start, tok_end - tok_start));
                    return info;
                }
                pos = tok_end + 1;
            }
            search_from = line_end + 1;
        }
        return {};
    };

    ForegroundAppInfo fallback_sysui;
    for (std::string_view marker : {
             std::string_view("mCurrentFocus="),
             std::string_view("mFocusedApp="),
             std::string_view("mResumedActivity:"),
             std::string_view("ResumedActivity:"),
             std::string_view("mHoldScreenWindow="),
         }) {
        ForegroundAppInfo info = extract_from_marker(marker);
        if (info.package.empty()) continue;
        if (info.package == "com.android.systemui" && fallback_sysui.package.empty()) {
            fallback_sysui = std::move(info);
            continue;
        }
        return info;
    }
    return fallback_sysui;
}

inline VideoStopPlan build_video_stop_plan(std::string_view audio_dump,
                                           std::string_view media_session_dump,
                                           std::string_view window_or_activity_dump) {
    VideoStopPlan plan;
    ForegroundAppInfo fg = parse_foreground_component(window_or_activity_dump);
    plan.foreground_package = fg.package;
    plan.foreground_component = fg.component;

    const auto focus_entries = parse_audio_focus_entries(audio_dump);
    const auto sessions = parse_media_session_entries(media_session_dump);

    // 1. Audio Focus stack (catches ExoPlayer / TorWall / IPTV apps even without MediaSession)
    for (const auto& entry : focus_entries) {
        const std::string& pkg = entry.package;
        if (!is_valid_android_package_id(pkg) ||
            is_protected_system_or_launcher_package(pkg) ||
            is_audio_only_package(pkg)) {
            continue;
        }
        const bool is_movie = (entry.content_type == "CONTENT_TYPE_MOVIE");
        const bool is_known_video = is_known_video_or_tv_package(pkg);
        const bool is_fg_or_browser_media =
            (entry.usage == "USAGE_MEDIA") &&
            (pkg == plan.foreground_package || is_browser_package(pkg));

        if (is_movie || is_known_video || is_fg_or_browser_media) {
            detail::push_unique(plan.packages_to_stop, pkg);
        }
    }

    // 2. Active MediaSession stack (catches YouTube TV, SmartTube, Kodi, VLC, Plex, browsers, etc.)
    for (const auto& sess : sessions) {
        const std::string& pkg = sess.package;
        if (!is_valid_android_package_id(pkg) ||
            is_protected_system_or_launcher_package(pkg) ||
            is_audio_only_package(pkg)) {
            continue;
        }
        const bool is_playing_state =
            (sess.playback_state == 3 || // PLAYING
             sess.playback_state == 4 || // FAST_FORWARDING
             sess.playback_state == 5 || // REWINDING
             sess.playback_state == 6 || // BUFFERING
             sess.playback_state == 8);  // CONNECTING
        const bool is_movie = (sess.content_type == "CONTENT_TYPE_MOVIE");
        const bool is_known_video = is_known_video_or_tv_package(pkg);
        const bool is_fg_player =
            (pkg == plan.foreground_package) &&
            (is_browser_package(pkg) || activity_looks_like_video_player(plan.foreground_component));

        if ((is_movie && (sess.active || is_playing_state)) ||
            (is_playing_state && (is_known_video || is_browser_package(pkg) || pkg == plan.foreground_package)) ||
            (sess.active && sess.playback_state != 0 && sess.playback_state != 1 &&
             (is_known_video || is_fg_player))) {
            detail::push_unique(plan.packages_to_stop, pkg);
        }
    }

    // 3. Foreground TV/video app (even if paused, muted, or buffering without audio focus yet)
    if (!plan.foreground_package.empty() &&
        is_valid_android_package_id(plan.foreground_package) &&
        !is_protected_system_or_launcher_package(plan.foreground_package) &&
        !is_audio_only_package(plan.foreground_package)) {
        if (is_known_video_or_tv_package(plan.foreground_package) ||
            activity_looks_like_video_player(plan.foreground_component)) {
            detail::push_unique(plan.packages_to_stop, plan.foreground_package);
        }
    }

    if (!plan.foreground_package.empty()) {
        plan.go_home = std::find(plan.packages_to_stop.begin(),
                                 plan.packages_to_stop.end(),
                                 plan.foreground_package) != plan.packages_to_stop.end();
    }
    return plan;
}

} // namespace openstation
