package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.utils.Disposable
import com.happypuppy.neonapex.sim.BoostPad
import com.happypuppy.neonapex.sim.TrackSpline
import com.happypuppy.neonapex.sim.Tuning
import com.happypuppy.neonapex.sim.WeatherMood
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Principle 1: Procedural Instancing.
 * Procedurally populates 600+ architectural & roadside objects along the track spline and uploads
 * compact 12-float per-instance transforms into GLES 3.0 hardware instance buffers
 * (Mesh.enableInstancedRendering -> glDrawElementsInstanced).
 *
 * Also supports a non-instanced fallback path so toggling Principle 1 OFF in the debug overlay
 * visibly demonstrates the dramatic draw-call explosion (from ~5 instanced calls to 650+ individual draws).
 */
class InstancedGroup(
    val instancedMesh: Mesh,
    val singleMesh: Mesh,
    val instanceData: FloatArray,
    val instanceCount: Int,
    val textures: PbrMaterialTextures,
) : Disposable {

    private val tmpMat = Matrix4()
    private var instanceBufferActive = false

    init {
        require(instanceData.size == instanceCount * FLOATS_PER_INSTANCE)
        ensureInstanceBuffer()
    }

    /**
     * Enables GLES 3.0 hardware instancing and uploads the per-instance VBO if not already active.
     * Called on initial construction and lazily on the first render after [releaseInstanceBuffer].
     */
    fun ensureInstanceBuffer() {
        if (instanceBufferActive) return
        instancedMesh.enableInstancedRendering(
            true,
            instanceCount,
            VertexAttribute(VertexAttributes.Usage.Generic, 4, "a_instPosScale"),
            VertexAttribute(VertexAttributes.Usage.Generic, 4, "a_instRotScale"),
            VertexAttribute(VertexAttributes.Usage.Generic, 4, "a_instTintEmissive"),
        )
        instancedMesh.setInstanceData(instanceData, 0, instanceData.size)
        instanceBufferActive = true
    }

    /**
     * Releases the hardware instance VBO while the current EGL context is still live so context
     * loss never leaves a dead VBO handle or deletes a newly allocated handle in the next context.
     */
    fun releaseInstanceBuffer() {
        if (!instanceBufferActive) return
        instancedMesh.disableInstancedRendering()
        instanceBufferActive = false
    }

    /** Hardware-instanced single draw call (GLES 3.0 glDrawElementsInstanced). */
    fun renderInstanced(shader: ShaderProgram): Int {
        instancedMesh.render(shader, GL20.GL_TRIANGLES)
        resetInstanceAttributeDivisors(shader)
        return 1
    }

    /**
     * LibGDX's `InstanceBufferObject.unbind()` disables instance attributes without resetting
     * `glVertexAttribDivisor(loc, 0)`. With non-VAO `VertexBufferObject` meshes sharing default
     * VAO 0, a lingering divisor of 1 collapses subsequent non-instanced draws (`fsQuad`,
     * `SpriteBatch`, cars, road) to degenerate vertices at those attribute locations.
     */
    private fun resetInstanceAttributeDivisors(shader: ShaderProgram) {
        val gl30 = Gdx.gl30 ?: return
        for (i in INSTANCE_ATTR_NAMES.indices) {
            val loc = shader.getAttributeLocation(INSTANCE_ATTR_NAMES[i])
            if (loc >= 0) {
                gl30.glVertexAttribDivisor(loc, 0)
            }
        }
    }

    /** Non-instanced loop fallback for live A/B performance comparison when Principle 1 is toggled OFF. */
    fun renderNonInstanced(shader: ShaderProgram): Int {
        var draws = 0
        for (i in 0 until instanceCount) {
            val base = i * FLOATS_PER_INSTANCE
            val px = instanceData[base]
            val py = instanceData[base + 1]
            val pz = instanceData[base + 2]
            val sx = instanceData[base + 3]
            val c = instanceData[base + 4]
            val s = instanceData[base + 5]
            val sy = instanceData[base + 6]
            val sz = instanceData[base + 7]
            val tr = instanceData[base + 8]
            val tg = instanceData[base + 9]
            val tb = instanceData[base + 10]
            val em = instanceData[base + 11]

            // Column-major 4x4: X_col = (c*sx, 0, s*sx), Y_col = (0, sy, 0), Z_col = (-s*sz, 0, c*sz)
            val m = tmpMat.`val`
            m[Matrix4.M00] = c * sx;  m[Matrix4.M01] = 0f; m[Matrix4.M02] = -s * sz; m[Matrix4.M03] = px
            m[Matrix4.M10] = 0f;      m[Matrix4.M11] = sy; m[Matrix4.M12] = 0f;      m[Matrix4.M13] = py
            m[Matrix4.M20] = s * sx;  m[Matrix4.M21] = 0f; m[Matrix4.M22] = c * sz;  m[Matrix4.M23] = pz
            m[Matrix4.M30] = 0f;      m[Matrix4.M31] = 0f; m[Matrix4.M32] = 0f;      m[Matrix4.M33] = 1f

            shader.setUniformMatrix("u_model", tmpMat)
            shader.setUniformf("u_tintEmissive", tr, tg, tb, em)
            singleMesh.render(shader, GL20.GL_TRIANGLES)
            draws++
        }
        return draws
    }

    override fun dispose() {
        instanceBufferActive = false
        instancedMesh.dispose()
        singleMesh.dispose()
    }

    companion object {
        const val FLOATS_PER_INSTANCE = 12
        private val INSTANCE_ATTR_NAMES = arrayOf(
            "a_instPosScale",
            "a_instRotScale",
            "a_instTintEmissive",
        )
    }
}

