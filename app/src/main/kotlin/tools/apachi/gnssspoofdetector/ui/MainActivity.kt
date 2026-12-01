package tools.apachi.gnssspoofdetector.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import tools.apachi.gnssspoofdetector.Live
import tools.apachi.gnssspoofdetector.MonitorService
import tools.apachi.gnssspoofdetector.R
import tools.apachi.gnssspoofdetector.Settings

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AppTheme { AppRoot() } }
    }

    override fun onStart() {
        super.onStart()
        // Monitoring was on when the process died (an update, a reboot, a kill): start it again now that the
        // app is in the foreground, where Android allows it.
        val settings = Settings.get(this)
        if (settings.values.value.monitoring && !Live.state.value.running) {
            if (MonitorService.hasLocationPermission(this)) MonitorService.start(this)
            else settings.update { it.copy(monitoring = false) }
        }
    }
}

private class Page(val label: Int, val icon: Int)

private val PAGES = listOf(
    Page(R.string.nav_status, R.drawable.ic_nav_status),
    Page(R.string.nav_timeline, R.drawable.ic_nav_timeline),
    Page(R.string.nav_history, R.drawable.ic_nav_history),
    Page(R.string.nav_settings, R.drawable.ic_nav_settings),
)

@Composable
private fun AppRoot() {
    var page by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                PAGES.forEachIndexed { i, p ->
                    NavigationBarItem(
                        selected = page == i,
                        onClick = { page = i },
                        icon = { Icon(painterResource(p.icon), contentDescription = null) },
                        label = { Text(stringResource(p.label)) },
                    )
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when (page) {
                0 -> StatusScreen()
                1 -> TimelineScreen()
                2 -> HistoryScreen()
                else -> SettingsScreen()
            }
        }
    }
}
