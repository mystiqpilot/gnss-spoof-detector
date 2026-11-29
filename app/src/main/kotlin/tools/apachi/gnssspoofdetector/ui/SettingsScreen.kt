package tools.apachi.gnssspoofdetector.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tools.apachi.gnssspoofdetector.BuildConfig
import tools.apachi.gnssspoofdetector.Live
import tools.apachi.gnssspoofdetector.MonitorService
import tools.apachi.gnssspoofdetector.Prefs
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.Settings

@Composable
fun SettingsScreen() {
    val ctx = LocalContext.current
    val settings = Settings.get(ctx)
    val prefs by settings.values.collectAsStateWithLifecycle()
    val live by Live.state.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Section(stringResource(R.string.set_checks)) {
            SwitchRow(R.string.set_rule_teleport, R.string.set_rule_teleport_hint, prefs.ruleTeleport) { on ->
                settings.update { it.copy(ruleTeleport = on) }
            }
            SwitchRow(R.string.set_rule_decoy, R.string.set_rule_decoy_hint, prefs.ruleDecoy) { on ->
                settings.update { it.copy(ruleDecoy = on) }
            }
            SwitchRow(R.string.set_rule_time, R.string.set_rule_time_hint, prefs.ruleTime) { on ->
                settings.update { it.copy(ruleTime = on) }
            }
        }

        Section(stringResource(R.string.set_alarm)) {
            SwitchRow(R.string.set_sound, R.string.set_sound_hint, prefs.sound) { on -> settings.update { it.copy(sound = on) } }
            SwitchRow(R.string.set_vibrate, null, prefs.vibrate) { on -> settings.update { it.copy(vibrate = on) } }
            Text(stringResource(R.string.set_silence_after), style = MaterialTheme.typography.bodyLarge)
            Choice(
                options = Prefs.SILENCE_AFTER,
                selected = prefs.silenceAfterMin,
                label = { if (it == 0) stringResource(R.string.opt_never) else stringResource(R.string.opt_min, it) },
                onSelect = { v -> settings.update { it.copy(silenceAfterMin = v) } },
            )
            OutlinedButton(
                onClick = { MonitorService.command(ctx, MonitorService.ACTION_TEST) },
                enabled = live.running && live.open == null && !live.test,
            ) { Text(stringResource(R.string.set_test)) }
            if (!live.running) Hint(stringResource(R.string.set_test_hint))
        }

        Section(stringResource(R.string.set_monitoring)) {
            Text(stringResource(R.string.set_interval), style = MaterialTheme.typography.bodyLarge)
            Choice(
                options = Prefs.INTERVALS,
                selected = prefs.intervalS,
                label = { stringResource(R.string.opt_s, it) },
                onSelect = { v -> settings.update { it.copy(intervalS = v) } },
            )
            Hint(stringResource(R.string.set_interval_hint))
        }

        Section(stringResource(R.string.set_about)) {
            Text(
                stringResource(R.string.app_name) + " · " + stringResource(R.string.about_version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyLarge,
            )
            Hint(stringResource(R.string.about_privacy))
            Hint(stringResource(R.string.about_license))
        }
    }
}

@Composable
private fun SwitchRow(title: Int, hint: Int?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.bodyLarge)
            if (hint != null) Hint(stringResource(hint))
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun Choice(options: List<Int>, selected: Int, label: @Composable (Int) -> String, onSelect: (Int) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        options.forEachIndexed { i, option ->
            SegmentedButton(
                selected = option == selected,
                onClick = { onSelect(option) },
                shape = SegmentedButtonDefaults.itemShape(index = i, count = options.size),
            ) { Text(label(option)) }
        }
    }
}
