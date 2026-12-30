package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.TextureData
import com.badlogic.gdx.utils.GdxRuntimeException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class GlContextLifecycleTest {

    @Test
    fun reloadTrackerNotifiesSplashHudAndLateRendererIndependently() {
        val tracker = GlContextReloadTracker()
        assertEquals(0L, tracker.generation)

        // HUD initializes during SPLASH before NeonApexRenderer exists.
        val hudObserver = tracker.createObserver()
        assertFalse(hudObserver.consumeReload())

        // Simulated EGL context loss during SPLASH (sentinel texture reloads).
        assertEquals(1L, tracker.markReloaded())
        assertTrue("HUD observer must detect SPLASH context loss", hudObserver.consumeReload())
        assertFalse("Second poll without new reload must be false", hudObserver.consumeReload())

        // Renderer initializes later after SPLASH: must snapshot gen=1 without spurious rebuild.
        val rendererObserver = tracker.createObserver()
        assertEquals(1L, rendererObserver.observedGeneration)
        assertFalse("Late renderer must not spuriously rebuild on first frame", rendererObserver.consumeReload())

        // Simulated EGL context loss during PLAYING: 24 managed textures reload in one wave.
        repeat(24) { tracker.markReloaded() }
        assertEquals(25L, tracker.generation)
        assertTrue("HUD observer must fire once for batch reload", hudObserver.consumeReload())
        assertFalse(hudObserver.consumeReload())
        assertTrue("Renderer observer must fire once for batch reload", rendererObserver.consumeReload())
        assertFalse(rendererObserver.consumeReload())
    }

    @Test
    fun managedTextureStateMachineIncrementsOnlyOnReloadAndEnforcesContract() {
        val tracker = GlContextReloadTracker()
        var genCount = 0
        val machine = ManagedTextureStateMachine(
            generator = { "pixmap-${++genCount}" },
            contextReloadTracker = tracker,
        )

        // Initial load: prepare -> consume does NOT increment reload generation.
        assertFalse(machine.isPrepared)
        assertEquals("pixmap-1", machine.prepare())
        assertTrue(machine.isPrepared)
        assertEquals("Initial prepare must not count as context reload", 0L, tracker.generation)

        // Double prepare while already prepared throws GdxRuntimeException.
        try {
            machine.prepare()
            fail("Expected GdxRuntimeException on double prepare()")
        } catch (_: GdxRuntimeException) {
            // expected
        }

        assertEquals("pixmap-1", machine.consume())
        assertFalse(machine.isPrepared)

        // Consume without prepare throws GdxRuntimeException.
        try {
            machine.consume()
            fail("Expected GdxRuntimeException on consume() before prepare()")
        } catch (_: GdxRuntimeException) {
            // expected
        }

        // First context-loss reload: prepare increments reload generation.
        assertEquals("pixmap-2", machine.prepare())
        assertEquals(1L, tracker.generation)
        assertEquals("pixmap-2", machine.consume())

        // Second context-loss reload: increments again.
        assertEquals("pixmap-3", machine.prepare())
        assertEquals(2L, tracker.generation)
        assertEquals("pixmap-3", machine.consume())
    }

    @Test
    fun managedProceduralTextureDataMetadataMatchesLibGdxManagedContract() {
        val tracker = GlContextReloadTracker()
        val data = ManagedProceduralTextureData(
            generator = { throw AssertionError("Generator should not run before prepare()") },
            useMipMaps = true,
            contextReloadTracker = tracker,
            initialWidth = 256,
            initialHeight = 128,
            initialFormat = Pixmap.Format.RGBA8888,
        )

        assertTrue("Must be managed so LibGDX calls reload() on context loss", data.isManaged())
        assertTrue("Must ask LibGDX to dispose temporary Pixmap after upload", data.disposePixmap())
        assertTrue(data.useMipMaps())
        assertEquals(TextureData.TextureDataType.Pixmap, data.getType())
        assertFalse(data.isPrepared())
        assertEquals(256, data.getWidth())
        assertEquals(128, data.getHeight())
        assertEquals(Pixmap.Format.RGBA8888, data.getFormat())

        try {
            data.consumeCustomData(0)
            fail("Expected GdxRuntimeException from consumeCustomData")
        } catch (_: GdxRuntimeException) {
            // expected
        }
    }

    @Test
    fun proceduralMaterialChannelCacheGeneratesOncePer4ChannelsAndReleasesMemory() {
        var batchCalls = 0
        val disposed = mutableListOf<String>()
        val cache = ProceduralMaterialChannelCache(
            channelCount = 4,
            generateAll = {
                batchCalls++
                arrayOf("a-$batchCalls", "n-$batchCalls", "r-$batchCalls", "e-$batchCalls")
            },
            disposeResource = { disposed.add(it) },
        )

        // Initial load across all 4 channels should invoke generator once and leave 0 retained.
        assertEquals("a-1", cache.take(0))
        assertEquals(3, cache.remainingCount())
        assertEquals("n-1", cache.take(1))
        assertEquals("r-1", cache.take(2))
        assertEquals("e-1", cache.take(3))
        assertEquals(1, batchCalls)
        assertEquals(0, cache.remainingCount())
        assertTrue(disposed.isEmpty())

        // Context reload regenerates all 4 channels in one pass again.
        val first = cache.take(0)
        assertEquals("a-2", first)
        assertEquals(2, batchCalls)
        assertEquals(3, cache.remainingCount())

        // Partial consumption followed by disposeRemaining cleans up all 3 unconsumed resources.
        cache.disposeRemaining()
        assertEquals(0, cache.remainingCount())
        assertEquals(listOf("n-2", "r-2", "e-2"), disposed)

        // Requesting channel 0 after partial batch disposes leftovers cleanly if regenerated.
        disposed.clear()
        val refA = cache.take(0)
        assertEquals("a-3", refA)
        val refA2 = cache.take(0) // forces regeneration while channels 1..3 were still cached
        assertEquals("a-4", refA2)
        assertEquals(listOf("n-3", "r-3", "e-3"), disposed)
        cache.disposeRemaining()
        assertEquals(0, cache.remainingCount())
    }

    @Test
    fun glSourcesEnforceVboOnlyManagedTexturesAndZeroReflection() {
        val coreRoot = listOf(
            File("src/main/kotlin"),
            File("core/src/main/kotlin"),
        ).firstOrNull { it.isDirectory }
            ?: error("Could not locate core/src/main/kotlin from ${File(".").absolutePath}")

        val meshFactory = File(coreRoot, "com/happypuppy/neonapex/gfx/ProceduralMeshFactory.kt").readText()
        val renderer = File(coreRoot, "com/happypuppy/neonapex/gfx/NeonApexRenderer.kt").readText()
        val textures = File(coreRoot, "com/happypuppy/neonapex/gfx/PbrTextureFactory.kt").readText()
        val hud = File(coreRoot, "com/happypuppy/neonapex/ui/HudOverlay.kt").readText()
        val instanced = File(coreRoot, "com/happypuppy/neonapex/gfx/InstancedWorld.kt").readText()

        // No implicit VAO Mesh(true/false, ...) calls in ProceduralMeshFactory or NeonApexRenderer.
        val implicitVaoMesh = Regex("""\bMesh\s*\(\s*(true|false)\b""")
        assertFalse(
            "ProceduralMeshFactory must use Mesh.VertexDataType.VertexBufferObject",
            implicitVaoMesh.containsMatchIn(meshFactory),
        )
        assertFalse(
            "NeonApexRenderer must use Mesh.VertexDataType.VertexBufferObject",
            implicitVaoMesh.containsMatchIn(renderer),
        )

        // SpriteBatch must override vertex type to VertexBufferObject.
        assertTrue(
            "HudOverlay must set SpriteBatch.overrideVertexType = Mesh.VertexDataType.VertexBufferObject",
            hud.contains("SpriteBatch.overrideVertexType = Mesh.VertexDataType.VertexBufferObject"),
        )
        assertTrue(
            "HudOverlay must expose onContextLost() to rebuild ShapeRenderer",
            hud.contains("fun onContextLost()"),
        )

        // PbrTextureFactory must not construct unmanaged Texture(pm, ...) instances.
        assertFalse(
            "PbrTextureFactory must not construct unmanaged Pixmap Texture instances",
            Regex("""Texture\s*\(\s*pm\b""").containsMatchIn(textures),
        )

        // Zero reflection across gfx/ and ui/ context-recovery code.
        val allSources = listOf(meshFactory, renderer, textures, hud, instanced)
        val reflectionPattern = Regex("""getDeclaredField|getDeclaredMethod|Class\.forName""")
        for (src in allSources) {
            assertFalse("Context-loss recovery must not use reflection", reflectionPattern.containsMatchIn(src))
        }

        // InstancedGroup must reset glVertexAttribDivisor(loc, 0) on VAO 0 after instanced draws.
        assertTrue(
            "InstancedWorld must reset glVertexAttribDivisor(loc, 0) after instanced rendering",
            instanced.contains("glVertexAttribDivisor(loc, 0)"),
        )
    }

    @Test
    fun syncToCurrentDiscardsPendingReloadWatermark() {
        val tracker = GlContextReloadTracker()
        val observer = tracker.createObserver()
        tracker.markReloaded()
        tracker.markReloaded()
        observer.syncToCurrent()
        assertEquals(2L, observer.observedGeneration)
        assertFalse(observer.consumeReload())
        val same = tracker.markReloaded()
        assertEquals(3L, same)
        assertTrue(observer.consumeReload())
        assertSame(tracker, tracker)
    }
}
