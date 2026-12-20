package com.openstation.launcher.ui.home

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.openstation.launcher.station.StationCapabilities
import com.openstation.launcher.ui.components.AliceOrbCanvas
import com.openstation.launcher.ui.components.TvActionButton
import com.openstation.launcher.ui.components.TvButtonTone
import com.openstation.launcher.ui.components.TvCardContainer
import com.openstation.launcher.ui.components.TvDialogOverlay
import com.openstation.launcher.ui.components.TvPill
import com.openstation.launcher.ui.components.TvSettingSwitchRow
import com.openstation.launcher.ui.components.TvTextInputField
import com.openstation.launcher.ui.overlay.LiveOrbState
import com.openstation.launcher.ui.theme.LocalOpenStationPalette
import com.openstation.launcher.voice.AssistantPersonalities

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AssistantSettingsScreen(
    state: HomeUiState,
    firstFocusRequester: FocusRequester,
    animateOrb: Boolean,
    onTriggerAlice: () -> Unit,
    onToggleEnabled: () -> Unit,
    onToggleMic: () -> Unit,
    onToggleEchoGuard: () -> Unit,
    onToggleFreeBargeIn: () -> Unit,
    onToggleQuickCommands: () -> Unit,
    onToggleChime: () -> Unit,
    onSetRouting: (String) -> Unit,
    onSetLocalReplyVoice: (String) -> Unit,
    onSetLiveCommandReply: (String) -> Unit,
    onSetName: (String) -> Unit,
    onSetWakePhrase: (String) -> Unit,
    onSetVoice: (String) -> Unit,
    onSetPrompt: (String) -> Unit,
    onSwitchToHome: () -> Unit
) {
    val palette = LocalOpenStationPalette.current
    val listState = rememberLazyListState()
    var editingCustomName by remember { mutableStateOf(false) }
    var customNameDraft by remember(state.assistantName) { mutableStateOf(state.assistantName) }

    LaunchedEffect(state.currentPage, state.subScreen, state.activeModal) {
        if (state.currentPage == 2 && state.subScreen == HomeSubScreen.NONE && state.activeModal == HomeModal.NONE) {
            listState.scrollToItem(0)
            runCatching { firstFocusRequester.requestFocus() }
        }
    }

    val st = state.assistantState
    val effName = state.assistantName.ifBlank { "Алиса" }
    val effMale = LiveOrbState.isGrammaticallyMale()
    val readyWordCaps = if (effMale) "ГОТОВ" else "ГОТОВА"
    val readyWordLow = if (effMale) "готов" else "готова"
    val offWordCaps = if (effMale) "ВЫКЛЮЧЕН" else "ВЫКЛЮЧЕНА"
    val userTxt = if (st == "idle") "" else state.liveUserText.trim()
    val display = state.orbDisplayText

    val (accent, stateLabel, fallbackText) = when {
        state.startupShowActive -> Triple(
            palette.accent,
            "OPENSTATION MAX · ДОБРО ПОЖАЛОВАТЬ",
            "Голосовой ассистент готов к работе."
        )
        st == "connecting" -> Triple(Color(0xFF38BDF8), "${effName.uppercase()} · ПОДКЛЮЧЕНИЕ", "Подключаю голосовой поток...")
        st == "listening" -> Triple(Color(0xFF2DD4BF), "${effName.uppercase()} · СЛУШАЮ", "Говорите, я внимательно слушаю...")
        st == "thinking" -> Triple(
            Color(0xFFFBBF24),
            "${effName.uppercase()} · ДУМАЮ",
            if (userTxt.isNotEmpty()) "Обрабатываю: «$userTxt»" else "Формирую ответ..."
        )
        st == "speaking" -> Triple(Color(0xFFC084FC), "${effName.uppercase()} · ОТВЕЧАЮ", "Отвечаю голосом...")
        st == "error" -> Triple(Color(0xFFF87171), "${effName.uppercase()} · ОШИБКА", "Не удалось выполнить запрос")
        else -> Triple(
            if (state.assistantEnabled && !state.micMuted) palette.textPrimary else palette.textMuted,
            if (state.assistantEnabled && !state.micMuted) "${effName.uppercase()} · $readyWordCaps" else "${effName.uppercase()} · $offWordCaps",
            if (state.assistantEnabled && !state.micMuted) {
                "$effName $readyWordLow · Нажмите на Сферу или скажите «$effName»"
            } else {
                if (!state.assistantEnabled) "Ассистент отключён · Включите переключатель ниже"
                else "Микрофон выключен · Нажмите на Сферу для запуска вручную"
            }
        )
    }

    val presetNames = remember { listOf("Алиса", "Джарвис", "Пятница", "Макс") }
    val matchedPreset = presetNames.firstOrNull { it.equals(state.assistantName, ignoreCase = true) }
    val isAlisa = state.assistantName.equals("Алиса", ignoreCase = true) ||
        state.assistantName.equals("Alisa", ignoreCase = true)
    val showWakeRow = isAlisa && state.assistantWakeAvailablePhrases.isNotEmpty()
    val curPromptKey = AssistantPersonalities.keyForPrompt(state.assistantPrompt)

    val routingModes = remember {
        listOf(
            "offline" to "Офлайн",
            "hybrid" to "Гибрид",
            "live" to "Gemini Live",
            "pc" to "ПК (Ollama)",
            "cloud" to "Облако LLM"
        )
    }
    val localReplyModes = remember {
        listOf(
            "screen" to "Экран",
            "clips" to "Фразы",
            "tts" to "Голос TTS"
        )
    }
    val liveCmdModes = remember {
        listOf(
            "voice" to "Голосом",
            "screen" to "Только экран",
            "screen_chime" to "Экран + звук",
            "silent" to "Тихо"
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 36.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Hero Orb + Live Status Card
            item(key = "assistant_orb_hero") {
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    cornerRadius = 22.dp,
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(22.dp)
                    ) {
                        Surface(
                            onClick = onTriggerAlice,
                            modifier = Modifier
                                .size(156.dp)
                                .focusRequester(firstFocusRequester)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onSwitchToHome()
                                        true
                                    } else false
                                },
                            shape = ClickableSurfaceDefaults.shape(shape = CircleShape),
                            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
                            colors = ClickableSurfaceDefaults.colors(
                                containerColor = Color.Transparent,
                                contentColor = palette.textPrimary,
                                focusedContainerColor = palette.surface2.copy(alpha = 0.55f),
                                focusedContentColor = palette.textPrimary
                            ),
                            border = ClickableSurfaceDefaults.border(
                                border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.5f))),
                                focusedBorder = Border(BorderStroke(2.dp, palette.focusBorder))
                            )
                        ) {
                            AliceOrbCanvas(
                                modifier = Modifier.fillMaxSize(),
                                animate = animateOrb
                            )
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .animateContentSize()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(accent)
                                    )
                                    Text(
                                        text = stateLabel,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    TvPill(
                                        text = "Режим: ${homeRoutingLabel(state.assistantRouting)}",
                                        selected = false,
                                        badgeColor = palette.accent
                                    )
                                    TvPill(
                                        text = "Голос: ${StationCapabilities.voices.firstOrNull { it.first == state.assistantVoice }?.second ?: state.assistantVoice}",
                                        selected = false
                                    )
                                }
                            }
                            if (userTxt.isNotEmpty() && display != "«$userTxt»") {
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Вы: «$userTxt»",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.textSecondary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(10.dp))
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                colors = SurfaceDefaults.colors(containerColor = palette.surface2),
                                border = Border(BorderStroke(1.dp, palette.border.copy(alpha = 0.65f)))
                            ) {
                                Text(
                                    text = display.ifEmpty { fallbackText },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = palette.textPrimary,
                                    maxLines = 4,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 2. Main Assistant Toggles (2 rows of 3)
            item(key = "assistant_toggles") {
                Column(
                    modifier = Modifier.padding(horizontal = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TvSettingSwitchRow(
                            title = "Голосовой ассистент",
                            subtitle = if (state.assistantEnabled) "Отклик по имени активен" else "Отключён",
                            checked = state.assistantEnabled,
                            onToggle = onToggleEnabled,
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onSwitchToHome()
                                        true
                                    } else false
                                }
                        )
                        TvSettingSwitchRow(
                            title = "Микрофон станции",
                            subtitle = if (state.micMuted) "Выключен" else "Активен",
                            checked = !state.micMuted,
                            onToggle = onToggleMic,
                            modifier = Modifier.weight(1f)
                        )
                        TvSettingSwitchRow(
                            title = "Защита от эха",
                            subtitle = if (state.echoGuard) "Игнорировать свой голос" else "Открытый микрофон",
                            checked = state.echoGuard,
                            onToggle = onToggleEchoGuard,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TvSettingSwitchRow(
                            title = "Свободное перебивание",
                            subtitle = if (state.freeBargeIn) "Без слова активации (бета)" else "Только по имени",
                            checked = state.freeBargeIn,
                            onToggle = onToggleFreeBargeIn,
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { ev ->
                                    if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        onSwitchToHome()
                                        true
                                    } else false
                                }
                        )
                        TvSettingSwitchRow(
                            title = "Быстрые команды",
                            subtitle = if (state.assistantQuickCommands) "Пауза, дальше без «$effName»" else "Только после «$effName»",
                            checked = state.assistantQuickCommands,
                            onToggle = onToggleQuickCommands,
                            modifier = Modifier.weight(1f)
                        )
                        TvSettingSwitchRow(
                            title = "Звук отклика",
                            subtitle = if (state.assistantChimeEnabled) "Сигнал при активации" else "Бесшумный старт",
                            checked = state.assistantChimeEnabled,
                            onToggle = onToggleChime,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. Routing Mode & Reply Voice
            item(key = "assistant_routing_and_replies") {
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Text(
                        text = "РЕЖИМ РАБОТЫ АССИСТЕНТА",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if ((state.assistantRouting == "live" || state.assistantRouting == "hybrid") && !state.geminiApiKeySet) {
                            "Локальные команды работают офлайн; API-ключ Gemini или адрес ПК задаются в Веб-пульте (${state.localIp}:8080)."
                        } else {
                            "Определяет, где обрабатываются сложные диалоги (локальные команды ТВ, музыки и таймеров работают сразу на станции)."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(routingModes, key = { _, item -> item.first }) { idx, (id, lbl) ->
                            TvPill(
                                text = lbl,
                                selected = (id == state.assistantRouting),
                                modifier = if (idx == 0) {
                                    Modifier.onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onSwitchToHome()
                                            true
                                        } else false
                                    }
                                } else Modifier,
                                onClick = { onSetRouting(id) }
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "ОЗВУЧКА ЛОКАЛЬНЫХ КОМАНД",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.accent
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                itemsIndexed(localReplyModes, key = { _, item -> item.first }) { idx, (id, lbl) ->
                                    TvPill(
                                        text = lbl,
                                        selected = (id == state.assistantLocalReplyVoice),
                                        modifier = if (idx == 0) {
                                            Modifier.onPreviewKeyEvent { ev ->
                                                if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                    onSwitchToHome()
                                                    true
                                                } else false
                                            }
                                        } else Modifier,
                                        onClick = { onSetLocalReplyVoice(id) }
                                    )
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1.2f)) {
                            Text(
                                text = "ОТВЕТ НА КОМАНДЫ В GEMINI LIVE",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = palette.accent
                            )
                            Spacer(Modifier.height(8.dp))
                            LazyRow(
                                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(liveCmdModes, key = { it.first }) { (id, lbl) ->
                                    TvPill(
                                        text = lbl,
                                        selected = (id == state.assistantLiveCommandReply),
                                        onClick = { onSetLiveCommandReply(id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Name / Wake Word
            item(key = "assistant_name") {
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Text(
                        text = "КЛЮЧЕВОЕ СЛОВО ОТКЛИКА (WAKE WORD)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(presetNames, key = { _, name -> name }) { idx, name ->
                            TvPill(
                                text = name,
                                selected = name == matchedPreset,
                                modifier = if (idx == 0) {
                                    Modifier.onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onSwitchToHome()
                                            true
                                        } else false
                                    }
                                } else Modifier,
                                onClick = { onSetName(name) }
                            )
                        }
                        item {
                            TvPill(
                                text = if (matchedPreset == null) state.assistantName else "Своё имя",
                                selected = (matchedPreset == null),
                                onClick = {
                                    customNameDraft = state.assistantName
                                    editingCustomName = true
                                }
                            )
                        }
                    }

                    if (showWakeRow) {
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "ШТАТНЫЙ СПОТТЕР (ДЛЯ ИМЕНИ «АЛИСА»)",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = palette.accent
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf("alisa" to "Алиса", "yandex" to "Яндекс").forEachIndexed { idx, (id, lbl) ->
                                val phraseRu = if (id == "yandex") "яндекс" else "алиса"
                                val avail = state.assistantWakeAvailablePhrases.contains(phraseRu)
                                TvPill(
                                    text = if (avail) lbl else "$lbl (недоступно)",
                                    selected = avail && (id == state.assistantWakePhrase),
                                    modifier = if (idx == 0) {
                                        Modifier.onPreviewKeyEvent { ev ->
                                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                onSwitchToHome()
                                                true
                                            } else false
                                        }
                                    } else Modifier,
                                    onClick = if (avail) { { onSetWakePhrase(id) } } else null
                                )
                            }
                        }
                    }
                }
            }

            // 5. Gemini Live Voice Picker
            item(key = "assistant_voice") {
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Text(
                        text = "ГОЛОС АССИСТЕНТА (GEMINI LIVE TTS)",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(StationCapabilities.voices, key = { _, item -> item.first }) { idx, (id, lbl) ->
                            TvPill(
                                text = lbl,
                                selected = (id == state.assistantVoice),
                                modifier = if (idx == 0) {
                                    Modifier.onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onSwitchToHome()
                                            true
                                        } else false
                                    }
                                } else Modifier,
                                onClick = { onSetVoice(id) }
                            )
                        }
                    }
                }
            }

            // 6. Personality / Character Picker
            item(key = "assistant_personality") {
                TvCardContainer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    cornerRadius = 18.dp,
                    contentPadding = PaddingValues(18.dp)
                ) {
                    Text(
                        text = "ХАРАКТЕР ОТВЕТОВ",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = palette.accent
                    )
                    Spacer(Modifier.height(8.dp))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(AssistantPersonalities.presets, key = { _, item -> item.first }) { idx, (key, label, fullPrompt) ->
                            TvPill(
                                text = label,
                                selected = (key == curPromptKey),
                                modifier = if (idx == 0) {
                                    Modifier.onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                            onSwitchToHome()
                                            true
                                        } else false
                                    }
                                } else Modifier,
                                onClick = { onSetPrompt(fullPrompt) }
                            )
                        }
                    }
                }
            }
        }

        if (editingCustomName) {
            TvDialogOverlay(onDismiss = { editingCustomName = false }, maxWidth = 620.dp) {
                Text(
                    text = "Своё имя ассистента",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Ключевое слово Wake Word и фразы приветствия автоматически перестроятся.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Spacer(Modifier.height(16.dp))
                TvTextInputField(
                    value = customNameDraft,
                    onValueChange = { customNameDraft = it },
                    placeholder = "Например: Алиса, Джарвис, Ника...",
                    onSubmit = {
                        val clean = customNameDraft.trim()
                        if (clean.isNotEmpty()) onSetName(clean)
                        editingCustomName = false
                    }
                )
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TvActionButton(
                        text = "Отмена",
                        onClick = { editingCustomName = false },
                        tone = TvButtonTone.Secondary
                    )
                    Spacer(Modifier.width(10.dp))
                    TvActionButton(
                        text = "Сохранить",
                        onClick = {
                            val clean = customNameDraft.trim()
                            if (clean.isNotEmpty()) onSetName(clean)
                            editingCustomName = false
                        },
                        tone = TvButtonTone.Primary
                    )
                }
            }
        }
    }
}
