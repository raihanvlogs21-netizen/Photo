package com.example.engine

import kotlin.math.abs

data class CenterLineDetectionState(
    val isCalibrating: Boolean = true,
    val activityNormalized: Float = 0f,
    val coverageFraction: Float = 0f,
    val isObjectOnLine: Boolean = false,
    val justTriggered: Boolean = false
)

class CenterLineObjectDetector(
    private val calibrationFramesRequired: Int = 5,
    private val cooldownMs: Double = 220.0,
    private val hitFramesRequired: Int = 1,
    private val releaseFramesRequired: Int = 2,
    private val maxLatchHoldMs: Double = 3500.0
) {
    private var baselineLuma: FloatArray = FloatArray(0)
    private var calibrationCount = 0
    private var isLatched = false
    private var latchedAtMs = 0.0
    private var lastTriggerMs = -10_000.0
    private var consecutiveHits = 0
    private var consecutiveClear = 0

    fun reset() {
        baselineLuma = FloatArray(0)
        calibrationCount = 0
        isLatched = false
        latchedAtMs = 0.0
        lastTriggerMs = -10_000.0
        consecutiveHits = 0
        consecutiveClear = 0
    }

    fun process(
        lumaSamples: IntArray,
        timestampMs: Double,
        sensitivity: Float = 0.65f
    ): CenterLineDetectionState {
        if (lumaSamples.isEmpty()) {
            return CenterLineDetectionState()
        }

        if (baselineLuma.size != lumaSamples.size) {
            baselineLuma = FloatArray(lumaSamples.size) { lumaSamples[it].toFloat() }
            calibrationCount = 1
            isLatched = false
            consecutiveHits = 0
            consecutiveClear = 0
            return CenterLineDetectionState(isCalibrating = true)
        }

        if (calibrationCount < calibrationFramesRequired) {
            calibrationCount++
            val inv = 1f / calibrationCount.toFloat()
            for (i in lumaSamples.indices) {
                baselineLuma[i] += (lumaSamples[i].toFloat() - baselineLuma[i]) * inv
            }
            return CenterLineDetectionState(
                isCalibrating = calibrationCount < calibrationFramesRequired
            )
        }

        val clampedSens = sensitivity.coerceIn(0.15f, 0.95f)
        val pixelDiffThreshold = (42f - clampedSens * 28f).coerceIn(12f, 42f)
        val coverageThreshold = (0.28f - clampedSens * 0.22f).coerceIn(0.05f, 0.28f)

        var changedCount = 0
        for (i in lumaSamples.indices) {
            if (abs(lumaSamples[i].toFloat() - baselineLuma[i]) >= pixelDiffThreshold) {
                changedCount++
            }
        }

        val coverage = changedCount.toFloat() / lumaSamples.size.toFloat()
        val activity = (coverage / coverageThreshold).coerceIn(0f, 1f)
        var justTriggered = false

        if (!isLatched) {
            if (coverage >= coverageThreshold) {
                consecutiveHits++
                if (consecutiveHits >= hitFramesRequired &&
                    (timestampMs - lastTriggerMs) >= cooldownMs
                ) {
                    isLatched = true
                    latchedAtMs = timestampMs
                    lastTriggerMs = timestampMs
                    consecutiveHits = 0
                    consecutiveClear = 0
                    justTriggered = true
                }
            } else {
                consecutiveHits = 0
                if (coverage < coverageThreshold * 0.5f) {
                    for (i in lumaSamples.indices) {
                        baselineLuma[i] = baselineLuma[i] * 0.94f + lumaSamples[i].toFloat() * 0.06f
                    }
                }
            }
        } else {
            if (coverage < coverageThreshold * 0.55f) {
                consecutiveClear++
                if (consecutiveClear >= releaseFramesRequired) {
                    isLatched = false
                    consecutiveClear = 0
                }
            } else {
                consecutiveClear = 0
                if ((timestampMs - latchedAtMs) >= maxLatchHoldMs) {
                    for (i in lumaSamples.indices) {
                        baselineLuma[i] = lumaSamples[i].toFloat()
                    }
                    isLatched = false
                }
            }
        }

        return CenterLineDetectionState(
            isCalibrating = false,
            activityNormalized = activity,
            coverageFraction = coverage,
            isObjectOnLine = isLatched,
            justTriggered = justTriggered
        )
    }
}
