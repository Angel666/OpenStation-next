# Дневник разработки форка `Angel666/OpenStation-next`

Этот файл ведётся как живая шпаргалка по форку: здесь фиксируются ключевые архитектурные решения, внесённые изменения, особенности тестового стенда и правила, чтобы в любой новой сессии можно было сразу восстановить контекст.

---

## 1. Паспорт стенда и репозитория

- **Форк:** `Angel666/OpenStation-next`, ветка `main` (базируется на апстриме `Olegu621/OPENSTATION`, база `v1.6.76` / `OpenStationMax`).
- **Корень репозитория:** `D:\OPENSTATION\OPENSTATION-main` (лаунчер в `D:\OPENSTATION\OPENSTATION-main\launcher`).
- **Тестовое устройство:** Яндекс Станция Макс (`yandexstation_2`), ADB по сети `192.168.1.134:5555`.
- **Ключевые пути на устройстве:**
  - Демон: `/data/local/openstation/openstationd`
  - Конфиг: `/data/local/openstation/openstation.json`
  - Логи: `/data/local/openstation/openstationd.log` (и транскрипты)
  - Лаунчер: `com.openstation.launcher` (`/data/app/...` или `firmware/OpenStationLauncher.apk`)
- **Артефакты в `firmware/`:**
  - `firmware/openstationd` (ARM64 `aarch64-linux-android28`, stripped перед коммитом/деплоем)
  - `firmware/OpenStationLauncher.apk`
  - `firmware/manifest.json`
- **Сборка:**
  - `daemon`: CMake + Android NDK (`r27c` / `aarch64`), хост-тесты собираются отдельным CMake build-деревом и прогоняются на хосте/устройстве.
  - `launcher`: Gradle (`./gradlew testDebugUnitTest`, `./gradlew assembleRelease` / `assembleDebug`).

---

## 2. Хронология изменений форка

### Ранее выполненные коммиты (из истории `main`)
- `9208b0f` — Компактные квадратные карточки ТВ-каналов в лаунчере и пересборка firmware.
- `bfe0f8b` / `12a0008` — Перевод Яндекс Музыки на Media3 ExoPlayer, увеличение запаса DSP headroom, буферизация стриминг-прокси, повышение приоритета потоков audio HAL.
- `b6ee8bc` — Устранение обрезания начала команды после срабатывания wake-word.
- `9b8699e` — Выбор голоса локальных ответов (`local_reply_voice`: `screen` / `clips` / `tts`) и короткий звуковой сигнал ошибки при нераспознанной команде.
- `aa8a5ca` — Защита `openstation.json` от перезаписи при ошибках чтения/парсинга или нехватке прав (`save_blocked()`).
- `96ed183` — Политика голосового подтверждения команд Gemini (`live` и `hybrid`).
- `8de792b` — Фоновое обновление погоды, выбор провайдера (`auto` / `open_meteo`) и синхронизация с ТВ-лаунчером.
- `320b687` — Улучшенный непрерывный захват фразы после wake-word в режимах `hybrid` и `live` (pre-roll буфер, обрезка склеенного wake-префикса в `local_commands.hpp`).
- `d146619` — Плагин оповещений (`alerts_plugin`): ограничение повторов и режим только кольца LED между оповещениями для не-погодного города.
- `946cccc` — Усиление порогов Sherpa KWS, валидация таймингов токенов, ползунок порога в Web UI и циклическое/ограниченное по размеру логирование распознанной речи и ответов.
- `1d0348a` — **Селективная остановка видео при выключении ТВ (`tv_video_stop_policy.hpp`)**: при команде *«Алиса, выключи телевизор»* (`tv_hdmi_cec(action="standby")` и `POST /api/remote/cec`) выключается ТВ и принудительно останавливается только активный видеоконтент (YouTube/SmartTube, онлайн-кинотеатры, браузеры, IPTV и т.д.), а музыка и аудиоплееры (`OpenStationMusic`, `OpenStationRadio`, Spotify, Bluetooth A2DP и др.) продолжают играть.

### Текущая сессия (`2026-12-20`)
1. **Единый селективный стоп видео для `QuickCommand::VideoStop` (`daemon/src/main.cpp`):**
   - Быстрая команда *«останови видео»* (`QuickCommand::VideoStop`) переведена с глобального `uinput.send_android_action("stop")` (который мог попадать в `OpenStationMusic`) на `stop_active_video_playback_only()`.
