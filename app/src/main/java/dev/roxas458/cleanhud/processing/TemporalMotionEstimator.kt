package dev.roxas458.cleanhud.processing

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Small-resolution block-matching motion estimator.
 *
 * Input frames are grayscale byte planes produced by a tiny GPU readback
 * (for example 32x18). The estimator returns a robust median translation
 * in that reduced coordinate space. It is intentionally bounded and is not
 * a full dense optical-flow implementation.
 */
data class MotionEstimate(
    val dx: Float,
    val dy: Float,
    val confidence: Float,
) {
    companion object {
        val ZERO = MotionEstimate(0f, 0f, 0f)
    }
}

class TemporalMotionEstimator(
    private val blockSize: Int = 3,
    private val searchRadius: Int = 4,
) {
    fun estimate(
        previous: ByteArray?,
        current: ByteArray,
        width: Int,
        height: Int,
    ): MotionEstimate {
        require(width > blockSize * 2 && height > blockSize * 2) {
            "Motion analysis frame is too small."
        }
        require(current.size >= width * height) { "Current luma plane is incomplete." }
        if (previous == null || previous.size < width * height) return MotionEstimate.ZERO

        val vectorsX = ArrayList<Float>(MAX_BLOCKS)
        val vectorsY = ArrayList<Float>(MAX_BLOCKS)
        val errors = ArrayList<Float>(MAX_BLOCKS)
        val strideX = max(blockSize + 1, width / GRID_COLUMNS)
        val strideY = max(blockSize + 1, height / GRID_ROWS)
        val half = blockSize / 2

        var centerY = half + searchRadius
        while (centerY < height - half - searchRadius) {
            var centerX = half + searchRadius
            while (centerX < width - half - searchRadius) {
                var bestError = Float.MAX_VALUE
                var bestDx = 0
                var bestDy = 0

                for (dy in -searchRadius..searchRadius) {
                    for (dx in -searchRadius..searchRadius) {
                        var error = 0L
                        var count = 0
                        for (py in -half..half) {
                            val currentRow = (centerY + py) * width
                            val previousRow = (centerY + py - dy) * width
                            for (px in -half..half) {
                                val a = current[currentRow + centerX + px].toInt() and 0xFF
                                val b = previous[previousRow + centerX + px - dx].toInt() and 0xFF
                                error += abs(a - b)
                                count++
                            }
                        }
                        val score = error.toFloat() / max(1, count)
                        if (score < bestError) {
                            bestError = score
                            bestDx = dx
                            bestDy = dy
                        }
                    }
                }

                // Flat or heavily occluded blocks are poor motion evidence.
                if (bestError <= MAX_ACCEPTED_LUMA_ERROR) {
                    vectorsX.add(bestDx.toFloat())
                    vectorsY.add(bestDy.toFloat())
                    errors.add(bestError)
                }
                centerX += strideX
            }
            centerY += strideY
        }

        if (vectorsX.size < MIN_VALID_BLOCKS) return MotionEstimate.ZERO
        val medianX = median(vectorsX)
        val medianY = median(vectorsY)
        val meanError = errors.average().toFloat()
        val confidence = (1f - meanError / MAX_ACCEPTED_LUMA_ERROR).coerceIn(0f, 1f)
        return MotionEstimate(medianX, medianY, confidence)
    }

    private fun median(values: List<Float>): Float {
        val sorted = values.sorted()
        val middle = sorted.size / 2
        return if (sorted.size % 2 == 0) {
            (sorted[middle - 1] + sorted[middle]) * 0.5f
        } else {
            sorted[middle]
        }
    }

    private companion object {
        const val GRID_COLUMNS = 8
        const val GRID_ROWS = 5
        const val MAX_BLOCKS = GRID_COLUMNS * GRID_ROWS
        const val MIN_VALID_BLOCKS = 5
        const val MAX_ACCEPTED_LUMA_ERROR = 42f
    }
}
