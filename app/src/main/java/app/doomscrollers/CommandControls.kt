package app.doomscrollers

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp

@Composable
internal fun CommandControls(options: CommandOptions) {
    val app = LocalContext.current.app
    SettingSwitch("Require “Buddy” first", options.wake) { app.save { wake(it) } }
    Hint("Speaker audio can trigger actions. With protection on, say “Buddy next” without pausing.")
    Hint("Say one phrase at a time. Swipes follow your finger’s direction. Play, pause and resume all send one tap. Playback depends on the app.")
    Hint("Say speed to hold the right edge. Say speed again to release it. The hold also ends at the time limit.")
    Hint("Double tap can like a post. A right-edge hold may trigger another action. Turn it off if 2× speed isn’t supported.")
    var section by rememberSaveable { mutableStateOf("") }
    for (name in listOf("Phrases", "Enabled actions", "Gesture settings")) {
        TextButton(
            onClick = { section = if (name == section) "" else name },
            modifier = Modifier.fillMaxWidth().semantics {
                stateDescription = if (section == name) "Expanded" else "Collapsed"
            },
        ) { Text(name) }
        if (section != name) continue
        when (name) {
            "Phrases" -> {
                Hint("Choose a phrase to change its action in every app.")
                for (phrase in Phrase.entries) {
                    val action = options.actionFor(phrase)
                    var open by remember { mutableStateOf(false) }
                    Box {
                        Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }
                            .padding(vertical = 10.dp)) {
                            Text(phrase.text)
                            Hint(action.label + if (action in options.disabled) " · Off" else "")
                        }
                        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                            for (choice in Action.entries.filter(phrase::permits)) {
                                DropdownMenuItem(
                                    text = { Text(choice.label + if (choice == phrase.default) " · Default" else "") },
                                    onClick = {
                                        open = false
                                        app.save { mapPhrase(phrase, choice) }
                                    },
                                )
                            }
                        }
                    }
                }
            }
            "Enabled actions" -> for (action in Action.entries) {
                SettingSwitch(action.label, action !in options.disabled) { app.save { enable(action, it) } }
            }
            else -> for (setting in GestureSetting.entries) {
                SettingSlider(setting.label, setting.get(options.gestures), setting.unit, setting.range, setting.step) {
                    app.save { gesture(setting, it) }
                }
            }
        }
    }
}
