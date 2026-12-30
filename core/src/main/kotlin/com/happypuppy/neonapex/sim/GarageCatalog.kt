package com.happypuppy.neonapex.sim

/**
 * RGB color triple for pure-Kotlin cosmetic definitions (zero libGDX/Android imports).
 */
data class RgbColor(
    val r: Float,
    val g: Float,
    val b: Float,
)

/**
 * Resolved cosmetic appearance applied to the player supercar mesh, underglow pool, and rims.
 */
data class CarAppearance(
    val paintId: String = GarageSave.DEFAULT_PAINT_ID,
    val glowId: String = GarageSave.DEFAULT_GLOW_ID,
    val rimId: String = GarageSave.DEFAULT_RIM_ID,
    val paintColor: RgbColor = RgbColor(0.14f, 0.78f, 1.0f),
    val glowColor: RgbColor = RgbColor(0.05f, 0.92f, 1.0f),
    val rimColor: RgbColor = RgbColor(0.10f, 0.95f, 1.0f),
)

/**
 * Zero-IAP earnable Garage cosmetic item definition.
 */
data class GarageItem(
    val id: String,
    val category: GarageCategory,
    val label: String,
    val unlockDescription: String,
    val color: RgbColor,
    val isDefault: Boolean = false,
    val lutPreset: ColorGradePreset? = null,
)

data class GarageUnlockResult(
    val updatedGarage: GarageSave,
    val newlyUnlocked: List<GarageItem>,
)

/**
 * Complete Zero-IAP Earnable Garage catalog matching GAME_BRIEF.md Section 6.3.
 * Every cosmetic unlocks strictly through driving skill, medals, and lifetime milestones.
 */
object GarageCatalog {
    // 6 Clearcoat Paint Schemes
    val paints: List<GarageItem> = listOf(
        GarageItem(
            id = GarageSave.DEFAULT_PAINT_ID,
            category = GarageCategory.PAINT,
            label = "Cyber Cyan",
            unlockDescription = "Unlocked by default",
            color = RgbColor(0.14f, 0.78f, 1.00f),
            isDefault = true,
        ),
        GarageItem(
            id = "crimson_pulse",
            category = GarageCategory.PAINT,
            label = "Crimson Pulse",
            unlockDescription = "Earn 1 Bronze medal",
            color = RgbColor(0.96f, 0.14f, 0.28f),
        ),
        GarageItem(
            id = "solar_gold",
            category = GarageCategory.PAINT,
            label = "Solar Gold",
            unlockDescription = "Earn 3 medals",
            color = RgbColor(0.98f, 0.72f, 0.12f),
        ),
        GarageItem(
            id = "ultraviolet",
            category = GarageCategory.PAINT,
            label = "Ultraviolet",
            unlockDescription = "Earn 6 medals",
            color = RgbColor(0.62f, 0.22f, 0.98f),
        ),
        GarageItem(
            id = "emerald_apex",
            category = GarageCategory.PAINT,
            label = "Emerald Apex",
            unlockDescription = "Earn 3 Gold medals",
            color = RgbColor(0.12f, 0.90f, 0.56f),
        ),
        GarageItem(
            id = "obsidian_chrome",
            category = GarageCategory.PAINT,
            label = "Obsidian Chrome",
            unlockDescription = "Earn 1 Apex medal",
            color = RgbColor(0.76f, 0.84f, 0.94f),
        ),
    )

    // 6 Underglow & Taillight Accents
    val glows: List<GarageItem> = listOf(
        GarageItem(
            id = GarageSave.DEFAULT_GLOW_ID,
            category = GarageCategory.GLOW,
            label = "Electric Cyan",
            unlockDescription = "Unlocked by default",
            color = RgbColor(0.05f, 0.92f, 1.00f),
            isDefault = true,
        ),
        GarageItem(
            id = "hot_magenta",
            category = GarageCategory.GLOW,
            label = "Hot Magenta",
            unlockDescription = "10 lifetime near-misses",
            color = RgbColor(1.00f, 0.16f, 0.66f),
        ),
        GarageItem(
            id = "amber_flare",
            category = GarageCategory.GLOW,
            label = "Amber Flare",
            unlockDescription = "3 clean laps",
            color = RgbColor(1.00f, 0.60f, 0.08f),
        ),
        GarageItem(
            id = "mint_laser",
            category = GarageCategory.GLOW,
            label = "Mint Laser",
            unlockDescription = "25 km total distance",
            color = RgbColor(0.16f, 1.00f, 0.68f),
        ),
        GarageItem(
            id = "violet_plasma",
            category = GarageCategory.GLOW,
            label = "Violet Plasma",
            unlockDescription = "100 km total distance",
            color = RgbColor(0.76f, 0.24f, 1.00f),
        ),
        GarageItem(
            id = "hyper_white",
            category = GarageCategory.GLOW,
            label = "Hyper White",
            unlockDescription = "Clear all 6 Tour tracks",
            color = RgbColor(0.95f, 0.98f, 1.00f),
        ),
    )

