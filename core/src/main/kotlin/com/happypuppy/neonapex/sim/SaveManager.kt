package com.happypuppy.neonapex.sim

import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

enum class GarageCategory {
    PAINT,
    GLOW,
    RIM,
    LUT,
}

enum class SaveLoadStatus {
    OK,
    EMPTY_DEFAULT,
    MIGRATED,
    RECOVERED_FROM_BACKUP,
    FUTURE_SCHEMA_FALLBACK,
    CORRUPT_FALLBACK,
}

data class SavedSettings(
    val masterMuted: Boolean = false,
    val musicVolume: Float = SettingsBounds.DEFAULT_MUSIC_VOLUME,
    val sfxVolume: Float = SettingsBounds.DEFAULT_SFX_VOLUME,
    val defaultRadioStation: RadioStation = RadioStation.SYNTHWAVE_DRIVE,
    val radioStation: RadioStation = RadioStation.SYNTHWAVE_DRIVE,
    val controlLayout: ControlLayout = ControlLayout.TOUCH_BUTTONS,
    val steerSensitivity: SteerSensitivity = SteerSensitivity.MEDIUM,
    val swapControls: Boolean = false,
    val hapticsEnabled: Boolean = true,
    val qualityTier: QualityTier = QualityTier.BALANCED,
    val colorGradeOverride: ColorGradeOverride = ColorGradeOverride.TRACK_DEFAULT,
    val reducedMotion: Boolean = false,
    val reducedShake: Boolean = false,
    val reducedChromaticAberration: Boolean = false,
    val showTelemetry: Boolean = false,
    val inspectorEnabled: Boolean = false,
) {
    fun applyTo(config: RenderConfig) {
        config.muted = masterMuted
        config.musicVolume = SettingsBounds.clampVolume(musicVolume)
        config.sfxVolume = SettingsBounds.clampVolume(sfxVolume)
        config.defaultRadioStation = defaultRadioStation
        config.radioStation = radioStation
        config.controlLayout = controlLayout
        config.steerSensitivity = steerSensitivity
        config.swapControls = swapControls
        config.hapticsEnabled = hapticsEnabled
        config.applyQualityTier(qualityTier)
        config.colorGradeOverride = colorGradeOverride
        config.reducedMotion = reducedMotion
        config.reducedShake = reducedShake
        config.reducedChromaticAberration = reducedChromaticAberration
        config.showTelemetry = showTelemetry
        config.inspectorEnabled = inspectorEnabled
    }

    companion object {
        fun fromRenderConfig(config: RenderConfig): SavedSettings = SavedSettings(
            masterMuted = config.muted,
            musicVolume = SettingsBounds.clampVolume(config.musicVolume),
            sfxVolume = SettingsBounds.clampVolume(config.sfxVolume),
            defaultRadioStation = config.defaultRadioStation,
            radioStation = config.radioStation,
            controlLayout = config.controlLayout,
            steerSensitivity = config.steerSensitivity,
            swapControls = config.swapControls,
            hapticsEnabled = config.hapticsEnabled,
            qualityTier = config.qualityTier,
            colorGradeOverride = config.colorGradeOverride,
            reducedMotion = config.reducedMotion,
            reducedShake = config.reducedShake,
            reducedChromaticAberration = config.reducedChromaticAberration,
            showTelemetry = config.showTelemetry,
            inspectorEnabled = config.inspectorEnabled,
        )
    }
}

data class TrackRecord(
    val unlocked: Boolean = false,
    val bestMedal: MedalTier = MedalTier.NONE,
    val bestTimeSec: Float? = null,
    val bestLapSec: Float? = null,
    val bestScore: Int? = null,
) {
    val cleared: Boolean
        get() = bestMedal.qualifiesForUnlock
}

data class LifetimeStats(
    val totalDistanceM: Long = 0L,
    val totalRaces: Int = 0,
    val totalNearMisses: Int = 0,
    val totalCleanLaps: Int = 0,
    val totalPerfectLaunches: Int = 0,
)

data class EndlessRecord(
    val bestDistanceM: Int = 0,
    val bestScore: Int = 0,
)

data class GarageSave(
    val unlockedPaintIds: Set<String> = setOf(DEFAULT_PAINT_ID),
    val unlockedGlowIds: Set<String> = setOf(DEFAULT_GLOW_ID),
    val unlockedRimIds: Set<String> = setOf(DEFAULT_RIM_ID),
    val unlockedLutIds: Set<String> = emptySet(),
    val equippedPaintId: String = DEFAULT_PAINT_ID,
    val equippedGlowId: String = DEFAULT_GLOW_ID,
    val equippedRimId: String = DEFAULT_RIM_ID,
) {
    companion object {
        const val DEFAULT_PAINT_ID = "cyber_cyan"
        const val DEFAULT_GLOW_ID = "electric_cyan"
        const val DEFAULT_RIM_ID = "standard_cyan"
    }
}

data class SaveData(
    val schemaVersion: Int = SaveManager.CURRENT_SCHEMA_VERSION,
    val onboardingSeen: Boolean = false,
    val settings: SavedSettings = SavedSettings(),
    val trackProgress: Map<String, TrackRecord> = defaultTrackProgress(Levels.all),
    val ghosts: Map<String, GhostReplay> = emptyMap(),
    val timeTrialBestTimes: Map<String, Float> = emptyMap(),
    val stats: LifetimeStats = LifetimeStats(),
    val endless: EndlessRecord = EndlessRecord(),
    val garage: GarageSave = GarageSave(),
) {
    fun trackRecordFor(level: LevelDefinition): TrackRecord =
        trackProgress[level.id] ?: TrackRecord(unlocked = level.index == 0)

    fun ghostFor(level: LevelDefinition): GhostReplay? = ghosts[level.id]

    fun timeTrialBestTimeFor(level: LevelDefinition): Float? = timeTrialBestTimes[level.id]

    fun isTrackUnlocked(level: LevelDefinition): Boolean =
        level.index <= 0 || trackProgress[level.id]?.unlocked == true

    fun unlockedTrackCount(levels: List<LevelDefinition> = Levels.all): Int =
        levels.count { isTrackUnlocked(it) }

    companion object {
        fun defaultTrackProgress(levels: List<LevelDefinition> = Levels.all): Map<String, TrackRecord> {
            val map = LinkedHashMap<String, TrackRecord>(levels.size)
            for (lvl in levels) {
                map[lvl.id] = TrackRecord(unlocked = lvl.index == 0)
            }
            return map
        }

        fun default(levels: List<LevelDefinition> = Levels.all): SaveData = SaveData(
            schemaVersion = SaveManager.CURRENT_SCHEMA_VERSION,
            onboardingSeen = false,
            settings = SavedSettings(),
            trackProgress = defaultTrackProgress(levels),
            ghosts = emptyMap(),
            timeTrialBestTimes = emptyMap(),
            stats = LifetimeStats(),
            endless = EndlessRecord(),
            garage = GarageSave(),
        )
    }
}

