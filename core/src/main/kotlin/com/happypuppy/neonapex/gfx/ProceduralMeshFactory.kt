package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.happypuppy.neonapex.sim.TrackSpline
import com.happypuppy.neonapex.sim.Tuning
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Procedurally builds 3D meshes with a unified 12-float PBR + emissive vertex layout:
 * a_position (3), a_normal (3), a_texCoord0 (2), a_color (4: rgb tint, a = emissive multiplier).
 * Convention: right-handed Y-up, local -Z = forward, +X = right, +Y = up.
 */
object ProceduralMeshFactory {
    val PBR_ATTRIBUTES = VertexAttributes(
        VertexAttribute(VertexAttributes.Usage.Position, 3, "a_position"),
        VertexAttribute(VertexAttributes.Usage.Normal, 3, "a_normal"),
        VertexAttribute(VertexAttributes.Usage.TextureCoordinates, 2, "a_texCoord0"),
        VertexAttribute(VertexAttributes.Usage.ColorUnpacked, 4, "a_color"),
    )

    private class Builder {
        private val verts = FloatArrayBuilder()
        private val inds = ShortArrayBuilder()
        private var vertexCount = 0

        fun addVertex(
            px: Float, py: Float, pz: Float,
            nx: Float, ny: Float, nz: Float,
            u: Float, v: Float,
            cr: Float, cg: Float, cb: Float, emissive: Float,
        ): Short {
            val idx = vertexCount++
            verts.add(px, py, pz, nx, ny, nz, u, v, cr, cg, cb, emissive)
            return idx.toShort()
        }

        fun addQuad(
            p0: FloatArray, p1: FloatArray, p2: FloatArray, p3: FloatArray,
            nx: Float, ny: Float, nz: Float,
            u0: Float, v0: Float, u1: Float, v1: Float,
            cr: Float, cg: Float, cb: Float, emissive: Float,
        ) {
            val i0 = addVertex(p0[0], p0[1], p0[2], nx, ny, nz, u0, v0, cr, cg, cb, emissive)
            val i1 = addVertex(p1[0], p1[1], p1[2], nx, ny, nz, u1, v0, cr, cg, cb, emissive)
            val i2 = addVertex(p2[0], p2[1], p2[2], nx, ny, nz, u1, v1, cr, cg, cb, emissive)
            val i3 = addVertex(p3[0], p3[1], p3[2], nx, ny, nz, u0, v1, cr, cg, cb, emissive)
            inds.add(i0, i1, i2, i0, i2, i3)
        }

        fun addBox(
            cx: Float, cy: Float, cz: Float,
            sx: Float, sy: Float, sz: Float,
            cr: Float, cg: Float, cb: Float, emissive: Float,
            uvScaleX: Float = 1f, uvScaleY: Float = 1f,
        ) {
            val hx = sx * 0.5f
            val hy = sy * 0.5f
            val hz = sz * 0.5f
            val x0 = cx - hx; val x1 = cx + hx
            val y0 = cy - hy; val y1 = cy + hy
            val z0 = cz - hz; val z1 = cz + hz

            // +Z face (rear)
            addQuad(
                floatArrayOf(x0, y0, z1), floatArrayOf(x1, y0, z1),
                floatArrayOf(x1, y1, z1), floatArrayOf(x0, y1, z1),
                0f, 0f, 1f, 0f, 0f, uvScaleX, uvScaleY, cr, cg, cb, emissive,
            )
            // -Z face (front)
            addQuad(
                floatArrayOf(x1, y0, z0), floatArrayOf(x0, y0, z0),
                floatArrayOf(x0, y1, z0), floatArrayOf(x1, y1, z0),
                0f, 0f, -1f, 0f, 0f, uvScaleX, uvScaleY, cr, cg, cb, emissive,
            )
            // +X face (right)
            addQuad(
                floatArrayOf(x1, y0, z1), floatArrayOf(x1, y0, z0),
                floatArrayOf(x1, y1, z0), floatArrayOf(x1, y1, z1),
                1f, 0f, 0f, 0f, 0f, uvScaleX, uvScaleY, cr, cg, cb, emissive,
            )
            // -X face (left)
            addQuad(
                floatArrayOf(x0, y0, z0), floatArrayOf(x0, y0, z1),
                floatArrayOf(x0, y1, z1), floatArrayOf(x0, y1, z0),
                -1f, 0f, 0f, 0f, 0f, uvScaleX, uvScaleY, cr, cg, cb, emissive,
            )
            // +Y face (top)
            addQuad(
                floatArrayOf(x0, y1, z1), floatArrayOf(x1, y1, z1),
                floatArrayOf(x1, y1, z0), floatArrayOf(x0, y1, z0),
                0f, 1f, 0f, 0f, 0f, uvScaleX, uvScaleX, cr, cg, cb, emissive,
            )
            // -Y face (bottom)
            addQuad(
                floatArrayOf(x0, y0, z0), floatArrayOf(x1, y0, z0),
                floatArrayOf(x1, y0, z1), floatArrayOf(x0, y0, z1),
                0f, -1f, 0f, 0f, 0f, uvScaleX, uvScaleX, cr, cg, cb, emissive,
            )
        }

