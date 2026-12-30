package com.happypuppy.neonapex.ui

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.happypuppy.neonapex.sim.RadioStation
import kotlin.math.cos
import kotlin.math.sin

/**
 * Zero-allocation ShapeRenderer vector glyphs and rounded-card drawing helpers.
 * Uses precomputed trig tables so rendering icons and borders never allocates on the JVM heap.
 */
object UiIcons {
    private const val TWO_PI = 6.2831855f
    private const val SUN_RAYS = 8
    private val COS_8 = FloatArray(SUN_RAYS) { i -> cos(i * (TWO_PI / SUN_RAYS)) }
    private val SIN_8 = FloatArray(SUN_RAYS) { i -> sin(i * (TWO_PI / SUN_RAYS)) }

    private const val CORNER_SEGS = 6
    private val CORNER_COS = FloatArray(CORNER_SEGS + 1) { i -> cos(i * (1.5707964f / CORNER_SEGS)) }
    private val CORNER_SIN = FloatArray(CORNER_SEGS + 1) { i -> sin(i * (1.5707964f / CORNER_SEGS)) }

    private const val MEDAL_PTS = 8
    private val MEDAL_COS = FloatArray(MEDAL_PTS) { i -> cos(i * (TWO_PI / MEDAL_PTS) - 1.5707964f) }
    private val MEDAL_SIN = FloatArray(MEDAL_PTS) { i -> sin(i * (TWO_PI / MEDAL_PTS) - 1.5707964f) }

    /**
     * Filled rounded rectangle rendered purely via ShapeRenderer.ShapeType.Filled primitives.
     */
    fun drawRoundedRectFilled(
        shapes: ShapeRenderer,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radius: Float,
    ) {
        val r = radius.coerceAtMost(minOf(w, h) * 0.5f).coerceAtLeast(0f)
        if (r <= 0.5f) {
            shapes.rect(x, y, w, h)
            return
        }
        // Center body + horizontal/vertical strips (mutually non-overlapping)
        shapes.rect(x + r, y, w - 2f * r, h)
        shapes.rect(x, y + r, r, h - 2f * r)
        shapes.rect(x + w - r, y + r, r, h - 2f * r)
        // Four non-overlapping quarter-circle fans so semi-transparent cards never double-blend corners
        val cxTR = x + w - r
        val cyTR = y + h - r
        val cxTL = x + r
        val cyTL = y + h - r
        val cxBL = x + r
        val cyBL = y + r
        val cxBR = x + w - r
        val cyBR = y + r
        for (i in 0 until CORNER_SEGS) {
            val c0 = CORNER_COS[i] * r
            val s0 = CORNER_SIN[i] * r
            val c1 = CORNER_COS[i + 1] * r
            val s1 = CORNER_SIN[i + 1] * r
            shapes.triangle(cxTR, cyTR, cxTR + c0, cyTR + s0, cxTR + c1, cyTR + s1)
            shapes.triangle(cxTL, cyTL, cxTL - c0, cyTL + s0, cxTL - c1, cyTL + s1)
            shapes.triangle(cxBL, cyBL, cxBL - c0, cyBL - s0, cxBL - c1, cyBL - s1)
            shapes.triangle(cxBR, cyBR, cxBR + c0, cyBR - s0, cxBR + c1, cyBR - s1)
        }
    }

    /**
     * Crisp uniform-thickness rounded border rendered with ShapeRenderer.ShapeType.Filled
     * so 1-2 px strokes stay consistent across GLES 3.0 mobile drivers (where glLineWidth may clamp to 1).
     */
    fun drawRoundedRectBorder(
        shapes: ShapeRenderer,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        radius: Float,
        thickness: Float,
    ) {
        val r = radius.coerceAtMost(minOf(w, h) * 0.5f).coerceAtLeast(0f)
        val t = thickness.coerceAtLeast(1f)
        val innerR = (r - t * 0.5f).coerceAtLeast(0f)

        // Straight edges
        shapes.rect(x + r, y, w - 2f * r, t)
        shapes.rect(x + r, y + h - t, w - 2f * r, t)
        shapes.rect(x, y + r, t, h - 2f * r)
        shapes.rect(x + w - t, y + r, t, h - 2f * r)

        if (r <= 0.5f) return

        // Corner arcs via short rectLines (zero alloc using precomputed trig tables)
        val cxTR = x + w - r
        val cyTR = y + h - r
        val cxTL = x + r
        val cyTL = y + h - r
        val cxBL = x + r
        val cyBL = y + r
        val cxBR = x + w - r
        val cyBR = y + r

        for (i in 0 until CORNER_SEGS) {
            val c0 = CORNER_COS[i] * innerR
            val s0 = CORNER_SIN[i] * innerR
            val c1 = CORNER_COS[i + 1] * innerR
            val s1 = CORNER_SIN[i + 1] * innerR
            // Top-right (+c, +s)
            shapes.rectLine(cxTR + c0, cyTR + s0, cxTR + c1, cyTR + s1, t)
            // Top-left (-c, +s)
            shapes.rectLine(cxTL - c0, cyTL + s0, cxTL - c1, cyTL + s1, t)
            // Bottom-left (-c, -s)
            shapes.rectLine(cxBL - c0, cyBL - s0, cxBL - c1, cyBL - s1, t)
            // Bottom-right (+c, -s)
            shapes.rectLine(cxBR + c0, cyBR - s0, cxBR + c1, cyBR - s1, t)
        }
    }

    fun drawLeftChevron(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.triangle(cx - 22f, cy, cx + 14f, cy + 22f, cx + 14f, cy - 22f)
    }

