package com.happypuppy.neonapex.sim

import java.util.Locale

/**
 * Pure-Kotlin GPU renderer classifier for choosing the first-run default [QualityTier].
 *
 * Defaults to [QualityTier.BALANCED] for mid-tier and unknown GPUs, promotes recognized flagship
 * GPUs to [QualityTier.ULTRA], and selects [QualityTier.BATTERY] for low-end GPUs and software
 * rasterizers (such as SwiftShader).
 */
object GpuTierClassifier {

    private val ADRENOS_FLAGSHIP = Regex("""\badreno(?:\s*\(tm\))?\s*[78]\d{2}\b""")
    private val ADRENOS_LOW_END = Regex("""\badreno(?:\s*\(tm\))?\s*[1-5]\d{2}\b""")
    private val MALI_FLAGSHIP = Regex("""\bmali[- ]?g(?:7[1-9]\d|8\d{2}|9\d{2})\b""")
    private val MALI_LOW_END = Regex("""\bmali[- ]?(?:[234]\d{2}|t\d{3}|g3\d|g5[12])\b""")
    private val XCLIPSE_FLAGSHIP = Regex("""\bxclipse\s*9\d{2}\b""")
    private val POWERVR_LOW_END = Regex("""\bpowervr\s*(?:rogue\s*)?(?:sgx\d{0,4}|ge\d{3,4}|gm\d{3,4}|gx\d{3,4})\b""")

    fun defaultTierForRenderer(glRenderer: String?): QualityTier {
        if (glRenderer.isNullOrBlank()) return QualityTier.BALANCED
        val normalized = glRenderer.trim().lowercase(Locale.ROOT)

        // Software rasterizers and clearly low-end mobile GPUs -> BATTERY
        if (
            normalized.contains("swiftshader") ||
            normalized.contains("llvmpipe") ||
            normalized.contains("softpipe") ||
            normalized.contains("software") ||
            normalized.contains("subzero") ||
            ADRENOS_LOW_END.containsMatchIn(normalized) ||
            MALI_LOW_END.containsMatchIn(normalized) ||
            POWERVR_LOW_END.containsMatchIn(normalized)
        ) {
            return QualityTier.BATTERY
        }

        // Flagship mobile GPUs -> ULTRA
        if (
            normalized.contains("immortalis") ||
            ADRENOS_FLAGSHIP.containsMatchIn(normalized) ||
            MALI_FLAGSHIP.containsMatchIn(normalized) ||
            XCLIPSE_FLAGSHIP.containsMatchIn(normalized)
        ) {
            return QualityTier.ULTRA
        }

        // Mid-tier and unrecognized GPUs -> BALANCED
        return QualityTier.BALANCED
    }
}