data class SaveLoadResult(
    val data: SaveData,
    val status: SaveLoadStatus,
)

data class TrackClearOutcome(
    val levelIndex: Int,
    val levelId: String,
    val levelName: String,
    val medal: MedalTier,
    val previousBestMedal: MedalTier,
    val isNewBestTime: Boolean,
    val isNewBestLap: Boolean,
    val isNewBestScore: Boolean,
    val isNewBestMedal: Boolean,
    val unlockedNextTrackId: String?,
    val unlockedNextTrackName: String?,
    val newlyUnlockedGarageItems: List<String> = emptyList(),
) {
    val isNewBest: Boolean
        get() = isNewBestTime || isNewBestScore
}

data class TimeTrialOutcome(
    val levelId: String,
    val finishTimeSec: Float,
    val previousBestTimeSec: Float?,
    val isNewBestTime: Boolean,
    val ghostSaved: Boolean,
    val newlyUnlockedGarageItems: List<String> = emptyList(),
)

data class EndlessOutcome(
    val distanceM: Int,
    val score: Int,
    val isNewBestDistance: Boolean,
    val isNewBestScore: Boolean,
    val newlyUnlockedGarageItems: List<String> = emptyList(),
)

/**
 * Pure-Kotlin storage abstraction for atomic local persistence.
 * Zero android.* or com.badlogic.gdx.* imports.
 */
interface SaveStore {
    fun read(): String?
    fun readBackup(): String? = null
    fun write(payload: String): Boolean
    fun clear(): Boolean
}

class InMemorySaveStore(
    initialPayload: String? = null,
    initialBackup: String? = null,
) : SaveStore {
    var payload: String? = initialPayload
    var backup: String? = initialBackup
    var writeCount: Int = 0
        private set

    override fun read(): String? = payload

    override fun readBackup(): String? = backup

    override fun write(payload: String): Boolean {
        if (this.payload != null) {
            this.backup = this.payload
        }
        this.payload = payload
        writeCount++
        return true
    }

    override fun clear(): Boolean {
        payload = null
        backup = null
        return true
    }
}

/**
 * Local-first atomic file store using temp-file write + fsync + backup + atomic rename.
 */
