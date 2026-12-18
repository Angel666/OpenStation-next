package com.openstation.launcher

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.wifi.WifiManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BluetoothSearching
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SmartToy
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.station.OtaUiGuard
import com.openstation.launcher.station.SetupAddress
import com.openstation.launcher.station.StationCapabilities
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvDialogOverlay
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.components.TvTextInputField
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.overlay.MiscRepairDialogHelper
import com.openstation.launcher.ui.overlay.MiscRepairModal
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import com.openstation.launcher.util.LocalNetworkAddress
import com.openstation.launcher.util.QrGenerator
import com.openstation.launcher.voice.AssistantPersonalities
import kotlinx.coroutines.isActive
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

class SetupWizardActivity : ComponentActivity() {

    companion object {
        const val PREFS_NAME = "openstation_launcher_prefs"
        const val KEY_WIZARD_DISMISSED_VER = "wizard_dismissed_ver"
        const val CURRENT_WIZARD_VER = 2
        const val EXTRA_MANUAL = "manual"
        const val EXTRA_POST_OTA_VER = "post_ota_version"
        private const val TOTAL_STEPS = 7
    }

    private val handler = Handler(Looper.getMainLooper())
    private val miscRepairHelper by lazy { MiscRepairDialogHelper(this, handler) }

    private var currentStep by mutableIntStateOf(1)
    private var manualLaunch = false
    private var postOtaVersion by mutableStateOf("")
    private var postOtaPendingState by mutableStateOf(false)
    private var initialSetupCompleted: Boolean? = null

    private var qrUrl by mutableStateOf<String?>(null)
    private var qrBitmap by mutableStateOf<ImageBitmap?>(null)

    // Modals
    private var showAssistantNameDialog by mutableStateOf(false)
    private var assistantNameDraft by mutableStateOf("")
    private var showGeminiKeyDialog by mutableStateOf(false)
    private var geminiKeyDraft by mutableStateOf("")
    private var finishingWizard by mutableStateOf(false)

    // Cached state from daemon
    private var curIp by mutableStateOf("")
    private var curWifiSsid by mutableStateOf("")
    private var curFwVersion by mutableStateOf(BuildConfig.VERSION_NAME)
    private var curAgentMode by mutableStateOf(true)
    private var curDnsMode by mutableStateOf("")
    private var curDnsHost by mutableStateOf("")
    private var curOtaState by mutableStateOf("idle")
    private var curOtaBusy by mutableStateOf(false)
    private var curOtaLatest by mutableStateOf("")
    private var curOtaUpdateAvailable by mutableStateOf(false)
    private var curOtaPct by mutableIntStateOf(0)
    private var curOtaProgressText by mutableStateOf("")
    private var curOtaChangelog by mutableStateOf("")
    private var curOtaError by mutableStateOf("")
    private var curHasKey by mutableStateOf(false)
    private var curAssistantName by mutableStateOf("Алиса")
    private var curWakePhrase by mutableStateOf("alisa")
    private var curWakeEngine by mutableStateOf("kws")
    private var curStockFallback by mutableStateOf(false)
    private var curAvailableWakePhrases by mutableStateOf<Set<String>>(emptySet())
    private var curVoice by mutableStateOf("Aoede")
    private var curProxyHost by mutableStateOf("ai-pool.comss.one")
    private var curWakeEn by mutableStateOf(true)
    private var curKwsReady by mutableStateOf(false)
    private var curVadSpeech by mutableStateOf(false)
    private var curAudioRms by mutableIntStateOf(0)
    private var curAudioNoise by mutableIntStateOf(0)
    private var curMusicLoggedIn by mutableStateOf(false)
    private var curMusicUser by mutableStateOf("")
    private var curMusicPlus by mutableStateOf(false)
    private var curRoute by mutableStateOf("auto")
    private var curEq by mutableStateOf("balanced")
    private var curRingMode by mutableStateOf("music")
    private var curRingColorHex by mutableStateOf("#00d4ff")
    private var curAutoBri by mutableStateOf(true)
    private var curActShort by mutableStateOf("assistant")
    private var activePromptPreset by mutableStateOf("")

    // Alice connection test status
    private var aliceTestState by mutableStateOf<String?>(null) // null, "testing", "ok", "err"
    private var aliceTestMessage by mutableStateOf("")

    // BLE remote pairing status
    private var bleAutoStarted = false
    private var remoteAutoSearching by mutableStateOf(false)
    private var remoteConnected by mutableStateOf(false)
    private var remoteBonded by mutableStateOf(false)
    private var remoteName by mutableStateOf("")
    private var remoteBatteryPct by mutableIntStateOf(-1)
    private var remoteSearchDetail by mutableStateOf("Ищем пульт по Bluetooth LE...")

    private val remoteRetryRunnable = Runnable {
        if (!isFinishing && !isDestroyed && currentStep == 1) {
            startRemoteAutoPair()
        }
    }

