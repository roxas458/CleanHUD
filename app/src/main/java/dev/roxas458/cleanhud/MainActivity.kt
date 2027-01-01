package dev.roxas458.cleanhud

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.widget.VideoView
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roxas458.cleanhud.capture.ScreenRecordService
import dev.roxas458.cleanhud.processing.OfflineMaskProcessor
import dev.roxas458.cleanhud.profiles.GameProfile
import dev.roxas458.cleanhud.profiles.GameProfileStore
import dev.roxas458.cleanhud.profiles.MaskRegion
import dev.roxas458.cleanhud.profiles.MaskStyle
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min

class MainActivity : androidx.activity.ComponentActivity() {
    private val isRecording = mutableStateOf(false)
    private val statusMessage = mutableStateOf("")
    private val isProcessing = mutableStateOf(false)
    private val processingProgress = mutableStateOf(0f)
    private val processedVideoUri = mutableStateOf<Uri?>(null)
    private val audioPreservationMessage = mutableStateOf("")
    private val sourceVideoUri = mutableStateOf<Uri?>(null)
    private val profilePreviewUri = mutableStateOf("")
    private val profilePreviewBitmap = mutableStateOf<ImageBitmap?>(null)
    private val previewLoadToken = AtomicInteger(0)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val processingExecutor = Executors.newSingleThreadExecutor()
    private val previewExecutor = Executors.newSingleThreadExecutor()

