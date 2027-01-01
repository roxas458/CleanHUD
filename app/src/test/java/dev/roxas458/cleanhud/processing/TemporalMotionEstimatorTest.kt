package dev.roxas458.cleanhud.processing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TemporalMotionEstimatorTest {
    @Test
    fun estimatesSmallGlobalTranslation() {
        val width = 32
        val height = 18
        val random = Random(458)
        val previous = ByteArray(width * height) { random.nextInt(0, 256).toByte() }
        val dx = 2
        val dy = 1
        val current = ByteArray(width * height)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val sourceX = x - dx
                val sourceY = y - dy
                current[y * width + x] = if (sourceX in 0 until width && sourceY in 0 until height) {
                    previous[sourceY * width + sourceX]
                } else {
                    0
                }
            }
        }

        val estimate = TemporalMotionEstimator().estimate(previous, current, width, height)
        assertEquals(dx.toFloat(), estimate.dx, 0.5f)
        assertEquals(dy.toFloat(), estimate.dy, 0.5f)
        assertTrue(estimate.confidence > 0.9f)
    }

    @Test
    fun firstFrameHasNoMotionEstimate() {
        val frame = ByteArray(32 * 18) { 127.toByte() }
        val estimate = TemporalMotionEstimator().estimate(null, frame, 32, 18)
        assertEquals(0f, estimate.dx, 0f)
        assertEquals(0f, estimate.dy, 0f)
        assertEquals(0f, estimate.confidence, 0f)
    }
}