        fun build(): Mesh {
            val vArr = verts.toArray()
            val iArr = inds.toArray()
            val mesh = Mesh(Mesh.VertexDataType.VertexBufferObject, true, vertexCount, iArr.size, PBR_ATTRIBUTES)
            mesh.setVertices(vArr)
            mesh.setIndices(iArr)
            return mesh
        }
    }

    /** Flat Y = 0 closed-loop wet highway ribbon + side curbs. */
    fun buildRoadRibbonMesh(track: TrackSpline): Mesh {
        val segs = Tuning.ROAD_RIBBON_SEGMENTS
        val b = Builder()
        val halfW = Tuning.ROAD_HALF_WIDTH
        val uvRepeatLen = 22f

        for (i in 0 until segs) {
            val d0 = (i.toFloat() / segs) * track.totalLength
            val d1 = ((i + 1).toFloat() / segs) * track.totalLength
            val p0 = track.sample(d0)
            val p1 = track.sample(d1)
            val v0 = d0 / uvRepeatLen
            val v1 = d1 / uvRepeatLen

            val l0 = floatArrayOf(p0.x - p0.rightX * halfW, 0f, p0.z - p0.rightZ * halfW)
            val r0 = floatArrayOf(p0.x + p0.rightX * halfW, 0f, p0.z + p0.rightZ * halfW)
            val l1 = floatArrayOf(p1.x - p1.rightX * halfW, 0f, p1.z - p1.rightZ * halfW)
            val r1 = floatArrayOf(p1.x + p1.rightX * halfW, 0f, p1.z + p1.rightZ * halfW)

            // CCW when viewed from +Y
            b.addQuad(
                l0, r0, r1, l1,
                0f, 1f, 0f,
                0f, v0, 1f, v1,
                1f, 1f, 1f, 0f,
            )
        }
        return b.build()
    }

