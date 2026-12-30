# Neon Apex - POC to v1.0 Roadmap

This roadmap turns **Neon Apex** from a playable 6-pillar GLES 3.0 proof-of-concept (`prototypes/neon-apex-poc`) into a complete, replayable, Play-Store-ready Happy Puppy Apps arcade racing game (`games/neon-apex`, `v1.0.0`).

For full design specifications, screen wireframes, Keep/Avoid pins, and mathematically verified track/medal balance tables, see [GAME_BRIEF.md](GAME_BRIEF.md).

---

## 1. Milestone & Dependency Graph

```mermaid
flowchart LR
    P0["#372 Phase 0: IP Cleanup, Brief & Roadmap"]
    T1["#373 Phase 1: State Machine, Back & Safe Area"]
    T2["#374 Phase 2A: Splash, Studio Intro & Title"]
    T3["#375 Phase 2B: De-POC HUD, Modals & Alloc-Free UI"]
    T4["#376 Phase 2C: Settings, About & Track Select"]
    T5["#377 Phase 3A: 3-2-1-GO, Near-Miss, Draft & Telegraph"]
    T6["#378 Phase 3B: VFX Juice, SFX Expansion & Haptics"]
    T7["#379 Phase 4A: SaveManager, 6-Track Tour & Medals"]
    T8["#380 Phase 4B: Time Trial Ghost, Endless & Garage"]
    T9["#381 Phase 5A: Quality Tiers, EGL Soak & UX Audit"]
    T10["#382 Phase 5B: games/neon-apex Graduation & R8/16KB QA"]
    T11["#383 Phase 5C: Play Store Assets & Privacy Policy"]
    T12["#384 Phase 5D (Owner): Play Console & v1.0 Approval"]

    P0 --> T1
    T1 --> T2
    T1 --> T3
    T1 --> T5
    T2 --> T4
    T3 --> T4
    T3 --> T6
    T5 --> T6
    T4 --> T7
    T5 --> T7
    T6 --> T8
    T7 --> T8
    T4 --> T9
    T6 --> T9
    T8 --> T9
    T9 --> T10
    T10 --> T11
    T11 --> T12
```

### Parallel Execution Lanes
After `#373` (Phase 1) lands, three independent workstreams unlock in parallel:
- **Lane A (Shell & Branding):** `#374` -> `#376`
- **Lane B (HUD & Polish):** `#375` -> `#378`
- **Lane C (Gameplay Depth):** `#377` -> `#379` -> `#380`

---

## 2. Kanban Implementation Ticket Index

All follow-up tickets (`#373` - `#384`) are queued in `backlog` with explicit roles, priorities, strategies, power modes, and `--waits-on` chains:

