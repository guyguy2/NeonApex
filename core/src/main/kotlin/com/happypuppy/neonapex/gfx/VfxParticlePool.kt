package com.happypuppy.neonapex.gfx

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

enum class ParticleKind {
    FLAME,
    DRIFT_SPARK,
    COLLISION_SPARK,
    SCRAPE_SPARK,
    CHECKPOINT_BURST,
    SPEED_STREAK,
    RAIN_DRIZZLE,
}

/**
 * Pure-Kotlin, zero-allocation struct-of-arrays particle pool for 3D racing VFX.
 * Contains no LibGDX or Android dependencies so it can be exercised directly by JVM unit tests.
 */
class VfxParticlePool(
    val capacity: Int = DEFAULT_CAPACITY,
    seed: Int = DEFAULT_SEED,
) {
    private val cap = capacity.coerceAtLeast(0)

    private val active = BooleanArray(cap)
    private val kindOrd = IntArray(cap)
    private val px = FloatArray(cap)
    private val py = FloatArray(cap)
    private val pz = FloatArray(cap)
    private val vx = FloatArray(cap)
    private val vy = FloatArray(cap)
    private val vz = FloatArray(cap)
    private val r = FloatArray(cap)
    private val g = FloatArray(cap)
    private val b = FloatArray(cap)
    private val a = FloatArray(cap)
    private val size = FloatArray(cap)
    private val age = FloatArray(cap)
    private val maxLife = FloatArray(cap)
    private val streakLen = FloatArray(cap)

    private var rngState: Int = if (seed == 0) DEFAULT_SEED else seed
    private var nextCursor: Int = 0
    private var _activeCount: Int = 0

    val activeCount: Int
        get() = _activeCount

    private fun nextRand01(): Float {
        var x = rngState
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        rngState = x
        return (x ushr 8).toFloat() / 16777216f
    }

    private fun nextRandRange(min: Float, max: Float): Float =
        min + (max - min) * nextRand01()

    private fun acquireSlot(): Int {
        if (cap == 0) return -1
        for (i in 0 until cap) {
            val idx = (nextCursor + i) % cap
            if (!active[idx]) {
                nextCursor = (idx + 1) % cap
                active[idx] = true
                _activeCount++
                return idx
            }
        }
        // Pool is full: recycle the slot closest to expiring.
        var oldestIdx = 0
        var highestRatio = -1f
        for (i in 0 until cap) {
            val life = maxLife[i]
            val ratio = if (life > 1e-5f) age[i] / life else 1f
            if (ratio > highestRatio) {
                highestRatio = ratio
                oldestIdx = i
            }
        }
        nextCursor = (oldestIdx + 1) % cap
        return oldestIdx
    }

    private fun initSlot(
        idx: Int,
        kind: ParticleKind,
        x: Float,
        y: Float,
        z: Float,
        velX: Float,
        velY: Float,
        velZ: Float,
        cr: Float,
        cg: Float,
        cb: Float,
        ca: Float,
        partSize: Float,
        life: Float,
        streak: Float = 0f,
    ) {
        kindOrd[idx] = kind.ordinal
        px[idx] = x
        py[idx] = y
        pz[idx] = z
        vx[idx] = velX
        vy[idx] = velY
        vz[idx] = velZ
        r[idx] = cr
        g[idx] = cg
        b[idx] = cb
        a[idx] = ca.coerceIn(0f, 1f)
        size[idx] = partSize
        age[idx] = 0f
        maxLife[idx] = life.coerceAtLeast(0.01f)
        streakLen[idx] = streak
    }

    fun spawnExhaustFlame(
        x: Float,
        y: Float,
        z: Float,
        backX: Float,
        backZ: Float,
        speed: Float,
        isPadBoost: Boolean,
    ): Boolean {
        val idx = acquireSlot()
        if (idx < 0) return false
        val spreadX = nextRandRange(-0.08f, 0.08f)
        val spreadY = nextRandRange(-0.04f, 0.08f)
        val jetSpeed = (if (isPadBoost) 16f else 11f) + speed * 0.08f + nextRandRange(0f, 4f)
        val cr: Float
        val cg: Float
        val cb: Float
        if (isPadBoost) {
            // Hot gold-white / magenta-orange surge for boost pads
            val hot = nextRand01()
            cr = 1.0f
            cg = 0.58f + hot * 0.36f
            cb = 0.14f + hot * 0.65f
        } else {
            // Electric cyan-to-magenta nitro jet
            val tint = nextRand01()
            cr = 0.18f + tint * 0.82f
            cg = 0.85f - tint * 0.48f
            cb = 1.0f
        }
        val perpX = -backZ
        val perpZ = backX
        initSlot(
            idx = idx,
            kind = ParticleKind.FLAME,
            x = x + perpX * spreadX,
            y = y + spreadY,
            z = z + perpZ * spreadX,
            velX = backX * jetSpeed + perpX * nextRandRange(-1.2f, 1.2f),
            velY = nextRandRange(0.15f, 1.1f),
            velZ = backZ * jetSpeed + perpZ * nextRandRange(-1.2f, 1.2f),
            cr = cr,
            cg = cg,
            cb = cb,
            ca = nextRandRange(0.72f, 0.96f),
            partSize = nextRandRange(if (isPadBoost) 0.24f else 0.18f, if (isPadBoost) 0.42f else 0.32f),
            life = nextRandRange(0.10f, 0.22f),
        )
        return true
    }

    fun spawnDriftSparks(
        x: Float,
        y: Float,
        z: Float,
        backX: Float,
        backZ: Float,
        rightX: Float,
        rightZ: Float,
        side: Float,
    ): Boolean {
        val idx = acquireSlot()
        if (idx < 0) return false
        val outSign = if (side >= 0f) 1f else -1f
        val backSpd = nextRandRange(6f, 14f)
        val sideSpd = outSign * nextRandRange(1.8f, 5.2f)
        val hot = nextRand01()
        initSlot(
            idx = idx,
            kind = ParticleKind.DRIFT_SPARK,
            x = x + nextRandRange(-0.08f, 0.08f),
            y = y.coerceAtLeast(GROUND_Y),
            z = z + nextRandRange(-0.08f, 0.08f),
            velX = backX * backSpd + rightX * sideSpd,
            velY = nextRandRange(1.6f, 4.4f),
            velZ = backZ * backSpd + rightZ * sideSpd,
            cr = 1.0f,
            cg = 0.62f + hot * 0.32f,
            cb = 0.12f + hot * 0.24f,
            ca = nextRandRange(0.80f, 1.0f),
            partSize = nextRandRange(0.08f, 0.15f),
            life = nextRandRange(0.18f, 0.38f),
        )
        return true
    }

    fun spawnCollisionBurst(
        x: Float,
        y: Float,
        z: Float,
        count: Int = 24,
    ): Boolean {
        if (cap == 0 || count <= 0) return false
        var spawned = false
        for (i in 0 until count) {
            val idx = acquireSlot()
            if (idx < 0) break
            spawned = true
            val azimuth = nextRandRange(0f, TWO_PI)
            val spd = nextRandRange(5f, 18f)
            val hot = nextRand01()
            initSlot(
                idx = idx,
                kind = ParticleKind.COLLISION_SPARK,
                x = x + nextRandRange(-0.25f, 0.25f),
                y = (y + nextRandRange(-0.1f, 0.25f)).coerceAtLeast(GROUND_Y),
                z = z + nextRandRange(-0.25f, 0.25f),
                velX = cos(azimuth) * spd,
                velY = nextRandRange(2.4f, 8.8f),
                velZ = sin(azimuth) * spd,
                cr = 1.0f,
                cg = 0.45f + hot * 0.50f,
                cb = 0.10f + hot * 0.68f,
                ca = 1.0f,
                partSize = nextRandRange(0.10f, 0.22f),
                life = nextRandRange(0.28f, 0.62f),
            )
        }
        return spawned
    }

    fun spawnScrapeSparks(
        x: Float,
        y: Float,
        z: Float,
        sideX: Float,
        sideZ: Float,
        backX: Float,
        backZ: Float,
    ): Boolean {
        val idx = acquireSlot()
        if (idx < 0) return false
        val backSpd = nextRandRange(8f, 18f)
        val inwardSpd = nextRandRange(2.2f, 6.4f)
        val hot = nextRand01()
        initSlot(
            idx = idx,
            kind = ParticleKind.SCRAPE_SPARK,
            x = x + nextRandRange(-0.08f, 0.08f),
            y = y.coerceAtLeast(GROUND_Y),
            z = z + nextRandRange(-0.08f, 0.08f),
            velX = backX * backSpd - sideX * inwardSpd,
            velY = nextRandRange(1.4f, 5.2f),
            velZ = backZ * backSpd - sideZ * inwardSpd,
            cr = 1.0f,
            cg = 0.68f + hot * 0.30f,
            cb = 0.14f + hot * 0.46f,
            ca = nextRandRange(0.85f, 1.0f),
            partSize = nextRandRange(0.09f, 0.16f),
            life = nextRandRange(0.18f, 0.42f),
        )
        return true
    }

    fun spawnCheckpointBurst(
        x: Float,
        y: Float,
        z: Float,
        rightX: Float,
        rightZ: Float,
        count: Int = 32,
    ): Boolean {
        if (cap == 0 || count <= 0) return false
        var spawned = false
        for (i in 0 until count) {
            val idx = acquireSlot()
            if (idx < 0) break
            spawned = true
            val angle = (i.toFloat() / count) * TWO_PI + nextRandRange(-0.18f, 0.18f)
            val ringSpd = nextRandRange(6f, 16f)
            val radialR = cos(angle)
            val radialY = sin(angle)
            val fwdJitter = nextRandRange(-3.5f, 3.5f)
            val fwdX = -rightZ
            val fwdZ = rightX
            val mint = nextRand01()
            initSlot(
                idx = idx,
                kind = ParticleKind.CHECKPOINT_BURST,
                x = x + rightX * radialR * 0.9f,
                y = (y + radialY * 0.5f).coerceAtLeast(GROUND_Y),
                z = z + rightZ * radialR * 0.9f,
                velX = rightX * radialR * ringSpd + fwdX * fwdJitter,
                velY = radialY * ringSpd * 0.72f + 1.8f,
                velZ = rightZ * radialR * ringSpd + fwdZ * fwdJitter,
                cr = 0.12f + mint * 0.35f,
                cg = 0.96f,
                cb = 0.56f + mint * 0.36f,
                ca = 0.95f,
                partSize = nextRandRange(0.16f, 0.30f),
                life = nextRandRange(0.40f, 0.78f),
            )
        }
        return spawned
    }

    fun spawnSpeedStreak(
        x: Float,
        y: Float,
        z: Float,
        fwdX: Float,
        fwdZ: Float,
        rightX: Float,
        rightZ: Float,
        intensity: Float,
    ): Boolean {
        val idx = acquireSlot()
        if (idx < 0) return false
        val clamped = intensity.coerceIn(0.1f, 1f)
        val latOffset = nextRandRange(-9.5f, 9.5f)
        val vertical = nextRandRange(0.5f, 4.8f)
        val ahead = nextRandRange(24f, 62f)
        val streakSpd = 55f + clamped * 52f
        val cyanMix = nextRand01()
        initSlot(
            idx = idx,
            kind = ParticleKind.SPEED_STREAK,
            x = x + fwdX * ahead + rightX * latOffset,
            y = vertical,
            z = z + fwdZ * ahead + rightZ * latOffset,
            velX = -fwdX * streakSpd,
            velY = 0f,
            velZ = -fwdZ * streakSpd,
            cr = 0.25f + cyanMix * 0.55f,
            cg = 0.88f,
            cb = 1.0f,
            ca = nextRandRange(0.28f, 0.58f) * clamped,
            partSize = nextRandRange(0.03f, 0.06f),
            life = nextRandRange(0.18f, 0.34f),
            streak = nextRandRange(2.4f, 5.8f) * (0.65f + clamped * 0.55f),
        )
        return true
    }

    fun spawnRainDrizzle(
        x: Float,
        y: Float,
        z: Float,
        fwdX: Float,
        fwdZ: Float,
        rightX: Float,
        rightZ: Float,
    ): Boolean {
        val idx = acquireSlot()
        if (idx < 0) return false
        val ahead = nextRandRange(4f, 46f)
        val latOffset = nextRandRange(-16f, 16f)
        val startY = y + nextRandRange(7f, 18f)
        initSlot(
            idx = idx,
            kind = ParticleKind.RAIN_DRIZZLE,
            x = x + fwdX * ahead + rightX * latOffset,
            y = startY,
            z = z + fwdZ * ahead + rightZ * latOffset,
            velX = -fwdX * 8f + nextRandRange(-0.8f, 0.8f),
            velY = -nextRandRange(24f, 34f),
            velZ = -fwdZ * 8f + nextRandRange(-0.8f, 0.8f),
            cr = 0.55f,
            cg = 0.78f,
            cb = 1.0f,
            ca = nextRandRange(0.16f, 0.32f),
            partSize = 0.025f,
            life = nextRandRange(0.32f, 0.62f),
            streak = nextRandRange(1.2f, 2.2f),
        )
        return true
    }

    fun update(dt: Float) {
        if (dt.isNaN() || dt <= 0f) return
        for (i in 0 until cap) {
            if (!active[i]) continue
            val nextAge = age[i] + dt
            if (nextAge >= maxLife[i]) {
                active[i] = false
                _activeCount--
                continue
            }
            age[i] = nextAge

            val kind = kindOrd[i]
            val appliesGravity = kind == KIND_DRIFT_SPARK ||
                kind == KIND_COLLISION_SPARK ||
                kind == KIND_SCRAPE_SPARK
            if (appliesGravity) {
                vy[i] -= SPARK_GRAVITY * dt
            } else if (kind == KIND_CHECKPOINT_BURST) {
                vy[i] -= CHECKPOINT_GRAVITY * dt
            }

            px[i] += vx[i] * dt
            py[i] += vy[i] * dt
            pz[i] += vz[i] * dt

            if (appliesGravity && py[i] < GROUND_Y) {
                py[i] = GROUND_Y
                if (vy[i] < 0f) {
                    vy[i] = -vy[i] * SPARK_BOUNCE_DAMPING
                }
                vx[i] *= SPARK_FLOOR_FRICTION
                vz[i] *= SPARK_FLOOR_FRICTION
            } else if (kind == KIND_RAIN_DRIZZLE && py[i] < GROUND_Y) {
                active[i] = false
                _activeCount--
            }
        }
    }

    fun clear() {
        for (i in 0 until cap) {
            active[i] = false
        }
        _activeCount = 0
        nextCursor = 0
    }

    /**
     * Writes 6 vertices per active particle, 7 floats per vertex (px, py, pz, r, g, b, a).
     * Returns total float count written, guaranteed <= out.size.
     */
    fun writeVertices(
        out: FloatArray,
        camRightX: Float,
        camRightY: Float,
        camRightZ: Float,
        camUpX: Float,
        camUpY: Float,
        camUpZ: Float,
    ): Int {
        if (out.size < FLOATS_PER_PARTICLE || _activeCount == 0) return 0
        var offset = 0
        for (i in 0 until cap) {
            if (!active[i]) continue
            if (offset + FLOATS_PER_PARTICLE > out.size) break

            val life = maxLife[i]
            val lifeFrac = (1f - age[i] / life).coerceIn(0f, 1f)
            val cr = r[i]
            val cg = g[i]
            val cb = b[i]
            val ca = (a[i] * lifeFrac).coerceIn(0f, 1f)

            val cx = px[i]
            val cy = py[i]
            val cz = pz[i]
            val kind = kindOrd[i]

            var rx: Float
            var ry: Float
            var rz: Float
            var ux: Float
            var uy: Float
            var uz: Float

            if (kind == KIND_SPEED_STREAK || kind == KIND_RAIN_DRIZZLE) {
                val velX = vx[i]
                val velY = vy[i]
                val velZ = vz[i]
                val vLen = sqrt(velX * velX + velY * velY + velZ * velZ)
                val dx: Float
                val dy: Float
                val dz: Float
                if (vLen > 1e-4f) {
                    val inv = 1f / vLen
                    dx = velX * inv
                    dy = velY * inv
                    dz = velZ * inv
                } else {
                    dx = 0f
                    dy = 1f
                    dz = 0f
                }

                // Side axis perpendicular to streak direction and camera up, falling back to camera right.
                var sx = dy * camUpZ - dz * camUpY
                var sy = dz * camUpX - dx * camUpZ
                var sz = dx * camUpY - dy * camUpX
                val sLenSq = sx * sx + sy * sy + sz * sz
                if (sLenSq > 1e-6f) {
                    val invS = 1f / sqrt(sLenSq)
                    sx *= invS
                    sy *= invS
                    sz *= invS
                } else {
                    sx = camRightX
                    sy = camRightY
                    sz = camRightZ
                }

                val halfW = size[i] * 0.5f
                val halfL = streakLen[i] * 0.5f
                rx = sx * halfW
                ry = sy * halfW
                rz = sz * halfW
                ux = dx * halfL
                uy = dy * halfL
                uz = dz * halfL
            } else {
                val halfS = size[i] * 0.5f * if (kind == KIND_FLAME) (0.55f + 0.45f * lifeFrac) else 1f
                rx = camRightX * halfS
                ry = camRightY * halfS
                rz = camRightZ * halfS
                ux = camUpX * halfS
                uy = camUpY * halfS
                uz = camUpZ * halfS
            }

            val x0 = cx - rx - ux; val y0 = cy - ry - uy; val z0 = cz - rz - uz
            val x1 = cx + rx - ux; val y1 = cy + ry - uy; val z1 = cz + rz - uz
            val x2 = cx + rx + ux; val y2 = cy + ry + uy; val z2 = cz + rz + uz
            val x3 = cx - rx + ux; val y3 = cy - ry + uy; val z3 = cz - rz + uz

            // Triangle 1: (0, 1, 2)
            out[offset++] = x0; out[offset++] = y0; out[offset++] = z0
            out[offset++] = cr; out[offset++] = cg; out[offset++] = cb; out[offset++] = ca

            out[offset++] = x1; out[offset++] = y1; out[offset++] = z1
            out[offset++] = cr; out[offset++] = cg; out[offset++] = cb; out[offset++] = ca

            out[offset++] = x2; out[offset++] = y2; out[offset++] = z2
            out[offset++] = cr; out[offset++] = cg; out[offset++] = cb; out[offset++] = ca

            // Triangle 2: (0, 2, 3)
            out[offset++] = x0; out[offset++] = y0; out[offset++] = z0
            out[offset++] = cr; out[offset++] = cg; out[offset++] = cb; out[offset++] = ca

            out[offset++] = x2; out[offset++] = y2; out[offset++] = z2
            out[offset++] = cr; out[offset++] = cg; out[offset++] = cb; out[offset++] = ca

            out[offset++] = x3; out[offset++] = y3; out[offset++] = z3
            out[offset++] = cr; out[offset++] = cg; out[offset++] = cb; out[offset++] = ca
        }
        return offset
    }

    companion object {
        const val FLOATS_PER_VERTEX = 7
        const val VERTS_PER_PARTICLE = 6
        const val FLOATS_PER_PARTICLE = 42
        const val DEFAULT_CAPACITY = 512

        private const val DEFAULT_SEED = 0x51A7F3C9
        private const val TWO_PI = (Math.PI * 2.0).toFloat()
        private const val GROUND_Y = 0.02f
        private const val SPARK_GRAVITY = 19.5f
        private const val CHECKPOINT_GRAVITY = 4.2f
        private const val SPARK_BOUNCE_DAMPING = 0.42f
        private const val SPARK_FLOOR_FRICTION = 0.78f

        private val KIND_FLAME = ParticleKind.FLAME.ordinal
        private val KIND_DRIFT_SPARK = ParticleKind.DRIFT_SPARK.ordinal
        private val KIND_COLLISION_SPARK = ParticleKind.COLLISION_SPARK.ordinal
        private val KIND_SCRAPE_SPARK = ParticleKind.SCRAPE_SPARK.ordinal
        private val KIND_CHECKPOINT_BURST = ParticleKind.CHECKPOINT_BURST.ordinal
        private val KIND_SPEED_STREAK = ParticleKind.SPEED_STREAK.ordinal
        private val KIND_RAIN_DRIZZLE = ParticleKind.RAIN_DRIZZLE.ordinal
    }
}
