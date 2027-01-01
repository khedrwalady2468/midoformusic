# BASELINE — MedoForMusic (P0)

Date: 2027-01-01
Branch: `p0/baseline` (base commit `4004915`). No source changes in this phase.

## Environment actually used

- Host: Arch Linux, x86_64, 23 GiB RAM (this is **not** the target device).
- JDK: `/usr/lib/jvm/java-17-openjdk` (17.0.20). The machine default is JDK 25;
  Gradle 8.11.1 refuses to start on it (`25.0.4.1` → BUILD FAILED in 6 s).
  Every Gradle command in this repo must run with `JAVA_HOME=/usr/lib/jvm/java-17-openjdk`.
- Gradle 8.11.1, AGP 8.10.1, Kotlin 2.1.x, compileSdk 37, minSdk 26, targetSdk 36,
  versionName 1.8, versionCode 26.
- Target device specified by the brief: Samsung Galaxy A13 (4 GB RAM, Helio G80).

## Build / test / lint

| Check | Command | Result |
| --- | --- | --- |
| Dev debug build | `./gradlew assembleDevDebug` | PASS |
| Unit tests | `./gradlew :app:testDevDebugUnitTest` | PASS — 964 tests, 0 failures, 0 errors, 1 skipped (`GeniusTest.live genius search and scraping test with noisy titles`, live network test) |
| Lint | `./gradlew :app:lintDevDebug` | **FAIL** — 608 errors, 753 warnings, 5 hints |

Lint error breakdown (`app/build/intermediates/lint_intermediate_text_report/devDebug/lintReportDevDebug/lint-results-devDebug.txt`):

| Issue id | Count | Note |
| --- | ---: | --- |
| `ExtraTranslation` | 408 | locale files carry strings that do not exist in `values/` |
| `MissingQuantity` | 28 | plurals missing a quantity for some locale |
| `StringFormatInvalid` | 1 | `values-es/strings.xml:856` `shelf_100_on_repeat` = `100% en bucle` |
| `NewApi` | 1 | `ui/components/backdrop/RuntimeShaderCache.kt:24` `RuntimeShader` needs API 33, minSdk is 26 (callers check `isRuntimeShaderSupported()`) |

Top lint warnings: `UnusedResources` 252, `UseKtx` 217, `MissingQuantity` 88,
`UnusedQuantity` 23, `GradleDependency` 21, `PrivateResource` 20, `StringFormatCount` 17,
`PluralsCandidate` 13, `RtlHardcoded` 12, `UnusedAttribute` 11.

Kotlin metadata noise: several lint-analysis tasks print
`Module was compiled with an incompatible version of Kotlin ... metadata is 2.3.0/2.4.0, expected 2.1.0`
for cached dependency jars (ktor 3.5.2, kotlinx-serialization 1.11.0, kotlin-stdlib 2.4.10).
The build still completes.

## APK size

| Artefact | Size |
| --- | ---: |
| `app-dev-universal-debug.apk` | 200.4 MiB |
| `app-dev-arm64-v8a-debug.apk` (reference `-1.8-dev-debug-arm64.apk` in ~ 117 MB) | 106.3 MiB |
| `app-dev-armeabi-v7a-debug.apk` | 97.5 MiB |
| `app-dev-x86_64-debug.apk` | 112.2 MiB |
| `app-prod-release.apk` (prod release) | see "Release" below |

> Note: the existing `MedoForMusic-1.8-dev-debug-arm64.apk` in `/home/devilman` (117 MB)
> does not match the freshly built arm64 APK (106.3 MiB) — it is from an older snapshot.

## Device numbers — NOT MEASURED (blocked)

No Android device or emulator is available in this environment:

- `adb devices` → empty (no phone connected).
- No `emulator` binary and no system images installed under `~/Android/Sdk`.
- `/dev/kvm` does not exist and the CPU exposes no `vmx`/`svm` flags, so an x86 emulator
  could not run accelerated anyway.

Consequently the following P0 measurements have **no numbers** and must not be invented:

- cold start to first frame (3 runs, median)
- memory after 10 minutes of playback
- dropped frames during a fast library scroll
- the 15-minute manual session (play, pause, seek, next/prev, background playback,
  notification controls, headphone unplug, incoming call, download, search, sort,
  rotate, kill and reopen)

They get filled in when a Galaxy A13 (or a KVM-capable host with an A13-class AVD)
is attached. The same `adb` commands will be used:
`adb shell am start -W -n com.dev.bitchord/com.music.bitchord.MainActivity`,
`adb shell dumpsys meminfo com.dev.bitchord`, `adb shell dumpsys gfxinfo com.dev.bitchord framestats`.

## Known structural facts (from reading the code)

- `BitChordApplication.onCreate` starts a `startup-init` thread (SourceRegistry, InnerTubeX,
  CanvasCache) and **joins it before returning**, plus runs `AuthStore`, `AppSettings`,
  `AdhanSettings`, `AdhanScheduler`, `LosslessOutput`, party restore synchronously on main.
  This is the first suspect for cold-start time (P6).
- `MainActivity.kt` is 5,392 lines (`BitChordApp` alone ~4,700), `playback/PlaybackService.kt`
  is 8,337 lines — monolithic files.
- Theme is **not** dark-only: `Theme.kt` defines `DarkColors`, `LightColors`, `LainColors`;
  `ThemeMode` supports `SYSTEM`, `LIGHT`, `DARK`, `LAIN`. The brief (P2) asks for dark only.
- 47 hardcoded `Color(0x...)` literals live outside `ui/theme/` in 9 files
  (`AudioPipelineDialog`, `AudioPopupCard`, `CastDialog`, `LiquidGlass`, `QueueActionNotice`,
  `ReplayStories`, `LocalMusicScreen`, `SpotifyLibraryScreen`, `Theme.kt`).
- `LOGO-TASK.md` referenced by P2 does not exist anywhere in the repo.
- Screens exist under `ui/screens/` (`DetailScreen` 2010 lines, `SettingsSheet` 2733 lines,
  `LocalMusicScreen` 1753 lines, `SourcesScreen` 1034 lines, `ListenTogetherScreen` 1139 lines,
  `DiscordScreen` 901 lines, `EqualizerScreen` 917 lines, `AccountAndScrobblingScreen` 361,
  `SpotifyLibraryScreen` 332, `HistoryScreen` 101, plus `LibraryPhoneParts`).
