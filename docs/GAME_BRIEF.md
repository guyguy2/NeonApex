# Neon Apex - Game Design Brief (POC to v1.0)

**Studio:** Happy Puppy Apps  
**Platform:** Android (Landscape, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`)  
**Engine:** LibGDX 1.14.2 (Kotlin) + Custom OpenGL ES 3.0 (`#version 300 es`) 6-Pillar 3D Pipeline  
**Target Package / Repo:** `com.happypuppy.neonapex` (`prototypes/neon-apex-poc` -> `games/neon-apex`)  
**Monetization & Privacy:** 100% offline, ad-free, zero tracking, zero accounts, zero `INTERNET` permission

---

## 1. Positioning, Player Fantasy & Differentiators

### High Concept
**Neon Apex** is a crisp, offline-first 3D arcade highway racer built for instant 1-to-3-minute adrenaline runs on Android. Players carve across rain-slicked neon expressways and sunlit coastal loops at 350+ km/h, drifting through corners to charge nitro, weaving through rival traffic for near-miss combos, chaining boost pads, and beating the checkpoint clock to earn medals and unlockable car finishes.

### Signature Differentiators
1. **Live 6-Pillar GLES 3.0 Visual Identity:** Real-time planar reflections across damp `y = 0` asphalt, hardware-instanced neon skylines (650+ objects in ~20 draw calls), procedural PBR materials, dual-scale HDR emissive bloom, volumetric headlights/god rays, and filmic 3D LUT color grading, running offline with zero external art bloat.
2. **Built-In Procedural Synthwave Radio:** Zero-asset real-time PCM synthesizer (`audio/RadioSynth.kt`) offering four distinct looping stations (*Synthwave Drive*, *Tokyo Rain*, *Turbo Pulse*, *Midnight Bass*) plus explicit *Off*, mixed cleanly beneath procedural engine harmonics and arcade SFX (`audio/SoundEngine.kt`).
3. **Pure Arcade Respect:** No energy timers, no interstitial ads, no login walls, no IAP garage locks, and no telemetry SDKs. Every track, mode, and cosmetic finish is earned through driving skill and session milestones.

---

## 2. Core Loop, 30-Second Hook & Session Shape

### The 30-Second Hook
Within 5 seconds of tapping `PLAY`, the player is on the grid for a punchy `3-2-1-GO` launch:
1. **Steer & Drift:** Carve sweeping neon bends (`Tuning.DRIFT_STEER_MULTIPLIER = 1.38f`) while building nitro (`Tuning.NITRO_DRIFT_BONUS_PER_SEC = 14f`).
2. **Weave & Draft:** Slipstream behind rivals for speed and nitro, then snap past them for near-miss combo multipliers.
3. **Boost & Extend:** Hit glowing cyan boost pads (`+34` nitro, `+22 m/s` impulse) and tear through tall emerald checkpoint gates (`+9s` to `+12s` time extensions) as the clock ticks down.
4. **Beat the Clock & Chase Medals:** Cross the finish line with seconds to spare to earn `Bronze`, `Silver`, `Gold`, or `Apex` medals, unlock the next circuit, and earn Garage finishes.

### Session Shape
- **Single Tour Run:** 0.5 min (Track 1 onboarding) to 2.7 min (Track 6 endurance finale).
- **Retry Friction:** Zero-reload instant restart (`sim.reset()` reuses existing GPU world/meshes when staying on the same circuit).
- **Mid-Term Retention:** 6 escalating Arcade Tour circuits, Time Trial with local holographic Ghost Car replays, Endless Highway survival runs, and a zero-IAP Earnable Garage.

---

## 3. Keep / Avoid Pins

### Keep Pins (Preserve Core Feel & Architecture)
- **Vehicle Speed Envelope (`sim/Tuning.kt`):** Keep `BASE_CRUISE_SPEED = 42f`, `MAX_NORMAL_SPEED = 66f` (~238 km/h), `MAX_BOOST_SPEED = 98f` (~353 km/h), `ACCEL_RATE = 18f`, `BOOST_ACCEL_RATE = 46f`, and `BRAKE_DECEL_RATE = 44f`.
- **Responsive Drift-Boost Feel (`sim/Tuning.kt`):** Keep `STEER_ACCEL = 42f`, `STEER_MAX_LATERAL_SPEED = 14.5f`, `STEER_DAMPING = 9.5f`, `DRIFT_STEER_MULTIPLIER = 1.38f`, `CENTRIFUGAL_FORCE = 0.24f`, `NITRO_DRAIN_PER_SEC = 28f`, `NITRO_DRIFT_BONUS_PER_SEC = 14f`, `BOOST_PAD_NITRO_GAIN = 34f`, and `BOOST_PAD_DURATION = 1.15f`.
- **Flat `y = 0` Highway Plane (`sim/Tuning.kt`, `gfx/NeonApexRenderer.kt`):** Keep the closed Catmull-Rom track strictly on `y = 0` so exact planar reflections (`reflCamera` mirrored across `y = 0` with `clipY = 0.02f`) remain fast, artifact-free, and half-resolution cheap.
- **Procedural Audio Character (`audio/RadioSynth.kt`, `audio/SoundEngine.kt`):** Keep deterministic zero-asset synthesis, click-free crossfade switching across all 4 stations + `OFF`, and strict soft-limiting (`MUSIC_CEILING = 0.25f`, `MIX_CEILING = 0.36f`) below SFX headroom.
- **Pure-Kotlin Simulation Boundary (`core/src/main/kotlin/.../sim/`):** Keep `sim/` free of `android.*` and `com.badlogic.gdx.*` imports so physics, splines, balance, saves, and UI control invariants run in fast JVM unit tests.
- **6-Pillar Pipeline Showcase Value:** Keep all 6 rendering toggles and LUT cycling accessible via Settings or Pipeline Showcase mode without cluttering the default arcade HUD.

### Avoid Pins (Explicit Anti-Goals)
- **No Monetization Dark Patterns:** Zero ads, zero IAP, zero loot boxes, zero energy/fuel gates, zero analytics or crash-reporting network SDKs, and zero `android.permission.INTERNET`.
- **No Open-World Bloat:** Do not add free-roam city maps, narrative cutscenes, or elevation hills that break the `y = 0` planar reflection plane without a dedicated engine redesign.
- **No Unwired Settings or Fake Controls:** Never ship a toggle or control scheme (such as tilt/gyro) unless it is completely implemented, tested, and responsive.
- **No Third-Party IP or Trademarks:** Zero references to commercial racing franchises, real-world car makes/models, or licensed music/bands anywhere in code, enums, shaders, comments, UI copy, or store listings.
- **No Copy/UX Anti-Patterns:** Zero emojis, zero em dashes (`U+2014`), zero raw ASCII icons (`"II"`, `"?"`, `"<-"`, `"X"`), zero per-frame allocations in `render()`, and zero touch targets below `48` virtual units.

---

## 4. Naming, Branding & Graduation Plan

- **Display Name:** Graduate `app_name` from `Neon Apex 3D POC` (`app/src/main/res/values/strings.xml`) to `Neon Apex`.
- **Repository Graduation:** Move from `/Users/guy/dev/android/prototypes/neon-apex-poc` to `/Users/guy/dev/android/games/neon-apex` in Phase 5, initialize git (`git init`), verify MIT `LICENSE` (`Copyright (c) 2026 guyguy2`) linked from `README.md` as `[MIT](LICENSE)`, register `neonapex` in `/Users/guy/dev/android/cicd/apps.json`, and sync `games/README.md`.
- **Application ID & Versioning:** Lock `applicationId = "com.happypuppy.neonapex"` prior to first Google Play upload. Ship v1.0 with clean semver `versionName = "1.0.0"`, `versionCode = 1`, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`, and `ndk.debugSymbolLevel = "SYMBOL_TABLE"`.
- **Studio Brand Assets:** Reuse canonical Happy Puppy Apps assets from `/Users/guy/dev/android/common/puppy_logo_no_words.png` and `/Users/guy/dev/android/android-hub/templates/ui-kit/res/drawable-night-xxxhdpi/splash_branding_happy_puppy.webp`.

---

## 5. Complete Screen & Flow Architecture

### Canonical State Machine
```
SPLASH (Android 12+ dark splash -> ~1.1s tap-to-skip Happy Puppy intro)
  |
  v
TITLE (Live 3D attract-mode highway flyover)
  |-- [PLAY] --------------> COUNTDOWN (3-2-1-GO) -> PLAYING
  |-- [TRACKS / MODES] ----> TRACK_SELECT ---------> COUNTDOWN -> PLAYING
  |-- [Garage Icon] -------> GARAGE (3D car showcase) -> TITLE
  |-- [Settings Icon] -----> SETTINGS -------------> (returns to TITLE or PAUSED)
  |-- [About Icon] --------> ABOUT ----------------> TITLE
  |
PLAYING
  |-- [Pause Icon / Back / onPause()] -> PAUSED
  |     |-- [RESUME / Back] -----------> PLAYING
  |     |-- [RESTART] -----------------> COUNTDOWN -> PLAYING
  |     |-- [SETTINGS] ----------------> SETTINGS -> PAUSED
  |     |-- [TRACKS] ------------------> TRACK_SELECT
  |     |-- [HOME] --------------------> TITLE
  |-- [Finish targetLaps] -------------> LEVEL_CLEAR -> [NEXT] / [RETRY] / [TRACKS]
  |-- [timeRemaining <= 0] ------------> TIME_UP ----> [RETRY] / [TRACKS]
```

### Lifecycle & Input Rules
- **Auto-Pause on Background:** `NeonApexGame.pause()` transitions `PLAYING` or `COUNTDOWN` into `PAUSED` (not just pausing audio as in the POC), halts simulation stepping, silences the engine loop, and pauses/ducks radio playback cleanly.
- **Android Back Handling:** Wire `OnBackInvokedCallback` (API 33+) and `Gdx.input.setCatchKey(Input.Keys.BACK, true)` in `AndroidLauncher.kt`:
  - `PLAYING` / `COUNTDOWN` -> enters `PAUSED` (never exits mid-run).
  - `PAUSED` -> resumes `PLAYING`.
  - `TRACK_SELECT` / `GARAGE` / `SETTINGS` / `ABOUT` -> returns to parent screen (`TITLE` or `PAUSED`).
  - `LEVEL_CLEAR` / `TIME_UP` -> returns to `TRACK_SELECT` (or `TITLE`).
  - `TITLE` -> exits app cleanly.
- **Modal Input Isolation:** Whenever `phase != PLAYING`, driving `ControlInput` is locked neutral and touch events are consumed exclusively by the active overlay/menu (zero touch passthrough).
- **Safe Area & Aspect Handling:** Pass `WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()` from `AndroidLauncher.kt` to `NeonApexGame`, and render UI in a safe-inset `ExtendViewport` coordinate space (preserving proportions on 20:9 phones like `Pixel_10` instead of stretching `1280x720`).

### Screen-by-Screen Specification

#### 5.1 Splash & Studio Intro (`SPLASH`)
- **System Splash (API 31+):** `app/src/main/res/values-v31/styles.xml` sets `windowSplashScreenBackground = #0B1020`, `windowSplashScreenAnimatedIcon`, and `windowSplashScreenBrandingImage = @drawable/splash_branding_happy_puppy` (dark-surface `800x320` WebP placed in `res/drawable-xxxhdpi/`).
- **In-Game Intro (~1.1s):** Seamless dark `#0B1020` handoff displaying Happy Puppy mascot (`puppy_logo_no_words.png` bundled in assets), `"HAPPY PUPPY APPS PRESENTS"`, Neon Apex emblem + wordmark, slim cyan progress bar, and `"TAP TO SKIP"`. Honors system `ANIMATOR_DURATION_SCALE == 0` and in-app `reduced_motion` with static opacity/scale.

#### 5.2 Title / Attract Mode (`TITLE`)
- **Live 3D Background:** Runs `RacingSimulation` in autopilot with smooth Chase/Orbit camera rotation on the last played (or Track 1) wet neon highway.
- **Layout (Landscape):**
  - Top-left: Compact Radio station pill (`>= 52` height) + Mute icon button (`>= 50x50`).
  - Top-right: Tier 1 icon-only utility row (`>= 50x50`, `>= 8` gap): `Garage` (car/paint glyph), `Settings` (gear glyph), `About` (`i` badge).
  - Center-left / Center: Crisp *NEON APEX* lockup + concise subtitle (`"ARCADE HIGHWAY RACER"`).
  - Lower-center: Primary Tier 3 CTA `PLAY` (continues next unlocked Tour track or instant Quick Race), flanked by secondary `TRACKS` and `MODES` (`Tour` / `Time Trial` / `Endless` / `Showcase`) buttons.

#### 5.3 Track / Level Select (`TRACK_SELECT`)
- **Card Grid / Horizontal Carousel:** Displays all 6 circuits with:
  - Procedurally rendered 2D spline minimap sampled directly from `TrackSpline` (showing start/finish tick and curvature profile).
  - Time-of-day badge (`NIGHT`, `DAY`, `DAWN`) and LUT mood color swatch strip.
  - Circuit name, lap count, medal badge (`Bronze` / `Silver` / `Gold` / `Apex` or uncompleted outline), best run time (tabular numerals), and best score.
  - Mode selector pill (`ARCADE TOUR` | `TIME TRIAL` | `ENDLESS`).
  - Clear lock overlay on locked tracks stating exact unlock rule (e.g., `"Clear Harbor Dusk to unlock"`). Track 1 (*Harbor Dusk*) is always unlocked.

#### 5.4 Clean Player HUD (De-POC'd `PLAYING`)
- **De-POC Separation:** The 6-pillar Rendering Pipeline Inspector drawer, draw-call/FPS telemetry badge, Autopilot toggle, and manual Day/Night override are **hidden by default** in normal gameplay. Players can opt in via Settings (`Enable Pipeline Inspector`, `Show FPS / Telemetry`) or launch **Pipeline Showcase** mode from `MODES`.
- **Safe-Inset HUD Layout:**
  - **Top-Left:** Speedometer (`KM/H`, tabular numerals), animated Nitro bar (cyan normal / magenta active boost / amber drift-charge pulse), and compact Radio pill (`SYNTH` / `TOKYO` / `TURBO` / `BASS` / `OFF`) with transient station-change toast.
  - **Top-Center:** Arcade Countdown Timer (large tabular numerals; emerald normal, pulsing crimson `<= 10.0s`), compact Lap + Checkpoint pip strip (`LAP 1/2`), and Score + active Combo multiplier chip (`x3 NEAR MISS` with decay bar).
  - **Top-Right:** Tier 1 `Pause` button (`>= 52x52`, crisp drawn dual bars), optional Camera angle cycle button (`>= 50x50`), and Mute toggle (`>= 50x50`) with `>= 8` spacing.
  - **Center Floating Channel:** Non-overlapping transient callouts (`+12s TIME EXTEND`, `NEAR MISS +250 x3`, `SLIPSTREAM`, `CLEAN LAP +500`, `LAP 2`).
  - **Bottom Controls (Safe Edge Inset, Owner Exception to Generic 16-24 Horizontal Inset):**
    - Default *Edge Steer*: Left/Right steering thumb zones sit flush along the **left** and **right** safe screen edges (`edgeW` in `156..196`, `edgeH <= 220`, cutout-margin hit forgiveness + Android `setSystemGestureExclusionRects`), leaving `>= 55%` open center highway. Edge visual guides start semi-transparent (`alpha = 0.34f`), smoothly fade to `0f` idle opacity once the player demonstrates left and right steering (or brief new-session reminder / timeout), show a subtle rim glow while pressed, honor `reducedMotion`, and re-appear via `PAUSED -> HELP / CONTROLS`. Inboard-bottom Tier 1 buttons (`Brake/Drift` `104x92` inboard-left, `Nitro Boost` `112x92` inboard-right, `12` gap) remain always visible; Nitro uses **pure tap-to-toggle** (cancelled by second tap, depletion, pause, finish, or Brake).
    - Optional *Drag Slider*: Horizontal steering thumb-pad on bottom-left with `12%` center deadzone and clamped `[-1, 1]` analog steering.
    - Optional *Swap Left/Right*: Swaps inboard Brake/Boost sides under *Edge Steer* (keeping Left Edge = Left, Right Edge = Right) and mirrors slider/pedal clusters under *Drag Slider*.

#### 5.5 Pause Menu (`PAUSED`)
- **Presentation:** Centered Dark Arcade card (`#11182C` at 95% alpha, `16` corner radius, `2px` `#2B3A5C` border, max width `420`) over `#070B16` 72% scrim.
- **Content:** Title `"PAUSED"`, current track/lap/time summary, inline compact Radio station switcher, and vertical CTA stack (`>= 48` height, `12` gap):
  1. `RESUME` (Primary Tier 3)
  2. `RESTART`
  3. `SETTINGS`
  4. `HELP / CONTROLS` (re-opens visual controls overlay)
  5. `TRACKS` / `HOME` (secondary row)

#### 5.6 Results Screens (`LEVEL_CLEAR` & `TIME_UP`)
- **LEVEL_CLEAR:**
  - Animated medal badge reveal (`BRONZE` / `SILVER` / `GOLD` / `APEX`) + `"NEW BEST!"` pill when beating best time or score.
  - Tabular stat breakdown: Finish Time (with delta vs next medal tier), Best Lap Split, Time Remaining Bonus (`100 pts/s`), Near-Miss & Clean-Lap Bonus, Total Score.
  - Unlock banner if a new circuit or Garage finish was earned.
  - CTAs: `NEXT TRACK` (Primary, or `PLAY AGAIN` on Track 6), `RETRY`, `TRACKS`.
- **TIME_UP:**
  - Clear `"TIME UP"` header, distance/checkpoints reached, best lap if completed, helpful 1-line tip (e.g., `"Drift corners and chain boost pads to stretch your clock"`), and `RETRY` (Primary) + `TRACKS` CTAs.

#### 5.7 Settings Screen (`SETTINGS` - Dark Arcade / Option A Grammar)
Grouped cards (`#11182C` surface, `16` radius, `1-2px` `#2B3A5C` border, `>= 48` row height, `8` gap from section header, `16` inter-section spacing). Every listed control is wired to live runtime behavior:
- **Audio**
  - Master Mute (switch)
  - Music / Radio Volume (stepped slider `0% - 100%`)
  - SFX / Engine Volume (stepped slider `0% - 100%`)
  - Default Radio Station (`Synthwave Drive` / `Tokyo Rain` / `Turbo Pulse` / `Midnight Bass` / `Off`)
- **Controls**
  - Control Layout (`Edge Steer` / `Drag Slider`)
  - Steering Sensitivity (`Low` / `Medium` / `High`)
  - Swap Left / Right Controls (left-handed accessibility switch)
  - Haptics (switch, default `ON`)
  - *(Note: Tilt/Gyro is intentionally excluded from v1.0 unless separately prototyped and tuned for landscape play without accidental camera tilt; never ship an unwired toggle.)*
- **Graphics & Comfort**
  - Graphics Quality (`Battery` / `Balanced` / `Ultra`)
  - Color Grade Override (`Track Default` / `Cyber Dusk` / `Tokyo Rain` / `Amber Horizon` / `Noir Chrome`)
  - Reduced Motion (switch; honors system `ANIMATOR_DURATION_SCALE == 0`)
  - Reduced Screen Shake (switch)
  - Reduced Chromatic Aberration (switch)
  - Show FPS & Telemetry (switch, default `OFF`)
  - Enable 6-Pillar Pipeline Inspector (switch, default `OFF`)
- **Data**
  - Reset Progress & Best Times -> opens two-step confirmation dialog with `CANCEL` placed first (safe default) and `RESET ALL` styled in `accent_danger` (`#FB7185`).

#### 5.8 About Screen (`ABOUT`)
Follows HappyPuppyApps game About standard (`STANDARDS.md` Sec 2.3):
- Happy Puppy mascot mark (`puppy_logo_no_words.png` / `happy_puppy_logo_badge.webp`)
- Title: `Neon Apex`
- Dynamic version pill: `vX.Y.Z (code)` resolved at runtime via `PackageManager` in `AndroidLauncher.kt`
- Tagline: `"Rain-slicked 3D arcade highway racing"`
- Truthful Trust Pill: `"Offline - Ad-free - No data collected"` (mechanically verified against manifest and Gradle deps)
- Action rows (`>= 48` height):
  - `Privacy Policy` (opens live GitHub Pages HTTPS URL via `Intent.ACTION_VIEW`)
  - `Open-Source License & Credits` (MIT License summary + procedural GLES 3.0 shaders & Kotlin PCM synth credits)
  - `Rate on Google Play` (`market://details?id=com.happypuppy.neonapex` with HTTPS Play Store fallback; shown when published)
- Close/Back icon button (Tier 1)
- Colophon footer: `"Happy Puppy Apps"`

#### 5.9 First-Run Onboarding
- On the player's first `PLAYING` run (`onboardingSeen == false`), show a brief, non-blocking translucent callout strip above the driving controls during the first 6 seconds (or until the player steers + boosts):
  - Left cue: `"EDGE STEER L/R"` and `"DRIFT = NITRO"` (plus translucent left/right edge guides that fade out once steering is demonstrated)
  - Right cue: `"TAP NITRO"` and `"GATES +TIME"`
- Auto-dismisses cleanly, sets `onboardingSeen = true` in `SaveManager`, never repeats automatically, and remains viewable on demand from `PAUSED -> HELP / CONTROLS`.

---

## 6. Gameplay Depth, Modes & Game Feel

### 6.1 Core Mechanics Expansion (Pure-Kotlin `sim/`)
1. **3-2-1-GO Launch Boost (`GamePhase.COUNTDOWN`):**
   - 2.4s three-light gantry countdown (`0.8s` per light: Red -> Amber -> Emerald `GO!`).
   - Pressing Boost within `[-0.20s, +0.25s]` of `GO` triggers a **Perfect Launch** (`+16 m/s` instant launch speed, `+20` bonus nitro, `"APEX LAUNCH!"` callout + chime).
   - Holding Boost too early (`> 0.35s` before `GO`) causes brief tire spin (`0.25s` slower initial ramp, never a frustrating full stall).
2. **Near-Miss & Combo Loop:**
   - Passing a rival within `abs(longDiff) < 5.2f` and lateral clearance `2.15f..3.95f` at `speed >= 52f` triggers `GameEvent.NearMiss`.
   - Base reward `+200` pts scaled by active multiplier (`x1` -> `x5`), refreshes a `4.5s` combo decay bar, and awards `+6` nitro.
   - Colliding with a rival resets the multiplier to `x1`.
3. **Slipstream / Drafting:**
   - Staying directly behind a rival (`longDiff` in `6f..32f`, `abs(latDiff) < 1.85f`, `speed > rival.baseSpeed`) accumulates draft charge over `0.45s`.
   - Active slipstream adds `+6.5 m/s` bonus top normal speed (up to `72.5 m/s` without spending nitro) and `+9.5/s` nitro regeneration, paired with wind-shimmer SFX and subtle speed-line VFX.
4. **Clean-Lap Bonus:**
   - Finishing a lap with `lapCollisions == 0` triggers `+500` pts (`"CLEAN LAP +500"`) and tracks clean-lap milestones for Garage unlocks.
5. **Collision, Guardrail Scrape & Rival Telegraphing:**
   - **Guardrail Scrape:** Clamping against `+/-PLAYER_MAX_LATERAL` scrubs speed smoothly (`-10f * dt`, existing) and emits a scrape spark/audio event without halting momentum.
   - **Rival Impact:** Keeps `COLLISION_SPEED_FACTOR = 0.62f` and lateral push (`9.5f`), adds a `0.95s` recovery invulnerability window (preventing back-to-back stunlock hits in tight traffic), brief hitstop/micro-shake (gated on `reduced_screen_shake` / `reduced_motion`), and impact sparks.
   - **Rival Lane-Change Telegraphing:** `0.65s` before changing `targetLateral`, a rival enters `telegraphTimer > 0f` with `pendingLaneDir = -1 | +1`, flashing amber side/taillight indicators on the car mesh so lane changes always feel fair and readable.

### 6.2 Game Modes
- **Arcade Tour (Default):** 6 escalating circuits with checkpoint countdown timers, progressive track unlocks, and `Bronze` / `Silver` / `Gold` / `Apex` medals.
- **Time Trial + Ghost Car:** Unlocked per-circuit as soon as the track is unlocked. No countdown game-over; displays live split delta (`-0.42s` emerald / `+0.31s` rose) against the player's personal best. Records compact 10 Hz spline keyframes (`distance`, `lateral`, `yaw`, `isBoosting`) of the best run locally and renders a translucent cyan holographic Ghost Car.
- **Endless Highway:** Survival distance run starting on a fast circuit with checkpoint timers that tighten gently every lap, escalating rival speed/density tiers every 1500m, and smooth cycling through Dusk -> Night -> Dawn -> Day sky lighting. Tracks personal best distance and score.
- **Pipeline Showcase:** Dedicated mode launching with the interactive 6-pillar Rendering Pipeline Inspector, LUT selector, Autopilot, and Camera controls active so the GLES 3.0 tech showcase remains immediately accessible.

### 6.3 Zero-IAP Earnable Garage (`GARAGE`)
Live 3D turntable of the player supercar on wet reflective asphalt. All items unlock solely via play:
- **Clearcoat Paint Schemes (6):** *Cyber Cyan* (default), *Crimson Pulse* (1 Bronze medal), *Solar Gold* (3 medals), *Ultraviolet* (6 medals), *Emerald Apex* (3 Gold medals), *Obsidian Chrome* (1 Apex medal).
- **Underglow & Taillight Accents (6):** *Electric Cyan* (default), *Hot Magenta* (10 near-misses), *Amber Flare* (3 clean laps), *Mint Laser* (25 km total distance), *Violet Plasma* (100 km total distance), *Hyper White* (all 6 tracks cleared).
- **Rim Glow Styles (4):** *Standard Cyan* (default), *Turbo Amber* (5 Perfect Launches), *Neon Magenta* (Time Trial record set), *Prism Chrome* (5 km Endless run).
- **Bonus LUT Filters (2 extra beyond base 4):** *Emerald Midnight* (Gold on Track 4) and *Chrome Dawn* (Gold on Track 5).

---

## 7. Levels, Environment Variety & Parametric Balance Table

### 6-Circuit Launch Roster
All 6 circuits are flat `y = 0` closed Catmull-Rom loops verified with `0` self-intersections, orthonormal tangent/right frames, and `>= 70m` minimum non-adjacent track clearance so roadside skyscrapers and gantries never intrude on nearby lanes.

1. **Track 1 - Harbor Dusk (Existing, Refined):** Wide waterfront sweepers, forgiving 1-lap onboarding sprint (~30s hook). Night sky, `Cyber Dusk` LUT, *Synthwave Drive* (118 BPM), light coastal mist.
2. **Track 2 - Solar Sprint (Existing):** Sunlit high-speed figure-S showcase contrasting daylight PBR tarmac against bright sky and warm clouds. Daytime, `Amber Horizon` LUT, *Turbo Pulse* (134 BPM), crisp afternoon glare.
3. **Track 3 - Midnight Apex (Existing):** Long twin backstretch into technical downtown bends with denser, faster rival traffic. Night, `Tokyo Rain` LUT, *Midnight Bass* (108 BPM), wet rain puddles + drizzle streaks.
4. **Track 4 - Rainline Express (New):** Flowing high-speed coastal S-bends and wide drifting arcs (`2813m`, max curvature `0.0122`). Night storm mood, `Tokyo Rain` LUT, *Tokyo Rain* (96 BPM), dense rain streaks and neon gantry cadence.
   - Verified Control Points: `(0,0), (0,-220), (-70,-420), (-20,-610), (140,-700), (320,-640), (430,-480), (580,-420), (720,-300), (740,-120), (610,30), (450,80), (350,220), (190,260), (40,170)` (min clearance `149.1m`).
5. **Track 5 - Chrome Viaduct (New):** Technical urban double-hairpin loop demanding deliberate drift-braking and exit boost (`2819m`, max curvature `0.0329`). Overcast dawn lighting (`dayFactor = 0.55f`), `Noir Chrome` LUT, *Midnight Bass* (108 BPM), tighter skyscraper canyon + industrial archway cadence.
   - Verified Control Points: `(0,0), (-15,-200), (40,-400), (190,-520), (370,-520), (490,-390), (450,-230), (310,-150), (360,-10), (540,40), (650,180), (590,340), (420,400), (240,340), (120,230), (25,130)` (min clearance `124.2m`).
6. **Track 6 - Apex Grand Circuit (New):** 3-lap high-speed endurance finale combining sustained 350 km/h boost corridors with fast sweeping bends (`3273m`, max curvature `0.0120`). Deep night sky, `Cyber Dusk` LUT, *Turbo Pulse* (134 BPM), high-density neon skyline + heightened rival traffic.
   - Verified Control Points: `(0,0), (0,-260), (15,-520), (120,-720), (310,-780), (510,-710), (650,-550), (790,-430), (880,-240), (820,-40), (660,70), (560,220), (440,360), (260,390), (110,300), (-20,160)` (min clearance `150.2m`).

### Mathematically Grounded Balance & Medal Table
Anchored directly in `sim/Tuning.kt` sustained average speed bands:
- **Bronze (~60 m/s avg):** Normal cruise with occasional scrub/1-2 collisions, low nitro use.
- **Silver (~70 m/s avg):** Clean cruise + ~40% boost pads + moderate nitro usage.
- **Gold (~79 m/s avg):** Drift-charged nitro + ~70% boost pads + slipstream weaving.
- **Apex (~86 m/s avg):** Zero collisions, chained boost pads + launch boost + aggressive drafting.

| # | Track Name | Length | Laps | Total Dist | Init Clock | CPs / Lap | CP Bonus | Total Budget | Min Clear Spd | Rivals (Scale) | Boost Pads | Mood / LUT / Radio | Bronze (`<=`) | Silver (`<=`) | Gold (`<=`) | Apex (`<=`) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| 1 | Harbor Dusk | 1974 m | 1 | 1974 m | 26 s | 3 (494 m) | +12 s | 62 s | 31.5 m/s | 6 (0.92x) | 16 | Night / Cyber Dusk / Synthwave Drive | 34.0 s | 29.1 s | 25.7 s | 23.5 s |
| 2 | Solar Sprint | 2135 m | 2 | 4270 m | 24 s | 4 (427 m) | +11 s | 112 s | 37.9 m/s | 8 (1.08x) | 18 | Day / Amber Horizon / Turbo Pulse | 72.3 s | 61.9 s | 54.7 s | 50.2 s |
| 3 | Midnight Apex | 2107 m | 2 | 4214 m | 22 s | 4 (421 m) | +10 s | 102 s | 41.1 m/s | 10 (1.22x) | 20 | Night / Tokyo Rain / Midnight Bass | 71.3 s | 61.1 s | 54.0 s | 49.5 s |
| 4 | Rainline Express | 2813 m | 2 | 5626 m | 24 s | 4 (563 m) | +11 s | 112 s | 50.0 m/s | 10 (1.26x) | 22 | Night / Tokyo Rain / Tokyo Rain | 94.9 s | 81.2 s | 71.9 s | 65.9 s |
| 5 | Chrome Viaduct | 2819 m | 2 | 5638 m | 22 s | 5 (470 m) | +9 s | 112 s | 50.1 m/s | 12 (1.32x) | 20 | Dawn / Noir Chrome / Midnight Bass | 95.1 s | 81.4 s | 72.1 s | 66.1 s |
| 6 | Apex Grand Circuit | 3273 m | 3 | 9819 m | 24 s | 5 (546 m) | +10 s | 174 s | 56.3 m/s | 14 (1.40x) | 26 | Night / Cyber Dusk / Turbo Pulse | 164.8 s | 141.1 s | 125.0 s | 114.7 s |

*Every track retains a `>= 9.2s` Bronze safety cushion against `Total Budget` while escalating required minimum pace monotonically from `31.5 m/s` to `56.3 m/s`.*

### Planned `Tuning.kt` Additions (Additive Only, Keep Existing Constants Intact)
- `COUNTDOWN_DURATION_SEC = 2.4f`, `LAUNCH_WINDOW_EARLY = -0.20f`, `LAUNCH_WINDOW_LATE = 0.25f`, `LAUNCH_SPEED_IMPULSE = 16f`, `LAUNCH_NITRO_BONUS = 20f`
- `NEAR_MISS_LONG_RANGE = 5.2f`, `NEAR_MISS_LAT_MIN = 2.15f`, `NEAR_MISS_LAT_MAX = 3.95f`, `NEAR_MISS_MIN_SPEED = 52f`, `SCORE_NEAR_MISS = 200`, `COMBO_DECAY_SEC = 4.5f`, `COMBO_MAX_MULT = 5`
- `DRAFT_MIN_DIST = 6f`, `DRAFT_MAX_DIST = 32f`, `DRAFT_LAT_TOLERANCE = 1.85f`, `DRAFT_SPEED_BONUS = 6.5f`, `DRAFT_NITRO_PER_SEC = 9.5f`
- `SCORE_CLEAN_LAP = 500`, `RECOVERY_INVULN_SEC = 0.95f`, `RIVAL_TELEGRAPH_SEC = 0.65f`

### Post-Launch Expansion Ideas (v1.1+)
- Mirror-track variants (reversed spline traversal) doubling circuit variety with near-zero binary cost.
- Optional Daily Time-Trial Seed (deterministic offline calendar seed selecting a circuit + LUT + weather combo with local calendar streak tracking, still zero `INTERNET` permission).

---

## 8. Persistence, Audio, Visual Polish & HappyPuppyApps Quality Bar

### Local-First Atomic Save Schema (`SaveManager.kt`)
Stored locally via libGDX `Preferences` / atomic JSON file write (write temp -> flush -> rename; read wrapped in safe defaults so missing/corrupt data never crashes):
- `schemaVersion: Int = 1`
- `onboardingSeen: Boolean = false`
- `settings`: `masterMuted`, `musicVolume (0.85f)`, `sfxVolume (0.90f)`, `defaultRadioStation`, `controlLayout`, `steerSensitivity`, `swapControls`, `hapticsEnabled (true)`, `qualityTier`, `colorGradeOverride`, `reducedMotion (false)`, `reducedShake (false)`, `reducedChromaticAberration (false)`, `showTelemetry (false)`, `inspectorEnabled (false)`
- `trackProgress: Map<String, TrackRecord>`: `unlocked`, `bestMedal`, `bestTimeSec`, `bestLapSec`, `bestScore`
- `ghosts: Map<String, GhostReplay>`: compact 10 Hz sample arrays per track
- `endless`: `bestDistanceM`, `bestScore`
- `stats`: `totalDistanceM`, `totalRaces`, `totalNearMisses`, `totalCleanLaps`, `totalPerfectLaunches`
- `garage`: `unlockedPaintIds`, `unlockedGlowIds`, `unlockedRimIds`, `unlockedLutIds`, `equippedPaintId`, `equippedGlowId`, `equippedRimId`

### Audio & Haptics Expansion
- Independent `musicVolume` and `sfxVolume` gains in `SoundEngine.kt` & `RadioSynth.kt` (still respecting `MIX_CEILING = 0.36f`).
- New procedural 22050 Hz mono PCM SFX: UI tap/confirm/back, 3-2-1-GO lights, perfect launch roar, continuous drift tire hiss, near-miss whoosh, slipstream wind shimmer, medal-reveal chimes.
- Pause audio behavior: smooth fade-out of engine hum + gentle low-pass/duck on radio when `PAUSED` (or full pause on Android `onPause()`). Cap concurrent identical SFX (`<= 8` streams, `40-60ms` cooldown).
- Toggleable haptics (`VibrationEffect` API 26+) for boosts, checkpoints, collisions, near-misses, and 3-2-1-GO, strictly gated on `hapticsEnabled`.

### Visual, Performance & Quality Bar Checklist
- **Hot-Path Allocation Cleanup (Repo Audit Findings):**
  - Remove per-frame `Color(...)`, `booleanArrayOf(...)`, `arrayOf(...)`, and `String.format` allocations in `HudOverlay.kt` (lines 455-558) by caching `Color` constants, reusable `StringBuilder` buffers, and throttling telemetry text refresh to ~4 Hz.
  - Remove per-frame `Vector3()` (`updateCamera`), `arrayOf(...)` (`renderWorldObjects`), and `floatArrayOf(...)` (`renderVolumetricCones`) allocations in `NeonApexRenderer.kt`.
- **Touch Targets & 3-Tier Icon Matrix:** Fix existing `44f` inspector rows in `HudOverlay.kt` to `>= 48f`. Keep all HUD/modal controls `>= 48` virtual units (`>= 50` recommended for icons) with `>= 8` spacing, crisp vector glyphs via `ShapeRenderer`, and pure-Kotlin `NeonApexUiControls.kt` verified by `UiIconControlsTest.kt`.
- **Daytime Contrast Polish:** Verify WCAG `>= 4.5:1` text and `>= 3.0:1` UI component contrast on bright daytime `Solar Sprint` by darkening HUD pill opacity (`0.84-0.88` alpha) and strengthening border accents when `dayFactor > 0.5f`.
- **Quality Tiers:** Wire `Battery` (reflections off / single-pass bloom / no god rays), `Balanced` (quarter-res reflections / 16-sample rays / dual bloom), and `Ultra` (full 6-pillar pipeline) with graceful `RGBA8888` fallback when `RGBA16F` is unavailable.
- **Compliance & Store Readiness:** Zero `INTERNET` permission, minimal JNI-only `app/proguard-rules.pro` (`noOptimizationPercentage < 15%`, `noShrinkingPercentage < 15%`), 16 KB ELF alignment on all `.so` libs, API 35+ edge-to-edge `values-v35/styles.xml`, adaptive + monochrome launcher icon refresh, `1024x500` feature graphic with Happy Puppy mascot, real active gameplay screenshots alongside menus, and live HTTPS GitHub Pages privacy policy.