2. **Локальные голосовые команды управления ТВ и быстрый отклик (`local_commands.hpp`, `live_turn_policy.hpp`, `offline_asr.hpp/cpp`, `assistant_manager.cpp`, `station_helpers.cpp`, `main.cpp`):**
   - Добавлены `Kind::TvOn` и `Kind::TvOff` в `local_voice::parse` (*«включи/выключи/отключи/вруби/выруби телевизор | тв | телек | телик | экран телевизора»*, с защитой от обрыва окончания `"телевизо"`).
   - Команды намеренно добавлены именно в `local_commands.hpp` (работают с wake-word, кнопкой пульта и в режимах `hybrid` / `offline` / `pc` / `cloud`), а **не** в безактивационный `quick_commands.hpp`, чтобы исключить ложное выключение ТВ из речи в фильмах.
   - Устранена 5–24 сек задержка локального захвата речи (`capture_local`):
     - Введена политика раннего завершения `decide_local_capture_end` (`live_turn_policy.hpp`) и `is_terminal_local_intent` (`local_commands.hpp`): однозначные завершённые команды (`TvOn`, `TvOff`, `Time`, `Remaining`, `CancelTimer`, беспараметрические `Media`) завершаются через 380 мс стабильного ASR-текста без 0.8s нулевого tail (`finish(skip_tail=true)`), даже если звук работающего ТВ держит RMS выше порога тишины.
     - Добавлен `text_stable` (1100 мс) для обычных фраз при шуме ТВ, снижен `no_speech` (3200 мс) и потолок `max_duration` (9500 мс), добавлено логирование `LocalASR timing: open=... loop=... finish=... end=...`.
     - В `OfflineAsr` добавлен `PriorityGuard`: фоновый `quick_command_worker_` немедленно уступает `mutex_` при запуске wake-сессии.
     - Устранено голодание планировщика CFS в `capture_local` (`assistant_manager.cpp`) и синхронизирована многопоточность ASR:
       - `OfflineAsr` переведён на `num_threads = 1` (вместо 2), чтобы вся нагрузка декодера шла в одном потоке без лишнего пробуждения пула ORT и футекс-ожидания;
       - в `capture_local` добавлен RAII `ScopedThreadNice(-15)` (выше лаунчера/кодеков `-10`, ниже audio HAL `-19` и `surfaceflinger` `-20`), что сократило время декодирования чанка `accept()` на живом устройстве во время видео/трансляции экрана с **5.6–7.6 с** до **~360–370 мс** (`finish()` с **2.9–6.3 с** до **~400 мс**), убрало переполнения `tx_pcm_` и потерю фразы после wake-word (`raw='алиса', cmd=''`);
       - исправлен учёт времени немедленного wake-chime (`initial_chime_ms`), окно подавления эха chime расширено с `220` до `650 мс`, а в `decide_local_capture_end` при `!saw_command` минимальный порог `VadSilence` повышен до `1800 мс`, чтобы эхо приветственного сигнала (~565 мс через AAudio) не обрывало прослушивание до начала команды.
     - `exec_hdmi_cec_action` защищён внутренним мьютексом и при `Kind::TvOn`/`Kind::TvOff` запускается в фоне (без ~1.7 с блокировки ответа и `stop_active_video_playback_only()`).
   - Обновлены тесты в `daemon/tests/local_commands_test.cpp` и `daemon/tests/live_turn_policy_test.cpp`.
3. **Полноценные цветовые поверхности для всех 6 тем ТВ (`launcher/.../ui/theme/OpenStationTvTheme.kt`):**
   - В `paletteForTheme(themeId)` для каждой темы (`obsidian_gold`, `abyssal_cyan`, `nebula_violet`, `liquid_mercury`, `solar_amber`, `deep_emerald`) заданы собственные согласованные `background`, `surface1..3`, `border`, `focusBorder`, `accent`, `secondaryAccent`, `textSecondary`, `textMuted` вместо общих сланцевых поверхностей.
   - Убран вызов `android.graphics.Color.parseColor` в пользу явных Compose `Color` с проверенным контрастом (включая `solar_amber`, где раньше был тёмно-кирпичный акцент со слабым контрастом).
   - Добавлен unit-тест `launcher/app/src/test/java/com/openstation/launcher/ui/theme/OpenStationTvThemeTest.kt`.
4. **Реструктуризация UI лаунчера: экран `Настройки` с табами, экран `Ассистент`, чистая `Главная` (`launcher/.../ui/home/*`, `MainActivity.kt`):**
   - Вкладка `Станция` (`page == 2`) переименована в **`Ассистент`** (`HomePageOrder.kt`) и переведена напрямую на `AssistantSettingsScreen` (с живой сферой, тумблерами ассистента/микрофона/эха/перебивания/быстрых команд/звука отклика, выбором режима работы, озвучки локальных ответов, ответа в Gemini Live, Wake Word, голоса и характера).
   - Все прочие настройки вынесены в новый экран **`Настройки`** (`SettingsScreen.kt`, `HomeSubScreen.SETTINGS`), доступный по кнопке в правом верхнем углу `HomeTopBar` и разделённый на 5 вкладок (`SettingsTab`): **Станция**, **Оформление**, **Звук и свет**, **Пульт и ТВ**, **Плагины**; устаревший `HomeStationScreen.kt` удалён.
   - На **`Главная`** (`HomeAliceScreen.kt`) убраны кнопки *«Заставка»* и *«Вид»* справа от часов и сняты фоновые подложки с часов, даты и погоды (текст и иконка отображаются прямо поверх обоев с мягкой тенью, а погода подсвечивается только при D-pad фокусе).
   - Аудит и правки расположения/размеров: в `TvCardContainer` добавлен параметр `focusedScale` (для широких карточек снижен до `1.02f` во избежание обрезания белой рамки фокуса по бокам), увеличены вертикальные `contentPadding` у `LazyRow`/`LazyVerticalGrid`, расширены `KeyboardImeModal`/`OtaUpdateModal` до `780.dp`, а в `AllAppsScreen` добавлена защита `clickArmed` от проваливания `KeyUp` с Главной в плитку Маркета.
   - Доработки после проверки на ТВ:
     - На **`Главная`** убран дублирующий виджет погоды (погода остаётся только справа от часов; в `SettingsScreen` / `HomeOverlaysAndModals` удалён переключатель дублирующей погоды), а на месте строки под часами оставлена полоса `home_news_ticker_placeholder` под будущую бегущую строку RSS-новостей.
     - Исправлена D-pad навигация на **`Главная`**: на каждой полке (`LazyRow` каналов и `Избранные APK`) добавлены `.focusRestorer(firstCardFocus)` и явный переход вниз с Погоды и кнопок заголовка полки (`Каналы` / `Открыть` / `Все приложения`) на первую плитку строки (`idx == 0`) вместо попадания в середину ряда.
     - В **`Настройки → Станция`** (`SettingsScreen.kt`) удалена дублирующая плитка `Веб-пульт (QR)` из блока *«Система и обслуживание»* (QR-код оставлен в карточке сведений о станции справа, нижний ряд выровнен в 3 колонки).
   - Обновлён `HomePageOrderTest.kt` (`89 passed` в `:app:testDebugUnitTest`).
