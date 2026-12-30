package app.doomscrollers

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalTime
import java.time.format.DateTimeFormatter

// Debug only. All writes happen on Main. Callbacks hold their own row, so a late
// result can neither overwrite a newer turn nor repopulate a cleared log.
internal class VoiceLog {
    class Turn(val text: String, initial: String) {
        val time = LocalTime.now().format(clock)
        var outcome by mutableStateOf(initial)
    }

    val turns = mutableStateListOf<Turn>()
    private var pending: Turn? = null

    // Moonshine can return several updates. Only the last one enters VoiceStream's
    // quiet-period check, which can discard or blank text before command matching.
    fun observe(text: String, complete: Boolean, selected: Boolean) {
        if (!complete && text.isEmpty()) return
        val turn = Turn(text, when {
            !complete -> "Partial · no action"
            !selected -> "No action · superseded"
            else -> "Waiting for quiet…"
        })
        turns.add(turn)
        if (complete && selected) {
            pending?.outcome = "No action · closely spaced speech"
            pending = turn
        }
    }

    fun finalTurn(text: String): Turn? {
        val turn = pending ?: return null
        pending = null
        if (text.isEmpty() && turn.text.isNotEmpty()) {
            turn.outcome = "No action · closely spaced speech"
            return null
        }
        turn.outcome = "Checking command…"
        return turn
    }

    fun endInput() {
        pending?.outcome = "No action · listening interrupted"
        pending = null
    }

    fun clear() {
        pending = null
        turns.clear()
    }

    private companion object {
        val clock: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}

@Composable
internal fun VoiceLogPanel(log: VoiceLog) {
    Hint("Debug only. Includes nearby speech. Kept in memory until cleared or a new session starts.")
    val turns = log.turns.toList()
    if (turns.isEmpty()) {
        Hint("No transcripts yet.")
        return
    }
    TextButton(onClick = log::clear) { Text("Clear log (${turns.size})") }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
        items(turns.size) { index ->
            val number = turns.size - index
            val turn = turns[number - 1]
            Column(Modifier.padding(vertical = 8.dp)) {
                Hint("#$number · ${turn.time}")
                Text(if (turn.text.isEmpty()) "(empty transcript)" else "“${turn.text}”")
                Text(turn.outcome, style = MaterialTheme.typography.labelLarge)
            }
            HorizontalDivider()
        }
    }
}