    private val capturePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val permissionData = result.data
        if (result.resultCode == Activity.RESULT_OK && permissionData != null) {
            val serviceIntent = Intent(this, ScreenRecordService::class.java).apply {
                putExtra(ScreenRecordService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenRecordService.EXTRA_RESULT_DATA, permissionData)
            }
            try {
                startForegroundService(serviceIntent)
                isRecording.value = true
                statusMessage.value = getString(R.string.recording_starting)
            } catch (error: Exception) {
                isRecording.value = false
                statusMessage.value = getString(R.string.recording_start_failed, error.localizedMessage ?: error.javaClass.simpleName)
            }
        } else {
            isRecording.value = false
            statusMessage.value = getString(R.string.permission_cancelled)
        }
    }

    private val openVideoLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) startOfflineProcessing(uri)
    }

    private val openPreviewLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            loadProfilePreview(uri.toString())
        }
    }

    private val recorderStatusReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ScreenRecordService.ACTION_STATUS) return
            isRecording.value = intent.getBooleanExtra(ScreenRecordService.EXTRA_ACTIVE, false)
            statusMessage.value = intent.getStringExtra(ScreenRecordService.EXTRA_MESSAGE).orEmpty()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        isRecording.value = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
            .getBoolean(KEY_RECORDING_ACTIVE, false)
        profilePreviewUri.value = GameProfileStore(this).selected()?.previewImageUri.orEmpty()
        if (profilePreviewUri.value.isNotBlank()) loadProfilePreview(profilePreviewUri.value)
        setContent {
            CleanHudTheme {
                CleanHudApp(
                    isRecording = isRecording.value,
                    statusMessage = statusMessage.value,
                    isProcessing = isProcessing.value,
                    processingProgress = processingProgress.value,
                    processedVideoUri = processedVideoUri.value,
                    audioPreservationMessage = audioPreservationMessage.value,
                    sourceVideoUri = sourceVideoUri.value,
                    profilePreviewUri = profilePreviewUri.value,
                    profilePreviewImage = profilePreviewBitmap.value,
                    onStartRecording = ::requestRecordingPermission,
                    onStopRecording = ::stopRecording,
                    onSelectVideo = { openVideoLauncher.launch(arrayOf("video/*")) },
                    onChoosePreview = { openPreviewLauncher.launch(arrayOf("image/*")) },
                    onLoadPreview = ::loadProfilePreview,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(ScreenRecordService.ACTION_STATUS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(recorderStatusReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(recorderStatusReceiver, filter)
        }
    }

    override fun onStop() {
        runCatching { unregisterReceiver(recorderStatusReceiver) }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        isRecording.value = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE)
            .getBoolean(KEY_RECORDING_ACTIVE, false)
    }

    override fun onDestroy() {
        processingExecutor.shutdownNow()
        previewExecutor.shutdownNow()
        super.onDestroy()
    }

    private fun loadProfilePreview(uriString: String) {
        profilePreviewUri.value = uriString
        val requestId = previewLoadToken.incrementAndGet()
        if (uriString.isBlank()) {
            profilePreviewBitmap.value = null
            return
        }
        profilePreviewBitmap.value = null
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return
        previewExecutor.execute {
            val bitmap = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported screenshot image" }
                var sampleSize = 1
                val largestEdge = maxOf(bounds.outWidth, bounds.outHeight)
                while (largestEdge / sampleSize > MAX_PREVIEW_EDGE) sampleSize *= 2
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                }
            }.getOrNull()
            mainHandler.post {
                if (requestId == previewLoadToken.get()) {
                    profilePreviewBitmap.value = bitmap?.asImageBitmap()
                    if (bitmap == null) {
                        statusMessage.value = getString(R.string.preview_load_failed)
                    }
                }
            }
        }
    }

    private fun requestRecordingPermission() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        capturePermissionLauncher.launch(manager.createScreenCaptureIntent())
    }

    private fun stopRecording() {
        startService(
            Intent(this, ScreenRecordService::class.java)
                .setAction(ScreenRecordService.ACTION_STOP),
        )
    }

    private fun startOfflineProcessing(sourceUri: Uri) {
        if (isProcessing.value) return
        val selectedProfile = GameProfileStore(this).selected()
        if (selectedProfile == null ||
            (selectedProfile.regions.isEmpty() && selectedProfile.variants.none { it.regions.isNotEmpty() })
        ) {
            statusMessage.value = getString(R.string.process_no_masks)
            return
        }

        runCatching {
            contentResolver.takePersistableUriPermission(sourceUri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        isProcessing.value = true
        processingProgress.value = 0f
        processedVideoUri.value = null
        audioPreservationMessage.value = ""
        sourceVideoUri.value = sourceUri
        statusMessage.value = getString(R.string.process_starting)

        processingExecutor.execute {
            try {
                val result = OfflineMaskProcessor(applicationContext).process(
                    sourceUri = sourceUri,
                    profile = selectedProfile,
                    onProgress = { progress ->
                        mainHandler.post { processingProgress.value = progress }
                    },
                    onAudioPreservation = { preserved ->
                        mainHandler.post {
                            audioPreservationMessage.value = getString(
                                if (preserved) R.string.process_audio_preserved else R.string.process_audio_unavailable,
                            )
                        }
                    },
                )
                mainHandler.post {
                    processedVideoUri.value = result
                    isProcessing.value = false
                    statusMessage.value = getString(R.string.process_saved)
                }
            } catch (error: Exception) {
                mainHandler.post {
                    isProcessing.value = false
                    statusMessage.value = getString(
                        R.string.process_failed,
                        error.localizedMessage ?: error.javaClass.simpleName,
                    )
                }
            }
        }
    }

    private companion object {
        const val PREFERENCES_NAME = "cleanhud_preferences"
        const val KEY_RECORDING_ACTIVE = "recording_active"
        const val MAX_PREVIEW_EDGE = 960
    }
}

@Composable
private fun CleanHudTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color(0xFF8BE0C2),
            onPrimary = Color(0xFF08251D),
            secondary = Color(0xFF9BBCEB),
            background = Color(0xFF080D12),
            surface = Color(0xFF111923),
            surfaceVariant = Color(0xFF1B2733),
            onSurface = Color(0xFFEAF1F7),
            onSurfaceVariant = Color(0xFFAFBAC7),
        ),
        content = content,
    )
}

