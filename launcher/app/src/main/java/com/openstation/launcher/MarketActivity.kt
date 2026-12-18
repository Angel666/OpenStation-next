package com.openstation.launcher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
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
import com.openstation.launcher.market.ApkInspection
import com.openstation.launcher.market.CatalogSource
import com.openstation.launcher.market.InstallStageEvent
import com.openstation.launcher.market.InstalledAppEntry
import com.openstation.launcher.market.MarketApp
import com.openstation.launcher.market.MarketCatalog
import com.openstation.launcher.market.MarketImageLoader
import com.openstation.launcher.market.MarketInstallReceiver
import com.openstation.launcher.market.MarketInstaller
import com.openstation.launcher.market.MarketPrefs
import com.openstation.launcher.market.MarketRepository
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvDialogOverlay
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvProgressTrack
import com.openstation.launcher.ui.components.TvScreenBackground
import com.openstation.launcher.ui.components.TvSettingSwitchRow
import com.openstation.launcher.ui.components.TvTextInputField
import com.openstation.launcher.ui.components.rememberDrawableBitmap
import com.openstation.launcher.ui.theme.LiquidGlassKit
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.ui.theme.OpenStationTvTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

class MarketActivity : ComponentActivity() {

    enum class MarketTab {
        CATALOG,
        UPDATES,
        INSTALLED,
        LOCAL_APK,
        SETTINGS
    }

    companion object {
        private const val REQ_STORAGE_PERM = 4021
    }

    private sealed interface MarketModalState {
        data class AppDetail(val app: MarketApp) : MarketModalState
        data class LocalApkConfirm(val file: File, val info: ApkInspection, val sigMismatch: Boolean) : MarketModalState
        data class ConfirmUninstall(val entry: InstalledAppEntry) : MarketModalState
        data class Progress(
            val title: String,
            val stage: String,
            val stats: String,
            val progressPct: Int,
            val indeterminate: Boolean,
            val running: Boolean,
            val success: Boolean? = null,
            val needsUnknownSources: Boolean = false,
            val signatureConflictApp: MarketApp? = null
        ) : MarketModalState
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val inspectExecutor = Executors.newFixedThreadPool(2)

    private var activeTaskCancel: AtomicBoolean? = null
    private var activeTaskRunning = false

    private var currentTab by mutableStateOf(MarketTab.CATALOG)
    private var selectedCategory by mutableStateOf("Все")
    private var showSystemInstalled by mutableStateOf(false)
    private var daemonRootAlive by mutableStateOf(false)
    private var preferDaemonRoot by mutableStateOf(true)
    private var autoCheckUpdates by mutableStateOf(true)
    private var catalog by mutableStateOf<MarketCatalog?>(null)
    private var installedApps by mutableStateOf<List<InstalledAppEntry>>(emptyList())
    private var currentBrowseDir by mutableStateOf<File>(File("/sdcard"))
    private var permissionTick by mutableIntStateOf(0)
    private var modalState by mutableStateOf<MarketModalState?>(null)

    private val inspectedApks = mutableStateMapOf<String, ApkInspection>()

    private val storagePermLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {
        permissionTick++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LiquidGlassKit.ensureInitialized(this)
        StationAudioService.ensureStarted(this)
        currentBrowseDir = resolveDefaultApkDir()
        preferDaemonRoot = MarketPrefs.isPreferDaemonRoot(this)
        autoCheckUpdates = MarketPrefs.getAutoCheckUpdates(this)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!handleBackPressed()) {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        })

        setContent {
            OpenStationTvTheme {
                MarketTvScreen()
            }
        }

