package com.happypuppy.neonapex.sim

enum class ColorGradePreset(val label: String, val isBonus: Boolean = false) {
    CYBER_DUSK("Cyber Dusk"),
    TOKYO_RAIN("Tokyo Rain"),
    AMBER_HORIZON("Amber Horizon"),
    NOIR_CHROME("Noir Chrome"),
    EMERALD_MIDNIGHT("Emerald Midnight", isBonus = true),
    CHROME_DAWN("Chrome Dawn", isBonus = true),
    ;

    fun next(): ColorGradePreset {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    fun nextUnlocked(unlockedLutIds: Set<String>): ColorGradePreset {
        val all = entries
        for (step in 1..all.size) {
            val candidate = all[(ordinal + step) % all.size]
            if (GarageCatalog.isLutUnlocked(candidate, unlockedLutIds)) {
                return candidate
            }
        }
        return CYBER_DUSK
    }
}

enum class CameraMode(val label: String) {
    CHASE("Chase"),
    BUMPER("Bumper"),
    CINEMATIC("Orbit"),
    ;

    fun next(): CameraMode {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class RadioStation(
    val label: String,
    val shortLabel: String,
    val bpm: Int,
) {
    SYNTHWAVE_DRIVE("Synthwave Drive", "SYNTH", 118),
    TOKYO_RAIN("Tokyo Rain", "TOKYO", 96),
    TURBO_PULSE("Turbo Pulse", "TURBO", 134),
    MIDNIGHT_BASS("Midnight Bass", "BASS", 108),
    OFF("Off", "OFF", 0),
    ;

    val isMusic: Boolean
        get() = this != OFF

    fun next(): RadioStation {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

data class RenderConfig(
    var proceduralInstancing: Boolean = true,
    var pbrTextures: Boolean = true,
    var planarReflections: Boolean = true,
    var emissiveBloom: Boolean = true,
    var volumetricLight: Boolean = true,
    var colorGrading: Boolean = true,
    var gradePreset: ColorGradePreset = ColorGradePreset.CYBER_DUSK,
    var cameraMode: CameraMode = CameraMode.CHASE,
    var radioStation: RadioStation = RadioStation.SYNTHWAVE_DRIVE,
    var defaultRadioStation: RadioStation = RadioStation.SYNTHWAVE_DRIVE,
    var musicVolume: Float = SettingsBounds.DEFAULT_MUSIC_VOLUME,
    var sfxVolume: Float = SettingsBounds.DEFAULT_SFX_VOLUME,
    var controlLayout: ControlLayout = ControlLayout.TOUCH_BUTTONS,
    var steerSensitivity: SteerSensitivity = SteerSensitivity.MEDIUM,
    var swapControls: Boolean = false,
    var hapticsEnabled: Boolean = true,
    var qualityTier: QualityTier = QualityTier.BALANCED,
    var colorGradeOverride: ColorGradeOverride = ColorGradeOverride.TRACK_DEFAULT,
    var autopilot: Boolean = false,
    var daytime: Boolean = false,
    var dayFactor: Float = 0f,
    var muted: Boolean = false,
    var inspectorEnabled: Boolean = false,
    var showTelemetry: Boolean = false,
    var gameMode: GameMode = GameMode.ARCADE_TOUR,
    var showcaseMode: Boolean = false,
    var carAppearance: CarAppearance = CarAppearance(),
    var unlockedLutIds: Set<String> = emptySet(),
    var reducedMotion: Boolean = false,
    var reducedShake: Boolean = false,
    var reducedChromaticAberration: Boolean = false,
) {
    val showDebugChrome: Boolean
        get() = inspectorEnabled || showcaseMode || gameMode == GameMode.PIPELINE_SHOWCASE

    /**
     * Applies persisted or previewed Garage cosmetic selections onto the active renderer config.
     */
    fun applyGarageSelection(garage: GarageSave) {
        carAppearance = GarageCatalog.resolveAppearance(garage)
        unlockedLutIds = garage.unlockedLutIds
    }

    /**
     * Applies a specific cosmetic combination (for live Garage turntable previewing).
     */
    fun previewGarageColors(paintId: String, glowId: String, rimId: String) {
        carAppearance = GarageCatalog.resolveAppearance(paintId, glowId, rimId)
    }

    /**
     * Applies a graphics quality tier to the active rendering feature flags.
     */
    fun applyQualityTier(tier: QualityTier) {
        qualityTier = tier
        planarReflections = tier.reflectionsEnabled
        emissiveBloom = tier.bloomEnabled
        volumetricLight = tier.volumetricEnabled
    }

    /**
     * Resolves the effective color-grading preset for a track given the current override setting.
     */
    fun effectiveGradePreset(trackDefault: ColorGradePreset): ColorGradePreset =
        colorGradeOverride.resolveFor(trackDefault)

    fun clampVolumes() {
        musicVolume = SettingsBounds.clampVolume(musicVolume)
        sfxVolume = SettingsBounds.clampVolume(sfxVolume)
    }

    fun enabledPillarCount(): Int {
        var c = 0
        if (proceduralInstancing) c++
        if (pbrTextures) c++
        if (planarReflections) c++
        if (emissiveBloom) c++
        if (volumetricLight) c++
        if (colorGrading) c++
        return c
    }
}

data class FrameTelemetry(
    var fps: Int = 60,
    var drawCalls: Int = 0,
    var instancedObjects: Int = 0,
    var glesVersion: String = "GLES 3.0",
    var hdrFormat: String = "RGBA16F",
)
