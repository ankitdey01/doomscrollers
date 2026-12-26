package app.doomscrollers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
internal fun JevControls(options: JevOptions) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf<Job?>(null) }
    val busy by app.jev.editing.collectAsStateWithLifecycle()
    var status by remember { mutableStateOf<String?>(null) }

    fun change(operation: suspend () -> Unit) {
        testing?.cancel()
        if (!app.jev.editing.compareAndSet(false, true)) return
        status = null
        app.session.interrupt()
        app.scope.launch {
            try {
                operation()
                app.jev.editError.value = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                app.jev.editError.value = "Jev change failed. Retry before restarting. Previous sharing settings may return."
            } finally {
                app.jev.editing.value = false
            }
        }
    }

    Text("Jev can interpret requests the local rules miss. When enabled, it sends unmatched command text to TypeSafe. " +
        "Nearby voices can be included. Audio stays on this device. Usage may cost money on your TypeSafe account.",
        color = MaterialTheme.colorScheme.onSurfaceVariant)
    val sealed = options.sealedKey
    if (sealed == null) {
        TextButton(enabled = !busy, onClick = { adding = true }) { Text("Add personal key") }
    } else {
        SettingSwitch("Share unmatched commands", options.enabled, !busy) { enable ->
            change { app.jev.share(app.preferences, enable) }
        }
        SettingSlider("Minimum confidence", options.confidence, "%", 80..99, 1) { app.save { setConfidence(it) } }
        TextButton(enabled = !busy && testing == null, onClick = {
            testing = scope.launch {
                status = "Testing key…"
                try {
                    status = app.jev.test(sealed)
                } finally {
                    testing = null
                }
            }
        }) { Text("Test key") }
        TextButton(enabled = !busy, onClick = {
            change { app.jev.remove(app.preferences) }
        }) { Text("Remove key") }
    }
    status?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
    if (adding) KeyDialog(onDismiss = { adding = false }) { token ->
        adding = false
        change { app.jev.save(app.preferences, token) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun KeyDialog(onDismiss: () -> Unit, save: (String) -> Unit) {
    // Keep input out of saved instance state, even across process recreation.
    val field = remember { TextFieldState() }
    AlertDialog(
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        onDismissRequest = onDismiss,
        title = { Text("Add personal key") },
        text = {
            Column {
                Text("Stored with Android Keystore. Sharing stays off until you turn it on.")
                Spacer(Modifier.height(16.dp))
                OutlinedSecureTextField(
                    state = field,
                    label = { Text("TypeSafe API key") },
                    textObfuscationMode = TextObfuscationMode.Hidden,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = field.text.isNotBlank() && field.text.length <= 512,
                onClick = { save(field.text.toString()) },
            ) { Text("Save key") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
