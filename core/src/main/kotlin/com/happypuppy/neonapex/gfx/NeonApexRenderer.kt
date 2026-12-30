package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.GL30
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.PerspectiveCamera
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.FrameBuffer
import com.badlogic.gdx.graphics.glutils.GLFrameBuffer
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.math.Matrix4
import com.badlogic.gdx.math.Vector3
import com.badlogic.gdx.utils.BufferUtils
import com.badlogic.gdx.utils.Disposable
import com.happypuppy.neonapex.sim.CameraMode
import com.happypuppy.neonapex.sim.FrameTelemetry
import com.happypuppy.neonapex.sim.GameMode
import com.happypuppy.neonapex.sim.MutableTrackPoint
import com.happypuppy.neonapex.sim.QualityTier
import com.happypuppy.neonapex.sim.RacingSimulation
import com.happypuppy.neonapex.sim.RenderConfig
import com.happypuppy.neonapex.sim.Tuning
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Full 6-pillar GLES 3.0 3D rendering pipeline for Neon Apex POC:
 *   Pass 1 (Principle 3): Planar Reflection FBO (mirrored camera across y = 0)
 *   Pass 2 (Principles 1, 2, 3, 5): Main HDR Scene FBO (Sky + Wet Road w/ Planar Reflections +
 *                                   Hardware-Instanced PBR World + Cars + 3D Volumetric Cones)
 *   Pass 3 (Principle 5): Quarter-res Occlusion Mask + 32-sample Volumetric Crepuscular God Rays
 *   Pass 4 (Principle 4): HDR Bright-Pass + Dual-Scale Separable Gaussian Bloom (1/2 + 1/4 res)
 *   Pass 5 (Principle 6): Composite + ACES Filmic Tone Mapping + 16x16x16 3D LUT Color Grading
 */