| ID | Phase | Role | Priority | Strategy / Power | Waits On | Status | Title |
|---|---|---|---|---|---|---|---|
| `#372` | Phase 0 | `game-designer` | normal | `subagent` / `boost` | - | in_progress (this ticket) | Neon Apex: Game design brief, full-game roadmap (POC to v1.0), and copyright cleanup |
| `#373` | Phase 1 | `sr-sw-engineer` | high | `subagent` / `boost` | - | backlog | Neon Apex: Core state machine, PAUSED/COUNTDOWN phases, and Android Back/onPause lifecycle |
| `#374` | Phase 2A | `sr-sw-engineer` | high | `subagent` / `none` | `#373` | backlog | Neon Apex: Android 12+ splash, Happy Puppy studio intro, and live 3D attract-mode Title screen |
| `#375` | Phase 2B | `sr-sw-engineer` | high | `subagent` / `boost` | `#373` | backlog | Neon Apex: De-POC'd arcade HUD, Pause/Results modals, first-run onboarding, and allocation-free UI |
| `#376` | Phase 2C | `sr-sw-engineer` | normal | `subagent` / `none` | `#374`, `#375` | backlog | Neon Apex: Settings screen, About screen, and Track Select with procedural minimaps |
| `#377` | Phase 3A | `game-designer` | high | `subagent` / `boost` | `#373` | backlog | Neon Apex: 3-2-1-GO launch boost, near-miss combo, slipstream drafting, and rival telegraphing |
| `#378` | Phase 3B | `sr-sw-engineer` | normal | `subagent` / `none` | `#375`, `#377` | backlog | Neon Apex: VFX juice, expanded procedural SFX, independent volume mixing, and haptics |
| `#379` | Phase 4A | `sr-sw-engineer` | high | `subagent` / `boost` | `#376`, `#377` | backlog | Neon Apex: Atomic local save manager, 6-track Tour roster, and medal progression |
| `#380` | Phase 4B | `sr-sw-engineer` | normal | `subagent` / `none` | `#378`, `#379` | backlog | Neon Apex: Time Trial with Ghost Car replay, Endless Highway mode, and Earnable Garage |
| `#381` | Phase 5A | `ux-a11y-reviewer` | high | `subagent` / `boost` | `#376`, `#378`, `#380` | backlog | Neon Apex: Graphics quality tiers, EGL context-loss soak, and UX/a11y/contrast audit |
| `#382` | Phase 5B | `qa` | high | `subagent` / `boost,goal` | `#381` | backlog | Neon Apex: Graduate repo from prototypes/neon-apex-poc to games/neon-apex with git init and CI/R8/16KB verification |
| `#383` | Phase 5C | `release-manager` | normal | `subagent` / `goal` | `#382` | backlog | Neon Apex: Play Store assets (adaptive icon, 1024x500 feature graphic, gameplay screenshots) and GitHub Pages privacy policy |
| `#384` | Phase 5D | `release-manager` | normal | `direct` / `none` (`--human`) | `#383` | backlog (human) | Owner: Create Neon Apex Play Console app, review listing, and approve v1.0.0 release |

---

## 3. Phased Execution Plan

### Phase 0: IP Cleanup, Design Brief & Roadmap (`#372` - Current)
- **Deliverables:**
  - Remove all third-party trademark references across `RenderConfig.kt`, `LevelConfig.kt`, `PbrTextureFactory.kt`, `RadioSynth.kt`, `HudOverlay.kt`, `RadioAudioTest.kt`, and `README.md` (`AMBER_HORIZON` / `TURBO_PULSE`).
  - Add pure-Kotlin catalog regression test in `RadioAudioTest.kt`.
  - Author `docs/GAME_BRIEF.md` and `docs/ROADMAP.md`.
  - Create backlog implementation tickets `#373` - `#384`.
- **Exit Criteria:** `0` trademark grep hits, `:core:test` (18/18) + `:app:assembleDebug` green.

### Phase 1: State Machine, Lifecycle & Safe-Area Foundation (`#373`)
- **Primary Files:** `sim/GameState.kt`, `sim/RacingSimulation.kt`, `NeonApexGame.kt`, `AndroidLauncher.kt`, `ui/HudOverlay.kt`.
- **Key Work:**
  - Full screen state machine (`SPLASH`, `TITLE`, `TRACK_SELECT`, `GARAGE`, `SETTINGS`, `ABOUT`, `COUNTDOWN`, `PLAYING`, `PAUSED`, `LEVEL_CLEAR`, `TIME_UP`) with return-target stack.
  - Real `PAUSED` transition in `NeonApexGame.pause()` and predictive Android Back handling in `AndroidLauncher.kt`.
  - Strict modal touch input isolation (zero passthrough).
  - Fixed-timestep simulation accumulator (`1/60s`, max 4 substeps) preserving `Tuning.kt` Keep pins.
  - Display-cutout + system-bar safe-area insets propagated into viewport-aware UI layout.
- **Exit Criteria:** JVM unit tests for every transition, Back route, auto-pause, input isolation, and safe-area inset layout.