    /** Sleek cyberpunk supercar facing -Z, resting on y = 0. */
    fun buildCarMesh(): Mesh {
        val b = Builder()
        // Lower aerodynamic chassis body
        b.addBox(0f, 0.44f, 0f, 2.05f, 0.48f, 4.35f, 1f, 1f, 1f, 0f)
        // Sloped front hood wedge
        b.addBox(0f, 0.62f, -1.25f, 1.88f, 0.24f, 1.55f, 0.94f, 0.96f, 1f, 0f)
        // Tinted aerodynamic glass canopy
        b.addBox(0f, 0.88f, 0.15f, 1.48f, 0.42f, 1.85f, 0.10f, 0.14f, 0.22f, 0f)
        // Rear engine louver deck
        b.addBox(0f, 0.72f, 1.48f, 1.72f, 0.26f, 1.15f, 0.22f, 0.24f, 0.30f, 0f)
        // Rear GT wing supports + blade
        b.addBox(-0.68f, 0.96f, 1.92f, 0.09f, 0.38f, 0.36f, 0.18f, 0.20f, 0.26f, 0f)
        b.addBox(0.68f, 0.96f, 1.92f, 0.09f, 0.38f, 0.36f, 0.18f, 0.20f, 0.26f, 0f)
        b.addBox(0f, 1.14f, 1.98f, 2.12f, 0.08f, 0.42f, 0.92f, 0.95f, 1f, 0f)

        // 4 wheels (dark rubber + glowing subtle rim rings)
        val wheelCoords = arrayOf(
            floatArrayOf(-0.98f, 0.32f, -1.32f),
            floatArrayOf(0.98f, 0.32f, -1.32f),
            floatArrayOf(-1.00f, 0.34f, 1.32f),
            floatArrayOf(1.00f, 0.34f, 1.32f),
        )
        for (w in wheelCoords) {
            b.addBox(w[0], w[1], w[2], 0.30f, 0.62f, 0.64f, 0.08f, 0.09f, 0.12f, 0f)
            val rimX = if (w[0] < 0f) w[0] - 0.155f else w[0] + 0.155f
            b.addBox(rimX, w[1], w[2], 0.03f, 0.32f, 0.32f, 0.1f, 0.95f, 1f, 2.2f)
        }

        // Front emissive LED headlights (-Z)
        b.addBox(-0.68f, 0.50f, -2.19f, 0.48f, 0.13f, 0.06f, 0.80f, 0.96f, 1.0f, 3.0f)
        b.addBox(0.68f, 0.50f, -2.19f, 0.48f, 0.13f, 0.06f, 0.80f, 0.96f, 1.0f, 3.0f)

        // Full-width cyberpunk crimson taillight bar (+Z)
        b.addBox(0f, 0.56f, 2.19f, 1.92f, 0.12f, 0.07f, 1.0f, 0.07f, 0.20f, 2.9f)

        // Twin glowing exhaust/nitro thrusters (+Z lower)
        b.addBox(-0.42f, 0.26f, 2.18f, 0.26f, 0.14f, 0.14f, 0.05f, 0.88f, 1.0f, 2.4f)
        b.addBox(0.42f, 0.26f, 2.18f, 0.26f, 0.14f, 0.14f, 0.05f, 0.88f, 1.0f, 2.4f)

        // Underglow side neon strips (reflect directly onto the wet road!)
        b.addBox(-0.96f, 0.14f, 0f, 0.08f, 0.06f, 2.90f, 0.05f, 0.92f, 1.0f, 2.1f)
        b.addBox(0.96f, 0.14f, 0f, 0.08f, 0.06f, 2.90f, 0.05f, 0.92f, 1.0f, 2.1f)

        return b.build()
    }

    /** Unit skyscraper tower (1x1x1 base, bottom at y = 0) with neon rooftop crown. */
    fun buildSkyscraperMesh(): Mesh {
        val b = Builder()
        // Main glass-and-steel tower body (UV tiled vertically for multiple floors)
        b.addBox(0f, 0.5f, 0f, 1f, 1f, 1f, 1f, 1f, 1f, 0f, uvScaleX = 1.5f, uvScaleY = 3.0f)
        // Upper setback mechanical penthouse
        b.addBox(0f, 1.045f, 0f, 0.72f, 0.09f, 0.72f, 0.55f, 0.62f, 0.75f, 0f, uvScaleX = 1f, uvScaleY = 0.5f)
        // Glowing rooftop neon crown band (uses instance tint color!)
        b.addBox(0f, 0.985f, 0f, 1.02f, 0.025f, 1.02f, 1f, 1f, 1f, 3.4f)
        // Vertical glowing corner accent spine facing the highway
        b.addBox(0f, 0.5f, 0.51f, 0.06f, 0.96f, 0.02f, 1f, 1f, 1f, 2.6f)
        return b.build()
    }