5. **Перевод интернет-радио на Media3 ExoPlayer (`RadioPlayer.kt`, `RadioStreamProxy.kt`, `app/build.gradle.kts`, `RadioStreamProxyTest.kt`):**
   - `RadioPlayer.kt` полностью переведён с legacy `MediaPlayer` и однопоточного `AdtsAacStreamPlayer` на `androidx.media3:media3-exoplayer:1.8.0` + `media3-exoplayer-hls:1.8.0` по архитектуре `YandexMusicPlayer`:
     - выделенный `HandlerThread("RadioExoPlayer")` + `exoHandler`;
     - `DefaultAudioTrackBufferSizeProvider` (`minPcmBufferDurationUs = 750_000`, `maxPcmBufferDurationUs = 1_500_000`) и `DefaultLoadControl` (`minBufferMs = 15_000`, `maxBufferMs = 50_000`, `bufferForPlaybackMs = 1_500`, `bufferForPlaybackAfterRebufferMs = 3_000`, `backBuffer = 0`);
     - `WifiManager.WifiLock` (`WIFI_MODE_FULL_HIGH_PERF`) + `setWakeMode(C.WAKE_MODE_NETWORK)` + `DefaultLoadErrorHandlingPolicy(4)`.
   - `RadioStreamProxy.kt` теперь пропускает через loopback-прокси (`127.0.0.1`) не только MP3/OGG, но и потоки `AAC`/`AAC+`, вырезая блоки ICY-метаданных (`windows-1251` / `UTF-8`) и выставляя точный fallback `Content-Type` (`audio/aacp` / `audio/mpeg`), а HLS `.m3u8` воспроизводится напрямую через `HlsMediaSource`.
   - `AdtsAacStreamPlayer.kt` сохранён для обратной совместимости статических парсеров и unit-тестов (`90 passed` в `:app:testDebugUnitTest`). Проверено на реальном устройстве (`ru_record` AAC+ и `ru_rusradio` MP3 при переходах по экранам и активной заставке — без заиканий и Audio underrun).
6. **Подключаемый плагин «RSS Новости» (`rss_logic.hpp`, `rss_plugin.hpp/.cpp`, `web_ui/plugins.js`, `HomeRssPolicy.kt`, `HomeAliceScreen.kt`, `SettingsScreen.kt`):**
   - **Демон (`openstationd`):** добавлен встроенный нативный плагин `RssPlugin` (`id = "rss"`, Host API v3, по умолчанию включён) с парсером RSS 2.0 & Atom (`rss_logic.hpp`: CDATA, HTML-теги/двойные сущности, `windows-1251` → UTF-8, RFC 2822 / ISO 8601), 6 предустановленными источниками (`Lenta.ru`, `РИА Новости`, `Хабр` вкл.; `ТАСС`, `Коммерсантъ`, `3DNews` выкл.), фоновым воркером, KV-кешем `feed_cache`, маршрутом `GET /api/plugins/rss/feed`, действиями (`refresh`, `add_source`, `toggle_source`, `remove_source`, `reset_sources`), инструментом ассистента `get_rss_news` и UDP-событием `rss_updated`. Добавлен тест `daemon/tests/rss_logic_test.cpp` (проверен на устройстве).
   - **Веб-пульт (`daemon/web_ui/`):** добавлена иконка `sprites/rss.svg` и карточка `buildRssCard(pl)` в `plugins.js` + стили в `style.css` (переключатель плагина, список источников с вкл/выкл, статусами и удалением, форма добавления своего RSS URL, сброс к стандартным, интервал обновления, лимиты, скорость строки `slow`/`normal`/`fast`, отображение источника, предпросмотр заголовков).
   - **ТВ-лаунчер (`launcher`):**
     - в **Настройки → Плагины** (`SettingsScreen.kt`) отображается плитка `RSS Новости` (OK — быстрое вкл/выкл, удержание OK — действия и подсказка адреса веб-пульта);
     - на **Главная** (`HomeAliceScreen.kt`) вместо заглушки подключена реальная бегущая строка (`Modifier.basicMarquee(...)`, скрывается при отключении плагина, нажатие OK открывает `RssReaderModal` со списком новостей, а выбор новости открывает полнотекстовое окно `RssArticleModal` с D-pad прокруткой);
     - в демоне расширен разбор описаний до `4096` байт с сохранением абзацев (`clean_xml_paragraphs`, приоритет `yandex:full-text` / `content:encoded` / `description`) и добавлен маршрут `GET /api/plugins/rss/article?url=...` с извлечением текста статьи из HTML (`extract_html_article_text`: `<article>`, `<p>`, `div.article__text`, JSON-LD `articleBody`, `og:description`) и проверкой URL по текущей ленте (кеш до 40 статей);
     - в `StationAudioService.kt` и `MainActivity.kt` подключена синхронизация через `rss_updated` (UDP 8086) и `/api/plugins/rss/feed`, обновлены `rss_logic_test.cpp` и `HomeRssPolicyTest.kt` (`93 passed` в `:app:testDebugUnitTest`).
