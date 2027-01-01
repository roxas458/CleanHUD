package dev.roxas458.cleanhud.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.res.Configuration
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import dev.roxas458.cleanhud.MainActivity
import dev.roxas458.cleanhud.graphics.GlMaskRenderer
import dev.roxas458.cleanhud.profiles.GameProfileStore
import dev.roxas458.cleanhud.R
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Direct capture path: MediaProjection renders into MediaCodec's input Surface.
 * Raw frames are not copied into Kotlin Bitmaps or retained in an app-owned queue.
 */
class ScreenRecordService : Service() {
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var encoder: MediaCodec? = null
    private var encoderSurface: Surface? = null
    private var maskRenderer: GlMaskRenderer? = null
    private var muxer: MediaMuxer? = null
    private var outputDescriptor: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private var outputFile: File? = null
    private var drainThread: Thread? = null

    @Volatile private var muxerStarted = false
    @Volatile private var muxerTrackIndex = -1
    @Volatile private var hasWrittenSample = false
    @Volatile private var recordingActive = false

    private val stopRequested = AtomicBoolean(false)
    private val finalized = AtomicBoolean(false)
    private var finalMessage: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            requestStop()
            return START_NOT_STICKY
        }
        if (recordingActive) return START_NOT_STICKY

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, 0) ?: 0
        val resultData = getResultData(intent)
        if (resultCode != RESULT_OK || resultData == null) {
            publishStatus(false, getString(R.string.recording_permission_missing))
            stopSelf(startId)
            return START_NOT_STICKY
        }

        try {
            promoteToForeground()
            startCapture(resultCode, resultData)
        } catch (error: Exception) {
            Log.e(TAG, "Unable to start screen recording", error)
            cleanupAfterStartFailure()
            publishStatus(false, getString(R.string.recording_start_failed, error.localizedMessage ?: error.javaClass.simpleName))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private fun getResultData(intent: Intent?): Intent? {
        if (intent == null) return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(EXTRA_RESULT_DATA)
        }
    }

    private fun promoteToForeground() {
        val manager = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply { description = getString(R.string.notification_channel_description) },
            )
        }

        val stopIntent = PendingIntent.getService(
            this,
            100,
            Intent(this, ScreenRecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val openIntent = PendingIntent.getActivity(
            this,
            101,
            Intent(this, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, NOTIFICATION_CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle(getString(R.string.notification_recording_title))
            .setContentText(getString(R.string.notification_recording_text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(android.R.drawable.ic_media_pause, getString(R.string.stop_recording), stopIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startCapture(resultCode: Int, resultData: Intent) {
        val displayMetrics = android.util.DisplayMetrics()
        @Suppress("DEPRECATION")
        (getSystemService(WINDOW_SERVICE) as WindowManager).defaultDisplay.getRealMetrics(displayMetrics)

        val prefs = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
        val maxEdge = if (prefs.getBoolean(KEY_LOW_MEMORY, true)) LOW_MEMORY_MAX_EDGE else NORMAL_MAX_EDGE
        val plan = RecordingPlan.create(
            displayWidth = displayMetrics.widthPixels,
            displayHeight = displayMetrics.heightPixels,
            maxLongEdge = maxEdge,
            frameRate = TARGET_FRAME_RATE,
        )
        val width = plan.width
        val height = plan.height

        val format = MediaFormat.createVideoFormat(VIDEO_MIME_TYPE, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, plan.bitRate)
            setInteger(MediaFormat.KEY_FRAME_RATE, plan.frameRate)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, I_FRAME_INTERVAL_SECONDS)
        }

        muxer = createOutputMuxer()
        val selectedEncoder = selectEncoder(format, prefs.getBoolean(KEY_HARDWARE_ENCODING, true))
        Log.i(TAG, "Using encoder ${selectedEncoder.name} for ${width}x${height}@${plan.frameRate}, bitrate=${plan.bitRate}")
        encoder = selectedEncoder
        selectedEncoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        encoderSurface = selectedEncoder.createInputSurface()
        selectedEncoder.start()

        // Keep the 0-mask path direct for minimum overhead. Only create EGL/GLES
        // resources when a saved game profile actually contains HUD regions.
        val liveMaskingEnabled = prefs.getBoolean(KEY_LIVE_MASKING, false)
        val profile = if (liveMaskingEnabled) GameProfileStore(this).selected() else null
        val activeMasks = profile?.resolveRegions(
            width = displayMetrics.widthPixels,
            height = displayMetrics.heightPixels,
            orientation = resources.configuration.orientation,
        ).orEmpty()
        if (activeMasks.isNotEmpty()) {
            maskRenderer = GlMaskRenderer(
                outputSurface = encoderSurface ?: throw IllegalStateException("Encoder input surface is missing"),
                inputWidth = width,
                inputHeight = height,
                outputWidth = width,
                outputHeight = height,
                masks = activeMasks,
                enableTemporalRestoration = false,
            )
        }

        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        projection = manager.getMediaProjection(resultCode, resultData)
            ?: throw IllegalStateException(getString(R.string.recording_projection_unavailable))

        projectionCallback = object : MediaProjection.Callback() {
            override fun onStop() {
                requestStop(getString(R.string.recording_system_stopped))
            }
        }
        projection?.registerCallback(projectionCallback!!, Handler(Looper.getMainLooper()))

        virtualDisplay = projection?.createVirtualDisplay(
            VIRTUAL_DISPLAY_NAME,
            width,
            height,
            displayMetrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            maskRenderer?.inputSurface ?: encoderSurface,
            null,
            null,
        ) ?: throw IllegalStateException(getString(R.string.recording_display_unavailable))

        recordingActive = true
        publishStatus(true, getString(R.string.recording_live_message))
        drainThread = Thread(::drainEncoder, "CleanHUD-EncoderDrain").apply { start() }
    }

    private fun selectEncoder(format: MediaFormat, preferHardware: Boolean): MediaCodec {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: VIDEO_MIME_TYPE
        val width = format.getInteger(MediaFormat.KEY_WIDTH)
        val height = format.getInteger(MediaFormat.KEY_HEIGHT)
        val frameRate = format.getInteger(MediaFormat.KEY_FRAME_RATE)
        val candidates = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.mapNotNull { info ->
            if (!info.isEncoder || info.supportedTypes.none { it.equals(mime, ignoreCase = true) }) {
                return@mapNotNull null
            }
            runCatching {
                val capabilities = info.getCapabilitiesForType(mime)
                if (!capabilities.colorFormats.contains(MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)) {
                    return@runCatching null
                }
                val video = capabilities.videoCapabilities ?: return@runCatching null
                if (!video.areSizeAndRateSupported(width, height, frameRate.toDouble())) return@runCatching null
                info
            }.getOrNull()
        }
        val hardware = candidates.filter { isHardwareEncoder(it) }
        val selected = if (preferHardware) hardware.firstOrNull() ?: candidates.firstOrNull() else candidates.firstOrNull()
        if (selected == null) {
            Log.w(TAG, "No encoder advertised support for ${width}x${height}@${frameRate}; using platform AVC fallback")
            return MediaCodec.createEncoderByType(mime)
        }
        if (!isHardwareEncoder(selected)) {
            Log.w(TAG, "No compatible hardware AVC encoder found; falling back to ${selected.name}")
        }
        return MediaCodec.createByCodecName(selected.name)
    }

    private fun isHardwareEncoder(info: MediaCodecInfo): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) info.isHardwareAccelerated
        else !looksLikeSoftwareCodec(info.name)

    private fun looksLikeSoftwareCodec(name: String): Boolean {
        val value = name.lowercase(Locale.ROOT)
        return value.startsWith("omx.google.") || value.startsWith("c2.android.") || value.contains("software")
    }

    private fun createOutputMuxer(): MediaMuxer {
        val name = "CleanHUD_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CleanHUD")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IOException("MediaStore could not create the output file")
            outputUri = uri
            val descriptor = contentResolver.openFileDescriptor(uri, "w")
                ?: throw IOException("Could not open the output file")
            outputDescriptor = descriptor
            return MediaMuxer(descriptor.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        }

        val directory = getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: filesDir
        if (!directory.exists() && !directory.mkdirs()) throw IOException("Could not create the recordings folder")
        val file = File(directory, name)
        outputFile = file
        return MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    }

    private fun drainEncoder() {
        val codec = encoder ?: return
        val info = MediaCodec.BufferInfo()
        var endOfStream = false
        try {
            while (!endOfStream) {
                val index = codec.dequeueOutputBuffer(info, CODEC_DEQUEUE_TIMEOUT_US)
                when {
                    index == MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                    index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val targetMuxer = muxer ?: throw IllegalStateException("Muxer is unavailable")
                        if (muxerStarted) throw IllegalStateException("Encoder output format changed more than once")
                        muxerTrackIndex = targetMuxer.addTrack(codec.outputFormat)
                        targetMuxer.start()
                        muxerStarted = true
                    }
                    index >= 0 -> {
                        val buffer = codec.getOutputBuffer(index)
                        if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                        if (info.size > 0) {
                            val targetMuxer = muxer ?: throw IllegalStateException("Muxer is unavailable")
                            if (!muxerStarted || buffer == null) throw IllegalStateException("Muxer is not ready")
                            buffer.position(info.offset)
                            buffer.limit(info.offset + info.size)
                            targetMuxer.writeSampleData(muxerTrackIndex, buffer, info)
                            hasWrittenSample = true
                        }
                        endOfStream = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                        codec.releaseOutputBuffer(index, false)
                    }
                }
            }
        } catch (error: Exception) {
            Log.e(TAG, "Encoder drain failed", error)
            Handler(Looper.getMainLooper()).post {
                requestStop(getString(R.string.recording_error, error.localizedMessage ?: error.javaClass.simpleName))
            }
        }
    }

    private fun requestStop(message: String? = null) {
        if (!stopRequested.compareAndSet(false, true)) return
        finalMessage = message
        // Keep the UI busy until MP4 finalization has completed to prevent overlapping sessions.
        publishStatus(true, message ?: getString(R.string.recording_finishing))
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { encoder?.signalEndOfInputStream() }

        Thread({
            runCatching { drainThread?.join(STOP_DRAIN_TIMEOUT_MS) }
            if (drainThread?.isAlive == true) {
                Log.w(TAG, "Encoder drain exceeded the stop timeout")
                drainThread?.interrupt()
                runCatching { drainThread?.join(DRAIN_INTERRUPT_WAIT_MS) }
            }
            finishRecording()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }, "CleanHUD-RecorderStop").start()
    }

    private fun finishRecording() {
        if (!finalized.compareAndSet(false, true)) return
        var completed = false
        try {
            runCatching { maskRenderer?.close() }
            maskRenderer = null
            runCatching { encoderSurface?.release() }
            encoderSurface = null
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            encoder = null

            if (muxerStarted && hasWrittenSample) {
                try {
                    muxer?.stop()
                    completed = true
                } catch (error: Exception) {
                    Log.e(TAG, "Could not finalize MP4 container", error)
                }
            }
            runCatching { muxer?.release() }
            muxer = null
            runCatching { outputDescriptor?.close() }
            outputDescriptor = null
            runCatching { if (projectionCallback != null) projection?.unregisterCallback(projectionCallback!!) }
            runCatching { projection?.stop() }
            projection = null
            projectionCallback = null
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null

            if (completed) {
                publishOutput()
                publishStatus(false, getString(R.string.recording_saved))
            } else {
                discardOutput()
                publishStatus(false, finalMessage ?: getString(R.string.recording_no_video))
            }
        } catch (error: Exception) {
            Log.e(TAG, "Recording finalization failed", error)
            discardOutput()
            publishStatus(false, getString(R.string.recording_error, error.localizedMessage ?: error.javaClass.simpleName))
        }
    }

    private fun publishOutput() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            outputUri?.let { uri ->
                val values = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                contentResolver.update(uri, values, null, null)
            }
        } else {
            outputFile?.let { file ->
                android.media.MediaScannerConnection.scanFile(this, arrayOf(file.absolutePath), arrayOf("video/mp4"), null)
            }
        }
    }

    private fun discardOutput() {
        outputUri?.let { runCatching { contentResolver.delete(it, null, null) } }
        outputFile?.let { runCatching { it.delete() } }
        outputUri = null
        outputFile = null
    }

    private fun cleanupAfterStartFailure() {
        stopRequested.set(true)
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { projection?.stop() }
        projection = null
        runCatching { maskRenderer?.close() }
        maskRenderer = null
        runCatching { encoderSurface?.release() }
        encoderSurface = null
        runCatching { encoder?.stop() }
        runCatching { encoder?.release() }
        encoder = null
        runCatching { muxer?.release() }
        muxer = null
        runCatching { outputDescriptor?.close() }
        outputDescriptor = null
        discardOutput()
        recordingActive = false
        finalized.set(true)
    }

    private fun publishStatus(active: Boolean, message: String) {
        recordingActive = active
        getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_RECORDING_ACTIVE, active)
            .apply()
        sendBroadcast(
            Intent(ACTION_STATUS)
                .setPackage(packageName)
                .putExtra(EXTRA_ACTIVE, active)
                .putExtra(EXTRA_MESSAGE, message),
        )
    }

    override fun onDestroy() {
        if (!finalized.get() && !stopRequested.get()) {
            runCatching { virtualDisplay?.release() }
            runCatching { projection?.stop() }
            runCatching { maskRenderer?.close() }
            runCatching { encoderSurface?.release() }
            runCatching { encoder?.stop() }
            runCatching { encoder?.release() }
            runCatching { muxer?.release() }
            runCatching { outputDescriptor?.close() }
            discardOutput()
            publishStatus(false, getString(R.string.recording_interrupted))
            finalized.set(true)
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "dev.roxas458.cleanhud.action.STOP_RECORDING"
        const val ACTION_STATUS = "dev.roxas458.cleanhud.action.RECORDING_STATUS"
        const val EXTRA_RESULT_CODE = "capture_result_code"
        const val EXTRA_RESULT_DATA = "capture_result_data"
        const val EXTRA_ACTIVE = "recording_active"
        const val EXTRA_MESSAGE = "recording_message"

        private const val TAG = "CleanHUDRecorder"
        private const val PREFERENCES_NAME = "cleanhud_preferences"
        private const val KEY_RECORDING_ACTIVE = "recording_active"
        private const val KEY_LOW_MEMORY = "low_memory_mode"
        private const val KEY_HARDWARE_ENCODING = "hardware_encoding"
        private const val KEY_LIVE_MASKING = "live_masking_enabled"
        private const val VIDEO_MIME_TYPE = "video/avc"
        private const val NOTIFICATION_CHANNEL_ID = "cleanhud_recording"
        private const val NOTIFICATION_ID = 4580
        private const val VIRTUAL_DISPLAY_NAME = "CleanHUD-Capture"
        private const val TARGET_FRAME_RATE = 30
        private const val I_FRAME_INTERVAL_SECONDS = 2
        private const val LOW_MEMORY_MAX_EDGE = 1280
        private const val NORMAL_MAX_EDGE = 1920
        private const val CODEC_DEQUEUE_TIMEOUT_US = 10000L
        private const val STOP_DRAIN_TIMEOUT_MS = 8000L
        private const val DRAIN_INTERRUPT_WAIT_MS = 500L
        private const val RESULT_OK = -1
    }
}
