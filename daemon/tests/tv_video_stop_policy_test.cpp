#include "system/tv_video_stop_policy.hpp"

#include <cassert>
#include <string>
#include <vector>

namespace {

bool contains_pkg(const std::vector<std::string>& pkgs, const std::string& target) {
    for (const auto& p : pkgs) {
        if (p == target) return true;
    }
    return false;
}

} // namespace

int main() {
    using namespace openstation;

    // 1. Package classification sanity checks
    assert(is_protected_system_or_launcher_package("com.openstation.launcher"));
    assert(is_protected_system_or_launcher_package("com.openstation.ime"));
    assert(is_protected_system_or_launcher_package("com.android.bluetooth"));
    assert(is_protected_system_or_launcher_package("com.android.systemui"));
    assert(is_protected_system_or_launcher_package("com.yandex.tv.home"));

    assert(is_audio_only_package("com.openstation.launcher"));
    assert(is_audio_only_package("com.android.bluetooth"));
    assert(is_audio_only_package("ru.yandex.music"));
    assert(is_audio_only_package("com.yandex.tv.music"));
    assert(is_audio_only_package("com.spotify.tv.android"));
    assert(is_audio_only_package("com.spotify.music"));
    assert(is_audio_only_package("com.google.android.apps.youtube.music"));
    assert(is_audio_only_package("com.aimp.player"));
    assert(is_audio_only_package("ru.zvuk.app"));

    assert(!is_known_video_or_tv_package("com.google.android.apps.youtube.music"));
    assert(!is_known_video_or_tv_package("com.yandex.tv.music"));
    assert(!is_known_video_or_tv_package("com.openstation.launcher"));

    assert(is_known_video_or_tv_package("com.tv.torwall"));
    assert(is_known_video_or_tv_package("com.iptv.televizor"));
    assert(is_known_video_or_tv_package("com.google.android.youtube.tv"));
    assert(is_known_video_or_tv_package("com.liskovsoft.smarttubetv"));
    assert(is_known_video_or_tv_package("com.droidlogic.droidlivetv"));
    assert(is_known_video_or_tv_package("com.yandex.tv.live"));
    assert(is_known_video_or_tv_package("ru.kinopoisk"));
    assert(is_known_video_or_tv_package("ru.rutube.app"));
    assert(is_known_video_or_tv_package("com.vk.vkvideo"));
    assert(is_known_video_or_tv_package("org.videolan.vlc"));
    assert(is_known_video_or_tv_package("org.xbmc.kodi"));

    // 2. Real device capture: TorWall playing movie (Audio Focus CONTENT_TYPE_MOVIE, no MediaSession)
    //    while OpenStationMusic holds Media button session & A2dpMediaBrowserService is active=true.
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@a2ec72d -- pack: com.tv.torwall -- client: android.media.AudioManager@b3133eel@14181cc -- gain: GAIN -- flags:  -- los\n"
            "s: none -- notified: false -- uid: 10060 -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MOVIE flags=0x0 tags= bundle=null -- sdk:37\n"
            "\n"
            "No external focus policy\n"
            "Audio event log: focus commands as seen by MediaFocusControl\n"
            "  04-12 10:00:00 requestAudioFocus() from com.openstation.launcher\n";

        const char* media_dump =
            "MEDIA SESSION SERVICE (dumpsys media_session)\n"
            "Record for full_user=0\n"
            "  Media button session is com.openstation.launcher/OpenStationMusic (userId=0)\n"
            "  Sessions Stack - have 3 sessions:\n"
            "    A2dpMediaBrowserService com.android.bluetooth/A2dpMediaBrowserService (userId=0)\n"
            "      package=com.android.bluetooth\n"
            "      active=true\n"
            "      state=null\n"
            "    OpenStationMusic com.openstation.launcher/OpenStationMusic (userId=0)\n"
            "      package=com.openstation.launcher\n"
            "      active=false\n"
            "      state=null\n"
            "    OpenStationRadio com.openstation.launcher/OpenStationRadio (userId=0)\n"
            "      package=com.openstation.launcher\n"
            "      active=false\n"
            "      state=null\n"
            "Audio playback (lastly played comes first)\n"
            "  uid=10060 packages=com.tv.torwall\n"
            "  uid=10061 packages=com.iptv.televizor\n"
            "  uid=10062 packages=com.openstation.launcher\n";

        const char* win_dump =
            "  mCurrentFocus=Window{8a537a4 u0 com.tv.torwall/com.tv.torwall.presentation.player.internal.InternalPlayerActivity}\n"
            "  mFocusedApp=AppWindowToken{ae1930c token=Token{51eae3f ActivityRecord{90d3a5e u0 com.tv.torwall/.presentation.player.internal.InternalPlayerActivity\n"
            " t92}}}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.foreground_package == "com.tv.torwall");
        assert(plan.go_home == true);
        assert(plan.packages_to_stop.size() == 1);
        assert(plan.packages_to_stop[0] == "com.tv.torwall");
    }

    // 3. Yandex Music playing + historical video apps in "Audio playback" list -> STOP NOTHING!
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@1111 -- pack: com.openstation.launcher -- client: ym -- gain: GAIN -- flags:  -- loss: none -- uid: 10062 -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC flags=0x0\n"
            "No external focus policy\n";

        const char* media_dump =
            "Record for full_user=0\n"
            "  Media button session is com.openstation.launcher/OpenStationMusic (userId=0)\n"
            "  Sessions Stack - have 2 sessions:\n"
            "    OpenStationMusic com.openstation.launcher/OpenStationMusic (userId=0)\n"
            "      package=com.openstation.launcher\n"
            "      active=true\n"
            "      state=PlaybackState {state=3, position=42100}\n"
            "    A2dpMediaBrowserService com.android.bluetooth/A2dpMediaBrowserService (userId=0)\n"
            "      package=com.android.bluetooth\n"
            "      active=true\n"
            "      state=null\n"
            "Audio playback (lastly played comes first)\n"
            "  uid=10060 packages=com.tv.torwall\n"
            "  uid=10061 packages=com.iptv.televizor\n";

        const char* win_dump =
            "  mCurrentFocus=Window{999 u0 com.openstation.launcher/com.openstation.launcher.YandexMusicActivity}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.foreground_package == "com.openstation.launcher");
        assert(plan.go_home == false);
        assert(plan.packages_to_stop.empty());
    }

    // 4. Spotify TV playing (with YouTube TV previously paused/inactive) -> Spotify preserved!
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@2222 -- pack: com.spotify.tv.android -- gain: GAIN -- loss: none -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC\n";

        const char* media_dump =
            "Record for full_user=0\n"
            "  Sessions Stack - have 2 sessions:\n"
            "    Spotify com.spotify.tv.android/Spotify (userId=0)\n"
            "      package=com.spotify.tv.android\n"
            "      active=true\n"
            "      state=PlaybackState {state=3, position=15000}\n"
            "    YouTube com.google.android.youtube.tv/yt (userId=0)\n"
            "      package=com.google.android.youtube.tv\n"
            "      active=false\n"
            "      state=PlaybackState {state=1, position=0}\n";

        const char* win_dump =
            "  mCurrentFocus=Window{777 u0 com.spotify.tv.android/com.spotify.tv.android.SpotifyTvActivity}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.go_home == false);
        assert(plan.packages_to_stop.empty());
    }

    // 5. IPTV Televizor playing TV channel (with CONTENT_TYPE_UNKNOWN) while OpenStationMusic is in Sessions Stack
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@3333 -- pack: com.iptv.televizor -- gain: GAIN -- loss: LOSS_TRANSIENT -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_UNKNOWN\n";

        const char* media_dump =
            "Record for full_user=0\n"
            "  Sessions Stack - have 1 sessions:\n"
            "    OpenStationMusic com.openstation.launcher/OpenStationMusic (userId=0)\n"
            "      package=com.openstation.launcher\n"
            "      active=true\n"
            "      state=PlaybackState {state=3, position=1000}\n";

        const char* win_dump =
            "  mCurrentFocus=Window{100 u0 com.android.systemui/com.android.systemui.VolumeDialog}\n"
            "  mFocusedApp=AppWindowToken{200 ActivityRecord{300 u0 com.iptv.televizor/.PlayerActivity t45}}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.foreground_package == "com.iptv.televizor");
        assert(plan.go_home == true);
        assert(plan.packages_to_stop.size() == 1);
        assert(plan.packages_to_stop[0] == "com.iptv.televizor");
    }

    // 6. Unknown third-party cinema app playing in background PiP / AudioFocus with CONTENT_TYPE_MOVIE
    //    while user is on Launcher home screen listening to Radio -> stop ONLY the unknown video app!
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@4444 -- pack: org.example.homemedia -- gain: GAIN -- loss: none -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MOVIE\n"
            "  source:android.os.BinderProxy@5555 -- pack: com.openstation.launcher -- gain: GAIN -- loss: LOSS_TRANSIENT -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC\n";

        const char* media_dump =
            "Record for full_user=0\n"
            "  Sessions Stack - have 1 sessions:\n"
            "    OpenStationRadio com.openstation.launcher/OpenStationRadio (userId=0)\n"
            "      package=com.openstation.launcher\n"
            "      active=true\n"
            "      state=PlaybackState {state=3, position=5000}\n";

        const char* win_dump =
            "  mCurrentFocus=Window{500 u0 com.openstation.launcher/com.openstation.launcher.MainActivity}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.foreground_package == "com.openstation.launcher");
        assert(plan.go_home == false);
        assert(plan.packages_to_stop.size() == 1);
        assert(plan.packages_to_stop[0] == "org.example.homemedia");
    }

    // 7. Browser playing HTML5 video in foreground + background YouTube TV active MediaSession
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@6666 -- pack: com.phlox.tvwebbrowser -- gain: GAIN -- loss: none -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MOVIE\n";

        const char* media_dump =
            "Record for full_user=0\n"
            "  Sessions Stack - have 2 sessions:\n"
            "    ChromeSession com.phlox.tvwebbrowser/MediaSession (userId=0)\n"
            "      package=com.phlox.tvwebbrowser\n"
            "      active=true\n"
            "      state=PlaybackState {state=3, position=9000}\n"
            "    YouTubeTV com.google.android.youtube.tv/yt (userId=0)\n"
            "      package=com.google.android.youtube.tv\n"
            "      active=true\n"
            "      state=PlaybackState {state=6, position=12000}\n";

        const char* win_dump =
            "  mCurrentFocus=Window{800 u0 com.phlox.tvwebbrowser/com.phlox.tvwebbrowser.activity.main.MainActivity}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.go_home == true);
        assert(plan.packages_to_stop.size() == 2);
        assert(contains_pkg(plan.packages_to_stop, "com.phlox.tvwebbrowser"));
        assert(contains_pkg(plan.packages_to_stop, "com.google.android.youtube.tv"));
    }

    // 8. YouTube Music in foreground with MediaSession PLAYING -> must NOT be stopped!
    {
        const char* audio_dump =
            "Audio Focus stack entries (last is top of stack):\n"
            "  source:android.os.BinderProxy@7777 -- pack: com.google.android.apps.youtube.music -- gain: GAIN -- loss: none -- attr: AudioAttributes: usage=USAGE_MEDIA content=CONTENT_TYPE_MUSIC\n";

        const char* media_dump =
            "Record for full_user=0\n"
            "  Sessions Stack - have 1 sessions:\n"
            "    YTM com.google.android.apps.youtube.music/YTM (userId=0)\n"
            "      package=com.google.android.apps.youtube.music\n"
            "      active=true\n"
            "      state=PlaybackState {state=3, position=1234}\n";

        const char* win_dump =
            "  mCurrentFocus=Window{900 u0 com.google.android.apps.youtube.music/.activities.MusicActivity}\n";

        const VideoStopPlan plan = build_video_stop_plan(audio_dump, media_dump, win_dump);
        assert(plan.go_home == false);
        assert(plan.packages_to_stop.empty());
    }

    return 0;
}
