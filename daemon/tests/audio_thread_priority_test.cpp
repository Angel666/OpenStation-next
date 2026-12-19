#include "hw/audio_thread_priority.hpp"

#include <cassert>
#include <string>

int main() {
    // 1. Closed PCM status yields 0.
    assert(openstation::parse_pcm_status_owner_pid("closed\n") == 0);
    assert(openstation::parse_pcm_status_owner_pid("") == 0);

    // 2. Running Amlogic pcm0p status yields exact owner_pid TID.
    const std::string running_status =
        "state: RUNNING\n"
        "owner_pid   : 4871\n"
        "trigger_time: 12345.678901234\n"
        "tstamp      : 12346.123456789\n"
        "delay       : 2048\n"
        "avail       : 1024\n"
        "avail_max   : 3072\n";
    assert(openstation::parse_pcm_status_owner_pid(running_status) == 4871);

    // 3. Whitespace / tab variation.
    assert(openstation::parse_pcm_status_owner_pid("state: XRUN\nowner_pid:\t9012 \n") == 9012);

    // 4. Process cmdline identification.
    assert(openstation::is_audio_hal_process_cmdline(
        std::string("/vendor/bin/hw/android.hardware.audio@2.0-service\0", 52)));
    assert(!openstation::is_audio_hal_process_cmdline("/system/bin/audioserver"));
    assert(!openstation::is_audio_hal_process_cmdline(""));

    // 5. Thread comm matching.
    assert(openstation::should_boost_audio_hal_thread("amlAudioMixer16\n"));
    assert(openstation::should_boost_audio_hal_thread("amlAudioMixer32"));
    assert(openstation::should_boost_audio_hal_thread("writer\n"));
    assert(!openstation::should_boost_audio_hal_thread("Binder:4865_1\n"));
    assert(!openstation::should_boost_audio_hal_thread("HidrawThread\n"));
    assert(!openstation::should_boost_audio_hal_thread("ATVRemoteAudioH\n"));

    return 0;
}
