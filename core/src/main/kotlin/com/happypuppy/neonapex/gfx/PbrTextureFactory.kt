package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.utils.Disposable
import com.happypuppy.neonapex.sim.ColorGradePreset
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class PbrMaterialTextures(
    val albedo: Texture,
    val normal: Texture,
    val arm: Texture,       // R = AO, G = Roughness, B = Metallic
    val emissive: Texture,  // RGB = Emissive color, A = intensity scale
    private val onDispose: (() -> Unit)? = null,
) : Disposable {
    override fun dispose() {
        onDispose?.invoke()
        albedo.dispose()
        normal.dispose()
        arm.dispose()
        emissive.dispose()
    }
}

class PbrTextureFactory(
    val contextReloadTracker: GlContextReloadTracker = GlContextReloadTracker(),
) : Disposable {
    val road: PbrMaterialTextures
    val metal: PbrMaterialTextures
    val building: PbrMaterialTextures
    val car: PbrMaterialTextures
    val luts: Map<ColorGradePreset, Texture>
    val whitePixel: Texture

    val contextReloadGeneration: Long
        get() = contextReloadTracker.generation

    init {
        road = createManagedMaterial(512) { generateWetAsphaltPixmaps(512) }
        metal = createManagedMaterial(128) { generateBrushedMetalPixmaps(128) }
        building = createManagedMaterial(256) { generateSkyscraperPixmaps(256) }
        car = createManagedMaterial(128) { generateCarPaintPixmaps(128) }
        luts = ColorGradePreset.entries.associateWith { buildLutTexture(it) }
        whitePixel = buildSolidTexture(1f, 1f, 1f, 1f)
    }

    private fun generateWetAsphaltPixmaps(size: Int): Array<Pixmap> {
        val albedoPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val normalPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val armPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val emiPm = Pixmap(size, size, Pixmap.Format.RGBA8888)

        val heightField = FloatArray(size * size)
        val puddleField = FloatArray(size * size)
        val gritField = FloatArray(size * size)
        val patchField = FloatArray(size * size)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val idx = y * size + x
                val patch = tileableFbm(u * 5f, v * 5f, 5, 3, 29)
                val grain = tileableFbm(u * 32f, v * 32f, 32, 3, 17)
                val coarseGrit = tileableFbm(u * 64f, v * 64f, 64, 2, 73)
                val fine = hash2d(x, y, 91)
                val pebble = (fine * fine * 0.55f + coarseGrit * 0.45f)
                val puddleNoise = tileableFbm(u * 3f, v * 3f, 3, 3, 43)
                // Keep occasional realistic damp patches rather than flooding the whole road
                val trackBias = 0.05f * sin(u * PI.toFloat() * 4f)
                val puddle = smoothstep(0.66f, 0.82f, puddleNoise + trackBias)
                puddleField[idx] = puddle
                gritField[idx] = pebble
                patchField[idx] = patch
                // Damp patches soften height slightly while dry asphalt keeps crisp aggregate relief
                heightField[idx] = (grain * 0.42f + pebble * 0.58f) * (1f - puddle * 0.65f)
            }
        }

        for (y in 0 until size) {
            val v = y.toFloat() / size
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val idx = y * size + x
                val puddle = puddleField[idx]
                val h = heightField[idx]
                val pebble = gritField[idx]
                val patch = patchField[idx]

                // Subtle tire-wear tracks along the four wheel zones
                val rut = (
                    kotlin.math.exp(-((u - 0.16f) * (u - 0.16f)) / 0.0022f) +
                        kotlin.math.exp(-((u - 0.37f) * (u - 0.37f)) / 0.0022f) +
                        kotlin.math.exp(-((u - 0.63f) * (u - 0.63f)) / 0.0022f) +
                        kotlin.math.exp(-((u - 0.84f) * (u - 0.84f)) / 0.0022f)
                    ).coerceIn(0f, 1f)

                // Subtle transverse asphalt seam / crack every slab repeat
                val seamDist = min(v, 1f - v)
                val seam = (1f - smoothstep(0.0f, 0.008f, seamDist)) * 0.45f

                // Textured charcoal tarmac with distinct aggregate stone speckle + patch variation
                val wetDarken = (1f - puddle * 0.34f) * (1f - rut * 0.14f) * (1f - seam * 0.5f)
                val stoneVal = 0.075f + patch * 0.048f + pebble * 0.095f + (h - 0.5f) * 0.04f
                var r = stoneVal * 0.96f * wetDarken
                var g = stoneVal * 1.00f * wetDarken
                var b = stoneVal * 1.08f * wetDarken

                var er = 0f
                var eg = 0f
                var eb = 0f
                var ea = 0f
                var isPaint = false

                // Outer edge neon-tinted strips (U near 0.03 and 0.97)
                val edgeLeft = abs(u - 0.032f) < 0.011f
                val edgeRight = abs(u - 0.968f) < 0.011f
                if (edgeLeft) {
                    r = 0.15f; g = 0.85f; b = 1.0f
                    er = 0.08f; eg = 0.82f; eb = 1.0f; ea = 0.50f
                    isPaint = true
                } else if (edgeRight) {
                    r = 1.0f; g = 0.18f; b = 0.62f
                    er = 1.0f; eg = 0.12f; eb = 0.58f; ea = 0.50f
                    isPaint = true
                }

                // Double center highway line (U near 0.5)
                val centerLine = abs(abs(u - 0.5f) - 0.012f) < 0.0055f
                if (centerLine) {
                    val wear = 0.82f + pebble * 0.18f
                    r = 0.95f * wetDarken * wear; g = 0.72f * wetDarken * wear; b = 0.18f * wetDarken * wear
                    er = 0.95f; eg = 0.62f; eb = 0.12f; ea = 0.22f
                    isPaint = true
                }

                // Dashed lane dividers at U = 0.265 and U = 0.735
                val isDash = ((v * 4f) % 1f) < 0.48f
                val laneDash = isDash && (abs(u - 0.265f) < 0.006f || abs(u - 0.735f) < 0.006f)
                if (laneDash) {
                    val wear = 0.78f + pebble * 0.22f
                    r = 0.74f * wetDarken * wear; g = 0.84f * wetDarken * wear; b = 0.92f * wetDarken * wear
                    er = 0.35f; eg = 0.65f; eb = 0.85f; ea = 0.14f
                    isPaint = true
                }

                // Normal from height gradient (stronger micro-relief on dry aggregate)
                val hL = heightField[y * size + (x - 1 + size) % size]
                val hR = heightField[y * size + (x + 1) % size]
                val hD = heightField[((y - 1 + size) % size) * size + x]
                val hU = heightField[((y + 1) % size) * size + x]
                val strength = (5.2f * (1f - puddle * 0.72f)) * (if (isPaint) 0.5f else 1f)
                var nx = (hL - hR) * strength
                var ny = (hD - hU) * strength
                var nz = 1f
                val invLen = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= invLen; ny *= invLen; nz *= invLen

                // ARM: AO, Roughness (rough textured asphalt = 0.78, damp patches = 0.18), Metallic (dielectric)
                val ao = (0.72f + h * 0.28f - seam * 0.35f).coerceIn(0f, 1f)
                val dryRough = 0.78f + (pebble - 0.5f) * 0.16f - rut * 0.08f
                val roughness = (dryRough * (1f - puddle) + 0.18f * puddle)
                    .coerceIn(0.14f, 0.94f)
                val metallic = (0.02f + puddle * 0.04f).coerceIn(0f, 1f)

                albedoPm.drawPixel(x, y, packRgba(r, g, b, 1f))
                normalPm.drawPixel(x, y, packRgba(nx * 0.5f + 0.5f, ny * 0.5f + 0.5f, nz * 0.5f + 0.5f, 1f))
                armPm.drawPixel(x, y, packRgba(ao, roughness, metallic, 1f))
                emiPm.drawPixel(x, y, packRgba(er, eg, eb, ea))
            }
        }

        return arrayOf(albedoPm, normalPm, armPm, emiPm)
    }

    private fun generateBrushedMetalPixmaps(size: Int): Array<Pixmap> {
        val albedoPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val normalPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val armPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val emiPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val heights = FloatArray(size * size)

        for (y in 0 until size) {
            val v = y.toFloat() / size
            val streak = tileableFbm(0.5f, v * 32f, 32, 2, 101)
            for (x in 0 until size) {
                val u = x.toFloat() / size
                val fine = tileableFbm(u * 6f, v * 32f, 32, 2, 203)
                val seam = if (abs(v - 0.5f) < 0.015f || abs(u - 0.5f) < 0.015f) -0.35f else 0f
                heights[y * size + x] = (streak * 0.5f + fine * 0.5f + seam).coerceIn(0f, 1f)
            }
        }

        for (y in 0 until size) {
            for (x in 0 until size) {
                val h = heights[y * size + x]
                val hL = heights[y * size + (x - 1 + size) % size]
                val hR = heights[y * size + (x + 1) % size]
                val hD = heights[((y - 1 + size) % size) * size + x]
                val hU = heights[((y + 1) % size) * size + x]
                var nx = (hL - hR) * 2.0f
                var ny = (hD - hU) * 2.0f
                var nz = 1f
                val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= inv; ny *= inv; nz *= inv

                val base = 0.24f + h * 0.16f
                albedoPm.drawPixel(x, y, packRgba(base * 0.90f, base * 0.96f, base * 1.08f, 1f))
                normalPm.drawPixel(x, y, packRgba(nx * 0.5f + 0.5f, ny * 0.5f + 0.5f, nz * 0.5f + 0.5f, 1f))
                val rough = (0.24f + (1f - h) * 0.18f).coerceIn(0.15f, 0.55f)
                armPm.drawPixel(x, y, packRgba(0.75f + h * 0.25f, rough, 0.88f, 1f))
                emiPm.drawPixel(x, y, packRgba(0f, 0f, 0f, 0f))
            }
        }
        return arrayOf(albedoPm, normalPm, armPm, emiPm)
    }

    private fun generateSkyscraperPixmaps(size: Int): Array<Pixmap> {
        val albedoPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val normalPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val armPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val emiPm = Pixmap(size, size, Pixmap.Format.RGBA8888)

        val cols = 10
        val rows = 20
        val heights = FloatArray(size * size)
        val isGlass = BooleanArray(size * size)

        for (y in 0 until size) {
            val vCell = (y.toFloat() / size) * rows
            val fy = vCell - floor(vCell)
            for (x in 0 until size) {
                val uCell = (x.toFloat() / size) * cols
                val fx = uCell - floor(uCell)
                val glass = fx in 0.18f..0.82f && fy in 0.24f..0.78f
                isGlass[y * size + x] = glass
                heights[y * size + x] = if (glass) 0.16f else 0.90f
            }
        }

        for (y in 0 until size) {
            val row = ((y.toFloat() / size) * rows).toInt()
            val fy = (y.toFloat() / size) * rows - row
            for (x in 0 until size) {
                val col = ((x.toFloat() / size) * cols).toInt()
                val idx = y * size + x
                val glass = isGlass[idx]

                val hL = heights[y * size + (x - 1 + size) % size]
                val hR = heights[y * size + (x + 1) % size]
                val hD = heights[((y - 1 + size) % size) * size + x]
                val hU = heights[((y + 1) % size) * size + x]
                var nx = (hL - hR) * 3.0f
                var ny = (hD - hU) * 3.0f
                var nz = 1f
                val inv = 1f / sqrt(nx * nx + ny * ny + nz * nz)
                nx *= inv; ny *= inv; nz *= inv

                val cellRand = hash2d(col, row, 773)
                val floorBand = hash2d(0, row, 317)
                val lit = glass && (cellRand > 0.72f || (floorBand > 0.84f && cellRand > 0.45f))

                var er = 0f; var eg = 0f; var eb = 0f; var ea = 0f
                if (lit) {
                    val palettePick = hash2d(col + 13, row + 7, 509)
                    val vertGrad = 0.55f + 0.45f * (1f - fy)
                    when {
                        palettePick < 0.48f -> { // Cool cyan office light
                            er = 0.12f * vertGrad; eg = 0.78f * vertGrad; eb = 1.0f * vertGrad; ea = 0.62f
                        }
                        palettePick < 0.80f -> { // Warm amber interior
                            er = 1.0f * vertGrad; eg = 0.60f * vertGrad; eb = 0.22f * vertGrad; ea = 0.58f
                        }
                        else -> { // Neon magenta signage window
                            er = 1.0f * vertGrad; eg = 0.15f * vertGrad; eb = 0.68f * vertGrad; ea = 0.66f
                        }
                    }
                }

                if (glass) {
                    albedoPm.drawPixel(x, y, packRgba(0.06f, 0.09f, 0.14f, 1f))
                    armPm.drawPixel(x, y, packRgba(0.90f, 0.11f, 0.72f, 1f))
                } else {
                    val concrete = 0.13f + hash2d(x, y, 31) * 0.04f
                    albedoPm.drawPixel(x, y, packRgba(concrete, concrete * 1.05f, concrete * 1.18f, 1f))
                    armPm.drawPixel(x, y, packRgba(0.72f, 0.74f, 0.22f, 1f))
                }
                normalPm.drawPixel(x, y, packRgba(nx * 0.5f + 0.5f, ny * 0.5f + 0.5f, nz * 0.5f + 0.5f, 1f))
                emiPm.drawPixel(x, y, packRgba(er, eg, eb, ea))
            }
        }
        return arrayOf(albedoPm, normalPm, armPm, emiPm)
    }

    private fun generateCarPaintPixmaps(size: Int): Array<Pixmap> {
        val albedoPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val normalPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val armPm = Pixmap(size, size, Pixmap.Format.RGBA8888)
        val emiPm = Pixmap(size, size, Pixmap.Format.RGBA8888)

        for (y in 0 until size) {
            for (x in 0 until size) {
                // Subtle diagonal carbon-fiber weave + metallic flake
                val weave = ((x / 2 + y / 2) and 1).toFloat()
                val flake = (hash2d(x, y, 991) - 0.5f) * 0.08f
                val base = 0.88f + weave * 0.08f + flake
                val nx = ((weave - 0.5f) * 0.16f + flake) * 0.5f + 0.5f
                val ny = (((((x + 1) / 2 + y / 2) and 1) - 0.5f) * 0.16f) * 0.5f + 0.5f
                albedoPm.drawPixel(x, y, packRgba(base, base, base, 1f))
                normalPm.drawPixel(x, y, packRgba(nx, ny, 0.98f, 1f))
                armPm.drawPixel(x, y, packRgba(0.95f, 0.15f + weave * 0.04f, 0.84f, 1f))
                emiPm.drawPixel(x, y, packRgba(0f, 0f, 0f, 0f))
            }
        }
        return arrayOf(albedoPm, normalPm, armPm, emiPm)
    }

    /**
     * Generates a 16x16x16 3D LUT flattened into a 256x16 2D strip (x = b * 16 + r, y = g).
     */
    private fun buildLutTexture(preset: ColorGradePreset): Texture {
        val dim = 16
        val data = ManagedProceduralTextureData(
            generator = {
                val pm = Pixmap(dim * dim, dim, Pixmap.Format.RGBA8888)
                for (b in 0 until dim) {
                    val bf = b / (dim - 1f)
                    for (g in 0 until dim) {
                        val gf = g / (dim - 1f)
                        for (r in 0 until dim) {
                            val rf = r / (dim - 1f)
                            val graded = gradeColor(rf, gf, bf, preset)
                            pm.drawPixel(b * dim + r, g, packRgba(graded[0], graded[1], graded[2], 1f))
                        }
                    }
                }
                pm
            },
            useMipMaps = false,
            contextReloadTracker = contextReloadTracker,
            initialWidth = dim * dim,
            initialHeight = dim,
        )
        val tex = Texture(data)
        tex.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge)
        return tex
    }

    private fun gradeColor(rIn: Float, gIn: Float, bIn: Float, preset: ColorGradePreset): FloatArray {
        var r = rIn
        var g = gIn
        var b = bIn
        val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
        val shadowWeight = (1f - smoothstep(0.0f, 0.55f, luma))
        val highWeight = smoothstep(0.45f, 1.0f, luma)

        when (preset) {
            ColorGradePreset.CYBER_DUSK -> {
                // Deep teal shadows, vibrant magenta-amber highlights, punchy S-curve
                r = sCurve(r, 1.14f) + highWeight * 0.06f - shadowWeight * 0.03f
                g = sCurve(g, 1.10f) + shadowWeight * 0.025f
                b = sCurve(b, 1.12f) + shadowWeight * 0.075f + highWeight * 0.02f
                val sat = applySaturation(r, g, b, 1.18f)
                r = sat[0]; g = sat[1]; b = sat[2]
            }
            ColorGradePreset.TOKYO_RAIN -> {
                // Cool emerald-cyan shadows, crisp electric neon highlights
                r = sCurve(r, 1.08f) * 0.92f + highWeight * 0.04f
                g = sCurve(g, 1.12f) * 1.04f + shadowWeight * 0.04f
                b = sCurve(b, 1.15f) * 1.08f + shadowWeight * 0.06f
                val sat = applySaturation(r, g, b, 1.12f)
                r = sat[0]; g = sat[1]; b = sat[2]
            }
            ColorGradePreset.AMBER_HORIZON -> {
                // Indigo shadows, warm rose-gold highlights
                r = sCurve(r, 1.16f) * 1.09f + highWeight * 0.08f + shadowWeight * 0.03f
                g = sCurve(g, 1.06f) * 0.94f + highWeight * 0.03f
                b = sCurve(b, 1.12f) * 1.03f + shadowWeight * 0.08f
                val sat = applySaturation(r, g, b, 1.24f)
                r = sat[0]; g = sat[1]; b = sat[2]
            }
            ColorGradePreset.NOIR_CHROME -> {
                // Bleach-bypass cinematic high contrast with cool chrome shadow tint
                val sat = applySaturation(r, g, b, 0.52f)
                r = sCurve(sat[0], 1.32f) - shadowWeight * 0.02f
                g = sCurve(sat[1], 1.30f) + shadowWeight * 0.01f
                b = sCurve(sat[2], 1.32f) + shadowWeight * 0.04f
            }
            ColorGradePreset.EMERALD_MIDNIGHT -> {
                // Deep jade shadows, luminous mint-teal highlights, rain-soaked contrast
                r = sCurve(r, 1.15f) * 0.84f + highWeight * 0.02f
                g = sCurve(g, 1.16f) * 1.10f + shadowWeight * 0.06f
                b = sCurve(b, 1.12f) * 0.98f + shadowWeight * 0.05f
                val sat = applySaturation(r, g, b, 1.18f)
                r = sat[0]; g = sat[1]; b = sat[2]
            }
            ColorGradePreset.CHROME_DAWN -> {
                // Cool silver-violet midtones with crisp rose-platinum dawn highlights
                val sat = applySaturation(r, g, b, 0.78f)
                r = sCurve(sat[0], 1.20f) + highWeight * 0.09f + shadowWeight * 0.02f
                g = sCurve(sat[1], 1.16f) + highWeight * 0.03f
                b = sCurve(sat[2], 1.20f) + shadowWeight * 0.06f + highWeight * 0.07f
            }
        }
        return floatArrayOf(r.coerceIn(0f, 1f), g.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun sCurve(x: Float, contrast: Float): Float {
        val centered = (x - 0.5f) * contrast + 0.5f
        val c = centered.coerceIn(0f, 1f)
        // Blend smoothstep slightly for filmic toe and shoulder
        val smooth = c * c * (3f - 2f * c)
        return c * 0.72f + smooth * 0.28f
    }

    private fun applySaturation(r: Float, g: Float, b: Float, sat: Float): FloatArray {
        val l = 0.2126f * r + 0.7152f * g + 0.0722f * b
        return floatArrayOf(
            l + (r - l) * sat,
            l + (g - l) * sat,
            l + (b - l) * sat,
        )
    }

    private fun createManagedMaterial(
        size: Int,
        generatePixmaps: () -> Array<Pixmap>,
    ): PbrMaterialTextures {
        val cache = ProceduralMaterialChannelCache(
            channelCount = 4,
            generateAll = generatePixmaps,
            disposeResource = { pm -> pm.dispose() },
        )
        val albedo = finishManagedMipTexture(size) { cache.take(0) }
        val normal = finishManagedMipTexture(size) { cache.take(1) }
        val arm = finishManagedMipTexture(size) { cache.take(2) }
        val emi = finishManagedMipTexture(size) { cache.take(3) }
        return PbrMaterialTextures(
            albedo = albedo,
            normal = normal,
            arm = arm,
            emissive = emi,
            onDispose = { cache.disposeRemaining() },
        )
    }

    private fun finishManagedMipTexture(size: Int, generator: () -> Pixmap): Texture {
        val data = ManagedProceduralTextureData(
            generator = generator,
            useMipMaps = true,
            contextReloadTracker = contextReloadTracker,
            initialWidth = size,
            initialHeight = size,
        )
        val tex = Texture(data)
        tex.setFilter(Texture.TextureFilter.MipMapLinearLinear, Texture.TextureFilter.Linear)
        tex.setWrap(Texture.TextureWrap.Repeat, Texture.TextureWrap.Repeat)
        return tex
    }

    private fun buildSolidTexture(r: Float, g: Float, b: Float, a: Float): Texture {
        val data = ManagedProceduralTextureData(
            generator = {
                val pm = Pixmap(1, 1, Pixmap.Format.RGBA8888)
                pm.drawPixel(0, 0, packRgba(r, g, b, a))
                pm
            },
            useMipMaps = false,
            contextReloadTracker = contextReloadTracker,
            initialWidth = 1,
            initialHeight = 1,
        )
        return Texture(data)
    }

    override fun dispose() {
        road.dispose()
        metal.dispose()
        building.dispose()
        car.dispose()
        luts.values.forEach { it.dispose() }
        whitePixel.dispose()
    }

    companion object {
        private fun packRgba(r: Float, g: Float, b: Float, a: Float): Int {
            val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            val ai = (a.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
            return (ri shl 24) or (gi shl 16) or (bi shl 8) or ai
        }

        private fun hash2d(x: Int, y: Int, seed: Int): Float {
            var n = x * 374761393 + y * 668265263 + seed * 1442695041
            n = (n xor (n ushr 13)) * 1274126177
            n = n xor (n ushr 16)
            return (n and 0x7fffffff) / 2147483647f
        }

        private fun tileableValueNoise(x: Float, y: Float, period: Int, seed: Int): Float {
            val xi = floor(x).toInt()
            val yi = floor(y).toInt()
            val fx = x - xi
            val fy = y - yi
            val sx = fx * fx * (3f - 2f * fx)
            val sy = fy * fy * (3f - 2f * fy)

            val x0 = ((xi % period) + period) % period
            val x1 = (x0 + 1) % period
            val y0 = ((yi % period) + period) % period
            val y1 = (y0 + 1) % period

            val n00 = hash2d(x0, y0, seed)
            val n10 = hash2d(x1, y0, seed)
            val n01 = hash2d(x0, y1, seed)
            val n11 = hash2d(x1, y1, seed)
            val nx0 = n00 + (n10 - n00) * sx
            val nx1 = n01 + (n11 - n01) * sx
            return nx0 + (nx1 - nx0) * sy
        }

        private fun tileableFbm(x: Float, y: Float, period: Int, octaves: Int, seed: Int): Float {
            var sum = 0f
            var amp = 0.5f
            var freq = 1f
            var norm = 0f
            for (o in 0 until octaves) {
                sum += tileableValueNoise(x * freq, y * freq, (period * freq).toInt().coerceAtLeast(1), seed + o * 59) * amp
                norm += amp
                amp *= 0.5f
                freq *= 2f
            }
            return sum / norm
        }

        private fun smoothstep(edge0: Float, edge1: Float, x: Float): Float {
            val t = ((x - edge0) / (edge1 - edge0)).coerceIn(0f, 1f)
            return t * t * (3f - 2f * t)
        }
    }
}
