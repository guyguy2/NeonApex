# Neon Apex

Offline-first 3D arcade highway racer built with **LibGDX 1.14.2 (Kotlin)** and a custom **OpenGL ES 3.0 (`#version 300 es`)** 6-pillar rendering pipeline.

## Highlights

- **6-Circuit Arcade Tour:** *Harbor Dusk*, *Solar Sprint*, *Midnight Apex*, *Rainline Express*, *Chrome Viaduct*, and *Apex Grand Circuit*, each with a distinct closed-loop Catmull-Rom track, rival cadence, boost pad layout, time-of-day lighting, and Bronze/Silver/Gold/Apex medal thresholds.
- **4 Game Modes:** *Arcade Tour*, *Time Trial* (with local 10 Hz holographic Ghost Car replays), *Endless Highway* (escalating survival distance run), and *Pipeline Showcase* (interactive 6-pillar GLES 3.0 inspector).
- **Arcade Driving Depth:** `3-2-1-GO` launch boost window, drift-charged nitro, near-miss combo multipliers (`x1` to `x5`), slipstream drafting, clean-lap bonuses, telegraphed rival lane changes, and toggleable haptics.
- **Zero-IAP Earnable Garage:** Unlock clearcoat paints, underglow/taillight accents, rim glow styles, and bonus LUT filters solely through gameplay milestones.
- **Procedural Audio & Synthwave Radio:** Zero-asset Kotlin PCM synthesizer (`RadioSynth.kt`, `SoundEngine.kt`) with 4 looping stations (*Synthwave Drive*, *Tokyo Rain*, *Turbo Pulse*, *Midnight Bass*) plus *Off*, independent Music/SFX volume sliders, and pause ducking.
- **6-Pillar GLES 3.0 Pipeline:** Hardware instancing (`glDrawElementsInstanced`), procedural PBR materials with Cook-Torrance GGX shading, planar `y = 0` wet-asphalt reflections, dual-scale HDR emissive bloom, volumetric headlight cones + crepuscular rays, and 3D LUT color grading (`Battery` / `Balanced` / `Ultra` quality tiers).
- **Offline & Ad-Free:** Zero ads, zero IAP, zero tracking, zero `INTERNET` permission, and atomic local save persistence (`SaveManager.kt`).

## Documentation

- [docs/GAME_BRIEF.md](docs/GAME_BRIEF.md) - design brief, Keep/Avoid pins, screen specs, and parametric track/medal balance tables.
- [docs/ROADMAP.md](docs/ROADMAP.md) - phased POC-to-v1.0 roadmap and release verification gates.

## Build & Test

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleRelease :app:bundleRelease
```

## License

Licensed under the [MIT](LICENSE) License.
