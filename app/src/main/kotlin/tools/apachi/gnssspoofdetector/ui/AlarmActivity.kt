package tools.apachi.gnssspoofdetector.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import tools.apachi.gnssspoofdetector.Live
import tools.apachi.gnssspoofdetector.MonitorService
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.core.GpsState
import java.text.DateFormat
import java.util.Date

/**
 * The alarm, full screen and over the lock screen: opened by the alarm notification's full-screen intent, or by
 * a tap on that notification. It closes itself when there is nothing to show any more.
 */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // The screen is red in both looks: light icons in the system bars.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent { AppTheme { AlarmScreen(onGone = ::finish, onOpenApp = ::openApp) } }
    }

    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }
}

private val ALARM_RED = Color(0xFFB3261E)

@Composable
private fun AlarmScreen(onGone: () -> Unit, onOpenApp: () -> Unit) {
    val ctx = LocalContext.current
    val res = LocalResources.current
    val live by Live.state.collectAsStateWithLifecycle()
    val spoofed = live.running && (live.open != null || live.verdict.state == GpsState.SPOOFED)
    val showing = spoofed || live.test

    // Nothing to alarm about (the spoofing ended, the test ran out, monitoring stopped): leave.
    LaunchedEffect(showing) { if (!showing) onGone() }

    Column(
        Modifier.fillMaxSize().background(ALARM_RED).systemBarsPadding().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Spacer(Modifier.padding(top = 24.dp))
        Text(
            stringResource(if (live.test && !spoofed) R.string.test_title else R.string.alarm_title),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        if (spoofed) {
            Text(stringResource(R.string.alarm_subtitle), style = MaterialTheme.typography.titleMedium, color = Color.White)
            for (r in live.verdict.reasons) {
                Text(Texts.reason(res, r), style = MaterialTheme.typography.titleLarge, color = Color.White)
            }
            live.open?.let {
                Text(
                    stringResource(R.string.state_since, DateFormat.getTimeInstance(DateFormat.MEDIUM).format(Date(it.startMs))),
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.85f),
                )
            }
        } else {
            Text(stringResource(R.string.test_text), style = MaterialTheme.typography.titleLarge, color = Color.White)
        }
        Spacer(Modifier.padding(top = 8.dp))

        val white = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = ALARM_RED)
        val outlined = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
        if (live.test && !spoofed) {
            Button(onClick = { MonitorService.command(ctx, MonitorService.ACTION_SILENCE) }, Modifier.fillMaxWidth(), colors = white) {
                Text(stringResource(R.string.btn_stop_test), style = MaterialTheme.typography.titleMedium)
            }
        } else {
            if (live.ringing) {
                Button(onClick = { MonitorService.command(ctx, MonitorService.ACTION_SILENCE) }, Modifier.fillMaxWidth(), colors = white) {
                    Text(stringResource(R.string.btn_silence), style = MaterialTheme.typography.titleMedium)
                }
            }
            OutlinedButton(
                onClick = { MonitorService.command(ctx, MonitorService.ACTION_TRUST) },
                Modifier.fillMaxWidth(),
                colors = outlined,
                border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = SolidColor(Color.White)),
            ) { Text(stringResource(R.string.btn_trust)) }
            OutlinedButton(
                onClick = onOpenApp,
                Modifier.fillMaxWidth(),
                colors = outlined,
                border = ButtonDefaults.outlinedButtonBorder(enabled = true).copy(brush = SolidColor(Color.White)),
            ) { Text(stringResource(R.string.btn_open_app)) }
        }
    }
}
