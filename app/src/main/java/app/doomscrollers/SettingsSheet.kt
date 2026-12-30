package app.doomscrollers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.foundation.clickable
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.semantics.*
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SettingsSheet(settings: Settings, saveFailed: Boolean, close: () -> Unit) {
    val app = LocalContext.current.app
    ModalBottomSheet(
        onDismissRequest = close,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        dragHandle = null,
    ) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 20.dp)) {
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings), Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                IconButton(onClick = close) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.close))
                }
            }
            val privacyError by app.jev.editError.collectAsStateWithLifecycle()
            privacyError?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (saveFailed) Text(stringResource(R.string.save_failed))
            Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                app.session.voiceLog?.let { log ->
                    Group("Voice log", "Debug · transcripts and actions") { VoiceLogPanel(log) }
                }
                Group("Speech", if (settings.speech.small) "Small" else "Tiny") {
                    ModelControls(settings.speech)
                    SettingSlider("Voice sensitivity", (100 - settings.speech.threshold * 100).roundToInt(), "%", 20..80, 5) {
                        app.save { sensitivity(it) }
                    }
                    Hint("Higher sensitivity can pick up quieter voices and more background noise.")
                    SettingSwitch("Disable automatic gain", settings.speech.disableGain) {
                        app.save { disableGain(it) }
                    }
                    Hint("Leave off to let Android adjust mic volume. Turn on if quiet background voices get louder.")
                    Hint("Echo cancellation and noise suppression stay on when supported.")
                    val audio by app.session.audio.collectAsStateWithLifecycle()
                    audio?.let { current ->
                        val mode = if (current.communication) "Communication" else "Standard"
                        val route = if (current.speaker) "Speaker" else "System route"
                        Hint("$mode · $route · Media volume ${current.mediaVolume}")
                        Hint("Android echo cancellation ${current.echo.label}. Noise suppression ${current.noise.label}. Automatic gain ${current.gain.label}.")
                        Hint("Mic peak ${current.level} dBFS")
                        if (current.playbackSeconds > 0) {
                            Hint("During ${current.playbackSeconds} s of media playback, speech was detected ${current.speechPercent}% of the time. Mic peak ${current.playbackPeak} dBFS.")
                        }
                    }
                }
                Group("Commands", "Phrases and gestures") { CommandControls(settings.commands) }
                Group("Pet", "${settings.widthDp} dp") {
                    Hint("Choose a pet on Home. Drag the floating pet to move it.")
                    SettingSlider("Overlay width", settings.widthDp, " dp", 48..120, 8) { app.save { resize(it) } }
                    TextButton(onClick = { app.save { position(Anchor()) } }) { Text("Reset position") }
                    SettingSwitch(stringResource(R.string.reduce_motion), settings.reduceMotion) {
                        app.save { toggleReduceMotion() }
                    }
                }
                Group("Jev", if (settings.jev.enabled) "Sharing on" else "Off") { JevControls(settings.jev) }
                Group("System", "Access and privacy") { SystemControls(settings.jev.enabled) }
            }
        }
    }
}

@Composable
private fun Group(label: String, summary: String, content: @Composable () -> Unit) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    HorizontalDivider(color = androidx.compose.ui.graphics.Color(0xff343434))
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { expanded = !expanded }
        .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
        .padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleLarge)
            if (!expanded) Hint(summary)
        }
        Text(if (expanded) "−" else "+", Modifier.clearAndSetSemantics {}, style = MaterialTheme.typography.headlineSmall)
    }
    if (expanded) Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
internal fun Hint(text: String) {
    Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
}

@Composable
internal fun SettingSwitch(label: String, checked: Boolean, enabled: Boolean = true, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp))
        Switch(checked, enabled = enabled, onCheckedChange = null)
    }
}

@Composable
internal fun SettingSlider(label: String, current: Int, unit: String, range: IntRange, step: Int, save: (Int) -> Unit) {
    var drag by remember { mutableStateOf<Int?>(null) }
    val value = drag ?: current
    Column {
        Text("$label · $value$unit", Modifier.clearAndSetSemantics {})
        Slider(
            value = value.toFloat(),
            onValueChange = { drag = it.roundToInt() },
            onValueChangeFinished = {
                drag?.let(save)
                drag = null
            },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = (range.last - range.first) / step - 1,
            modifier = Modifier.semantics { contentDescription = label; stateDescription = "$value$unit" },
        )
    }
}

@Composable
internal fun ModelControls(speech: SpeechOptions) {
    val app = LocalContext.current.app
    val tiny = app.models.tiny
    val setup = tiny.state.collectAsStateWithLifecycle().value
    val models = app.models.small
    val status = models.state.collectAsStateWithLifecycle().value
    Text("On-device model", style = MaterialTheme.typography.titleMedium)
    if (setup != ModelState.Installed) TinySetup(setup, tiny::download, tiny::cancel)
    Column(Modifier.selectableGroup()) {
        for (small in listOf(false, true)) {
            if ((if (small) status else setup) != ModelState.Installed) continue
            val chosen = small == (speech.small && status == ModelState.Installed)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).selectable(chosen, role = Role.RadioButton) {
                    app.save { chooseSmall(small) }
                },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(chosen, onClick = null)
                Spacer(Modifier.width(12.dp))
                Text(if (small) "Small · Downloaded" else "Tiny · Downloaded")
            }
        }
    }
    when (status) {
        ModelState.Checking -> Text("Checking models…")
        ModelState.Canceling -> Text("Canceling download…")
        ModelState.Installed -> TextButton(onClick = models::remove) { Text("Remove Small") }
        is ModelState.Downloading -> {
            Text("Downloading Small · ${status.percent}%")
            LinearProgressIndicator(progress = { status.percent / 100f }, modifier = Modifier.fillMaxWidth())
            TextButton(onClick = models::cancel) { Text("Cancel download") }
        }
        ModelState.Absent, ModelState.Failed -> {
            if (setup != ModelState.Installed) return
            if (status == ModelState.Failed) Text("Small unavailable. Check your connection and storage. Tiny still works offline.")
            Text("Small needs a one-time download from Moonshine and more memory. Both models work offline.")
            TextButton(onClick = models::download) {
                Text(if (status == ModelState.Failed) "Retry download" else "Download Small · 142 MB")
            }
        }
    }
}
