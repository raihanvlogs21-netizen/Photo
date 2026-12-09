package com.example

import com.example.data.model.CaptureTimingMetadata
import com.example.data.model.FpsTarget
import com.example.data.model.formatDeltaTime
import com.example.data.model.formatRaceTime
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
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
    fun `capture timing metadata serializes column timestamps`() {
        val meta = CaptureTimingMetadata(
            columnTimesMs = listOf(0.0, 4.17, 8.33, 12.5),
            slitWidthPx = 2
        )
        val encoded = Json.encodeToString(meta)
        val decoded = Json.decodeFromString<CaptureTimingMetadata>(encoded)
        assertEquals(4, decoded.columnTimesMs.size)
        assertEquals(2, decoded.slitWidthPx)
        assertEquals(4.17, decoded.columnTimesMs[1], 0.001)
    }

    @Test
    fun `fps targets expose expected sub-second step precision`() {
        assertEquals(60, FpsTarget.FPS_60.fps)
        assertEquals(120, FpsTarget.FPS_120.fps)
        assertEquals(240, FpsTarget.FPS_240.fps)
    }
}
