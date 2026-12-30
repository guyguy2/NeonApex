package com.happypuppy.neonapex.sim

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reusable zero-allocation pose output for Ghost Car playback interpolation.
 */
class GhostPose(
    var distance: Float = 0f,
    var lateral: Float = 0f,
    var yawDeg: Float = 0f,
    var isBoosting: Boolean = false,
    var active: Boolean = false,
) {
    fun clear() {
        distance = 0f
        lateral = 0f
        yawDeg = 0f
        isBoosting = false
        active = false
    }
}

/**
 * Immutable compact fixed-interval (10 Hz) ghost recording for a single track run.
 * Stores quantized primitive arrays to keep JSON persistence compact and zero-reflection:
 *   - distancesDm: spline distance in decimeters (0.1 m precision)
 *   - lateralsCm: lateral offset in centimeters (0.01 m precision)
 *   - yawsDeciDeg: visual slip yaw in tenths of a degree (0.1 deg precision)
 *   - boostFlags: 0 or 1 byte per sample
 *   - totalDistancesDm: unwrapped total run distance in decimeters for accurate split deltas
 */
class GhostReplay(
    val trackId: String,
    val totalTimeSec: Float,
    val sampleIntervalSec: Float,
    val sampleCount: Int,
    val distancesDm: IntArray,
    val lateralsCm: IntArray,
    val yawsDeciDeg: IntArray,
    val boostFlags: ByteArray,
    val totalDistancesDm: IntArray = IntArray(sampleCount),
) {
    init {
        require(sampleCount >= 0) { "sampleCount must be >= 0" }
        require(sampleIntervalSec > 0f && sampleIntervalSec.isFinite()) { "sampleIntervalSec must be positive finite" }
        require(distancesDm.size >= sampleCount)
        require(lateralsCm.size >= sampleCount)
        require(yawsDeciDeg.size >= sampleCount)
        require(boostFlags.size >= sampleCount)
        require(totalDistancesDm.size >= sampleCount)
    }

    val isValid: Boolean
        get() = sampleCount >= 2 && totalTimeSec.isFinite() && totalTimeSec > 0f

    fun distanceAt(index: Int): Float = distancesDm[index] * 0.1f
    fun lateralAt(index: Int): Float = lateralsCm[index] * 0.01f
    fun yawDegAt(index: Int): Float = yawsDeciDeg[index] * 0.1f
    fun isBoostingAt(index: Int): Boolean = boostFlags[index].toInt() != 0
    fun totalDistanceAt(index: Int): Float = totalDistancesDm[index] * 0.1f

    /**
     * Compact semicolon-delimited delta-encoded string for fast, tiny, reflection-free persistence.
     * Format: "d0,l0,y0,b0,td0;dd1,dl1,dy1,b1,dtd1;..."
     */
    fun encodeCompact(): String {
        if (sampleCount <= 0) return ""
        val sb = StringBuilder(sampleCount * 16)
        var prevD = 0
        var prevL = 0
        var prevY = 0
        var prevTd = 0
        for (i in 0 until sampleCount) {
            if (i > 0) sb.append(';')
            val d = distancesDm[i]
            val l = lateralsCm[i]
            val y = yawsDeciDeg[i]
            val b = if (boostFlags[i].toInt() != 0) 1 else 0
            val td = totalDistancesDm[i]
            if (i == 0) {
                sb.append(d).append(',').append(l).append(',').append(y).append(',').append(b).append(',').append(td)
            } else {
                sb.append(d - prevD).append(',')
                    .append(l - prevL).append(',')
                    .append(y - prevY).append(',')
                    .append(b).append(',')
                    .append(td - prevTd)
            }
            prevD = d
            prevL = l
            prevY = y
            prevTd = td
        }
        return sb.toString()
    }

    /**
     * Approximate UTF-8 serialized size in bytes of the compact payload.
     */
    fun estimatedByteSize(): Int = encodeCompact().length

    companion object {
        const val DEFAULT_SAMPLE_HZ = 10
        const val DEFAULT_SAMPLE_INTERVAL_SEC = 1f / DEFAULT_SAMPLE_HZ // 0.1s
        const val MAX_SAMPLES = 3600 // 6 minutes @ 10 Hz
        const val MAX_ENCODED_CHARS = 140_000

        fun decodeCompact(
            trackId: String,
            totalTimeSec: Float,
            sampleIntervalSec: Float,
            encoded: String?,
        ): GhostReplay? {
            if (trackId.isBlank() || encoded.isNullOrBlank()) return null
            if (encoded.length > MAX_ENCODED_CHARS) return null
            if (!totalTimeSec.isFinite() || totalTimeSec <= 0f) return null
            if (!sampleIntervalSec.isFinite() || sampleIntervalSec <= 0.01f || sampleIntervalSec > 2f) return null

            var count = 1
            for (i in 0 until encoded.length) {
                if (encoded[i] == ';') count++
            }
            if (count < 2 || count > MAX_SAMPLES) return null

            val distances = IntArray(count)
            val laterals = IntArray(count)
            val yaws = IntArray(count)
            val boosts = ByteArray(count)
            val totalDists = IntArray(count)

            var idx = 0
            var pos = 0
            val len = encoded.length
            var prevD = 0
            var prevL = 0
            var prevY = 0
            var prevTd = 0
            val fields = IntArray(5)

            while (pos < len && idx < count) {
                var f = 0
                var fieldStart = pos
                while (pos <= len) {
                    val ch = if (pos < len) encoded[pos] else ';'
                    if (ch == ',' || ch == ';') {
                        if (f < 5) {
                            val parsed = parseIntStrict(encoded, fieldStart, pos) ?: return null
                            fields[f] = parsed
                            f++
                        }
                        fieldStart = pos + 1
                        if (ch == ';') {
                            pos++
                            break
                        }
                    }
                    pos++
                }
                if (f < 4) return null
                val rawTd = if (f >= 5) fields[4] else 0
                val d = if (idx == 0) fields[0] else prevD + fields[0]
                val l = if (idx == 0) fields[1] else prevL + fields[1]
                val y = if (idx == 0) fields[2] else prevY + fields[2]
                val b = if (fields[3] != 0) 1.toByte() else 0.toByte()
                val td = if (idx == 0) rawTd else prevTd + rawTd

                if (d < -100_000 || d > 200_000) return null
                if (l < -5_000 || l > 5_000) return null
                if (y < -3_600 || y > 3_600) return null

                distances[idx] = d
                laterals[idx] = l
                yaws[idx] = y
                boosts[idx] = b
                totalDists[idx] = max(0, td)

                prevD = d
                prevL = l
                prevY = y
                prevTd = totalDists[idx]
                idx++
            }

            if (idx < 2) return null
            return GhostReplay(
                trackId = trackId,
                totalTimeSec = totalTimeSec,
                sampleIntervalSec = sampleIntervalSec,
                sampleCount = idx,
                distancesDm = distances,
                lateralsCm = laterals,
                yawsDeciDeg = yaws,
                boostFlags = boosts,
                totalDistancesDm = totalDists,
            )
        }

        private fun parseIntStrict(s: String, start: Int, end: Int): Int? {
            if (start >= end) return null
            var i = start
            var neg = false
            if (s[i] == '-') {
                neg = true
                i++
                if (i >= end) return null
            }
            var acc = 0L
            while (i < end) {
                val c = s[i]
                if (c !in '0'..'9') return null
                acc = acc * 10L + (c - '0')
                if (acc > Int.MAX_VALUE.toLong()) return null
                i++
            }
            return if (neg) (-acc).toInt() else acc.toInt()
        }
    }
}

