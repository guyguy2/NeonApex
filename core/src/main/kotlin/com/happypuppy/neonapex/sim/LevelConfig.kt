package com.happypuppy.neonapex.sim

enum class TimeOfDay(val badgeLabel: String, val defaultDayFactor: Float) {
    NIGHT("NIGHT", 0.0f),
    DAWN("DAWN", 0.55f),
    DAY("DAY", 1.0f),
    ;

    val isDaytime: Boolean
        get() = this == DAY
}

/**
 * Atmosphere and skyline accents compatible with the flat y = 0 planar reflection constraint.
 */
enum class WeatherMood(
    val label: String,
    val rainIntensity: Float,
    val buildingDensityScale: Float,
    val gantryDensityScale: Float,
) {
    COASTAL_MIST(
        label = "Coastal Mist",
        rainIntensity = 0.35f,
        buildingDensityScale = 1.0f,
        gantryDensityScale = 1.0f,
    ),
    CLEAR_GLARE(
        label = "Afternoon Glare",
        rainIntensity = 0.0f,
        buildingDensityScale = 0.92f,
        gantryDensityScale = 0.92f,
    ),
    LIGHT_RAIN(
        label = "Wet Drizzle",
        rainIntensity = 0.85f,
        buildingDensityScale = 1.05f,
        gantryDensityScale = 1.05f,
    ),
    STORM_RAIN(
        label = "Rainline Storm",
        rainIntensity = 1.55f,
        buildingDensityScale = 1.0f,
        gantryDensityScale = 1.15f,
    ),
    DAWN_HAZE(
        label = "Overcast Dawn",
        rainIntensity = 0.25f,
        buildingDensityScale = 1.18f,
        gantryDensityScale = 1.18f,
    ),
    NEON_SKYLINE(
        label = "Neon Skyline",
        rainIntensity = 0.55f,
        buildingDensityScale = 1.25f,
        gantryDensityScale = 1.20f,
    ),
}

enum class MedalTier(val label: String) {
    NONE("FINISHER"),
    BRONZE("BRONZE"),
    SILVER("SILVER"),
    GOLD("GOLD"),
    APEX("APEX"),
    ;

    val qualifiesForUnlock: Boolean
        get() = ordinal >= BRONZE.ordinal

    companion object {
        fun max(a: MedalTier, b: MedalTier): MedalTier = if (b.ordinal > a.ordinal) b else a

        fun fromNameOrDefault(raw: String?, fallback: MedalTier = NONE): MedalTier {
            if (raw.isNullOrBlank()) return fallback
            return entries.firstOrNull { it.name.equals(raw.trim(), ignoreCase = true) } ?: fallback
        }
    }
}

data class MedalThresholds(
    val bronzeSec: Float,
    val silverSec: Float,
    val goldSec: Float,
    val apexSec: Float,
) {
    init {
        require(apexSec > 0f && apexSec < goldSec && goldSec < silverSec && silverSec < bronzeSec) {
            "Medal thresholds must satisfy 0 < apex < gold < silver < bronze: $this"
        }
    }

    fun evaluate(finishTimeSec: Float): MedalTier {
        if (!finishTimeSec.isFinite() || finishTimeSec <= 0f) return MedalTier.NONE
        return when {
            finishTimeSec <= apexSec -> MedalTier.APEX
            finishTimeSec <= goldSec -> MedalTier.GOLD
            finishTimeSec <= silverSec -> MedalTier.SILVER
            finishTimeSec <= bronzeSec -> MedalTier.BRONZE
            else -> MedalTier.NONE
        }
    }

    fun targetFor(tier: MedalTier): Float? = when (tier) {
        MedalTier.NONE -> null
        MedalTier.BRONZE -> bronzeSec
        MedalTier.SILVER -> silverSec
        MedalTier.GOLD -> goldSec
        MedalTier.APEX -> apexSec
    }

    companion object {
        fun forLevel(level: LevelDefinition): MedalThresholds = level.medalThresholds
    }
}