    fun drawRightChevron(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.triangle(cx + 22f, cy, cx - 14f, cy + 22f, cx - 14f, cy - 22f)
    }

    fun drawBrakeIcon(shapes: ShapeRenderer, rect: UiRect, color: Color, scale: Float = 1f) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        val barW = 11f * scale
        val barH = 36f * scale
        val halfGap = 5f * scale
        shapes.rect(cx - halfGap - barW, cy - barH * 0.5f, barW, barH)
        shapes.rect(cx + halfGap, cy - barH * 0.5f, barW, barH)
    }

    fun drawBoostIcon(
        shapes: ShapeRenderer,
        rect: UiRect,
        color: Color,
        centerYOffset: Float = 0f,
    ) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY + centerYOffset
        shapes.triangle(cx - 2f, cy + 22f, cx - 22f, cy - 14f, cx + 2f, cy - 2f)
        shapes.triangle(cx + 20f, cy + 22f, cx, cy - 14f, cx + 24f, cy - 2f)
    }

    /**
     * Draws a crisp, zero-allocation horizontal Nitro charge fill meter pill inside [rect].
     */
    fun drawBoostNitroMeter(
        shapes: ShapeRenderer,
        rect: UiRect,
        fraction: Float,
        trackColor: Color,
        trackBorderColor: Color,
        fillColor: Color,
    ) {
        val barPadX = 12f
        val barH = 10f
        val barY = rect.y + 10f
        val barX = rect.x + barPadX
        val barW = (rect.width - barPadX * 2f).coerceAtLeast(16f)
        val radius = barH * 0.5f

        shapes.color = trackColor
        drawRoundedRectFilled(shapes, barX, barY, barW, barH, radius)

        val f = fraction.coerceIn(0f, 1f)
        if (f > 0.01f) {
            val fillW = (barW * f).coerceAtLeast(barH * 0.85f).coerceAtMost(barW)
            shapes.color = fillColor
            drawRoundedRectFilled(shapes, barX, barY, fillW, barH, radius)
        }

        shapes.color = trackBorderColor
        drawRoundedRectBorder(shapes, barX, barY, barW, barH, radius, 1.4f)
    }

    /**
     * Draws a subtle outer amber-to-green launch ring around `btnBoost` synced with [StartLightState].
     * On daytime tracks a thin dark halo sits under the ring so contrast stays >= 3.0:1 over bright sky.
     * Under [reducedMotion], renders a clean static ring with zero pulse halo animation.
     * Zero heap allocations: reuses caller-provided [scratchColor].
     */
    fun drawBoostStartLightRing(
        shapes: ShapeRenderer,
        rect: UiRect,
        ringColor: Color,
        darkHaloColor: Color,
        alpha: Float,
        beatPulse: Float,
        reducedMotion: Boolean,
        daytime: Boolean,
        extraPad: Float,
        scratchColor: Color,
    ) {
        if (alpha <= 0.01f) return

        val basePad = 4f + extraPad
        val ringThick = 3.0f
        val ringRadius = 14f + basePad

        if (!reducedMotion && beatPulse > 0.01f) {
            val expand = (1f - beatPulse) * 6.5f
            val haloPad = basePad + 2.5f + expand
            scratchColor.set(ringColor.r, ringColor.g, ringColor.b, (0.40f * beatPulse * alpha).coerceIn(0f, 0.55f))
            shapes.color = scratchColor
            drawRoundedRectBorder(
                shapes,
                rect.x - haloPad,
                rect.y - haloPad,
                rect.width + haloPad * 2f,
                rect.height + haloPad * 2f,
                14f + haloPad,
                2.0f,
            )
        }

        // High-contrast backing halo on daytime Solar Sprint so amber/green pop against bright sky.
        if (daytime) {
            val darkPad = basePad + 1.2f
            scratchColor.set(darkHaloColor.r, darkHaloColor.g, darkHaloColor.b, (0.86f * alpha).coerceIn(0f, 0.92f))
            shapes.color = scratchColor
            drawRoundedRectBorder(
                shapes,
                rect.x - darkPad,
                rect.y - darkPad,
                rect.width + darkPad * 2f,
                rect.height + darkPad * 2f,
                14f + darkPad,
                ringThick + 2.4f,
            )
        }

        val ringAlpha = if (reducedMotion) 0.94f else (0.94f * alpha).coerceIn(0f, 1f)
        scratchColor.set(ringColor.r, ringColor.g, ringColor.b, ringAlpha)
        shapes.color = scratchColor
        drawRoundedRectBorder(
            shapes,
            rect.x - basePad,
            rect.y - basePad,
            rect.width + basePad * 2f,
            rect.height + basePad * 2f,
            ringRadius,
            ringThick,
        )
    }

    fun drawPauseIcon(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.rect(cx - 9f, cy - 13f, 6.5f, 26f)
        shapes.rect(cx + 2.5f, cy - 13f, 6.5f, 26f)
    }

    fun drawInspectorIcon(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val x = rect.centerX - 13f
        val y = rect.centerY - 11f
        shapes.rect(x, y, 26f, 4.5f)
        shapes.rect(x, y + 9f, 26f, 4.5f)
        shapes.rect(x, y + 18f, 26f, 4.5f)
    }

    fun drawCameraIcon(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val x = rect.centerX - 15f
        val y = rect.centerY - 9f
        shapes.rect(x, y, 21f, 18f)
        shapes.triangle(x + 21f, y + 9f, x + 31f, y + 17f, x + 31f, y + 1f)
    }

    fun drawAutopilotIcon(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.triangle(cx, cy + 14f, cx - 12f, cy - 11f, cx + 12f, cy - 11f)
    }

    fun drawTimeOfDayIcon(
        shapes: ShapeRenderer,
        rect: UiRect,
        daytime: Boolean,
        sunColor: Color,
        moonColor: Color,
        cutoutColor: Color,
    ) {
        val cx = rect.centerX
        val cy = rect.centerY
        if (daytime) {
            shapes.color = sunColor
            shapes.circle(cx, cy, 8.5f, 18)
            for (i in 0 until SUN_RAYS) {
                val c = COS_8[i]
                val s = SIN_8[i]
                shapes.rectLine(cx + c * 11.5f, cy + s * 11.5f, cx + c * 17f, cy + s * 17f, 2.6f)
            }
        } else {
            shapes.color = moonColor
            shapes.circle(cx - 1f, cy, 11.5f, 20)
            shapes.color = cutoutColor
            shapes.circle(cx + 4.5f, cy + 3.5f, 9.5f, 20)
        }
    }

    fun drawMuteIcon(
        shapes: ShapeRenderer,
        rect: UiRect,
        muted: Boolean,
        activeColor: Color,
        mutedColor: Color,
    ) {
        val cx = rect.centerX - 10f
        val cy = rect.centerY
        shapes.color = if (muted) mutedColor else activeColor
        shapes.rect(cx - 4f, cy - 5.5f, 7f, 11f)
        shapes.triangle(cx + 3f, cy - 5.5f, cx + 3f, cy + 5.5f, cx + 13f, cy + 12f)
        shapes.triangle(cx + 3f, cy - 5.5f, cx + 13f, cy + 12f, cx + 13f, cy - 12f)
        if (muted) {
            shapes.color = mutedColor
            shapes.rectLine(cx + 16f, cy + 8f, cx + 26f, cy - 8f, 2.8f)
            shapes.rectLine(cx + 16f, cy - 8f, cx + 26f, cy + 8f, 2.8f)
        } else {
            shapes.rectLine(cx + 17f, cy + 5f, cx + 19f, cy - 5f, 2.4f)
            shapes.rectLine(cx + 22f, cy + 10f, cx + 25f, cy - 10f, 2.4f)
        }
    }

    fun drawRadioEqualizer(
        shapes: ShapeRenderer,
        x: Float,
        baseY: Float,
        station: RadioStation,
        muted: Boolean,
        uiClock: Float,
        activeColor: Color,
        inactiveColor: Color,
        slashColor: Color,
    ) {
        val eqActive = station.isMusic && !muted
        if (eqActive) {
            shapes.color = activeColor
            val rate = station.bpm / 60f
            for (b in 0 until 4) {
                val ph = uiClock * rate * 3.1415927f + b * 1.35f
                val h = 6f + (0.5f + 0.5f * sin(ph)) * 16f
                shapes.rect(x + b * 7.5f, baseY, 4.5f, h)
            }
        } else {
            shapes.color = inactiveColor
            for (b in 0 until 4) {
                shapes.rect(x + b * 7.5f, baseY, 4.5f, 5.5f)
            }
            shapes.color = slashColor
            shapes.rectLine(x - 2f, baseY + 20f, x + 28f, baseY - 1f, 2.4f)
        }
    }

    fun drawCloseIcon(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        val d = 9f
        shapes.rectLine(cx - d, cy - d, cx + d, cy + d, 3f)
        shapes.rectLine(cx - d, cy + d, cx + d, cy - d, 3f)
    }

    /**
     * Drawn vector help glyph (circle ring + inner question-mark hook and dot; zero ASCII "?").
     */
    fun drawHelpIcon(shapes: ShapeRenderer, rect: UiRect, color: Color, innerBg: Color) {
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.color = color
        shapes.circle(cx, cy, 13.5f, 20)
        shapes.color = innerBg
        shapes.circle(cx, cy, 10.8f, 20)
        shapes.color = color
        // Top hook of "?"
        shapes.rectLine(cx - 4f, cy + 4.5f, cx - 1.5f, cy + 7.2f, 2.4f)
        shapes.rectLine(cx - 1.5f, cy + 7.2f, cx + 2.5f, cy + 7.2f, 2.4f)
        shapes.rectLine(cx + 2.5f, cy + 7.2f, cx + 4.5f, cy + 4.2f, 2.4f)
        shapes.rectLine(cx + 4.5f, cy + 4.2f, cx + 0.2f, cy + 0.8f, 2.4f)
        shapes.rectLine(cx + 0.2f, cy + 0.8f, cx, cy - 2.6f, 2.4f)
        // Dot
        shapes.circle(cx, cy - 6.6f, 1.9f, 8)
    }

    fun drawBackArrow(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.rectLine(cx - 8f, cy, cx + 10f, cy, 3f)
        shapes.rectLine(cx - 9f, cy, cx, cy + 8.5f, 3f)
        shapes.rectLine(cx - 9f, cy, cx, cy - 8.5f, 3f)
    }

    fun drawHomeIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.triangle(cx, cy + 10f, cx - 11f, cy + 1f, cx + 11f, cy + 1f)
        shapes.rect(cx - 7.5f, cy - 9f, 15f, 10f)
    }

    fun drawTracksIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        // Checkered flag silhouette
        shapes.rect(cx - 8f, cy - 10f, 2.6f, 20f)
        shapes.rect(cx - 5.5f, cy + 1f, 14f, 8.5f)
    }

    fun drawMedalBadge(
        shapes: ShapeRenderer,
        cx: Float,
        cy: Float,
        radius: Float,
        fillColor: Color,
        rimColor: Color,
        ribbonColor: Color,
    ) {
        // Ribbons behind medal
        shapes.color = ribbonColor
        shapes.triangle(cx - radius * 0.65f, cy - radius * 0.25f, cx - radius * 0.1f, cy - radius * 0.25f, cx - radius * 0.85f, cy - radius * 1.4f)
        shapes.triangle(cx + radius * 0.65f, cy - radius * 0.25f, cx + radius * 0.1f, cy - radius * 0.25f, cx + radius * 0.85f, cy - radius * 1.4f)
        // Outer octagonal crest
        shapes.color = rimColor
        for (i in 0 until MEDAL_PTS) {
            val j = (i + 1) % MEDAL_PTS
            shapes.triangle(
                cx,
                cy,
                cx + MEDAL_COS[i] * radius,
                cy + MEDAL_SIN[i] * radius,
                cx + MEDAL_COS[j] * radius,
                cy + MEDAL_SIN[j] * radius,
            )
        }
        // Inner core circle
        shapes.color = fillColor
        shapes.circle(cx, cy, radius * 0.72f, 20)
        // Inner highlight diamond
        shapes.color = rimColor
        val d = radius * 0.34f
        shapes.triangle(cx, cy + d, cx - d * 0.75f, cy, cx + d * 0.75f, cy)
        shapes.triangle(cx, cy - d, cx - d * 0.75f, cy, cx + d * 0.75f, cy)
    }

    fun drawDriftMiniIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.rectLine(cx - 10f, cy - 6f, cx - 2f, cy + 2f, 2.4f)
        shapes.rectLine(cx - 2f, cy + 2f, cx + 6f, cy + 6f, 2.4f)
        shapes.triangle(cx + 11f, cy + 7f, cx + 3f, cy + 9.5f, cx + 5.5f, cy + 2f)
    }

    fun drawBoostPadMiniIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.triangle(cx, cy + 9f, cx - 9f, cy - 1f, cx + 9f, cy - 1f)
        shapes.triangle(cx, cy + 1f, cx - 9f, cy - 9f, cx + 9f, cy - 9f)
    }

    fun drawCheckpointMiniIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.rect(cx - 10f, cy - 9f, 3.2f, 18f)
        shapes.rect(cx + 6.8f, cy - 9f, 3.2f, 18f)
        shapes.rect(cx - 10f, cy + 5.8f, 20f, 3.5f)
    }

    fun drawSteerMiniIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.triangle(cx - 12f, cy, cx - 4f, cy + 7f, cx - 4f, cy - 7f)
        shapes.triangle(cx + 12f, cy, cx + 4f, cy + 7f, cx + 4f, cy - 7f)
    }

    /**
     * Crisp 8-tooth gear glyph for Settings buttons (zero alloc via precomputed COS_8 / SIN_8).
     */
    fun drawSettingsIcon(shapes: ShapeRenderer, rect: UiRect, color: Color, innerBg: Color) {
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.color = color
        for (i in 0 until SUN_RAYS) {
            val c = COS_8[i]
            val s = SIN_8[i]
            shapes.rectLine(cx + c * 7.5f, cy + s * 7.5f, cx + c * 13.5f, cy + s * 13.5f, 4.4f)
        }
        shapes.circle(cx, cy, 10.2f, 20)
        shapes.color = innerBg
        shapes.circle(cx, cy, 4.8f, 16)
    }

    /**
     * Crisp info ("i") badge glyph for About buttons (never raw ASCII "i").
     */
    fun drawAboutIcon(shapes: ShapeRenderer, rect: UiRect, color: Color, innerBg: Color) {
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.color = color
        shapes.circle(cx, cy, 13.5f, 20)
        shapes.color = innerBg
        shapes.circle(cx, cy, 10.8f, 20)
        shapes.color = color
        shapes.circle(cx, cy + 5.6f, 2.0f, 10)
        shapes.rect(cx - 1.8f, cy - 7.8f, 3.6f, 9.6f)
    }

    /**
     * Crisp sports-car front silhouette glyph for Garage buttons.
     */
    fun drawGarageIcon(shapes: ShapeRenderer, rect: UiRect, color: Color, accent: Color) {
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.color = color
        // Wheels
        shapes.rect(cx - 12.5f, cy - 9.5f, 4.8f, 6.2f)
        shapes.rect(cx + 7.7f, cy - 9.5f, 4.8f, 6.2f)
        // Lower body
        drawRoundedRectFilled(shapes, cx - 13.5f, cy - 5.5f, 27f, 8.8f, 3f)
        // Roof cabin trapezoid
        shapes.triangle(cx - 10f, cy + 3f, cx - 6f, cy + 10.5f, cx + 6f, cy + 10.5f)
        shapes.triangle(cx - 10f, cy + 3f, cx + 6f, cy + 10.5f, cx + 10f, cy + 3f)
        // Headlight accents
        shapes.color = accent
        shapes.rect(cx - 10.8f, cy - 2.4f, 5.2f, 2.6f)
        shapes.rect(cx + 5.6f, cy - 2.4f, 5.2f, 2.6f)
    }

    /**
     * Crisp stacked-layers diamond glyph for Mode selector buttons.
     */
    fun drawModesIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        // Top diamond
        shapes.triangle(cx, cy + 10f, cx - 10f, cy + 4f, cx + 10f, cy + 4f)
        shapes.triangle(cx, cy - 2f, cx - 10f, cy + 4f, cx + 10f, cy + 4f)
        // Lower chevron stripes
        shapes.rectLine(cx - 9.5f, cy - 1.5f, cx, cy - 6.5f, 2.4f)
        shapes.rectLine(cx, cy - 6.5f, cx + 9.5f, cy - 1.5f, 2.4f)
        shapes.rectLine(cx - 9.5f, cy - 6.0f, cx, cy - 11.0f, 2.4f)
        shapes.rectLine(cx, cy - 11.0f, cx + 9.5f, cy - 6.0f, 2.4f)
    }

    /**
     * Neon Apex "A" apex emblem matching ic_launcher_fg.xml / ic_splash_icon.xml.
     */
    fun drawApexEmblem(
        shapes: ShapeRenderer,
        cx: Float,
        cy: Float,
        halfSize: Float,
        primaryColor: Color,
        accentColor: Color,
    ) {
        // Left & right slanted legs of stylized "A"
        shapes.color = primaryColor
        val apexY = cy + halfSize
        val baseY = cy - halfSize
        val outerW = halfSize * 0.92f
        val innerW = halfSize * 0.34f
        val midY = cy - halfSize * 0.08f
        val thick = halfSize * 0.42f

        // Left leg quad
        shapes.triangle(cx, apexY, cx - outerW, baseY, cx - outerW + thick, baseY)
        shapes.triangle(cx, apexY, cx - outerW + thick, baseY, cx, midY)
        // Right leg quad
        shapes.triangle(cx, apexY, cx + outerW - thick, baseY, cx + outerW, baseY)
        shapes.triangle(cx, apexY, cx, midY, cx + outerW - thick, baseY)

        // Magenta speed crossbar
        shapes.color = accentColor
        val barY = cy - halfSize * 0.62f
        val barH = halfSize * 0.28f
        shapes.triangle(cx - innerW * 1.65f, barY, cx + innerW * 1.65f, barY, cx + innerW * 1.85f, barY + barH)
        shapes.triangle(cx - innerW * 1.65f, barY, cx + innerW * 1.85f, barY + barH, cx - innerW * 1.85f, barY + barH)
    }

    /**
     * Accessible ON/OFF pill switch with non-color state cue (checkmark inside checked thumb).
     * Zero allocations.
     */
    fun drawSwitchToggle(
        shapes: ShapeRenderer,
        x: Float,
        cy: Float,
        w: Float,
        h: Float,
        checked: Boolean,
        trackOnColor: Color,
        trackOffColor: Color,
        thumbOnColor: Color,
        thumbOffColor: Color,
        checkColor: Color,
        trackOffBorderColor: Color? = null,
    ) {
        val r = h * 0.5f
        val y = cy - r
        shapes.color = if (checked) trackOnColor else trackOffColor
        drawRoundedRectFilled(shapes, x, y, w, h, r)
        if (!checked && trackOffBorderColor != null) {
            shapes.color = trackOffBorderColor
            drawRoundedRectBorder(shapes, x, y, w, h, r, 1.5f)
        }

        val thumbR = r - 3.5f
        val thumbCx = if (checked) x + w - r else x + r
        shapes.color = if (checked) thumbOnColor else thumbOffColor
        shapes.circle(thumbCx, cy, thumbR, 16)

        if (checked) {
            // Crisp checkmark cue inside checked thumb so state never relies on color alone.
            shapes.color = checkColor
            shapes.rectLine(thumbCx - 4.2f, cy - 0.3f, thumbCx - 1.2f, cy - 3.5f, 2.0f)
            shapes.rectLine(thumbCx - 1.2f, cy - 3.5f, thumbCx + 4.4f, cy + 3.4f, 2.0f)
        }
    }

    fun drawMinusIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.rect(cx - 8f, cy - 1.6f, 16f, 3.2f)
    }

    fun drawPlusIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        shapes.rect(cx - 8f, cy - 1.6f, 16f, 3.2f)
        shapes.rect(cx - 1.6f, cy - 8f, 3.2f, 16f)
    }

    fun drawLockIcon(
        shapes: ShapeRenderer,
        cx: Float,
        cy: Float,
        color: Color,
        cutoutColor: Color,
    ) {
        // Shackle loop
        shapes.color = color
        shapes.circle(cx, cy + 5f, 8.5f, 16)
        shapes.color = cutoutColor
        shapes.circle(cx, cy + 5f, 5.2f, 14)
        // Lock body
        shapes.color = color
        drawRoundedRectFilled(shapes, cx - 10.5f, cy - 11f, 21f, 15.5f, 3f)
        // Keyhole dot + slot
        shapes.color = cutoutColor
        shapes.circle(cx, cy - 2f, 2.4f, 10)
        shapes.rect(cx - 1.2f, cy - 7f, 2.4f, 5f)
    }

    fun drawExternalLinkIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        // Bottom-left open square
        shapes.rectLine(cx - 8f, cy - 8f, cx + 4f, cy - 8f, 2.2f)
        shapes.rectLine(cx - 8f, cy - 8f, cx - 8f, cy + 4f, 2.2f)
        shapes.rectLine(cx - 8f, cy + 4f, cx - 2f, cy + 4f, 2.2f)
        shapes.rectLine(cx + 4f, cy - 8f, cx + 4f, cy - 2f, 2.2f)
        // Diagonal arrow out top-right
        shapes.rectLine(cx - 1f, cy - 1f, cx + 8f, cy + 8f, 2.2f)
        shapes.rectLine(cx + 2f, cy + 8f, cx + 8f, cy + 8f, 2.2f)
        shapes.rectLine(cx + 8f, cy + 2f, cx + 8f, cy + 8f, 2.2f)
    }

    fun drawShieldCheckIcon(
        shapes: ShapeRenderer,
        cx: Float,
        cy: Float,
        color: Color,
        checkColor: Color,
    ) {
        shapes.color = color
        shapes.rect(cx - 7.5f, cy - 0.5f, 15f, 8.5f)
        shapes.triangle(cx - 7.5f, cy - 0.5f, cx + 7.5f, cy - 0.5f, cx, cy - 9.5f)
        shapes.color = checkColor
        shapes.rectLine(cx - 3.8f, cy + 1f, cx - 1f, cy - 2.2f, 2.0f)
        shapes.rectLine(cx - 1f, cy - 2.2f, cx + 4.2f, cy + 3.6f, 2.0f)
    }

    fun drawTrashIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        // Lid
        shapes.rect(cx - 9f, cy + 5.5f, 18f, 2.6f)
        shapes.rect(cx - 3.5f, cy + 8f, 7f, 2.4f)
        // Bin body
        shapes.rect(cx - 7f, cy - 9f, 14f, 13f)
    }

    fun drawPageChevronLeft(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.rectLine(cx + 4f, cy + 10f, cx - 6f, cy, 3.2f)
        shapes.rectLine(cx - 6f, cy, cx + 4f, cy - 10f, 3.2f)
    }

    fun drawPageChevronRight(shapes: ShapeRenderer, rect: UiRect, color: Color) {
        shapes.color = color
        val cx = rect.centerX
        val cy = rect.centerY
        shapes.rectLine(cx - 4f, cy + 10f, cx + 6f, cy, 3.2f)
        shapes.rectLine(cx + 6f, cy, cx - 4f, cy - 10f, 3.2f)
    }

    fun drawLicenseIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color, innerBg: Color) {
        shapes.color = color
        drawRoundedRectFilled(shapes, cx - 7.5f, cy - 9.5f, 15f, 19f, 2f)
        shapes.color = innerBg
        shapes.rect(cx - 4.5f, cy + 4.5f, 9f, 2f)
        shapes.rect(cx - 4.5f, cy + 0.5f, 9f, 2f)
        shapes.rect(cx - 4.5f, cy - 3.5f, 6f, 2f)
    }

    fun drawStarIcon(shapes: ShapeRenderer, cx: Float, cy: Float, color: Color) {
        shapes.color = color
        // Crisp 4-point arcade star + diagonals
        shapes.triangle(cx, cy + 10f, cx - 3.2f, cy + 2f, cx + 3.2f, cy + 2f)
        shapes.triangle(cx, cy - 10f, cx - 3.2f, cy - 2f, cx + 3.2f, cy - 2f)
        shapes.triangle(cx - 10f, cy, cx - 2f, cy + 3.2f, cx - 2f, cy - 3.2f)
        shapes.triangle(cx + 10f, cy, cx + 2f, cy + 3.2f, cx + 2f, cy - 3.2f)
        shapes.rect(cx - 3.2f, cy - 3.2f, 6.4f, 6.4f)
    }

    /**
     * Renders a closed procedural 2D track spline minimap with glow pass, crisp road ribbon,
     * and start/finish line tick. Zero allocations using caller-owned scratch buffers.
     */
    fun drawTrackMinimap(
        shapes: ShapeRenderer,
        coords: FloatArray,
        pointCount: Int,
        startTick: FloatArray,
        glowColor: Color,
        lineColor: Color,
        startColor: Color,
    ) {
        if (pointCount < 3) return
        // Outer subtle road ribbon glow
        shapes.color = glowColor
        for (i in 0 until pointCount) {
            val next = (i + 1) % pointCount
            val x0 = coords[i * 2]
            val y0 = coords[i * 2 + 1]
            val x1 = coords[next * 2]
            val y1 = coords[next * 2 + 1]
            shapes.rectLine(x0, y0, x1, y1, 7.5f)
        }
        // Inner crisp spline line
        shapes.color = lineColor
        for (i in 0 until pointCount) {
            val next = (i + 1) % pointCount
            val x0 = coords[i * 2]
            val y0 = coords[i * 2 + 1]
            val x1 = coords[next * 2]
            val y1 = coords[next * 2 + 1]
            shapes.rectLine(x0, y0, x1, y1, 3.0f)
        }
        // Start / finish perpendicular tick
        shapes.color = startColor
        shapes.rectLine(startTick[0], startTick[1], startTick[2], startTick[3], 4.2f)
    }

    /**
     * Renders a horizontal 4-pod arcade racing start-light gantry ([RED] [RED] [AMBER] [GREEN]).
     * Zero heap allocations: caller supplies pre-allocated colors and updates [scratchColor].
     *
     * Colorblind-safe non-color cues:
     * - Distinct left-to-right lens positions (1 -> 2 -> 3 -> 4).
     * - Bright outer ring, inner hot-core, and active base bar vs dark recessed unlit sockets.
     * - Distinct silhouette glyphs inside lit lenses: stop bar (Red), caution diamond (Amber),
     *   and forward launch chevron (Green).
     */
    fun drawStartLightGantry(
        shapes: ShapeRenderer,
        centerX: Float,
        centerY: Float,
        stage: StartLightStage,
        alpha: Float,
        beatPulse: Float,
        daytime: Boolean,
        scratchColor: Color,
        housingColor: Color,
        bezelBorderColor: Color,
        socketColor: Color,
        socketRingColor: Color,
        redColor: Color,
        redCoreColor: Color,
        amberColor: Color,
        amberCoreColor: Color,
        greenColor: Color,
        greenCoreColor: Color,
        glyphDarkColor: Color,
        shadowColor: Color,
    ) {
        if (stage == StartLightStage.HIDDEN || alpha <= 0.01f) return

        val housingW = 364f
        val housingH = 104f
        val housingX = centerX - housingW * 0.5f
        val housingY = centerY - housingH * 0.5f
        val radius = 18f
        val podSpacing = 82f
        val podRadius = 27f
        val podCy = centerY + 3f

        // Soft drop shadow behind housing for crisp readability on daytime skies
        scratchColor.set(shadowColor.r, shadowColor.g, shadowColor.b, (if (daytime) 0.58f else 0.42f) * alpha)
        shapes.color = scratchColor
        drawRoundedRectFilled(shapes, housingX - 4f, housingY - 5f, housingW + 8f, housingH + 8f, radius + 3f)

        // Compact overhead gantry mounting brackets
        val mountW = 26f
        val mountH = 10f
        val mountY = housingY + housingH - 1f
        scratchColor.set(housingColor.r, housingColor.g, housingColor.b, 0.96f * alpha)
        shapes.color = scratchColor
        shapes.rect(centerX - 116f - mountW * 0.5f, mountY, mountW, mountH)
        shapes.rect(centerX + 116f - mountW * 0.5f, mountY, mountW, mountH)
        scratchColor.set(bezelBorderColor.r, bezelBorderColor.g, bezelBorderColor.b, 0.85f * alpha)
        shapes.color = scratchColor
        shapes.rect(centerX - 116f - mountW * 0.5f, mountY + mountH - 2f, mountW, 2f)
        shapes.rect(centerX + 116f - mountW * 0.5f, mountY + mountH - 2f, mountW, 2f)

        // Main dark anodized gantry housing + crisp outer border
        scratchColor.set(housingColor.r, housingColor.g, housingColor.b, (if (daytime) 0.98f else 0.95f) * alpha)
        shapes.color = scratchColor
        drawRoundedRectFilled(shapes, housingX, housingY, housingW, housingH, radius)

        val borderColor = if (stage.greenLit) greenColor else bezelBorderColor
        scratchColor.set(borderColor.r, borderColor.g, borderColor.b, (if (stage.greenLit || daytime) 0.98f else 0.85f) * alpha)
        shapes.color = scratchColor
        drawRoundedRectBorder(shapes, housingX, housingY, housingW, housingH, radius, if (stage.greenLit || daytime) 3f else 2.2f)

        // Thin divider rails separating the 4 recessed pods
        scratchColor.set(socketRingColor.r, socketRingColor.g, socketRingColor.b, 0.40f * alpha)
        shapes.color = scratchColor
        shapes.rect(centerX - podSpacing - 1f, housingY + 14f, 2f, housingH - 28f)
        shapes.rect(centerX - 1f, housingY + 14f, 2f, housingH - 28f)
        shapes.rect(centerX + podSpacing - 1f, housingY + 14f, 2f, housingH - 28f)

        for (i in 0 until 4) {
            val podCx = centerX + (i - 1.5f) * podSpacing
            val lit = when (i) {
                0 -> stage.redOneLit
                1 -> stage.redTwoLit
                2 -> stage.amberLit
                else -> stage.greenLit
            }
            val lensColor = when (i) {
                0, 1 -> redColor
                2 -> amberColor
                else -> greenColor
            }
            val coreColor = when (i) {
                0, 1 -> redCoreColor
                2 -> amberCoreColor
                else -> greenCoreColor
            }

            // Outer visor bevel above each socket
            scratchColor.set(socketRingColor.r, socketRingColor.g, socketRingColor.b, (if (lit) 0.55f else 0.30f) * alpha)
            shapes.color = scratchColor
            shapes.rect(podCx - podRadius * 0.72f, podCy + podRadius + 3f, podRadius * 1.44f, 3f)

            if (lit) {
                // Multi-layer glow halo (extra bloom on green GO and beat flash when motion enabled)
                val greenBonus = if (i == 3) 6f else 0f
                val pulseR = beatPulse * 6f
                scratchColor.set(lensColor.r, lensColor.g, lensColor.b, (if (i == 3) 0.24f else 0.16f) * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx, podCy, podRadius + 13f + greenBonus + pulseR, 28)

                scratchColor.set(lensColor.r, lensColor.g, lensColor.b, (if (i == 3) 0.38f else 0.28f) * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx, podCy, podRadius + 6f + greenBonus * 0.4f + pulseR * 0.5f, 28)

                // High-contrast bright outer ring
                scratchColor.set(coreColor.r, coreColor.g, coreColor.b, 0.96f * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx, podCy, podRadius + 2.2f, 28)

                // Saturated lit lens face + soft bright inner core
                scratchColor.set(lensColor.r, lensColor.g, lensColor.b, 1.0f * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx, podCy, podRadius - 1.2f, 28)

                scratchColor.set(coreColor.r, coreColor.g, coreColor.b, 0.42f * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx - 2f, podCy + 3f, podRadius * 0.62f, 22)

                // Subtle top-left specular glass glint
                scratchColor.set(coreColor.r, coreColor.g, coreColor.b, 0.65f * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx - 9f, podCy + 11f, 4.5f, 12)

                // Colorblind-safe non-color shape cues inside each lit pod
                scratchColor.set(glyphDarkColor.r, glyphDarkColor.g, glyphDarkColor.b, 0.92f * alpha)
                shapes.color = scratchColor
                when (i) {
                    0, 1 -> {
                        // Red stop cue: crisp horizontal bar
                        shapes.rect(podCx - 11f, podCy - 3.6f, 22f, 7.2f)
                    }
                    2 -> {
                        // Amber ready cue: crisp solid diamond
                        shapes.triangle(podCx, podCy + 12f, podCx - 11f, podCy, podCx + 11f, podCy)
                        shapes.triangle(podCx, podCy - 12f, podCx - 11f, podCy, podCx + 11f, podCy)
                    }
                    else -> {
                        // Green GO cue: bold right-pointing forward launch chevron / play arrow
                        shapes.triangle(podCx - 8f, podCy + 13f, podCx - 8f, podCy - 13f, podCx + 12f, podCy)
                    }
                }

                // Bright status bar below active pod
                scratchColor.set(coreColor.r, coreColor.g, coreColor.b, 0.95f * alpha)
                shapes.color = scratchColor
                drawRoundedRectFilled(shapes, podCx - 22f, housingY + 8f, 44f, 6f, 3f)
            } else {
                // Unlit recessed socket with clear matte rim
                scratchColor.set(socketRingColor.r, socketRingColor.g, socketRingColor.b, 0.72f * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx, podCy, podRadius + 1.5f, 24)

                scratchColor.set(socketColor.r, socketColor.g, socketColor.b, 0.96f * alpha)
                shapes.color = scratchColor
                shapes.circle(podCx, podCy, podRadius - 1.5f, 24)

                // Dim status bar below unlit pod
                scratchColor.set(socketRingColor.r, socketRingColor.g, socketRingColor.b, 0.42f * alpha)
                shapes.color = scratchColor
                drawRoundedRectFilled(shapes, podCx - 14f, housingY + 9f, 28f, 4f, 2f)
            }
        }
    }

    /**
     * Renders a translucent split-edge steering guide along the left or right safe screen edge.
     * Supports graceful fade-out to `0f` idle alpha while retaining a crisp outer rim glow
     * whenever the player's thumb holds that edge zone.
     * Zero heap allocations: reuses caller-provided [scratchColor].
     */
    fun drawEdgeSteerGuide(
        shapes: ShapeRenderer,
        rect: UiRect,
        isLeft: Boolean,
        guideAlpha: Float,
        pressed: Boolean,
        pressedGlowAlpha: Float,
        daytime: Boolean,
        scratchColor: Color,
        bgColor: Color,
        accentColor: Color,
        chevronColor: Color,
    ) {
        val visibleGuide = guideAlpha > 0.005f
        if (!visibleGuide && !pressed) return

        val radius = 16f
        // On bright daytime Solar Sprint, deepen dark backing so chevrons stay clearly legible.
        val fillAlpha = when {
            visibleGuide -> if (daytime) (guideAlpha * 2.15f).coerceAtMost(0.76f) else (guideAlpha * 0.42f)
            else -> 0f
        } + if (pressed) pressedGlowAlpha * 0.35f else 0f

        if (fillAlpha > 0.005f) {
            scratchColor.set(bgColor.r, bgColor.g, bgColor.b, fillAlpha.coerceAtMost(0.78f))
            shapes.color = scratchColor
            drawRoundedRectFilled(shapes, rect.x, rect.y, rect.width, rect.height, radius)
        }

        // Subtle outer border while onboarding guide is visible
        if (visibleGuide) {
            val borderAlpha = if (daytime) (guideAlpha * 2.4f).coerceAtMost(0.88f) else (guideAlpha * 1.15f).coerceAtMost(0.55f)
            scratchColor.set(accentColor.r, accentColor.g, accentColor.b, borderAlpha)
            shapes.color = scratchColor
            drawRoundedRectBorder(shapes, rect.x, rect.y, rect.width, rect.height, radius, 1.5f)
        }

        // Outer thumb-edge accent rail (stays visible as subtle rim glow while pressed)
        val railAlpha = maxOf(
            if (visibleGuide) (if (daytime) (guideAlpha * 2.8f).coerceAtMost(0.95f) else (guideAlpha * 1.5f).coerceAtMost(0.72f)) else 0f,
            if (pressed) (pressedGlowAlpha * 2.8f).coerceAtMost(0.82f) else 0f,
        )
        if (railAlpha > 0.005f) {
            val railW = if (pressed) 6f else 4f
            val railX = if (isLeft) rect.x + 2f else rect.right - 2f - railW
            val railPadY = 18f
            scratchColor.set(accentColor.r, accentColor.g, accentColor.b, railAlpha)
            shapes.color = scratchColor
            drawRoundedRectFilled(shapes, railX, rect.y + railPadY, railW, rect.height - railPadY * 2f, railW * 0.5f)
        }

        // Paired subtle directional chevrons (<< left, >> right)
        val chevAlpha = maxOf(
            if (visibleGuide) (if (daytime) (guideAlpha * 2.8f).coerceAtMost(0.95f) else (guideAlpha * 1.75f).coerceAtMost(0.78f)) else 0f,
            if (pressed) (pressedGlowAlpha * 1.9f).coerceAtMost(0.58f) else 0f,
        )
        if (chevAlpha > 0.005f) {
            val cx = rect.centerX + if (isLeft) -6f else 6f
            val cy = rect.centerY
            val dir = if (isLeft) -1f else 1f
            val stroke = if (pressed) 4.0f else 3.2f
            val tipOffset = 14f
            val halfH = 19f
            val spacing = 18f

            // Primary inner chevron
            scratchColor.set(chevronColor.r, chevronColor.g, chevronColor.b, chevAlpha)
            shapes.color = scratchColor
            val c1x = cx + dir * (spacing * 0.3f)
            shapes.rectLine(c1x, cy, c1x - dir * tipOffset, cy + halfH, stroke)
            shapes.rectLine(c1x, cy, c1x - dir * tipOffset, cy - halfH, stroke)

            // Secondary trailing chevron (softer opacity for crisp directional cue)
            scratchColor.set(accentColor.r, accentColor.g, accentColor.b, chevAlpha * 0.72f)
            shapes.color = scratchColor
            val c2x = cx - dir * (spacing * 0.7f)
            shapes.rectLine(c2x, cy, c2x - dir * (tipOffset * 0.85f), cy + halfH * 0.80f, stroke * 0.88f)
            shapes.rectLine(c2x, cy, c2x - dir * (tipOffset * 0.85f), cy - halfH * 0.80f, stroke * 0.88f)
        }
    }
}