    // 4 Rim Glow Styles
    val rims: List<GarageItem> = listOf(
        GarageItem(
            id = GarageSave.DEFAULT_RIM_ID,
            category = GarageCategory.RIM,
            label = "Standard Cyan",
            unlockDescription = "Unlocked by default",
            color = RgbColor(0.10f, 0.95f, 1.00f),
            isDefault = true,
        ),
        GarageItem(
            id = "turbo_amber",
            category = GarageCategory.RIM,
            label = "Turbo Amber",
            unlockDescription = "5 Perfect Launches",
            color = RgbColor(1.00f, 0.66f, 0.12f),
        ),
        GarageItem(
            id = "neon_magenta",
            category = GarageCategory.RIM,
            label = "Neon Magenta",
            unlockDescription = "Set a Time Trial record",
            color = RgbColor(1.00f, 0.20f, 0.72f),
        ),
        GarageItem(
            id = "prism_chrome",
            category = GarageCategory.RIM,
            label = "Prism Chrome",
            unlockDescription = "Reach 5 km in Endless",
            color = RgbColor(0.86f, 0.94f, 1.00f),
        ),
    )

    // 2 Bonus LUT Filters (earned via Gold+ on Tracks 4 & 5)
    val luts: List<GarageItem> = listOf(
        GarageItem(
            id = "emerald_midnight",
            category = GarageCategory.LUT,
            label = "Emerald Midnight",
            unlockDescription = "Gold on Rainline Express",
            color = RgbColor(0.10f, 0.86f, 0.62f),
            lutPreset = ColorGradePreset.EMERALD_MIDNIGHT,
        ),
        GarageItem(
            id = "chrome_dawn",
            category = GarageCategory.LUT,
            label = "Chrome Dawn",
            unlockDescription = "Gold on Chrome Viaduct",
            color = RgbColor(0.92f, 0.72f, 0.86f),
            lutPreset = ColorGradePreset.CHROME_DAWN,
        ),
    )

    val all: List<GarageItem> = paints + glows + rims + luts

    private val byIdMap: Map<String, GarageItem> = all.associateBy { it.id }

    fun itemsFor(category: GarageCategory): List<GarageItem> = when (category) {
        GarageCategory.PAINT -> paints
        GarageCategory.GLOW -> glows
        GarageCategory.RIM -> rims
        GarageCategory.LUT -> luts
    }

    fun byId(id: String): GarageItem? = byIdMap[id]

    fun resolveAppearance(garage: GarageSave): CarAppearance {
        val paint = byIdMap[garage.equippedPaintId]?.takeIf { it.category == GarageCategory.PAINT } ?: paints.first()
        val glow = byIdMap[garage.equippedGlowId]?.takeIf { it.category == GarageCategory.GLOW } ?: glows.first()
        val rim = byIdMap[garage.equippedRimId]?.takeIf { it.category == GarageCategory.RIM } ?: rims.first()
        return CarAppearance(
            paintId = paint.id,
            glowId = glow.id,
            rimId = rim.id,
            paintColor = paint.color,
            glowColor = glow.color,
            rimColor = rim.color,
        )
    }

    fun resolveAppearance(
        paintId: String,
        glowId: String,
        rimId: String,
    ): CarAppearance {
        val paint = byIdMap[paintId]?.takeIf { it.category == GarageCategory.PAINT } ?: paints.first()
        val glow = byIdMap[glowId]?.takeIf { it.category == GarageCategory.GLOW } ?: glows.first()
        val rim = byIdMap[rimId]?.takeIf { it.category == GarageCategory.RIM } ?: rims.first()
        return CarAppearance(
            paintId = paint.id,
            glowId = glow.id,
            rimId = rim.id,
            paintColor = paint.color,
            glowColor = glow.color,
            rimColor = rim.color,
        )
    }

    fun lutIdForPreset(preset: ColorGradePreset): String? =
        luts.firstOrNull { it.lutPreset == preset }?.id