    /** Overhead cyberpunk highway gantry arch spanning the entire 20m road width. */
    fun buildGantryArchMesh(): Mesh {
        val b = Builder()
        val halfSpan = Tuning.ROAD_HALF_WIDTH + 1.4f
        val h = 9.2f
        // Left & right metallic truss legs
        b.addBox(-halfSpan, h * 0.5f, 0f, 0.95f, h, 1.25f, 0.85f, 0.90f, 0.98f, 0f)
        b.addBox(halfSpan, h * 0.5f, 0f, 0.95f, h, 1.25f, 0.85f, 0.90f, 0.98f, 0f)
        // Top structural beam
        b.addBox(0f, h + 0.45f, 0f, halfSpan * 2f + 1.2f, 0.95f, 1.35f, 0.80f, 0.86f, 0.96f, 0f)
        // Glowing underside neon strip (uses instance tint color!)
        b.addBox(0f, h - 0.08f, 0f, halfSpan * 2f - 0.6f, 0.24f, 0.42f, 1f, 1f, 1f, 4.4f)
        // Glowing vertical inner pillar neon rails
        b.addBox(-halfSpan + 0.52f, h * 0.5f, 0f, 0.16f, h - 0.4f, 0.28f, 1f, 1f, 1f, 3.6f)
        b.addBox(halfSpan - 0.52f, h * 0.5f, 0f, 0.16f, h - 0.4f, 0.28f, 1f, 1f, 1f, 3.6f)
        return b.build()
    }

    /** High-visibility checkpoint (time extension) gate arch spanning the full highway width. */
    fun buildCheckpointGateMesh(): Mesh {
        val b = Builder()
        val halfSpan = Tuning.ROAD_HALF_WIDTH + 1.8f
        val h = 10.6f

        // Chunky brushed-metal left & right pylons with wider base plinths
        b.addBox(-halfSpan, 0.55f, 0f, 2.1f, 1.1f, 2.4f, 0.78f, 0.85f, 0.92f, 0f)
        b.addBox(halfSpan, 0.55f, 0f, 2.1f, 1.1f, 2.4f, 0.78f, 0.85f, 0.92f, 0f)
        b.addBox(-halfSpan, h * 0.5f, 0f, 1.35f, h, 1.75f, 0.86f, 0.91f, 0.97f, 0f)
        b.addBox(halfSpan, h * 0.5f, 0f, 1.35f, h, 1.75f, 0.86f, 0.91f, 0.97f, 0f)
        // Upper shoulder collars framing the overhead junction
        b.addBox(-halfSpan, h - 0.5f, 0f, 1.75f, 0.9f, 2.0f, 0.80f, 0.87f, 0.95f, 0f)
        b.addBox(halfSpan, h - 0.5f, 0f, 1.75f, 0.9f, 2.0f, 0.80f, 0.87f, 0.95f, 0f)

        // Thick overhead horizontal signboard beam (y = h + 0.6f)
        b.addBox(0f, h + 0.6f, 0f, halfSpan * 2f + 2.4f, 1.45f, 1.85f, 0.78f, 0.85f, 0.95f, 0f)

        // Side & stepped diagonal accent fin blocks for a bold long-range silhouette
        b.addBox(-(halfSpan + 1.55f), h + 0.6f, 0f, 0.95f, 2.2f, 0.9f, 0.82f, 0.88f, 0.96f, 0f)
        b.addBox(halfSpan + 1.55f, h + 0.6f, 0f, 0.95f, 2.2f, 0.9f, 0.82f, 0.88f, 0.96f, 0f)
        b.addBox(-(halfSpan + 2.2f), h + 1.05f, 0f, 0.6f, 1.45f, 0.55f, 0.76f, 0.83f, 0.92f, 0f)
        b.addBox(halfSpan + 2.2f, h + 1.05f, 0f, 0.6f, 1.45f, 0.55f, 0.76f, 0.83f, 0.92f, 0f)
        // Stepped inner diagonal corner gusset blocks under the signboard beam
        b.addBox(-halfSpan + 1.15f, h - 0.35f, 0f, 1.1f, 0.55f, 1.15f, 0.80f, 0.87f, 0.95f, 0f)
        b.addBox(halfSpan - 1.15f, h - 0.35f, 0f, 1.1f, 0.55f, 1.15f, 0.80f, 0.87f, 0.95f, 0f)
        b.addBox(-halfSpan + 0.85f, h - 0.82f, 0f, 0.65f, 0.46f, 0.9f, 0.80f, 0.87f, 0.95f, 0f)
        b.addBox(halfSpan - 0.85f, h - 0.82f, 0f, 0.65f, 0.46f, 0.9f, 0.80f, 0.87f, 0.95f, 0f)

        // Bright emissive top & bottom horizontal light bars (tinted emerald-gold via u_tintEmissive)
        b.addBox(0f, h + 1.45f, 0f, halfSpan * 2f + 2.0f, 0.24f, 1.98f, 1f, 1f, 1f, 4.8f)
        b.addBox(0f, h - 0.28f, 0f, halfSpan * 2f - 0.8f, 0.28f, 1.6f, 1f, 1f, 1f, 4.8f)

        // Vertical pulsing-style segmented beacon strips along both inner pillars
        val beaconCenters = floatArrayOf(2.175f, 4.36f, 6.54f, 8.725f)
        for (by in beaconCenters) {
            b.addBox(-halfSpan + 0.74f, by, 0f, 0.18f, 1.55f, 0.56f, 1f, 1f, 1f, 4.2f)
            b.addBox(halfSpan - 0.74f, by, 0f, 0.18f, 1.55f, 0.56f, 1f, 1f, 1f, 4.2f)
        }

        // Flat low glowing threshold strip right across the road at y = 0.05f
        b.addBox(0f, 0.05f, 0f, Tuning.ROAD_HALF_WIDTH * 2f, 0.04f, 0.55f, 1f, 1f, 1f, 4.6f)

        return b.build()
    }

