package com.openstation.launcher.util

import android.os.SystemClock
import org.json.JSONObject
import java.util.Locale

fun formatTimerDuration(sec: Int): String {
    val s = sec.coerceAtLeast(0)
    return if (s >= 3600) {
        String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
    } else {
        String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }
}

fun timerRemainingSec(t: JSONObject, fetchedAtMs: Long): Int =
    t.optInt("remainingSec", 0) - ((SystemClock.elapsedRealtime() - fetchedAtMs) / 1000L).toInt()
