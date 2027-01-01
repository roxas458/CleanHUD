package dev.roxas458.cleanhud.processing

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import dev.roxas458.cleanhud.graphics.GlMaskRenderer
import dev.roxas458.cleanhud.profiles.GameProfile
import dev.roxas458.cleanhud.profiles.MaskRegion
import dev.roxas458.cleanhud.profiles.MaskStyle
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.max
import kotlin.math.min

/**
 * Offline GPU mask processing with compressed audio passthrough when supported.
 *
 * Decoder output is rendered by the SurfaceTexture/GLES mask graph. Frames
 * are processed one at a time; a single bounded audio sample buffer is used
 * to copy the source audio track without decoding or re-encoding it.
 */
class OfflineMaskProcessor(private val context: Context) {
    fun process(
        sourceUri: Uri,
        profile: GameProfile,
        onProgress: (Float) -> Unit = {},
        onAudioPreservation: (Boolean) -> Unit = {},
    ): Uri {
        val extractor = MediaExtractor()
        var sourceDescriptor: android.os.ParcelFileDescriptor? = null
        var audioExtractor: MediaExtractor? = null
        var audioDescriptor: android.os.ParcelFileDescriptor? = null
        var audioMuxerTrack = -1
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var encoderInputSurface: Surface? = null
        var renderer: GlMaskRenderer? = null
        var muxer: MediaMuxer? = null
        var outputDescriptor: android.os.ParcelFileDescriptor? = null
        var outputUri: Uri? = null
        var outputFile: File? = null
        val muxerStarted = AtomicBoolean(false)
        val abortDrain = AtomicBoolean(false)
        var completed = false
        var finalizeError: Throwable? = null
        val drainFailure = AtomicReference<Throwable?>(null)
        val drainDone = CountDownLatch(1)
        var drainThread: Thread? = null

        try {
            sourceDescriptor = context.contentResolver.openFileDescriptor(sourceUri, "r")
                ?: throw IOException("Could not open the selected video")
            extractor.setDataSource(sourceDescriptor.fileDescriptor)

            var videoTrack = -1
            var sourceFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/")) {
                    videoTrack = index
                    sourceFormat = format
                    break
                }
            }
            require(videoTrack >= 0 && sourceFormat != null) { "The selected file has no video track." }
            var sourceAudioTrack = -1
            var sourceAudioFormat: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(index)
                if (format.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("audio/")) {
                    sourceAudioTrack = index
                    sourceAudioFormat = format
                    break
                }
            }
            if (sourceAudioTrack >= 0 && sourceAudioFormat != null) {
                val descriptor = runCatching {
                    context.contentResolver.openFileDescriptor(sourceUri, "r")
                }.getOrNull()
                if (descriptor != null) {
                    val candidate = runCatching {
                        MediaExtractor().apply {
                            setDataSource(descriptor.fileDescriptor)
                            selectTrack(sourceAudioTrack)
                        }
                    }.getOrNull()
                    if (candidate != null) {
                        audioDescriptor = descriptor
                        audioExtractor = candidate
                    } else {
                        runCatching { descriptor.close() }
                    }
                }
            }
            val inputFormat = sourceFormat!!
            val inputMime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IOException("The source video codec is unknown")
            val inputWidth = inputFormat.getInteger(MediaFormat.KEY_WIDTH)
            val inputHeight = inputFormat.getInteger(MediaFormat.KEY_HEIGHT)
            require(inputWidth > 0 && inputHeight > 0) { "Invalid source video dimensions." }
            val videoOrientation = if (inputWidth >= inputHeight) {
                android.content.res.Configuration.ORIENTATION_LANDSCAPE
            } else {
                android.content.res.Configuration.ORIENTATION_PORTRAIT
            }
            val masks = profile.resolveRegions(inputWidth, inputHeight, videoOrientation)
            require(masks.isNotEmpty()) { "The selected game profile has no masks for this video layout." }

            val longEdge = max(inputWidth, inputHeight)
            val scale = min(1f, 1920f / longEdge)
            val outputWidth = even((inputWidth * scale).toInt())
            val outputHeight = even((inputHeight * scale).toInt())
            val frameRate = runCatching { inputFormat.getInteger(MediaFormat.KEY_FRAME_RATE) }
                .getOrDefault(30).coerceIn(15, 60)
            val bitRate = (outputWidth.toLong() * outputHeight.toLong() * 5L)
                .coerceIn(2_000_000L, 12_000_000L).toInt()
            val outputFormat = MediaFormat.createVideoFormat(VIDEO_MIME, outputWidth, outputHeight).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitRate)
                setInteger(MediaFormat.KEY_FRAME_RATE, frameRate)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 2)
            }

            val target = createOutput()
            muxer = target.muxer
            outputUri = target.uri
            outputDescriptor = target.descriptor
            outputFile = target.file

            if (sourceAudioFormat != null && audioExtractor != null) {
                audioMuxerTrack = runCatching {
                    muxer?.addTrack(sourceAudioFormat!!) ?: -1
                }.onFailure { error ->
                    Log.w(TAG, "Source audio format is not supported by this MP4 muxer; audio will be omitted.", error)
                }.getOrDefault(-1)
            }
            onAudioPreservation(audioMuxerTrack >= 0)

            val outputEncoder = createVideoEncoder(outputFormat)
            encoder = outputEncoder
            outputEncoder.configure(outputFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val codecInputSurface = outputEncoder.createInputSurface()
            encoderInputSurface = codecInputSurface
            outputEncoder.start()

            val gpuRenderer = GlMaskRenderer(
                outputSurface = codecInputSurface,
                inputWidth = inputWidth,
                inputHeight = inputHeight,
                outputWidth = outputWidth,
                outputHeight = outputHeight,
                masks = masks,
                enableTemporalRestoration = masks.any { it.style == MaskStyle.TEMPORAL },
            )
            renderer = gpuRenderer
            val decoderSurface = gpuRenderer.inputSurface
                ?: throw IllegalStateException("GPU decoder input surface is unavailable")
            val inputDecoder = MediaCodec.createDecoderByType(inputMime)
            decoder = inputDecoder
            inputDecoder.configure(inputFormat, decoderSurface, null, 0)
            inputDecoder.start()
            extractor.selectTrack(videoTrack)

            val activeEncoder = encoder ?: throw IllegalStateException("Video encoder was not initialized")
            val activeMuxer = muxer ?: throw IllegalStateException("Video muxer was not initialized")
            drainThread = Thread({
                val info = MediaCodec.BufferInfo()
                try {
                    var outputDone = false
                    var trackIndex = -1
                    var muxerRunning = false
                    while (!outputDone && !abortDrain.get()) {
                        val index = activeEncoder.dequeueOutputBuffer(info, CODEC_TIMEOUT_US)
                        when {
                            index == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                            index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                                check(!muxerRunning) { "Encoder output format changed more than once" }
                                trackIndex = activeMuxer.addTrack(activeEncoder.outputFormat)
                                activeMuxer.start()
                                muxerRunning = true
                                muxerStarted.set(true)
                            }
                            index >= 0 -> {
                                val buffer = activeEncoder.getOutputBuffer(index)
                                if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                                if (info.size > 0) {
                                    check(muxerRunning && buffer != null) { "Muxer is not ready for encoded samples" }
                                    buffer.position(info.offset)
                                    buffer.limit(info.offset + info.size)
                                    activeMuxer.writeSampleData(trackIndex, buffer, info)
                                }
                                outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                                activeEncoder.releaseOutputBuffer(index, false)
                            }
                        }
                    }
                } catch (error: Throwable) {
                    drainFailure.set(error)
                    Log.e(TAG, "Offline encoder drain failed", error)
                } finally {
                    drainDone.countDown()
                }
            }, "CleanHUD-OfflineMuxer").apply { start() }

            val durationUs = runCatching { inputFormat.getLong(MediaFormat.KEY_DURATION) }
                .getOrDefault(0L).coerceAtLeast(0L)
            val inputInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var processedFrames = 0L
            val activeDecoder = decoder ?: throw IllegalStateException("Video decoder was not initialized")
            val activeRenderer = renderer ?: throw IllegalStateException("GPU renderer was not initialized")

            while (!outputDone) {
                drainFailure.get()?.let { throw IOException("Encoder failed during processing", it) }

                if (!inputDone) {
                    val inputIndex = activeDecoder.dequeueInputBuffer(CODEC_TIMEOUT_US)
                    if (inputIndex >= 0) {
                        val inputBuffer = activeDecoder.getInputBuffer(inputIndex)
                            ?: throw IOException("Decoder input buffer is unavailable")
                        inputBuffer.clear()
                        val size = extractor.readSampleData(inputBuffer, 0)
                        if (size < 0) {
                            activeDecoder.queueInputBuffer(
                                inputIndex, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            val presentationTime = extractor.sampleTime.coerceAtLeast(0L)
                            activeDecoder.queueInputBuffer(
                                inputIndex,
                                0,
                                size,
                                presentationTime,
                                extractor.sampleFlags,
                            )
                            extractor.advance()
                        }
                    }
                }

                val outputIndex = activeDecoder.dequeueOutputBuffer(inputInfo, CODEC_TIMEOUT_US)
                if (outputIndex >= 0) {
                    val shouldRender = inputInfo.size > 0
                    val frameBaseline = activeRenderer.framesRendered()
                    activeDecoder.releaseOutputBuffer(outputIndex, shouldRender)
                    if (shouldRender) {
                        check(activeRenderer.awaitFrameAfter(frameBaseline, FRAME_TIMEOUT_MS)) {
                            "Timed out waiting for the GPU to process a decoded frame."
                        }
                        processedFrames++
                        if (durationUs > 0L && processedFrames % PROGRESS_INTERVAL == 0L) {
                            val progress = (inputInfo.presentationTimeUs.toFloat() / durationUs).coerceIn(0f, 0.99f)
                            onProgress(progress)
                        }
                    }
                    outputDone = inputInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                }
            }

            activeEncoder.signalEndOfInputStream()
            check(drainDone.await(ENCODER_DRAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                "Timed out while finalizing the processed MP4."
            }
            drainFailure.get()?.let { throw IOException("Could not encode the processed video", it) }
            check(muxerStarted.get()) { "The video encoder produced no output format." }
            if (audioMuxerTrack >= 0) {
                copyAudioSamples(
                    source = audioExtractor ?: throw IOException("Audio extractor is unavailable"),
                    format = sourceAudioFormat ?: throw IOException("Audio format is unavailable"),
                    muxer = activeMuxer,
                    muxerTrackIndex = audioMuxerTrack,
                )
                onAudioPreservation(true)
            }
            completed = true
            onProgress(1f)
        } catch (error: Throwable) {
            throw error
        } finally {
            if (drainThread?.isAlive == true) {
                abortDrain.set(true)
                runCatching { encoder?.signalEndOfInputStream() }
                runCatching { drainThread?.join(DRAIN_ABORT_JOIN_MS) }
            }
            runCatching { decoder?.stop() }
            runCatching { decoder?.release() }
            runCatching { renderer?.close() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { encoderInputSurface?.release() }
            if (muxer != null) {
                if (completed) {
                    try {
                        muxer?.stop()
                    } catch (error: Exception) {
                        finalizeError = error
                        completed = false
                        Log.e(TAG, "Could not finalize processed MP4", error)
                    }
                }
                runCatching { muxer?.release() }
            }
            runCatching { outputDescriptor?.close() }
            runCatching { audioExtractor?.release() }
            runCatching { audioDescriptor?.close() }
            runCatching { sourceDescriptor?.close() }
            runCatching { extractor.release() }
            if (!completed) {
                outputUri?.let { runCatching { context.contentResolver.delete(it, null, null) } }
                outputFile?.let { runCatching { it.delete() } }
            }
        }

        finalizeError?.let { throw IOException("Could not finalize the processed MP4.", it) }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val uri = outputUri ?: throw IOException("Output video URI is missing")
            val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
            context.contentResolver.update(uri, values, null, null)
            return uri
        }
        val file = outputFile ?: throw IOException("Output video file is missing")
        android.media.MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf("video/mp4"), null)
        return Uri.fromFile(file)
    }

    private fun copyAudioSamples(
        source: MediaExtractor,
        format: MediaFormat,
        muxer: MediaMuxer,
        muxerTrackIndex: Int,
    ) {
        val requestedCapacity = runCatching {
            format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
        }.getOrDefault(DEFAULT_AUDIO_BUFFER_BYTES)
        val capacity = requestedCapacity.coerceIn(MIN_AUDIO_BUFFER_BYTES, MAX_AUDIO_BUFFER_BYTES)
        val buffer = ByteBuffer.allocateDirect(capacity)
        val info = MediaCodec.BufferInfo()
        var previousPresentationTimeUs = -1L
        while (true) {
            buffer.clear()
            val sampleSize = source.readSampleData(buffer, 0)
            if (sampleSize < 0) break
            if (sampleSize > buffer.capacity()) {
                throw IOException("An audio sample exceeds the bounded audio buffer size.")
            }
            val presentationTimeUs = source.sampleTime
            if (presentationTimeUs >= 0L && presentationTimeUs >= previousPresentationTimeUs) {
                info.set(
                    0,
                    sampleSize,
                    presentationTimeUs,
                    source.sampleFlags,
                )
                buffer.position(0)
                buffer.limit(sampleSize)
                muxer.writeSampleData(muxerTrackIndex, buffer, info)
                previousPresentationTimeUs = presentationTimeUs
            }
            source.advance()
        }
    }

    private fun createVideoEncoder(format: MediaFormat): MediaCodec {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: VIDEO_MIME
        val preferHardware = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_HARDWARE_ENCODING, true)
        val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { info ->
            if (!info.isEncoder || info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) {
                false
            } else {
                runCatching {
                    info.getCapabilitiesForType(mime).colorFormats.contains(
                        MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface,
                    )
                }.getOrDefault(false)
            }
        }
        val selected = if (preferHardware && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            candidates.firstOrNull { it.isHardwareAccelerated } ?: candidates.firstOrNull()
        } else if (preferHardware) {
            candidates.firstOrNull { !looksLikeSoftwareCodec(it.name) } ?: candidates.firstOrNull()
        } else {
            candidates.firstOrNull()
        }
        return if (selected != null) {
            MediaCodec.createByCodecName(selected.name)
        } else {
            MediaCodec.createEncoderByType(mime)
        }
    }

    private fun looksLikeSoftwareCodec(name: String): Boolean {
        val value = name.lowercase(java.util.Locale.ROOT)
        return value.startsWith("omx.google.") || value.startsWith("c2.android.") || value.contains("software")
    }

    private fun createOutput(): OutputTarget {
        val filename = "CleanHUD_Cleaned_${System.currentTimeMillis()}.mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, filename)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CleanHUD")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("Could not create the processed video in MediaStore")
            val descriptor = try {
                context.contentResolver.openFileDescriptor(uri, "w")
                    ?: throw IOException("Could not open the processed video file")
            } catch (error: Exception) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw error
            }
            return try {
                OutputTarget(
                    MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4),
                    uri,
                    descriptor,
                    null,
                )
            } catch (error: Exception) {
                runCatching { descriptor.close() }
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw error
            }
        }
        val directory = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: context.filesDir
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create output folder")
        val file = File(directory, filename)
        return OutputTarget(
            MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4),
            null,
            null,
            file,
        )
    }

    private data class OutputTarget(
        val muxer: MediaMuxer,
        val uri: Uri?,
        val descriptor: android.os.ParcelFileDescriptor?,
        val file: File?,
    )

    private fun even(value: Int): Int = value.coerceAtLeast(2) and -2

    private companion object {
        const val TAG = "CleanHUDOffline"
        const val VIDEO_MIME = "video/avc"
        const val CODEC_TIMEOUT_US = 10_000L
        const val FRAME_TIMEOUT_MS = 5_000L
        const val ENCODER_DRAIN_TIMEOUT_SECONDS = 120L
        const val PROGRESS_INTERVAL = 5L
        const val DRAIN_ABORT_JOIN_MS = 1_500L
        const val PREFERENCES_NAME = "cleanhud_preferences"
        const val KEY_HARDWARE_ENCODING = "hardware_encoding"
        const val DEFAULT_AUDIO_BUFFER_BYTES = 512 * 1024
        const val MIN_AUDIO_BUFFER_BYTES = 64 * 1024
        const val MAX_AUDIO_BUFFER_BYTES = 8 * 1024 * 1024
    }
}