### Phase 2: Full Menu Shell, De-POC'd HUD, Settings & About (`#374`, `#375`, `#376`)
- **Primary Files:** `app/src/main/res/values-v31/styles.xml`, `app/src/main/res/drawable-xxxhdpi/splash_branding_happy_puppy.webp`, `app/src/main/res/values/strings.xml`, `ui/HudOverlay.kt`, new modular screen renderers/controllers under `core/.../ui/`, `gfx/NeonApexRenderer.kt`.
- **Key Work:**
  - `#374`: Android 12+ dark `#0B1020` splash + Happy Puppy studio intro (`~1.1s`, tap-to-skip, reduced motion) + live 3D attract-mode Title screen + `app_name = "Neon Apex"`.
  - `#375`: De-POC'd player HUD (Pipeline Inspector off by default), real `PAUSED` and upgraded `LEVEL_CLEAR`/`TIME_UP` modals, non-blocking first-run onboarding, vector glyphs (`>= 48` virtual unit targets, fixing `44f` inspector rows), `NeonApexUiControls.kt` + `UiIconControlsTest.kt`, and zero per-frame allocations in `HudOverlay.kt` and `NeonApexRenderer.kt`.
  - `#376`: Settings screen (Audio, Controls, Graphics & Comfort, Data reset confirm with `Cancel` first), About screen (dynamic `PackageManager` version, truthful trust pill, links, credits, Happy Puppy colophon), and Track Select with procedural 2D `TrackSpline` minimaps.
- **Exit Criteria:** Every menu flow navigable by touch and Back key, zero unwired settings, `UiIconControlsTest` green, zero per-frame heap allocations in render hot paths.

### Phase 3: Gameplay Depth, Audio & VFX Juice (`#377`, `#378`)
- **Primary Files:** `sim/Tuning.kt`, `sim/RacingSimulation.kt`, `sim/GameState.kt`, `audio/SoundEngine.kt`, `audio/RadioSynth.kt`, `gfx/NeonApexRenderer.kt`, `gfx/ShaderLibrary.kt`, `AndroidLauncher.kt`.
- **Key Work:**
  - `#377`: `3-2-1-GO` launch boost window, near-miss combo (`x1`..`x5` + decay), slipstream drafting, clean-lap bonus, guardrail scrape vs hard impact, `0.95s` recovery invulnerability, and `0.65s` rival lane-change telegraphing.
  - `#378`: Independent Music/SFX volume mixing, new procedural SFX (UI, countdown, drift hiss, near-miss, slipstream, medals), pause ducking/low-pass, `VibrationEffect` haptics bridge, pooled 3D VFX (exhaust flames, drift/impact sparks, checkpoint burst, rain/speed lines, rival blinkers), reduced-motion-safe micro-shake, and `Solar Sprint` daytime HUD contrast pass.
- **Exit Criteria:** Pure-Kotlin sim & audio tests green, zero new render-loop allocations, all comfort/haptic toggles honored.

### Phase 4: Persistence, 6-Track Tour, Modes & Earnable Garage (`#379`, `#380`)
- **Primary Files:** `sim/LevelConfig.kt`, new `sim/SaveManager.kt`, `sim/GhostReplay.kt`, `sim/GarageCatalog.kt`, `ui/` Garage & Mode screens.
- **Key Work:**
  - `#379`: Corrupt-safe atomic local `SaveManager`, 6-circuit Arcade Tour roster (`Harbor Dusk`, `Solar Sprint`, `Midnight Apex`, `Rainline Express`, `Chrome Viaduct`, `Apex Grand Circuit`) with verified non-intersecting splines and medal thresholds from `GAME_BRIEF.md`.
  - `#380`: Time Trial mode with 10 Hz local holographic Ghost Car replay, Endless Highway survival mode (escalating rivals + rotating lighting moods), zero-IAP Earnable Garage (paints, underglow, rims, bonus LUTs), and Pipeline Showcase mode entry.
- **Exit Criteria:** Save round-trip & corruption recovery tests, 6-track spline non-intersection & autopilot clearability tests, Ghost replay & Garage unlock unit tests all green.