7. **Споттер OpenWakeWord (ONNX) и офлайн-ASR `zipformer-ru` (`f2ef424`, `daemon/src/assistant/*`, `assets/alice/models/*`, `scripts/*`):**
   - **Споттер (`open_wake_word.hpp/.cpp`, `open_wake_word_policy.hpp`, `wake_word.hpp/.cpp`):** для активационного слова *«Алиса»* интегрирован конвейер OpenWakeWord на ONNX Runtime (`melspectrogram.onnx` → `embedding_model.onnx` → `alisa.onnx` в `assets/alice/models/openwakeword/` через C API `daemon/third_party/onnxruntime/onnxruntime_c_api.h`); порог адаптируется по `effective_oww_threshold` (учёт `mic_sensitivity` и `+0.08` в `strict_mode` при воспроизведении/TTS) с проверкой устойчивости `OwwTriggerGate` (2 кадра или высокий спайк) и автоматическим откатом на Sherpa KWS при отсутствии/ошибке модели или выборе фразы *«Яндекс»*.
   - **Офлайн-распознавание (`offline_asr.hpp/.cpp`, `assets/alice/models/zipformer-ru/*`):** добавлена поддержка не-стримингового трансдьюсера `sherpa-onnx-zipformer-ru-int8-2025-04-20` (`encoder.int8.onnx`, `decoder.onnx`, `joiner.int8.onnx`, `tokens.txt`, приоритетный автопоиск модели с fallback на `ru-vosk-small`).
   - **Политика захвата речи и диктовки (`assistant_manager.cpp`, `dictation_manager.cpp`, `live_turn_policy.hpp`, `local_commands.hpp`):** добавлена ветка `offline_mode` в `decide_local_capture_end` (завершение по VAD-тишине 600 мс после ≥ 750 мс и ранний `quiet_wake_cmd`), в `DictationManager` — корректный прогресс по `last_voice_ms_` для не-стримингового ASR, в `route_turn` — обрезка wake-префикса и при `Manual`-триггере, в `is_terminal_local_intent` добавлен `QuickCommand::Stop`, а в `get_status_json` передаётся реальный `wakeWord.engine` (`openwakeword` / `kws` / `stock`).
   - **Сборка, тесты и деплой (`CMakeLists.txt`, `open_wake_word_test.cpp`, `live_turn_policy_test.cpp`, `local_commands_test.cpp`, `deploy.ps1`, `build_service_images.ps1`):** добавлен `open_wake_word_test`, обновлены тесты политик и локальных команд (все 6 тест-бинарей прогнаны на `192.168.1.134:5555`), а в `deploy.ps1` / `build_service_images.ps1` добавлена раскатка моделей `openwakeword` и `zipformer-ru` (проверено на живом демоне `openstationd`: `VmRSS ~174.6 MB`).
   - **Зафиксированная модель Gemini Live:** осознанно оставлена `gemini-3.8-live` (проверены отличия `gemini-4-live` и `gemini-live-1` по TTFA, `inputAudioTranscription`, `thinkingLevel`/`NON_BLOCKING` и биллингу Google AI Pro).
