package app.doomscrollers

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun SystemControls(sharing: Boolean) {
    val context = LocalContext.current
    val app = context.app
    val gestures by app.gestures.collectAsStateWithLifecycle()
    val phase by app.session.state.collectAsStateWithLifecycle()
    var mic by remember { mutableStateOf(false) }
    var alerts by remember { mutableStateOf(false) }
    var missing by remember { mutableStateOf(false) }
    LifecycleResumeEffect(Unit) {
        mic = app.hasMic()
        alerts = app.notificationControlsEnabled()
        onPauseOrDispose {}
    }
    fun open(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            missing = true
        }
    }
    val info = Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${app.packageName}".toUri())
    Text("Session · ${phase.mode.label}", style = MaterialTheme.typography.titleMedium)
    TextButton(onClick = { open(info) }) { Text(if (mic) "Microphone · Allowed" else "Microphone · Off") }
    TextButton(onClick = { open(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }) {
        Text(if (gestures == null) "Accessibility · Off" else "Accessibility · Connected")
    }
    TextButton(onClick = {
        open(Intent(AndroidSettings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(AndroidSettings.EXTRA_APP_PACKAGE, app.packageName))
    }) { Text(if (alerts) "Notifications · On" else "Notifications · Off") }
    if (missing) Text("Open Android Settings to change access.")
    Text("Screen off and battery", style = MaterialTheme.typography.titleMedium)
    Hint("Locking pauses the mic. Unlocking resumes a listening session. Muted sessions stay muted. If Android stops the service, start again from Home.")
    Hint("Listening uses battery. Stop when finished. If listening ends unexpectedly, check battery restrictions in App info.")
    TextButton(onClick = { open(info) }) { Text("App info") }
    Text("Privacy", style = MaterialTheme.typography.titleMedium)
    Hint("Accessibility checks the focused window and its size to guard gestures. Screen text and controls are never read. A keyboard, dialog or split screen can block gestures.")
    Hint("Audio stays on your device. The app saves no recordings or transcripts. " +
        if (sharing) "Jev sharing is on. Unmatched command text can go to TypeSafe."
        else "Jev sharing is off. Speech recognition works offline.")
}
