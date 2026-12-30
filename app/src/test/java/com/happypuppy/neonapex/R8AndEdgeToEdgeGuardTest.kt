package com.happypuppy.neonapex

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class R8AndEdgeToEdgeGuardTest {

    private val appRoot: File by lazy {
        listOf(
            File("."),
            File("app"),
        ).firstOrNull { File(it, "build.gradle.kts").isFile && File(it, "proguard-rules.pro").isFile }
            ?: error("Could not locate app module directory from ${File(".").absolutePath}")
    }

    @Test
    fun proguardRulesKeepOnlyJniAndAvoidBlanketSuppressions() {
        val rules = File(appRoot, "proguard-rules.pro").readText()
        assertTrue(
            "proguard-rules.pro must preserve JNI native methods",
            rules.contains("native <methods>;"),
        )
        assertTrue(
            "proguard-rules.pro must preserve line numbers for Play crash symbolication",
            rules.contains("-keepattributes SourceFile,LineNumberTable"),
        )
        assertTrue(
            "proguard-rules.pro must rename SourceFile attribute",
            rules.contains("-renamesourcefileattribute SourceFile"),
        )

        val forbidden = listOf(
            "com.badlogic.gdx.**",
            "-dontwarn",
            "-dontoptimize",
            "-dontshrink",
            "-dontobfuscate",
        )
        for (token in forbidden) {
            assertFalse(
                "proguard-rules.pro must not contain forbidden blanket rule '$token'",
                rules.contains(token),
            )
        }
    }

    @Test
    fun appBuildGradleMeetsTargetSdkR8And16KbPackagingRequirements() {
        val gradle = File(appRoot, "build.gradle.kts").readText()
        assertTrue(
            "applicationId must be com.happypuppy.neonapex",
            Regex("""applicationId\s*=\s*"com\.happypuppy\.neonapex"""").containsMatchIn(gradle),
        )
        assertTrue("minSdk must be 26", Regex("""minSdk\s*=\s*26\b""").containsMatchIn(gradle))
        assertTrue("targetSdk must be 36", Regex("""targetSdk\s*=\s*36\b""").containsMatchIn(gradle))
        assertTrue("compileSdk must be 36", Regex("""compileSdk\s*=\s*36\b""").containsMatchIn(gradle))
        assertTrue(
            "versionName default must be clean semver",
            Regex("""\?:\s*"\d+\.\d+\.\d+"""").containsMatchIn(gradle),
        )
        assertFalse(
            "release must stay unsigned when no keystore is configured (no debug signing fallback)",
            gradle.contains("""signingConfigs.getByName("debug")"""),
        )
        assertTrue("release must enable R8 minification", Regex("""isMinifyEnabled\s*=\s*true\b""").containsMatchIn(gradle))
        assertTrue("release must enable resource shrinking", Regex("""isShrinkResources\s*=\s*true\b""").containsMatchIn(gradle))
        assertTrue(
            "release must export native SYMBOL_TABLE",
            Regex("""debugSymbolLevel\s*=\s*"SYMBOL_TABLE"""").containsMatchIn(gradle),
        )
        assertTrue(
            "jniLibs packaging must disable legacy packaging for 16 KB alignment",
            Regex("""useLegacyPackaging\s*=\s*false\b""").containsMatchIn(gradle),
        )
    }

    @Test
    fun valuesV35StylesConfigureEdgeToEdgeCutoutAndSplashWithoutDeprecatedBarColors() {
        val v35 = File(appRoot, "src/main/res/values-v35/styles.xml").readText()
        assertTrue(
            "values-v35 must set windowLayoutInDisplayCutoutMode to always",
            Regex("""name="android:windowLayoutInDisplayCutoutMode">always</item>""").containsMatchIn(v35),
        )
        assertTrue("values-v35 must define windowSplashScreenBackground", v35.contains("windowSplashScreenBackground"))
        assertTrue("values-v35 must define windowSplashScreenAnimatedIcon", v35.contains("windowSplashScreenAnimatedIcon"))
        assertTrue("values-v35 must define windowSplashScreenBrandingImage", v35.contains("windowSplashScreenBrandingImage"))
        assertFalse("values-v35 must not set deprecated statusBarColor", v35.contains("statusBarColor"))
        assertFalse("values-v35 must not set deprecated navigationBarColor", v35.contains("navigationBarColor"))
    }

    @Test
    fun manifestIsOfflineFirstAndEnablesPredictiveBack() {
        val manifest = File(appRoot, "src/main/AndroidManifest.xml").readText()
        assertFalse(
            "AndroidManifest.xml must not request INTERNET permission",
            manifest.contains("android.permission.INTERNET"),
        )
        assertTrue(
            "AndroidManifest.xml must enable predictive back callback",
            manifest.contains("""android:enableOnBackInvokedCallback="true""""),
        )
    }
}
