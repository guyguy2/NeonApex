package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GarageCatalogTest {

    @Test
    fun catalogMatchesZeroIapSpecificationAndHasUniqueIds() {
        assertEquals(6, GarageCatalog.paints.size)
        assertEquals(6, GarageCatalog.glows.size)
        assertEquals(4, GarageCatalog.rims.size)
        assertEquals(2, GarageCatalog.luts.size)

        val ids = GarageCatalog.all.map { it.id }
        assertEquals("Garage item IDs must be unique", ids.size, ids.toSet().size)

        // Default items start unlocked on fresh save
        val fresh = SaveData.default()
        val eval = GarageUnlockEvaluator.evaluate(fresh)
        assertTrue("Fresh save should unlock no extra items", eval.newlyUnlocked.isEmpty())
        assertEquals(setOf(GarageSave.DEFAULT_PAINT_ID), eval.updatedGarage.unlockedPaintIds)
        assertEquals(setOf(GarageSave.DEFAULT_GLOW_ID), eval.updatedGarage.unlockedGlowIds)
        assertEquals(setOf(GarageSave.DEFAULT_RIM_ID), eval.updatedGarage.unlockedRimIds)
        assertTrue(eval.updatedGarage.unlockedLutIds.isEmpty())
    }

    @Test
    fun milestoneUnlockRulesEvaluateEveryCategoryAccurately() {
        // 1 Bronze medal -> crimson_pulse
        val oneBronze = SaveData.default().copy(
            trackProgress = mapOf("harbor_dusk" to TrackRecord(unlocked = true, bestMedal = MedalTier.BRONZE)),
        )
        val res1 = GarageUnlockEvaluator.evaluate(oneBronze)
        assertTrue(res1.updatedGarage.unlockedPaintIds.contains("crimson_pulse"))
        assertFalse(res1.updatedGarage.unlockedPaintIds.contains("solar_gold"))

        // 3 Gold medals including Track 4 & Track 5 -> solar_gold, emerald_apex, emerald_midnight, chrome_dawn
        val threeGold = SaveData.default().copy(
            trackProgress = mapOf(
                "harbor_dusk" to TrackRecord(unlocked = true, bestMedal = MedalTier.GOLD),
                "rainline_express" to TrackRecord(unlocked = true, bestMedal = MedalTier.GOLD),
                "chrome_viaduct" to TrackRecord(unlocked = true, bestMedal = MedalTier.GOLD),
            ),
        )
        val resGold = GarageUnlockEvaluator.evaluate(threeGold)
        assertTrue(resGold.updatedGarage.unlockedPaintIds.contains("solar_gold"))
        assertTrue(resGold.updatedGarage.unlockedPaintIds.contains("emerald_apex"))
        assertTrue(resGold.updatedGarage.unlockedLutIds.contains("emerald_midnight"))
        assertTrue(resGold.updatedGarage.unlockedLutIds.contains("chrome_dawn"))
        assertFalse(resGold.updatedGarage.unlockedPaintIds.contains("obsidian_chrome"))

        // All 6 tracks cleared with at least 1 Apex -> ultraviolet, obsidian_chrome, hyper_white
        val allCleared = LinkedHashMap<String, TrackRecord>()
        Levels.all.forEachIndexed { i, lvl ->
            allCleared[lvl.id] = TrackRecord(
                unlocked = true,
                bestMedal = if (i == 0) MedalTier.APEX else MedalTier.BRONZE,
            )
        }
        val resAll = GarageUnlockEvaluator.evaluate(SaveData.default().copy(trackProgress = allCleared))
        assertTrue(resAll.updatedGarage.unlockedPaintIds.contains("ultraviolet"))
        assertTrue(resAll.updatedGarage.unlockedPaintIds.contains("obsidian_chrome"))
        assertTrue(resAll.updatedGarage.unlockedGlowIds.contains("hyper_white"))

        // Lifetime stats unlocks: near-misses, clean laps, distance, perfect launches
        val statsData = SaveData.default().copy(
            stats = LifetimeStats(
                totalDistanceM = 100_000L,
                totalNearMisses = 10,
                totalCleanLaps = 3,
                totalPerfectLaunches = 5,
            ),
            endless = EndlessRecord(bestDistanceM = 5_000, bestScore = 12_000),
            timeTrialBestTimes = mapOf("harbor_dusk" to 25.0f),
        )
        val resStats = GarageUnlockEvaluator.evaluate(statsData)
        assertTrue(resStats.updatedGarage.unlockedGlowIds.contains("hot_magenta"))
        assertTrue(resStats.updatedGarage.unlockedGlowIds.contains("amber_flare"))
        assertTrue(resStats.updatedGarage.unlockedGlowIds.contains("mint_laser"))
        assertTrue(resStats.updatedGarage.unlockedGlowIds.contains("violet_plasma"))
        assertTrue(resStats.updatedGarage.unlockedRimIds.contains("turbo_amber"))
        assertTrue(resStats.updatedGarage.unlockedRimIds.contains("neon_magenta"))
        assertTrue(resStats.updatedGarage.unlockedRimIds.contains("prism_chrome"))
    }

    @Test
    fun equippedCosmeticsApplyToRenderConfigAndLockedItemsCannotBeEquipped() {
        val store = InMemorySaveStore()
        val mgr = SaveManager(store)

        // Attempt equipping locked paint must fail cleanly
        assertFalse(mgr.equipGarageItem(GarageCategory.PAINT, "crimson_pulse"))
        assertEquals(GarageSave.DEFAULT_PAINT_ID, mgr.current.garage.equippedPaintId)

        // Earn Bronze on Track 1 -> auto-unlocks crimson_pulse
        val outcome = mgr.recordTrackClear(
            level = Levels.all[0],
            finishTimeSec = 31.0f,
            bestLapSec = 31.0f,
            totalScore = 4000,
            distanceMeters = 1974f,
            nearMissCount = 12,
            cleanLaps = 3,
            perfectLaunchCount = 5,
        )
        assertTrue(outcome.newlyUnlockedGarageItems.contains("Crimson Pulse"))
        assertTrue(outcome.newlyUnlockedGarageItems.contains("Hot Magenta"))
        assertTrue(outcome.newlyUnlockedGarageItems.contains("Amber Flare"))
        assertTrue(outcome.newlyUnlockedGarageItems.contains("Turbo Amber"))

        assertTrue(mgr.equipGarageItem(GarageCategory.PAINT, "crimson_pulse"))
        assertTrue(mgr.equipGarageItem(GarageCategory.GLOW, "hot_magenta"))
        assertTrue(mgr.equipGarageItem(GarageCategory.RIM, "turbo_amber"))

        val cfg = RenderConfig()
        cfg.applyGarageSelection(mgr.current.garage)
        assertEquals("crimson_pulse", cfg.carAppearance.paintId)
        assertEquals("hot_magenta", cfg.carAppearance.glowId)
        assertEquals("turbo_amber", cfg.carAppearance.rimId)
        assertEquals(GarageCatalog.byId("crimson_pulse")!!.color, cfg.carAppearance.paintColor)
        assertEquals(GarageCatalog.byId("hot_magenta")!!.color, cfg.carAppearance.glowColor)
        assertEquals(GarageCatalog.byId("turbo_amber")!!.color, cfg.carAppearance.rimColor)

        // Bonus LUT cycling skips locked bonus LUTs and includes unlocked ones
        val baseOnly = ColorGradePreset.NOIR_CHROME.nextUnlocked(emptySet())
        assertEquals(ColorGradePreset.CYBER_DUSK, baseOnly)
        val withBonus = ColorGradePreset.NOIR_CHROME.nextUnlocked(setOf("emerald_midnight"))
        assertEquals(ColorGradePreset.EMERALD_MIDNIGHT, withBonus)
    }

    @Test
    fun garageCatalogHasNoAndroidOrGdxImports() {
        val coreRoot = listOf(File("src/main/kotlin"), File("core/src/main/kotlin"))
            .firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin")
        val text = File(coreRoot, "com/happypuppy/neonapex/sim/GarageCatalog.kt").readText()
        assertFalse(text.contains("import android."))
        assertFalse(text.contains("import com.badlogic.gdx."))
        assertFalse(text.contains('\u2014'))
    }
}