8. **Собственный многомикрофонный DSP-тракт на базе `alsa_16ch` и панель настройки в Web UI (`alsa_dsp.hpp`, `aec_filter.hpp`, `audio_engine.cpp`, `config.hpp/.cpp`, `web_ui/*`, `alsa_dsp_test.cpp`):**
   - **DSP-пайплайн (`AlsaDspPipeline` в `alsa_dsp.hpp`):**
     - `PolyphaseDecimator3`: 36-отводный Blackman-sinc FIR-дециматор `48 → 16 кГц` с AArch64 NEON FMA по 7 микрофонам + loopback reference (подавление алиасинга ~77.5 дБ);
     - `DspHighPass`: настраиваемый 2-каскадный ВЧ-фильтр (`0` / `75` / `95` / `130` Гц) до AEC-гейта, защищающий от ложного включения AEC на низкочастотном фоне loopback;
     - 7-канальный NEON NLMS AEC (`aec_filter.hpp` с параметром `aes_strength`) перед формированием луча, плюс передача `effective_vqe_input = true` в `AssistantManager` для работы перебивания (barge-in) в режиме `alsa_16ch`;
     - `MultiMicBeamformer`: режимы `adaptive` (TDOA Delay-and-Sum `[-4..+4]` сэмпла @ `0.5` сэмпла + взвешивание по дисперсии шума и подавление неисправных каналов), `omni` и `single`;
     - `SpectralNs16k`: 256-точечный Root-Hann WOLA STFT шумодав Винера (`g_min = 0.08^depth`, симметричное отслеживание шумовой PSD, задержка 256 сэмплов) + `VoiceClarityShelf` (~1.7 кГц) + дальний AGC с мягким лимитером.
   - **Конфигурация, телеметрия и Web UI:** в `AudioConfig` добавлены `dspBeamMode`, `dspHpfHz`, `dspNsLevel`, `dspAecStrength`, `dspAgcEnable`, `dspAgcTarget`, `dspVoiceClarity`; в `/api/status` экспортируется `audio.engine.dsp` (ERLE, SNR, TDOA lag, NS gain, refRms, activeMics); в Web UI добавлена секция `Инженерный DSP 16ch` с живыми индикаторами `M0..M6 + LB`, ползунками без разрыва захвата и прослушиванием 5с WAV (`/api/audio/wav?sec=5`).
   - **Проверки:** добавлен `alsa_dsp_test` (пройдены все 5 ARM64 тестов на `192.168.1.134:5555`, а также 16/16 Web UI тестов `web_controls_test.js` и живая работа `alsa_16ch_48k` на станции с `openwakeword` + `zipformer-ru`).
9. **Автоматическое управление звуком при диалоге с ассистентом (`main.cpp`, `StationAudioService.kt`, `audio_engine.cpp`):**
   - **Громкость ассистента = системная громкость:** громкость речи ассистента управляется через аппаратный усилитель SY6045S (`curve_base_speaker_reg(pct)`) и точно соответствует текущей громкости Станции (при 15% ассистент отвечает на 15%, при 30% — на 30%).
   - **Приглушение ТВ/видео-вещания:** при вызове ассистента внешнее видео/ТВ-вещание (SmartTube, YouTube, IPTV, ТВ-каналы, Chrome) получает `KEYCODE_MEDIA_PAUSE`, временно отключающий звук и видео телепередачи на время ответа. По завершении ответа ассистента (`Idle`) отправляется `KEYCODE_MEDIA_PLAY`, восстанавливающий трансляцию.
   - **Внутренние плееры (`YandexMusicPlayer`, `RadioPlayer`):** приглушаются напрямую через программный гейн ExoPlayer (`player.volume = 0.16f`) на 84%.
   - **Проверки:** проверено и протестировано на живом устройстве `192.168.1.134:5555`.
10. **Устранение ложных срабатываний активационного слова «Алиса» и молчаливое игнорирование падежей (`open_wake_word_policy.hpp`, `assistant_manager.cpp`, `local_commands.hpp`):**
    - В `OwwTriggerGate` полностью заблокированы одиночные 1-кадровые (80 мс) акустические всплески (`score >= spike_thr`), вызывавшие самопроизвольные срабатывания от фоновой бытовой речи.
    - Введено требование непрерывного звучания ключевого слова не менее **3 кадров подряд (240 мс)** в покое и **4 кадров (320 мс)** при активном фоне/ТВ. Эффективный рабочий порог вероятности `effective_oww_threshold` поднят с `0.46` до диапазона **`0.58..0.72`**.
    - **Отложенный чим и молчаливая фильтрация падежей:** для wake-сессий воспроизведение сигнала отклика (`pending_wake_chime`) отложено до первых кадров текстовой ASR-транскрипции. Если первыми словами распознаются падежи *«алисе»*, *«алису»*, *«алисы»*, *«алисой»*, чим-сигнал отменяется и сессия мгновенно сбрасывается без звука, подсветки LED и реакций. Отклик происходит строго на именительный падеж «Алиса».
    - Проверено и подтверждено на устройстве `192.168.1.134:5555`.
11. **Устранение 23-секундной «глухоты» микрофонов после ответов в режиме «Свой DSP 16ch» (`audio_engine.cpp`, `audio_recovery_policy.hpp`):**
    - В `run_alsa_capture_session` добавлено инлайн-восстановление кольцевого буфера (`SNDRV_PCM_IOCTL_PREPARE` + `SNDRV_PCM_IOCTL_START`) для ошибок ядра `EIO` (`Input/output error`), `EPIPE` и `EBUSY`.
    - Устранено закрытие файла устройства `/dev/snd/pcmC0D1c` при кратковременных сбоях DMA шины TDM Amlogic во время проигрывания откликов ассистента. Вся перенастройка происходит за 1 миллисекунду без задержек и отвалов споттера.
    - Проверено и подтверждено на живом устройстве `192.168.1.134:5555`.
