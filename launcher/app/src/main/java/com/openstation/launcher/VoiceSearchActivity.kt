package com.openstation.launcher

import android.app.Activity
import android.app.PendingIntent
import android.app.SearchManager
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import com.openstation.launcher.voice.DictationHttpClient
import com.openstation.launcher.voice.DictationStatusSnapshot
import com.openstation.launcher.voice.SpeechSearchPolicy
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles `android.speech.action.RECOGNIZE_SPEECH` and `WEB_SEARCH` for Android TV apps
 * (NUM, Lampa, Leanback search bars, browsers) using the station's local microphone & Sherpa ASR.
 */
class VoiceSearchActivity : ComponentActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val io: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor()

    @Volatile private var sessionId = ""
    @Volatile private var finishedResult = false
    private var pollFuture: ScheduledFuture<*>? = null
    private val finishingEarly = AtomicBoolean(false)

    private var statusText by mutableStateOf("Подключение к микрофону…")
    private var statusTone by mutableStateOf("info")
    private var transcriptText by mutableStateOf("")
    private var levelNorm by mutableFloatStateOf(0.08f)
    private var isError by mutableStateOf(false)
    private var doneEnabled by mutableStateOf(true)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StationAudioService.ensureStarted(this)
        val prompt = SpeechSearchPolicy.parsePromptText(intent?.getStringExtra(RecognizerIntent.EXTRA_PROMPT))
        val savedTheme = LiquidGlassKit.loadSavedThemeId(this)

        setContent {
            OpenStationTvTheme(themeId = savedTheme) {
                VoiceSearchScreen(
                    prompt = prompt,
                    statusText = statusText,
                    statusTone = statusTone,
                    transcript = transcriptText,
                    levelNorm = levelNorm,
                    isError = isError,
                    doneEnabled = doneEnabled,
                    onCancel = { cancelAndClose() },
                    onRetry = { startSession() },
                    onDone = { finishSessionEarly() }
                )
            }
        }
        startSession()
    }

    override fun onDestroy() {
        pollFuture?.cancel(false)
        val sid = sessionId
        if (!finishedResult && sid.isNotBlank()) {
            Thread { DictationHttpClient.cancel(sid) }.start()
        }
        io.shutdownNow()
        super.onDestroy()
    }

    private fun startSession() {
        pollFuture?.cancel(false)
        finishingEarly.set(false)
        val sid = "vs_${System.currentTimeMillis()}"
        sessionId = sid

        handler.post {
            isError = false
            doneEnabled = true
            transcriptText = ""
            statusTone = "info"
            statusText = "Запуск распознавания…"
            levelNorm = 0.08f
        }

        io.execute {
            val res = DictationHttpClient.start(sid)
            if (sessionId != sid) return@execute
            if (!res.ok) {
                handler.post { showErrorState(res.error) }
                return@execute
            }
            pollFuture = io.scheduleWithFixedDelay({
                if (sessionId != sid) return@scheduleWithFixedDelay
                val snap = DictationHttpClient.status(sid) ?: return@scheduleWithFixedDelay
                if (sessionId != sid) return@scheduleWithFixedDelay
                handler.post { renderSnapshot(sid, snap) }
            }, 60L, 80L, TimeUnit.MILLISECONDS)
        }
    }

    private fun renderSnapshot(sid: String, snap: DictationStatusSnapshot) {
        if (sessionId != sid || finishedResult) return
        when (snap.state) {
            "starting", "loading" -> {
                statusTone = "info"
                statusText = if (snap.state == "loading" || snap.modelLoading) {
                    "Загружаю модель речи…"
                } else {
                    "Подготовка микрофона…"
                }
            }
            "listening" -> {
                statusTone = "listening"
                statusText = "Слушаю — говорите"
                levelNorm = snap.level.coerceIn(0f, 1f)
                val clean = SpeechSearchPolicy.normalizeRecognizedQuery(snap.text)
                if (clean.isNotEmpty()) transcriptText = clean
            }
            "final" -> {
                pollFuture?.cancel(false)
                val clean = SpeechSearchPolicy.normalizeRecognizedQuery(snap.text)
                if (clean.isEmpty()) {
                    showErrorState("Речь не распознана — попробуйте сказать чуть громче")
                } else {
                    returnSuccess(clean)
                }
            }
            "error" -> {
                pollFuture?.cancel(false)
                showErrorState(snap.error.ifBlank { "Распознавание речи недоступно" })
            }
        }
    }

    private fun finishSessionEarly() {
        val sid = sessionId
        if (sid.isBlank() || finishedResult || !finishingEarly.compareAndSet(false, true)) return
        statusText = "Завершаю…"
        doneEnabled = false
        io.execute {
            val res = DictationHttpClient.stop(sid)
            if (sessionId != sid) return@execute
            handler.post {
                if (finishedResult) return@post
                val clean = SpeechSearchPolicy.normalizeRecognizedQuery(res.text)
                if (res.ok && clean.isNotEmpty()) {
                    returnSuccess(clean)
                } else {
                    showErrorState("Речь не распознана")
                }
            }
        }
    }

    private fun showErrorState(msg: String) {
        pollFuture?.cancel(false)
        finishingEarly.set(false)
        levelNorm = 0f
        statusTone = "error"
        statusText = msg
        isError = true
    }

    private fun returnSuccess(query: String) {
        if (finishedResult) return
        finishedResult = true
        pollFuture?.cancel(false)
        val maxResults = intent?.getIntExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5) ?: 5
        val results = SpeechSearchPolicy.buildResultsList(query, maxResults)
        val outIntent = Intent().apply {
            putStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS, results)
            putExtra(RecognizerIntent.EXTRA_CONFIDENCE_SCORES, SpeechSearchPolicy.buildConfidenceArray(results.size))
        }
        @Suppress("DEPRECATION")
        val pi = intent?.getParcelableExtra<PendingIntent>(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT)
        if (pi != null) {
            try {
                val fill = Intent(outIntent)
                intent?.getBundleExtra(RecognizerIntent.EXTRA_RESULTS_PENDINGINTENT_BUNDLE)?.let {
                    fill.putExtras(it)
                }
                fill.putExtra(SearchManager.QUERY, query)
                pi.send(this, Activity.RESULT_OK, fill)
            } catch (_: Throwable) {}
        }
        setResult(Activity.RESULT_OK, outIntent)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    private fun cancelAndClose() {
        if (finishedResult) return
        finishedResult = true
        pollFuture?.cancel(false)
        val sid = sessionId
        sessionId = ""
        if (sid.isNotBlank()) Thread { DictationHttpClient.cancel(sid) }.start()
        setResult(Activity.RESULT_CANCELED)
        finish()
        @Suppress("DEPRECATION")
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }
}

