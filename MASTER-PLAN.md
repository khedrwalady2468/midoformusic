# MedoForMusic — الخطة الكبيرة

**لصبحي، باختصار:** الملف ده بريف واحد كبير لـopencode. فيه ٩ مراحل، كل مرحلة ليها بوابة (build + tests + سكرين شوتس + أرقام)، والقاعدة الوحيدة اللي بتمنع الفوضى: **مفيش مرحلة تبدأ قبل اللي قبلها تعدّي بوابتها.** الأدوار اللي تحته بالإنجليزي — الصق الملف كله زي ما هو.

---

# MASTER BRIEF — MedoForMusic overhaul

Repo: `khedrwalady2468/midoformusic` — Kotlin + Jetpack Compose + Media3, package `com.music.bitchord`, flavours `dev`/`prod`, module `:app`, GPL-3.0 fork of BitChord.

Read this whole file before you write a line. You are working alone, with autonomy, on a long task. Do not ask for permission between phases — the gates are your permission. Work in order. Ship something buildable at the end of every phase.

---

## 0. The facts that govern everything

- **Target device: Samsung Galaxy A13.** 4 GB RAM, Helio G80, One UI, Android 12/13. Not your workstation. Every number is measured there.
- **The app must feel instant, quiet and dark.** It is a music player, not a showcase.
- **Anything that costs frames is wrong, however beautiful.** When taste and frames collide, frames win.
- **The app must be usable after every single phase.** Never leave it half-redesigned.
- **He uses it on a weak phone with limited data.** No heavy assets, no large downloads at runtime.

---

## 1. The contract (read twice)

1. **One branch per phase:** `p0/baseline`, `p1/fixes`, `p2/identity`, `p3/screens`, `p4/motion`, `p5/island`, `p6/performance`, `p7/features`, `p8/docs`. Branch from the previous phase's result.
2. **One commit per logical change.** Never commit a red build.
3. **Every phase ends with a gate:** it builds, tests pass, screenshots exist, numbers are recorded. A phase that fails its gate is not done — fix it, do not move on.
4. **Never touch:** the C++ layer, the audio pipeline internals, signing config, `applicationId`, ABI splits, the GitHub workflow, the GPL-3.0 licence, or the BitChord attribution.
5. **No new dependencies** except `androidx.core:core-splashscreen` if it is missing.
6. **No features nobody asked for.** No equaliser, no lyrics, no social, no podcast, no AI recommendations, no theme switcher.
7. **When a decision needs him:** write it in `DECISIONS.md` with the options and the trade-off, take the reversible option, and keep going. Do not stop and wait.
8. **Measure before you change.** A number without a baseline is an opinion.

---

## 2. Phases

### P0 — Baseline and audit (no code changes)

1. Build both flavours, run `lint` and the unit tests. Record what already fails.
2. Read: `MainActivity`, the navigation graph, the playback service, repository/DAO, every ViewModel, `Theme.kt`.
3. Use the app on an A13-class emulator for 15 minutes: play, pause, seek, next/prev, background playback, notification controls, headphone unplug, incoming call, download, search, sort, rotate, kill and reopen.
4. Write `BASELINE.md`: cold start to first frame (3 runs, take the median), memory after 10 minutes of playback, dropped frames during a fast library scroll, APK size (dev + release).
5. Write `ISSUES.md`: `id | severity | screen | symptom | suspected cause | file | fix`. P0 = crash/ANR/data loss, P1 = broken feature or wrong state, P2 = cosmetic.

**Gate:** both files exist, numbers are real, nothing in the code has changed.

### P1 — Fix what is broken

- Every P0, then every P1. Nothing else.
- Update `ISSUES.md` per row. Do not mark fixed without reproducing it fixed.
- Leave every P2 for P3.

**Gate:** the app plays for 30 minutes on the emulator without a crash, background playback survives a screen-off, the notification controls work, headphone unplug pauses. Record the same BASELINE numbers again in `BASELINE.md` as "after P1".

### P2 — Identity (tokens and components)

Build the design system once, centrally, and never hardcode a colour again.

- **Palette:** navy `#090D28` base, raised surface `#0F1533`, hairline `#1C2450`, violet `#6C5CE7` primary/active, teal `#3FD6C4` accent (one per screen, never more), text `#E8E9F3`, muted `#8A90B8`, danger `#E05B5B`.
- **Dark only.** No light theme, no switch. Deep blacks, low-chroma surfaces, one accent per screen. Restraint is the style.
- **Type scale:** 12 / 14 / 16 / 20 / 28 sp. **Shapes:** 8 / 12 / 20 / full. **Spacing:** 4 / 8 / 12 / 16 / 24 dp.
- **Components** in `ui/components/`: the app's own button, card, top bar, dialog, snackbar, list row. Stock Material must not show through anywhere.
- **The logo**: launcher icon, splash, and the mark in the app. If `LOGO-TASK.md` has not been run yet, do it now as part of this phase.