12. **Исправление самопроизвольного запуска Яндекс Музыки при голосовых командах («Алиса, громче») (`StationAudioService.kt`):**
    - **Причина проблемы:** Ранее при активации ассистента (`duck = true`) сервис проверял `audioManager.isMusicActive`. На Яндекс Станции `isMusicActive` был всегда равен `true` из-за работающего звукового тракта демона/чима `openstationd`. Из-за этого сервис считал, что играет сторонний медиаплеер, устанавливал `pausedExternalMediaForDuck = true` и посылал `KEYCODE_MEDIA_PAUSE`, а по окончании фразы («громче», `duck = false`) отправлял глобальный `KEYCODE_MEDIA_PLAY`, который подхватывался системным обработчиком медиа-кнопок и запускал Яндекс Музыку.
    - **Решение:** `handleMusicDuck` переведён на стандартный Android API фокуса `audioManager.requestAudioFocus(AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)`. Системный AudioFlinger теперь автоматически приглушает фоновый звук сторонних приложений при речи/активации ассистента и восстанавливает его без отправки фальшивых нажатий клавиш `KEYCODE_MEDIA_PLAY`, что полностью устранило самопроизвольный запуск Яндекс Музыки. Сборка протестирована и установлена на устройство `192.168.1.134:5555`.
13. **Озвучивание произвольных фраз умного дома через Gemini Live (`main.cpp`, `assistant_manager.cpp`):**
    - **Причина проблемы:** В `route_turn` находилось лишнее условие-исключение `style != SessionStyle::Home`, которое блокировало отправку текста голосовых уведомлений автоматизаций (`op == "say"`) в Gemini Live и сбрасывало их в локальный офлайн-режим. Так как в прошивке Станции нет родного офлайн-синтезатора речи Android (`TextToSpeech`), произвольные фразы не могли озвучиваться и выводились только на LED-экранчик.
    - **Решение:** Снято ограничение `style != SessionStyle::Home` в `assistant_manager.cpp`, а в `home_step` (`main.cpp`) добавлено явное ветвление: если Gemini Live включён и активен (`hybrid` / `live`), фраза передаётся в `announce_text` и произносится голосом Gemini с дублированием на LED-экранчике; если Gemini отключён или недоступен — фраза выводится только на LED-экранчик без ошибок. Протестировано и обновлено на `192.168.1.134:5555`.
14. **Уточнение инструкций умного дома для предотвращения ложного создания таймеров («поставь чайник») (`assistant_manager.cpp`, `config.cpp`, `smart_home.cpp`):**
    - **Причина проблемы:** В системном промпте ассистента фразы вида «поставь чайник» из-за глагола «поставь» интерпретировались Gemini как установка 5-минутного таймера (`manage_timer`) вместо включения прибора в Home Assistant (`switch.kettle_pwk_1725cgld_power`).
    - **Решение:** В системный промпт добавлена явная инструкция: команды управления техникой («поставь/включи чайник», «включи свет») всегда направлять в Умный Дом (`ha_call_service` / `zigbee_control`), а `manage_timer` использовать только при явном слове «таймер». Также в `config.cpp` и `smart_home.cpp` установлены права создания файлов `0666`, исключающие ошибки чтения конфигураций при перезапусках. Проверено на `192.168.1.134:5555`.
15. **Двухуровневая защита от вмешательства ассистента в посторонние разговоры (`assistant_manager.cpp`):**
    - **Причина проблемы:** При ложных срабатываниях споттера от ТВ/комнатного шума или при разговоре людей между собой Станция либо выдавала «Не расслышала команду», либо отправляла обрывки чужих фраз в Gemini, и нейросеть влезала в беседу.
    - **Решение:** Добавлен локальный фильтр `is_noise_or_filler`: если после вызова «Алиса» не последовало команды или произнесены только слова-паразиты/междометия (*«ну»*, *«да»*, *«так»*, *«эээ»*, *«хм»*, *«в общем»*), сессия мгновенно и молча сбрасывается без звуков, оверлеев и обращений к ИИ. В системный промпт Gemini заложена строгая инструкция молчать и завершать ход при распознавании случайной фоновой речи людей между собой или звука ТВ. Проверено на `192.168.1.134:5555`.
16. **Относительная громкость речи ассистента (+10%) и мягкое приглушение фонового контента (`main.cpp`, `YandexMusicPlayer.kt`, `RadioPlayer.kt`):**
    - **Причина проблемы:** Ранее при ответе ассистента фоновая музыка приглушалась до 16%, а ассистент отвечал на 100% от системного уровня, создаваярезкий 6-кратный скачок громкости голоса относительно затихшей музыки.
    - **Решение:** В `acb.set_visual_state` (`main.cpp`) в состоянии `Speaking`/`Listening` уровень усиления ассистента динамически устанавливается на $V_{\text{speech}} = \text{clamp}(V_{\text{content}} + 10\%, \ 5\%, \ 100\%)$ с полным возвратом к уровню контента в `Idle`. А коэффициент приглушения фоновой музыки в `YandexMusicPlayer.kt` и `RadioPlayer.kt` смягчён с `0.16f` до `0.45f` (приглушение до 45%), благодаря чему музыка плавно уходит на задний план без «паузы» и без резких скачков. Проверено на `192.168.1.134:5555`.
