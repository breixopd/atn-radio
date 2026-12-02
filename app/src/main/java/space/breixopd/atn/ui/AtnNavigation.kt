package space.breixopd.atn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import space.breixopd.atn.ui.theme.AtnBlack
import space.breixopd.atn.ui.theme.AtnCream
import space.breixopd.atn.ui.theme.AtnMuted
import space.breixopd.atn.ui.theme.AtnRed

private val tabs = listOf(
    Triple("live", "LIVE", Icons.Filled.Radio),
    Triple("library", "LIBRARY", Icons.Filled.LibraryMusic),
    Triple("studio", "STUDIO", Icons.Filled.Mic),
    Triple("settings", "SETTINGS", Icons.Filled.Settings),
)

@Composable
internal fun AtnNavigation(currentRoute: String?, onNavigate: (String) -> Unit) {
    val measurer = rememberTextMeasurer()
    val labelStyle = MaterialTheme.typography.labelMedium
    val widestLabel = with(LocalDensity.current) {
        tabs.maxOf { measurer.measure(it.second, style = labelStyle, maxLines = 1).size.width }.toDp()
    }
    BoxWithConstraints(
        Modifier.fillMaxWidth().background(AtnBlack).windowInsetsPadding(WindowInsets.navigationBars),
    ) {
        // Preserve the original one-row arrangement wherever all full labels fit.
        val columns = if (maxWidth / 4 >= widestLabel + 20.dp) 4 else 2
        Column(Modifier.selectableGroup()) {
            tabs.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth().heightIn(min = if (columns == 4) 80.dp else 64.dp)) {
                    row.forEach { (route, label, icon) ->
                        NavigationBarItem(
                            selected = currentRoute == route,
                            onClick = { onNavigate(route) },
                            icon = { Icon(icon, contentDescription = null) },
                            label = { Text(label, style = labelStyle, maxLines = 1, softWrap = false) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AtnCream,
                                selectedTextColor = AtnCream,
                                indicatorColor = AtnRed,
                                unselectedIconColor = AtnMuted,
                                unselectedTextColor = AtnMuted,
                            ),
                        )
                    }
                }
            }
        }
    }
}