**Gate:** `Theme.kt` is the only place a colour is defined. Grep the tree for hex colours outside `ui/theme/` — zero hits. Screenshots of every screen still look sane (nothing is restyled yet, it just reads from tokens).

### P3 — Screens, one at a time

Order by use: **library → player → playlists → search → settings → the rest.**

For each screen:
1. Restyle it on the tokens and components.
2. Give it four states: loading, empty (with the logo mark), error with a working retry, content.
3. Measure it: scroll smoothness and dropped frames.
4. Screenshot before and after.
5. Only then start the next screen.

No screen may show a blank rectangle. No screen may jump while loading.

**Gate:** every screen restyled and screenshotted, no regression in the P1 numbers.

### P4 — Motion

Only **three** animations are justified:
1. The transition into and out of the player.
2. The play/pause state change.
3. Opening a menu or a sheet.

Rules: opacity and transform only. 120–280 ms, one easing curve (`FastOutSlowInEasing`). No blur, no large shadows, no infinite animation running off-screen. If `ANIMATOR_DURATION_SCALE == 0` or battery saver is on, jump straight to the end state. Nothing animates inside a list.

**Gate:** recorded frame times during each of the three animations on the A13 emulator; no dropped frames over budget.

### P5 — The island

In-app only. **No `SYSTEM_ALERT_WINDOW`, no overlay service, no floating window.**

- **Collapsed:** 40 dp pill, 20 dp corners, centred, logo mark at 20 dp plus the track title on one line with ellipsis. Appears when a track starts and on every track change.
- **Expanded on tap:** 112 dp, artwork, title, artist, a thin seek bar, prev / play-pause / next.
- **Behaviour:** collapses after 4 s idle; hides when paused longer than 30 s; swipe up dismisses; respects `WindowInsets`.
- **Implementation:** one `Box` with `animateDpAsState` for height, `Crossfade` for content, `spring(dampingRatio = 0.8f, stiffness = 400f)`. Hoist state so only the pill recomposes.
- **Performance gate:** measure dropped frames with the island live. If it costs frames on the A13, deliver the same visual as a fixed mini-player that expands instead, and record both numbers in `DECISIONS.md`. The decision is made on numbers, not taste.

**Gate:** screenshots collapsed and expanded, frame numbers recorded, and either the island or the mini-player shipped with the evidence.

### P6 — Speed

- Cold start under **1.2 s** to first frame on the A13. Nothing heavy in `Application.onCreate`; no DB or network on the main thread; lazy-init anything the first screen does not need.
- Lists: `LazyColumn` with stable keys, `derivedStateOf`, no work in composition, images through Coil with an explicit size cap.
- Release build: R8 and resource shrinking, no duplicate ABIs.
- Record before/after for: cold start, memory after 10 minutes, dropped frames during a fast scroll, APK size.

**Gate:** every number improved or explicitly explained in `DECISIONS.md`.

### P7 — Features

Only what is on the approved list. Build them small, one commit each, and stop if one costs frames. The approved list is the "Features" section at the bottom of this file.

**Gate:** each feature has a screenshot and did not regress the P6 numbers.

### P8 — Docs

- `COMMON-ISSUES.md`: the 15 problems a music app actually hits, each with symptom → cause → fix or workaround → status. At minimum: OEM battery savers killing background playback, dead media notification, headphone unplug, audio focus on a call, Bluetooth metadata, gapless/crossfade, downloads on a metered connection, Android 13+ media permission, missing media scan, duplicate tracks, offline scrobbling, sleep timer, queue lost on process death, VBR seek drift, casting.
- `README.md`: what the app is, how to build both flavours, the architecture in one screen, and where the theme lives.
- `CHANGELOG.md`: one line per phase.

**Gate:** a person who has never seen the repo can build it from the README.

---

## 3. What "done" looks like

- No crash, no ANR, no dead state in a 30-minute session.
- Every screen has four states and reads from tokens only.
- Cold start under 1.2 s on the A13, library scroll without visible jank.
- The island (or the mini-player) works, is dismissible, and costs no frames.
- The logo is the launcher icon, the splash, and the in-app mark.
- Three documents exist: `BASELINE.md`, `ISSUES.md`, `COMMON-ISSUES.md`, plus `DECISIONS.md` if anything was a judgement call.

---

## 4. When to stop and ask

Stop only if:
- A fix requires touching the audio pipeline or the C++ layer.
- A number cannot be measured because the device or emulator is unavailable.
- Two requirements genuinely contradict each other and both are non-negotiable.

Otherwise: write the decision down, take the reversible path, keep going.

---

## 5. Features — the approved list

1. **Wikipedia** — artist/song article inside the track details sheet (`ui/player/TrackDetailsSheet.kt`; already in the code — P7 verifies and restyles it, on the P2 tokens).
2. **SoundCloud** — the SoundCloud track card + its comments inside the track details sheet (already in the code — P7 verifies).
3. **Comments** — YouTube comments inside the track details sheet (already in the code — P7 verifies).

*Approved by Subhi, Jan 1 2027.*