data class LevelDefinition(
    val index: Int,
    val id: String,
    val name: String,
    val controlPoints: List<Pair<Float, Float>>,
    val targetLaps: Int,
    val initialTimeSec: Float,
    val checkpointCount: Int,
    val checkpointBonusSec: Float,
    val rivalCount: Int,
    val rivalSpeedScale: Float,
    val boostPadCount: Int,
    val defaultDaytime: Boolean,
    val defaultPreset: ColorGradePreset,
    val timeOfDay: TimeOfDay = if (defaultDaytime) TimeOfDay.DAY else TimeOfDay.NIGHT,
    val defaultDayFactor: Float = timeOfDay.defaultDayFactor,
    val defaultRadioStation: RadioStation = RadioStation.SYNTHWAVE_DRIVE,
    val weatherMood: WeatherMood = if (defaultDaytime) WeatherMood.CLEAR_GLARE else WeatherMood.LIGHT_RAIN,
    val medalThresholds: MedalThresholds = MedalThresholds(
        bronzeSec = 60f,
        silverSec = 52f,
        goldSec = 45f,
        apexSec = 40f,
    ),
) {
    val totalTimeBudgetSec: Float
        get() = initialTimeSec + checkpointCount * targetLaps * checkpointBonusSec
}

object Levels {
    private val SOLAR_SPRINT_POINTS: List<Pair<Float, Float>> = listOf(
        0f to 0f,
        -15f to -165f,
        60f to -305f,
        210f to -345f,
        365f to -280f,
        505f to -345f,
        655f to -285f,
        700f to -130f,
        625f to 15f,
        480f to 75f,
        335f to 35f,
        210f to 120f,
        75f to 145f,
        -25f to 105f,
    )

    private val MIDNIGHT_APEX_POINTS: List<Pair<Float, Float>> = listOf(
        0f to 0f,
        0f to -210f,
        0f to -420f,
        70f to -545f,
        210f to -565f,
        320f to -465f,
        315f to -320f,
        215f to -220f,
        265f to -95f,
        345f to 35f,
        305f to 175f,
        185f to 235f,
        65f to 200f,
        -25f to 115f,
    )

    private val RAINLINE_EXPRESS_POINTS: List<Pair<Float, Float>> = listOf(
        0f to 0f,
        0f to -220f,
        -70f to -420f,
        -20f to -610f,
        140f to -700f,
        320f to -640f,
        430f to -480f,
        580f to -420f,
        720f to -300f,
        740f to -120f,
        610f to 30f,
        450f to 80f,
        350f to 220f,
        190f to 260f,
        40f to 170f,
    )

    private val CHROME_VIADUCT_POINTS: List<Pair<Float, Float>> = listOf(
        0f to 0f,
        -15f to -200f,
        40f to -400f,
        190f to -520f,
        370f to -520f,
        490f to -390f,
        450f to -230f,
        310f to -150f,
        360f to -10f,
        540f to 40f,
        650f to 180f,
        590f to 340f,
        420f to 400f,
        240f to 340f,
        120f to 230f,
        25f to 130f,
    )

    private val APEX_GRAND_CIRCUIT_POINTS: List<Pair<Float, Float>> = listOf(
        0f to 0f,
        0f to -260f,
        15f to -520f,
        120f to -720f,
        310f to -780f,
        510f to -710f,
        650f to -550f,
        790f to -430f,
        880f to -240f,
        820f to -40f,
        660f to 70f,
        560f to 220f,
        440f to 360f,
        260f to 390f,
        110f to 300f,
        -20f to 160f,
    )

