package dev.roxas458.cleanhud

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.roxas458.cleanhud.capture.ScreenRecordService

class MainActivity : androidx.activity.ComponentActivity() {
    private val isRecording = mutableStateOf(false)
    private val statusMessage = mutableStateOf("")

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
        setContent {
            CleanHudTheme {
                CleanHudHome(
                    isRecording = isRecording.value,
                    statusMessage = statusMessage.value,
                    preferences = getSharedPreferences(PREFERENCES_NAME, MODE_PRIVATE),
                    onStartRecording = ::requestRecordingPermission,
                    onStopRecording = ::stopRecording,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val filter = IntentFilter(ScreenRecordService.ACTION_STATUS)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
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

    private companion object {
        const val PREFERENCES_NAME = "cleanhud_preferences"
        const val KEY_RECORDING_ACTIVE = "recording_active"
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
private fun CleanHudHome(
    isRecording: Boolean,
    statusMessage: String,
    preferences: android.content.SharedPreferences,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
) {
    val lowMemory = remember { mutableStateOf(preferences.getBoolean("low_memory_mode", true)) }
    val hardwareEncoding = remember { mutableStateOf(preferences.getBoolean("hardware_encoding", true)) }
    val postProcessing = remember { mutableStateOf(preferences.getBoolean("post_processing", true)) }
    val aiRestoration = remember { mutableStateOf(preferences.getBoolean("ai_restoration", false)) }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.app_name), fontSize = 32.sp, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.app_tagline), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        if (isRecording) stringResource(R.string.recording_live) else stringResource(R.string.ready_badge),
                        color = if (isRecording) Color(0xFFFF8B8B) else MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(stringResource(R.string.hero_title), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(stringResource(R.string.hero_description), color = MaterialTheme.colorScheme.onSurfaceVariant)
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

            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(stringResource(R.string.performance_title), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                PreferenceCard(stringResource(R.string.low_memory_title), stringResource(R.string.low_memory_description), lowMemory.value) {
                    lowMemory.value = it
                    preferences.edit().putBoolean("low_memory_mode", it).apply()
                }
                PreferenceCard(stringResource(R.string.hardware_encoding_title), stringResource(R.string.hardware_encoding_description), hardwareEncoding.value) {
                    hardwareEncoding.value = it
                    preferences.edit().putBoolean("hardware_encoding", it).apply()
                }
                PreferenceCard(stringResource(R.string.post_processing_title), stringResource(R.string.post_processing_description), postProcessing.value) {
                    postProcessing.value = it
                    preferences.edit().putBoolean("post_processing", it).apply()
                }
                PreferenceCard(stringResource(R.string.ai_title), stringResource(R.string.ai_description), aiRestoration.value) {
                    aiRestoration.value = it
                    preferences.edit().putBoolean("ai_restoration", it).apply()
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.current_stage_title), fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.current_stage_description), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
            }
            Text(stringResource(R.string.privacy_note), color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun PreferenceCard(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
    }
}
