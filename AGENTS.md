# Neon Apex - AGENTS.md

Repo-specific contract for **Neon Apex** (`com.happypuppy.neonapex`). Workspace rules in [../AGENTS.md](../AGENTS.md) and [../../AGENTS.md](../../AGENTS.md) also apply.

## Project
- **Package ID:** `com.happypuppy.neonapex` (`cicd/apps.json` alias: `neonapex`)
- **Stack:** libGDX `1.14.2` (Kotlin), multi-module `:core` (JVM 11) + `:app` (JVM 17, `minSdk = 26`, `compileSdk = 36`, `targetSdk = 36`)
- **Graphics & Orientation:** `sensorLandscape`, custom OpenGL ES 3.0 (`#version 300 es`) 6-pillar pipeline, safe-area `ExtendViewport`, zero `INTERNET` permission
- **Design Contract:** Read [docs/GAME_BRIEF.md](docs/GAME_BRIEF.md) and [docs/ROADMAP.md](docs/ROADMAP.md) before modifying gameplay, balance, audio, rendering, or UI.

## Keep / Avoid Pins (from `docs/GAME_BRIEF.md`)
- **Keep:** `sim/Tuning.kt` speed/drift/nitro envelope (`MAX_NORMAL_SPEED = 66f`, `MAX_BOOST_SPEED = 98f`, `DRIFT_STEER_MULTIPLIER = 1.38f`), flat `y = 0` Catmull-Rom plane for planar reflections, deterministic zero-asset PCM audio (`MUSIC_CEILING = 0.25f`, `MIX_CEILING = 0.36f`), pure-Kotlin `:core/.../sim/` boundary, and 6-pillar pipeline showcase access via Settings or Showcase mode.
- **Avoid:** Ads, IAP, analytics, `android.permission.INTERNET`, unwired settings, third-party racing/car/music trademarks, emojis, em dashes (`U+2014`), per-frame allocations in `render()`, and touch targets below `48` virtual units.

## Commands
Run Gradle with Android Studio's bundled JBR (or Adoptium JDK 21 at `/Users/guy/.gradle/jdks/eclipse_adoptium-21-aarch64-os_x.2/jdk-21.0.7+6/Contents/Home`):
```bash
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" \
  ./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease :app:bundleRelease
```
- Local CI: `/Users/guy/dev/android/cicd/scripts/local-ci.sh --app neonapex`
- Emulator verification: target `Pixel_10` explicitly with `-s emulator-5564` (or auto-picked free even port via `/Users/guy/dev/android/cicd/scripts/local-emulator-test.sh`; use `-read-only` for parallel instances). Never run bare `adb` or install test builds on physical phones.

## Architecture & Standards
- `:core` MUST have zero `android.*`, `androidx.*`, and `BuildConfig` imports.
- `core/src/main/kotlin/com/happypuppy/neonapex/sim/` MUST have zero `com.badlogic.gdx.*` imports so `:core:test` runs deterministically on the JVM.
- Keep `render()` allocation-free, re-enable `GL_BLEND` after `SpriteBatch.end()` before blended `ShapeRenderer` draws, recover cleanly from EGL context loss (`GlContextLifecycle`), and dispose all GPU/audio assets in `dispose()`.
- Follow [../common_ui/STANDARDS.md](../common_ui/STANDARDS.md) for 3-tier icon-first buttons (`>= 48` touch targets, `>= 8` gap), WCAG contrast (including daytime `Solar Sprint`), reduced motion, auto-pause on background, predictive Back, and modal input isolation.
- Keep minimal JNI-only `app/proguard-rules.pro` and API 35+ edge-to-edge theming in `app/src/main/res/values-v35/styles.xml`.

## Testing, Build & Release
- `:app:testDebugUnitTest` depends on `:core:test` and runs `R8AndEdgeToEdgeGuardTest` alongside all `:core` sim, spline, balance, audio, save, EGL lifecycle, quality-tier, and `UiIconControlsTest` suites.
- Release builds stay unsigned when no keystore is configured (never fall back to debug signing); override versions via `-PversionCode` / `-PversionName` (`VERSION_CODE` / `VERSION_NAME`) with clean semver `versionName` (`1.0.0`).
- Verify `BUNDLE-METADATA/com.android.tools/r8.json` (`noOptimizationPercentage < 15%`, `noShrinkingPercentage < 15%`), 16 KB ELF alignment (`align 2**14` or `2**16`) on all `lib/arm64-v8a/*.so`, and zero `INTERNET` permission.