    val all: List<LevelDefinition> = listOf(
        LevelDefinition(
            index = 0,
            id = "harbor_dusk",
            name = "Harbor Dusk",
            controlPoints = TrackSpline.DEFAULT_CONTROL_POINTS,
            targetLaps = 1,
            initialTimeSec = 26f,
            checkpointCount = 3,
            checkpointBonusSec = 12f,
            rivalCount = 6,
            rivalSpeedScale = 0.92f,
            boostPadCount = 16,
            defaultDaytime = false,
            defaultPreset = ColorGradePreset.CYBER_DUSK,
            timeOfDay = TimeOfDay.NIGHT,
            defaultDayFactor = 0.0f,
            defaultRadioStation = RadioStation.SYNTHWAVE_DRIVE,
            weatherMood = WeatherMood.COASTAL_MIST,
            medalThresholds = MedalThresholds(
                bronzeSec = 34.0f,
                silverSec = 29.1f,
                goldSec = 25.7f,
                apexSec = 23.5f,
            ),
        ),
        LevelDefinition(
            index = 1,
            id = "solar_sprint",
            name = "Solar Sprint",
            controlPoints = SOLAR_SPRINT_POINTS,
            targetLaps = 2,
            initialTimeSec = 24f,
            checkpointCount = 4,
            checkpointBonusSec = 11f,
            rivalCount = 8,
            rivalSpeedScale = 1.08f,
            boostPadCount = 18,
            defaultDaytime = true,
            defaultPreset = ColorGradePreset.AMBER_HORIZON,
            timeOfDay = TimeOfDay.DAY,
            defaultDayFactor = 1.0f,
            defaultRadioStation = RadioStation.TURBO_PULSE,
            weatherMood = WeatherMood.CLEAR_GLARE,
            medalThresholds = MedalThresholds(
                bronzeSec = 72.3f,
                silverSec = 61.9f,
                goldSec = 54.7f,
                apexSec = 50.2f,
            ),
        ),
        LevelDefinition(
            index = 2,
            id = "midnight_apex",
            name = "Midnight Apex",
            controlPoints = MIDNIGHT_APEX_POINTS,
            targetLaps = 2,
            initialTimeSec = 22f,
            checkpointCount = 4,
            checkpointBonusSec = 10f,
            rivalCount = 10,
            rivalSpeedScale = 1.22f,
            boostPadCount = 20,
            defaultDaytime = false,
            defaultPreset = ColorGradePreset.TOKYO_RAIN,
            timeOfDay = TimeOfDay.NIGHT,
            defaultDayFactor = 0.0f,
            defaultRadioStation = RadioStation.MIDNIGHT_BASS,
            weatherMood = WeatherMood.LIGHT_RAIN,
            medalThresholds = MedalThresholds(
                bronzeSec = 71.3f,
                silverSec = 61.1f,
                goldSec = 54.0f,
                apexSec = 49.5f,
            ),
        ),
        LevelDefinition(
            index = 3,
            id = "rainline_express",
            name = "Rainline Express",
            controlPoints = RAINLINE_EXPRESS_POINTS,
            targetLaps = 2,
            initialTimeSec = 24f,
            checkpointCount = 4,
            checkpointBonusSec = 11f,
            rivalCount = 10,
            rivalSpeedScale = 1.26f,
            boostPadCount = 22,
            defaultDaytime = false,
            defaultPreset = ColorGradePreset.TOKYO_RAIN,
            timeOfDay = TimeOfDay.NIGHT,
            defaultDayFactor = 0.0f,
            defaultRadioStation = RadioStation.TOKYO_RAIN,
            weatherMood = WeatherMood.STORM_RAIN,
            medalThresholds = MedalThresholds(
                bronzeSec = 94.9f,
                silverSec = 81.2f,
                goldSec = 71.9f,
                apexSec = 65.9f,
            ),
        ),
        LevelDefinition(
            index = 4,
            id = "chrome_viaduct",
            name = "Chrome Viaduct",
            controlPoints = CHROME_VIADUCT_POINTS,
            targetLaps = 2,
            initialTimeSec = 22f,
            checkpointCount = 5,
            checkpointBonusSec = 9f,
            rivalCount = 12,
            rivalSpeedScale = 1.32f,
            boostPadCount = 20,
            defaultDaytime = false,
            defaultPreset = ColorGradePreset.NOIR_CHROME,
            timeOfDay = TimeOfDay.DAWN,
            defaultDayFactor = 0.55f,
            defaultRadioStation = RadioStation.MIDNIGHT_BASS,
            weatherMood = WeatherMood.DAWN_HAZE,
            medalThresholds = MedalThresholds(
                bronzeSec = 95.1f,
                silverSec = 81.4f,
                goldSec = 72.1f,
                apexSec = 66.1f,
            ),
        ),
        LevelDefinition(
            index = 5,
            id = "apex_grand_circuit",
            name = "Apex Grand Circuit",
            controlPoints = APEX_GRAND_CIRCUIT_POINTS,
            targetLaps = 3,
            initialTimeSec = 24f,
            checkpointCount = 5,
            checkpointBonusSec = 10f,
            rivalCount = 14,
            rivalSpeedScale = 1.40f,
            boostPadCount = 26,
            defaultDaytime = false,
            defaultPreset = ColorGradePreset.CYBER_DUSK,
            timeOfDay = TimeOfDay.NIGHT,
            defaultDayFactor = 0.0f,
            defaultRadioStation = RadioStation.TURBO_PULSE,
            weatherMood = WeatherMood.NEON_SKYLINE,
            medalThresholds = MedalThresholds(
                bronzeSec = 164.8f,
                silverSec = 141.1f,
                goldSec = 125.0f,
                apexSec = 114.7f,
            ),
        ),
    )

    private val byIdMap: Map<String, LevelDefinition> = all.associateBy { it.id }

    fun byId(id: String): LevelDefinition? = byIdMap[id]

    fun byIndex(index: Int): LevelDefinition? = all.getOrNull(index)
}
