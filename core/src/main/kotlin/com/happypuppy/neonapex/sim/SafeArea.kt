package com.happypuppy.neonapex.sim

import kotlin.math.min

/**
 * Raw non-negative screen-pixel insets from Android WindowInsets
 * (systemBars() or displayCutout()).
 */
data class SafeAreaInsets(
    val leftPx: Int = 0,
    val topPx: Int = 0,
    val rightPx: Int = 0,
    val bottomPx: Int = 0,
) {
    fun sanitized(): SafeAreaInsets = SafeAreaInsets(
        leftPx = leftPx.coerceAtLeast(0),
        topPx = topPx.coerceAtLeast(0),
        rightPx = rightPx.coerceAtLeast(0),
        bottomPx = bottomPx.coerceAtLeast(0),
    )

    companion object {
        val ZERO = SafeAreaInsets()
    }
}

/**
 * Viewport-aware HUD coordinate frame mirroring LibGDX ExtendViewport(minWorldW, minWorldH).
 * Preserves aspect ratio with zero stretching across 16:9, 20:9, and wider landscape displays,
 * and expresses safe-area bounds in Y-up virtual world units.
 */
data class HudViewportMetrics(
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val worldWidth: Float,
    val worldHeight: Float,
    val safeLeft: Float,
    val safeBottom: Float,
    val safeRight: Float,
    val safeTop: Float,
    val scalePxPerUnit: Float,
) {
    val safeWidth: Float get() = (safeRight - safeLeft).coerceAtLeast(0f)
    val safeHeight: Float get() = (safeTop - safeBottom).coerceAtLeast(0f)
    val centerX: Float get() = worldWidth * 0.5f
    val centerY: Float get() = worldHeight * 0.5f
    val safeCenterX: Float get() = (safeLeft + safeRight) * 0.5f
    val safeCenterY: Float get() = (safeBottom + safeTop) * 0.5f

    companion object {
        const val DEFAULT_VIRTUAL_W = 1280f
        const val DEFAULT_VIRTUAL_H = 720f

        fun compute(
            screenWidthPx: Int,
            screenHeightPx: Int,
            insets: SafeAreaInsets = SafeAreaInsets.ZERO,
            minWorldW: Float = DEFAULT_VIRTUAL_W,
            minWorldH: Float = DEFAULT_VIRTUAL_H,
        ): HudViewportMetrics {
            val wPx = screenWidthPx.coerceAtLeast(1)
            val hPx = screenHeightPx.coerceAtLeast(1)
            val clean = insets.sanitized()

            val scale = min(wPx / minWorldW, hPx / minWorldH).coerceAtLeast(0.0001f)
            val worldW = wPx / scale
            val worldH = hPx / scale

            val rawLeft = clean.leftPx / scale
            val rawRight = clean.rightPx / scale
            val rawTop = clean.topPx / scale
            val rawBottom = clean.bottomPx / scale

            // Clamp pathological insets so the safe rectangle never inverts.
            val maxHoriz = worldW * 0.45f
            val maxVert = worldH * 0.45f
            val insetLeft = rawLeft.coerceIn(0f, maxHoriz)
            val insetRight = rawRight.coerceIn(0f, maxHoriz)
            val insetTop = rawTop.coerceIn(0f, maxVert)
            val insetBottom = rawBottom.coerceIn(0f, maxVert)

            return HudViewportMetrics(
                screenWidthPx = wPx,
                screenHeightPx = hPx,
                worldWidth = worldW,
                worldHeight = worldH,
                safeLeft = insetLeft,
                safeBottom = insetBottom,
                safeRight = (worldW - insetRight).coerceAtLeast(insetLeft),
                safeTop = (worldH - insetTop).coerceAtLeast(insetBottom),
                scalePxPerUnit = scale,
            )
        }
    }
}