class NeonApexRenderer(
    private var sim: RacingSimulation,
    private val contextReloadTracker: GlContextReloadTracker = GlContextReloadTracker(),
) : Disposable {

    val textures = PbrTextureFactory(contextReloadTracker)
    var shaders = ShaderLibrary()
        private set
    private val contextObserver = contextReloadTracker.createObserver()
    var world: InstancedWorld = createWorld(sim)
        private set

    private var roadMesh: Mesh = ProceduralMeshFactory.buildRoadRibbonMesh(sim.track)
    private val carMesh: Mesh = ProceduralMeshFactory.buildCarMesh()
    private val headlightConeMesh: Mesh = ProceduralMeshFactory.buildVolumetricConeMesh(
        length = 26f, nearRadius = 0.28f, farRadius = 3.8f, segments = 16, pointDownY = false,
    )
    private val streetlampConeMesh: Mesh = ProceduralMeshFactory.buildVolumetricConeMesh(
        length = 8.4f, nearRadius = 0.45f, farRadius = 4.6f, segments = 16, pointDownY = true,
    )
    private val fsQuad: Mesh = ProceduralMeshFactory.buildFullScreenQuad()
    private val particlePool = VfxParticlePool(VfxParticlePool.DEFAULT_CAPACITY)
    private val particleVerts = FloatArray(VfxParticlePool.DEFAULT_CAPACITY * VfxParticlePool.FLOATS_PER_PARTICLE)
    private val particleMesh: Mesh = Mesh(
        Mesh.VertexDataType.VertexBufferObject,
        false,
        VfxParticlePool.DEFAULT_CAPACITY * VfxParticlePool.VERTS_PER_PARTICLE,
        0,
        VertexAttribute(VertexAttributes.Usage.Position, 3, "a_position"),
        VertexAttribute(VertexAttributes.Usage.ColorUnpacked, 4, "a_color"),
    )
    private val blinkerMesh: Mesh = buildBlinkerMesh()

    private val camera = PerspectiveCamera(68f, 1280f, 720f).apply {
        near = 0.4f
        far = 1100f
    }
    private val reflCamera = PerspectiveCamera(68f, 1280f, 720f).apply {
        near = 0.4f
        far = 1100f
    }

    private var screenW = 0
    private var screenH = 0
    private var hdrFbo: FrameBuffer? = null
    private var reflFbo: FrameBuffer? = null
    private var bloomHalfA: FrameBuffer? = null
    private var bloomHalfB: FrameBuffer? = null
    private var bloomQuarterA: FrameBuffer? = null
    private var bloomQuarterB: FrameBuffer? = null
    private var volOccFbo: FrameBuffer? = null
    private var volRaysFbo: FrameBuffer? = null

    private var hdrFloatActive = false
    private var hdrColorBufferSupported = false
    private var reflDivisor = 0
    private val invProjView = Matrix4()
    private val modelMat = Matrix4()
    private val sunDir = Vector3(Tuning.HORIZON_SUN_X, Tuning.HORIZON_SUN_Y, Tuning.HORIZON_SUN_Z).nor()
    private val nightSunDir = Vector3(Tuning.HORIZON_SUN_X, Tuning.HORIZON_SUN_Y, Tuning.HORIZON_SUN_Z).nor()
    private val daySunDir = Vector3(Tuning.DAY_SUN_X, Tuning.DAY_SUN_Y, Tuning.DAY_SUN_Z).nor()
    private val playerPos = Vector3()
    private val playerForward = Vector3()
    private val playerRight = Vector3()
    private val tmpVec = Vector3()
    private val desiredPos = Vector3()
    private val desiredLook = Vector3()
    private val tmpPlayerTp = MutableTrackPoint()
    private val tmpRivalTp = MutableTrackPoint()
    private val tmpGhostTp = MutableTrackPoint()
    private var garageOrbitAngle = 0.65f
    private val worldGroups: Array<InstancedGroup?> = arrayOfNulls(6)
    private val camSmoothPos = Vector3()
    private val camSmoothTarget = Vector3()
    private val camRight = Vector3()
    private val camUp = Vector3()
    private var camInitialized = false
    private var shakeIntensity = 0f
    private var shakeClock = 0f
    private var boostVfxBlend = 0f
    private var aberrationImpulse = 0f
    private var lastReducedMotion = false
    private var pendingCheckpointBurst = false
    private var pendingCollisionBurst = false
    private var exhaustAccum = 0f
    private var driftSparkAccum = 0f
    private var scrapeSparkAccum = 0f
    private var streakAccum = 0f
    private var rainAccum = 0f

    fun triggerShake(intensity: Float) {
        if (intensity > shakeIntensity) {
            shakeIntensity = intensity.coerceIn(0f, 0.6f)
        }
    }

    fun triggerCheckpointBurst() {
        if (!lastReducedMotion) {
            pendingCheckpointBurst = true
        }
    }

    fun triggerCollisionBurst() {
        if (!lastReducedMotion) {
            pendingCollisionBurst = true
        }
    }

    fun triggerBoostImpulse(intensity: Float) {
        val clamped = intensity.coerceIn(0f, 1f)
        if (clamped > aberrationImpulse) {
            aberrationImpulse = clamped
        }
    }

    init {
        refreshWorldGroups()
    }

    private fun refreshWorldGroups() {
        worldGroups[0] = world.buildings
        worldGroups[1] = world.gantries
        worldGroups[2] = world.streetlamps
        worldGroups[3] = world.bollards
        worldGroups[4] = world.boostPadGroup
        worldGroups[5] = world.checkpointGates
    }

    val glesVersionLabel: String = Gdx.gl.glGetString(GL20.GL_VERSION)
        ?.substringBefore(" (")
        ?.replace("OpenGL ES", "GLES")
        ?.take(12)
        ?: "GLES 3.0"

    fun setSimulation(newSim: RacingSimulation) {
        val trackChanged = newSim.level.index != sim.level.index || newSim.track !== sim.track
        sim = newSim
        if (trackChanged) {
            world.dispose()
            roadMesh.dispose()
            world = createWorld(sim)
            roadMesh = ProceduralMeshFactory.buildRoadRibbonMesh(sim.track)
            refreshWorldGroups()
        }
        camInitialized = false
        particlePool.clear()
        pendingCheckpointBurst = false
        pendingCollisionBurst = false
        boostVfxBlend = 0f
        aberrationImpulse = 0f
        exhaustAccum = 0f
        driftSparkAccum = 0f
        scrapeSparkAccum = 0f
        streakAccum = 0f
        rainAccum = 0f
    }

    private fun createWorld(targetSim: RacingSimulation): InstancedWorld = InstancedWorld(
        track = targetSim.track,
        boostPads = targetSim.boostPads,
        textures = textures,
        checkpointDistances = targetSim.checkpointGates.map { it.distance },
        weatherMood = targetSim.level.weatherMood,
    )

    fun resize(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        if (width == screenW && height == screenH && hdrFbo != null) return
        screenW = width
        screenH = height
        camera.viewportWidth = width.toFloat()
        camera.viewportHeight = height.toFloat()
        reflCamera.viewportWidth = width.toFloat()
        reflCamera.viewportHeight = height.toFloat()
        rebuildFrameBuffers(width, height)
    }

    private fun rebuildFrameBuffers(w: Int, h: Int) {
        disposeFrameBuffers()
        val halfW = (w / 2).coerceAtLeast(64)
        val halfH = (h / 2).coerceAtLeast(64)
        val qtrW = (w / 4).coerceAtLeast(64)
        val qtrH = (h / 4).coerceAtLeast(64)

        val glesMajor = queryGlesMajorVersion()
        val extensions = queryGlExtensions()
        hdrColorBufferSupported = HdrFormatPolicy.supportsRgba16fColorBuffer(extensions, glesMajor)
        if (!hdrColorBufferSupported) {
            Gdx.app?.log(
                "NeonApexRenderer",
                "RGBA16F extension missing (GLES major=$glesMajor), using RGBA8888 fallback",
            )
        }

        val (mainHdr, isFloat) = createColorFbo(w, h, withDepth = true, preferFloat = true)
        hdrFbo = mainHdr
        hdrFloatActive = isFloat

        // reflFbo is allocated/resized lazily in ensureReflFbo() based on active QualityTier divisor.
        bloomHalfA = createColorFbo(halfW, halfH, withDepth = false, preferFloat = isFloat).first
        bloomHalfB = createColorFbo(halfW, halfH, withDepth = false, preferFloat = isFloat).first
        bloomQuarterA = createColorFbo(qtrW, qtrH, withDepth = false, preferFloat = isFloat).first
        bloomQuarterB = createColorFbo(qtrW, qtrH, withDepth = false, preferFloat = isFloat).first
        volOccFbo = createColorFbo(qtrW, qtrH, withDepth = true, preferFloat = false).first
        volRaysFbo = createColorFbo(qtrW, qtrH, withDepth = false, preferFloat = false).first
    }

    private fun ensureReflFbo(config: RenderConfig): FrameBuffer? {
        if (screenW <= 0 || screenH <= 0) return null
        val desiredDivisor = config.qualityTier.reflectionScaleDivisor.let { if (it > 0) it else 4 }
        val existing = reflFbo
        if (existing != null && reflDivisor == desiredDivisor) {
            return existing
        }
        existing?.dispose()
        reflFbo = null
        val rw = (screenW / desiredDivisor).coerceAtLeast(64)
        val rh = (screenH / desiredDivisor).coerceAtLeast(64)
        val created = createColorFbo(rw, rh, withDepth = true, preferFloat = hdrFloatActive).first
        reflFbo = created
        reflDivisor = desiredDivisor
        return created
    }

    private fun queryGlesMajorVersion(): Int {
        val fromStr = HdrFormatPolicy.parseGlesMajorVersion(
            try {
                Gdx.gl?.glGetString(GL20.GL_VERSION)
            } catch (_: Throwable) {
                null
            },
        )
        if (fromStr > 0) return fromStr
        return if (Gdx.gl30 != null) 3 else 2
    }

    private fun queryGlExtensions(): String {
        val legacy = try {
            Gdx.gl?.glGetString(GL20.GL_EXTENSIONS)
        } catch (_: Throwable) {
            null
        }
        drainGlErrors()
        if (!legacy.isNullOrBlank()) return legacy

        val gl30 = Gdx.gl30 ?: return ""
        return try {
            val countBuf = BufferUtils.newIntBuffer(1)
            gl30.glGetIntegerv(GL30.GL_NUM_EXTENSIONS, countBuf)
            val count = countBuf.get(0).coerceIn(0, 4096)
            val sb = StringBuilder(count * 24)
            for (i in 0 until count) {
                val ext = gl30.glGetStringi(GL30.GL_EXTENSIONS, i)
                if (!ext.isNullOrBlank()) {
                    if (sb.isNotEmpty()) sb.append(' ')
                    sb.append(ext)
                }
            }
            drainGlErrors()
            sb.toString()
        } catch (_: Throwable) {
            drainGlErrors()
            ""
        }
    }

    private fun drainGlErrors() {
        val gl = Gdx.gl ?: return
        while (gl.glGetError() != GL20.GL_NO_ERROR) {
            // Drain sticky GL error flags before allocating fallback resources.
        }
    }

    private fun createColorFbo(
        w: Int,
        h: Int,
        withDepth: Boolean,
        preferFloat: Boolean,
    ): Pair<FrameBuffer, Boolean> {
        if (preferFloat && Gdx.gl30 != null && hdrColorBufferSupported) {
            try {
                val builder = GLFrameBuffer.FrameBufferBuilder(w, h)
                builder.addColorTextureAttachment(GL30.GL_RGBA16F, GL30.GL_RGBA, GL30.GL_HALF_FLOAT)
                if (withDepth) builder.addBasicDepthRenderBuffer()
                val fbo = builder.build()
                fbo.colorBufferTexture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
                fbo.colorBufferTexture.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge)
                return fbo to true
            } catch (e: Throwable) {
                drainGlErrors()
                Gdx.app?.log("NeonApexRenderer", "RGBA16F FBO unavailable, falling back to RGBA8888: ${e.message}")
            }
        }
        drainGlErrors()
        val fbo = FrameBuffer(Pixmap.Format.RGBA8888, w, h, withDepth)
        fbo.colorBufferTexture.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        fbo.colorBufferTexture.setWrap(Texture.TextureWrap.ClampToEdge, Texture.TextureWrap.ClampToEdge)
        return fbo to false
    }

    /**
     * Called from [com.happypuppy.neonapex.NeonApexGame.pause] on the GL thread while the old EGL
     * context is still alive. Unregisters all managed FBOs and releases hardware instance VBOs so
     * EGL teardown / `GLFrameBuffer.invalidateAllFrameBuffers()` cannot crash or delete stale IDs.
     */
    fun onPause() {
        disposeFrameBuffers()
        world.releaseInstanceBuffers()
    }

    fun render(
        config: RenderConfig,
        telemetry: FrameTelemetry,
        reducedMotion: Boolean = config.reducedMotion,
        garageShowcase: Boolean = false,
    ) {
        if (contextObserver.consumeReload()) {
            shaders.dispose()
            shaders = ShaderLibrary()
        }
        world.ensureInstanceBuffers()
        if (hdrFbo == null) resize(Gdx.graphics.width, Gdx.graphics.height)
        val mainFbo = hdrFbo ?: return

        var drawCalls = 0
        val dt = Gdx.graphics.deltaTime.coerceIn(0f, 0.05f)
        lastReducedMotion = reducedMotion
        if (garageShowcase) {
            if (!reducedMotion) {
                garageOrbitAngle += dt * 0.42f
            } else {
                garageOrbitAngle = 0.68f
            }
        }
        val targetBoost = if (sim.isBoosting && !reducedMotion && !garageShowcase) 1f else 0f
        val boostRate = if (targetBoost > boostVfxBlend) 8f else 4.5f
        boostVfxBlend += (targetBoost - boostVfxBlend) * (boostRate * dt).coerceAtMost(1f)
        if (aberrationImpulse > 0f) {
            aberrationImpulse = (aberrationImpulse - dt * 2.4f).coerceAtLeast(0f)
        }
        val dayFactor = when {
            garageShowcase -> 0.05f
            sim.gameMode == GameMode.ENDLESS -> sim.endlessDayFactor.coerceIn(0f, 1f)
            else -> config.dayFactor.coerceIn(0f, 1f)
        }
        sunDir.set(nightSunDir).lerp(daySunDir, dayFactor).nor()
        updateCamera(config, garageShowcase)

        // =========================================================================
        // PASS 1 (Principle 3): Planar Reflection FBO (mirrored camera across y=0)
        // =========================================================================
        if (config.planarReflections) {
            val rfbo = ensureReflFbo(config)
            if (rfbo != null) {
                rfbo.begin()
                Gdx.gl.glViewport(0, 0, rfbo.width, rfbo.height)
                Gdx.gl.glClearColor(
                    0.02f + 0.53f * dayFactor,
                    0.02f + 0.72f * dayFactor,
                    0.06f + 0.90f * dayFactor,
                    1f,
                )
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)

                drawCalls += renderSky(reflCamera, isReflection = true, dayFactor = dayFactor)
                Gdx.gl.glEnable(GL20.GL_DEPTH_TEST)
                Gdx.gl.glEnable(GL20.GL_CULL_FACE)
                Gdx.gl.glCullFace(GL20.GL_BACK)
                Gdx.gl.glDisable(GL20.GL_BLEND)

                drawCalls += renderWorldObjects(reflCamera, config, clipY = 0.02f, dayFactor = dayFactor)
                drawCalls += renderCars(reflCamera, config, clipY = 0.02f, dayFactor = dayFactor, garageShowcase = garageShowcase)
                rfbo.end()
            }
        }

        // =========================================================================
        // PASS 2 (Principles 1, 2, 3, 5): Main HDR Scene FBO
        // =========================================================================
        mainFbo.begin()
        Gdx.gl.glViewport(0, 0, mainFbo.width, mainFbo.height)
        Gdx.gl.glClearColor(
            0.01f + 0.51f * dayFactor,
            0.015f + 0.705f * dayFactor,
            0.04f + 0.92f * dayFactor,
            1f,
        )
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)

        drawCalls += renderSky(camera, isReflection = false, dayFactor = dayFactor)

        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDepthMask(true)
        Gdx.gl.glEnable(GL20.GL_CULL_FACE)
        Gdx.gl.glCullFace(GL20.GL_BACK)
        Gdx.gl.glDisable(GL20.GL_BLEND)

        drawCalls += renderWetRoad(config, dayFactor)
        drawCalls += renderWorldObjects(camera, config, clipY = -100f, dayFactor = dayFactor)
        drawCalls += renderCars(camera, config, clipY = -100f, dayFactor = dayFactor, garageShowcase = garageShowcase)
        if (!garageShowcase && sim.gameMode == GameMode.TIME_TRIAL && sim.ghostPose.active) {
            drawCalls += renderGhostCar(camera, clipY = -100f)
        }
        if (!garageShowcase) {
            drawCalls += renderVfxParticles(config, dt, dayFactor)
        }

        // 3D Volumetric Light Cones (headlights + optional overhead streetlamps; night & overcast dawn)
        if (
            config.volumetricLight &&
            (config.qualityTier.headlightConesEnabled || config.qualityTier.streetlampConesEnabled) &&
            dayFactor < 0.70f
        ) {
            drawCalls += renderVolumetricCones(includeStreetlamps = config.qualityTier.streetlampConesEnabled)
        }
        mainFbo.end()

        // =========================================================================
        // PASS 3 (Principle 5): Screen-Space Volumetric Crepuscular God Rays
        // =========================================================================
        val useGodRays = config.volumetricLight && config.qualityTier.godRaysEnabled
        var godRaysReady = false
        if (useGodRays) {
            val rayDraws = renderVolumetricGodRays(config, dayFactor)
            drawCalls += rayDraws
            godRaysReady = rayDraws > 0 && volRaysFbo != null
        }

        // =========================================================================
        // PASS 4 (Principle 4): HDR Bright-Pass + Dual-Scale Separable Bloom
        // =========================================================================
        val wideBlurPairs = if (config.qualityTier.dualBloom) {
            config.qualityTier.wideBloomBlurPairs.coerceAtLeast(0)
        } else {
            0
        }
        val useWideBloom = config.emissiveBloom &&
            wideBlurPairs > 0 &&
            bloomQuarterA != null &&
            bloomQuarterB != null
        if (config.emissiveBloom) {
            drawCalls += renderBloomPasses(mainFbo.colorBufferTexture, dayFactor, wideBlurPairs = wideBlurPairs)
        }

        // =========================================================================
        // PASS 5 (Principle 6): Final Composite + ACES + 3D LUT Color Grading
        // =========================================================================
        Gdx.gl.glViewport(0, 0, screenW, screenH)
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glDisable(GL20.GL_BLEND)

        val comp = shaders.composite
        comp.bind()
        mainFbo.colorBufferTexture.bind(0)
        comp.setUniformi("u_sceneTex", 0)
        val wideBloomTex = if (useWideBloom) {
            bloomQuarterA?.colorBufferTexture ?: textures.whitePixel
        } else {
            textures.whitePixel
        }
        wideBloomTex.bind(1)
        comp.setUniformi("u_bloomWideTex", 1)
        val tightBloomTex = if (config.emissiveBloom) {
            bloomHalfA?.colorBufferTexture ?: textures.whitePixel
        } else {
            textures.whitePixel
        }
        tightBloomTex.bind(2)
        comp.setUniformi("u_bloomTightTex", 2)
        val volRaysTex = if (godRaysReady) {
            volRaysFbo?.colorBufferTexture ?: textures.whitePixel
        } else {
            textures.whitePixel
        }
        volRaysTex.bind(3)
        comp.setUniformi("u_volRaysTex", 3)
        val lutTex = textures.luts[config.gradePreset] ?: textures.luts.values.first()
        lutTex.bind(4)
        comp.setUniformi("u_lutTex", 4)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)

        comp.setUniformf("u_useBloom", if (config.emissiveBloom) 1f else 0f)
        comp.setUniformf("u_useWideBloom", if (useWideBloom) 1f else 0f)
        comp.setUniformf("u_useVolumetric", if (godRaysReady) 1f else 0f)
        comp.setUniformf("u_useColorGrading", if (config.colorGrading) 1f else 0f)
        val caEnabled = !config.reducedChromaticAberration && !lastReducedMotion
        comp.setUniformf("u_useChromaticAberration", if (caEnabled) 1f else 0f)
        val rawBoost = if (boostVfxBlend > aberrationImpulse) boostVfxBlend else aberrationImpulse
        comp.setUniformf("u_boostAmount", if (caEnabled) rawBoost.coerceIn(0f, 1f) else 0f)
        val exposure = if (hdrFloatActive) {
            0.92f + (0.50f - 0.92f) * dayFactor
        } else {
            1.15f + (0.68f - 1.15f) * dayFactor
        }
        comp.setUniformf("u_exposure", exposure)
        comp.setUniformf("u_dayFactor", dayFactor)
        fsQuad.render(comp, GL20.GL_TRIANGLES)
        drawCalls++

        telemetry.fps = Gdx.graphics.framesPerSecond
        telemetry.drawCalls = drawCalls
        telemetry.instancedObjects = world.totalInstanceCount
        telemetry.glesVersion = glesVersionLabel
        telemetry.hdrFormat = if (hdrFloatActive) "RGBA16F HDR" else "RGBA8"
    }

    private fun updateCamera(config: RenderConfig, garageShowcase: Boolean = false) {
        sim.track.sampleInto(sim.playerDistance, tmpPlayerTp)
        playerPos.set(
            tmpPlayerTp.x + tmpPlayerTp.rightX * (if (garageShowcase) 0f else sim.playerLateral),
            0f,
            tmpPlayerTp.z + tmpPlayerTp.rightZ * (if (garageShowcase) 0f else sim.playerLateral),
        )
        playerForward.set(tmpPlayerTp.tangentX, 0f, tmpPlayerTp.tangentZ)
        playerRight.set(tmpPlayerTp.rightX, 0f, tmpPlayerTp.rightZ)

        val baseFov = when {
            garageShowcase -> 48f
            config.cameraMode == CameraMode.CHASE -> 68f
            config.cameraMode == CameraMode.BUMPER -> 76f
            else -> 62f
        }
        val targetFov = when {
            garageShowcase -> 48f
            lastReducedMotion -> baseFov
            config.cameraMode == CameraMode.CHASE -> 68f + ((sim.speed - 40f) / 60f).coerceIn(0f, 1f) * 14f + (if (sim.isBoosting) 5f else 0f)
            config.cameraMode == CameraMode.BUMPER -> 76f + (if (sim.isBoosting) 6f else 0f)
            else -> 62f
        }
        if (lastReducedMotion) {
            camera.fieldOfView = targetFov
        } else {
            camera.fieldOfView += (targetFov - camera.fieldOfView) * 0.12f
        }
        reflCamera.fieldOfView = camera.fieldOfView

        when {
            garageShowcase -> {
                val radius = 7.4f
                val ca = cos(garageOrbitAngle)
                val sa = sin(garageOrbitAngle)
                // Offset look target slightly to +right so the supercar frames cleanly left of the Garage panel
                desiredPos.set(
                    playerPos.x + playerRight.x * (sa * radius) + playerForward.x * (ca * radius),
                    2.05f,
                    playerPos.z + playerRight.z * (sa * radius) + playerForward.z * (ca * radius),
                )
                desiredLook.set(playerPos).mulAdd(playerRight, 1.35f)
                desiredLook.y = 0.72f
            }
            config.cameraMode == CameraMode.CHASE -> {
                desiredPos.set(playerPos)
                    .mulAdd(playerForward, -6.4f)
                    .mulAdd(playerRight, -sim.visualSlipYawDeg * 0.04f)
                desiredPos.y = 2.45f
                desiredLook.set(playerPos).mulAdd(playerForward, 24f)
                desiredLook.y = 1.25f
            }
            config.cameraMode == CameraMode.BUMPER -> {
                desiredPos.set(playerPos).mulAdd(playerForward, 1.3f)
                desiredPos.y = 1.15f
                desiredLook.set(playerPos).mulAdd(playerForward, 42f)
                desiredLook.y = 1.05f
            }
            else -> {
                val angle = if (lastReducedMotion) 0.65f else sim.elapsedTime * 0.42f
                val camY = if (lastReducedMotion) 4.2f else 4.2f + sin(angle * 0.7f) * 1.4f
                val radius = 10.5f
                desiredPos.set(
                    playerPos.x + cos(angle) * radius,
                    camY,
                    playerPos.z + sin(angle) * radius,
                )
                desiredLook.set(playerPos).mulAdd(playerForward, 6f)
                desiredLook.y = 1.2f
            }
        }

        if (!camInitialized) {
            camSmoothPos.set(desiredPos)
            camSmoothTarget.set(desiredLook)
            camInitialized = true
        } else {
            val lerp = if (config.cameraMode == CameraMode.BUMPER) 0.65f else 0.18f
            camSmoothPos.lerp(desiredPos, lerp)
            camSmoothTarget.lerp(desiredLook, 0.24f)
        }

        val dtCam = Gdx.graphics.deltaTime.coerceIn(0f, 0.05f)
        if (shakeIntensity > 0.001f) {
            shakeClock += dtCam * 48f
            shakeIntensity = (shakeIntensity - dtCam * 1.45f).coerceAtLeast(0f)
        }
        val allowShake = !config.reducedShake && !lastReducedMotion
        val shakeOffsetX = if (allowShake && shakeIntensity > 0.001f) sin(shakeClock * 1.7f) * shakeIntensity * 0.55f else 0f
        val shakeOffsetY = if (allowShake && shakeIntensity > 0.001f) cos(shakeClock * 2.3f) * shakeIntensity * 0.35f else 0f

        camera.position.set(
            camSmoothPos.x + playerRight.x * shakeOffsetX,
            camSmoothPos.y + shakeOffsetY,
            camSmoothPos.z + playerRight.z * shakeOffsetX,
        )
        camera.up.set(0f, 1f, 0f)
        camera.lookAt(camSmoothTarget)
        camera.update()

        // Exact planar mirror camera across y = 0 (preserves right-handedness and CCW winding!)
        reflCamera.position.set(camera.position.x, -camera.position.y, camera.position.z)
        reflCamera.direction.set(camera.direction.x, -camera.direction.y, camera.direction.z).nor()
        reflCamera.up.set(-camera.up.x, camera.up.y, -camera.up.z).nor()
        reflCamera.update()
    }

    private fun renderSky(cam: PerspectiveCamera, isReflection: Boolean, dayFactor: Float): Int {
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDepthMask(false)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)

        invProjView.set(cam.combined).inv()
        val s = shaders.sky
        s.bind()
        s.setUniformMatrix("u_invProjView", invProjView)
        s.setUniformf("u_cameraPos", cam.position)
        s.setUniformf("u_sunDir", sunDir)
        s.setUniformf("u_time", sim.elapsedTime)
        s.setUniformf("u_isReflection", if (isReflection) 1f else 0f)
        s.setUniformf("u_dayFactor", dayFactor)
        fsQuad.render(s, GL20.GL_TRIANGLES)

        Gdx.gl.glDepthMask(true)
        return 1
    }

    private fun renderWetRoad(config: RenderConfig, dayFactor: Float): Int {
        val s = shaders.road
        s.bind()
        s.setUniformMatrix("u_projView", camera.combined)
        s.setUniformMatrix("u_reflProjView", reflCamera.combined)
        s.setUniformf("u_cameraPos", camera.position)
        s.setUniformf("u_sunDir", sunDir)
        s.setUniformf("u_carPos", playerPos)
        s.setUniformf("u_carForward", playerForward)
        s.setUniformf("u_usePbr", if (config.pbrTextures) 1f else 0f)
        s.setUniformf("u_useReflections", if (config.planarReflections && reflFbo != null) 1f else 0f)
        s.setUniformf("u_useBloom", if (config.emissiveBloom) 1f else 0f)
        s.setUniformf("u_boostGlow", if (sim.isBoosting) 1f else 0f)
        s.setUniformf("u_dayFactor", dayFactor)
        val glow = config.carAppearance.glowColor
        s.setUniformf("u_underglowColor", glow.r, glow.g, glow.b)

        bindPbrMaterial(s, textures.road)
        val reflTex = reflFbo?.colorBufferTexture ?: textures.whitePixel
        reflTex.bind(4)
        s.setUniformi("u_reflectionMap", 4)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)

        roadMesh.render(s, GL20.GL_TRIANGLES)
        return 1
    }

    private fun renderWorldObjects(cam: PerspectiveCamera, config: RenderConfig, clipY: Float, dayFactor: Float): Int {
        var draws = 0
        if (config.proceduralInstancing) {
            val s = shaders.pbrInstanced
            s.bind()
            setCommonPbrUniforms(s, cam, config, clipY, tintAlbedo = 0f, emissiveGain = 1.0f, dayFactor = dayFactor)
            for (i in worldGroups.indices) {
                val g = worldGroups[i] ?: continue
                bindPbrMaterial(s, g.textures)
                draws += g.renderInstanced(s)
            }
        } else {
            val s = shaders.pbrSingle
            s.bind()
            setCommonPbrUniforms(s, cam, config, clipY, tintAlbedo = 0f, emissiveGain = 1.0f, dayFactor = dayFactor)
            for (i in worldGroups.indices) {
                val g = worldGroups[i] ?: continue
                bindPbrMaterial(s, g.textures)
                draws += g.renderNonInstanced(s)
            }
        }
        return draws
    }

    private fun renderCars(
        cam: PerspectiveCamera,
        config: RenderConfig,
        clipY: Float,
        dayFactor: Float,
        garageShowcase: Boolean = false,
    ): Int {
        var draws = 0
        val s = shaders.pbrSingle
        s.bind()
        setCommonPbrUniforms(s, cam, config, clipY, tintAlbedo = 1f, emissiveGain = 1.0f, dayFactor = dayFactor)
        bindPbrMaterial(s, textures.car)

        val appearance = config.carAppearance
        val paint = appearance.paintColor
        val glow = appearance.glowColor
        val rim = appearance.rimColor

        // Player supercar (skip in bumper camera for main pass, still render in reflections)
        if (garageShowcase || config.cameraMode != CameraMode.BUMPER || clipY > 0f) {
            sim.track.sampleInto(sim.playerDistance, tmpPlayerTp)
            val yawDeg = atan2(-tmpPlayerTp.tangentX, -tmpPlayerTp.tangentZ) * RAD_TO_DEG -
                (if (garageShowcase) 0f else sim.visualSlipYawDeg)
            modelMat.idt()
                .translate(playerPos.x, 0f, playerPos.z)
                .rotate(0f, 1f, 0f, yawDeg)
                .rotate(0f, 0f, 1f, if (garageShowcase) 0f else sim.visualRollDeg)
            s.setUniformMatrix("u_model", modelMat)
            val emBoost = if (!garageShowcase && sim.isBraking) 1.65f else if (!garageShowcase && sim.isBoosting) 1.45f else 1.05f
            s.setUniformf("u_tintEmissive", paint.r, paint.g, paint.b, emBoost)
            s.setUniformf("u_useCustomCarColors", 1f)
            s.setUniformf("u_carGlowColor", glow.r, glow.g, glow.b)
            s.setUniformf("u_carRimColor", rim.r, rim.g, rim.b)
            carMesh.render(s, GL20.GL_TRIANGLES)
            draws++
        }

        if (garageShowcase) {
            s.setUniformf("u_useCustomCarColors", 0f)
            return draws
        }

        // Rival neon supercars (custom colors off for rivals)
        s.setUniformf("u_useCustomCarColors", 0f)
        val rivals = sim.rivals
        val blinkOn = lastReducedMotion || (((sim.elapsedTime * 7f).toInt() and 1) == 0)
        for (i in 0 until rivals.size) {
            val rival = rivals[i]
            if (!rival.active) continue
            sim.track.sampleInto(rival.distance, tmpRivalTp)
            val wx = tmpRivalTp.x + tmpRivalTp.rightX * rival.lateral
            val wz = tmpRivalTp.z + tmpRivalTp.rightZ * rival.lateral
            val yawDeg = atan2(-tmpRivalTp.tangentX, -tmpRivalTp.tangentZ) * RAD_TO_DEG +
                rival.visualYawRad * RAD_TO_DEG
            modelMat.idt()
                .translate(wx, 0f, wz)
                .rotate(0f, 1f, 0f, yawDeg)
            s.setUniformMatrix("u_model", modelMat)
            s.setUniformf("u_tintEmissive", rival.bodyR, rival.bodyG, rival.bodyB, 1.0f)
            carMesh.render(s, GL20.GL_TRIANGLES)
            draws++

            // Amber lane-change telegraph blinkers
            if (rival.isTelegraphing && blinkOn) {
                val sideX = if (rival.pendingLaneDir < 0) -1.08f else 1.08f
                modelMat.idt()
                    .translate(wx, 0f, wz)
                    .rotate(0f, 1f, 0f, yawDeg)
                    .translate(sideX, 0f, 0f)
                s.setUniformMatrix("u_model", modelMat)
                val emIntensity = if (lastReducedMotion) 1.35f else 1.85f
                s.setUniformf("u_tintEmissive", 1.0f, 0.68f, 0.08f, emIntensity)
                blinkerMesh.render(s, GL20.GL_TRIANGLES)
                draws++
            }
        }

        return draws
    }

    private fun renderGhostCar(cam: PerspectiveCamera, clipY: Float): Int {
        val pose = sim.ghostPose
        if (!pose.active) return 0
        sim.track.sampleInto(pose.distance, tmpGhostTp)
        val gx = tmpGhostTp.x + tmpGhostTp.rightX * pose.lateral
        val gz = tmpGhostTp.z + tmpGhostTp.rightZ * pose.lateral
        val yawDeg = atan2(-tmpGhostTp.tangentX, -tmpGhostTp.tangentZ) * RAD_TO_DEG - pose.yawDeg
        modelMat.idt()
            .translate(gx, 0.02f, gz)
            .rotate(0f, 1f, 0f, yawDeg)

        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        Gdx.gl.glDepthMask(false)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)

        val s = shaders.ghost
        s.bind()
        s.setUniformMatrix("u_projView", cam.combined)
        s.setUniformMatrix("u_model", modelMat)
        s.setUniformf("u_cameraPos", cam.position)
        s.setUniformf("u_time", sim.elapsedTime)
        s.setUniformf("u_reducedMotion", if (lastReducedMotion) 1f else 0f)
        s.setUniformf("u_clipY", clipY)
        val boostAlpha = if (pose.isBoosting) 1.25f else 0.92f
        s.setUniformf("u_tintEmissive", 0.14f, 0.94f, 1.0f, boostAlpha)
        carMesh.render(s, GL20.GL_TRIANGLES)

        Gdx.gl.glDepthMask(true)
        Gdx.gl.glDisable(GL20.GL_BLEND)
        Gdx.gl.glEnable(GL20.GL_CULL_FACE)
        return 1
    }

    private fun renderVfxParticles(config: RenderConfig, dt: Float, dayFactor: Float): Int {
        if (lastReducedMotion) {
            if (particlePool.activeCount > 0) particlePool.clear()
            pendingCheckpointBurst = false
            pendingCollisionBurst = false
            return 0
        }

        val isBattery = config.qualityTier == QualityTier.BATTERY
        val px = playerPos.x
        val pz = playerPos.z
        val fx = playerForward.x
        val fz = playerForward.z
        val bx = -fx
        val bz = -fz
        val rx = playerRight.x
        val rz = playerRight.z

        // Boost exhaust flames from left/right rear exhaust pipes
        if (sim.isBoosting) {
            val interval = if (isBattery) 0.042f else 0.022f
            exhaustAccum += dt
            val isPad = sim.padBoostTimer > 0f
            val exBaseX = px + bx * 2.22f
            val exBaseZ = pz + bz * 2.22f
            var emitted = 0
            while (exhaustAccum >= interval && emitted < 3) {
                exhaustAccum -= interval
                particlePool.spawnExhaustFlame(exBaseX - rx * 0.42f, 0.26f, exBaseZ - rz * 0.42f, bx, bz, sim.speed, isPad)
                particlePool.spawnExhaustFlame(exBaseX + rx * 0.42f, 0.26f, exBaseZ + rz * 0.42f, bx, bz, sim.speed, isPad)
                emitted++
            }
        } else {
            exhaustAccum = 0f
        }

        // Drift tire sparks from left/right rear tires
        if (sim.isDrifting) {
            val interval = if (isBattery) 0.055f else 0.028f
            driftSparkAccum += dt
            val tireBaseX = px + bx * 1.32f
            val tireBaseZ = pz + bz * 1.32f
            var emitted = 0
            while (driftSparkAccum >= interval && emitted < 3) {
                driftSparkAccum -= interval
                particlePool.spawnDriftSparks(tireBaseX - rx * 1.00f, 0.08f, tireBaseZ - rz * 1.00f, bx, bz, rx, rz, -1f)
                particlePool.spawnDriftSparks(tireBaseX + rx * 1.00f, 0.08f, tireBaseZ + rz * 1.00f, bx, bz, rx, rz, 1f)
                emitted++
            }
        } else {
            driftSparkAccum = 0f
        }

        // Guardrail scrape sparks along active guardrail side
        if (sim.isScrapingGuardrail && sim.guardrailScrapeSide != 0) {
            val interval = if (isBattery) 0.042f else 0.020f
            scrapeSparkAccum += dt
            val sSign = sim.guardrailScrapeSide.toFloat()
            val sx = rx * sSign
            val sz = rz * sSign
            val originX = px + sx * 1.06f + bx * 0.25f
            val originZ = pz + sz * 1.06f + bz * 0.25f
            var emitted = 0
            while (scrapeSparkAccum >= interval && emitted < 4) {
                scrapeSparkAccum -= interval
                particlePool.spawnScrapeSparks(originX, 0.34f, originZ, sx, sz, bx, bz)
                emitted++
            }
        } else {
            scrapeSparkAccum = 0f
        }

        if (pendingCheckpointBurst) {
            pendingCheckpointBurst = false
            val burstCount = if (isBattery) 16 else 32
            particlePool.spawnCheckpointBurst(px + fx * 1.5f, 3.2f, pz + fz * 1.5f, rx, rz, burstCount)
        }

        if (pendingCollisionBurst) {
            pendingCollisionBurst = false
            val burstCount = if (isBattery) 12 else 24
            particlePool.spawnCollisionBurst(px + fx * 1.2f, 0.72f, pz + fz * 1.2f, burstCount)
        }

        // High-speed and slipstream streaks
        if (!isBattery && (sim.isSlipstreaming || sim.isBoosting || sim.speed > 62f)) {
            val speedNorm = ((sim.speed - 62f) / 36f).coerceIn(0f, 1f)
            val intensity = (speedNorm * 0.65f +
                (if (sim.isBoosting) 0.45f else 0f) +
                (if (sim.isSlipstreaming) 0.35f else 0f)).coerceIn(0.2f, 1f)
            val interval = if (config.qualityTier == QualityTier.ULTRA) 0.032f else 0.055f
            streakAccum += dt
            var emitted = 0
            while (streakAccum >= interval && emitted < 3) {
                streakAccum -= interval
                particlePool.spawnSpeedStreak(px, 0f, pz, fx, fz, rx, rz, intensity)
                emitted++
            }
        } else {
            streakAccum = 0f
        }

        // Atmospheric rain/mist drizzle driven by each track's weatherMood (flat y=0 compatible)
        val rainIntensity = sim.level.weatherMood.rainIntensity
        if (dayFactor < 0.75f && rainIntensity > 0.05f && !isBattery) {
            val baseInterval = if (config.qualityTier == QualityTier.ULTRA) 0.026f else 0.050f
            val interval = (baseInterval / rainIntensity).coerceIn(0.012f, 0.10f)
            rainAccum += dt
            var emitted = 0
            while (rainAccum >= interval && emitted < 5) {
                rainAccum -= interval
                particlePool.spawnRainDrizzle(px, 0f, pz, fx, fz, rx, rz)
                emitted++
            }
        } else {
            rainAccum = 0f
        }

        particlePool.update(dt)
        if (particlePool.activeCount == 0) return 0

        camRight.set(camera.direction).crs(camera.up).nor()
        camUp.set(camRight).crs(camera.direction).nor()
        val floatsWritten = particlePool.writeVertices(
            particleVerts,
            camRight.x, camRight.y, camRight.z,
            camUp.x, camUp.y, camUp.z,
        )
        if (floatsWritten <= 0) return 0
        val vertsWritten = floatsWritten / VfxParticlePool.FLOATS_PER_VERTEX

        Gdx.gl.glEnable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDepthMask(false)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE)

        val s = shaders.particle
        s.bind()
        s.setUniformMatrix("u_projView", camera.combined)
        particleMesh.setVertices(particleVerts, 0, floatsWritten)
        particleMesh.render(s, GL20.GL_TRIANGLES, 0, vertsWritten)

        Gdx.gl.glDisable(GL20.GL_BLEND)
        Gdx.gl.glDepthMask(true)
        return 1
    }

    private fun renderVolumetricCones(includeStreetlamps: Boolean): Int {
        var draws = 0
        Gdx.gl.glEnable(GL20.GL_BLEND)
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE)
        Gdx.gl.glDepthMask(false)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)

        val s = shaders.volumetricCone
        s.bind()
        s.setUniformMatrix("u_projView", camera.combined)
        s.setUniformf("u_cameraPos", camera.position)
        s.setUniformf("u_time", sim.elapsedTime)

        // Player dual headlight volumetric beams
        sim.track.sampleInto(sim.playerDistance, tmpPlayerTp)
        val yawDeg = atan2(-tmpPlayerTp.tangentX, -tmpPlayerTp.tangentZ) * RAD_TO_DEG - sim.visualSlipYawDeg
        s.setUniformf("u_coneColor", 0.52f, 0.88f, 1.0f, 0.24f)
        for (i in HEADLIGHT_SIDES.indices) {
            val side = HEADLIGHT_SIDES[i]
            modelMat.idt()
                .translate(playerPos.x, 0.52f, playerPos.z)
                .rotate(0f, 1f, 0f, yawDeg)
                .translate(side, 0f, -2.15f)
                .rotate(1f, 0f, 0f, -4.5f)
            s.setUniformMatrix("u_model", modelMat)
            headlightConeMesh.render(s, GL20.GL_TRIANGLES)
            draws++
        }

        // Nearest overhead streetlamp volumetric cones ahead of camera (Ultra tier)
        if (includeStreetlamps) {
            val trackLen = sim.track.totalLength
            val lamps = world.lampAnchors
            for (i in 0 until lamps.size) {
                val lamp = lamps[i]
                var delta = lamp.distance - sim.playerDistance
                if (delta < -trackLen * 0.5f) delta += trackLen
                if (delta > trackLen * 0.5f) delta -= trackLen
                if (delta in -15f..150f) {
                    modelMat.idt().translate(lamp.x, lamp.y, lamp.z)
                    s.setUniformMatrix("u_model", modelMat)
                    s.setUniformf("u_coneColor", lamp.r, lamp.g, lamp.b, 0.16f)
                    streetlampConeMesh.render(s, GL20.GL_TRIANGLES)
                    draws++
                }
            }
        }

        Gdx.gl.glDepthMask(true)
        Gdx.gl.glDisable(GL20.GL_BLEND)
        return draws
    }

    private fun renderVolumetricGodRays(config: RenderConfig, dayFactor: Float): Int {
        var draws = 0
        // Project distant sun/moon orb into screen UV [0..1]
        tmpVec.set(camera.position).mulAdd(sunDir, 600f)
        val dotFront = sunDir.dot(camera.direction)
        val sunVisible = ((dotFront - 0.05f) / 0.45f).coerceIn(0f, 1f)
        camera.project(tmpVec)
        val sunU = (tmpVec.x / screenW).coerceIn(-0.4f, 1.4f)
        val sunV = (tmpVec.y / screenH).coerceIn(-0.4f, 1.4f)

        val occFbo = volOccFbo ?: return 0
        val raysFbo = volRaysFbo ?: return 0
        occFbo.begin()
        Gdx.gl.glViewport(0, 0, occFbo.width, occFbo.height)
        Gdx.gl.glClearColor(0f, 0f, 0f, 1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)

        // Draw sky sun disc mask
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDepthMask(false)
        val maskShader = shaders.skyLightMask
        maskShader.bind()
        maskShader.setUniformf("u_sunScreenPos", sunU, sunV)
        maskShader.setUniformf("u_sunVisible", sunVisible)
        maskShader.setUniformf("u_aspect", screenW.toFloat() / screenH.toFloat().coerceAtLeast(1f))
        maskShader.setUniformf("u_dayFactor", dayFactor)
        fsQuad.render(maskShader, GL20.GL_TRIANGLES)
        draws++

        // Draw skyscrapers & gantries as occluders (with glowing gantry bars emitting into shafts)
        if (sunVisible > 0.01f) {
            Gdx.gl.glEnable(GL20.GL_DEPTH_TEST)
            Gdx.gl.glDepthMask(true)
            Gdx.gl.glEnable(GL20.GL_CULL_FACE)
            if (config.proceduralInstancing) {
                val occ = shaders.occluderInstanced
                occ.bind()
                occ.setUniformMatrix("u_projView", camera.combined)
                draws += world.buildings.renderInstanced(occ)
                draws += world.gantries.renderInstanced(occ)
            } else {
                val occ = shaders.occluderSingle
                occ.bind()
                occ.setUniformMatrix("u_projView", camera.combined)
                draws += world.buildings.renderNonInstanced(occ)
                draws += world.gantries.renderNonInstanced(occ)
            }
        }
        occFbo.end()

        // Radial crepuscular scattering pass
        raysFbo.begin()
        Gdx.gl.glViewport(0, 0, raysFbo.width, raysFbo.height)
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        val rays = shaders.volumetricRays
        rays.bind()
        occFbo.colorBufferTexture.bind(0)
        rays.setUniformi("u_occlusionMap", 0)
        rays.setUniformf("u_sunScreenPos", sunU, sunV)
        rays.setUniformf("u_sunVisible", sunVisible)
        val raySamples = config.qualityTier.volumetricSamples.let { if (it > 0) it else 16 }
        rays.setUniformi("u_raySamples", raySamples)
        fsQuad.render(rays, GL20.GL_TRIANGLES)
        draws++
        raysFbo.end()

        return draws
    }

    private fun renderBloomPasses(sceneTex: Texture, dayFactor: Float, wideBlurPairs: Int): Int {
        var draws = 0
        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST)
        Gdx.gl.glDisable(GL20.GL_CULL_FACE)
        Gdx.gl.glDisable(GL20.GL_BLEND)

        val halfA = bloomHalfA ?: return 0
        val halfB = bloomHalfB ?: return 0

        // 1. Bright-pass extraction into halfA
        halfA.begin()
        Gdx.gl.glViewport(0, 0, halfA.width, halfA.height)
        val bp = shaders.brightPass
        bp.bind()
        sceneTex.bind(0)
        bp.setUniformi("u_sceneTex", 0)
        val threshold = if (hdrFloatActive) {
            if (dayFactor > 0.5f) 1.55f else 0.92f
        } else {
            if (dayFactor > 0.5f) 0.92f else 0.72f
        }
        bp.setUniformf("u_threshold", threshold)
        bp.setUniformf("u_knee", 0.35f)
        fsQuad.render(bp, GL20.GL_TRIANGLES)
        draws++
        halfA.end()

        // 2. Separable Gaussian blur at 1/2 res (tight bloom halo -> halfA)
        draws += runBlurPass(halfA.colorBufferTexture, halfB, 1f / halfA.width, 0f)
        draws += runBlurPass(halfB.colorBufferTexture, halfA, 0f, 1f / halfA.height)

        // 3. Downsample & wider blur at 1/4 res (lush wide neon glow -> qtrA; 0 pairs on Battery, 1 on Balanced, 2 on Ultra)
        if (wideBlurPairs > 0) {
            val qtrA = bloomQuarterA
            val qtrB = bloomQuarterB
            if (qtrA != null && qtrB != null) {
                for (pair in 0 until wideBlurPairs) {
                    val srcTex = if (pair == 0) halfA.colorBufferTexture else qtrA.colorBufferTexture
                    val stepScale = if (pair == 0) 1.4f else 1.8f
                    draws += runBlurPass(srcTex, qtrB, stepScale / qtrA.width, 0f)
                    draws += runBlurPass(qtrB.colorBufferTexture, qtrA, 0f, stepScale / qtrA.height)
                }
            }
        }

        return draws
    }

    private fun runBlurPass(src: Texture, dst: FrameBuffer, stepX: Float, stepY: Float): Int {
        dst.begin()
        Gdx.gl.glViewport(0, 0, dst.width, dst.height)
        val b = shaders.blur
        b.bind()
        src.bind(0)
        b.setUniformi("u_tex", 0)
        b.setUniformf("u_texelStep", stepX, stepY)
        fsQuad.render(b, GL20.GL_TRIANGLES)
        dst.end()
        return 1
    }

    private fun setCommonPbrUniforms(
        s: ShaderProgram,
        cam: PerspectiveCamera,
        config: RenderConfig,
        clipY: Float,
        tintAlbedo: Float,
        emissiveGain: Float,
        dayFactor: Float,
    ) {
        s.setUniformMatrix("u_projView", cam.combined)
        s.setUniformf("u_cameraPos", cam.position)
        s.setUniformf("u_sunDir", sunDir)
        s.setUniformf("u_carPos", playerPos)
        s.setUniformf("u_carForward", playerForward)
        s.setUniformf("u_clipY", clipY)
        s.setUniformf("u_usePbr", if (config.pbrTextures) 1f else 0f)
        s.setUniformf("u_useBloom", if (config.emissiveBloom) 1f else 0f)
        s.setUniformf("u_tintAlbedo", tintAlbedo)
        s.setUniformf("u_emissiveGain", emissiveGain)
        s.setUniformf("u_dayFactor", dayFactor)
        s.setUniformf("u_useCustomCarColors", 0f)
    }

    private fun bindPbrMaterial(s: ShaderProgram, mat: PbrMaterialTextures) {
        mat.albedo.bind(0)
        s.setUniformi("u_albedoMap", 0)
        mat.normal.bind(1)
        s.setUniformi("u_normalMap", 1)
        mat.arm.bind(2)
        s.setUniformi("u_armMap", 2)
        mat.emissive.bind(3)
        s.setUniformi("u_emissiveMap", 3)
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0)
    }

    private fun disposeFrameBuffers() {
        hdrFbo?.dispose(); hdrFbo = null
        reflFbo?.dispose(); reflFbo = null
        reflDivisor = 0
        bloomHalfA?.dispose(); bloomHalfA = null
        bloomHalfB?.dispose(); bloomHalfB = null
        bloomQuarterA?.dispose(); bloomQuarterA = null
        bloomQuarterB?.dispose(); bloomQuarterB = null
        volOccFbo?.dispose(); volOccFbo = null
        volRaysFbo?.dispose(); volRaysFbo = null
    }

    override fun dispose() {
        disposeFrameBuffers()
        roadMesh.dispose()
        carMesh.dispose()
        blinkerMesh.dispose()
        particleMesh.dispose()
        headlightConeMesh.dispose()
        streetlampConeMesh.dispose()
        fsQuad.dispose()
        world.dispose()
        shaders.dispose()
        textures.dispose()
    }

    companion object {
        private const val RAD_TO_DEG = 180f / Math.PI.toFloat()
        private val HEADLIGHT_SIDES = floatArrayOf(-0.68f, 0.68f)

        /**
         * Two compact emissive amber indicator bars (front-ish and rear-ish side) matching
         * [ProceduralMeshFactory.PBR_ATTRIBUTES] (12 floats per vertex, CCW outward winding).
         */
        private fun buildBlinkerMesh(): Mesh {
            val verts = FloatArray(48 * 12)
            val inds = ShortArray(72)
            var vOff = 0
            var iOff = 0
            var vBase = 0

            fun quad(
                x0: Float, y0: Float, z0: Float,
                x1: Float, y1: Float, z1: Float,
                x2: Float, y2: Float, z2: Float,
                x3: Float, y3: Float, z3: Float,
                nx: Float, ny: Float, nz: Float,
            ) {
                val base = vBase.toShort()
                val em = 3.8f
                verts[vOff++] = x0; verts[vOff++] = y0; verts[vOff++] = z0
                verts[vOff++] = nx; verts[vOff++] = ny; verts[vOff++] = nz
                verts[vOff++] = 0f; verts[vOff++] = 0f
                verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = em

                verts[vOff++] = x1; verts[vOff++] = y1; verts[vOff++] = z1
                verts[vOff++] = nx; verts[vOff++] = ny; verts[vOff++] = nz
                verts[vOff++] = 1f; verts[vOff++] = 0f
                verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = em

                verts[vOff++] = x2; verts[vOff++] = y2; verts[vOff++] = z2
                verts[vOff++] = nx; verts[vOff++] = ny; verts[vOff++] = nz
                verts[vOff++] = 1f; verts[vOff++] = 1f
                verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = em

                verts[vOff++] = x3; verts[vOff++] = y3; verts[vOff++] = z3
                verts[vOff++] = nx; verts[vOff++] = ny; verts[vOff++] = nz
                verts[vOff++] = 0f; verts[vOff++] = 1f
                verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = 1f; verts[vOff++] = em

                inds[iOff++] = base
                inds[iOff++] = (base + 1).toShort()
                inds[iOff++] = (base + 2).toShort()
                inds[iOff++] = base
                inds[iOff++] = (base + 2).toShort()
                inds[iOff++] = (base + 3).toShort()
                vBase += 4
            }

            fun box(cx: Float, cy: Float, cz: Float, sx: Float, sy: Float, sz: Float) {
                val x0 = cx - sx * 0.5f; val x1 = cx + sx * 0.5f
                val y0 = cy - sy * 0.5f; val y1 = cy + sy * 0.5f
                val z0 = cz - sz * 0.5f; val z1 = cz + sz * 0.5f
                quad(x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1, 0f, 0f, 1f)
                quad(x1, y0, z0, x0, y0, z0, x0, y1, z0, x1, y1, z0, 0f, 0f, -1f)
                quad(x1, y0, z1, x1, y0, z0, x1, y1, z0, x1, y1, z1, 1f, 0f, 0f)
                quad(x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0, -1f, 0f, 0f)
                quad(x0, y1, z1, x1, y1, z1, x1, y1, z0, x0, y1, z0, 0f, 1f, 0f)
                quad(x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1, 0f, -1f, 0f)
            }

            // Front fender indicator bar and rear quarter-panel indicator bar
            box(0f, 0.54f, -1.78f, 0.11f, 0.13f, 0.48f)
            box(0f, 0.58f, 1.84f, 0.12f, 0.15f, 0.58f)

            val mesh = Mesh(Mesh.VertexDataType.VertexBufferObject, true, vBase, iOff, ProceduralMeshFactory.PBR_ATTRIBUTES)
            mesh.setVertices(verts)
            mesh.setIndices(inds)
            return mesh
        }
    }
}