@Composable
private fun VoiceSearchScreen(
    prompt: String,
    statusText: String,
    statusTone: String,
    transcript: String,
    levelNorm: Float,
    isError: Boolean,
    doneEnabled: Boolean,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDone: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val doneFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }

    BackHandler { onCancel() }

    LaunchedEffect(isError) {
        if (isError) {
            runCatching { retryFocus.requestFocus() }
        } else {
            runCatching { doneFocus.requestFocus() }
        }
    }

    val micScale by animateFloatAsState(
        targetValue = 1f + levelNorm * 0.24f,
        animationSpec = tween(durationMillis = 90),
        label = "micScale"
    )
    val accentColor = when (statusTone) {
        "listening" -> palette.success
        "error" -> palette.danger
        else -> palette.accent
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBD06080E))
            .padding(horizontal = 48.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        TvCardContainer(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth(),
            cornerRadius = 24.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .scale(micScale)
                        .clip(CircleShape)
                        .background(accentColor.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(36.dp)
                    )
                }

                Text(
                    text = prompt,
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary,
                    textAlign = TextAlign.Center
                )

                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = accentColor,
                    textAlign = TextAlign.Center
                )

                TvProgressTrack(
                    progress = if (isError) 0f else (0.08f + levelNorm * 0.92f).coerceIn(0f, 1f),
                    height = 6.dp,
                    fillColor = accentColor
                )

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp),
                    shape = RoundedCornerShape(14.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, palette.border))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = transcript.ifBlank { "Распознанный текст появится здесь" },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (transcript.isBlank()) palette.textMuted else palette.textPrimary,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvActionButton(
                        text = "Отмена",
                        tone = TvButtonTone.Ghost,
                        onClick = onCancel
                    )
                    if (isError) {
                        TvActionButton(
                            text = "Повторить",
                            tone = TvButtonTone.Primary,
                            onClick = onRetry,
                            modifier = Modifier.focusRequester(retryFocus)
                        )
                    } else {
                        TvActionButton(
                            text = "Готово",
                            tone = TvButtonTone.Primary,
                            enabled = doneEnabled,
                            onClick = onDone,
                            modifier = Modifier.focusRequester(doneFocus)
                        )
                    }
                }
            }
        }
    }
}
