package com.openstation.launcher.ui.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.openstation.launcher.voice.AssistantDisplayPolicy
import com.openstation.launcher.voice.AssistantPersonalities
import java.util.concurrent.CopyOnWriteArraySet
import kotlin.math.min

/**
 * Shared thread-safe telemetry hub read by Compose canvases (at VSync 60fps)
 * and listened to by MainActivity / AliceOverlayManager for transcript & state changes.
 */
object LiveOrbState {
    fun interface StateListener {
        fun onOrbStateChanged()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<StateListener>()
    @Volatile
    private var notifyPending = false

    @Volatile var assistantState: String = "idle"
    @Volatile var liveUserText: String = ""
    @Volatile var liveModelText: String = ""
    @Volatile var lastModelText: String = ""
    @Volatile var lastError: String = ""
    @Volatile var lastActiveAtMs: Long = 0L
    @Volatile var lastReplyAtMs: Long = 0L

    @Volatile var ttsRms: Float = 0f
    @Volatile var micRms: Float = 0f

    @Volatile var musicPlaying: Boolean = false
    @Volatile var musicBass: Float = 0f
    @Volatile var musicMid: Float = 0f
    @Volatile var musicHigh: Float = 0f
    @Volatile var musicOverall: Float = 0f

    @Volatile var clockStyle: String = "classic"
    @Volatile var visualizerStyle: String = "pulse_bars"
    @Volatile var autoMusicVisualizer: Boolean = true
    @Volatile var previewUntilMs: Long = 0L
    @Volatile private var styleSyncedOnce: Boolean = false
    @Volatile var assistantName: String = "Алиса"
    @Volatile var assistantVoice: String = "Aoede"

    fun effectiveName(): String =
        assistantName.trim().ifEmpty { "Алиса" }

    fun assistantIsMale(): Boolean =
        AssistantPersonalities.isMaleVoice(assistantVoice)

    fun isGrammaticallyMale(): Boolean =
        assistantIsMale() || AssistantPersonalities.isLikelyMaleName(effectiveName())

    fun readyWord(caps: Boolean = false): String =
        if (isGrammaticallyMale()) (if (caps) "ГОТОВ" else "готов") else (if (caps) "ГОТОВА" else "готова")

    fun activeWord(): String =
        if (isGrammaticallyMale()) "активен" else "активна"

    fun offWord(): String =
        if (isGrammaticallyMale()) "выключен" else "выключена"

    fun updateAssistantPersona(name: String?, voice: String?) {
        val cleanName = name?.trim().orEmpty()
        if (cleanName.isNotEmpty()) {
            assistantName = cleanName
        }
        val cleanVoice = voice?.trim().orEmpty()
        if (cleanVoice.isNotEmpty()) {
            assistantVoice = cleanVoice
        }
    }

    @Volatile var weatherTemp: Int = 0
    @Volatile var weatherCondition: String = ""
    @Volatile var weatherConditionText: String = ""
    @Volatile var weatherCity: String = ""
    @Volatile var weatherValid: Boolean = false
    @Volatile var weatherTimestampMs: Long = 0L
    @Volatile var weatherUpdatedEpoch: Long = 0L

    val rawBands = FloatArray(24)

    fun addListener(l: StateListener) {
        listeners.add(l)
    }

    fun removeListener(l: StateListener) {
        listeners.remove(l)
    }

    fun updateStyles(clock: String?, visualizer: String?, autoVis: Boolean?) {
        var changed = false
        if (!clock.isNullOrBlank() && clock != clockStyle) {
            clockStyle = clock
            changed = true
        }
        if (!visualizer.isNullOrBlank() && visualizer != visualizerStyle) {
            visualizerStyle = visualizer
            if (styleSyncedOnce) {
                previewUntilMs = System.currentTimeMillis() + 6500L
            }
            changed = true
        }
        styleSyncedOnce = true
        if (autoVis != null && autoVis != autoMusicVisualizer) {
            autoMusicVisualizer = autoVis
            changed = true
        }
        if (changed) notifyListenersDebounced()
    }

    fun updateWeather(
        valid: Boolean,
        temp: Int,
        cond: String,
        text: String,
        city: String,
        updatedEpoch: Long = 0L
    ) {
        weatherValid = valid
        weatherTemp = temp
        weatherCondition = cond
        weatherConditionText = text
        weatherCity = city
        weatherTimestampMs = SystemClock.elapsedRealtime()
        if (updatedEpoch > 0L) {
            weatherUpdatedEpoch = updatedEpoch
        }
        notifyListenersDebounced()
    }

    fun notifyListenersDebounced() {
        if (notifyPending) return
        notifyPending = true
        mainHandler.post {
            notifyPending = false
            for (l in listeners) {
                try {
                    l.onOrbStateChanged()
                } catch (_: Throwable) {}
            }
        }
    }

    fun updateAssistantEvent(
        state: String,
        liveUser: String,
        liveModel: String,
        lastModel: String,
        error: String
    ) {
        val prevState = assistantState
        val now = SystemClock.elapsedRealtime()
        assistantState = state
        if (state != "idle" && state != "error") {
            lastActiveAtMs = now
        }
        liveUserText = liveUser
        liveModelText = liveModel
        if (lastModel.isNotBlank()) {
            if (lastModel != lastModelText && (state != "idle" || prevState != "idle")) lastReplyAtMs = now
            lastModelText = lastModel
        } else if (liveModel.isNotBlank()) {
            if (liveModel != lastModelText) lastReplyAtMs = now
            lastModelText = liveModel
        } else if (state == "connecting" && prevState == "idle") {
            lastModelText = ""
            lastError = ""
        }
        if (error.isNotBlank()) {
            if (error != lastError && (state != "idle" || prevState != "idle")) lastReplyAtMs = now
            lastError = error
        }
        if (state == "idle") {
            if (prevState != "idle" && (lastModelText.isNotBlank() || lastError.isNotBlank())) lastReplyAtMs = now
            ttsRms = 0f
            micRms = 0f
        }
        notifyListenersDebounced()
    }

    fun updateVoiceLevel(state: String, tts: Float, mic: Float) {
        val changed = (state.isNotEmpty() && state != assistantState)
        if (state.isNotEmpty()) {
            if (changed && state == "idle" && (lastModelText.isNotBlank() || lastError.isNotBlank())) {
                lastReplyAtMs = SystemClock.elapsedRealtime()
            }
            assistantState = state
            if (state != "idle" && state != "error") {
                lastActiveAtMs = SystemClock.elapsedRealtime()
            }
        }
        ttsRms = tts.coerceIn(0f, 1f)
        micRms = mic.coerceIn(0f, 1f)
        if (changed) notifyListenersDebounced()
    }

    fun updateMusicSpectrum(bands: FloatArray, playing: Boolean) {
        musicPlaying = playing
        if (bands.size < 24) return
        synchronized(rawBands) {
            val len = min(bands.size, rawBands.size)
            System.arraycopy(bands, 0, rawBands, 0, len)
        }
        var bass = 0f
        for (i in 0..4) bass += bands[i]
        bass /= 5f

        var mid = 0f
        for (i in 5..14) mid += bands[i]
        mid /= 10f

        var high = 0f
        for (i in 15..23) high += bands[i]
        high /= 9f

        musicBass = bass.coerceIn(0f, 1f)
        musicMid = mid.coerceIn(0f, 1f)
        musicHigh = high.coerceIn(0f, 1f)
        musicOverall = (bass * 0.45f + mid * 0.35f + high * 0.20f).coerceIn(0f, 1f)
    }

    fun bestDisplayText(): String {
        return AssistantDisplayPolicy.text(
            assistantState,
            liveModelText,
            lastModelText,
            liveUserText,
            lastError,
            lastReplyAtMs,
            SystemClock.elapsedRealtime()
        )
    }
}

/**
 * Compatibility shim retained so existing startup callers do not fail if referenced.
 */
object AliceOrbFrames {
    @Volatile var loaded: Boolean = true
        private set

    @Suppress("UNUSED_PARAMETER")
    fun preloadAsync(context: Context, onReady: (() -> Unit)? = null) {
        loaded = true
        if (onReady != null) {
            Handler(Looper.getMainLooper()).post(onReady)
        }
    }
}