data class LampAnchor(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val distance: Float,
)

class InstancedWorld(
    track: TrackSpline,
    boostPads: List<BoostPad>,
    textures: PbrTextureFactory,
    checkpointDistances: List<Float> = emptyList(),
    weatherMood: WeatherMood = WeatherMood.COASTAL_MIST,
) : Disposable {

    val buildings: InstancedGroup
    val gantries: InstancedGroup
    val streetlamps: InstancedGroup
    val bollards: InstancedGroup
    val boostPadGroup: InstancedGroup
    val checkpointGates: InstancedGroup?
    val lampAnchors: List<LampAnchor>

    val totalInstanceCount: Int
        get() = buildings.instanceCount +
            gantries.instanceCount +
            streetlamps.instanceCount +
            bollards.instanceCount +
            boostPadGroup.instanceCount +
            (checkpointGates?.instanceCount ?: 0)

    init {
        buildings = buildBuildings(track, textures.building, weatherMood.buildingDensityScale)
        gantries = buildGantries(track, textures.metal, weatherMood.gantryDensityScale)
        val (lampGroup, anchors) = buildStreetlamps(track, textures.metal)
        streetlamps = lampGroup
        lampAnchors = anchors
        bollards = buildBollards(track, textures.metal)
        boostPadGroup = buildBoostPads(track, boostPads, textures.metal)
        checkpointGates = if (checkpointDistances.isEmpty()) {
            null
        } else {
            buildCheckpointGates(track, checkpointDistances, textures.metal)
        }
    }

    private fun buildBuildings(
        track: TrackSpline,
        tex: PbrMaterialTextures,
        densityScale: Float,
    ): InstancedGroup {
        val pairs = (Tuning.BUILDING_PAIRS * densityScale).roundToInt().coerceIn(72, 160)
        val raw = ArrayList<Float>(pairs * 2 * InstancedGroup.FLOATS_PER_INSTANCE)
        var count = 0

        val neonColors = arrayOf(
            floatArrayOf(0.05f, 0.92f, 1.0f),
            floatArrayOf(1.0f, 0.14f, 0.62f),
            floatArrayOf(0.55f, 0.25f, 1.0f),
            floatArrayOf(1.0f, 0.62f, 0.12f),
            floatArrayOf(0.12f, 1.0f, 0.72f),
        )

        for (i in 0 until pairs) {
            val dist = (i.toFloat() / pairs) * track.totalLength
            val p = track.sample(dist)
            // Right-handed rotation mapping local -Z -> forward (tx, tz), +X -> right (-tz, tx)
            val c = -p.tangentZ
            val s = p.tangentX

            for (side in intArrayOf(-1, 1)) {
                val hRand = detHash(i * 7 + side * 31)
                val wRand = detHash(i * 13 + side * 19 + 5)
                val dRand = detHash(i * 23 + side * 11 + 9)
                val depthOffset = Tuning.SHOULDER_HALF_WIDTH + 9.5f + dRand * 16f

                val wx = p.x + p.rightX * (side * depthOffset)
                val wz = p.z + p.rightZ * (side * depthOffset)

                // Guard: keep buildings clear of all other track segments on tight bends
                if (isTooCloseToTrack(track, wx, wz, Tuning.SHOULDER_HALF_WIDTH + 6.5f)) continue

                val width = 8.5f + wRand * 11f
                val depth = 8.5f + dRand * 11f
                val height = 22f + hRand * hRand * 78f
                val neon = neonColors[(i + if (side > 0) 1 else 0) % neonColors.size]

                // Rotate right-side buildings 180 deg so glowing vertical spine faces the highway
                val rc = if (side < 0) c else -c
                val rs = if (side < 0) s else -s

                addInstance(raw, wx, 0f, wz, width, rc, rs, height, depth, neon[0], neon[1], neon[2], 1.0f)
                count++
            }
        }

        return InstancedGroup(
            instancedMesh = ProceduralMeshFactory.buildSkyscraperMesh(),
            singleMesh = ProceduralMeshFactory.buildSkyscraperMesh(),
            instanceData = raw.toFloatArray(),
            instanceCount = count,
            textures = tex,
        )
    }

    private fun buildGantries(
        track: TrackSpline,
        tex: PbrMaterialTextures,
        densityScale: Float,
    ): InstancedGroup {
        val n = (Tuning.GANTRY_COUNT * densityScale).roundToInt().coerceIn(32, 72)
        val raw = ArrayList<Float>(n * InstancedGroup.FLOATS_PER_INSTANCE)
        for (i in 0 until n) {
            val dist = (i.toFloat() / n) * track.totalLength
            val p = track.sample(dist)
            val c = -p.tangentZ
            val s = p.tangentX
            val isCyan = (i % 2 == 0)
            val r = if (isCyan) 0.05f else 1.0f
            val g = if (isCyan) 0.90f else 0.14f
            val b = if (isCyan) 1.0f else 0.65f
            addInstance(raw, p.x, 0f, p.z, 1f, c, s, 1f, 1f, r, g, b, 1.0f)
        }
        return InstancedGroup(
            instancedMesh = ProceduralMeshFactory.buildGantryArchMesh(),
            singleMesh = ProceduralMeshFactory.buildGantryArchMesh(),
            instanceData = raw.toFloatArray(),
            instanceCount = n,
            textures = tex,
        )
    }

    private fun buildStreetlamps(
        track: TrackSpline,
        tex: PbrMaterialTextures,
    ): Pair<InstancedGroup, List<LampAnchor>> {
        val pairs = Tuning.LAMP_PAIRS
        val raw = ArrayList<Float>(pairs * 2 * InstancedGroup.FLOATS_PER_INSTANCE)
        val anchors = ArrayList<LampAnchor>(pairs * 2)
        val edgeOffset = Tuning.ROAD_HALF_WIDTH + 1.35f

        for (i in 0 until pairs) {
            val dist = ((i + 0.35f) / pairs) * track.totalLength
            val p = track.sample(dist)
            val c = -p.tangentZ
            val s = p.tangentX

            // Left shoulder lamp (arm reaches +X = into road)
            val lx = p.x - p.rightX * edgeOffset
            val lz = p.z - p.rightZ * edgeOffset
            addInstance(raw, lx, 0f, lz, 1f, c, s, 1f, 1f, 0.25f, 0.88f, 1.0f, 1.0f)
            anchors.add(
                LampAnchor(
                    x = lx + p.rightX * 2.85f,
                    y = 8.0f,
                    z = lz + p.rightZ * 2.85f,
                    r = 0.25f, g = 0.88f, b = 1.0f,
                    distance = dist,
                )
            )

            // Right shoulder lamp (rotated 180 deg so arm reaches -X = into road)
            val rx = p.x + p.rightX * edgeOffset
            val rz = p.z + p.rightZ * edgeOffset
            addInstance(raw, rx, 0f, rz, 1f, -c, -s, 1f, 1f, 1.0f, 0.56f, 0.24f, 1.0f)
            anchors.add(
                LampAnchor(
                    x = rx - p.rightX * 2.85f,
                    y = 8.0f,
                    z = rz - p.rightZ * 2.85f,
                    r = 1.0f, g = 0.56f, b = 0.24f,
                    distance = dist,
                )
            )
        }

        val group = InstancedGroup(
            instancedMesh = ProceduralMeshFactory.buildStreetlampMesh(),
            singleMesh = ProceduralMeshFactory.buildStreetlampMesh(),
            instanceData = raw.toFloatArray(),
            instanceCount = pairs * 2,
            textures = tex,
        )
        return group to anchors
    }

    private fun buildBollards(track: TrackSpline, tex: PbrMaterialTextures): InstancedGroup {
        val pairs = Tuning.BOLLARD_PAIRS
        val raw = ArrayList<Float>(pairs * 2 * InstancedGroup.FLOATS_PER_INSTANCE)
        val offset = Tuning.ROAD_HALF_WIDTH + 0.45f
        for (i in 0 until pairs) {
            val dist = (i.toFloat() / pairs) * track.totalLength
            val p = track.sample(dist)
            val c = -p.tangentZ
            val s = p.tangentX

            // Left cyan bollard
            addInstance(
                raw,
                p.x - p.rightX * offset, 0f, p.z - p.rightZ * offset,
                1f, c, s, 1f, 1f,
                0.08f, 0.92f, 1.0f, 1.0f,
            )
            // Right magenta bollard
            addInstance(
                raw,
                p.x + p.rightX * offset, 0f, p.z + p.rightZ * offset,
                1f, c, s, 1f, 1f,
                1.0f, 0.16f, 0.58f, 1.0f,
            )
        }
        return InstancedGroup(
            instancedMesh = ProceduralMeshFactory.buildBollardMesh(),
            singleMesh = ProceduralMeshFactory.buildBollardMesh(),
            instanceData = raw.toFloatArray(),
            instanceCount = pairs * 2,
            textures = tex,
        )
    }

    private fun buildBoostPads(
        track: TrackSpline,
        pads: List<BoostPad>,
        tex: PbrMaterialTextures,
    ): InstancedGroup {
        val raw = ArrayList<Float>(pads.size * InstancedGroup.FLOATS_PER_INSTANCE)
        for (pad in pads) {
            val p = track.sample(pad.distance)
            val wx = p.x + p.rightX * pad.lateral
            val wz = p.z + p.rightZ * pad.lateral
            val c = -p.tangentZ
            val s = p.tangentX
            addInstance(raw, wx, 0f, wz, 1f, c, s, 1f, 1f, 0.08f, 1.0f, 0.90f, 1.0f)
        }
        return InstancedGroup(
            instancedMesh = ProceduralMeshFactory.buildBoostPadMesh(),
            singleMesh = ProceduralMeshFactory.buildBoostPadMesh(),
            instanceData = raw.toFloatArray(),
            instanceCount = pads.size,
            textures = tex,
        )
    }

    private fun buildCheckpointGates(
        track: TrackSpline,
        distances: List<Float>,
        tex: PbrMaterialTextures,
    ): InstancedGroup {
        val raw = ArrayList<Float>(distances.size * InstancedGroup.FLOATS_PER_INSTANCE)
        for (dist in distances) {
            val p = track.sample(dist)
            val c = -p.tangentZ
            val s = p.tangentX
            addInstance(raw, p.x, 0f, p.z, 1f, c, s, 1f, 1f, 0.10f, 1.0f, 0.52f, 1.25f)
        }
        return InstancedGroup(
            instancedMesh = ProceduralMeshFactory.buildCheckpointGateMesh(),
            singleMesh = ProceduralMeshFactory.buildCheckpointGateMesh(),
            instanceData = raw.toFloatArray(),
            instanceCount = distances.size,
            textures = tex,
        )
    }

    private fun isTooCloseToTrack(track: TrackSpline, wx: Float, wz: Float, minDist: Float): Boolean {
        val minSq = minDist * minDist
        val step = track.totalLength / 180f
        var d = 0f
        while (d < track.totalLength) {
            val pt = track.sample(d)
            val dx = wx - pt.x
            val dz = wz - pt.z
            if (dx * dx + dz * dz < minSq) return true
            d += step
        }
        return false
    }

    private fun addInstance(
        out: ArrayList<Float>,
        px: Float, py: Float, pz: Float, sx: Float,
        c: Float, s: Float, sy: Float, sz: Float,
        r: Float, g: Float, b: Float, em: Float,
    ) {
        out.add(px); out.add(py); out.add(pz); out.add(sx)
        out.add(c); out.add(s); out.add(sy); out.add(sz)
        out.add(r); out.add(g); out.add(b); out.add(em)
    }

    private fun detHash(seed: Int): Float {
        var n = seed * 374761393 + 668265263
        n = (n xor (n ushr 13)) * 1274126177
        n = n xor (n ushr 16)
        return abs(n and 0x7fffffff) / 2147483647f
    }

    fun releaseInstanceBuffers() {
        buildings.releaseInstanceBuffer()
        gantries.releaseInstanceBuffer()
        streetlamps.releaseInstanceBuffer()
        bollards.releaseInstanceBuffer()
        boostPadGroup.releaseInstanceBuffer()
        checkpointGates?.releaseInstanceBuffer()
    }

    fun ensureInstanceBuffers() {
        buildings.ensureInstanceBuffer()
        gantries.ensureInstanceBuffer()
        streetlamps.ensureInstanceBuffer()
        bollards.ensureInstanceBuffer()
        boostPadGroup.ensureInstanceBuffer()
        checkpointGates?.ensureInstanceBuffer()
    }

    override fun dispose() {
        buildings.dispose()
        gantries.dispose()
        streetlamps.dispose()
        bollards.dispose()
        boostPadGroup.dispose()
        checkpointGates?.dispose()
    }
}