    /** Curved overhanging streetlamp pylon (base at x=0, y=0; arm reaches toward +X). */
    fun buildStreetlampMesh(): Mesh {
        val b = Builder()
        // Metallic vertical pole
        b.addBox(0f, 4.2f, 0f, 0.34f, 8.4f, 0.34f, 0.82f, 0.88f, 0.96f, 0f)
        // Cantilever arm reaching over the wet highway
        b.addBox(1.55f, 8.25f, 0f, 3.3f, 0.26f, 0.28f, 0.82f, 0.88f, 0.96f, 0f)
        // Emissive luminaire housing
        b.addBox(2.85f, 8.05f, 0f, 1.15f, 0.18f, 0.48f, 1f, 1f, 1f, 4.8f)
        return b.build()
    }

    /** Roadside guardrail bollard with glowing neon reflector cap. */
    fun buildBollardMesh(): Mesh {
        val b = Builder()
        b.addBox(0f, 0.62f, 0f, 0.38f, 1.24f, 0.55f, 0.78f, 0.84f, 0.92f, 0f)
        b.addBox(0f, 1.05f, 0f, 0.42f, 0.22f, 0.60f, 1f, 1f, 1f, 3.5f)
        return b.build()
    }

    /** Glowing chevron boost pad resting just above y = 0.04. */
    fun buildBoostPadMesh(): Mesh {
        val b = Builder()
        // Metallic frame rails
        b.addBox(-1.45f, 0.04f, 0f, 0.18f, 0.08f, 5.2f, 0.75f, 0.82f, 0.92f, 0f)
        b.addBox(1.45f, 0.04f, 0f, 0.18f, 0.08f, 5.2f, 0.75f, 0.82f, 0.92f, 0f)
        // Three bright glowing holo bars
        b.addBox(0f, 0.06f, -1.6f, 2.5f, 0.06f, 0.55f, 0.05f, 1.0f, 0.92f, 4.5f)
        b.addBox(0f, 0.06f, 0.0f, 2.5f, 0.06f, 0.55f, 0.05f, 1.0f, 0.92f, 4.8f)
        b.addBox(0f, 0.06f, 1.6f, 2.5f, 0.06f, 0.55f, 0.05f, 1.0f, 0.92f, 4.5f)
        return b.build()
    }

