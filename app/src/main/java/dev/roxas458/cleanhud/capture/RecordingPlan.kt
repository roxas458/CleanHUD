package dev.roxas458.cleanhud.capture

import kotlin.math.min

/**
 * Conservative, surface-encoder capture plan.
 *
 * The default profile caps the long edge at 1280 pixels and targets 30 FPS.
 * Bitrate is scaled with pixel count and frame rate to avoid needlessly large
 * files, while encoder work is primarily controlled by resolution and FPS.
 */
data class RecordingPlan(
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val bitRate: Int,
) {
    companion object {
        const val DEFAULT_MAX_LONG_EDGE = 1280
        const val DEFAULT_FRAME_RATE = 30
        private const val BITS_PER_PIXEL_PER_FRAME = 0.12f
        private const val MIN_BIT_RATE = 1_000_000L
        private const val MAX_BIT_RATE = 10_000_000L

        fun create(
            displayWidth: Int,
            displayHeight: Int,
            maxLongEdge: Int = DEFAULT_MAX_LONG_EDGE,
            frameRate: Int = DEFAULT_FRAME_RATE,
        ): RecordingPlan {
            require(displayWidth > 0 && displayHeight > 0) { "Display dimensions must be positive." }
            require(maxLongEdge >= 2) { "Maximum output edge must be at least two pixels." }
            require(frameRate in 15..60) { "Frame rate must be between 15 and 60 FPS." }

            val sourceLongEdge = maxOf(displayWidth, displayHeight)
            val scale = min(1f, maxLongEdge.toFloat() / sourceLongEdge.toFloat())
            val width = evenDimension((displayWidth * scale).toInt())
            val height = evenDimension((displayHeight * scale).toInt())
            val pixelsPerSecond = width.toLong() * height.toLong() * frameRate
            val bitRate = (pixelsPerSecond * BITS_PER_PIXEL_PER_FRAME)
                .toLong()
                .coerceIn(MIN_BIT_RATE, MAX_BIT_RATE)
                .toInt()

            return RecordingPlan(width, height, frameRate, bitRate)
        }

        private fun evenDimension(value: Int): Int = value.coerceAtLeast(2) and -2
    }
}