/**
 * Deterministic zero-allocation-per-step Ghost Car recorder sampling at fixed 10 Hz intervals.
 */
class GhostRecorder(
    private val sampleIntervalSec: Float = GhostReplay.DEFAULT_SAMPLE_INTERVAL_SEC,
    private val maxSamples: Int = GhostReplay.MAX_SAMPLES,
) {
    private val distancesDm = IntArray(maxSamples)
    private val lateralsCm = IntArray(maxSamples)
    private val yawsDeciDeg = IntArray(maxSamples)
    private val boostFlags = ByteArray(maxSamples)
    private val totalDistancesDm = IntArray(maxSamples)

    private var trackId: String = ""
    private var recording = false
    private var count = 0
    private var accumSec = 0f
    private var elapsedSec = 0f

    val isRecording: Boolean get() = recording
    val sampleCount: Int get() = count

    fun start(
        trackId: String,
        initialDistance: Float,
        initialLateral: Float,
        initialYawDeg: Float,
        initialBoosting: Boolean,
        initialTotalDistance: Float = 0f,
    ) {
        this.trackId = trackId
        this.recording = true
        this.count = 0
        this.accumSec = 0f
        this.elapsedSec = 0f
        pushSample(initialDistance, initialLateral, initialYawDeg, initialBoosting, initialTotalDistance)
    }

    fun update(
        dt: Float,
        distance: Float,
        lateral: Float,
        yawDeg: Float,
        isBoosting: Boolean,
        totalDistance: Float,
    ) {
        if (!recording || dt <= 0f || !dt.isFinite()) return
        elapsedSec += dt
        accumSec += dt
        while (accumSec + EPS >= sampleIntervalSec && count < maxSamples) {
            accumSec = (accumSec - sampleIntervalSec).coerceAtLeast(0f)
            pushSample(distance, lateral, yawDeg, isBoosting, totalDistance)
        }
    }

    fun finish(
        finalTimeSec: Float,
        finalDistance: Float,
        finalLateral: Float,
        finalYawDeg: Float,
        finalBoosting: Boolean,
        finalTotalDistance: Float,
    ): GhostReplay? {
        if (!recording || trackId.isBlank()) return null
        recording = false
        val resolvedTime = if (finalTimeSec.isFinite() && finalTimeSec > 0f) finalTimeSec else elapsedSec
        if (resolvedTime <= 0f) return null

        // Always append a final sample if the finish didn't land exactly on a sample boundary.
        if (count < maxSamples && (count == 0 || accumSec > 0.005f)) {
            pushSample(finalDistance, finalLateral, finalYawDeg, finalBoosting, finalTotalDistance)
        }
        if (count < 2) return null

        return GhostReplay(
            trackId = trackId,
            totalTimeSec = resolvedTime,
            sampleIntervalSec = sampleIntervalSec,
            sampleCount = count,
            distancesDm = distancesDm.copyOf(count),
            lateralsCm = lateralsCm.copyOf(count),
            yawsDeciDeg = yawsDeciDeg.copyOf(count),
            boostFlags = boostFlags.copyOf(count),
            totalDistancesDm = totalDistancesDm.copyOf(count),
        )
    }

    fun cancel() {
        recording = false
        count = 0
        accumSec = 0f
        elapsedSec = 0f
    }

    private fun pushSample(
        distance: Float,
        lateral: Float,
        yawDeg: Float,
        isBoosting: Boolean,
        totalDistance: Float,
    ) {
        if (count >= maxSamples) return
        val safeDist = if (distance.isFinite()) distance else 0f
        val safeLat = if (lateral.isFinite()) lateral.coerceIn(-25f, 25f) else 0f
        val safeYaw = if (yawDeg.isFinite()) yawDeg.coerceIn(-180f, 180f) else 0f
        val safeTotal = if (totalDistance.isFinite()) max(0f, totalDistance) else 0f
        distancesDm[count] = (safeDist * 10f).roundToInt()
        lateralsCm[count] = (safeLat * 100f).roundToInt()
        yawsDeciDeg[count] = (safeYaw * 10f).roundToInt()
        boostFlags[count] = if (isBoosting) 1 else 0
        totalDistancesDm[count] = (safeTotal * 10f).roundToInt()
        count++
    }

    companion object {
        private const val EPS = 1e-5f
    }
}