@Composable
private fun CleanHudApp(
    isRecording: Boolean,
    statusMessage: String,
    isProcessing: Boolean,
    processingProgress: Float,
    processedVideoUri: Uri?,
    audioPreservationMessage: String,
    sourceVideoUri: Uri?,
    profilePreviewUri: String,
    profilePreviewImage: ImageBitmap?,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onSelectVideo: () -> Unit,
    onChoosePreview: () -> Unit,
    onLoadPreview: (String) -> Unit,
) {
    var page by remember { mutableStateOf(0) }
    val context = LocalContext.current
    val store = remember { GameProfileStore(context) }
    val initialProfiles = remember {
        val saved = store.all()
        if (saved.isNotEmpty()) saved else {
            val default = GameProfile(name = context.getString(R.string.default_profile))
            store.save(default)
            listOf(default)
        }
    }
    var profiles by remember { mutableStateOf(initialProfiles) }
    var selectedId by remember { mutableStateOf(store.selected()?.id ?: initialProfiles.first().id) }
    val activeProfile = profiles.firstOrNull { it.id == selectedId } ?: profiles.first()
    var profileName by remember { mutableStateOf(activeProfile.name) }
    var packageName by remember { mutableStateOf(activeProfile.packageName) }
    val initialMetrics = context.resources.displayMetrics
    val initialOrientation = context.resources.configuration.orientation
    var regions by remember {
        mutableStateOf(
            activeProfile.resolveRegions(
                initialMetrics.widthPixels,
                initialMetrics.heightPixels,
                initialOrientation,
            ),
        )
    }
    var selectedStyle by remember { mutableStateOf(MaskStyle.BLUR) }

    fun selectProfile(profile: GameProfile) {
        store.select(profile.id)
        selectedId = profile.id
        profileName = profile.name
        packageName = profile.packageName
        val metrics = context.resources.displayMetrics
        regions = profile.resolveRegions(
            metrics.widthPixels,
            metrics.heightPixels,
            context.resources.configuration.orientation,
        )
        onLoadPreview(profile.previewImageUri)
    }

    fun saveProfile() {
        val safeName = profileName.trim().ifBlank { context.getString(R.string.unnamed_profile) }
        val safePackage = packageName.trim()
        val metrics = context.resources.displayMetrics
        val profile = GameProfile(
            id = selectedId,
            name = safeName,
            packageName = safePackage,
            regions = regions.map { it.normalized() }.filter { it.isUsable }.take(8),
            previewImageUri = profilePreviewUri,
            variants = activeProfile.variants,
        ).withCurrentLayout(
            width = metrics.widthPixels,
            height = metrics.heightPixels,
            orientation = context.resources.configuration.orientation,
        )
        store.save(profile)
        profiles = store.all()
        selectProfile(profile)
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(stringResource(R.string.app_name), fontSize = 31.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.app_tagline), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            ) {
                NavigationChip(stringResource(R.string.tab_capture), page == 0, Modifier.weight(1f)) { page = 0 }
                NavigationChip(stringResource(R.string.tab_profiles), page == 1, Modifier.weight(1f)) { page = 1 }
                NavigationChip(stringResource(R.string.tab_process), page == 2, Modifier.weight(1f)) { page = 2 }
            }

            when (page) {
                0 -> CapturePage(
                    isRecording = isRecording,
                    statusMessage = statusMessage,
                    selectedProfile = activeProfile,
                    onStartRecording = { saveProfile(); onStartRecording() },
                    onStopRecording = onStopRecording,
                    preferences = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
                )
                1 -> ProfilesPage(
                    profiles = profiles,
                    selectedId = selectedId,
                    profileName = profileName,
                    packageName = packageName,
                    regions = regions,
                    selectedStyle = selectedStyle,
                    previewImage = profilePreviewImage,
                    onChoosePreview = onChoosePreview,
                    onSelect = ::selectProfile,
                    onNameChange = { profileName = it },
                    onPackageChange = { packageName = it },
                    onStyleChange = { selectedStyle = it },
                    onAddRegion = { region ->
                        if (regions.size < 8) regions = regions + region
                    },
                    onRemoveRegion = { index -> regions = regions.toMutableList().also { it.removeAt(index) } },
                    onSave = ::saveProfile,
                    onNew = {
                        val profile = GameProfile(name = context.getString(R.string.new_profile))
                        profiles = profiles + profile
                        selectedId = profile.id
                        profileName = profile.name
                        packageName = ""
                        regions = emptyList()
                        onLoadPreview("")
                    },
                    onDelete = {
                        if (profiles.size > 1) {
                            store.delete(selectedId)
                            profiles = store.all()
                            selectProfile(profiles.first())
                        }
                    },
                )
                else -> ProcessPage(
                    regions = regions.size,
                    isProcessing = isProcessing,
                    progress = processingProgress,
                    outputUri = processedVideoUri,
                    statusMessage = statusMessage,
                    audioStatus = audioPreservationMessage,
                    sourceUri = sourceVideoUri,
                    onSelectVideo = onSelectVideo,
                )
            }

            Text(
                stringResource(R.string.privacy_note),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun NavigationChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = FontWeight.SemiBold) },
        modifier = modifier,
    )
}

