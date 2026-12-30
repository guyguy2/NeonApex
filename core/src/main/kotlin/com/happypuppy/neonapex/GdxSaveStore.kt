package com.happypuppy.neonapex

import com.badlogic.gdx.Gdx
import com.happypuppy.neonapex.sim.AtomicFileSaveStore
import com.happypuppy.neonapex.sim.ColorGradeOverride
import com.happypuppy.neonapex.sim.ControlLayout
import com.happypuppy.neonapex.sim.LevelDefinition
import com.happypuppy.neonapex.sim.Levels
import com.happypuppy.neonapex.sim.MedalTier
import com.happypuppy.neonapex.sim.QualityTier
import com.happypuppy.neonapex.sim.RadioStation
import com.happypuppy.neonapex.sim.SaveData
import com.happypuppy.neonapex.sim.SaveManager
import com.happypuppy.neonapex.sim.SaveStore
import com.happypuppy.neonapex.sim.SavedSettings
import com.happypuppy.neonapex.sim.SettingsBounds
import com.happypuppy.neonapex.sim.SteerSensitivity
import com.happypuppy.neonapex.sim.TrackRecord

/**
 * LibGDX storage adapter bridging [SaveManager] to Android internal local storage
 * (`Gdx.files.local("neon_apex_save.json")` with atomic temp-file rename + `.bak` recovery)
 * and a safe Preferences fallback if local file storage is unavailable.
 */
