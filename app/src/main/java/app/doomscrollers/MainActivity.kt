package app.doomscrollers

import android.Manifest.permission.POST_NOTIFICATIONS
import android.Manifest.permission.RECORD_AUDIO
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import kotlinx.coroutines.launch

private val colors = darkColorScheme(
    background = Color.Black,
    onBackground = Color.White,
    surface = Color.Black,
    onSurface = Color.White,
    onSurfaceVariant = Color(0xffbcbcbc),
    primary = Color.White,
    onPrimary = Color.Black,
    surfaceContainerLow = Color(0xff101010),
    surfaceContainerHigh = Color(0xff191919),
)

class MainActivity : ComponentActivity() {
    private var showSettings by mutableStateOf(false)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == SHOW_SETTINGS) showSettings = true
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showSettings = savedInstanceState?.getBoolean(SHOW_SETTINGS) ?: (intent.action == SHOW_SETTINGS)
        setContent {
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize()) { Content() }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(SHOW_SETTINGS, showSettings)
        super.onSaveInstanceState(outState)
    }

    @Composable
    private fun Content() {
        val result = app.preferences.settings.collectAsStateWithLifecycle().value ?: return
        val settings = result.getOrElse {
            Box(contentAlignment = Alignment.Center) {
                TextButton(onClick = app.preferences::retryRead) {
                    Text(stringResource(R.string.read_failed))
                }
            }
            return
        }
        var alerts by remember { mutableStateOf(notificationControlsEnabled()) }
        androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
            alerts = notificationControlsEnabled()
            onPauseOrDispose {}
        }
        val privacyError by app.jev.editError.collectAsStateWithLifecycle()
        val failed by app.saveFailed.collectAsStateWithLifecycle()
        var setup by rememberSaveable { mutableStateOf(false) }
        var manualSetup by rememberSaveable { mutableStateOf(false) }
        val service by app.gestures.collectAsStateWithLifecycle()
        val mode = app.session.state.collectAsStateWithLifecycle().value.mode
        val error by app.session.error.collectAsStateWithLifecycle()
        var disclosure by rememberSaveable { mutableStateOf(false) }
        var denied by rememberSaveable { mutableStateOf(false) }
        val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            if (hasMic()) lifecycleScope.launch { lifecycle.withResumed { startListening() } }
            else denied = true
        }

        Home(
            settings = settings,
            active = mode != Mode.STOPPED,
            status = when {
                privacyError != null -> privacyError
                failed -> stringResource(R.string.save_failed)
                mode != Mode.STOPPED && !alerts ->
                    "${mode.label} · Notification controls are off"
                mode != Mode.STOPPED -> mode.label
                error != null -> error
                manualSetup && service == null -> "Open Android Settings → Accessibility → Doomscrollers."
                else -> null
            },
            select = { app.save { selectPet(it) } },
            swipe = { app.save { stepPet(it) } },
            openSettings = { showSettings = true },
            sessionAction = {
                when {
                    mode != Mode.STOPPED -> app.session.stop()
                    service == null -> setup = true
                    !settings.disclosed || !hasMic() -> disclosure = true
                    else -> startListening()
                }
            },
        )
        if (showSettings) SettingsSheet(settings, failed) { showSettings = false }
        if (disclosure || denied) {
            fun dismiss() { disclosure = false; denied = false }
            AlertDialog(
                onDismissRequest = ::dismiss,
                title = { Text(if (denied) "Microphone access needed" else "Listen for commands") },
                text = {
                    Text(if (denied) "Allow Microphone under App info → Permissions, then start again."
                    else "Your microphone stays on while you use other apps. Speech is processed on this device by default. " +
                        (if (BuildConfig.DEBUG) "Debug builds keep transcripts in memory in Settings → Voice log until cleared or the next session."
                        else "Audio and transcripts aren’t saved.") +
                        "\n\nTap the pet to mute. Locking pauses listening. Allow notifications for Mute and Stop controls.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        if (denied) {
                            startActivity(Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
                        } else {
                            app.save { acknowledgeListening() }
                            val missing = buildList {
                                if (!hasMic()) add(RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(POST_NOTIFICATIONS) !=
                                    android.content.pm.PackageManager.PERMISSION_GRANTED) add(POST_NOTIFICATIONS)
                            }
                            if (missing.isEmpty()) startListening() else request.launch(missing.toTypedArray())
                        }
                        dismiss()
                    }) { Text(if (denied) "App info" else "Continue") }
                },
                dismissButton = { TextButton(onClick = ::dismiss) { Text(stringResource(R.string.cancel)) } },
            )
        }
        if (setup) {
            AlertDialog(
                onDismissRequest = { setup = false },
                title = { Text(stringResource(R.string.access_title)) },
                text = { Text(stringResource(R.string.access_explanation)) },
                confirmButton = {
                    TextButton(onClick = {
                        setup = false
                        try {
                            startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        } catch (_: ActivityNotFoundException) {
                            manualSetup = true
                        }
                    }) { Text(stringResource(R.string.access_open)) }
                },
                dismissButton = {
                    TextButton(onClick = { setup = false }) { Text(stringResource(R.string.cancel)) }
                },
            )
        }
    }
}

internal const val SHOW_SETTINGS = "app.doomscrollers.SHOW_SETTINGS"