### Phase 5: Quality Tiers, Graduation, QA & Play Store Launch (`#381`, `#382`, `#383`, `#384`)
- **Primary Files:** `gfx/NeonApexRenderer.kt`, `app/proguard-rules.pro`, `app/build.gradle.kts`, `app/src/main/res/drawable/ic_launcher_*.xml`, `docs/store-assets/`, `/Users/guy/dev/android/games/neon-apex/`, `/Users/guy/dev/android/cicd/apps.json`.
- **Key Work:**
  - `#381`: `Battery`/`Balanced`/`Ultra` quality tier wiring, EGL context-loss soak verification, WCAG contrast audit (especially `Solar Sprint`), and `R8AndEdgeToEdgeGuardTest.kt`.
  - `#382`: Graduate repo to `/Users/guy/dev/android/games/neon-apex`, lock `com.happypuppy.neonapex`, `git init`, verify MIT `LICENSE` + `AGENTS.md`, `versionName = "1.0.0"`, register in `cicd/apps.json` + sync `games/README.md`, verify R8 `r8.json`, 16 KB ELF alignment, zero `INTERNET` permission, and full `Pixel_10` emulator smoke test (including minified `app-release.apk`).
  - `#383`: Adaptive + monochrome launcher icon refresh, `1024x500` feature graphic (with Happy Puppy mascot in 16:9 safe zone), `>= 6` real `Pixel_10` screenshots (active Night/Day gameplay + menus), live HTTPS GitHub Pages privacy policy, and `scripts/play-store-sync.py validate`.
  - `#384` (Human Gate): Owner provisions release keystore, runs Play Console onboarding (`com.happypuppy.neonapex`), reviews listing/assets/Data Safety/IARC, and approves `v1.0.0` release.

---

## 4. Testing & Release Verification Gates

Every phase must pass its automated checks before moving to the next phase, culminating in the v1.0.0 ship gate:

| Gate | Tool / Command | Pass Requirement |
|---|---|---|
| **Pure-Kotlin Sim & Balance** | `./gradlew :core:test` | 100% pass: closed-loop non-intersecting splines for all 6 tracks, autopilot clearability, 3-2-1-GO/near-miss/draft/combo/medal math, state machine & Back routing, deterministic fixed-timestep stepping. |
| **Audio & Mix Safety** | `./gradlew :core:test` (`RadioAudioTest`) | 100% pass: deterministic PCM, distinct stations + silent `OFF`, click-free transitions, peaks `<= MUSIC_CEILING` and `<= MIX_CEILING`, CPU budget `< 1500ms` for 10s synthesis, clean pause ducking. |
| **Save & Recovery** | `./gradlew :core:test` (`SaveManagerTest`) | 100% pass: round-trip persistence, corrupt/empty JSON fallback without crash, reset progress flow. |
| **UX, Icons & R8/Edge Guards** | `./gradlew :core:test :app:testDebugUnitTest` | `UiIconControlsTest` (all controls `>= 48` units, `>= 8` gap, 3-tier registry) and `R8AndEdgeToEdgeGuardTest` (minimal JNI-only `proguard-rules.pro`, API 35 `values-v35/styles.xml`). |
| **Permission & IP Hygiene** | `aapt2 dump permissions` + `rg` | Zero `android.permission.INTERNET`; zero third-party trademark hits; zero emojis; zero em dashes (`U+2014`). |
| **R8 & 16 KB ELF Alignment** | `./gradlew :app:bundleRelease :app:assembleRelease` + `llvm-objdump -p` | `r8.json`: `noOptimizationPercentage < 15%`, `noShrinkingPercentage < 15%`; every `lib/arm64-v8a/*.so` aligned to `2**14` or `2**16`. |
| **Pixel_10 Emulator Smoke** | `adb -s emulator-NNNN` / `local-emulator-test.sh` | Cold launch (`am start -W`), dark splash -> intro -> Title -> race at 60 FPS under load, `HOME`/resume auto-pause + EGL context recovery, display cutout/nav bar clearance, minified release APK verified, zero logcat crashes/ANRs. |
| **Play Store Preflight** | `scripts/play-store-sync.py validate` + `check_game_drift.py` | Zero claim/manifest mismatches, live HTTPS privacy policy, `1024x500` feature graphic + real gameplay screenshots, owner approval on `#384`. |
