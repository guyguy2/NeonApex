package com.happypuppy.neonapex.gfx

import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.TextureData
import com.badlogic.gdx.utils.GdxRuntimeException
import java.util.concurrent.atomic.AtomicLong

/**
 * Tracks how many times LibGDX has reloaded managed textures after an EGL context loss
 * (`Texture.invalidateAllTextures()`). Shared across [com.happypuppy.neonapex.ui.HudOverlay],
 * [PbrTextureFactory], and [NeonApexRenderer] so GLES resources that LibGDX cannot auto-recover
 * (`ShapeRenderer`, `ShaderLibrary`) rebuild exactly once per context loss, including when
 * context loss occurs during `SPLASH` before [NeonApexRenderer] is initialized.
 */
class GlContextReloadTracker {
    private val counter = AtomicLong(0L)

    val generation: Long
        get() = counter.get()

    fun markReloaded(): Long = counter.incrementAndGet()

    fun createObserver(): GlContextGenerationObserver = GlContextGenerationObserver(this)
}

/**
 * Per-consumer observer over a [GlContextReloadTracker]. Snapshots the current generation on
 * construction so late-initialized subsystems (such as [NeonApexRenderer] after `SPLASH`) do not
 * spuriously rebuild on their first frame.
 */
class GlContextGenerationObserver(
    private val tracker: GlContextReloadTracker,
) {
    private var lastObservedGeneration: Long = tracker.generation

    val observedGeneration: Long
        get() = lastObservedGeneration

    /**
     * Returns `true` if one or more context reloads happened since the last observation and
     * advances the watermark to the latest generation. Zero allocations on the hot render path.
     */
    fun consumeReload(): Boolean {
        val current = tracker.generation
        if (current != lastObservedGeneration) {
            lastObservedGeneration = current
            return true
        }
        return false
    }

    fun syncToCurrent() {
        lastObservedGeneration = tracker.generation
    }
}

/**
 * Pure-Kotlin state machine backing [ManagedProceduralTextureData] so prepare/consume lifecycle,
 * reload generation signaling, and contract checks can be verified in JVM unit tests without
 * native `Pixmap` binaries.
 */
internal class ManagedTextureStateMachine<T : Any>(
    private val generator: () -> T,
    private val contextReloadTracker: GlContextReloadTracker? = null,
) {
    var isPrepared: Boolean = false
        private set

    private var hasLoadedOnce: Boolean = false
    private var pendingResource: T? = null

    fun prepare(): T {
        if (isPrepared) {
            throw GdxRuntimeException("Already prepared")
        }
        val generated = generator()
        pendingResource = generated
        isPrepared = true
        if (hasLoadedOnce) {
            contextReloadTracker?.markReloaded()
        }
        hasLoadedOnce = true
        return generated
    }

    fun consume(): T {
        if (!isPrepared) {
            throw GdxRuntimeException("Call prepare() before calling consumePixmap()")
        }
        val resource = pendingResource
            ?: throw GdxRuntimeException("Prepared texture resource was null")
        pendingResource = null
        isPrepared = false
        return resource
    }
}

/**
 * Single-pass 4-channel procedural material cache (albedo, normal, arm, emissive).
 *
 * When the first channel of a PBR material is requested (on initial construction or during
 * `Texture.invalidateAllTextures()`), [generateAll] produces all 4 channels in one pass.
 * Each channel slot is nulled immediately on [take] so zero native pixmaps remain resident
 * once all 4 textures finish uploading.
 */
internal class ProceduralMaterialChannelCache<T : Any>(
    private val channelCount: Int,
    private val generateAll: () -> Array<T>,
    private val disposeResource: (T) -> Unit,
) {
    init {
        require(channelCount > 0) { "channelCount must be positive, was $channelCount" }
    }

    private var slots: Array<Any?> = arrayOfNulls(channelCount)

    @Suppress("UNCHECKED_CAST")
    fun take(channelIndex: Int): T {
        require(channelIndex in 0 until channelCount) {
            "channelIndex $channelIndex out of bounds for channelCount=$channelCount"
        }
        val existing = slots[channelIndex]
        if (existing != null) {
            slots[channelIndex] = null
            return existing as T
        }
        disposeRemaining()
        val generated = generateAll()
        require(generated.size == channelCount) {
            "generateAll() returned ${generated.size} channels, expected $channelCount"
        }
        for (i in 0 until channelCount) {
            slots[i] = generated[i]
        }
        val selected = slots[channelIndex] as T
        slots[channelIndex] = null
        return selected
    }

    @Suppress("UNCHECKED_CAST")
    fun disposeRemaining() {
        for (i in slots.indices) {
            val item = slots[i]
            if (item != null) {
                slots[i] = null
                disposeResource(item as T)
            }
        }
    }

    fun remainingCount(): Int {
        var count = 0
        for (i in slots.indices) {
            if (slots[i] != null) count++
        }
        return count
    }
}

/**
 * Managed [TextureData] implementation for procedurally generated [Pixmap]s.
 *
 * Unlike LibGDX's `PixmapTextureData` (which has `isManaged() == false`), this implementation
 * returns `isManaged() == true` so LibGDX registers the owning [com.badlogic.gdx.graphics.Texture]
 * in `Texture.managedTextures` and regenerates + re-uploads the procedural [Pixmap] automatically
 * during `Texture.invalidateAllTextures()` after EGL context loss. Each reload increments the
 * shared [contextReloadTracker] generation counter.
 */
class ManagedProceduralTextureData(
    generator: () -> Pixmap,
    private val useMipMaps: Boolean,
    contextReloadTracker: GlContextReloadTracker? = null,
    initialWidth: Int = 0,
    initialHeight: Int = 0,
    initialFormat: Pixmap.Format = Pixmap.Format.RGBA8888,
) : TextureData {

    private val stateMachine = ManagedTextureStateMachine(generator, contextReloadTracker)
    private var width: Int = initialWidth
    private var height: Int = initialHeight
    private var format: Pixmap.Format = initialFormat

    override fun getType(): TextureData.TextureDataType = TextureData.TextureDataType.Pixmap

    override fun isPrepared(): Boolean = stateMachine.isPrepared

    override fun prepare() {
        val pm = stateMachine.prepare()
        width = pm.width
        height = pm.height
        format = pm.format
    }

    override fun consumePixmap(): Pixmap = stateMachine.consume()

    override fun disposePixmap(): Boolean = true

    override fun consumeCustomData(target: Int) {
        throw GdxRuntimeException("This TextureData implementation does not upload data itself")
    }

    override fun getWidth(): Int = width

    override fun getHeight(): Int = height

    override fun getFormat(): Pixmap.Format = format

    override fun useMipMaps(): Boolean = useMipMaps

    override fun isManaged(): Boolean = true
}
