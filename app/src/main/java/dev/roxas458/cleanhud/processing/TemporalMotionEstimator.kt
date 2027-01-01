package dev.roxas458.cleanhud.processing

import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** A local, block-matched motion vector in analysis-image pixels. */
data class MotionVector(
    val dx: Float,
    val dy: Float,
    val confidence: Float,
) {
    companion object {
        val ZERO = MotionVector(0f, 0f, 0f)
    }
}

/**
 * Sparse optical-flow field. Vectors are laid out row-major on a fixed grid;
 * the GPU shader bilinearly interpolates the field for each masked pixel.
 */
data class MotionField(
    val columns: Int,
    val rows: Int,
    val vectors: Array<MotionVector>,
) {
    val averageConfidence: Float
        get() = if (vectors.isEmpty()) 0f else vectors.sumOf { it.confidence.toDouble() }.toFloat() / vectors.size

    operator fun get(column: Int, row: Int): MotionVector = vectors[row * columns + column]

    /**
     * Pack the field into a tiny RGBA flow texture. R/G encode signed local
     * displacement, B stores confidence and A is opaque. Y is inverted because
     * glReadPixels uses a bottom-origin image while the mask editor is top-origin.
     */
    fun writeTextureBuffer(destination: ByteBuffer, maxDisplacement: Float = 6f) {
        require(destination.capacity() >= vectors.size * CHANNELS_PER_VECTOR)
        require(maxDisplacement > 0f)
        destination.clear()
        for (vector in vectors) {
            val normalizedX = (vector.dx / maxDisplacement).coerceIn(-1f, 1f)
            val normalizedY = (-vector.dy / maxDisplacement).coerceIn(-1f, 1f)
            destination.put(encodeSigned(normalizedX))
            destination.put(encodeSigned(normalizedY))
            destination.put((vector.confidence.coerceIn(0f, 1f) * 255f).roundToInt().toByte())
            destination.put(0xFF.toByte())
        }
        destination.flip()
    }

    private fun encodeSigned(value: Float): Byte =
        ((value * 0.5f + 0.5f) * 255f).roundToInt().coerceIn(0, 255).toByte()

    companion object {
        const val GRID_COLUMNS = 8
        const val GRID_ROWS = 5
        const val VECTOR_COUNT = GRID_COLUMNS * GRID_ROWS
        private const val CHANNELS_PER_VECTOR = 4

        fun zero(): MotionField = MotionField(
            GRID_COLUMNS,
            GRID_ROWS,
            Array(VECTOR_COUNT) { MotionVector.ZERO },
        )
    }
}

/**
 * Bounded sparse optical-flow estimator for offline restoration.
 *
 * Each grid cell independently searches a small displacement window using
 * patch SAD. Texture strength and best-vs-second-best separation reject flat,
 * ambiguous and newly exposed blocks. The result is a local vector field,
 * not a single camera-wide translation and not dense per-pixel flow.
 */