class GdxSaveStore(
    fileName: String = SaveManager.DEFAULT_SAVE_FILE_NAME,
    private val prefsName: String = SAVE_PREFS_NAME,
) : SaveStore {

    private val fileStore: AtomicFileSaveStore? = try {
        Gdx.files?.local(fileName)?.file()?.let { AtomicFileSaveStore(it) }
    } catch (_: Throwable) {
        null
    }

    override fun read(): String? {
        val fromFile = fileStore?.read()
        if (!fromFile.isNullOrBlank()) return fromFile
        return try {
            Gdx.app?.getPreferences(prefsName)?.getString(KEY_PAYLOAD, "")?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    override fun readBackup(): String? {
        val fromFileBak = fileStore?.readBackup()
        if (!fromFileBak.isNullOrBlank()) return fromFileBak
        return try {
            Gdx.app?.getPreferences(prefsName)?.getString(KEY_BACKUP, "")?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    override fun write(payload: String): Boolean {
        val fileOk = fileStore?.write(payload) ?: false
        val prefsOk = try {
            val prefs = Gdx.app?.getPreferences(prefsName)
            if (prefs != null) {
                val prev = prefs.getString(KEY_PAYLOAD, "")
                if (prev.isNotBlank()) {
                    prefs.putString(KEY_BACKUP, prev)
                }
                prefs.putString(KEY_PAYLOAD, payload)
                prefs.flush()
                true
            } else {
                false
            }
        } catch (_: Throwable) {
            false
        }
        return fileOk || prefsOk
    }

    override fun clear(): Boolean {
        val fileOk = fileStore?.clear() ?: true
        val prefsOk = try {
            val prefs = Gdx.app?.getPreferences(prefsName)
            if (prefs != null) {
                prefs.remove(KEY_PAYLOAD)
                prefs.remove(KEY_BACKUP)
                prefs.flush()
            }
            true
        } catch (_: Throwable) {
            false
        }
        return fileOk && prefsOk
    }

    companion object {
        private const val SAVE_PREFS_NAME = "neon_apex_save_v1"
        private const val KEY_PAYLOAD = "save_json"
        private const val KEY_BACKUP = "save_json_bak"
        private const val LEGACY_PREFS_NAME = "neon_apex_prefs"

        /**
         * One-time safe migration from Phase 2C key-value `neon_apex_prefs` into the versioned
         * atomic [SaveData] schema if no v1 save exists yet.
         */
        fun readLegacyPreferencesOrNull(
            levels: List<LevelDefinition> = Levels.all,
            defaultQualityTier: QualityTier = QualityTier.BALANCED,
        ): SaveData? {
            val prefs = try {
                Gdx.app?.getPreferences(LEGACY_PREFS_NAME)
            } catch (_: Throwable) {
                null
            } ?: return null

            val allEntries = try {
                prefs.get()
            } catch (_: Throwable) {
                null
            }
            if (allEntries.isNullOrEmpty()) return null

            return try {
                val defaultRadio = RadioStation.entries[
                    prefs.getInteger("default_radio_station", RadioStation.SYNTHWAVE_DRIVE.ordinal)
                        .coerceIn(0, RadioStation.entries.lastIndex),
                ]
                val settings = SavedSettings(
                    masterMuted = prefs.getBoolean("muted", false),
                    musicVolume = SettingsBounds.clampVolume(
                        prefs.getFloat("music_volume", SettingsBounds.DEFAULT_MUSIC_VOLUME),
                    ),
                    sfxVolume = SettingsBounds.clampVolume(
                        prefs.getFloat("sfx_volume", SettingsBounds.DEFAULT_SFX_VOLUME),
                    ),
                    defaultRadioStation = defaultRadio,
                    radioStation = defaultRadio,
                    controlLayout = ControlLayout.entries[
                        prefs.getInteger("control_layout", ControlLayout.TOUCH_BUTTONS.ordinal)
                            .coerceIn(0, ControlLayout.entries.lastIndex),
                    ],
                    steerSensitivity = SteerSensitivity.entries[
                        prefs.getInteger("steer_sensitivity", SteerSensitivity.MEDIUM.ordinal)
                            .coerceIn(0, SteerSensitivity.entries.lastIndex),
                    ],
                    swapControls = prefs.getBoolean("swap_controls", false),
                    hapticsEnabled = prefs.getBoolean("haptics_enabled", true),
                    qualityTier = QualityTier.entries[
                        prefs.getInteger("quality_tier", defaultQualityTier.ordinal)
                            .coerceIn(0, QualityTier.entries.lastIndex),
                    ],
                    colorGradeOverride = ColorGradeOverride.entries[
                        prefs.getInteger("color_grade_override", ColorGradeOverride.TRACK_DEFAULT.ordinal)
                            .coerceIn(0, ColorGradeOverride.entries.lastIndex),
                    ],
                    reducedMotion = prefs.getBoolean("reduced_motion", false),
                    reducedShake = prefs.getBoolean("reduced_shake", false),
                    reducedChromaticAberration = prefs.getBoolean("reduced_chromatic_aberration", false),
                    showTelemetry = prefs.getBoolean("show_telemetry", false),
                    inspectorEnabled = prefs.getBoolean("inspector_enabled", false),
                )

                val progress = LinkedHashMap<String, TrackRecord>(levels.size)
                for (lvl in levels) {
                    val i = lvl.index
                    val cleared = prefs.getBoolean("track_${i}_cleared", false)
                    val bestTime = prefs.getFloat("track_${i}_best_time", -1f).takeIf { it > 0f }
                    val bestScore = prefs.getInteger("track_${i}_best_score", -1).takeIf { it > 0 }
                    val medalOrd = prefs.getInteger("track_${i}_best_medal", -1)
                    var bestMedal = MedalTier.entries.getOrNull(medalOrd) ?: MedalTier.NONE
                    if (cleared && bestMedal == MedalTier.NONE) {
                        bestMedal = bestTime?.let { lvl.medalThresholds.evaluate(it) }
                            ?.takeIf { it.qualifiesForUnlock }
                            ?: MedalTier.BRONZE
                    }
                    progress[lvl.id] = TrackRecord(
                        unlocked = i == 0,
                        bestMedal = bestMedal,
                        bestTimeSec = bestTime,
                        bestLapSec = null,
                        bestScore = bestScore,
                    )
                }

                SaveData(
                    schemaVersion = SaveManager.CURRENT_SCHEMA_VERSION,
                    onboardingSeen = prefs.getBoolean("onboarding_seen", false),
                    settings = settings,
                    trackProgress = progress,
                )
            } catch (_: Throwable) {
                null
            }
        }
    }
}
