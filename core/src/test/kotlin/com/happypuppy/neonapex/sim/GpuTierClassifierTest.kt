package com.happypuppy.neonapex.sim

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class GpuTierClassifierTest {

    @Test
    fun flagshipRenderersClassifyAsUltra() {
        val flagships = listOf(
            "Adreno (TM) 730",
            "Adreno (TM) 740",
            "Adreno (TM) 750",
            "Adreno (TM) 830",
            "Adreno740",
            "ANGLE (Qualcomm, Adreno (TM) 740, OpenGL ES 3.2)",
            "Immortalis-G715 MC11",
            "Immortalis-G720",
            "Immortalis-G925",
            "Mali-G710",
            "Mali-G715",
            "Mali-G720",
            "Mali-G810",
            "Mali-G925",
            "Mali G715 MC7",
            "Samsung Xclipse 920",
            "Xclipse 940",
        )
        for (renderer in flagships) {
            assertEquals("Expected ULTRA for '$renderer'", QualityTier.ULTRA, GpuTierClassifier.defaultTierForRenderer(renderer))
        }
    }

    @Test
    fun midTierAndUnknownRenderersDefaultToBalanced() {
        val midOrUnknown = listOf(
            null,
            "",
            "   \t  ",
            "Unknown GPU",
            "Adreno (TM) 610",
            "Adreno (TM) 642L",
            "Adreno (TM) 650",
            "Adreno (TM) 660",
            "Mali-G57 MC2",
            "Mali-G68",
            "Mali-G76",
            "Mali-G77",
            "Mali-G78",
            "Mali-G610 MC6",
            "Mali-G615",
            "Android Emulator OpenGL ES Translator (Apple M2 Max)",
            "PowerVR Rogue BXM-8-256",
        )
        for (renderer in midOrUnknown) {
            assertEquals("Expected BALANCED for '$renderer'", QualityTier.BALANCED, GpuTierClassifier.defaultTierForRenderer(renderer))
        }
    }

    @Test
    fun lowEndAndSoftwareRenderersClassifyAsBattery() {
        val lowEnd = listOf(
            "SwiftShader",
            "Android Emulator OpenGL ES Translator (SwiftShader Device (Subzero))",
            "ANGLE (Google, Vulkan 1.3.0 (SwiftShader Device (Subzero)))",
            "llvmpipe (LLVM 15.0.7, 256 bits)",
            "softpipe",
            "Generic Software Renderer",
            "Adreno (TM) 306",
            "Adreno (TM) 405",
            "Adreno (TM) 506",
            "Adreno (TM) 540",
            "Mali-400 MP",
            "Mali-T720",
            "Mali-T880",
            "Mali-G31",
            "Mali-G51",
            "Mali-G52 MC2",
            "PowerVR GE8320",
            "PowerVR SGX544",
            "PowerVR GM9446",
        )
        for (renderer in lowEnd) {
            assertEquals("Expected BATTERY for '$renderer'", QualityTier.BATTERY, GpuTierClassifier.defaultTierForRenderer(renderer))
        }
    }

    @Test
    fun savedUserQualityTierIsPreservedOnNonEmptyLoad() {
        val store = InMemorySaveStore()
        val mgr = SaveManager(store)
        val userCfg = RenderConfig()
        userCfg.applyQualityTier(QualityTier.ULTRA)
        mgr.updateSettings(userCfg)

        val reloaded = SaveManager(store)
        val res = reloaded.load()
        assertEquals(SaveLoadStatus.OK, res.status)

        val hydrated = RenderConfig()
        res.data.settings.applyTo(hydrated)
        assertEquals(QualityTier.ULTRA, hydrated.qualityTier)
    }

    @Test
    fun emptyLoadReportsEmptyDefaultAndUsesBalancedBaseline() {
        val mgr = SaveManager(InMemorySaveStore())
        val res = mgr.load()
        assertEquals(SaveLoadStatus.EMPTY_DEFAULT, res.status)
        assertEquals(QualityTier.BALANCED, res.data.settings.qualityTier)
    }

    @Test
    fun classifierIsPureKotlinWithNoAndroidOrGdxImports() {
        val coreRoot = listOf(
            File("src/main/kotlin"),
            File("core/src/main/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin from ${File(".").absolutePath}")

        val file = File(coreRoot, "com/happypuppy/neonapex/sim/GpuTierClassifier.kt")
        val text = file.readText()
        assertFalse(text.contains("import android."))
        assertFalse(text.contains("import com.badlogic.gdx."))
        assertFalse(text.contains('\u2014'))
    }
}
