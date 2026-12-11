package com.example

import com.example.data.model.CaptureTimingMetadata
import com.example.data.model.CrossingPhotoRecord
import com.example.data.model.FpsTarget
import com.example.data.model.StarterSoundType
import com.example.data.model.formatDeltaTime
import com.example.data.model.formatRaceTime
import com.example.engine.CenterLineObjectDetector
import com.example.engine.StarterGunSynth
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun `race and delta time formatters preserve millisecond precision`() {
        assertEquals("10.428s", formatRaceTime(10428.0))
        assertEquals("1:05.004", formatRaceTime(65004.0))
        assertEquals("+0.004s", formatDeltaTime(4.0))
        assertEquals("-0.125s", formatDeltaTime(-125.0))
    }

    @Test
    fun `capture timing metadata serializes column timestamps and crossing snapshots`() {
        val meta = CaptureTimingMetadata(
            columnTimesMs = listOf(0.0, 4.17, 8.33, 12.5),
            slitWidthPx = 2,
            crossingSnapshots = listOf(
                CrossingPhotoRecord(
                    index = 1,
                    timeMs = 8.33,
                    wallClockMillis = 1700000000000L,
                    columnIndex = 2,
                    photoFilePath = "/tmp/cross_1.png",
                    label = "Auto #1"
                )
            )
        )
        val encoded = Json.encodeToString(meta)
        val decoded = Json.decodeFromString<CaptureTimingMetadata>(encoded)
        assertEquals(4, decoded.columnTimesMs.size)
        assertEquals(2, decoded.slitWidthPx)
        assertEquals(4.17, decoded.columnTimesMs[1], 0.001)
        assertEquals(1, decoded.crossingSnapshots.size)
        assertEquals("Auto #1", decoded.crossingSnapshots.first().label)
    }

    @Test
    fun `fps targets expose expected sub-second step precision`() {
        assertEquals(60, FpsTarget.FPS_60.fps)
        assertEquals(120, FpsTarget.FPS_120.fps)
        assertEquals(240, FpsTarget.FPS_240.fps)
    }

    @Test
    fun `center line detector triggers immediately on crossing and resets after object clears`() {
        val detector = CenterLineObjectDetector(
            calibrationFramesRequired = 4,
            cooldownMs = 220.0,
            hitFramesRequired = 1,
            releaseFramesRequired = 2
        )
        val background = IntArray(100) { 120 }
        // Calibrate baseline
        for (i in 0 until 4) {
            val state = detector.process(background, i * 16.0, sensitivity = 0.65f)
            assertFalse(state.justTriggered)
        }

        // Object touches center line -> triggers on first frame
        val objectOnLine = IntArray(100) { idx -> if (idx in 30..69) 200 else 120 }
        val hit1 = detector.process(objectOnLine, 100.0, sensitivity = 0.65f)
        assertTrue(hit1.justTriggered)
        assertTrue(hit1.isObjectOnLine)

        // While object stays on line, it must not re-trigger
        val hold = detector.process(objectOnLine, 150.0, sensitivity = 0.65f)
        assertFalse(hold.justTriggered)
        assertTrue(hold.isObjectOnLine)

        // Object leaves the line
        detector.process(background, 200.0, sensitivity = 0.65f)
        val cleared = detector.process(background, 216.0, sensitivity = 0.65f)
        assertFalse(cleared.isObjectOnLine)

        // Second object crosses after cooldown
        val secondHit = detector.process(objectOnLine, 350.0, sensitivity = 0.65f)
        assertTrue(secondHit.justTriggered)
    }

    @Test
    fun `starter gun synth generates crisp high-amplitude pcm waveforms for every profile`() {
        for (soundType in StarterSoundType.entries) {
            val pcm = StarterGunSynth.generateStarterGunPcm(soundType)
            assertTrue("Expected >= 0.3s audio for $soundType", pcm.size > StarterGunSynth.SAMPLE_RATE / 3)
            val peak = pcm.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("Expected loud peak amplitude for $soundType, got $peak", peak > 18000)
        }

        val marksBeep = StarterGunSynth.generatePrepBeepPcm(isSetTone = false)
        val setBeep = StarterGunSynth.generatePrepBeepPcm(isSetTone = true)
        assertTrue(marksBeep.isNotEmpty())
        assertTrue(setBeep.size > marksBeep.size)
    }
}