class AtomicFileSaveStore(
    val targetFile: File,
) : SaveStore {
    val tempFile: File = File(targetFile.parentFile, "${targetFile.name}.tmp")
    val backupFile: File = File(targetFile.parentFile, "${targetFile.name}.bak")

    override fun read(): String? = readUtf8Safely(targetFile)

    override fun readBackup(): String? = readUtf8Safely(backupFile)

    override fun write(payload: String): Boolean {
        return try {
            targetFile.parentFile?.let { parent ->
                if (!parent.exists()) parent.mkdirs()
            }
            val bytes = payload.toByteArray(StandardCharsets.UTF_8)
            FileOutputStream(tempFile).use { fos ->
                fos.write(bytes)
                fos.flush()
                try {
                    fos.fd.sync()
                } catch (_: Exception) {
                    // Best-effort fsync on virtual filesystems.
                }
            }
            if (targetFile.exists() && targetFile.length() > 0L) {
                try {
                    Files.copy(
                        targetFile.toPath(),
                        backupFile.toPath(),
                        StandardCopyOption.REPLACE_EXISTING,
                    )
                } catch (_: Exception) {
                    // Best-effort backup copy.
                }
            }
            try {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(
                    tempFile.toPath(),
                    targetFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                )
            }
            true
        } catch (_: Exception) {
            try {
                if (tempFile.exists()) tempFile.delete()
            } catch (_: Exception) {
                // Ignore cleanup error.
            }
            false
        }
    }

    override fun clear(): Boolean {
        var ok = true
        for (f in arrayOf(targetFile, tempFile, backupFile)) {
            try {
                if (f.exists() && !f.delete()) {
                    ok = false
                }
            } catch (_: Exception) {
                ok = false
            }
        }
        return ok
    }

    private fun readUtf8Safely(file: File): String? {
        return try {
            if (!file.exists() || !file.isFile) return null
            val len = file.length()
            if (len <= 0L || len > MAX_SAVE_FILE_BYTES) return null
            file.readText(StandardCharsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val MAX_SAVE_FILE_BYTES = 2_097_152L // 2 MiB safety cap (fits 6 full ghosts comfortably)
    }
}

/**
 * Local-first, corrupt-safe, versioned save manager for Neon Apex.
 * Zero reflection (R8-safe), zero network permissions, zero PII.
 */
class SaveManager(
    private val store: SaveStore,
    private val levels: List<LevelDefinition> = Levels.all,
) {
    var current: SaveData = SaveData.default(levels)
        private set

    var lastLoadStatus: SaveLoadStatus = SaveLoadStatus.EMPTY_DEFAULT
        private set

    fun load(): SaveLoadResult {
        val raw = store.read()
        val primary = SaveJsonCodec.decode(raw, levels)

        val resolved = if (
            primary.status == SaveLoadStatus.CORRUPT_FALLBACK ||
            primary.status == SaveLoadStatus.EMPTY_DEFAULT
        ) {
            val backupRaw = store.readBackup()
            if (!backupRaw.isNullOrBlank()) {
                val backupDecoded = SaveJsonCodec.decode(backupRaw, levels)
                if (backupDecoded.status == SaveLoadStatus.OK || backupDecoded.status == SaveLoadStatus.MIGRATED) {
                    SaveLoadResult(backupDecoded.data, SaveLoadStatus.RECOVERED_FROM_BACKUP)
                } else {
                    primary
                }
            } else {
                primary
            }
        } else {
            primary
        }

        current = resolved.data
        lastLoadStatus = resolved.status
        return resolved
    }

    fun save(data: SaveData = current): Boolean {
        val normalized = SaveJsonCodec.normalize(data, levels)
        current = normalized
        val json = SaveJsonCodec.encode(normalized)
        return store.write(json)
    }

    fun updateSettings(config: RenderConfig): Boolean {
        val next = current.copy(settings = SavedSettings.fromRenderConfig(config))
        return save(next)
    }

    fun markOnboardingSeen(seen: Boolean = true): Boolean {
        if (current.onboardingSeen == seen) return true
        return save(current.copy(onboardingSeen = seen))
    }

    fun recordTrackClear(
        level: LevelDefinition,
        finishTimeSec: Float,
        bestLapSec: Float,
        totalScore: Int,
        distanceMeters: Float = 0f,
        nearMissCount: Int = 0,
        cleanLaps: Int = 0,
        perfectLaunchCount: Int = 0,
    ): TrackClearOutcome {
        val sanitizedTime = if (finishTimeSec.isFinite() && finishTimeSec > 0f) finishTimeSec else Float.MAX_VALUE
        val sanitizedLap = if (bestLapSec.isFinite() && bestLapSec > 0f) bestLapSec else null
        val sanitizedScore = totalScore.coerceAtLeast(0)

        val medal = level.medalThresholds.evaluate(sanitizedTime)
        val existing = current.trackRecordFor(level)

        val isNewBestTime = sanitizedTime < Float.MAX_VALUE &&
            (existing.bestTimeSec == null || sanitizedTime < existing.bestTimeSec)
        val isNewBestLap = sanitizedLap != null &&
            (existing.bestLapSec == null || sanitizedLap < existing.bestLapSec)
        val isNewBestScore = existing.bestScore == null || sanitizedScore > existing.bestScore
        val newBestMedal = MedalTier.max(existing.bestMedal, medal)
        val isNewBestMedal = newBestMedal.ordinal > existing.bestMedal.ordinal

        val updatedRecord = TrackRecord(
            unlocked = true,
            bestMedal = newBestMedal,
            bestTimeSec = if (isNewBestTime) sanitizedTime else existing.bestTimeSec,
            bestLapSec = if (isNewBestLap) sanitizedLap else existing.bestLapSec,
            bestScore = if (isNewBestScore) sanitizedScore else existing.bestScore,
        )

        val updatedProgress = LinkedHashMap(current.trackProgress)
        updatedProgress[level.id] = updatedRecord

        var unlockedNextId: String? = null
        var unlockedNextName: String? = null
        if (medal.qualifiesForUnlock) {
            val nextLevel = levels.getOrNull(level.index + 1)
            if (nextLevel != null) {
                val prevNext = updatedProgress[nextLevel.id] ?: TrackRecord(unlocked = false)
                if (!prevNext.unlocked) {
                    unlockedNextId = nextLevel.id
                    unlockedNextName = nextLevel.name
                }
                updatedProgress[nextLevel.id] = prevNext.copy(unlocked = true)
            }
        }

        val updatedStats = LifetimeStats(
            totalDistanceM = current.stats.totalDistanceM + max(0L, distanceMeters.toLong()),
            totalRaces = current.stats.totalRaces + 1,
            totalNearMisses = current.stats.totalNearMisses + max(0, nearMissCount),
            totalCleanLaps = current.stats.totalCleanLaps + max(0, cleanLaps),
            totalPerfectLaunches = current.stats.totalPerfectLaunches + max(0, perfectLaunchCount),
        )

        val candidateData = current.copy(
            trackProgress = updatedProgress,
            stats = updatedStats,
        )
        val unlockEval = GarageUnlockEvaluator.evaluate(candidateData, levels)
        save(candidateData.copy(garage = unlockEval.updatedGarage))

        return TrackClearOutcome(
            levelIndex = level.index,
            levelId = level.id,
            levelName = level.name,
            medal = medal,
            previousBestMedal = existing.bestMedal,
            isNewBestTime = isNewBestTime,
            isNewBestLap = isNewBestLap,
            isNewBestScore = isNewBestScore,
            isNewBestMedal = isNewBestMedal,
            unlockedNextTrackId = unlockedNextId,
            unlockedNextTrackName = unlockedNextName,
            newlyUnlockedGarageItems = unlockEval.newlyUnlocked.map { it.label },
        )
    }

    fun recordTimeTrialFinish(
        level: LevelDefinition,
        finishTimeSec: Float,
        bestLapSec: Float,
        ghostReplay: GhostReplay?,
        distanceMeters: Float = 0f,
        nearMissCount: Int = 0,
        cleanLaps: Int = 0,
        perfectLaunchCount: Int = 0,
    ): TimeTrialOutcome {
        val sanitizedTime = if (finishTimeSec.isFinite() && finishTimeSec > 0f) finishTimeSec else Float.MAX_VALUE
        val prevBest = current.timeTrialBestTimes[level.id]
        val isNewBest = sanitizedTime < Float.MAX_VALUE && (prevBest == null || sanitizedTime < prevBest)

        val updatedTtTimes = LinkedHashMap(current.timeTrialBestTimes)
        val updatedGhosts = LinkedHashMap(current.ghosts)
        var ghostSaved = false
        if (isNewBest) {
            updatedTtTimes[level.id] = sanitizedTime
            if (ghostReplay != null && ghostReplay.isValid) {
                updatedGhosts[level.id] = ghostReplay
                ghostSaved = true
            }
        } else if (updatedGhosts[level.id] == null && ghostReplay != null && ghostReplay.isValid) {
            updatedGhosts[level.id] = ghostReplay
            ghostSaved = true
        }

        val updatedProgress = LinkedHashMap(current.trackProgress)
        val sanitizedLap = if (bestLapSec.isFinite() && bestLapSec > 0f) bestLapSec else null
        if (sanitizedLap != null) {
            val existing = current.trackRecordFor(level)
            if (existing.bestLapSec == null || sanitizedLap < existing.bestLapSec) {
                updatedProgress[level.id] = existing.copy(bestLapSec = sanitizedLap)
            }
        }

        val updatedStats = LifetimeStats(
            totalDistanceM = current.stats.totalDistanceM + max(0L, distanceMeters.toLong()),
            totalRaces = current.stats.totalRaces + 1,
            totalNearMisses = current.stats.totalNearMisses + max(0, nearMissCount),
            totalCleanLaps = current.stats.totalCleanLaps + max(0, cleanLaps),
            totalPerfectLaunches = current.stats.totalPerfectLaunches + max(0, perfectLaunchCount),
        )

        val candidateData = current.copy(
            trackProgress = updatedProgress,
            ghosts = updatedGhosts,
            timeTrialBestTimes = updatedTtTimes,
            stats = updatedStats,
        )
        val unlockEval = GarageUnlockEvaluator.evaluate(candidateData, levels)
        save(candidateData.copy(garage = unlockEval.updatedGarage))

        return TimeTrialOutcome(
            levelId = level.id,
            finishTimeSec = sanitizedTime,
            previousBestTimeSec = prevBest,
            isNewBestTime = isNewBest,
            ghostSaved = ghostSaved,
            newlyUnlockedGarageItems = unlockEval.newlyUnlocked.map { it.label },
        )
    }

    fun recordTimeUp(
        level: LevelDefinition,
        distanceMeters: Float,
        bestLapSec: Float = 0f,
        nearMissCount: Int = 0,
        cleanLaps: Int = 0,
        perfectLaunchCount: Int = 0,
    ): Boolean {
        val sanitizedLap = if (bestLapSec.isFinite() && bestLapSec > 0f) bestLapSec else null
        val updatedProgress = LinkedHashMap(current.trackProgress)
        if (sanitizedLap != null) {
            val existing = current.trackRecordFor(level)
            if (existing.bestLapSec == null || sanitizedLap < existing.bestLapSec) {
                updatedProgress[level.id] = existing.copy(bestLapSec = sanitizedLap)
            }
        }
        val updatedStats = LifetimeStats(
            totalDistanceM = current.stats.totalDistanceM + max(0L, distanceMeters.toLong()),
            totalRaces = current.stats.totalRaces + 1,
            totalNearMisses = current.stats.totalNearMisses + max(0, nearMissCount),
            totalCleanLaps = current.stats.totalCleanLaps + max(0, cleanLaps),
            totalPerfectLaunches = current.stats.totalPerfectLaunches + max(0, perfectLaunchCount),
        )
        val candidateData = current.copy(
            trackProgress = updatedProgress,
            stats = updatedStats,
        )
        val unlockEval = GarageUnlockEvaluator.evaluate(candidateData, levels)
        return save(candidateData.copy(garage = unlockEval.updatedGarage))
    }

    fun recordEndlessRun(
        distanceM: Int,
        score: Int,
        nearMissCount: Int = 0,
        cleanLaps: Int = 0,
        perfectLaunchCount: Int = 0,
    ): Boolean = recordEndlessRunWithOutcome(
        distanceM = distanceM,
        score = score,
        nearMissCount = nearMissCount,
        cleanLaps = cleanLaps,
        perfectLaunchCount = perfectLaunchCount,
    ) != null

    fun recordEndlessRunWithOutcome(
        distanceM: Int,
        score: Int,
        nearMissCount: Int = 0,
        cleanLaps: Int = 0,
        perfectLaunchCount: Int = 0,
    ): EndlessOutcome? {
        val safeDist = max(0, distanceM)
        val safeScore = max(0, score)
        val isNewBestDist = safeDist > current.endless.bestDistanceM
        val isNewBestScore = safeScore > current.endless.bestScore
        val updatedEndless = EndlessRecord(
            bestDistanceM = max(current.endless.bestDistanceM, safeDist),
            bestScore = max(current.endless.bestScore, safeScore),
        )
        val updatedStats = current.stats.copy(
            totalDistanceM = current.stats.totalDistanceM + safeDist.toLong(),
            totalRaces = current.stats.totalRaces + 1,
            totalNearMisses = current.stats.totalNearMisses + max(0, nearMissCount),
            totalCleanLaps = current.stats.totalCleanLaps + max(0, cleanLaps),
            totalPerfectLaunches = current.stats.totalPerfectLaunches + max(0, perfectLaunchCount),
        )
        val candidateData = current.copy(
            endless = updatedEndless,
            stats = updatedStats,
        )
        val unlockEval = GarageUnlockEvaluator.evaluate(candidateData, levels)
        val ok = save(candidateData.copy(garage = unlockEval.updatedGarage))
        if (!ok) return null
        return EndlessOutcome(
            distanceM = safeDist,
            score = safeScore,
            isNewBestDistance = isNewBestDist,
            isNewBestScore = isNewBestScore,
            newlyUnlockedGarageItems = unlockEval.newlyUnlocked.map { it.label },
        )
    }

    fun evaluateGarageUnlocks(): List<GarageItem> {
        val result = GarageUnlockEvaluator.evaluate(current, levels)
        if (result.newlyUnlocked.isNotEmpty()) {
            save(current.copy(garage = result.updatedGarage))
        }
        return result.newlyUnlocked
    }

    fun unlockGarageItem(category: GarageCategory, itemId: String): Boolean {
        if (itemId.isBlank()) return false
        val g = current.garage
        val updated = when (category) {
            GarageCategory.PAINT -> g.copy(unlockedPaintIds = g.unlockedPaintIds + itemId)
            GarageCategory.GLOW -> g.copy(unlockedGlowIds = g.unlockedGlowIds + itemId)
            GarageCategory.RIM -> g.copy(unlockedRimIds = g.unlockedRimIds + itemId)
            GarageCategory.LUT -> g.copy(unlockedLutIds = g.unlockedLutIds + itemId)
        }
        if (updated == g) return true
        return save(current.copy(garage = updated))
    }

    fun equipGarageItem(category: GarageCategory, itemId: String): Boolean {
        val g = current.garage
        val updated = when (category) {
            GarageCategory.PAINT -> {
                if (!g.unlockedPaintIds.contains(itemId)) return false
                g.copy(equippedPaintId = itemId)
            }
            GarageCategory.GLOW -> {
                if (!g.unlockedGlowIds.contains(itemId)) return false
                g.copy(equippedGlowId = itemId)
            }
            GarageCategory.RIM -> {
                if (!g.unlockedRimIds.contains(itemId)) return false
                g.copy(equippedRimId = itemId)
            }
            GarageCategory.LUT -> return false
        }
        return save(current.copy(garage = updated))
    }

    /**
     * Resets track unlocks, medals, best times/laps/scores, lifetime stats, endless records,
     * garage unlocks, and onboarding flag. Preserves user settings by default so comfort,
     * audio, and accessibility preferences remain intact.
     */
    fun resetProgress(preserveSettings: Boolean = true): Boolean {
        val defaults = SaveData.default(levels)
        val resetData = if (preserveSettings) {
            defaults.copy(settings = current.settings)
        } else {
            defaults
        }
        return save(resetData)
    }

    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
        const val DEFAULT_SAVE_FILE_NAME = "neon_apex_save.json"
    }
}

/**
 * Zero-reflection deterministic JSON encoder & crash-proof lenient decoder for [SaveData].
 */
object SaveJsonCodec {
    private const val MAX_PARSE_DEPTH = 32
    private const val MAX_JSON_CHARS = 1_048_576

    fun encode(data: SaveData): String {
        val sb = StringBuilder(2048)
        sb.append('{')
        sb.append("\"schemaVersion\":").append(data.schemaVersion).append(',')
        sb.append("\"onboardingSeen\":").append(data.onboardingSeen).append(',')

        // settings
        val s = data.settings
        sb.append("\"settings\":{")
        sb.append("\"masterMuted\":").append(s.masterMuted).append(',')
        sb.append("\"musicVolume\":").append(formatFloat(SettingsBounds.clampVolume(s.musicVolume))).append(',')
        sb.append("\"sfxVolume\":").append(formatFloat(SettingsBounds.clampVolume(s.sfxVolume))).append(',')
        sb.append("\"defaultRadioStation\":"); appendJsonString(sb, s.defaultRadioStation.name); sb.append(',')
        sb.append("\"radioStation\":"); appendJsonString(sb, s.radioStation.name); sb.append(',')
        sb.append("\"controlLayout\":"); appendJsonString(sb, s.controlLayout.name); sb.append(',')
        sb.append("\"steerSensitivity\":"); appendJsonString(sb, s.steerSensitivity.name); sb.append(',')
        sb.append("\"swapControls\":").append(s.swapControls).append(',')
        sb.append("\"hapticsEnabled\":").append(s.hapticsEnabled).append(',')
        sb.append("\"qualityTier\":"); appendJsonString(sb, s.qualityTier.name); sb.append(',')
        sb.append("\"colorGradeOverride\":"); appendJsonString(sb, s.colorGradeOverride.name); sb.append(',')
        sb.append("\"reducedMotion\":").append(s.reducedMotion).append(',')
        sb.append("\"reducedShake\":").append(s.reducedShake).append(',')
        sb.append("\"reducedChromaticAberration\":").append(s.reducedChromaticAberration).append(',')
        sb.append("\"showTelemetry\":").append(s.showTelemetry).append(',')
        sb.append("\"inspectorEnabled\":").append(s.inspectorEnabled)
        sb.append("},")

        // trackProgress
        sb.append("\"trackProgress\":{")
        var firstTrack = true
        for ((trackId, rec) in data.trackProgress) {
            if (!firstTrack) sb.append(',')
            firstTrack = false
            appendJsonString(sb, trackId)
            sb.append(":{")
            sb.append("\"unlocked\":").append(rec.unlocked).append(',')
            sb.append("\"bestMedal\":"); appendJsonString(sb, rec.bestMedal.name).append(',')
            sb.append("\"bestTimeSec\":")
            val bt = rec.bestTimeSec
            if (bt != null && bt.isFinite() && bt > 0f) sb.append(formatFloat(bt)) else sb.append("null")
            sb.append(',')
            sb.append("\"bestLapSec\":")
            val bl = rec.bestLapSec
            if (bl != null && bl.isFinite() && bl > 0f) sb.append(formatFloat(bl)) else sb.append("null")
            sb.append(',')
            sb.append("\"bestScore\":")
            val bs = rec.bestScore
            if (bs != null && bs >= 0) sb.append(bs) else sb.append("null")
            sb.append('}')
        }
        sb.append("},")

        // stats
        val st = data.stats
        sb.append("\"stats\":{")
        sb.append("\"totalDistanceM\":").append(max(0L, st.totalDistanceM)).append(',')
        sb.append("\"totalRaces\":").append(max(0, st.totalRaces)).append(',')
        sb.append("\"totalNearMisses\":").append(max(0, st.totalNearMisses)).append(',')
        sb.append("\"totalCleanLaps\":").append(max(0, st.totalCleanLaps)).append(',')
        sb.append("\"totalPerfectLaunches\":").append(max(0, st.totalPerfectLaunches))
        sb.append("},")

        // endless
        val en = data.endless
        sb.append("\"endless\":{")
        sb.append("\"bestDistanceM\":").append(max(0, en.bestDistanceM)).append(',')
        sb.append("\"bestScore\":").append(max(0, en.bestScore))
        sb.append("},")

        // timeTrialBestTimes
        sb.append("\"timeTrialBestTimes\":{")
        var firstTt = true
        for ((trackId, bestSec) in data.timeTrialBestTimes) {
            if (!bestSec.isFinite() || bestSec <= 0f) continue
            if (!firstTt) sb.append(',')
            firstTt = false
            appendJsonString(sb, trackId).append(':').append(formatFloat(bestSec))
        }
        sb.append("},")

        // ghosts (compact 10 Hz delta-encoded spline samples)
        sb.append("\"ghosts\":{")
        var firstGhost = true
        for ((trackId, ghost) in data.ghosts) {
            if (!ghost.isValid) continue
            val encoded = ghost.encodeCompact()
            if (encoded.isEmpty()) continue
            if (!firstGhost) sb.append(',')
            firstGhost = false
            appendJsonString(sb, trackId)
            sb.append(":{")
            sb.append("\"totalTimeSec\":").append(formatFloat(ghost.totalTimeSec)).append(',')
            sb.append("\"intervalSec\":").append(formatFloat(ghost.sampleIntervalSec)).append(',')
            sb.append("\"data\":"); appendJsonString(sb, encoded)
            sb.append('}')
        }
        sb.append("},")

        // garage
        val g = data.garage
        sb.append("\"garage\":{")
        sb.append("\"unlockedPaintIds\":"); appendStringArray(sb, g.unlockedPaintIds); sb.append(',')
        sb.append("\"unlockedGlowIds\":"); appendStringArray(sb, g.unlockedGlowIds); sb.append(',')
        sb.append("\"unlockedRimIds\":"); appendStringArray(sb, g.unlockedRimIds); sb.append(',')
        sb.append("\"unlockedLutIds\":"); appendStringArray(sb, g.unlockedLutIds); sb.append(',')
        sb.append("\"equippedPaintId\":"); appendJsonString(sb, g.equippedPaintId); sb.append(',')
        sb.append("\"equippedGlowId\":"); appendJsonString(sb, g.equippedGlowId); sb.append(',')
        sb.append("\"equippedRimId\":"); appendJsonString(sb, g.equippedRimId)
        sb.append('}')

        sb.append('}')
        return sb.toString()
    }

    fun decode(rawJson: String?, levels: List<LevelDefinition> = Levels.all): SaveLoadResult {
        if (rawJson.isNullOrBlank()) {
            return SaveLoadResult(SaveData.default(levels), SaveLoadStatus.EMPTY_DEFAULT)
        }
        if (rawJson.length > MAX_JSON_CHARS) {
            return SaveLoadResult(SaveData.default(levels), SaveLoadStatus.CORRUPT_FALLBACK)
        }
        val parsed = try {
            JsonParser(rawJson).parseRoot()
        } catch (_: Throwable) {
            null
        }
        val root = parsed as? JsonValue.Obj
            ?: return SaveLoadResult(SaveData.default(levels), SaveLoadStatus.CORRUPT_FALLBACK)

        val rawVersionNum = root.intOrNull("schemaVersion")
        val hasVersionField = root.entries.containsKey("schemaVersion")
        if (hasVersionField && rawVersionNum == null) {
            // Non-numeric schemaVersion indicates corruption.
            return SaveLoadResult(SaveData.default(levels), SaveLoadStatus.CORRUPT_FALLBACK)
        }

        val version = rawVersionNum ?: 0
        return when {
            version < 0 -> SaveLoadResult(SaveData.default(levels), SaveLoadStatus.CORRUPT_FALLBACK)
            version > SaveManager.CURRENT_SCHEMA_VERSION -> SaveLoadResult(
                SaveData.default(levels),
                SaveLoadStatus.FUTURE_SCHEMA_FALLBACK,
            )
            version == 0 -> {
                val migrated = decodeBody(root, levels, legacyV0 = true)
                SaveLoadResult(migrated, SaveLoadStatus.MIGRATED)
            }
            else -> {
                val data = decodeBody(root, levels, legacyV0 = false)
                SaveLoadResult(data, SaveLoadStatus.OK)
            }
        }
    }

    fun normalize(data: SaveData, levels: List<LevelDefinition> = Levels.all): SaveData {
        val progress = LinkedHashMap<String, TrackRecord>(levels.size)
        for (lvl in levels) {
            val raw = data.trackProgress[lvl.id] ?: TrackRecord(unlocked = lvl.index == 0)
            val safeBestTime = raw.bestTimeSec?.takeIf { it.isFinite() && it > 0f }
            val safeBestLap = raw.bestLapSec?.takeIf { it.isFinite() && it > 0f }
            val safeBestScore = raw.bestScore?.takeIf { it >= 0 }
            progress[lvl.id] = TrackRecord(
                unlocked = raw.unlocked || lvl.index == 0,
                bestMedal = raw.bestMedal,
                bestTimeSec = safeBestTime,
                bestLapSec = safeBestLap,
                bestScore = safeBestScore,
            )
        }
        // Enforce sequential Bronze-or-better unlock invariant.
        for (i in 0 until levels.size - 1) {
            val cur = progress[levels[i].id]!!
            if (cur.bestMedal.qualifiesForUnlock) {
                val nextId = levels[i + 1].id
                val nextRec = progress[nextId]!!
                if (!nextRec.unlocked) {
                    progress[nextId] = nextRec.copy(unlocked = true)
                }
            }
        }

        val s = data.settings
        val safeSettings = s.copy(
            musicVolume = SettingsBounds.clampVolume(s.musicVolume),
            sfxVolume = SettingsBounds.clampVolume(s.sfxVolume),
        )

        val st = data.stats
        val safeStats = LifetimeStats(
            totalDistanceM = max(0L, st.totalDistanceM),
            totalRaces = max(0, st.totalRaces),
            totalNearMisses = max(0, st.totalNearMisses),
            totalCleanLaps = max(0, st.totalCleanLaps),
            totalPerfectLaunches = max(0, st.totalPerfectLaunches),
        )

        val en = data.endless
        val safeEndless = EndlessRecord(
            bestDistanceM = max(0, en.bestDistanceM),
            bestScore = max(0, en.bestScore),
        )

        val g = data.garage
        val paints = (g.unlockedPaintIds.filter { it.isNotBlank() } + GarageSave.DEFAULT_PAINT_ID).toCollection(LinkedHashSet())
        val glows = (g.unlockedGlowIds.filter { it.isNotBlank() } + GarageSave.DEFAULT_GLOW_ID).toCollection(LinkedHashSet())
        val rims = (g.unlockedRimIds.filter { it.isNotBlank() } + GarageSave.DEFAULT_RIM_ID).toCollection(LinkedHashSet())
        val luts = g.unlockedLutIds.filter { it.isNotBlank() }.toCollection(LinkedHashSet())
        val safeGarage = GarageSave(
            unlockedPaintIds = paints,
            unlockedGlowIds = glows,
            unlockedRimIds = rims,
            unlockedLutIds = luts,
            equippedPaintId = if (paints.contains(g.equippedPaintId)) g.equippedPaintId else GarageSave.DEFAULT_PAINT_ID,
            equippedGlowId = if (glows.contains(g.equippedGlowId)) g.equippedGlowId else GarageSave.DEFAULT_GLOW_ID,
            equippedRimId = if (rims.contains(g.equippedRimId)) g.equippedRimId else GarageSave.DEFAULT_RIM_ID,
        )

        val safeGhosts = LinkedHashMap<String, GhostReplay>()
        for ((trackId, g) in data.ghosts) {
            if (trackId.isNotBlank() && g.isValid) {
                safeGhosts[trackId] = g
            }
        }
        val safeTtTimes = LinkedHashMap<String, Float>()
        for ((trackId, sec) in data.timeTrialBestTimes) {
            if (trackId.isNotBlank() && sec.isFinite() && sec > 0f) {
                safeTtTimes[trackId] = sec
            }
        }

        return SaveData(
            schemaVersion = SaveManager.CURRENT_SCHEMA_VERSION,
            onboardingSeen = data.onboardingSeen,
            settings = safeSettings,
            trackProgress = progress,
            ghosts = safeGhosts,
            timeTrialBestTimes = safeTtTimes,
            stats = safeStats,
            endless = safeEndless,
            garage = safeGarage,
        )
    }

    private fun decodeBody(
        root: JsonValue.Obj,
        levels: List<LevelDefinition>,
        legacyV0: Boolean,
    ): SaveData {
        val onboardingSeen = root.boolOrDefault("onboardingSeen", false)

        val settingsObj = root.objOrNull("settings") ?: if (legacyV0) root else null
        val defaultRadio = parseEnum(
            settingsObj?.stringOrNull("defaultRadioStation"),
            RadioStation.entries,
            RadioStation.SYNTHWAVE_DRIVE,
        )
        val activeRadio = parseEnum(
            settingsObj?.stringOrNull("radioStation"),
            RadioStation.entries,
            defaultRadio,
        )
        val settings = SavedSettings(
            masterMuted = settingsObj?.boolOrDefault("masterMuted", settingsObj.boolOrDefault("muted", false)) ?: false,
            musicVolume = SettingsBounds.clampVolume(
                settingsObj?.floatOrDefault("musicVolume", SettingsBounds.DEFAULT_MUSIC_VOLUME)
                    ?: SettingsBounds.DEFAULT_MUSIC_VOLUME,
            ),
            sfxVolume = SettingsBounds.clampVolume(
                settingsObj?.floatOrDefault("sfxVolume", SettingsBounds.DEFAULT_SFX_VOLUME)
                    ?: SettingsBounds.DEFAULT_SFX_VOLUME,
            ),
            defaultRadioStation = defaultRadio,
            radioStation = activeRadio,
            controlLayout = parseEnum(
                settingsObj?.stringOrNull("controlLayout"),
                ControlLayout.entries,
                ControlLayout.TOUCH_BUTTONS,
            ),
            steerSensitivity = parseEnum(
                settingsObj?.stringOrNull("steerSensitivity"),
                SteerSensitivity.entries,
                SteerSensitivity.MEDIUM,
            ),
            swapControls = settingsObj?.boolOrDefault("swapControls", false) ?: false,
            hapticsEnabled = settingsObj?.boolOrDefault("hapticsEnabled", true) ?: true,
            qualityTier = parseEnum(
                settingsObj?.stringOrNull("qualityTier"),
                QualityTier.entries,
                QualityTier.BALANCED,
            ),
            colorGradeOverride = parseEnum(
                settingsObj?.stringOrNull("colorGradeOverride"),
                ColorGradeOverride.entries,
                ColorGradeOverride.TRACK_DEFAULT,
            ),
            reducedMotion = settingsObj?.boolOrDefault("reducedMotion", false) ?: false,
            reducedShake = settingsObj?.boolOrDefault("reducedShake", false) ?: false,
            reducedChromaticAberration = settingsObj?.boolOrDefault("reducedChromaticAberration", false) ?: false,
            showTelemetry = settingsObj?.boolOrDefault("showTelemetry", false) ?: false,
            inspectorEnabled = settingsObj?.boolOrDefault("inspectorEnabled", false) ?: false,
        )

        val trackMap = LinkedHashMap<String, TrackRecord>(levels.size)
        val tpObj = root.objOrNull("trackProgress")
        if (tpObj != null) {
            for ((rawKey, value) in tpObj.entries) {
                val recObj = value as? JsonValue.Obj ?: continue
                val level = resolveLevelKey(rawKey, levels) ?: continue
                val bestTime = recObj.floatOrNull("bestTimeSec")?.takeIf { it.isFinite() && it > 0f }
                val bestLap = recObj.floatOrNull("bestLapSec")?.takeIf { it.isFinite() && it > 0f }
                val bestScore = recObj.intOrNull("bestScore")?.takeIf { it >= 0 }
                var bestMedal = MedalTier.fromNameOrDefault(recObj.stringOrNull("bestMedal"), MedalTier.NONE)
                // Legacy v0 fallback: if cleared=true and bestMedal missing but bestTime present, infer medal.
                if (legacyV0 && bestMedal == MedalTier.NONE && recObj.boolOrDefault("cleared", false)) {
                    bestMedal = if (bestTime != null) {
                        val eval = level.medalThresholds.evaluate(bestTime)
                        if (eval.qualifiesForUnlock) eval else MedalTier.BRONZE
                    } else {
                        MedalTier.BRONZE
                    }
                }
                val unlocked = recObj.boolOrDefault("unlocked", level.index == 0)
                trackMap[level.id] = TrackRecord(
                    unlocked = unlocked,
                    bestMedal = bestMedal,
                    bestTimeSec = bestTime,
                    bestLapSec = bestLap,
                    bestScore = bestScore,
                )
            }
        }

        val statsObj = root.objOrNull("stats")
        val stats = LifetimeStats(
            totalDistanceM = max(0L, statsObj?.longOrDefault("totalDistanceM", 0L) ?: 0L),
            totalRaces = max(0, statsObj?.intOrDefault("totalRaces", 0) ?: 0),
            totalNearMisses = max(0, statsObj?.intOrDefault("totalNearMisses", 0) ?: 0),
            totalCleanLaps = max(0, statsObj?.intOrDefault("totalCleanLaps", 0) ?: 0),
            totalPerfectLaunches = max(0, statsObj?.intOrDefault("totalPerfectLaunches", 0) ?: 0),
        )

        val endlessObj = root.objOrNull("endless")
        val endless = EndlessRecord(
            bestDistanceM = max(0, endlessObj?.intOrDefault("bestDistanceM", 0) ?: 0),
            bestScore = max(0, endlessObj?.intOrDefault("bestScore", 0) ?: 0),
        )

        val ttTimesMap = LinkedHashMap<String, Float>()
        val ttObj = root.objOrNull("timeTrialBestTimes")
        if (ttObj != null) {
            for ((rawKey, value) in ttObj.entries) {
                val n = (value as? JsonValue.Num)?.value?.toFloat() ?: continue
                if (n.isFinite() && n > 0f) {
                    val lvl = resolveLevelKey(rawKey, levels)
                    ttTimesMap[lvl?.id ?: rawKey] = n
                }
            }
        }

        val ghostsMap = LinkedHashMap<String, GhostReplay>()
        val ghostsObj = root.objOrNull("ghosts")
        if (ghostsObj != null) {
            for ((rawKey, value) in ghostsObj.entries) {
                val gObj = value as? JsonValue.Obj ?: continue
                val totalSec = gObj.floatOrNull("totalTimeSec") ?: continue
                val intervalSec = gObj.floatOrDefault("intervalSec", GhostReplay.DEFAULT_SAMPLE_INTERVAL_SEC)
                val encoded = gObj.stringOrNull("data") ?: continue
                val lvl = resolveLevelKey(rawKey, levels)
                val trackId = lvl?.id ?: rawKey
                val decoded = GhostReplay.decodeCompact(trackId, totalSec, intervalSec, encoded)
                if (decoded != null && decoded.isValid) {
                    ghostsMap[trackId] = decoded
                }
            }
        }

        val garageObj = root.objOrNull("garage")
        val garage = GarageSave(
            unlockedPaintIds = garageObj?.stringSetOrNull("unlockedPaintIds") ?: setOf(GarageSave.DEFAULT_PAINT_ID),
            unlockedGlowIds = garageObj?.stringSetOrNull("unlockedGlowIds") ?: setOf(GarageSave.DEFAULT_GLOW_ID),
            unlockedRimIds = garageObj?.stringSetOrNull("unlockedRimIds") ?: setOf(GarageSave.DEFAULT_RIM_ID),
            unlockedLutIds = garageObj?.stringSetOrNull("unlockedLutIds") ?: emptySet(),
            equippedPaintId = garageObj?.stringOrNull("equippedPaintId") ?: GarageSave.DEFAULT_PAINT_ID,
            equippedGlowId = garageObj?.stringOrNull("equippedGlowId") ?: GarageSave.DEFAULT_GLOW_ID,
            equippedRimId = garageObj?.stringOrNull("equippedRimId") ?: GarageSave.DEFAULT_RIM_ID,
        )

        return normalize(
            SaveData(
                schemaVersion = SaveManager.CURRENT_SCHEMA_VERSION,
                onboardingSeen = onboardingSeen,
                settings = settings,
                trackProgress = trackMap,
                ghosts = ghostsMap,
                timeTrialBestTimes = ttTimesMap,
                stats = stats,
                endless = endless,
                garage = garage,
            ),
            levels,
        )
    }

    private fun resolveLevelKey(rawKey: String, levels: List<LevelDefinition>): LevelDefinition? {
        levels.firstOrNull { it.id == rawKey }?.let { return it }
        val asIndex = rawKey.toIntOrNull()
        if (asIndex != null) {
            levels.getOrNull(asIndex)?.let { return it }
        }
        return levels.firstOrNull { it.name.equals(rawKey, ignoreCase = true) }
    }

    private fun <E : Enum<E>> parseEnum(raw: String?, entries: List<E>, fallback: E): E {
        if (raw.isNullOrBlank()) return fallback
        val trimmed = raw.trim()
        entries.firstOrNull { it.name.equals(trimmed, ignoreCase = true) }?.let { return it }
        val ord = trimmed.toIntOrNull()
        if (ord != null && ord in entries.indices) return entries[ord]
        return fallback
    }

    private fun formatFloat(v: Float): String {
        val safe = if (v.isFinite()) v else 0f
        // Compact Locale.US formatting preserving sub-millisecond precision without trailing noise
        val formatted = String.format(Locale.US, "%.4f", safe)
        var end = formatted.length
        while (end > 0 && formatted[end - 1] == '0') end--
        if (end > 0 && formatted[end - 1] == '.') end++
        val trimmed = formatted.substring(0, min(end, formatted.length))
        return if (trimmed == "-0.0" || trimmed == "-0") "0.0" else trimmed
    }

    private fun appendStringArray(sb: StringBuilder, values: Set<String>): StringBuilder {
        sb.append('[')
        val sorted = values.sorted()
        for (i in sorted.indices) {
            if (i > 0) sb.append(',')
            appendJsonString(sb, sorted[i])
        }
        sb.append(']')
        return sb
    }

    private fun appendJsonString(sb: StringBuilder, value: String): StringBuilder {
        sb.append('"')
        for (i in 0 until value.length) {
            when (val ch = value[i]) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                    } else {
                        sb.append(ch)
                    }
                }
            }
        }
        sb.append('"')
        return sb
    }

    private sealed interface JsonValue {
        data class Obj(val entries: Map<String, JsonValue>) : JsonValue {
            fun objOrNull(key: String): Obj? = entries[key] as? Obj
            fun stringOrNull(key: String): String? = (entries[key] as? Str)?.value
            fun boolOrDefault(key: String, default: Boolean): Boolean =
                (entries[key] as? Bool)?.value ?: default

            fun intOrNull(key: String): Int? {
                val n = (entries[key] as? Num)?.value ?: return null
                if (!n.isFinite() || n < Int.MIN_VALUE || n > Int.MAX_VALUE) return null
                return n.toInt()
            }

            fun intOrDefault(key: String, default: Int): Int = intOrNull(key) ?: default

            fun longOrDefault(key: String, default: Long): Long {
                val n = (entries[key] as? Num)?.value ?: return default
                if (!n.isFinite()) return default
                return n.toLong()
            }

            fun floatOrNull(key: String): Float? {
                val n = (entries[key] as? Num)?.value ?: return null
                val f = n.toFloat()
                return if (f.isFinite()) f else null
            }

            fun floatOrDefault(key: String, default: Float): Float = floatOrNull(key) ?: default

            fun stringSetOrNull(key: String): Set<String>? {
                val arr = entries[key] as? Arr ?: return null
                val out = LinkedHashSet<String>(arr.items.size)
                for (item in arr.items) {
                    val s = (item as? Str)?.value
                    if (!s.isNullOrBlank()) out.add(s)
                }
                return out
            }
        }

        data class Arr(val items: List<JsonValue>) : JsonValue
        data class Str(val value: String) : JsonValue
        data class Num(val value: Double) : JsonValue
        data class Bool(val value: Boolean) : JsonValue
        data object Null : JsonValue
    }

    private class JsonParser(private val src: String) {
        private var pos = 0

        fun parseRoot(): JsonValue {
            skipWhitespace()
            val v = parseValue(0)
            skipWhitespace()
            if (pos != src.length) {
                throw IllegalArgumentException("Trailing characters at $pos")
            }
            return v
        }

        private fun parseValue(depth: Int): JsonValue {
            if (depth > MAX_PARSE_DEPTH) throw IllegalArgumentException("JSON nesting too deep")
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected EOF")
            return when (src[pos]) {
                '{' -> parseObject(depth + 1)
                '[' -> parseArray(depth + 1)
                '"' -> JsonValue.Str(parseString())
                't' -> {
                    expectLiteral("true")
                    JsonValue.Bool(true)
                }
                'f' -> {
                    expectLiteral("false")
                    JsonValue.Bool(false)
                }
                'n' -> {
                    expectLiteral("null")
                    JsonValue.Null
                }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '${src[pos]}' at $pos")
            }
        }

        private fun parseObject(depth: Int): JsonValue.Obj {
            pos++ // '{'
            skipWhitespace()
            val map = LinkedHashMap<String, JsonValue>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return JsonValue.Obj(map)
            }
            while (true) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') {
                    throw IllegalArgumentException("Expected string key at $pos")
                }
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') {
                    throw IllegalArgumentException("Expected ':' at $pos")
                }
                pos++
                val value = parseValue(depth)
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> {
                        pos++
                        return JsonValue.Obj(map)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(depth: Int): JsonValue.Arr {
            pos++ // '['
            skipWhitespace()
            val items = ArrayList<JsonValue>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return JsonValue.Arr(items)
            }
            while (true) {
                items.add(parseValue(depth))
                skipWhitespace()
                if (pos >= src.length) throw IllegalArgumentException("Unterminated array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> {
                        pos++
                        return JsonValue.Arr(items)
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // opening '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Short unicode escape")
                                val hex = src.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("Invalid escape \\$esc")
                        }
                    }
                    else -> {
                        if (ch.code < 0x20) throw IllegalArgumentException("Unescaped control char")
                        sb.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseNumber(): JsonValue.Num {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            if (pos >= src.length) throw IllegalArgumentException("Invalid number")
            if (src[pos] == '0') {
                pos++
            } else if (src[pos] in '1'..'9') {
                while (pos < src.length && src[pos] in '0'..'9') pos++
            } else {
                throw IllegalArgumentException("Invalid number at $pos")
            }
            if (pos < src.length && src[pos] == '.') {
                pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid fraction at $pos")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                if (pos >= src.length || src[pos] !in '0'..'9') {
                    throw IllegalArgumentException("Invalid exponent at $pos")
                }
                while (pos < src.length && src[pos] in '0'..'9') pos++
            }
            val parsed = src.substring(start, pos).toDouble()
            if (!parsed.isFinite()) throw IllegalArgumentException("Non-finite number")
            return JsonValue.Num(parsed)
        }

        private fun expectLiteral(lit: String) {
            if (pos + lit.length > src.length || !src.regionMatches(pos, lit, 0, lit.length)) {
                throw IllegalArgumentException("Expected '$lit' at $pos")
            }
            pos += lit.length
        }

        private fun skipWhitespace() {
            while (pos < src.length) {
                when (src[pos]) {
                    ' ', '\t', '\n', '\r' -> pos++
                    else -> return
                }
            }
        }
    }
}