/**
 * Zero-allocation Ghost Car playback interpolator and live split-delta evaluator.
 */
class GhostPlayer(
    private var replay: GhostReplay? = null,
) {
    private var lastSplitIdx: Int = 0

    val hasGhost: Boolean
        get() = replay?.isValid == true

    val ghostTimeSec: Float
        get() = replay?.totalTimeSec ?: 0f

    fun setReplay(newReplay: GhostReplay?) {
        replay = newReplay
        lastSplitIdx = 0
    }

    fun resetSplitCursor() {
        lastSplitIdx = 0
    }

    /**
     * Interpolates the ghost pose at [timeSec] into [outPose] with zero heap allocations.
     * Handles closed-spline distance wrap-around seamlessly.
     */
    fun sampleInto(timeSec: Float, trackLength: Float, outPose: GhostPose): Boolean {
        val g = replay
        if (g == null || !g.isValid || !timeSec.isFinite() || timeSec < 0f) {
            outPose.clear()
            return false
        }
        if (timeSec > g.totalTimeSec) {
            outPose.clear()
            return false
        }

        val lastIdx = g.sampleCount - 1
        val posF = (timeSec / g.sampleIntervalSec).coerceIn(0f, lastIdx.toFloat())
        val i0 = posF.toInt().coerceIn(0, lastIdx)
        val i1 = min(i0 + 1, lastIdx)
        val frac = (posF - i0).coerceIn(0f, 1f)

        val d0 = g.distanceAt(i0)
        val d1 = g.distanceAt(i1)
        val interpDist = if (trackLength > 1f) {
            var diff = d1 - d0
            val half = trackLength * 0.5f
            if (diff > half) diff -= trackLength
            if (diff < -half) diff += trackLength
            var raw = d0 + diff * frac
            raw %= trackLength
            if (raw < 0f) raw += trackLength
            raw
        } else {
            d0 + (d1 - d0) * frac
        }

        val l0 = g.lateralAt(i0)
        val l1 = g.lateralAt(i1)
        val y0 = g.yawDegAt(i0)
        val y1 = g.yawDegAt(i1)

        outPose.distance = interpDist
        outPose.lateral = l0 + (l1 - l0) * frac
        outPose.yawDeg = y0 + (y1 - y0) * frac
        outPose.isBoosting = if (frac < 0.5f) g.isBoostingAt(i0) else g.isBoostingAt(i1)
        outPose.active = true
        return true
    }

    /**
     * Returns live split delta in seconds against the ghost at the player's current [totalDistance]:
     *   - negative (e.g. -0.42f): player is AHEAD of personal best (emerald)
     *   - positive (e.g. +0.31f): player is BEHIND personal best (rose)
     * Returns null when no ghost replay is available or total-distance telemetry is absent.
     */
    fun computeSplitDeltaSec(playerElapsedSec: Float, playerTotalDistance: Float): Float? {
        val g = replay ?: return null
        if (!g.isValid || !playerElapsedSec.isFinite() || !playerTotalDistance.isFinite()) return null
        val n = g.sampleCount
        val maxTotalDm = g.totalDistancesDm[n - 1]
        if (maxTotalDm <= 0) return null

        val targetDm = (playerTotalDistance * 10f).coerceIn(0f, maxTotalDm.toFloat())
        var idx = lastSplitIdx.coerceIn(0, n - 2)
        while (idx > 0 && g.totalDistancesDm[idx] > targetDm) {
            idx--
        }
        while (idx < n - 2 && g.totalDistancesDm[idx + 1] < targetDm) {
            idx++
        }
        lastSplitIdx = idx

        val d0 = g.totalDistancesDm[idx].toFloat()
        val d1 = g.totalDistancesDm[idx + 1].toFloat()
        val span = d1 - d0
        val frac = if (abs(span) > 1e-4f) ((targetDm - d0) / span).coerceIn(0f, 1f) else 0f
        val ghostTimeAtDist = ((idx + frac) * g.sampleIntervalSec).coerceAtMost(g.totalTimeSec)
        return playerElapsedSec - ghostTimeAtDist
    }
}
