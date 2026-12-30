package com.happypuppy.neonapex.sim

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Playable control schemes for Neon Apex.
 * Only fully implemented and playable schemes are exposed.
 *
 * [EDGE_STEER] intentionally occupies ordinal 0 so legacy ordinal-based Preferences migrate
 * cleanly to the new split-edge default.
 */
enum class ControlLayout(val label: String, val shortLabel: String) {
    EDGE_STEER("Edge Steer", "EDGE"),
    DRAG_SLIDER("Drag Slider", "SLIDER"),
    ;

    fun next(): ControlLayout {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class SteerSensitivity(
    val label: String,
    val shortLabel: String,
    val multiplier: Float,
) {
    LOW("Low", "LOW", 0.75f),
    MEDIUM("Medium", "MED", 1.0f),
    HIGH("High", "HIGH", 1.30f),
    ;

    fun next(): SteerSensitivity {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class QualityTier(
    val label: String,
    val shortLabel: String,
    val reflectionScaleDivisor: Int,
    val reflectionsEnabled: Boolean,
    val bloomEnabled: Boolean,
    val dualBloom: Boolean,
    val wideBloomBlurPairs: Int,
    val volumetricEnabled: Boolean,
    val headlightConesEnabled: Boolean,
    val streetlampConesEnabled: Boolean,
    val godRaysEnabled: Boolean,
    val volumetricSamples: Int,
) {
    BATTERY(
        label = "Battery",
        shortLabel = "BATTERY",
        reflectionScaleDivisor = 0,
        reflectionsEnabled = false,
        bloomEnabled = true,
        dualBloom = false,
        wideBloomBlurPairs = 0,
        volumetricEnabled = true,
        headlightConesEnabled = true,
        streetlampConesEnabled = false,
        godRaysEnabled = false,
        volumetricSamples = 0,
    ),
    BALANCED(
        label = "Balanced",
        shortLabel = "BALANCED",
        reflectionScaleDivisor = 4,
        reflectionsEnabled = true,
        bloomEnabled = true,
        dualBloom = true,
        wideBloomBlurPairs = 1,
        volumetricEnabled = true,
        headlightConesEnabled = true,
        streetlampConesEnabled = false,
        godRaysEnabled = true,
        volumetricSamples = 16,
    ),
    ULTRA(
        label = "Ultra",
        shortLabel = "ULTRA",
        reflectionScaleDivisor = 2,
        reflectionsEnabled = true,
        bloomEnabled = true,
        dualBloom = true,
        wideBloomBlurPairs = 2,
        volumetricEnabled = true,
        headlightConesEnabled = true,
        streetlampConesEnabled = true,
        godRaysEnabled = true,
        volumetricSamples = 32,
    ),
    ;

    fun next(): QualityTier {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }
}

enum class ColorGradeOverride(val label: String, val shortLabel: String, val isBonus: Boolean = false) {
    TRACK_DEFAULT("Track Default", "TRACK"),
    CYBER_DUSK("Cyber Dusk", "CYBER"),
    TOKYO_RAIN("Tokyo Rain", "TOKYO"),
    AMBER_HORIZON("Amber Horizon", "AMBER"),
    NOIR_CHROME("Noir Chrome", "NOIR"),
    EMERALD_MIDNIGHT("Emerald Midnight", "EMERALD", isBonus = true),
    CHROME_DAWN("Chrome Dawn", "CHROME", isBonus = true),
    ;

    fun toPresetOrNull(): ColorGradePreset? = when (this) {
        TRACK_DEFAULT -> null
        CYBER_DUSK -> ColorGradePreset.CYBER_DUSK
        TOKYO_RAIN -> ColorGradePreset.TOKYO_RAIN
        AMBER_HORIZON -> ColorGradePreset.AMBER_HORIZON
        NOIR_CHROME -> ColorGradePreset.NOIR_CHROME
        EMERALD_MIDNIGHT -> ColorGradePreset.EMERALD_MIDNIGHT
        CHROME_DAWN -> ColorGradePreset.CHROME_DAWN
    }

    fun resolveFor(trackDefault: ColorGradePreset): ColorGradePreset =
        toPresetOrNull() ?: trackDefault

    fun next(): ColorGradeOverride {
        val all = entries
        return all[(ordinal + 1) % all.size]
    }

    fun nextUnlocked(unlockedLutIds: Set<String>): ColorGradeOverride {
        val all = entries
        for (step in 1..all.size) {
            val candidate = all[(ordinal + step) % all.size]
            val preset = candidate.toPresetOrNull()
            if (preset == null || GarageCatalog.isLutUnlocked(preset, unlockedLutIds)) {
                return candidate
            }
        }
        return TRACK_DEFAULT
    }
}

enum class HapticKind {
    TAP,
    BOOST,
    CHECKPOINT,
    COLLISION,
    NEAR_MISS,
    COUNTDOWN,
}

/**
 * Runtime build metadata resolved from Android PackageManager in AndroidLauncher.
 * Avoids any hardcoded version string in UI code.
 */
data class AppBuildInfo(
    val versionName: String,
    val versionCode: Long,
) {
    val formattedVersion: String
        get() = "v$versionName ($versionCode)"

    companion object {
        val UNKNOWN = AppBuildInfo(versionName = "dev", versionCode = 0L)
    }
}

/**
 * Pure-Kotlin screen-space pixel rectangle for Android system gesture exclusion
 * (zero android.* imports in :core).
 */
data class GestureExclusionRect(
    val leftPx: Int,
    val topPx: Int,
    val rightPx: Int,
    val bottomPx: Int,
)

/**
 * Platform-side bridges wired from AndroidLauncher (zero android.* imports in :core).
 */
class PlatformCallbacks(
    val onExitRequested: () -> Unit = {},
    val onOpenPrivacyPolicy: () -> Unit = {},
    val onRateApp: () -> Unit = {},
    val onVibrate: (HapticKind) -> Unit = {},
    val onGestureExclusionChanged: (List<GestureExclusionRect>) -> Unit = {},
)

object SettingsBounds {
    const val DEFAULT_MUSIC_VOLUME = 0.85f
    const val DEFAULT_SFX_VOLUME = 0.90f
    const val MIN_VOLUME = 0f
    const val MAX_VOLUME = 1f
    const val VOLUME_STEP = 0.05f
    const val DRAG_SLIDER_DEADZONE = 0.12f

    fun clampVolume(value: Float): Float {
        if (value.isNaN()) return DEFAULT_MUSIC_VOLUME
        return value.coerceIn(MIN_VOLUME, MAX_VOLUME)
    }

    fun stepVolume(current: Float, deltaSteps: Int): Float {
        val stepped = current + deltaSteps * VOLUME_STEP
        val rounded = (stepped * 20f).roundToInt() / 20f
        return rounded.coerceIn(MIN_VOLUME, MAX_VOLUME)
    }

    fun volumePercent(value: Float): Int = (clampVolume(value) * 100f).roundToInt()
}

/**
 * Pure-Kotlin steering control mapping for both Touch Buttons and Drag Slider layouts.
 */
object SteerInputMapper {
    fun mapButtons(leftHeld: Boolean, rightHeld: Boolean): Float =
        (if (rightHeld) 1f else 0f) - (if (leftHeld) 1f else 0f)

    /**
     * Maps a touch X position inside a horizontal slider track [trackLeft, trackLeft + trackWidth]
     * to a clamped analog steering value in [-1f, +1f] with a centered deadzone.
     */
    fun mapDragSlider(
        touchX: Float,
        trackLeft: Float,
        trackWidth: Float,
        deadzone: Float = SettingsBounds.DRAG_SLIDER_DEADZONE,
    ): Float {
        if (trackWidth <= 0.001f || touchX.isNaN()) return 0f
        val half = trackWidth * 0.5f
        val center = trackLeft + half
        val norm = ((touchX - center) / half).coerceIn(-1f, 1f)
        val absNorm = abs(norm)
        val dz = deadzone.coerceIn(0f, 0.45f)
        if (absNorm <= dz) return 0f
        val rescaled = (absNorm - dz) / (1f - dz)
        return (if (norm < 0f) -rescaled else rescaled).coerceIn(-1f, 1f)
    }

    fun applySensitivity(rawSteer: Float, sensitivity: SteerSensitivity): Float =
        (rawSteer * sensitivity.multiplier).coerceIn(-1.5f, 1.5f)

    /**
     * Maps split left/right edge touch-zone steering (including outer cutout bezel forgiveness)
     * in [ControlLayout.EDGE_STEER] mode. Returns -1f (left), +1f (right), or 0f (center dead area).
     */
    fun mapEdgeTouchSteer(
        tx: Float,
        ty: Float,
        safeBottom: Float,
        safeHeight: Float,
        leftZoneRight: Float,
        rightZoneLeft: Float,
    ): Float {
        val steerMaxY = safeBottom + safeHeight * 0.55f
        if (ty < 0f || ty > steerMaxY) return 0f
        return when {
            tx <= leftZoneRight -> -1f
            tx >= rightZoneLeft -> 1f
            else -> 0f
        }
    }

    /**
     * Maps fallback touch-zone steering on the steering half of the safe viewport,
     * mirroring cleanly when [swapControls] is enabled for left-handed play.
     */
    fun mapFallbackTouchSteer(
        tx: Float,
        ty: Float,
        safeLeft: Float,
        safeRight: Float,
        safeBottom: Float,
        safeHeight: Float,
        swapControls: Boolean,
    ): Float {
        val steerMaxY = safeBottom + safeHeight * 0.55f
        if (ty > steerMaxY) return 0f
        val safeWidth = safeRight - safeLeft
        return if (!swapControls) {
            val splitLeft = safeLeft + safeWidth * 0.22f
            val splitRight = safeLeft + safeWidth * 0.44f
            when {
                tx in safeLeft..splitLeft -> -1f
                tx in splitLeft..splitRight -> 1f
                else -> 0f
            }
        } else {
            val splitLeft = safeRight - safeWidth * 0.44f
            val splitRight = safeRight - safeWidth * 0.22f
            when {
                tx in splitLeft..splitRight -> -1f
                tx in splitRight..safeRight -> 1f
                else -> 0f
            }
        }
    }
}

/**
 * Pure-Kotlin progression gating for Track Select.
 * Track 1 (index 0) is always unlocked. Every subsequent track requires clearing the previous track
 * with Bronze or better.
 */
object TrackUnlockRules {
    fun isUnlocked(levelIndex: Int, clearedLevelIndices: Set<Int>): Boolean {
        if (levelIndex <= 0) return true
        return clearedLevelIndices.contains(levelIndex - 1)
    }

    fun isUnlockedByMedals(levelIndex: Int, medalsByIndex: Map<Int, MedalTier>): Boolean {
        if (levelIndex <= 0) return true
        return medalsByIndex[levelIndex - 1]?.qualifiesForUnlock == true
    }

    fun unlockRequirementText(level: LevelDefinition, levels: List<LevelDefinition> = Levels.all): String {
        if (level.index <= 0) return "UNLOCKED"
        val prev = levels.getOrNull(level.index - 1)
        return if (prev != null) {
            "Clear ${prev.name} to unlock"
        } else {
            "Clear previous track"
        }
    }

    fun unlockedCount(levels: List<LevelDefinition>, clearedLevelIndices: Set<Int>): Int {
        var count = 0
        for (level in levels) {
            if (isUnlocked(level.index, clearedLevelIndices)) count++
        }
        return count
    }
}

/**
 * Precomputed normalized 2D polyline extracted directly from a closed [TrackSpline].
 * Coordinates are stored in unit [0..1] box preserving exact world aspect ratio,
 * so any card rect can draw an accurate non-clipped minimap with zero per-frame allocations.
 */
class TrackMinimapGeometry(
    val levelIndex: Int,
    /** Interleaved normalized x, y pairs in [0..1] relative to the fitted minimap square. */
    val normCoords: FloatArray,
    val pointCount: Int,
    /** Normalized start/finish tick segment (x0, y0, x1, y1) perpendicular to track start. */
    val startTick: FloatArray,
    /** Normalized aspect ratio (worldWidth / worldHeight). */
    val worldAspect: Float,
) {
    /**
     * Writes screen-space minimap points into [outCoords] (length >= pointCount * 2)
     * strictly fitted inside the given rectangle with [padding] margin on all sides.
     */
    fun fitInto(
        rectX: Float,
        rectY: Float,
        rectW: Float,
        rectH: Float,
        padding: Float,
        outCoords: FloatArray,
        outStartTick: FloatArray,
    ) {
        val availW = (rectW - padding * 2f).coerceAtLeast(1f)
        val availH = (rectH - padding * 2f).coerceAtLeast(1f)
        val drawScale = min(availW, availH)
        val ox = rectX + padding + (availW - drawScale) * 0.5f
        val oy = rectY + padding + (availH - drawScale) * 0.5f

        for (i in 0 until pointCount) {
            val idx = i * 2
            outCoords[idx] = ox + normCoords[idx] * drawScale
            outCoords[idx + 1] = oy + normCoords[idx + 1] * drawScale
        }
        outStartTick[0] = ox + startTick[0] * drawScale
        outStartTick[1] = oy + startTick[1] * drawScale
        outStartTick[2] = ox + startTick[2] * drawScale
        outStartTick[3] = oy + startTick[3] * drawScale
    }

    companion object {
        const val DEFAULT_SAMPLE_COUNT = 96

        fun fromLevel(
            level: LevelDefinition,
            sampleCount: Int = DEFAULT_SAMPLE_COUNT,
        ): TrackMinimapGeometry = fromSpline(level.index, TrackSpline(level.controlPoints), sampleCount)

        fun fromSpline(
            levelIndex: Int,
            spline: TrackSpline,
            sampleCount: Int = DEFAULT_SAMPLE_COUNT,
        ): TrackMinimapGeometry {
            val n = sampleCount.coerceAtLeast(16)
            val rawX = FloatArray(n)
            val rawY = FloatArray(n)
            val tp = MutableTrackPoint()

            var minX = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY
            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY

            for (i in 0 until n) {
                val dist = (i.toFloat() / n) * spline.totalLength
                spline.sampleInto(dist, tp)
                // Map top-down world (x, z) to Y-up screen (x, -z) so north/forward is up.
                val wx = tp.x
                val wy = -tp.z
                rawX[i] = wx
                rawY[i] = wy
                if (wx < minX) minX = wx
                if (wx > maxX) maxX = wx
                if (wy < minY) minY = wy
                if (wy > maxY) maxY = wy
            }

            val spanX = (maxX - minX).coerceAtLeast(1e-3f)
            val spanY = (maxY - minY).coerceAtLeast(1e-3f)
            val maxSpan = max(spanX, spanY)
            // Center the smaller axis inside the unit [0..1] square to preserve exact proportions.
            val padX = (maxSpan - spanX) * 0.5f
            val padY = (maxSpan - spanY) * 0.5f

            val norm = FloatArray(n * 2)
            for (i in 0 until n) {
                norm[i * 2] = ((rawX[i] - minX + padX) / maxSpan).coerceIn(0f, 1f)
                norm[i * 2 + 1] = ((rawY[i] - minY + padY) / maxSpan).coerceIn(0f, 1f)
            }

            // Compute start/finish tick perpendicular to tangent at d = 0.
            spline.sampleInto(0f, tp)
            val sx = ((tp.x - minX + padX) / maxSpan).coerceIn(0f, 1f)
            val sy = ((-tp.z - minY + padY) / maxSpan).coerceIn(0f, 1f)
            val rx = tp.rightX
            val ry = -tp.rightZ
            val tickHalf = 0.055f
            val tick = floatArrayOf(
                (sx - rx * tickHalf).coerceIn(0f, 1f),
                (sy - ry * tickHalf).coerceIn(0f, 1f),
                (sx + rx * tickHalf).coerceIn(0f, 1f),
                (sy + ry * tickHalf).coerceIn(0f, 1f),
            )

            return TrackMinimapGeometry(
                levelIndex = levelIndex,
                normCoords = norm,
                pointCount = n,
                startTick = tick,
                worldAspect = spanX / spanY,
            )
        }
    }
}
