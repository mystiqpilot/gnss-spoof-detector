package tools.apachi.gnssspoofdetector.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tools.apachi.gnssspoofdetector.Live
import tools.apachi.gnssspoofdetector.LiveState
import tools.apachi.gnssspoofdetector.MonitorService
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.Settings
import tools.apachi.gnssspoofdetector.core.GpsState
import java.text.DateFormat
import java.util.Date
import java.util.Locale

private fun appSettings(ctx: Context) {
    try {
        ctx.startActivity(
            Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        // no settings screen to open
    }
}

private fun fullScreenAllowed(ctx: Context): Boolean =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        ctx.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()
    } else {
        true
    }

private fun fullScreenSettings(ctx: Context) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
    try {
        ctx.startActivity(
            Intent(AndroidSettings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:" + ctx.packageName))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    } catch (e: Exception) {
        appSettings(ctx)
    }
}

@Composable
fun StatusScreen() {
    val ctx = LocalContext.current
    val live by Live.state.collectAsStateWithLifecycle()
    val prefs by Settings.get(ctx).values.collectAsStateWithLifecycle()

    // What the user may have changed in the system settings while away: read again on every return.
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumes++ }
    val notificationsOn = remember(resumes, live.running) { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    val fullScreenOn = remember(resumes, live.running) { fullScreenAllowed(ctx) }

    var locationRefused by rememberSaveable { mutableStateOf(false) }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { resumes++ }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (MonitorService.hasLocationPermission(ctx)) {
            locationRefused = false
            MonitorService.start(ctx)
        } else {
            locationRefused = true
        }
        resumes++
    }

    fun switchMonitoring(on: Boolean) {
        if (!on) {
            MonitorService.stop(ctx)
            return
        }
        val needNotifications = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notificationsOn
        if (MonitorService.hasLocationPermission(ctx)) {
            locationRefused = false
            MonitorService.start(ctx)
            if (needNotifications) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            val wanted = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            if (needNotifications) wanted += Manifest.permission.POST_NOTIFICATIONS
            askLocation.launch(wanted.toTypedArray())
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        StateCard(live)

        Section(null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.monitor_switch), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Switch(checked = prefs.monitoring, onCheckedChange = ::switchMonitoring)
            }
        }

        if (locationRefused) {
            Notice(R.string.perm_location_title, R.string.perm_location_text, R.string.btn_open_settings) { appSettings(ctx) }
        }
        if (prefs.monitoring && !notificationsOn) {
            Notice(R.string.perm_notif_title, R.string.perm_notif_text, R.string.btn_allow) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else appSettings(ctx)
            }
        }
        if (prefs.monitoring && notificationsOn && !fullScreenOn) {
            Notice(R.string.perm_fsi_title, R.string.perm_fsi_text, R.string.btn_open_settings) { fullScreenSettings(ctx) }
        }

        if (live.running) Details(live)
    }
}

@Composable
private fun Notice(title: Int, text: Int, button: Int, onClick: () -> Unit) {
    val colors = LocalStateColors.current
    Section(null, container = colors.warnContainer) {
        Text(stringResource(title), style = MaterialTheme.typography.titleSmall, color = colors.warn, fontWeight = FontWeight.SemiBold)
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = onClick) { Text(stringResource(button)) }
    }
}

@Composable
private fun StateCard(live: LiveState) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val colors = LocalStateColors.current
    val v = live.verdict

    val title: Int
    val lines: List<String>
    val tone: Color
    val container: Color?
    when {
        !live.running -> {
            title = R.string.state_off_title
            lines = listOf(stringResource(R.string.state_off_text))
            tone = MaterialTheme.colorScheme.onSurface
            container = null
        }
        v.state == GpsState.SPOOFED -> {
            title = R.string.state_spoofed_title
            lines = v.reasons.map { Texts.reason(res, it) }
            tone = colors.bad
            container = colors.badContainer
        }
        live.locationOff -> {
            title = R.string.state_location_off_title
            lines = listOf(stringResource(R.string.state_location_off_text))
            tone = colors.warn
            container = colors.warnContainer
        }
        v.state == GpsState.OK -> {
            title = R.string.state_ok_title
            lines = listOfNotNull(
                stringResource(R.string.state_ok_text),
                if (live.viaNmea) stringResource(R.string.state_via_nmea) else null,
            )
            tone = colors.good
            container = colors.goodContainer
        }
        v.state == GpsState.MOCKED -> {
            title = R.string.state_mocked_title
            lines = listOf(stringResource(R.string.state_mocked_text))
            tone = colors.warn
            container = colors.warnContainer
        }
        else -> {
            title = R.string.state_nofix_title
            lines = listOf(stringResource(R.string.state_nofix_text))
            tone = colors.warn
            container = colors.warnContainer
        }
    }

    Section(null, container = container) {
        Text(stringResource(title), style = MaterialTheme.typography.headlineSmall, color = tone, fontWeight = FontWeight.SemiBold)
        for (line in lines) Text(line, style = MaterialTheme.typography.bodyLarge)
        if (live.running && v.state == GpsState.SPOOFED) {
            live.open?.let {
                val since = DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it.startMs))
                Hint(stringResource(R.string.state_since, since))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (live.ringing) {
                    Button(
                        onClick = { MonitorService.command(ctx, MonitorService.ACTION_SILENCE) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.bad, contentColor = MaterialTheme.colorScheme.onError),
                    ) { Text(stringResource(R.string.btn_silence)) }
                }
                OutlinedButton(onClick = { MonitorService.command(ctx, MonitorService.ACTION_TRUST) }) {
                    Text(stringResource(R.string.btn_trust))
                }
            }
            Hint(stringResource(R.string.trust_hint))
        }
    }
}

@Composable
private fun Details(live: LiveState) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val colors = LocalStateColors.current
    val v = live.verdict
    val fix = v.fix
    val spoofed = v.state == GpsState.SPOOFED

    fun age(atNs: Long): String = Texts.duration(res, (live.nowNs - atNs).coerceAtLeast(0) / 1e9)

    Section(stringResource(R.string.card_gps)) {
        if (fix == null) {
            Hint(stringResource(R.string.state_nofix_text))
        } else {
            KeyValue(stringResource(R.string.row_position), Texts.latLon(fix.lat, fix.lon), if (spoofed) colors.bad else Color.Unspecified)
            KeyValue(stringResource(R.string.row_accuracy), stringResource(R.string.val_plus_minus, Texts.distance(res, fix.accuracyM)))
            KeyValue(stringResource(R.string.row_fix_age), age(fix.atNs))
            if (fix.speedMps.isFinite()) {
                KeyValue(
                    stringResource(R.string.row_speed),
                    stringResource(R.string.val_kmh, String.format(Locale.ROOT, "%.0f", fix.speedMps * 3.6)),
                )
            }
            OutlinedButton(onClick = { openInMaps(ctx, fix.lat, fix.lon) }) { Text(stringResource(R.string.btn_open_maps)) }
        }
    }

    v.trusted?.let { t ->
        Section(stringResource(R.string.card_trusted)) {
            KeyValue(stringResource(R.string.row_position), Texts.latLon(t.lat, t.lon))
            KeyValue(stringResource(R.string.row_trusted_age), stringResource(R.string.val_ago, age(t.atNs)))
            if (spoofed) {
                OutlinedButton(onClick = { openInMaps(ctx, t.lat, t.lon) }) { Text(stringResource(R.string.btn_open_maps)) }
            }
        }
    }
}