@Composable
private fun CapturePage(
    isRecording: Boolean,
    statusMessage: String,
    selectedProfile: GameProfile,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    preferences: android.content.SharedPreferences,
) {
    var lowMemory by remember { mutableStateOf(preferences.getBoolean("low_memory_mode", true)) }
    var hardwareEncoding by remember { mutableStateOf(preferences.getBoolean("hardware_encoding", true)) }
    var liveMasking by remember { mutableStateOf(preferences.getBoolean("live_masking_enabled", false)) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        ) {
            Column(Modifier.padding(19.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    if (isRecording) stringResource(R.string.recording_live) else stringResource(R.string.ready_badge),
                    color = if (isRecording) Color(0xFFFF8B8B) else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                )
                Text(stringResource(R.string.hero_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.hero_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(
                    stringResource(R.string.active_game_profile, selectedProfile.name, selectedProfile.regions.size),
                    color = MaterialTheme.colorScheme.secondary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    onClick = if (isRecording) onStopRecording else onStartRecording,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isRecording) Color(0xFF8B4148) else MaterialTheme.colorScheme.primary,
                        contentColor = if (isRecording) Color.White else MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Text(
                        if (isRecording) stringResource(R.string.stop_recording) else stringResource(R.string.start_recording),
                        fontWeight = FontWeight.Bold,
                    )
                }
                if (statusMessage.isNotBlank()) {
                    Text(statusMessage, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        Text(stringResource(R.string.performance_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        PreferenceCard(stringResource(R.string.low_memory_title), stringResource(R.string.low_memory_description), lowMemory) {
            lowMemory = it
            preferences.edit().putBoolean("low_memory_mode", it).apply()
        }
        PreferenceCard(stringResource(R.string.hardware_encoding_title), stringResource(R.string.hardware_encoding_description), hardwareEncoding) {
            hardwareEncoding = it
            preferences.edit().putBoolean("hardware_encoding", it).apply()
        }
        PreferenceCard(stringResource(R.string.live_masking_title), stringResource(R.string.live_masking_description), liveMasking) {
            liveMasking = it
            preferences.edit().putBoolean("live_masking_enabled", it).apply()
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.gpu_mask_status), fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.gpu_mask_status_description), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun PreferenceCard(title: String, description: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 15.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}

@Composable
private fun ProfilesPage(
    profiles: List<GameProfile>,
    selectedId: String,
    profileName: String,
    packageName: String,
    regions: List<MaskRegion>,
    selectedStyle: MaskStyle,
    previewImage: ImageBitmap?,
    onChoosePreview: () -> Unit,
    onSelect: (GameProfile) -> Unit,
    onNameChange: (String) -> Unit,
    onPackageChange: (String) -> Unit,
    onStyleChange: (MaskStyle) -> Unit,
    onAddRegion: (MaskRegion) -> Unit,
    onRemoveRegion: (Int) -> Unit,
    onSave: () -> Unit,
    onNew: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.profiles_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
            profiles.forEach { profile ->
                FilterChip(
                    selected = selectedId == profile.id,
                    onClick = { onSelect(profile) },
                    label = { Text(profile.name, maxLines = 1) },
                )
            }
        }

        OutlinedTextField(
            value = profileName,
            onValueChange = onNameChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.profile_name)) },
            singleLine = true,
        )
        OutlinedTextField(
            value = packageName,
            onValueChange = onPackageChange,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.profile_package)) },
            placeholder = { Text("com.example.game") },
            singleLine = true,
        )

        Text(stringResource(R.string.mask_editor_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.mask_editor_instructions), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(if (previewImage == null) R.string.mask_preview_missing else R.string.mask_preview_loaded),
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
            Button(onClick = onChoosePreview) {
                Text(stringResource(R.string.mask_import_screenshot))
            }
        }
        val isPortrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
        val previewAspect = previewImage?.let { it.width.toFloat() / it.height.coerceAtLeast(1) }
            ?: if (isPortrait) 9f / 16f else 16f / 9f
        MaskEditorCanvas(
            regions = regions,
            style = selectedStyle,
            aspectRatio = previewAspect,
            previewImage = previewImage,
            onRegionAdded = onAddRegion,
        )

        Text(stringResource(R.string.mask_style_title), fontWeight = FontWeight.SemiBold)
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(selected = selectedStyle == MaskStyle.BLUR, onClick = { onStyleChange(MaskStyle.BLUR) }, label = { Text(stringResource(R.string.mask_style_blur)) })
                FilterChip(selected = selectedStyle == MaskStyle.SOLID, onClick = { onStyleChange(MaskStyle.SOLID) }, label = { Text(stringResource(R.string.mask_style_solid)) })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                FilterChip(selected = selectedStyle == MaskStyle.EDGE_RESTORE, onClick = { onStyleChange(MaskStyle.EDGE_RESTORE) }, label = { Text(stringResource(R.string.mask_style_restore)) })
                FilterChip(selected = selectedStyle == MaskStyle.TEMPORAL, onClick = { onStyleChange(MaskStyle.TEMPORAL) }, label = { Text(stringResource(R.string.mask_style_temporal)) })
            }
        }
        Text(
            stringResource(R.string.mask_temporal_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            stringResource(R.string.profile_layout_note),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            style = MaterialTheme.typography.bodySmall,
        )

        Text(stringResource(R.string.mask_regions_count, regions.size), fontWeight = FontWeight.SemiBold)
        regions.forEachIndexed { index, region ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(
                        R.string.mask_region_description,
                        index + 1,
                        (region.left * 100).toInt(),
                        (region.top * 100).toInt(),
                        (region.right * 100).toInt(),
                        (region.bottom * 100).toInt(),
                    ),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                )
                TextButton(onClick = { onRemoveRegion(index) }) { Text(stringResource(R.string.remove)) }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            Button(onClick = onSave, modifier = Modifier.weight(1f)) { Text(stringResource(R.string.save_profile)) }
            TextButton(onClick = onNew) { Text(stringResource(R.string.new_profile)) }
            TextButton(onClick = onDelete) { Text(stringResource(R.string.delete_profile)) }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Text(
                stringResource(R.string.mask_limit_note),
                modifier = Modifier.padding(14.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun MaskEditorCanvas(
    regions: List<MaskRegion>,
    style: MaskStyle,
    aspectRatio: Float,
    previewImage: ImageBitmap?,
    onRegionAdded: (MaskRegion) -> Unit,
) {
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragCurrent by remember { mutableStateOf<Offset?>(null) }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(aspectRatio)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF17232D))
            .pointerInput(regions, style) {
                detectDragGestures(
                    onDragStart = {
                        dragStart = it
                        dragCurrent = it
                    },
                    onDrag = { change, _ ->
                        dragCurrent = change.position
                        change.consume()
                    },
                    onDragEnd = {
                        val start = dragStart
                        val end = dragCurrent
                        if (start != null && end != null && size.width > 0 && size.height > 0) {
                            onRegionAdded(
                                MaskRegion(
                                    (start.x / size.width).coerceIn(0f, 1f),
                                    (start.y / size.height).coerceIn(0f, 1f),
                                    (end.x / size.width).coerceIn(0f, 1f),
                                    (end.y / size.height).coerceIn(0f, 1f),
                                    style,
                                ).normalized(),
                            )
                        }
                        dragStart = null
                        dragCurrent = null
                    },
                    onDragCancel = {
                        dragStart = null
                        dragCurrent = null
                    },
                )
            },
    ) {
        drawRect(Color(0xFF17232D))
        if (previewImage != null) {
            drawImage(
                image = previewImage,
                dstSize = IntSize(size.width.toInt().coerceAtLeast(1), size.height.toInt().coerceAtLeast(1)),
            )
        }
        val gridColor = Color(0x665A7180)
        for (x in 1..3) {
            val px = size.width * x / 4f
            drawLine(gridColor, Offset(px, 0f), Offset(px, size.height), 1.dp.toPx())
        }
        for (y in 1..3) {
            val py = size.height * y / 4f
            drawLine(gridColor, Offset(0f, py), Offset(size.width, py), 1.dp.toPx())
        }

        regions.forEachIndexed { index, region ->
            val left = region.left * size.width
            val top = region.top * size.height
            val width = (region.right - region.left) * size.width
            val height = (region.bottom - region.top) * size.height
            drawRect(
                color = Color(0x558BE0C2),
                topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(width, height),
            )
            drawRect(
                color = Color(0xFF8BE0C2),
                topLeft = Offset(left, top),
                size = androidx.compose.ui.geometry.Size(width, height),
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        val start = dragStart
        val end = dragCurrent
        if (start != null && end != null) {
            drawRect(
                color = Color(0xFFB7F1DE),
                topLeft = Offset(min(start.x, end.x), min(start.y, end.y)),
                size = androidx.compose.ui.geometry.Size(kotlin.math.abs(end.x - start.x), kotlin.math.abs(end.y - start.y)),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
private fun ProcessPage(
    regions: Int,
    isProcessing: Boolean,
    progress: Float,
    outputUri: Uri?,
    statusMessage: String,
    audioStatus: String,
    sourceUri: Uri?,
    onSelectVideo: () -> Unit,
) {
    var showOriginal by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val previewView = remember { VideoView(context) }
    DisposableEffect(previewView) {
        onDispose { previewView.stopPlayback() }
    }
    val previewUri = if (showOriginal) sourceUri else outputUri

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.process_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(Modifier.padding(17.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.process_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.process_active_regions, regions), color = MaterialTheme.colorScheme.secondary)
                Button(
                    onClick = onSelectVideo,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isProcessing && regions > 0,
                ) {
                    Text(stringResource(R.string.process_choose_video))
                }
                if (isProcessing) {
                    LinearProgressIndicator(progress = { progress.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                    Text(stringResource(R.string.process_progress, (progress * 100).toInt()))
                }
                if (statusMessage.isNotBlank()) Text(statusMessage, style = MaterialTheme.typography.bodySmall)
                if (audioStatus.isNotBlank()) {
                    Text(audioStatus, color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodySmall)
                }
                if (outputUri != null) {
                    Text(stringResource(R.string.process_output_available), color = MaterialTheme.colorScheme.primary)
                    if (sourceUri != null) {
                        Text(stringResource(R.string.process_compare_title), fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !showOriginal,
                                onClick = { showOriginal = false },
                                label = { Text(stringResource(R.string.process_compare_cleaned)) },
                            )
                            FilterChip(
                                selected = showOriginal,
                                onClick = { showOriginal = true },
                                label = { Text(stringResource(R.string.process_compare_original)) },
                            )
                        }
                        Text(
                            stringResource(R.string.process_compare_note),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (previewUri != null) {
                            AndroidView(
                                factory = { previewView },
                                modifier = Modifier.fillMaxWidth().height(220.dp),
                                update = { view ->
                                    view.setOnClickListener {
                                        if (view.isPlaying) view.pause() else view.start()
                                    }
                                    val uriKey = previewUri.toString()
                                    if (view.tag as? String != uriKey) {
                                        view.stopPlayback()
                                        view.tag = uriKey
                                        view.setOnPreparedListener { player ->
                                            player.isLooping = true
                                            view.start()
                                        }
                                        view.setVideoURI(previewUri)
                                    }
                                },
                            )
                        }
                    }
                }
            }
        }
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Text(
                stringResource(R.string.process_limits),
                modifier = Modifier.padding(15.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

private const val PREFERENCES_NAME = "cleanhud_preferences"