    private val pollRunnable = object : Runnable {
        override fun run() {
            pollDaemonStatus()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiquidGlassKit.ensureInitialized(this)
        manualLaunch = intent?.getBooleanExtra(EXTRA_MANUAL, false) ?: false
        postOtaVersion = intent?.getStringExtra(EXTRA_POST_OTA_VER)?.trim().orEmpty()
        StationAudioService.ensureStarted(this)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleWizardBack()
            }
        })

        setContent {
            OpenStationTvTheme {
                SetupWizardTvScreen()
            }
        }

        updateQrCodes(LocalNetworkAddress.find(this))
        pollDaemonStatus()

        if (!bleAutoStarted) {
            bleAutoStarted = true
            handler.postDelayed({
                if (!isFinishing && !isDestroyed && currentStep == 1) {
                    startRemoteAutoPair()
                }
            }, 450L)
        }
    }

    override fun onResume() {
        super.onResume()
        StationAudioService.ensureStarted(this)
        handler.removeCallbacks(pollRunnable)
        handler.post(pollRunnable)
        if (currentStep == 1) {
            val st = StationAudioService.instance?.bleRemoteManager?.getRemoteStatus()
            if (st?.connected != true && !remoteAutoSearching) {
                handler.postDelayed(remoteRetryRunnable, 350L)
            }
        }
    }

    override fun onPause() {
        handler.removeCallbacks(pollRunnable)
        handler.removeCallbacks(remoteRetryRunnable)
        miscRepairHelper.dismissIfShowing()
        super.onPause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        try {
            StationAudioService.instance?.bleRemoteManager?.stopScan()
        } catch (_: Throwable) {
        }
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK && event?.repeatCount == 0) {
            handleWizardBack()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleWizardBack() {
        when {
            showAssistantNameDialog -> showAssistantNameDialog = false
            showGeminiKeyDialog -> showGeminiKeyDialog = false
            currentStep > 1 -> goToStep(currentStep - 1)
            else -> dismissWizardAndFinish(markSkipped = true)
        }
    }

    private fun goToStep(step: Int) {
        val target = step.coerceIn(1, TOTAL_STEPS)
        currentStep = target
        if (target == 1) {
            val st = StationAudioService.instance?.bleRemoteManager?.getRemoteStatus()
            if (st?.connected != true && !remoteAutoSearching) {
                handler.removeCallbacks(remoteRetryRunnable)
                handler.postDelayed(remoteRetryRunnable, 350L)
            }
        } else {
            handler.removeCallbacks(remoteRetryRunnable)
            remoteAutoSearching = false
        }
    }

    private fun dismissWizardAndFinish(markSkipped: Boolean) {
        if (markSkipped) {
            getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                .edit()
                .putInt(KEY_WIZARD_DISMISSED_VER, CURRENT_WIZARD_VER)
                .apply()
            postAsync("http://127.0.0.1:8080/api/setup/dismiss_ota_wizard", "{}")
        }
        finish()
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun SetupWizardTvScreen() {
        val palette = LocalOpenStationPalette.current
        val nextFocusRequester = remember { FocusRequester() }
        val finishFocusRequester = remember { FocusRequester() }

        LaunchedEffect(currentStep) {
            if (currentStep == TOTAL_STEPS) {
                runCatching { finishFocusRequester.requestFocus() }
            } else {
                runCatching { nextFocusRequester.requestFocus() }
            }
        }

        val otaBannerVer = postOtaVersion.ifEmpty { if (postOtaPendingState) curFwVersion else "" }
        val stepLabels = remember {
            listOf("1. Пульт", "2. Wi-Fi", "3. OTA", "4. Алиса", "5. Музыка", "6. Свет", "7. Финал")
        }

        TvScreenBackground {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 48.dp, vertical = 22.dp)
                ) {
                    // Header bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "OpenStation Max",
                                style = MaterialTheme.typography.titleLarge,
                                color = Color(0xFFF5DFB0),
                                fontWeight = FontWeight.Bold
                            )
                            TvPill(
                                text = if (otaBannerVer.isNotEmpty()) "OTA v$otaBannerVer" else "v$curFwVersion",
                                selected = otaBannerVer.isNotEmpty(),
                                badgeColor = if (otaBannerVer.isNotEmpty()) Color(0xFFE8C686) else palette.success
                            )
                        }

                        LazyRow(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 16.dp)
                                .focusRestorer(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
                        ) {
                            items(stepLabels.size) { idx ->
                                val stepNum = idx + 1
                                TvPill(
                                    text = stepLabels[idx],
                                    selected = (currentStep == stepNum),
                                    badgeColor = if (stepNum < currentStep) palette.success else null,
                                    onClick = { goToStep(stepNum) }
                                )
                            }
                        }

                        TvActionButton(
                            text = "Пропустить",
                            tone = TvButtonTone.Ghost,
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            onClick = { dismissWizardAndFinish(markSkipped = true) }
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    // Stage card
                    TvCardContainer(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        cornerRadius = 24.dp,
                        contentPadding = PaddingValues(30.dp)
                    ) {
                        AnimatedContent(
                            targetState = currentStep,
                            transitionSpec = { fadeIn() togetherWith fadeOut() },
                            label = "wizardStepTransition",
                            modifier = Modifier.fillMaxSize()
                        ) { step ->
                            when (step) {
                                1 -> Step1RemoteScreen()
                                2 -> Step2WifiScreen()
                                3 -> Step3OtaScreen(otaBannerVer)
                                4 -> Step4AliceScreen()
                                5 -> Step5MusicScreen()
                                6 -> Step6LightsScreen()
                                else -> Step7FinishScreen()
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // Footer navigation bar
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Box(modifier = Modifier.width(150.dp), contentAlignment = Alignment.CenterStart) {
                            if (currentStep > 1) {
                                TvActionButton(
                                    text = "Назад",
                                    tone = TvButtonTone.Secondary,
                                    onClick = { goToStep(currentStep - 1) },
                                    leading = {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        }

                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(240.dp)
                        ) {
                            Text(
                                text = "Экран $currentStep из $TOTAL_STEPS",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.textSecondary
                            )
                            Spacer(Modifier.height(6.dp))
                            TvProgressTrack(
                                progress = currentStep.toFloat() / TOTAL_STEPS.toFloat(),
                                height = 5.dp,
                                fillColor = Color(0xFFE8C686)
                            )
                        }

                        Box(modifier = Modifier.width(200.dp), contentAlignment = Alignment.CenterEnd) {
                            if (currentStep < TOTAL_STEPS) {
                                TvActionButton(
                                    text = "Далее",
                                    tone = TvButtonTone.Primary,
                                    modifier = Modifier.focusRequester(nextFocusRequester),
                                    onClick = { goToStep(currentStep + 1) },
                                    leading = {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            } else {
                                TvActionButton(
                                    text = "Начать работу",
                                    tone = TvButtonTone.Primary,
                                    enabled = !finishingWizard,
                                    modifier = Modifier.focusRequester(finishFocusRequester),
                                    onClick = { completeSetupAndClose() },
                                    leading = {
                                        Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                )
                            }
                        }
                    }
                }

                if (showAssistantNameDialog) {
                    AssistantNameModal()
                }
                if (showGeminiKeyDialog) {
                    GeminiKeyModal()
                }
                MiscRepairModal(miscRepairHelper)
            }
        }
    }

    @Composable
    private fun Step1RemoteScreen() {
        val palette = LocalOpenStationPalette.current
        val bat = if (remoteBatteryPct >= 0) " · $remoteBatteryPct%" else ""
        val statusText = when {
            remoteConnected -> "Пульт $remoteName подключён$bat"
            remoteAutoSearching -> remoteSearchDetail
            remoteBonded -> "Пульт $remoteName в памяти$bat"
            else -> "Ожидание пульта («Домой» + «−»)"
        }
        val statusColor = when {
            remoteConnected -> palette.success
            remoteAutoSearching -> palette.secondaryAccent
            else -> Color(0xFFE8C686)
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Column(
                modifier = Modifier.width(300.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                WizardPulsingHero(
                    icon = Icons.Rounded.Gamepad,
                    accent = statusColor,
                    active = remoteAutoSearching || remoteConnected
                )
                Spacer(Modifier.height(14.dp))
                TvPill(text = statusText, selected = remoteConnected, badgeColor = statusColor)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Шаг 1 · Подключение пульта",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Поиск уже идёт сам — нажимать ничего не нужно! Удерживайте «Домой» и «Громкость −» ~5 сек, пока индикатор не начнёт мигать.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvPill(
                        text = when {
                            remoteConnected -> "Пульт подключён$bat"
                            remoteAutoSearching -> "Автопоиск BLE-пульта активен..."
                            else -> "Повторяю поиск BLE-пульта..."
                        },
                        selected = true,
                        badgeColor = if (remoteConnected) palette.success else palette.secondaryAccent
                    )
                    TvActionButton(
                        text = "Искать пульт",
                        tone = TvButtonTone.Secondary,
                        onClick = { startRemoteAutoPair(forceScan = true) },
                        leading = {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Зуммер",
                        tone = TvButtonTone.Secondary,
                        onClick = { triggerRemoteBuzz() },
                        leading = {
                            Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }

                WizardQrCard(caption = "Телефон работает как пульт и клавиатура")
            }
        }
    }

    @Composable
    private fun Step2WifiScreen() {
        val palette = LocalOpenStationPalette.current
        val netOk = SetupAddress.isUsableIpv4(curIp)
        val statusText = when {
            netOk && curWifiSsid.isNotBlank() -> "$curWifiSsid · $curIp"
            netOk -> "В сети · $curIp"
            else -> "Нет подключения к Wi-Fi"
        }
        val statusColor = if (netOk) palette.success else palette.warning
        val comssOn = curDnsMode == "hostname" && curDnsHost.equals("dns.comss.one", ignoreCase = true)

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Column(
                modifier = Modifier.width(300.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                WizardPulsingHero(
                    icon = Icons.Rounded.Wifi,
                    accent = statusColor,
                    active = netOk
                )
                Spacer(Modifier.height(14.dp))
                TvPill(text = statusText, selected = netOk, badgeColor = statusColor)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Шаг 2 · Wi-Fi и Интернет",
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Интернет нужен для Алисы, Яндекс Музыки и автоматических обновлений.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = "Выбрать сеть Wi-Fi",
                        tone = TvButtonTone.Primary,
                        onClick = {
                            try {
                                startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            } catch (_: Throwable) {
                                Toast.makeText(this@SetupWizardActivity, "Откройте настройки Wi-Fi вручную", Toast.LENGTH_SHORT).show()
                            }
                        },
                        leading = {
                            Icon(Icons.Rounded.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = if (comssOn) "DNS: comss.one" else "DNS: Авто",
                        tone = TvButtonTone.Secondary,
                        onClick = {
                            val useComss = curDnsMode != "hostname" || curDnsHost != "dns.comss.one"
                            applyPrivateDns(if (useComss) "hostname" else "opportunistic", if (useComss) "dns.comss.one" else "")
                        },
                        leading = {
                            Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Чип Wi-Fi/BT",
                        tone = TvButtonTone.Secondary,
                        onClick = { miscRepairHelper.showManual() },
                        leading = {
                            Icon(Icons.Rounded.Build, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }

                WizardQrCard(caption = "Мастер в телефоне — удобно вставить API-ключ")
            }
        }
    }

    @Composable
    private fun Step3OtaScreen(otaBannerVer: String) {
        val palette = LocalOpenStationPalette.current
        val otaMsg = when {
            curOtaBusy -> "${curOtaProgressText.ifBlank { "Загрузка обновления..." }} ($curOtaPct%)"
            curOtaUpdateAvailable && curOtaLatest.isNotBlank() ->
                "Доступна новая версия v$curOtaLatest\n${curOtaChangelog.ifBlank { "Улучшения стабильности и новые функции" }}"
            curOtaError.isNotBlank() -> curOtaError
            otaBannerVer.isNotEmpty() ->
                "Установлена новая прошивка v$otaBannerVer!\nАгент ADB активен по стоку · Алиса перезагружает демон по голосу · Новый мастер настройки."
            curOtaState == "up_to_date" -> "Установлена последняя актуальная версия (v$curFwVersion)"
            else -> "Текущая версия: v$curFwVersion · Нажмите «Проверить обновления»."
        }
        val accent = when {
            curOtaError.isNotBlank() -> palette.danger
            curOtaUpdateAvailable || otaBannerVer.isNotEmpty() -> Color(0xFFE8C686)
            else -> palette.success
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(32.dp)
        ) {
            Column(
                modifier = Modifier.width(300.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                WizardPulsingHero(
                    icon = Icons.Rounded.SystemUpdate,
                    accent = accent,
                    active = curOtaBusy,
                    progressPct = if (curOtaBusy) curOtaPct else null
                )
                Spacer(Modifier.height(14.dp))
                TvPill(text = "OpenStation Max v$curFwVersion", selected = false, badgeColor = accent)
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = if (otaBannerVer.isNotEmpty()) {
                        "Шаг 3 · Обновлено до v$otaBannerVer!"
                    } else {
                        "Шаг 3 · Обновление прошивки (OTA)"
                    },
                    style = MaterialTheme.typography.headlineLarge,
                    color = palette.textPrimary
                )
                Text(
                    text = "Станция проверяет и устанавливает обновления напрямую с GitHub без ПК.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, accent.copy(alpha = 0.4f))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = otaMsg,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textPrimary,
                        modifier = Modifier.padding(16.dp)
                    )
                }

                if (curOtaBusy) {
                    TvProgressTrack(progress = curOtaPct / 100f, height = 7.dp, fillColor = accent)
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = "Проверить обновления",
                        tone = TvButtonTone.Primary,
                        enabled = !curOtaBusy,
                        onClick = {
                            postAsync("http://127.0.0.1:8080/api/ota/check", "{}")
                            Toast.makeText(this@SetupWizardActivity, "Проверяем обновления на GitHub...", Toast.LENGTH_SHORT).show()
                            handler.postDelayed({ pollDaemonStatus() }, 450L)
                        },
                        leading = {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    if (curOtaUpdateAvailable && !curOtaBusy) {
                        TvActionButton(
                            text = "Установить обновление",
                            tone = TvButtonTone.Secondary,
                            onClick = {
                                postAsync("http://127.0.0.1:8080/api/ota/install", """{"force":false}""")
                                Toast.makeText(this@SetupWizardActivity, "Запускаем установку OTA...", Toast.LENGTH_SHORT).show()
                            },
                            leading = {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Step4AliceScreen() {
        val palette = LocalOpenStationPalette.current
        val activeWakeLabel = if (
            (curAssistantName.equals("Алиса", true) || curAssistantName.equals("Alisa", true)) &&
            curWakeEngine == "stock" &&
            curWakePhrase == "yandex"
        ) "Яндекс" else curAssistantName

        val statusText = when (aliceTestState) {
            "testing" -> "Проверка связи Gemini Live..."
            "ok", "err" -> aliceTestMessage
            else -> when {
                !curHasKey -> "Нужен ключ Gemini Live"
                curKwsReady -> "Готова · отклик «$activeWakeLabel»" + if (curStockFallback) " (резерв KWS)" else ""
                else -> "Ключ задан · кнопка Action"
            }
        }
        val statusColor = when (aliceTestState) {
            "testing" -> Color(0xFFE8C686)
            "ok" -> palette.success
            "err" -> palette.danger
            else -> if (curHasKey) palette.success else palette.warning
        }

        val presetName = listOf("Алиса", "Джарвис", "Пятница", "Макс")
            .firstOrNull { it.equals(curAssistantName, ignoreCase = true) }
        val isAlisa = curAssistantName.equals("Алиса", ignoreCase = true) ||
            curAssistantName.equals("Alisa", ignoreCase = true)
        val showWakeRow = isAlisa && curAvailableWakePhrases.isNotEmpty()

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            Column(
                modifier = Modifier.width(270.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AliceOrbCanvas(modifier = Modifier.size(128.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, palette.border))
                ) {
                    WizardWaveformCanvas(
                        rms = curAudioRms,
                        noiseFloor = curAudioNoise,
                        vadSpeech = curVadSpeech,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
                TvPill(text = statusText, selected = false, badgeColor = statusColor)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Шаг 4 · Ассистент «$curAssistantName»",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )

                Text(
                    text = "ИМЯ И СЛОВО АКТИВАЦИИ",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(listOf("Алиса", "Джарвис", "Пятница", "Макс"), key = { it }) { name ->
                        TvPill(
                            text = name,
                            selected = (presetName == name),
                            onClick = { applyAssistantNameChoice(name) }
                        )
                    }
                    item {
                        TvPill(
                            text = if (presetName == null) curAssistantName else "Своё",
                            selected = (presetName == null),
                            onClick = {
                                assistantNameDraft = curAssistantName
                                showAssistantNameDialog = true
                            }
                        )
                    }
                }

                if (showWakeRow) {
                    Text(
                        text = "СЛОВО АКТИВАЦИИ (ШТАТНЫЙ СПОТТЕР)",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.textSecondary
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("alisa" to "Алиса", "yandex" to "Яндекс").forEach { (id, lbl) ->
                            val phraseRu = if (id == "yandex") "яндекс" else "алиса"
                            val avail = curAvailableWakePhrases.contains(phraseRu)
                            if (avail) {
                                TvPill(
                                    text = lbl,
                                    selected = (curWakePhrase == id),
                                    onClick = {
                                        curWakePhrase = id
                                        pushConfigPatch(
                                            JSONObject().put("assistant", JSONObject().put("wakePhrase", id)),
                                            "Слово активации: $lbl"
                                        )
                                    }
                                )
                            }
                        }
                    }
                }

                Text(
                    text = "ГОЛОС (GEMINI LIVE)",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(StationCapabilities.voices, key = { it.first }) { (id, lbl) ->
                        TvPill(
                            text = lbl,
                            selected = (curVoice == id),
                            onClick = {
                                curVoice = id
                                LiveOrbState.updateAssistantPersona(curAssistantName, id)
                                pushConfigPatch(JSONObject().put("assistant", JSONObject().put("voiceName", id)), "Голос: $id")
                            }
                        )
                    }
                }

                Text(
                    text = "ХАРАКТЕР ОБЩЕНИЯ",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(AssistantPersonalities.presets, key = { it.first }) { (key, label, fullPrompt) ->
                        TvPill(
                            text = label,
                            selected = (activePromptPreset == key),
                            onClick = {
                                activePromptPreset = key
                                pushConfigPatch(
                                    JSONObject().put("assistant", JSONObject().put("systemPrompt", fullPrompt)),
                                    "Характер: $label"
                                )
                            }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TvActionButton(
                        text = "Ключ",
                        tone = TvButtonTone.Primary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = {
                            geminiKeyDraft = ""
                            showGeminiKeyDialog = true
                        },
                        leading = {
                            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Проверить",
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = { testGeminiLiveConnection() }
                    )
                    TvActionButton(
                        text = if (curWakeEn) "Отклик: ВКЛ" else "Отклик: ВЫКЛ",
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = {
                            curWakeEn = !curWakeEn
                            pushConfigPatch(
                                JSONObject().put("assistant", JSONObject().put("wakeWordEnabled", curWakeEn)),
                                if (curWakeEn) "Отклик включён" else "Отклик выключен"
                            )
                        },
                        leading = {
                            Icon(
                                imageVector = if (curWakeEn) Icons.Rounded.Mic else Icons.Rounded.MicOff,
                                contentDescription = null,
                                tint = if (curWakeEn) palette.success else palette.textMuted,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    )
                    TvActionButton(
                        text = if (curAgentMode) "Агент ADB: ВКЛ" else "Агент ADB: ВЫКЛ",
                        tone = if (curAgentMode) TvButtonTone.Primary else TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = { toggleAgentMode() },
                        leading = {
                            Icon(Icons.Rounded.SmartToy, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Step5MusicScreen() {
        val palette = LocalOpenStationPalette.current
        val musicText = if (curMusicLoggedIn) {
            val plusStr = if (curMusicPlus) " · Плюс" else ""
            "Вход выполнен: @${curMusicUser.ifBlank { "OK" }}$plusStr"
        } else {
            "Аккаунт не подключён — нажмите «Войти (QR на ТВ)»"
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            Column(
                modifier = Modifier.weight(0.9f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    WizardPulsingHero(
                        icon = Icons.Rounded.MusicNote,
                        accent = Color(0xFFA855F7),
                        active = curMusicLoggedIn,
                        sizeDp = 116
                    )
                }
                Text(
                    text = "Шаг 5 · Яндекс Музыка",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )
                Text(
                    text = "Музыка с «Моей волной» и Hi-Fi потоком.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, if (curMusicLoggedIn) palette.success.copy(alpha = 0.4f) else palette.warning.copy(alpha = 0.4f))),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = musicText,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (curMusicLoggedIn) palette.success else palette.warning,
                        modifier = Modifier.padding(12.dp)
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = "Войти (QR на ТВ)",
                        tone = TvButtonTone.Primary,
                        onClick = {
                            try {
                                startActivity(Intent(this@SetupWizardActivity, YandexMusicActivity::class.java).putExtra("tab", "auth"))
                            } catch (t: Throwable) {
                                Toast.makeText(this@SetupWizardActivity, "Ошибка запуска: ${t.message}", Toast.LENGTH_SHORT).show()
                            }
                        },
                        leading = {
                            Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Моя волна",
                        tone = TvButtonTone.Secondary,
                        onClick = {
                            StationAudioService.instance?.musicPlayer?.playMyWave("any", "", openUiOnAuthNeeded = true)
                            Toast.makeText(this@SetupWizardActivity, "Запускаем Мою волну...", Toast.LENGTH_SHORT).show()
                        },
                        leading = {
                            Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1.1f),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Звучание и Выход",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )

                Text(
                    text = "КУДА ВЫВОДИТЬ ЗВУК",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(StationCapabilities.audioRoutes, key = { it }) { id ->
                        val lbl = StationCapabilities.routeLabel(id)
                        TvPill(
                            text = lbl,
                            selected = (curRoute == id),
                            onClick = {
                                curRoute = id
                                postAsync("http://127.0.0.1:8080/api/audio/route", JSONObject().put("route", id).toString())
                                Toast.makeText(this@SetupWizardActivity, "Выход: $lbl", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                Text(
                    text = "ПРОФИЛЬ ЭКВАЛАЙЗЕРА",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(StationCapabilities.eqPresets, key = { it }) { id ->
                        val lbl = StationCapabilities.eqLabel(id)
                        TvPill(
                            text = lbl,
                            selected = (curEq == id),
                            onClick = {
                                curEq = id
                                try {
                                    startForegroundService(Intent(this@SetupWizardActivity, StationAudioService::class.java).apply {
                                        action = StationAudioService.ACTION_SET_EQ
                                        putExtra(StationAudioService.EXTRA_PRESET, id)
                                    })
                                } catch (_: Throwable) {
                                }
                                pushConfigPatch(JSONObject().put("audio", JSONObject().put("eqPreset", id)), "Эквалайзер: $lbl")
                            }
                        )
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun Step6LightsScreen() {
        val palette = LocalOpenStationPalette.current
        val parsedRingColor = remember(curRingColorHex) {
            runCatching { Color(AndroidColor.parseColor(curRingColorHex.ifBlank { "#00d4ff" })) }
                .getOrElse { Color(0xFF00D4FF) }
        }
        val ringTitleRu = when (curRingMode) {
            "music" -> "Светомузыка"
            "rainbow" -> "Радуга"
            "solid" -> "Сплошной цвет"
            "breathe" -> "Дыхание"
            "spinner" -> "Спиннер"
            "off" -> "Выкл"
            else -> curRingMode
        }

        val swatches = remember {
            listOf(
                "#00d4ff" to "Голубой",
                "#e8c686" to "Золото",
                "#8b5cf6" to "Неон",
                "#10b981" to "Изумруд",
                "#ec4899" to "Розовый",
                "#ffffff" to "Белый"
            )
        }

        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(28.dp)
        ) {
            Column(
                modifier = Modifier.width(300.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                WizardLedRingCanvas(
                    ringMode = curRingMode,
                    ringColor = parsedRingColor,
                    modifier = Modifier.size(164.dp)
                )
                Text(
                    text = "24 RGB LED · $ringTitleRu ($curRingColorHex)",
                    style = MaterialTheme.typography.labelLarge,
                    color = Color(0xFFE8C686),
                    textAlign = TextAlign.Center
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    swatches.forEach { (hex, title) ->
                        val col = Color(AndroidColor.parseColor(hex))
                        val selected = hex.equals(curRingColorHex, ignoreCase = true)
                        Surface(
                            onClick = {
                                curRingColorHex = hex
                                pushConfigPatch(JSONObject().put("ledRing", JSONObject().put("color", hex)), "Цвет: $title")
                            },
                            modifier = Modifier.size(28.dp),
                            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.2f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = col,
                                focusedContainerColor = col
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(if (selected) 3.dp else 1.dp, if (selected) Color.White else palette.border)),
                                focusedBorder = Border(BorderStroke(3.dp, Color.White))
                            )
                        ) {}
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Шаг 6 · Подсветка и кнопка",
                    style = MaterialTheme.typography.headlineMedium,
                    color = palette.textPrimary
                )

                Text(
                    text = "ЭФФЕКТ LED-КОЛЬЦА",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val modes = listOf(
                        "music" to "Светомузыка",
                        "rainbow" to "Радуга",
                        "solid" to "Сплошной",
                        "breathe" to "Дыхание",
                        "spinner" to "Спиннер",
                        "off" to "Выкл"
                    )
                    items(modes, key = { it.first }) { (id, lbl) ->
                        TvPill(
                            text = lbl,
                            selected = (curRingMode == id),
                            onClick = {
                                curRingMode = id
                                pushConfigPatch(JSONObject().put("ledRing", JSONObject().put("mode", id)), "Кольцо: $lbl")
                            }
                        )
                    }
                }

                Text(
                    text = "НАЖАТИЕ ВЕРХНЕЙ КНОПКИ КОРПУСА",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textSecondary
                )
                LazyRow(
                    modifier = Modifier.focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val actions = listOf(
                        "assistant" to "Алиса",
                        "wyoming" to "Home Assistant",
                        "play_pause" to "Пауза",
                        "led_cycle" to "Подсветка"
                    )
                    items(actions, key = { it.first }) { (id, lbl) ->
                        TvPill(
                            text = lbl,
                            selected = (curActShort == id),
                            onClick = {
                                curActShort = id
                                pushConfigPatch(JSONObject().put("input", JSONObject().put("actionShort", id)), "Кнопка: $lbl")
                            }
                        )
                    }
                }

                Spacer(Modifier.height(6.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = if (curAutoBri) "Автояркость: ВКЛ" else "Автояркость: ВЫКЛ",
                        tone = TvButtonTone.Secondary,
                        onClick = {
                            curAutoBri = !curAutoBri
                            pushConfigPatch(
                                JSONObject().put("ledRing", JSONObject().put("autoBrightness", curAutoBri)),
                                "Автояркость обновлена"
                            )
                        },
                        leading = {
                            Icon(Icons.Rounded.LightMode, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Включить ТВ (CEC)",
                        tone = TvButtonTone.Secondary,
                        onClick = {
                            postAsync("http://127.0.0.1:8080/api/remote/cec", """{"cmd":"wakeup"}""")
                            Toast.makeText(this@SetupWizardActivity, "HDMI-CEC Wake отправлен ТВ", Toast.LENGTH_SHORT).show()
                        },
                        leading = {
                            Icon(Icons.Rounded.Tv, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Стартовое шоу",
                        tone = TvButtonTone.Secondary,
                        onClick = { postAsync("http://127.0.0.1:8080/api/system/startup_show", "{}") },
                        leading = {
                            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun Step7FinishScreen() {
        val palette = LocalOpenStationPalette.current
        val netOk = SetupAddress.isUsableIpv4(curIp)
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            AliceOrbCanvas(modifier = Modifier.size(96.dp))
            Spacer(Modifier.height(12.dp))
            Text(
                text = "Станция настроена и готова!",
                style = MaterialTheme.typography.headlineLarge,
                color = Color(0xFFF5DFB0),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Нажмите «Начать работу» ниже, чтобы перейти на главный экран ТВ.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(22.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SummaryStatusTile(
                    ok = remoteConnected,
                    title = "Пульт",
                    sub = if (remoteConnected) remoteName.ifBlank { "Yandex BLE" } else "Через ТВ / Телефон",
                    icon = Icons.Rounded.Gamepad,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatusTile(
                    ok = netOk,
                    title = "Wi-Fi и OTA",
                    sub = (if (netOk) curIp else "Без сети") + " · v$curFwVersion",
                    icon = Icons.Rounded.Wifi,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatusTile(
                    ok = curHasKey,
                    title = "«$curAssistantName»",
                    sub = (if (curHasKey) curVoice else "Нужен ключ") + " · " + (if (curAgentMode) "Агент ВКЛ" else "Агент выкл"),
                    icon = Icons.Rounded.Mic,
                    modifier = Modifier.weight(1f)
                )
                SummaryStatusTile(
                    ok = curMusicLoggedIn || curRingMode != "off",
                    title = "Музыка и Свет",
                    sub = (if (curMusicLoggedIn) "@$curMusicUser" else curRoute) + " · $curRingMode",
                    icon = Icons.Rounded.MusicNote,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(20.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvPill(text = "«Алиса, включи мою волну»", selected = false)
                TvPill(text = "«Алиса, перезагрузи демон»", selected = false)
                TvPill(text = "Агент ADB активен по стоку", selected = false)
            }
        }
    }

    @Composable
    private fun SummaryStatusTile(
        ok: Boolean,
        title: String,
        sub: String,
        icon: ImageVector,
        modifier: Modifier = Modifier
    ) {
        val palette = LocalOpenStationPalette.current
        val accent = if (ok) palette.success else palette.warning
        Surface(
            modifier = modifier,
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = accent.copy(alpha = 0.12f)),
            border = Border(BorderStroke(1.dp, accent.copy(alpha = 0.45f)))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = accent, modifier = Modifier.size(22.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = sub,
                    style = MaterialTheme.typography.bodySmall,
                    color = accent,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    @Composable
    private fun WizardQrCard(caption: String) {
        val palette = LocalOpenStationPalette.current
        Surface(
            shape = RoundedCornerShape(16.dp),
            colors = SurfaceDefaults.colors(containerColor = palette.surface2),
            border = Border(BorderStroke(1.dp, palette.border)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (qrBitmap != null) Color.White else palette.surface3)
                        .padding(4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap!!,
                            contentDescription = "QR",
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.titleSmall,
                        color = palette.textPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = qrUrl ?: "Подключите Wi-Fi для QR-доступа",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryAccent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    @Composable
    private fun WizardPulsingHero(
        icon: ImageVector,
        accent: Color,
        active: Boolean,
        sizeDp: Int = 156,
        progressPct: Int? = null
    ) {
        var phase by remember { mutableFloatStateOf(0f) }
        LaunchedEffect(Unit) {
            var lastNs = 0L
            while (isActive) {
                androidx.compose.runtime.withFrameNanos { ns ->
                    val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNs = ns
                    phase += dt * 1.9f
                }
            }
        }

        Box(
            modifier = Modifier.size(sizeDp.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val r = size.minDimension * 0.44f
                val cx = size.width * 0.5f
                val cy = size.height * 0.5f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accent.copy(alpha = 0.25f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = size.minDimension * 0.5f
                    ),
                    radius = size.minDimension * 0.5f
                )
                if (active) {
                    for (k in 0..1) {
                        val t = ((phase * 0.45f + k * 0.5f) % 1f)
                        val rad = r * (0.65f + t * 0.42f)
                        drawCircle(
                            color = accent.copy(alpha = (1f - t) * 0.55f),
                            radius = rad,
                            center = Offset(cx, cy),
                            style = Stroke(width = 3f)
                        )
                    }
                }
                if (progressPct != null && progressPct in 1..99) {
                    drawArc(
                        color = accent,
                        startAngle = -90f,
                        sweepAngle = (progressPct / 100f) * 360f,
                        useCenter = false,
                        topLeft = Offset(cx - r, cy - r),
                        size = Size(r * 2f, r * 2f),
                        style = Stroke(width = 5f, cap = StrokeCap.Round)
                    )
                } else {
                    drawCircle(
                        color = accent.copy(alpha = 0.45f),
                        radius = r,
                        center = Offset(cx, cy),
                        style = Stroke(width = 2.5f)
                    )
                }
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size((sizeDp * 0.42f).dp)
            )
        }
    }

    @Composable
    private fun WizardWaveformCanvas(
        rms: Int,
        noiseFloor: Int,
        vadSpeech: Boolean,
        modifier: Modifier = Modifier
    ) {
        val barCount = 22
        val bars = remember { FloatArray(barCount) { 0.12f } }
        var phase by remember { mutableFloatStateOf(0f) }

        LaunchedEffect(rms, noiseFloor, vadSpeech) {
            var lastNs = 0L
            val snrBoost = max(0f, (rms - noiseFloor).toFloat()) / max(180f, noiseFloor * 1.5f + 220f)
            val logRms = if (rms > 1) (kotlin.math.log10(rms.toFloat()) / 3.7f).coerceIn(0f, 1f) else 0.04f
            val targetLevel = max(logRms * 0.75f, snrBoost.coerceIn(0f, 1f)).coerceIn(0.06f, 1f)

            while (isActive) {
                androidx.compose.runtime.withFrameNanos { ns ->
                    val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNs = ns
                    phase += dt * (if (vadSpeech) 7.5f else 3.2f)
                    for (i in 0 until barCount) {
                        val normCenter = 1f - abs(i - (barCount - 1) * 0.5f) / (barCount * 0.5f)
                        val wave = 0.55f + 0.45f * sin(phase + i * 0.58f)
                        val idleWave = 0.10f + 0.08f * sin(phase * 0.7f + i * 0.45f)
                        val desired = (idleWave + targetLevel * (0.35f + 0.65f * normCenter) * wave).coerceIn(0.08f, 1.0f)
                        val rate = if (desired > bars[i]) 18f else 7.5f
                        bars[i] += (desired - bars[i]) * (dt * rate).coerceIn(0.05f, 0.65f)
                    }
                }
            }
        }

        Canvas(modifier = modifier) {
            val dummy = phase // trigger redraw
            if (dummy < -1f) return@Canvas
            val w = size.width
            val h = size.height
            val gap = 4f
            val barW = max(3f, (w - gap * (barCount - 1)) / barCount)
            var x = (w - (barW * barCount + gap * (barCount - 1))) * 0.5f
            val brush = if (vadSpeech) {
                Brush.verticalGradient(listOf(Color(0xFFFBBF24), Color(0xFFE8C686), Color(0xFF22D3EE)))
            } else {
                Brush.verticalGradient(listOf(Color(0xFF818CF8), Color(0xFF38BDF8), Color(0xFF10B981)))
            }
            for (i in 0 until barCount) {
                val bh = max(barW, h * bars[i])
                val top = (h - bh) * 0.5f
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(x, top),
                    size = Size(barW, bh),
                    cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                )
                x += barW + gap
            }
        }
    }

    @Composable
    private fun WizardLedRingCanvas(
        ringMode: String,
        ringColor: Color,
        modifier: Modifier = Modifier
    ) {
        var phase by remember { mutableFloatStateOf(0f) }
        var audioLevel by remember { mutableFloatStateOf(0.35f) }
        var lastNs by remember { mutableLongStateOf(0L) }

        LaunchedEffect(Unit) {
            lastNs = 0L
            while (isActive) {
                androidx.compose.runtime.withFrameNanos { ns ->
                    val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNs = ns
                    phase += dt * 2.8f
                    val liveEnergy = max(LiveOrbState.musicOverall, max(LiveOrbState.ttsRms, LiveOrbState.micRms))
                    audioLevel += (liveEnergy.coerceIn(0.08f, 1f) - audioLevel) * 0.25f
                }
            }
        }

        Canvas(modifier = modifier) {
            val sz = min(size.width, size.height)
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val outerR = sz * 0.44f
            val ledRingR = sz * 0.37f

            drawCircle(color = Color(0xFF0A101D), radius = outerR, center = Offset(cx, cy))
            drawCircle(color = Color(0x38FFFFFF), radius = outerR, center = Offset(cx, cy), style = Stroke(width = 2.5f))

            val dotR = max(1.5f, sz * 0.018f)
            val step = sz * 0.05f
            val matrixPhase = phase * 1.4f
            for (row in -1..1) {
                for (col in -2..2) {
                    val active = ringMode != "off" && ((col + 2 + row + 3) % 2 == 0 || sin(matrixPhase + col * 0.9f) > 0.1f)
                    val colr = if (ringMode == "off") {
                        Color(0xFF475569).copy(alpha = 0.2f)
                    } else {
                        ringColor.copy(alpha = if (active) 0.85f else 0.25f)
                    }
                    drawCircle(color = colr, radius = dotR, center = Offset(cx + col * step, cy + row * step))
                }
            }

            val ledCount = 24
            val nodeR = max(2f, sz * 0.03f)
            for (i in 0 until ledCount) {
                val angle = (i.toFloat() / ledCount) * (2f * PI.toFloat()) - PI.toFloat() * 0.5f
                val lx = cx + cos(angle) * ledRingR
                val ly = cy + sin(angle) * ledRingR

                var alpha = 1.0f
                var col = ringColor
                when (ringMode) {
                    "off" -> {
                        alpha = 0.15f
                        col = Color(0xFF475569)
                    }
                    "rainbow" -> {
                        val hue = ((i.toFloat() / ledCount) * 360f + phase * 65f) % 360f
                        col = Color.hsv(hue, 0.92f, 1.0f)
                    }
                    "breathe" -> {
                        alpha = 0.25f + 0.75f * (0.5f + 0.5f * sin(phase * 1.3f))
                    }
                    "spinner" -> {
                        val head = (phase * 4.5f) % ledCount
                        val d = min(abs(i - head), ledCount - abs(i - head))
                        alpha = (1f - d / 5.5f).coerceIn(0.14f, 1.0f)
                    }
                    "music", "spectrum" -> {
                        val hue = (185f + (i.toFloat() / ledCount) * 140f + phase * 30f) % 360f
                        val pulse = 0.45f + 0.55f * audioLevel * (0.5f + 0.5f * sin(phase * 2.2f + i * 0.7f))
                        col = Color.hsv(hue, 0.85f, 1.0f)
                        alpha = pulse.coerceIn(0.25f, 1.0f)
                    }
                }
                drawCircle(color = col.copy(alpha = alpha * 0.35f), radius = nodeR * 2.1f, center = Offset(lx, ly))
                drawCircle(color = col.copy(alpha = alpha), radius = nodeR, center = Offset(lx, ly))
            }
        }
    }

    @Composable
    private fun AssistantNameModal() {
        val palette = LocalOpenStationPalette.current
        TvDialogOverlay(onDismiss = { showAssistantNameDialog = false }, maxWidth = 580.dp) {
            Text(
                text = "Своё имя ассистента",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Ассистент и офлайн-активация перестроятся автоматически.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            TvTextInputField(
                value = assistantNameDraft,
                onValueChange = { assistantNameDraft = it },
                placeholder = "Например: Алиса, Джарвис, Ника...",
                onSubmit = {
                    val v = assistantNameDraft.trim()
                    if (v.isNotEmpty()) applyAssistantNameChoice(v)
                    showAssistantNameDialog = false
                },
                imeAction = ImeAction.Done
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TvActionButton(
                    text = "Отмена",
                    tone = TvButtonTone.Ghost,
                    onClick = { showAssistantNameDialog = false }
                )
                TvActionButton(
                    text = "Сохранить",
                    tone = TvButtonTone.Primary,
                    onClick = {
                        val v = assistantNameDraft.trim()
                        if (v.isNotEmpty()) applyAssistantNameChoice(v)
                        showAssistantNameDialog = false
                    }
                )
            }
        }
    }

    @Composable
    private fun GeminiKeyModal() {
        val palette = LocalOpenStationPalette.current
        TvDialogOverlay(onDismiss = { showGeminiKeyDialog = false }, maxWidth = 620.dp) {
            Text(
                text = "Ключ Google Gemini Live API",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Удобно вставить через QR-код с экрана Wi-Fi.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(14.dp))
            TvTextInputField(
                value = geminiKeyDraft,
                onValueChange = { geminiKeyDraft = it },
                placeholder = "Вставьте ключ Gemini API (AIza... или AQ...)",
                onSubmit = {
                    saveAndTestGeminiKey(geminiKeyDraft.trim())
                    showGeminiKeyDialog = false
                },
                imeAction = ImeAction.Done
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TvActionButton(
                    text = "Отмена",
                    tone = TvButtonTone.Ghost,
                    onClick = { showGeminiKeyDialog = false }
                )
                TvActionButton(
                    text = "Сохранить и проверить",
                    tone = TvButtonTone.Primary,
                    onClick = {
                        saveAndTestGeminiKey(geminiKeyDraft.trim())
                        showGeminiKeyDialog = false
                    }
                )
            }
        }
    }

    private fun saveAndTestGeminiKey(k: String) {
        if (k.isNotEmpty()) {
            curHasKey = true
            pushConfigPatch(
                JSONObject().put("assistant", JSONObject().put("enabled", true).put("mode", "gemini").put("geminiApiKey", k)),
                "Ключ сохранён, проверяем..."
            )
            handler.postDelayed({ testGeminiLiveConnection(overrideKey = k) }, 300L)
        }
    }

    private fun toggleAgentMode() {
        val next = !curAgentMode
        curAgentMode = next
        postAsync("http://127.0.0.1:8080/api/assistant/agent_mode", JSONObject().put("enabled", next).toString())
        Toast.makeText(
            this,
            if (next) "Агент ADB активен" else "Агент ADB выключен",
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun applyAssistantNameChoice(newName: String) {
        val clean = newName.trim().ifEmpty { "Алиса" }
        curAssistantName = clean
        val patch = JSONObject().put("name", clean)
        val wantMale = AssistantPersonalities.isLikelyMaleName(clean)
        val curIsMale = AssistantPersonalities.isMaleVoice(curVoice)
        if (wantMale != curIsMale) {
            curVoice = AssistantPersonalities.defaultVoiceForName(clean)
            patch.put("voiceName", curVoice)
        }
        LiveOrbState.updateAssistantPersona(curAssistantName, curVoice)
        pushConfigPatch(JSONObject().put("assistant", patch), "Имя: «$clean»")
    }

    private fun testGeminiLiveConnection(overrideKey: String? = null) {
        aliceTestState = "testing"
        aliceTestMessage = "Проверка связи Gemini Live..."
        thread(isDaemon = true) {
            try {
                val body = JSONObject().put("geminiProxyHost", curProxyHost)
                if (!overrideKey.isNullOrBlank()) body.put("geminiApiKey", overrideKey)
                val conn = (URL("http://127.0.0.1:8080/api/assistant/test").openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 2000
                    readTimeout = 13000
                    setRequestProperty("Content-Type", "application/json")
                }
                conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
                val txt = conn.inputStream.bufferedReader().use { it.readText() }
                conn.disconnect()
                val j = JSONObject(txt)
                val ok = j.optBoolean("ok", false)
                val ms = j.optLong("latencyMs", 0L)
                val err = j.optString("error", "")
                handler.post {
                    if (ok) {
                        aliceTestState = "ok"
                        aliceTestMessage = "Связь работает (${ms} мс)"
                    } else {
                        aliceTestState = "err"
                        aliceTestMessage = "Ошибка: ${err.ifBlank { "нет ответа" }}"
                    }
                }
            } catch (t: Throwable) {
                handler.post {
                    aliceTestState = "err"
                    aliceTestMessage = "Ошибка теста: ${t.message}"
                }
            }
        }
    }

    private fun applyPrivateDns(mode: String, host: String) {
        thread(isDaemon = true) {
            val payload = JSONObject().put("mode", mode).put("host", host).toString()
            httpPostJson("http://127.0.0.1:8080/api/system/dns", payload)
            handler.post {
                Toast.makeText(this, if (host.isNotBlank()) "Private DNS: $host" else "Private DNS: Авто", Toast.LENGTH_SHORT).show()
                pollDaemonStatus()
            }
        }
    }

    private fun completeSetupAndClose() {
        finishingWizard = true
        thread(isDaemon = true) {
            val ok = httpPostJson("http://127.0.0.1:8080/api/setup/complete", "{}")
            handler.post {
                getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
                    .edit()
                    .putInt(KEY_WIZARD_DISMISSED_VER, CURRENT_WIZARD_VER)
                    .apply()
                Toast.makeText(
                    this,
                    if (ok) "Настройка завершена!" else "Готово!",
                    Toast.LENGTH_SHORT
                ).show()
                handler.postDelayed({ finish() }, 300L)
            }
        }
    }

    private fun detectWifiSsid(): String {
        return try {
            val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            val raw = wm?.connectionInfo?.ssid?.trim()?.trim('"').orEmpty()
            if (raw.isBlank() || raw.equals("<unknown ssid>", ignoreCase = true)) "" else raw
        } catch (_: Throwable) {
            ""
        }
    }

    private fun pollDaemonStatus() {
        val localIp = LocalNetworkAddress.find(this)
        curWifiSsid = detectWifiSsid()
        if (!SetupAddress.isUsableIpv4(localIp)) {
            curIp = ""
            updateQrCodes("")
        }
        thread(isDaemon = true) {
            var conn: HttpURLConnection? = null
            try {
                conn = (URL("http://127.0.0.1:8080/api/status").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 900
                    readTimeout = 900
                }
                if (conn.responseCode == 200) {
                    val txt = conn.inputStream.bufferedReader().use { it.readText() }
                    val root = JSONObject(txt)
                    StationCapabilities.syncFromDaemonOnce()
                    val fw = root.optString("firmwareVersion", BuildConfig.VERSION_NAME)
                    val miscRepairObj = root.optJSONObject("miscRepair")
                    val postOtaPendingRaw = root.optBoolean("postOtaWizardPending", false)
                    val postOtaVer = root.optString("postOtaWizardVersion", "").trim()
                    val postOtaPending = OtaUiGuard.shouldLaunchUpdateComplete(postOtaPendingRaw, postOtaVer, fw)
                    val dnsMode = root.optString("privateDnsMode", "")
                    val dnsHost = root.optString("privateDnsHost", "")
                    val ota = root.optJSONObject("ota")
                    val cfg = root.optJSONObject("config")
                    val setupDone = cfg?.optBoolean("setupCompleted", false) ?: false
                    val astCfg = cfg?.optJSONObject("assistant")
                    val auCfg = cfg?.optJSONObject("audio")
                    val ringCfg = cfg?.optJSONObject("ledRing")
                    val inCfg = cfg?.optJSONObject("input")
                    val ast = root.optJSONObject("assistant")
                    val ww = ast?.optJSONObject("wakeWord")
                    val music = root.optJSONObject("music")
                    val audio = root.optJSONObject("audio")
                    val engine = audio?.optJSONObject("engine")

                    val sysMusicSnap = StationAudioService.instance?.musicPlayer?.getSnapshot()
                    val mLoggedIn = sysMusicSnap?.account?.loggedIn ?: (music?.optBoolean("hasAuth", false) ?: false)
                    val mUser = sysMusicSnap?.account?.login?.ifBlank { music?.optString("userLogin", "") ?: "" }
                        ?: (music?.optString("userLogin", "") ?: "")
                    val mPlus = sysMusicSnap?.account?.hasPlus ?: (music?.optBoolean("hasPlus", false) ?: false)

                    handler.post {
                        if (initialSetupCompleted == null) {
                            initialSetupCompleted = setupDone
                        } else if (!manualLaunch && initialSetupCompleted == false && setupDone && !postOtaPending) {
                            Toast.makeText(this, "Настройка завершена с веб-пульта!", Toast.LENGTH_SHORT).show()
                            dismissWizardAndFinish(markSkipped = true)
                            return@post
                        }

                        postOtaPendingState = postOtaPending
                        if (postOtaPending && postOtaVer.isNotEmpty() && postOtaVersion.isEmpty()) {
                            postOtaVersion = OtaUiGuard.normalizeVersion(postOtaVer)
                        }
                        curIp = localIp
                        updateQrCodes(localIp)
                        curFwVersion = fw
                        curDnsMode = dnsMode
                        curDnsHost = dnsHost
                        curOtaState = ota?.optString("state", "idle") ?: "idle"
                        curOtaBusy = ota?.optBoolean("busy", false) ?: false
                        curOtaLatest = ota?.optString("latestVersion", "") ?: ""
                        curOtaUpdateAvailable = ota?.optBoolean("updateAvailable", false) ?: false
                        curOtaPct = ota?.optInt("progressPct", 0) ?: 0
                        curOtaProgressText = ota?.optString("progressText", "") ?: ""
                        curOtaChangelog = ota?.optString("changelog", "") ?: ""
                        curOtaError = ota?.optString("error", "") ?: ""

                        curHasKey = astCfg?.optBoolean("geminiApiKeySet", false) == true ||
                            !(astCfg?.optString("geminiApiKey", "") ?: "").isBlank()
                        curAssistantName = (astCfg?.optString("name", "") ?: "").trim().ifEmpty { "Алиса" }
                        curWakePhrase = astCfg?.optString("wakePhrase", "alisa") ?: "alisa"
                        curWakeEngine = ww?.optString("engine", "kws") ?: "kws"
                        curStockFallback = ww?.optBoolean("stockFallback", false) == true
                        val availArr = ww?.optJSONArray("availablePhrases")
                        val availSet = LinkedHashSet<String>()
                        if (availArr != null) {
                            for (i in 0 until availArr.length()) {
                                val ph = availArr.optString(i, "").trim().lowercase()
                                if (ph.isNotEmpty()) availSet.add(ph)
                            }
                        }
                        curAvailableWakePhrases = availSet
                        curVoice = astCfg?.optString("voiceName", "Aoede") ?: "Aoede"
                        curAgentMode = astCfg?.optBoolean("agentMode", ast?.optBoolean("agentMode", true) ?: true) ?: true
                        curProxyHost = astCfg?.optString("geminiProxyHost", "ai-pool.comss.one") ?: "ai-pool.comss.one"
                        curWakeEn = astCfg?.optBoolean("wakeWordEnabled", true) ?: true
                        curKwsReady = ww?.optBoolean("ready", false) ?: false
                        curVadSpeech = ww?.optBoolean("vadSpeech", false) ?: false
                        curAudioRms = engine?.optDouble("monoRms", 0.0)?.toInt() ?: 0
                        curAudioNoise = engine?.optInt("noiseFloor", 0) ?: 0

                        curRoute = auCfg?.optString("outputRoute", "auto") ?: "auto"
                        curEq = auCfg?.optString("eqPreset", "balanced") ?: "balanced"
                        curRingMode = ringCfg?.optString("mode", "music") ?: "music"
                        curRingColorHex = ringCfg?.optString("color", "#00d4ff") ?: "#00d4ff"
                        curAutoBri = ringCfg?.optBoolean("autoBrightness", true) ?: true
                        curActShort = inCfg?.optString("actionShort", "assistant") ?: "assistant"
                        curMusicLoggedIn = mLoggedIn
                        curMusicUser = mUser
                        curMusicPlus = mPlus

                        LiveOrbState.updateAssistantPersona(curAssistantName, curVoice)
                        activePromptPreset = AssistantPersonalities.keyForPrompt(astCfg?.optString("systemPrompt", "") ?: "")

                        refreshBleRemoteState()
                        miscRepairHelper.handleDaemonState(miscRepairObj)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun updateQrCodes(ip: String) {
        val url = SetupAddress.wizardUrl(ip)
        if (url != qrUrl) {
            qrUrl = url
            qrBitmap = if (url != null) QrGenerator.generateBitmap(url, 150)?.asImageBitmap() else null
        }
    }

    private fun startRemoteAutoPair(forceScan: Boolean = false) {
        val mgr = StationAudioService.instance?.bleRemoteManager
        if (mgr == null) {
            handler.removeCallbacks(remoteRetryRunnable)
            handler.postDelayed(remoteRetryRunnable, 800L)
            return
        }
        val cur = mgr.getRemoteStatus()
        if (!forceScan && cur.connected) {
            remoteAutoSearching = false
            handler.removeCallbacks(remoteRetryRunnable)
            refreshBleRemoteState()
            return
        }
        remoteAutoSearching = true
        remoteSearchDetail = "Ищем пульт по Bluetooth LE..."

        mgr.startAutoScanAndPair(30000L, forceScan = forceScan) { st, detail ->
            handler.post {
                remoteSearchDetail = detail
                if (st == "connected") {
                    remoteAutoSearching = false
                    remoteConnected = true
                    handler.removeCallbacks(remoteRetryRunnable)
                    refreshBleRemoteState()
                } else if (st == "not_found" || st == "error") {
                    remoteAutoSearching = false
                    if (!isFinishing && !isDestroyed && currentStep == 1) {
                        handler.removeCallbacks(remoteRetryRunnable)
                        handler.postDelayed(remoteRetryRunnable, 1800L)
                    }
                }
            }
        }
    }

    private fun triggerRemoteBuzz() {
        val mgr = StationAudioService.instance?.bleRemoteManager
        if (mgr == null) {
            Toast.makeText(this, "BLE-служба ещё запускается...", Toast.LENGTH_SHORT).show()
            return
        }
        mgr.triggerBuzzer { _, msg ->
            handler.post {
                Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                remoteSearchDetail = msg
            }
        }
    }

    private fun refreshBleRemoteState() {
        val mgr = StationAudioService.instance?.bleRemoteManager ?: return
        val st = mgr.getRemoteStatus()
        remoteConnected = st.connected
        remoteBonded = st.bonded
        remoteName = st.name
        remoteBatteryPct = st.batteryPct
        if (st.connected) {
            remoteAutoSearching = false
            handler.removeCallbacks(remoteRetryRunnable)
        }
    }

    private fun pushConfigPatch(patch: JSONObject, toastMsg: String) {
        thread(isDaemon = true) {
            val ok = httpPostJson("http://127.0.0.1:8080/api/config", patch.toString())
            handler.post {
                if (ok) Toast.makeText(this, toastMsg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun postAsync(url: String, jsonBody: String) {
        thread(isDaemon = true) { httpPostJson(url, jsonBody) }
    }

    private fun httpPostJson(url: String, jsonBody: String): Boolean {
        return try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = 2000
                readTimeout = 4000
                setRequestProperty("Content-Type", "application/json")
            }
            conn.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            conn.disconnect()
            code in 200..299
        } catch (_: Throwable) {
            false
        }
    }
}