    /**
     * Tapered open volumetric light cone along -Z (for headlights) or -Y (for streetlamps).
     * Vertex alpha stores axial falloff (1 at apex -> 0 at far end).
     */
    fun buildVolumetricConeMesh(
        length: Float,
        nearRadius: Float,
        farRadius: Float,
        segments: Int = 18,
        pointDownY: Boolean = false,
    ): Mesh {
        val b = Builder()
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * (2.0 * PI).toFloat()
            val a1 = ((i + 1).toFloat() / segments) * (2.0 * PI).toFloat()
            val c0 = cos(a0); val s0 = sin(a0)
            val c1 = cos(a1); val s1 = sin(a1)

            val nx0 = c0; val nz0 = s0
            val nx1 = c1; val nz1 = s1

            if (pointDownY) {
                // Streetlamp cone going from y=0 down to y=-length
                val p0 = floatArrayOf(c0 * nearRadius, 0f, s0 * nearRadius)
                val p1 = floatArrayOf(c1 * nearRadius, 0f, s1 * nearRadius)
                val p2 = floatArrayOf(c1 * farRadius, -length, s1 * farRadius)
                val p3 = floatArrayOf(c0 * farRadius, -length, s0 * farRadius)
                val nAvgX = (nx0 + nx1) * 0.5f
                val nAvgZ = (nz0 + nz1) * 0.5f
                val nLen = sqrt(nAvgX * nAvgX + nAvgZ * nAvgZ).coerceAtLeast(1e-4f)
                b.addQuad(
                    p0, p1, p2, p3,
                    nAvgX / nLen, 0.25f, nAvgZ / nLen,
                    0f, 0f, 1f, 1f, // v=0 at apex, v=1 at far base
                    1f, 1f, 1f, 1f,
                )
            } else {
                // Headlight cone going from z=0 forward along -Z to z=-length
                val p0 = floatArrayOf(c0 * nearRadius, s0 * nearRadius, 0f)
                val p1 = floatArrayOf(c1 * nearRadius, s1 * nearRadius, 0f)
                val p2 = floatArrayOf(c1 * farRadius, s1 * farRadius, -length)
                val p3 = floatArrayOf(c0 * farRadius, s0 * farRadius, -length)
                val nAvgX = (c0 + c1) * 0.5f
                val nAvgY = (s0 + s1) * 0.5f
                val nLen = sqrt(nAvgX * nAvgX + nAvgY * nAvgY).coerceAtLeast(1e-4f)
                b.addQuad(
                    p0, p1, p2, p3,
                    nAvgX / nLen, nAvgY / nLen, 0.2f,
                    0f, 0f, 1f, 1f, // v=0 near headlight, v=1 far end
                    1f, 1f, 1f, 1f,
                )
            }
        }
        return b.build()
    }

    /** Full-screen NDC quad for post-processing passes (position xy + uv). */
    fun buildFullScreenQuad(): Mesh {
        val mesh = Mesh(
            Mesh.VertexDataType.VertexBufferObject,
            true,
            4,
            6,
            VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position"),
            VertexAttribute(VertexAttributes.Usage.TextureCoordinates, 2, "a_texCoord0"),
        )
        mesh.setVertices(
            floatArrayOf(
                -1f, -1f, 0f, 0f,
                1f, -1f, 1f, 0f,
                1f, 1f, 1f, 1f,
                -1f, 1f, 0f, 1f,
            )
        )
        mesh.setIndices(shortArrayOf(0, 1, 2, 0, 2, 3))
        return mesh
    }

    private class FloatArrayBuilder(initialCap: Int = 256) {
        private var data = FloatArray(initialCap)
        private var size = 0

        fun add(vararg values: Float) {
            if (size + values.size > data.size) {
                data = data.copyOf((data.size * 2).coerceAtLeast(size + values.size))
            }
            for (v in values) data[size++] = v
        }

        fun toArray(): FloatArray = data.copyOf(size)
    }

    private class ShortArrayBuilder(initialCap: Int = 128) {
        private var data = ShortArray(initialCap)
        private var size = 0

        fun add(vararg values: Short) {
            if (size + values.size > data.size) {
                data = data.copyOf((data.size * 2).coerceAtLeast(size + values.size))
            }
            for (v in values) data[size++] = v
        }

        fun toArray(): ShortArray = data.copyOf(size)
    }
}
