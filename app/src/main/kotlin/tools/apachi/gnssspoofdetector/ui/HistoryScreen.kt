package tools.apachi.gnssspoofdetector.ui

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tools.apachi.gnssspoofdetector.HistoryStore
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.WatchStore
import tools.apachi.gnssspoofdetector.core.SpoofEvent
import java.text.DateFormat
import java.util.Date

private fun started(e: SpoofEvent): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(e.startMs))

private fun lasted(res: Resources, e: SpoofEvent): String {
    val end = e.endMs ?: return res.getString(R.string.history_ongoing)
    return res.getString(R.string.history_lasted, Texts.duration(res, (end - e.startMs) / 1000.0))
}

/** The whole history as plain text, for the share sheet: times, reasons and distances, no positions. */
private fun shareText(res: Resources, events: List<SpoofEvent>): String = buildString {
    appendLine(res.getString(R.string.share_title))
    for (e in events) {
        appendLine()
        appendLine(started(e) + " · " + lasted(res, e))
        for (line in Texts.eventReasons(res, e)) appendLine("- $line")
        if (e.falseAlarm) appendLine(res.getString(R.string.history_false_alarm))
    }
}

private fun share(ctx: Context, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    try {
        ctx.startActivity(Intent.createChooser(send, ctx.getString(R.string.btn_share)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        // nothing on the phone takes text
    }
}

@Composable
fun HistoryScreen() {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val store = HistoryStore.get(ctx)
    val events by store.events.collectAsStateWithLifecycle()
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    if (events.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
                Text(
                    stringResource(R.string.history_empty_hint),
                    style = MaterialTheme.typography.bodyMedium,
                    color = LocalStateColors.current.muted,
                    textAlign = TextAlign.Center,
                )
            }
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    pluralStringResource(R.plurals.history_count, events.size, events.size),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                )
                TextButton(onClick = { share(ctx, shareText(res, events)) }) { Text(stringResource(R.string.btn_share)) }
                TextButton(onClick = { confirmClear = true }) { Text(stringResource(R.string.btn_clear)) }
            }
        }
        items(events, key = { it.id }) { e -> EventCard(e, onDelete = { store.delete(e.id) }) }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(stringResource(R.string.clear_confirm_title)) },
            text = { Text(stringResource(R.string.clear_confirm_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.clear()
                        // the statistics of the Timeline page start afresh with the history
                        WatchStore.get(ctx).clear()
                        confirmClear = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = LocalStateColors.current.bad),
                ) { Text(stringResource(R.string.btn_clear)) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text(stringResource(R.string.btn_cancel)) } },
        )
    }
}

@Composable
private fun EventCard(e: SpoofEvent, onDelete: () -> Unit) {
    val res = LocalResources.current
    val colors = LocalStateColors.current
    val ongoing = e.endMs == null

    Section(null, container = if (ongoing) colors.badContainer else null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(started(e), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(
                lasted(res, e),
                style = MaterialTheme.typography.labelLarge,
                color = if (ongoing) colors.bad else colors.muted,
            )
        }
        for (line in Texts.eventReasons(res, e)) Text(line, style = MaterialTheme.typography.bodyMedium)
        val silencedMs = e.acknowledgedMs
        when {
            e.falseAlarm -> Hint(stringResource(R.string.history_false_alarm))
            silencedMs != null ->
                Hint(stringResource(R.string.history_silenced, Texts.duration(res, (silencedMs - e.startMs) / 1000.0)))
        }
        if (!ongoing) {
            TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(contentColor = colors.bad)) {
                Text(stringResource(R.string.btn_delete))
            }
        }
    }
}
