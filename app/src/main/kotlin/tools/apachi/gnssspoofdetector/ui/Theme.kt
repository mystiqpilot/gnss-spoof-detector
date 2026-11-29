package tools.apachi.gnssspoofdetector.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import tools.apachi.gnssspoofdetector.R
import java.util.Locale

/*
 * Every colour of the app lives in this file: two looks, following the phone's light / dark setting.
 * `background` of each equals the window background in res/values(-night)/themes.xml.
 */

/** Colours the Material scheme has no role for: the three states and their card backgrounds. */
@Immutable
class StateColors(
    val good: Color,
    val warn: Color,
    val bad: Color,
    val goodContainer: Color,
    val warnContainer: Color,
    val badContainer: Color,
    val muted: Color,
    val cardBorder: Color,
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1F5FA8),
    onPrimary = Color.White,
    secondaryContainer = Color(0xFFD9E6F5),
    onSecondaryContainer = Color(0xFF0B2A4A),
    background = Color(0xFFF9F9F7),
    onBackground = Color(0xFF0B0B0B),
    surface = Color(0xFFFCFCFB),
    onSurface = Color(0xFF0B0B0B),
    surfaceVariant = Color(0xFFEEEEEA),
    onSurfaceVariant = Color(0xFF4A4A48),
    surfaceContainer = Color(0xFFF1F1EE),
    surfaceContainerHigh = Color(0xFFECECE8),
    outline = Color(0xFF8C8C87),
    outlineVariant = Color(0xFFD5D5CF),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF8AB8F0),
    onPrimary = Color(0xFF0B2A4A),
    secondaryContainer = Color(0xFF233A54),
    onSecondaryContainer = Color(0xFFD9E6F5),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE6EAEE),
    surface = Color(0xFF182029),
    onSurface = Color(0xFFE6EAEE),
    surfaceVariant = Color(0xFF222C37),
    onSurfaceVariant = Color(0xFFA9B4BF),
    surfaceContainer = Color(0xFF151B22),
    surfaceContainerHigh = Color(0xFF1D2630),
    outline = Color(0xFF6B7885),
    outlineVariant = Color(0xFF2E3945),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF5C1B17),
)

private val LightStates = StateColors(
    good = Color(0xFF1B6B3A),
    warn = Color(0xFF7A4F00),
    bad = Color(0xFFB3261E),
    goodContainer = Color(0xFFDDF2E3),
    warnContainer = Color(0xFFFBEBC8),
    badContainer = Color(0xFFF9DEDC),
    muted = Color(0xFF5C5C59),
    cardBorder = Color(0xFFD5D5CF),
)

private val DarkStates = StateColors(
    good = Color(0xFF7BD69A),
    warn = Color(0xFFF0C36A),
    bad = Color(0xFFFF8A80),
    goodContainer = Color(0xFF173A25),
    warnContainer = Color(0xFF3D2F0C),
    badContainer = Color(0xFF5C1B17),
    muted = Color(0xFFA9B4BF),
    cardBorder = Color(0xFF2E3945),
)

val LocalStateColors = staticCompositionLocalOf { LightStates }

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme) {
        CompositionLocalProvider(LocalStateColors provides if (dark) DarkStates else LightStates, content = content)
    }
}

/** A titled card: the app's one container. */
@Composable
fun Section(title: String?, modifier: Modifier = Modifier, container: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = container ?: MaterialTheme.colorScheme.surface,
        border = if (container == null) BorderStroke(1.dp, LocalStateColors.current.cardBorder) else null,
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (title != null) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            content()
        }
    }
}

/** A label and its value on one row; values are data, set in the monospace face. */
@Composable
fun KeyValue(label: String, value: String, valueColor: Color = Color.Unspecified) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = LocalStateColors.current.muted)
        Text(value, style = MaterialTheme.typography.bodyMedium, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium, color = valueColor)
    }
}

@Composable
fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = LocalStateColors.current.muted)
}

/** Opens [lat], [lon] in whatever maps app the phone has. */
fun openInMaps(ctx: Context, lat: Double, lon: Double) {
    val at = String.format(Locale.ROOT, "%.6f,%.6f", lat, lon)
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("geo:$at?q=$at")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, R.string.no_maps_app, Toast.LENGTH_LONG).show()
    }
}