17. **Гарантированная селективная остановка медиа и фонового видео при командах «стоп» / «остановись» / «хватит» (`main.cpp`, `assistant_manager.cpp`, `assistant_intents.hpp`, `quick_commands.hpp`, `live_turn_policy.hpp`):**
    - **Причина проблемы:** Ранее при отдаваемой команде «стоп» если в лаунчере статус Яндекс Музыки был на паузе, демон отправлял остановку только в плеер Яндекса и завершал выполнение, не задевая активные видеоплееры в фоне (SmartTube, YouTube, VK Видео, Кинопоиск, IPTV, Lampa, браузеры). При диалоге с Gemini или вызове `stop_assistant` сессия ассистента закрывалась, а фоновое видео продолжить играть.
    - **Решение:** Добавлена сквозная функция `perform_full_playback_stop()`, останавливающая радио, Яндекс Музыку, фоновое видео (`stop_active_video_playback_only()`) и посылающая системные клавиши `pause` / `stop`. Детектор `is_assistant_stop_request` расширен фразами *«стоп»*, *«остановись»*, *«хватит»*, *«замолчи»*, *«останови воспроизведение»*, а при любом запросе остановки во время хода вызывается `stop_assistant()`. Проверено на `192.168.1.134:5555`.
18. **Селектор моделей локального ASR в Web UI и оптимизация движков (`offline_asr.hpp/.cpp`, `config.hpp/.cpp`, `assistant_manager.cpp`, `web_ui/*`):**
    - **Архитектура:** В `OfflineAsr` добавлена поддержка динамического переключения локального ASR без перезапуска демона (`reinitialize`). Проведено исследование модели SenseVoice Small INT8 (Alibaba): выяснено, что исходная модель обучена только на 5 языках (`zh`, `en`, `ja`, `ko`, `yue`) и не имеет поддержки русского языка, поэтому её поддержка и пункты из UI удалены для предотвращения ложного распознавания русской речи японскими символами.
    - **Модели:** В качестве основного локального трансдьюсера русской речи утверждена модель `Zipformer-RU v2` (`zipformer-ru`), с автопереключением на `ru-vosk-small` при её отсутствии.
    - **Веб-интерфейс:** В Web UI обновлено меню выбора локальной модели ASR (`asrModel`: `auto` — Zipformer-RU v2 $\to$ Vosk; `zipformer`, `vosk`). Проверено на `192.168.1.134:5555`.
19. **Устранение C++ дедлока при инициализации `OfflineAsr` и восстановление работы Web UI/API (`offline_asr.hpp/.cpp`):**
    - **Причина проблемы:** Ранее `OfflineAsr::reinitialize` захватывал `std::lock_guard<std::mutex> lock(mutex_)` и затем напрямую вызывал `initialize`, который повторно запрашивал тот же нерекурсивный `mutex_`. Это вызвало дедлок главного потока в `apply_hw_config` при старте демона, не давая подняться `HttpServer` на порту 8080.
    - **Решение:** Выделен метод `initialize_unlocked`, вызываемый без повторного захвата мьютекса. Демон `openstationd` пересобран и развёрнут на устройстве, REST API (`:8080/api/status`) и веб-панель полностью восстановлены. Проверено на `192.168.1.134:5555`.
20. **Двойная верификация ASR для отсечения ложных срабатываний на фоновый разговор (`local_commands.hpp`, `assistant_manager.cpp`):**
    - **Причина проблемы:** При случайном акустическом триггере споттера OpenWakeWord на созвучные слова в разговоре людей в комнате (например, *«а как»*, *«а если»*, *«салют»*) сессия открывалась, ASR расшифровывал всю длинную чужую бытовую фразу без обращения «Алиса», и демон отправлял чужой разговор в Gemini.
    - **Решение:** Реализована функция `has_wake_prefix` в `local_commands.hpp`. В `AssistantManager::route_turn` для всех сессий с типом вызова `TriggerSource::WakeWord` добавлена фильтрация: если расшифрованный ASR-текст НЕ содержит имя ассистента (*«Алиса»* / *«Яндекс»*) или префиксные формы в начале фразы, поворот мгновенно завершается с логом `Ignored wake turn without wake phrase confirmation in ASR`. Вся фоновая речь отсекается молча без лишних срабатываний Gemini. Проверено на `192.168.1.134:5555`.
21. **Инструменты истории, статистики, шаблонов и ивентов Home Assistant (`ha_client.hpp`, `assistant_manager.cpp`, `main.cpp`):**
    - **Функционал:** В клиент Home Assistant добавлены инструменты для работы с историей, статистикой и шаблонами:
      - `ha_get_history`: запрашивает историю состояний любого датчика за интервал (`today`, `yesterday`, `24h_ago`, `7d_ago`, `30d_ago` или ISO) с расчётом `min`, `max`, `avg`, `firstState`, `lastState` и `change` (дельты);
      - `ha_get_statistics`: агрегирует показания потребления электроэнергии, солнечной генерации, воды, газа и климата за периоды (`day`, `week`, `month`);
      - `ha_render_template`: выполняет любые Jinja2-шаблоны Home Assistant (`POST /api/template`);
      - `ha_fire_event`: генерирует кастомные события в шине Home Assistant (`POST /api/events/<event_type>`).
    - **Интеграция:** Все инструменты зарегистрированы в промптах и функциях Gemini Live. Проверено на подключённом Home Assistant (`192.168.1.128`) и Станции `192.168.1.134:5555`.