class TemporalMotionEstimator(
    private val blockRadius: Int = 2,
    private val searchRadius: Int = 6,
) {
    fun estimate(
        previous: ByteArray?,
        current: ByteArray,
        width: Int,
        height: Int,
    ): MotionField {
        require(width > blockRadius * 2 + searchRadius * 2) { "Motion analysis width is too small." }
        require(height > blockRadius * 2 + searchRadius * 2) { "Motion analysis height is too small." }
        require(current.size >= width * height) { "Current luma plane is incomplete." }
        if (previous == null || previous.size < width * height) return MotionField.zero()

        val result = Array(MotionField.VECTOR_COUNT) { MotionVector.ZERO }
        for (row in 0 until MotionField.GRID_ROWS) {
            for (column in 0 until MotionField.GRID_COLUMNS) {
                val targetX = (column.toFloat() / (MotionField.GRID_COLUMNS - 1) * (width - 1)).roundToInt()
                val targetY = (row.toFloat() / (MotionField.GRID_ROWS - 1) * (height - 1)).roundToInt()
                val centerX = targetX.coerceIn(blockRadius + searchRadius, width - blockRadius - searchRadius - 1)
                val centerY = targetY.coerceIn(blockRadius + searchRadius, height - blockRadius - searchRadius - 1)
                result[row * MotionField.GRID_COLUMNS + column] = matchBlock(
                    previous = previous,
                    current = current,
                    width = width,
                    centerX = centerX,
                    centerY = centerY,
                )
            }
        }
        return MotionField(MotionField.GRID_COLUMNS, MotionField.GRID_ROWS, result)
    }

    /**
     * Detect a hard scene cut from bounded luma samples. Gradual motion and
     * ordinary animation do not trigger this unless almost the whole frame
     * changes with very little local agreement.
     */
    fun isSceneCut(previous: ByteArray?, current: ByteArray, width: Int, height: Int): Boolean {
        require(width > 0 && height > 0)
        require(current.size >= width * height)
        if (previous == null || previous.size < width * height) return false

        var absoluteDifference = 0L
        var stableSamples = 0
        var samples = 0
        val stepX = max(1, width / SCENE_SAMPLE_COLUMNS)
        val stepY = max(1, height / SCENE_SAMPLE_ROWS)
        var y = 0
        while (y < height) {
            var x = 0
            while (x < width) {
                val difference = abs(
                    (current[y * width + x].toInt() and 0xFF) -
                        (previous[y * width + x].toInt() and 0xFF),
                )
                absoluteDifference += difference
                if (difference <= SCENE_STABLE_LUMA_DELTA) stableSamples++
                samples++
                x += stepX
            }
            y += stepY
        }
        if (samples == 0) return false
        val meanDifference = absoluteDifference.toFloat() / samples
        val stableRatio = stableSamples.toFloat() / samples
        return meanDifference >= SCENE_CUT_MEAN_DELTA && stableRatio <= SCENE_CUT_STABLE_RATIO
    }

    private fun matchBlock(
        previous: ByteArray,
        current: ByteArray,
        width: Int,
        centerX: Int,
        centerY: Int,
    ): MotionVector {
        val patchArea = (blockRadius * 2 + 1) * (blockRadius * 2 + 1)
        var sum = 0L
        var sumSquares = 0L
        for (py in -blockRadius..blockRadius) {
            val row = (centerY + py) * width
            for (px in -blockRadius..blockRadius) {
                val value = current[row + centerX + px].toInt() and 0xFF
                sum += value
                sumSquares += value.toLong() * value
            }
        }
        val variance = (sumSquares.toDouble() / patchArea - (sum.toDouble() / patchArea).let { it * it }).toFloat()
        if (variance < MIN_PATCH_VARIANCE) return MotionVector.ZERO

        var bestError = Float.MAX_VALUE
        var secondBestError = Float.MAX_VALUE
        var bestDx = 0
        var bestDy = 0
        for (dy in -searchRadius..searchRadius) {
            for (dx in -searchRadius..searchRadius) {
                var error = 0L
                for (py in -blockRadius..blockRadius) {
                    val currentRow = (centerY + py) * width
                    val previousRow = (centerY + py - dy) * width
                    for (px in -blockRadius..blockRadius) {
                        val a = current[currentRow + centerX + px].toInt() and 0xFF
                        val b = previous[previousRow + centerX + px - dx].toInt() and 0xFF
                        error += abs(a - b)
                    }
                }
                val score = error.toFloat() / patchArea
                if (score < bestError) {
                    secondBestError = bestError
                    bestError = score
                    bestDx = dx
                    bestDy = dy
                } else if (score < secondBestError) {
                    secondBestError = score
                }
            }
        }

        if (bestError > MAX_PATCH_ERROR) return MotionVector.ZERO
        val uniqueness = ((secondBestError - bestError) / max(12f, secondBestError)).coerceIn(0f, 1f)
        val textureStrength = (variance / TEXTURE_VARIANCE_FOR_FULL_CONFIDENCE).coerceIn(0f, 1f)
        val photometricConfidence = (1f - bestError / MAX_PATCH_ERROR).coerceIn(0f, 1f)
        val confidence = (photometricConfidence * uniqueness * textureStrength).coerceIn(0f, 1f)
        if (confidence < MIN_VECTOR_CONFIDENCE) return MotionVector.ZERO
        return MotionVector(bestDx.toFloat(), bestDy.toFloat(), confidence)
    }

    private companion object {
        const val SCENE_SAMPLE_COLUMNS = 48
        const val SCENE_SAMPLE_ROWS = 27
        const val SCENE_STABLE_LUMA_DELTA = 18
        const val SCENE_CUT_MEAN_DELTA = 52f
        const val SCENE_CUT_STABLE_RATIO = 0.18f
        const val MIN_PATCH_VARIANCE = 24f
        const val TEXTURE_VARIANCE_FOR_FULL_CONFIDENCE = 1800f
        const val MAX_PATCH_ERROR = 44f
        const val MIN_VECTOR_CONFIDENCE = 0.08f
    }
}