    fun isLutUnlocked(preset: ColorGradePreset, unlockedLutIds: Set<String>): Boolean {
        if (!preset.isBonus) return true
        val id = lutIdForPreset(preset) ?: return false
        return unlockedLutIds.contains(id)
    }
}

/**
 * Pure deterministic unlock evaluator mapping player progression -> Garage unlocks.
 * Zero IAP, zero ads, zero loot boxes.
 */
object GarageUnlockEvaluator {
    const val DIST_MINT_LASER_M = 25_000L
    const val DIST_VIOLET_PLASMA_M = 100_000L
    const val NEAR_MISSES_HOT_MAGENTA = 10
    const val CLEAN_LAPS_AMBER_FLARE = 3
    const val PERFECT_LAUNCHES_TURBO_AMBER = 5
    const val ENDLESS_PRISM_CHROME_M = 5_000

    fun shouldUnlock(
        item: GarageItem,
        data: SaveData,
        levels: List<LevelDefinition> = Levels.all,
    ): Boolean {
        if (item.isDefault) return true
        val records = levels.map { data.trackRecordFor(it) }
        val totalMedals = records.count { it.bestMedal.qualifiesForUnlock }
        val goldPlusCount = records.count { it.bestMedal.ordinal >= MedalTier.GOLD.ordinal }
        val hasApex = records.any { it.bestMedal == MedalTier.APEX }
        val allCleared = levels.isNotEmpty() && records.all { it.bestMedal.qualifiesForUnlock }
        val rainlineGold = data.trackProgress["rainline_express"]?.bestMedal?.ordinal?.let {
            it >= MedalTier.GOLD.ordinal
        } == true
        val chromeViaductGold = data.trackProgress["chrome_viaduct"]?.bestMedal?.ordinal?.let {
            it >= MedalTier.GOLD.ordinal
        } == true
        val hasTimeTrialRecord = data.ghosts.values.any { it.isValid } ||
            data.timeTrialBestTimes.values.any { it.isFinite() && it > 0f }

        return when (item.id) {
            // Paints
            "crimson_pulse" -> totalMedals >= 1
            "solar_gold" -> totalMedals >= 3
            "ultraviolet" -> totalMedals >= 6
            "emerald_apex" -> goldPlusCount >= 3
            "obsidian_chrome" -> hasApex
            // Glows
            "hot_magenta" -> data.stats.totalNearMisses >= NEAR_MISSES_HOT_MAGENTA
            "amber_flare" -> data.stats.totalCleanLaps >= CLEAN_LAPS_AMBER_FLARE
            "mint_laser" -> data.stats.totalDistanceM >= DIST_MINT_LASER_M
            "violet_plasma" -> data.stats.totalDistanceM >= DIST_VIOLET_PLASMA_M
            "hyper_white" -> allCleared
            // Rims
            "turbo_amber" -> data.stats.totalPerfectLaunches >= PERFECT_LAUNCHES_TURBO_AMBER
            "neon_magenta" -> hasTimeTrialRecord
            "prism_chrome" -> data.endless.bestDistanceM >= ENDLESS_PRISM_CHROME_M
            // Bonus LUTs
            "emerald_midnight" -> rainlineGold
            "chrome_dawn" -> chromeViaductGold
            else -> false
        }
    }

    fun evaluate(
        data: SaveData,
        levels: List<LevelDefinition> = Levels.all,
    ): GarageUnlockResult {
        val g = data.garage
        val paints = LinkedHashSet(g.unlockedPaintIds)
        val glows = LinkedHashSet(g.unlockedGlowIds)
        val rims = LinkedHashSet(g.unlockedRimIds)
        val luts = LinkedHashSet(g.unlockedLutIds)
        val newlyUnlocked = ArrayList<GarageItem>()

        for (item in GarageCatalog.all) {
            val targetSet = when (item.category) {
                GarageCategory.PAINT -> paints
                GarageCategory.GLOW -> glows
                GarageCategory.RIM -> rims
                GarageCategory.LUT -> luts
            }
            if (!targetSet.contains(item.id) && shouldUnlock(item, data, levels)) {
                targetSet.add(item.id)
                newlyUnlocked.add(item)
            }
        }

        val updated = g.copy(
            unlockedPaintIds = paints,
            unlockedGlowIds = glows,
            unlockedRimIds = rims,
            unlockedLutIds = luts,
        )
        return GarageUnlockResult(updatedGarage = updated, newlyUnlocked = newlyUnlocked)
    }
}
