package com.happypuppy.neonapex.sim

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

data class TrackPoint(
    val x: Float,
    val z: Float,
    val tangentX: Float,
    val tangentZ: Float,
    val rightX: Float,
    val rightZ: Float,
    val yawRad: Float,
    val curvature: Float,
)

class MutableTrackPoint(
    var x: Float = 0f,
    var z: Float = 0f,
    var tangentX: Float = 0f,
    var tangentZ: Float = -1f,
    var rightX: Float = 1f,
    var rightZ: Float = 0f,
    var yawRad: Float = 0f,
    var curvature: Float = 0f,
)

class TrackSpline(
    controlPoints: List<Pair<Float, Float>> = DEFAULT_CONTROL_POINTS,
    sampleCount: Int = Tuning.TRACK_SAMPLES,
) {
    private val xs = FloatArray(sampleCount)
    private val zs = FloatArray(sampleCount)
    private val tx = FloatArray(sampleCount)
    private val tz = FloatArray(sampleCount)
    private val curv = FloatArray(sampleCount)
    private val cumDist = FloatArray(sampleCount + 1)

    val totalLength: Float
    val count: Int = sampleCount

    init {
        require(controlPoints.size >= 4) { "TrackSpline requires at least 4 control points" }
        val n = controlPoints.size
        for (i in 0 until sampleCount) {
            val u = (i.toFloat() / sampleCount) * n
            val seg = u.toInt() % n
            val t = u - seg
            val p0 = controlPoints[(seg - 1 + n) % n]
            val p1 = controlPoints[seg]
            val p2 = controlPoints[(seg + 1) % n]
            val p3 = controlPoints[(seg + 2) % n]
            xs[i] = catmullRom(p0.first, p1.first, p2.first, p3.first, t)
            zs[i] = catmullRom(p0.second, p1.second, p2.second, p3.second, t)
        }

        var acc = 0f
        cumDist[0] = 0f
        for (i in 0 until sampleCount) {
            val next = (i + 1) % sampleCount
            val dx = xs[next] - xs[i]
            val dz = zs[next] - zs[i]
            acc += hypot(dx, dz)
            cumDist[i + 1] = acc
        }
        totalLength = acc

        for (i in 0 until sampleCount) {
            val prev = (i - 1 + sampleCount) % sampleCount
            val next = (i + 1) % sampleCount
            val dx = xs[next] - xs[prev]
            val dz = zs[next] - zs[prev]
            val len = sqrt(dx * dx + dz * dz).coerceAtLeast(1e-5f)
            tx[i] = dx / len
            tz[i] = dz / len
        }

        for (i in 0 until sampleCount) {
            val prev = (i - 1 + sampleCount) % sampleCount
            val next = (i + 1) % sampleCount
            val ds = (cumDist[i + 1] - cumDist[i]).coerceAtLeast(1e-3f) * 2f
            // Signed curvature: positive = curving right, negative = curving left
            val dtx = tx[next] - tx[prev]
            val dtz = tz[next] - tz[prev]
            val rx = -tz[i]
            val rz = tx[i]
            curv[i] = (dtx * rx + dtz * rz) / ds
        }
    }

    fun wrapDistance(distance: Float): Float {
        var d = distance % totalLength
        if (d < 0f) d += totalLength
        return d
    }

    fun sample(distance: Float): TrackPoint {
        val d = wrapDistance(distance)
        var lo = 0
        var hi = count - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (cumDist[mid] <= d) lo = mid else hi = mid - 1
        }
        val i0 = lo
        val i1 = (i0 + 1) % count
        val segLen = (cumDist[i0 + 1] - cumDist[i0]).coerceAtLeast(1e-5f)
        val frac = ((d - cumDist[i0]) / segLen).coerceIn(0f, 1f)

        val px = xs[i0] + (xs[i1] - xs[i0]) * frac
        val pz = zs[i0] + (zs[i1] - zs[i0]) * frac
        val tdx = tx[i0] + (tx[i1] - tx[i0]) * frac
        val tdz = tz[i0] + (tz[i1] - tz[i0]) * frac
        val tLen = sqrt(tdx * tdx + tdz * tdz).coerceAtLeast(1e-5f)
        val ntx = tdx / tLen
        val ntz = tdz / tLen
        // Right vector in Y-up right-handed space: forward x up = (-tz, 0, tx)
        val rx = -ntz
        val rz = ntx
        val yaw = atan2(ntx, ntz)
        val c = curv[i0] + (curv[i1] - curv[i0]) * frac

        return TrackPoint(
            x = px,
            z = pz,
            tangentX = ntx,
            tangentZ = ntz,
            rightX = rx,
            rightZ = rz,
            yawRad = yaw,
            curvature = c,
        )
    }

    /**
     * Zero-allocation variant of [sample] for hot-path rendering queries.
     */
    fun sampleInto(distance: Float, out: MutableTrackPoint) {
        val d = wrapDistance(distance)
        var lo = 0
        var hi = count - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (cumDist[mid] <= d) lo = mid else hi = mid - 1
        }
        val i0 = lo
        val i1 = (i0 + 1) % count
        val segLen = (cumDist[i0 + 1] - cumDist[i0]).coerceAtLeast(1e-5f)
        val frac = ((d - cumDist[i0]) / segLen).coerceIn(0f, 1f)

        val px = xs[i0] + (xs[i1] - xs[i0]) * frac
        val pz = zs[i0] + (zs[i1] - zs[i0]) * frac
        val tdx = tx[i0] + (tx[i1] - tx[i0]) * frac
        val tdz = tz[i0] + (tz[i1] - tz[i0]) * frac
        val tLen = sqrt(tdx * tdx + tdz * tdz).coerceAtLeast(1e-5f)
        val ntx = tdx / tLen
        val ntz = tdz / tLen

        out.x = px
        out.z = pz
        out.tangentX = ntx
        out.tangentZ = ntz
        out.rightX = -ntz
        out.rightZ = ntx
        out.yawRad = atan2(ntx, ntz)
        out.curvature = curv[i0] + (curv[i1] - curv[i0]) * frac
    }

    fun worldPosition(distance: Float, lateralOffset: Float, out: FloatArray) {
        val p = sample(distance)
        out[0] = p.x + p.rightX * lateralOffset
        out[1] = p.z + p.rightZ * lateralOffset
    }

    companion object {
        val DEFAULT_CONTROL_POINTS: List<Pair<Float, Float>> = listOf(
            0f to 0f,
            0f to -160f,
            30f to -310f,
            145f to -390f,
            295f to -375f,
            405f to -275f,
            420f to -120f,
            335f to 15f,
            370f to 165f,
            295f to 310f,
            150f to 345f,
            35f to 255f,
            -15f to 130f,
        )

        private fun catmullRom(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
            val t2 = t * t
            val t3 = t2 * t
            return 0.5f * (
                (2f * p1) +
                    (-p0 + p2) * t +
                    (2f * p0 - 5f * p1 + 4f * p2 - p3) * t2 +
                    (-p0 + 3f * p1 - 3f * p2 + p3) * t3
                )
        }

        const val RAD_TO_DEG = (180.0 / PI).toFloat()
    }
}
