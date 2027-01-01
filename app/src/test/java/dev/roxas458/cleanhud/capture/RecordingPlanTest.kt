package dev.roxas458.cleanhud.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecordingPlanTest {
    @Test
    fun smoothPresetCapsLongEdgeAndUsesThirtyFramesPerSecond() {
        val plan = RecordingPlan.create(2400, 1080)

        assertEquals(1280, plan.width)
        assertEquals(576, plan.height)
        assertEquals(30, plan.frameRate)
        assertTrue(plan.bitRate in 1_000_000..10_000_000)
    }

    @Test
    fun neverUpscalesSmallerDisplays() {
        val plan = RecordingPlan.create(360, 640)

        assertEquals(360, plan.width)
        assertEquals(640, plan.height)
        assertEquals(30, plan.frameRate)
    }

    @Test
    fun keepsOutputDimensionsEven() {
        val plan = RecordingPlan.create(1081, 2341)

        assertEquals(0, plan.width % 2)
        assertEquals(0, plan.height % 2)
        assertTrue(maxOf(plan.width, plan.height) <= RecordingPlan.DEFAULT_MAX_LONG_EDGE)
    }
}
