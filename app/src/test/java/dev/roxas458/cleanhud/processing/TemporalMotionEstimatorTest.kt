package dev.roxas458.cleanhud.processing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TemporalMotionEstimatorTest {
    @Test
    fun estimatesDifferentMotionInSeparateImageRegions() {
        val width = 64
        val height = 48
        val random = Random(458)
        val previous = ByteArray(width * height) { random.nextInt(0, 256).toByte() }
        val current = ByteArray(width * height)

        for (y in 0 until height) {
            for (x in 0 until width) {
                val delta = if (x < width / 2) 2 else -2
                val sourceX = x - delta
                current[y * width + x] = if (sourceX in 0 until width) previous[y * width + sourceX] else 0
            }
        }

        val field = TemporalMotionEstimator().estimate(previous, current, width, height)
        val left = field[1, 2]
        val right = field[6, 2]
        assertEquals(2f, left.dx, 0.5f)
        assertEquals(-2f, right.dx, 0.5f)
        assertTrue(left.confidence > 0.2f)
        assertTrue(right.confidence > 0.2f)
    }

    @Test
    fun firstFrameProducesAnEmptyConfidenceField() {
        val frame = ByteArray(64 * 48) { 127.toByte() }
        val field = TemporalMotionEstimator().estimate(null, frame, 64, 48)
        assertEquals(0f, field.averageConfidence, 0f)
        assertEquals(MotionVector.ZERO, field[2, 2])
    }

    @Test
    fun rejectsLowTextureBlocks() {
        val previous = ByteArray(64 * 48) { 127.toByte() }
        val current = previous.copyOf()
        val field = TemporalMotionEstimator().estimate(previous, current, 64, 48)
        assertEquals(0f, field.averageConfidence, 0f)
    }

    @Test
    fun detectsHardSceneCutButNotIdenticalFrames() {
        val previous = ByteArray(64 * 48) { 0 }
        val same = previous.copyOf()
        val cut = ByteArray(64 * 48) { 255.toByte() }
        val estimator = TemporalMotionEstimator()

        assertFalse(estimator.isSceneCut(previous, same, 64, 48))
        assertTrue(estimator.isSceneCut(previous, cut, 64, 48))
    }

    @Test
    fun packsLocalMotionIntoCompactRgbaFlowTexture() {
        val vectors = Array(MotionField.VECTOR_COUNT) { MotionVector.ZERO }.also {
            it[7] = MotionVector(3f, -3f, 0.75f)
        }
        val field = MotionField(MotionField.GRID_COLUMNS, MotionField.GRID_ROWS, vectors)
        val destination = java.nio.ByteBuffer.allocateDirect(MotionField.VECTOR_COUNT * 4)
        field.writeTextureBuffer(destination)
        val encoded = ByteArray(MotionField.VECTOR_COUNT * 4)
        destination.get(encoded)

        assertEquals(191, encoded[7 * 4].toInt() and 0xFF)
        assertEquals(191, encoded[7 * 4 + 1].toInt() and 0xFF)
        assertEquals(191, encoded[7 * 4 + 2].toInt() and 0xFF)
        assertEquals(255, encoded[7 * 4 + 3].toInt() and 0xFF)
    }
}