---

## 3. Важные правила и особенности архитектуры

### Правила сборки, деплоя и перезагрузки прошивки (для агентов):
- **Сборка и подготовка бинарника `openstationd`:**
  - После компиляции (`cmake --build daemon/build`) бинарник **обязан** быть обработан через `llvm-strip` или `aarch64-linux-android-strip` перед копированием в `firmware/openstationd` (для оптимизации размера и удаления отладочных символов).
  - Бинарникам `firmware/openstationd` и `/data/local/openstation/openstationd` выставляются права `0755` (`chmod 755`).
  - Все файлы конфигураций (`config.json`, `home_rules.json`, `home_history.json`) выставляются с правами `0666` (`chmod 666`), чтобы любые процессы (включая ADB shell и UI) могли их прочитать/записать без ошибок `Permission Denied` и блокировок `save_blocked_` / `load_error_`.
- **SSH-доступ от Root (порт 2222):**
  - Для root-доступа по SSH на порту 2222 используется рабочий SSH-ключ: `C:\Users\angel\.ssh\openstation_id_kit` (`ssh -o StrictHostKeyChecking=no -i C:\Users\angel\.ssh\openstation_id_kit -p 2222 root@192.168.1.134` или через `127.0.0.1` при `adb forward tcp:2222 tcp:2222`).
- **Правильный запуск и перезагрузка `openstationd` от Root (UID 0):**
  - **НИКОГДА** не оставлять `openstationd` работающим в фоне от пользователя `shell` (UID 2000)! Ручной запуск из ADB shell (`openstationd &`) запускает процесс от пользователя `shell`, у которого нет прав доступа к звуковым устройствам ALSA (`/dev/snd/*`), блочным устройствам `misc` и системным файлам.
  - **Быстрый перезапуск без перезагрузки Станции:** Отправить запрос `POST http://127.0.0.1:8080/api/system/restart_daemon` или завершить процесс через `killall openstationd`. Фоновый системный сторож `osd-watchdog.sh` (`/vendor/bin/rc_local.sh`), работающий от **root**, автоматически подхватит и перезапустит `openstationd` с полными root-правами через 20 секунд.
  - **Полный системный ребут:** Выполнить `adb reboot` (или `POST /api/system/reboot`). При старте Android инициализирующий скрипт `rc_local.sh` автоматически поднимет `openstationd` от **root** со всеми правами, доступом к ALSA и сторожем ADB.
- **Обновление лаунчера (`OpenStationLauncher.apk`):**
  - Сборка: `./gradlew assembleRelease` (`app/build/outputs/apk/release/app-release.apk`).
  - Копировать в `firmware/OpenStationLauncher.apk` и ставить через `adb install -r firmware/OpenStationLauncher.apk`.
  - Если после сброса/обновления на ТВ случайно запустился Мастер настроек, зафиксировать завершение через `POST /api/setup/complete` и вернуть Главный экран по UDP `{"cmd":"go_home"}` (порт 8086).
- **Правило подтверждений от пользователя:**
  - Перед внесением записей в дневник разработки, коммитом и пушем **ОБЯЗАТЕЛЬНО запрашивать явное подтверждение у пользователя** (пока пользователь не напишет «готов» / «делай коммит»).

### Особенности функционала:
- **Музыка vs Видео при выключении ТВ:** любые действия по остановке видео должны идти через `build_video_stop_plan(...)` (`tv_video_stop_policy.hpp`) и `stop_active_video_playback_only()` в `main.cpp`, чтобы не убивать `OpenStationMusic`, `OpenStationRadio`, Spotify и BT A2DP.
- **Фоновые/быстрые команды vs Wake-команды:** не добавлять опасные команды (`выключи телевизор`, питание) в `kQuickPhrases` (`quick_commands.hpp`), чтобы они не срабатывали без wake-word от случайного разговора или звука из ТВ.
- **OpenStationPalette:** `OpenStationTvTheme` поставляет `LocalOpenStationPalette` для всех TV Compose экранов и оверлеев; в `TvActionButton(Primary)` текст на кнопке тёмный (`0xFF07111F`), поэтому `accent` в любой теме обязан оставаться достаточно светлым.

---

## 4. Открытые идеи / бэклог улучшений форка

- Отвязать оставшиеся хардкоды апстрима `Olegu621` (установщик HA в `local_home_assistant.cpp`, AirPlay/Spotify в `media_receivers.cpp`, каталог маркета в `MarketModels.kt`) с переводом на форк/конфиг + fallback.
- Экспорт/импорт резервной копии конфигурации (`openstation.json` + плагины + радио + будильники) и кнопка «Скачать диагностику» в Web UI.
- Опциональная PIN/Bearer-защита `:8080` в LAN (с исключением для `127.0.0.1` лаунчера).
- QR-код на Web UI в настройках ТВ-лаунчера и расширенный статус железа/OTA/bind-mount.