        probeDaemonAndLoadCatalog(forceNetwork = false)
    }

    override fun onResume() {
        super.onResume()
        LiquidGlassKit.ensureInitialized(this)
        StationAudioService.ensureStarted(this)
        preferDaemonRoot = MarketPrefs.isPreferDaemonRoot(this)
        autoCheckUpdates = MarketPrefs.getAutoCheckUpdates(this)
        permissionTick++
        refreshInstalledListAsync()
    }

    override fun onDestroy() {
        MarketInstallReceiver.activeCallback = null
        inspectExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_ESCAPE) {
            if (handleBackPressed()) return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun handleBackPressed(): Boolean {
        if (modalState != null) {
            if (activeTaskRunning) {
                activeTaskCancel?.set(true)
            } else {
                closeModal()
            }
            return true
        }
        if (currentTab == MarketTab.LOCAL_APK && canNavigateUpDir()) {
            currentBrowseDir = currentBrowseDir.parentFile ?: currentBrowseDir
            return true
        }
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        return true
    }

    private fun closeModal() {
        MarketInstallReceiver.activeCallback = null
        modalState = null
    }

    @Composable
    private fun MarketTvScreen() {
        val palette = LocalOpenStationPalette.current
        val updates = remember(catalog, installedApps) { computeAvailableUpdates() }

        TvScreenBackground {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 48.dp, vertical = 20.dp)
                ) {
                    // Header
                    MarketHeaderBar(
                        updatesCount = updates.size,
                        daemonAlive = daemonRootAlive,
                        preferRoot = preferDaemonRoot,
                        onTabSelect = { currentTab = it },
                        onRefresh = {
                            Toast.makeText(this@MarketActivity, "Обновляю каталог...", Toast.LENGTH_SHORT).show()
                            probeDaemonAndLoadCatalog(forceNetwork = true)
                        },
                        onClose = {
                            finish()
                            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
                        }
                    )

                    Spacer(Modifier.height(14.dp))

                    // Body stage
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        when (currentTab) {
                            MarketTab.CATALOG -> CatalogTabScreen()
                            MarketTab.UPDATES -> UpdatesTabScreen(updates)
                            MarketTab.INSTALLED -> InstalledTabScreen()
                            MarketTab.LOCAL_APK -> LocalApkTabScreen()
                            MarketTab.SETTINGS -> SettingsTabScreen()
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Footer
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "OK — открыть  ·  ◀ ▶ — разделы  ·  ▲ ▼ — навигация  ·  Назад — закрыть",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary
                        )
                        val cat = catalog
                        Text(
                            text = when (cat?.source) {
                                CatalogSource.NETWORK -> "Онлайн-каталог v${cat.catalogVersion} · ${cat.apps.size} прил."
                                CatalogSource.CACHE -> "Кэш каталога · ${cat.apps.size} прил."
                                else -> "Встроенный каталог · ${cat?.apps?.size ?: 0} прил."
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textMuted
                        )
                    }
                }

                // Active modal
                when (val m = modalState) {
                    is MarketModalState.AppDetail -> AppDetailModal(m.app)
                    is MarketModalState.LocalApkConfirm -> LocalApkConfirmModal(m.file, m.info, m.sigMismatch)
                    is MarketModalState.ConfirmUninstall -> ConfirmUninstallModal(m.entry)
                    is MarketModalState.Progress -> ProgressModal(m)
                    null -> Unit
                }
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun MarketHeaderBar(
        updatesCount: Int,
        daemonAlive: Boolean,
        preferRoot: Boolean,
        onTabSelect: (MarketTab) -> Unit,
        onRefresh: () -> Unit,
        onClose: () -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        val daemonText = when {
            preferRoot && daemonAlive -> "Root-установка (openstationd)"
            daemonAlive -> "Служба активна · Системный режим"
            else -> "Системный установщик Android"
        }
        val daemonColor = when {
            preferRoot && daemonAlive -> palette.success
            daemonAlive -> palette.secondaryAccent
            else -> palette.warning
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            // Left brand + daemon badge
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, Color(0x66E8C686))),
                    modifier = Modifier.size(40.dp)
                ) {
                    Box(modifier = Modifier.fillMaxSize().padding(6.dp), contentAlignment = Alignment.Center) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_launcher_open),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "OPENSTATION ",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "APPS",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFFE8C686)
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(daemonColor)
                        )
                        Text(
                            text = daemonText,
                            style = MaterialTheme.typography.labelSmall,
                            color = daemonColor,
                            maxLines = 1
                        )
                    }
                }
            }

            // Center 5 tabs
            val tabs = listOf(
                MarketTab.CATALOG to "Каталог",
                MarketTab.UPDATES to if (updatesCount > 0) "Обновления ($updatesCount)" else "Обновления",
                MarketTab.INSTALLED to "Установленные",
                MarketTab.LOCAL_APK to "APK с диска",
                MarketTab.SETTINGS to "Настройки"
            )
            LazyRow(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 14.dp)
                    .focusRestorer(),
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally)
            ) {
                items(tabs, key = { it.first.name }) { (tab, title) ->
                    TvPill(
                        text = title,
                        selected = (currentTab == tab),
                        badgeColor = if (tab == MarketTab.UPDATES && updatesCount > 0) palette.warning else null,
                        onClick = { onTabSelect(tab) }
                    )
                }
            }

            // Right actions
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TvActionButton(
                    text = "Обновить",
                    tone = TvButtonTone.Secondary,
                    onClick = onRefresh,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    leading = {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
                TvActionButton(
                    text = "Домой",
                    tone = TvButtonTone.Ghost,
                    onClick = onClose,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    leading = {
                        Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
            }
        }
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Composable
    private fun CatalogTabScreen() {
        val cat = catalog
        if (cat == null) {
            CenteredEmptyCard(
                title = "Загрузка каталога...",
                body = "Проверяем локальный кэш и список приложений."
            )
            return
        }

        val categories = remember(cat) {
            buildList {
                add("Все")
                cat.apps.map { it.category }.distinct().forEach { add(it) }
            }
        }
        val activeCategory = if (selectedCategory in categories) selectedCategory else "Все"
        val visibleApps = remember(cat, activeCategory) {
            if (activeCategory == "Все") cat.apps else cat.apps.filter { it.category == activeCategory }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Category pills + Source status
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                LazyRow(
                    modifier = Modifier
                        .weight(1f)
                        .focusRestorer(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(categories, key = { it }) { catName ->
                        TvPill(
                            text = catName,
                            selected = (catName == activeCategory),
                            onClick = { selectedCategory = catName }
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                val sourceLabel = when (cat.source) {
                    CatalogSource.BUNDLED -> "Встроенный каталог · Настройки"
                    CatalogSource.CACHE -> "Офлайн-кэш · Настройки"
                    CatalogSource.NETWORK -> "Онлайн · ${cat.apps.size} прил."
                }
                TvPill(
                    text = sourceLabel,
                    selected = false,
                    onClick = { currentTab = MarketTab.SETTINGS }
                )
            }

            if (cat.warning.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                SlimWarningBanner(cat.warning)
            }

            Spacer(Modifier.height(12.dp))

            if (visibleApps.isEmpty()) {
                CenteredEmptyCard(
                    title = "В этой категории пусто",
                    body = "Выберите «Все» или добавьте свой каталог JSON в Настройках.",
                    ctaLabel = "Сбросить фильтр",
                    onCta = { selectedCategory = "Все" }
                )
                return
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                items(visibleApps, key = { "${it.id}_${it.packageName}" }) { app ->
                    CatalogAppCard(
                        app = app,
                        onClick = { modalState = MarketModalState.AppDetail(app) }
                    )
                }
            }
        }
    }

    @Composable
    private fun CatalogAppCard(
        app: MarketApp,
        onClick: () -> Unit
    ) {
        val palette = LocalOpenStationPalette.current
        val installedCode = remember(app.packageName, installedApps) {
            MarketRepository.getInstalledVersionCode(packageManager, app.packageName)
        }
        val installedName = remember(app.packageName, installedApps) {
            MarketRepository.getInstalledVersionName(packageManager, app.packageName)
        }
        val isInstalled = installedCode >= 0L
        val hasUpdate = isInstalled && app.versionCode > installedCode

        val badgeText = when {
            hasUpdate -> "Обновить"
            isInstalled -> "Установлено"
            else -> "Доступно"
        }
        val badgeColor = when {
            hasUpdate -> Color(0xFFE8C686)
            isInstalled -> palette.success
            else -> palette.secondaryAccent
        }

        TvCardContainer(
            onClick = onClick,
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(152.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                MarketAppIcon(app = app, sizeDp = 48)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "v${app.versionName} · ${MarketRepository.formatBytes(app.sizeBytes)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                TvPill(
                    text = badgeText,
                    selected = hasUpdate,
                    badgeColor = badgeColor
                )
            }

            Spacer(Modifier.height(10.dp))

            Text(
                text = app.description.ifEmpty { app.packageName },
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = app.category,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.textMuted,
                    maxLines = 1
                )
                Text(
                    text = if (isInstalled) "На станции: v$installedName" else app.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (hasUpdate) Color(0xFFE8C686) else palette.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    @Composable
    private fun UpdatesTabScreen(updates: List<MarketApp>) {
        val palette = LocalOpenStationPalette.current
        if (updates.isEmpty()) {
            CenteredEmptyCard(
                title = "Все приложения обновлены",
                body = "Установленные на Яндекс Станции Макс приложения соответствуют последним версиям в каталоге.",
                ctaLabel = "Проверить каталог",
                onCta = { probeDaemonAndLoadCatalog(forceNetwork = true) }
            )
            return
        }

        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TvActionButton(
                    text = "Обновить всё (${updates.size})",
                    tone = TvButtonTone.Primary,
                    onClick = { startBatchUpdate(updates) },
                    leading = {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                )
            }

            Spacer(Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(updates, key = { it.packageName }) { app ->
                    val curName = MarketRepository.getInstalledVersionName(packageManager, app.packageName)
                    MarketActionListRow(
                        icon = { MarketAppIcon(app = app, sizeDp = 44) },
                        title = app.name,
                        subtitle = "${app.packageName} · v$curName → v${app.versionName} (${MarketRepository.formatBytes(app.sizeBytes)})",
                        detail = app.changelog.ifEmpty { app.description },
                        badgeText = "Обновление",
                        badgeColor = palette.warning,
                        secondaryLabel = "Подробнее",
                        secondaryTone = TvButtonTone.Secondary,
                        onSecondary = { modalState = MarketModalState.AppDetail(app) },
                        primaryLabel = "Обновить",
                        primaryTone = TvButtonTone.Primary,
                        onPrimary = { startCatalogInstall(app) }
                    )
                }
            }
        }
    }

    @Composable
    private fun InstalledTabScreen() {
        val palette = LocalOpenStationPalette.current
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TvPill(
                    text = "Сторонние приложения",
                    selected = !showSystemInstalled,
                    onClick = {
                        showSystemInstalled = false
                        refreshInstalledListAsync()
                    }
                )
                TvPill(
                    text = "Все (+системные)",
                    selected = showSystemInstalled,
                    onClick = {
                        showSystemInstalled = true
                        refreshInstalledListAsync()
                    }
                )
                Text(
                    text = "Найдено: ${installedApps.size}",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary,
                    modifier = Modifier.padding(start = 6.dp)
                )
            }

            Spacer(Modifier.height(12.dp))

            if (installedApps.isEmpty()) {
                CenteredEmptyCard(
                    title = "Сторонних приложений не найдено",
                    body = "Установите нужное приложение из Каталога или выберите APK-файл с диска.",
                    ctaLabel = "Открыть Каталог",
                    onCta = { currentTab = MarketTab.CATALOG }
                )
                return
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(installedApps, key = { it.packageName }) { entry ->
                    val verLabel = if (entry.versionName.isNotEmpty()) {
                        "v${entry.versionName} (${entry.versionCode})"
                    } else {
                        "build ${entry.versionCode}"
                    }
                    val badgeColor = when {
                        entry.isProtected -> palette.textMuted
                        entry.isTvApp -> palette.secondaryAccent
                        else -> Color(0xFFC084FC)
                    }
                    val badgeTxt = when {
                        entry.isProtected -> "Система"
                        entry.isTvApp -> "Android TV"
                        else -> "Приложение"
                    }
                    val canLaunch = entry.launchIntent != null && entry.packageName != packageName
                    val canDelete = !entry.isProtected

                    MarketActionListRow(
                        icon = { DrawableOrMonogramIcon(entry.icon, entry.label, AndroidColor.parseColor("#38BDF8"), 44) },
                        title = entry.label,
                        subtitle = "${entry.packageName} · $verLabel",
                        detail = "",
                        badgeText = badgeTxt,
                        badgeColor = badgeColor,
                        secondaryLabel = if (canDelete) "Удалить" else null,
                        secondaryTone = TvButtonTone.Danger,
                        onSecondary = { modalState = MarketModalState.ConfirmUninstall(entry) },
                        primaryLabel = if (canLaunch) "Открыть" else null,
                        primaryTone = TvButtonTone.Primary,
                        onPrimary = {
                            val li = entry.launchIntent
                            if (li != null) {
                                try {
                                    startActivity(li)
                                } catch (e: Throwable) {
                                    Toast.makeText(this@MarketActivity, "Не удалось открыть: ${e.message}", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }
        }
    }

    @Composable
    private fun LocalApkTabScreen() {
        val palette = LocalOpenStationPalette.current
        val hasPerm = remember(permissionTick) { hasStorageReadPermission() }
        if (!hasPerm) {
            CenteredEmptyCard(
                title = "Требуется разрешение на чтение файлов",
                body = "Чтобы показать загруженные APK из папки Download и накопителя, разрешите доступ к памяти.",
                ctaLabel = "Разрешить доступ",
                onCta = {
                    storagePermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                },
                secondaryLabel = "Настройки разрешений Android",
                onSecondary = { openAppPermissionSettings() }
            )
            return
        }

        val dlDir = remember { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }
        val sdRoot = remember { Environment.getExternalStorageDirectory() }
        val browseDir = remember(currentBrowseDir) {
            if (!currentBrowseDir.exists() || !currentBrowseDir.isDirectory) resolveDefaultApkDir() else currentBrowseDir
        }

        val (dirs, apks) = remember(browseDir) {
            val entries = browseDir.listFiles()
            val dList = ArrayList<File>()
            val aList = ArrayList<File>()
            if (entries != null) {
                for (f in entries) {
                    if (f.name.startsWith(".")) continue
                    if (f.isDirectory) dList.add(f)
                    else if (f.isFile && f.name.lowercase(Locale.US).endsWith(".apk")) aList.add(f)
                }
            }
            dList.sortBy { it.name.lowercase(Locale.getDefault()) }
            aList.sortBy { it.name.lowercase(Locale.getDefault()) }
            dList to aList
        }

        LaunchedEffect(apks) {
            for (apk in apks) {
                val path = apk.absolutePath
                if (!inspectedApks.containsKey(path)) {
                    inspectExecutor.execute {
                        val info = MarketRepository.inspectLocalApk(applicationContext, apk)
                        if (info != null) {
                            mainHandler.post { inspectedApks[path] = info }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxSize()) {
            // Navigation header strip
            TvCardContainer(
                cornerRadius = 16.dp,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TvActionButton(
                        text = "Вверх",
                        tone = TvButtonTone.Secondary,
                        enabled = canNavigateUpDir(),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = {
                            if (canNavigateUpDir()) {
                                currentBrowseDir = browseDir.parentFile ?: browseDir
                            }
                        },
                        leading = {
                            Icon(Icons.Rounded.ArrowUpward, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    TvActionButton(
                        text = "Загрузки",
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = { currentBrowseDir = if (dlDir.isDirectory) dlDir else sdRoot }
                    )
                    TvActionButton(
                        text = "Память",
                        tone = TvButtonTone.Secondary,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        onClick = { currentBrowseDir = sdRoot },
                        leading = {
                            Icon(Icons.Rounded.SdStorage, contentDescription = null, modifier = Modifier.size(16.dp))
                        }
                    )
                    Text(
                        text = browseDir.absolutePath,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = Color(0xFFE8C686),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            if (dirs.isEmpty() && apks.isEmpty()) {
                CenteredEmptyCard(
                    title = "APK-файлы не найдены",
                    body = "Скопируйте .apk в ${browseDir.absolutePath} (через веб-пульт или USB) и нажмите «Обновить».",
                    ctaLabel = "Перейти в Загрузки",
                    onCta = { currentBrowseDir = if (dlDir.isDirectory) dlDir else sdRoot }
                )
                return
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(dirs, key = { "dir_${it.absolutePath}" }) { dir ->
                    val subCount = remember(dir) {
                        dir.listFiles()?.count { it.isFile && it.name.lowercase(Locale.US).endsWith(".apk") } ?: 0
                    }
                    MarketActionListRow(
                        icon = {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.surface3),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Folder,
                                    contentDescription = null,
                                    tint = Color(0xFFE8C686),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        },
                        title = dir.name,
                        subtitle = if (subCount > 0) "Папка · $subCount APK" else "Папка",
                        detail = "",
                        badgeText = "Каталог",
                        badgeColor = Color(0xFFE8C686),
                        primaryLabel = "Открыть",
                        primaryTone = TvButtonTone.Secondary,
                        onPrimary = { currentBrowseDir = dir }
                    )
                }

                items(apks, key = { "apk_${it.absolutePath}" }) { apk ->
                    val info = inspectedApks[apk.absolutePath]
                    MarketActionListRow(
                        icon = {
                            DrawableOrMonogramIcon(
                                info?.icon,
                                info?.label ?: "A",
                                AndroidColor.parseColor("#38BDF8"),
                                44
                            )
                        },
                        title = info?.label ?: apk.name,
                        subtitle = if (info != null) {
                            "${info.packageName} · v${info.versionName} (${info.versionCode}) · ${MarketRepository.formatBytes(info.sizeBytes)}"
                        } else {
                            MarketRepository.formatBytes(apk.length())
                        },
                        detail = "",
                        badgeText = "APK",
                        badgeColor = palette.secondaryAccent,
                        primaryLabel = "Установить",
                        primaryTone = TvButtonTone.Primary,
                        onPrimary = { inspectAndConfirmLocalApk(apk) }
                    )
                }
            }
        }
    }

    @Composable
    private fun SettingsTabScreen() {
        val palette = LocalOpenStationPalette.current
        var urlText by remember { mutableStateOf(MarketPrefs.getCatalogUrl(this@MarketActivity)) }

        val availGb = remember {
            try {
                MarketRepository.formatBytes(StatFs(filesDir.absolutePath).availableBytes)
            } catch (_: Throwable) {
                "—"
            }
        }
        val abi = remember { Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a" }
        val canUnknown = remember(permissionTick) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                try {
                    packageManager.canRequestPackageInstalls()
                } catch (_: Throwable) {
                    false
                }
            } else {
                true
            }
        }
        val hasStorage = remember(permissionTick) { hasStorageReadPermission() }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Left Card
            TvCardContainer(
                modifier = Modifier.weight(1.15f),
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(22.dp)
            ) {
                Text(
                    text = "Источник каталога и установка",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "URL каталога (JSON по HTTPS/HTTP). Оставьте пустым для встроенного каталога.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(12.dp))

                TvTextInputField(
                    value = urlText,
                    onValueChange = { urlText = it },
                    placeholder = MarketPrefs.DEFAULT_CATALOG_URL,
                    onSubmit = {},
                    imeAction = ImeAction.Done
                )

                Spacer(Modifier.height(14.dp))

                TvSettingSwitchRow(
                    title = "Автопроверка обновлений при запуске",
                    checked = autoCheckUpdates,
                    onToggle = {
                        val next = !autoCheckUpdates
                        autoCheckUpdates = next
                        MarketPrefs.setAutoCheckUpdates(this@MarketActivity, next)
                    }
                )

                Spacer(Modifier.height(8.dp))

                TvSettingSwitchRow(
                    title = "Тихая root-установка через openstationd",
                    checked = preferDaemonRoot,
                    onToggle = {
                        val next = !preferDaemonRoot
                        preferDaemonRoot = next
                        MarketPrefs.setPreferDaemonRoot(this@MarketActivity, next)
                    }
                )

                Spacer(Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (daemonRootAlive) palette.success else palette.warning)
                    )
                    Text(
                        text = if (daemonRootAlive) {
                            "Служба openstationd отвечает на 127.0.0.1:8080 — APK ставятся без диалогов."
                        } else {
                            "openstationd не отвечает — используется системный PackageInstaller."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (daemonRootAlive) palette.success else palette.warning
                    )
                }

                Spacer(Modifier.height(16.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvActionButton(
                        text = "Сохранить и обновить",
                        tone = TvButtonTone.Primary,
                        onClick = {
                            val u = urlText.trim()
                            if (u.isNotEmpty() && !u.startsWith("https://") && !u.startsWith("http://")) {
                                Toast.makeText(
                                    this@MarketActivity,
                                    "Укажите корректный http:// или https:// URL",
                                    Toast.LENGTH_LONG
                                ).show()
                                return@TvActionButton
                            }
                            MarketPrefs.setCatalogUrl(this@MarketActivity, u)
                            Toast.makeText(this@MarketActivity, "Настройки сохранены, обновляю каталог", Toast.LENGTH_SHORT).show()
                            probeDaemonAndLoadCatalog(forceNetwork = true)
                            currentTab = MarketTab.CATALOG
                        }
                    )
                    TvActionButton(
                        text = "Основной репозиторий",
                        tone = TvButtonTone.Secondary,
                        onClick = {
                            urlText = MarketPrefs.DEFAULT_CATALOG_URL
                            MarketPrefs.setCatalogUrl(this@MarketActivity, MarketPrefs.DEFAULT_CATALOG_URL)
                            Toast.makeText(this@MarketActivity, "Восстановлен каталог OpenStation Market", Toast.LENGTH_SHORT).show()
                            probeDaemonAndLoadCatalog(forceNetwork = true)
                        }
                    )
                }
            }

            // Right Card
            TvCardContainer(
                modifier = Modifier.weight(0.85f),
                cornerRadius = 18.dp,
                contentPadding = PaddingValues(22.dp)
            ) {
                Text(
                    text = "Станция и безопасность",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                    border = Border(BorderStroke(1.dp, palette.border))
                ) {
                    Text(
                        text = "Устройство: ${Build.MODEL} ($abi)\nAndroid ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})\nСвободно в /data: $availGb",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textPrimary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp)
                    )
                }

                Spacer(Modifier.height(14.dp))

                TvActionButton(
                    text = if (canUnknown) {
                        "Установка из неизвестных источников разрешена"
                    } else {
                        "Разрешить установку из неизвестных источников"
                    },
                    tone = TvButtonTone.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { openUnknownSourcesSettings() },
                    leading = if (canUnknown) {
                        { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(18.dp)) }
                    } else null
                )

                Spacer(Modifier.height(10.dp))

                TvActionButton(
                    text = if (hasStorage) {
                        "Доступ к файлам (/sdcard/Download) выдан"
                    } else {
                        "Выдать доступ к памяти (APK с диска)"
                    },
                    tone = TvButtonTone.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        if (!hasStorage) {
                            storagePermLauncher.launch(Manifest.permission.READ_EXTERNAL_STORAGE)
                        } else {
                            currentTab = MarketTab.LOCAL_APK
                        }
                    },
                    leading = if (hasStorage) {
                        { Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = palette.success, modifier = Modifier.size(18.dp)) }
                    } else null
                )

                Spacer(Modifier.height(14.dp))

                Text(
                    text = "OpenStation Market v1.4 — встроенный модуль лаунчера.\nКаждый APK перед установкой проходит проверку SHA-256, minSdk и совпадения цифровой подписи.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textMuted
                )
            }
        }
    }

    @Composable
    private fun AppDetailModal(app: MarketApp) {
        val palette = LocalOpenStationPalette.current
        val installedVer = MarketRepository.getInstalledVersionCode(packageManager, app.packageName)
        val installedName = MarketRepository.getInstalledVersionName(packageManager, app.packageName)
        val isInstalled = installedVer >= 0L
        val hasUpdate = isInstalled && app.versionCode > installedVer
        val isProtected = MarketRepository.PROTECTED_PACKAGES.contains(app.packageName)

        val primaryFocus = remember { FocusRequester() }
        LaunchedEffect(app.packageName) {
            runCatching { primaryFocus.requestFocus() }
        }

        val verSummary = when {
            hasUpdate -> "Установлено v$installedName → Доступно v${app.versionName}"
            isInstalled -> "Установлено v$installedName (код $installedVer)"
            else -> "Версия v${app.versionName} (код ${app.versionCode})"
        }
        val shortSha = app.sha256.take(12) + "…" + app.sha256.takeLast(8)

        TvDialogOverlay(onDismiss = { closeModal() }, maxWidth = 720.dp) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                MarketAppIcon(app = app, sizeDp = 64)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = app.name,
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${app.packageName} · ${app.category}",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Surface(
                shape = RoundedCornerShape(14.dp),
                colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                border = Border(BorderStroke(1.dp, palette.secondaryAccent.copy(alpha = 0.35f)))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = palette.secondaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "$verSummary · Размер: ${MarketRepository.formatBytes(app.sizeBytes)} · Android SDK ${app.minSdk}+\nSHA-256 проверен: $shortSha",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.secondaryAccent
                    )
                }
            }

            if (app.description.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text(
                    text = app.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textPrimary
                )
            }
            if (app.changelog.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Что нового: ${app.changelog}",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFE8C686)
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TvActionButton(
                    text = "Закрыть",
                    tone = TvButtonTone.Ghost,
                    onClick = { closeModal() }
                )

                if (isInstalled && !isProtected) {
                    TvActionButton(
                        text = "Удалить",
                        tone = TvButtonTone.Danger,
                        onClick = {
                            MarketInstaller.uninstallPackage(
                                this@MarketActivity,
                                app.packageName,
                                MarketPrefs.isPreferDaemonRoot(this@MarketActivity)
                            ) { ok, msg ->
                                Toast.makeText(this@MarketActivity, msg, Toast.LENGTH_LONG).show()
                                if (ok) {
                                    closeModal()
                                    refreshInstalledListAsync()
                                }
                            }
                        }
                    )
                }

                if (isInstalled && app.packageName != packageName) {
                    val li = packageManager.getLeanbackLaunchIntentForPackage(app.packageName)
                        ?: packageManager.getLaunchIntentForPackage(app.packageName)
                    if (li != null) {
                        TvActionButton(
                            text = "Открыть",
                            tone = TvButtonTone.Secondary,
                            onClick = {
                                closeModal()
                                startActivity(li.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            }
                        )
                    }
                }

                val primaryText = when {
                    hasUpdate -> "Обновить"
                    isInstalled -> "Переустановить"
                    else -> "Установить"
                }
                TvActionButton(
                    text = primaryText,
                    tone = TvButtonTone.Primary,
                    modifier = Modifier.focusRequester(primaryFocus),
                    onClick = { startCatalogInstall(app) }
                )
            }
        }
    }

    @Composable
    private fun LocalApkConfirmModal(
        file: File,
        info: ApkInspection,
        sigMismatch: Boolean
    ) {
        val palette = LocalOpenStationPalette.current
        val curCode = MarketRepository.getInstalledVersionCode(packageManager, info.packageName)
        val curName = MarketRepository.getInstalledVersionName(packageManager, info.packageName)
        val statusTxt = when {
            curCode < 0L -> "Новое приложение · ${MarketRepository.formatBytes(info.sizeBytes)} · SDK ${info.minSdk}+"
            info.versionCode > curCode -> "Обновление v$curName → v${info.versionName} · ${MarketRepository.formatBytes(info.sizeBytes)}"
            info.versionCode == curCode -> "Переустановка текущей версии v$curName"
            else -> "Даунгрейд v$curName → v${info.versionName} (поддерживается root-режимом)"
        }

        TvDialogOverlay(onDismiss = { closeModal() }, maxWidth = 640.dp) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                DrawableOrMonogramIcon(info.icon, info.label, AndroidColor.parseColor("#38BDF8"), 56)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = info.label,
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary
                    )
                    Text(
                        text = "${info.packageName} · v${info.versionName} (${info.versionCode})",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            Text(
                text = "$statusTxt\nФайл: ${file.name}\nПримечание: для локальных файлов SHA-256 не сверяется с каталогом.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )

            if (sigMismatch) {
                Spacer(Modifier.height(12.dp))
                SlimWarningBanner("Подпись этого APK отличается от установленной версии! Установка без удаления старой невозможна.")
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TvActionButton(
                    text = "Отмена",
                    tone = TvButtonTone.Ghost,
                    onClick = { closeModal() }
                )
                TvActionButton(
                    text = "Установить APK",
                    tone = TvButtonTone.Primary,
                    onClick = { startLocalApkInstall(file, info.label) }
                )
            }
        }
    }

    @Composable
    private fun ConfirmUninstallModal(entry: InstalledAppEntry) {
        val palette = LocalOpenStationPalette.current
        TvDialogOverlay(onDismiss = { closeModal() }, maxWidth = 540.dp) {
            Text(
                text = "Удалить ${entry.label}?",
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Пакет: ${entry.packageName}\nВсе данные приложения на станции будут удалены.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                TvActionButton(
                    text = "Отмена",
                    tone = TvButtonTone.Ghost,
                    onClick = { closeModal() }
                )
                TvActionButton(
                    text = "Удалить",
                    tone = TvButtonTone.Danger,
                    onClick = {
                        closeModal()
                        MarketInstaller.uninstallPackage(
                            this@MarketActivity,
                            entry.packageName,
                            MarketPrefs.isPreferDaemonRoot(this@MarketActivity)
                        ) { ok, msg ->
                            Toast.makeText(this@MarketActivity, msg, Toast.LENGTH_LONG).show()
                            if (ok) refreshInstalledListAsync()
                        }
                    }
                )
            }
        }
    }

    @Composable
    private fun ProgressModal(state: MarketModalState.Progress) {
        val palette = LocalOpenStationPalette.current
        val stageColor = when (state.success) {
            true -> palette.success
            false -> palette.danger
            null -> palette.secondaryAccent
        }

        TvDialogOverlay(
            onDismiss = {
                if (state.running) {
                    activeTaskCancel?.set(true)
                } else {
                    closeModal()
                }
            },
            maxWidth = 580.dp
        ) {
            Text(
                text = state.title,
                style = MaterialTheme.typography.headlineMedium,
                color = palette.textPrimary
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = state.stage,
                style = MaterialTheme.typography.bodyMedium,
                color = stageColor
            )
            Spacer(Modifier.height(14.dp))

            if (state.indeterminate) {
                val inf = rememberInfiniteTransition(label = "marketProgress")
                val pulse by inf.animateFloat(
                    initialValue = 0.2f,
                    targetValue = 0.9f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(850, easing = LinearEasing),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pulse"
                )
                TvProgressTrack(progress = pulse, height = 8.dp, fillColor = palette.accent)
            } else {
                TvProgressTrack(
                    progress = (state.progressPct / 100f).coerceIn(0f, 1f),
                    height = 8.dp,
                    fillColor = when (state.success) {
                        true -> palette.success
                        false -> palette.danger
                        null -> palette.accent
                    }
                )
            }

            if (state.stats.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = state.stats,
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
            ) {
                when {
                    state.running -> {
                        TvActionButton(
                            text = "Отменить",
                            tone = TvButtonTone.Secondary,
                            onClick = { activeTaskCancel?.set(true) }
                        )
                    }
                    state.needsUnknownSources -> {
                        TvActionButton(
                            text = "Закрыть",
                            tone = TvButtonTone.Ghost,
                            onClick = { closeModal() }
                        )
                        TvActionButton(
                            text = "Открыть настройки",
                            tone = TvButtonTone.Primary,
                            onClick = {
                                closeModal()
                                openUnknownSourcesSettings()
                            }
                        )
                    }
                    state.signatureConflictApp != null -> {
                        TvActionButton(
                            text = "Назад",
                            tone = TvButtonTone.Ghost,
                            onClick = { closeModal() }
                        )
                        TvActionButton(
                            text = "Переустановить",
                            tone = TvButtonTone.Danger,
                            onClick = { reinstallCatalogApp(state.signatureConflictApp) }
                        )
                    }
                    else -> {
                        TvActionButton(
                            text = "Закрыть",
                            tone = TvButtonTone.Primary,
                            onClick = { closeModal() }
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun MarketActionListRow(
        icon: @Composable () -> Unit,
        title: String,
        subtitle: String,
        detail: String,
        badgeText: String,
        badgeColor: Color,
        primaryLabel: String? = null,
        primaryTone: TvButtonTone = TvButtonTone.Primary,
        onPrimary: () -> Unit = {},
        secondaryLabel: String? = null,
        secondaryTone: TvButtonTone = TvButtonTone.Secondary,
        onSecondary: () -> Unit = {}
    ) {
        val palette = LocalOpenStationPalette.current
        TvCardContainer(
            cornerRadius = 16.dp,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                icon()

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (detail.isNotEmpty()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                TvPill(text = badgeText, selected = false, badgeColor = badgeColor)

                if (secondaryLabel != null) {
                    TvActionButton(
                        text = secondaryLabel,
                        tone = secondaryTone,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                        onClick = onSecondary
                    )
                }
                if (primaryLabel != null) {
                    TvActionButton(
                        text = primaryLabel,
                        tone = primaryTone,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 9.dp),
                        onClick = onPrimary
                    )
                }
            }
        }
    }

    @Composable
    private fun CenteredEmptyCard(
        title: String,
        body: String,
        ctaLabel: String? = null,
        onCta: (() -> Unit)? = null,
        secondaryLabel: String? = null,
        onSecondary: (() -> Unit)? = null
    ) {
        val palette = LocalOpenStationPalette.current
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            TvCardContainer(
                cornerRadius = 22.dp,
                contentPadding = PaddingValues(28.dp),
                modifier = Modifier.width(580.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.textPrimary,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary,
                        textAlign = TextAlign.Center
                    )
                    if (ctaLabel != null && onCta != null) {
                        Spacer(Modifier.height(18.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TvActionButton(
                                text = ctaLabel,
                                tone = TvButtonTone.Primary,
                                onClick = onCta
                            )
                            if (secondaryLabel != null && onSecondary != null) {
                                TvActionButton(
                                    text = secondaryLabel,
                                    tone = TvButtonTone.Secondary,
                                    onClick = onSecondary
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun SlimWarningBanner(msg: String) {
        val palette = LocalOpenStationPalette.current
        Surface(
            shape = RoundedCornerShape(12.dp),
            colors = SurfaceDefaults.colors(containerColor = Color(0x4D78350F)),
            border = Border(BorderStroke(1.dp, Color(0x77F59E0B))),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = palette.warning,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xFFFDE68A)
                )
            }
        }
    }

    @Composable
    private fun MarketAppIcon(app: MarketApp, sizeDp: Int) {
        val context = LocalContext.current
        val density = resources.displayMetrics.density
        val installedDrawable = remember(app.packageName, installedApps) {
            safePackageIcon(app.packageName)
        }
        val installedBitmap = rememberDrawableBitmap(installedDrawable, (sizeDp * 2).coerceAtLeast(96))
        val remoteBitmap by produceState<ImageBitmap?>(initialValue = null, app.iconUrl) {
            value = if (app.iconUrl.isBlank()) {
                null
            } else {
                withContext(Dispatchers.IO) {
                    MarketImageLoader.loadIconBitmap(context, app.iconUrl)?.asImageBitmap()
                }
            }
        }
        val monogram = remember(app.name, app.accentHex) {
            MarketImageLoader.createMonogramDrawable(app.name, app.accentColorOrDefault(), density)
        }
        val monogramBitmap = rememberDrawableBitmap(monogram, (sizeDp * 2).coerceAtLeast(96))
        val shown = remoteBitmap ?: installedBitmap ?: monogramBitmap

        if (shown != null) {
            Image(
                bitmap = shown,
                contentDescription = app.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(LocalOpenStationPalette.current.surface3)
            )
        }
    }

    @Composable
    private fun DrawableOrMonogramIcon(drawable: Drawable?, label: String, accentColor: Int, sizeDp: Int) {
        val density = resources.displayMetrics.density
        val fallback = remember(label, accentColor) {
            MarketImageLoader.createMonogramDrawable(label, accentColor, density)
        }
        val bmp = rememberDrawableBitmap(drawable ?: fallback, (sizeDp * 2).coerceAtLeast(96))
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = label,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(sizeDp.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
        }
    }

    // -----------------------------------------------------------------------------------------
    // Data Loading & Install Tasks
    // -----------------------------------------------------------------------------------------
    private fun probeDaemonAndLoadCatalog(forceNetwork: Boolean) {
        val customUrl = MarketPrefs.getCatalogUrl(this)
        thread(name = "MarketBootstrap") {
            val alive = MarketInstaller.checkDaemonOnline()
            val cat = MarketRepository.loadCatalog(applicationContext, customUrl, forceNetwork)
            val apps = MarketRepository.queryInstalledApps(applicationContext, showSystemInstalled)
            mainHandler.post {
                daemonRootAlive = alive
                catalog = cat
                installedApps = apps
            }
        }
    }

    private fun refreshInstalledListAsync() {
        thread(name = "MarketInstalledScan") {
            val apps = MarketRepository.queryInstalledApps(applicationContext, showSystemInstalled)
            val alive = MarketInstaller.checkDaemonOnline()
            mainHandler.post {
                installedApps = apps
                daemonRootAlive = alive
            }
        }
    }

    private fun computeAvailableUpdates(): List<MarketApp> {
        val cat = catalog ?: return emptyList()
        return cat.apps.filter { app ->
            val cur = MarketRepository.getInstalledVersionCode(packageManager, app.packageName)
            cur >= 0L && app.versionCode > cur
        }
    }

    private fun inspectAndConfirmLocalApk(apkFile: File) {
        val info = MarketRepository.inspectLocalApk(this, apkFile)
        if (info == null) {
            Toast.makeText(this, "Некорректный или повреждённый APK-файл", Toast.LENGTH_LONG).show()
            return
        }
        val curCode = MarketRepository.getInstalledVersionCode(packageManager, info.packageName)
        val installedSigs = if (curCode >= 0L) {
            MarketRepository.getInstalledSignatureDigests(packageManager, info.packageName)
        } else {
            emptySet()
        }
        val sigMismatch = curCode >= 0L && !MarketRepository.doSignaturesOverlap(installedSigs, info.signatures)
        modalState = MarketModalState.LocalApkConfirm(apkFile, info, sigMismatch)
    }

    private fun startCatalogInstall(app: MarketApp) {
        val cancelFlag = AtomicBoolean(false)
        activeTaskCancel = cancelFlag
        activeTaskRunning = true

        modalState = MarketModalState.Progress(
            title = app.name,
            stage = "Подготовка...",
            stats = "",
            progressPct = 0,
            indeterminate = true,
            running = true
        )

        MarketInstaller.installFromCatalog(
            context = this,
            app = app,
            preferDaemonRoot = MarketPrefs.isPreferDaemonRoot(this),
            cancelled = cancelFlag,
            listener = object : MarketInstaller.TaskListener {
                override fun onStage(event: InstallStageEvent) {
                    val cur = modalState as? MarketModalState.Progress ?: return
                    when (event.stage) {
                        "download" -> {
                            val speed = if (event.bytesPerSec > 0L) " · ${MarketRepository.formatBytes(event.bytesPerSec)}/с" else ""
                            modalState = cur.copy(
                                stage = "Шаг 1/3 · Загрузка APK...",
                                indeterminate = event.totalBytes <= 0L,
                                progressPct = event.progressPct,
                                stats = "${MarketRepository.formatBytes(event.downloadedBytes)} / ${MarketRepository.formatBytes(event.totalBytes)}$speed"
                            )
                        }
                        "verify" -> {
                            modalState = cur.copy(
                                stage = "Шаг 2/3 · Проверка SHA-256 и подписи...",
                                indeterminate = true,
                                stats = "Проверка целостности файла..."
                            )
                        }
                        "install" -> {
                            modalState = cur.copy(
                                stage = if (daemonRootAlive && MarketPrefs.isPreferDaemonRoot(this@MarketActivity)) {
                                    "Шаг 3/3 · Установка на станцию (root)..."
                                } else {
                                    "Шаг 3/3 · Запуск системного установщика..."
                                },
                                indeterminate = true,
                                stats = "Пожалуйста, подождите..."
                            )
                        }
                    }
                }

                override fun onSuccess(message: String) {
                    activeTaskRunning = false
                    modalState = MarketModalState.Progress(
                        title = "${app.name} — Готово",
                        stage = message,
                        stats = "Версия v${app.versionName} установлена",
                        progressPct = 100,
                        indeterminate = false,
                        running = false,
                        success = true
                    )
                    refreshInstalledListAsync()
                }

                override fun onError(message: String, needsUnknownSourcesPermission: Boolean) {
                    activeTaskRunning = false
                    val sigConflict = !needsUnknownSourcesPermission &&
                        MarketInstaller.isSignatureConflict(message) &&
                        MarketRepository.getInstalledVersionCode(packageManager, app.packageName) >= 0L
                    modalState = MarketModalState.Progress(
                        title = "${app.name} — Ошибка",
                        stage = message,
                        stats = when {
                            needsUnknownSourcesPermission -> "Разрешите установку из неизвестных источников или включите openstationd."
                            sigConflict -> "Новая версия подписана другим ключом разработчика. Обновиться можно только переустановкой — настройки и данные приложения будут удалены. Нажмите «Назад», чтобы отменить."
                            else -> "Установка не выполнена."
                        },
                        progressPct = 0,
                        indeterminate = false,
                        running = false,
                        success = false,
                        needsUnknownSources = needsUnknownSourcesPermission,
                        signatureConflictApp = if (sigConflict) app else null
                    )
                }
            }
        )
    }

    private fun reinstallCatalogApp(app: MarketApp) {
        closeModal()
        Toast.makeText(this, "Удаляю старую версию ${app.name}...", Toast.LENGTH_SHORT).show()
        MarketInstaller.uninstallPackage(this, app.packageName, MarketPrefs.isPreferDaemonRoot(this)) { ok, msg ->
            if (ok) {
                startCatalogInstall(app)
            } else {
                Toast.makeText(this, "Не удалось удалить ${app.name}: $msg", Toast.LENGTH_LONG).show()
                refreshInstalledListAsync()
            }
        }
    }

    private fun startBatchUpdate(apps: List<MarketApp>) {
        if (apps.isEmpty() || activeTaskRunning) return
        val cancelFlag = AtomicBoolean(false)
        activeTaskCancel = cancelFlag
        activeTaskRunning = true

        modalState = MarketModalState.Progress(
            title = "Обновление приложений",
            stage = "Подготовка...",
            stats = "",
            progressPct = 0,
            indeterminate = true,
            running = true
        )

        val updated = mutableListOf<String>()
        val needReinstall = mutableListOf<String>()
        val failed = mutableListOf<String>()

        fun finishBatch() {
            activeTaskRunning = false
            val ok = failed.isEmpty() && needReinstall.isEmpty()
            val lines = mutableListOf<String>()
            if (needReinstall.isNotEmpty()) {
                lines += "Нужна переустановка (другая подпись): ${needReinstall.joinToString()} — обновите их по одному на вкладке «Обновления»."
            }
            if (failed.isNotEmpty()) lines += "Ошибки: ${failed.joinToString("; ")}"
            modalState = MarketModalState.Progress(
                title = if (cancelFlag.get()) "Обновление остановлено" else "Обновление завершено",
                stage = "Обновлено: ${updated.size} из ${apps.size}",
                stats = lines.joinToString("\n"),
                progressPct = 100,
                indeterminate = false,
                running = false,
                success = ok
            )
            refreshInstalledListAsync()
        }

        fun next(i: Int) {
            if (i >= apps.size || cancelFlag.get()) {
                finishBatch()
                return
            }
            val app = apps[i]
            val cur = (modalState as? MarketModalState.Progress) ?: MarketModalState.Progress(
                title = "", stage = "", stats = "", progressPct = 0, indeterminate = true, running = true
            )
            modalState = cur.copy(
                title = "Обновление ${i + 1} из ${apps.size}: ${app.name}",
                indeterminate = true,
                stats = "v${MarketRepository.getInstalledVersionName(packageManager, app.packageName)} → v${app.versionName}"
            )
            MarketInstaller.installFromCatalog(
                context = this,
                app = app,
                preferDaemonRoot = MarketPrefs.isPreferDaemonRoot(this),
                cancelled = cancelFlag,
                listener = object : MarketInstaller.TaskListener {
                    override fun onStage(event: InstallStageEvent) {
                        val c = modalState as? MarketModalState.Progress ?: return
                        when (event.stage) {
                            "download" -> modalState = c.copy(
                                stage = "Загрузка APK...",
                                indeterminate = event.totalBytes <= 0L,
                                progressPct = event.progressPct
                            )
                            "verify" -> modalState = c.copy(stage = "Проверка SHA-256...", indeterminate = true)
                            "install" -> modalState = c.copy(stage = "Установка и выдача разрешений...", indeterminate = true)
                        }
                    }

                    override fun onSuccess(message: String) {
                        updated += app.name
                        next(i + 1)
                    }

                    override fun onError(message: String, needsUnknownSourcesPermission: Boolean) {
                        if (MarketInstaller.isSignatureConflict(message)) {
                            needReinstall += app.name
                        } else {
                            failed += "${app.name}: $message"
                        }
                        next(i + 1)
                    }
                }
            )
        }

        next(0)
    }

    private fun startLocalApkInstall(apkFile: File, label: String) {
        val cancelFlag = AtomicBoolean(false)
        activeTaskCancel = cancelFlag
        activeTaskRunning = false

        modalState = MarketModalState.Progress(
            title = label,
            stage = "Подготовка...",
            stats = apkFile.name,
            progressPct = 0,
            indeterminate = true,
            running = false
        )

        MarketInstaller.installLocalApk(
            context = this,
            apkFile = apkFile,
            preferDaemonRoot = MarketPrefs.isPreferDaemonRoot(this),
            listener = object : MarketInstaller.TaskListener {
                override fun onStage(event: InstallStageEvent) {
                    val c = modalState as? MarketModalState.Progress ?: return
                    modalState = c.copy(
                        stage = if (daemonRootAlive && MarketPrefs.isPreferDaemonRoot(this@MarketActivity)) {
                            "Установка APK на станцию (root)..."
                        } else {
                            "Подготовка системного установщика..."
                        },
                        indeterminate = true,
                        stats = apkFile.name
                    )
                }

                override fun onSuccess(message: String) {
                    activeTaskRunning = false
                    modalState = MarketModalState.Progress(
                        title = "$label — Готово",
                        stage = message,
                        stats = apkFile.name,
                        progressPct = 100,
                        indeterminate = false,
                        running = false,
                        success = true
                    )
                    refreshInstalledListAsync()
                }

                override fun onError(message: String, needsUnknownSourcesPermission: Boolean) {
                    activeTaskRunning = false
                    modalState = MarketModalState.Progress(
                        title = "$label — Ошибка",
                        stage = message,
                        stats = apkFile.name,
                        progressPct = 0,
                        indeterminate = false,
                        running = false,
                        success = false,
                        needsUnknownSources = needsUnknownSourcesPermission
                    )
                }
            }
        )
    }

    private fun safePackageIcon(pkg: String): Drawable? {
        return try {
            packageManager.getApplicationIcon(pkg)
        } catch (_: Throwable) {
            null
        }
    }

    private fun hasStorageReadPermission(): Boolean {
        return checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun resolveDefaultApkDir(): File {
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (dl.isDirectory) return dl
        val sd = Environment.getExternalStorageDirectory()
        if (sd.isDirectory) return sd
        return File("/sdcard")
    }

    private fun canNavigateUpDir(): Boolean {
        val sd = Environment.getExternalStorageDirectory()
        return try {
            val cur = currentBrowseDir.canonicalPath
            val root = sd.canonicalPath
            cur != root && cur.startsWith(root) && currentBrowseDir.parentFile != null
        } catch (_: Throwable) {
            currentBrowseDir.parentFile != null
        }
    }

    private fun openUnknownSourcesSettings() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                })
                return
            }
        } catch (_: Throwable) {
        }
        openAppPermissionSettings()
    }

    private fun openAppPermissionSettings() {
        try {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (_: Throwable) {
            Toast.makeText(this, "Не удалось открыть настройки Android", Toast.LENGTH_SHORT).show()
        }
    }
}
