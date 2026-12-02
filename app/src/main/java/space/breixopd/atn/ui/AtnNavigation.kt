package space.breixopd.atn.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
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
                        // Stock NavigationBarItem caps the vertical label slot. Let the tab grow with text instead.
                        val selected = currentRoute == route
                        Column(
                            modifier = Modifier.weight(1f)
                                .heightIn(min = if (columns == 4) 80.dp else 64.dp)
                                .selectable(selected = selected, role = Role.Tab, onClick = { onNavigate(route) })
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
                        ) {
                            Box(
                                Modifier.size(width = 64.dp, height = 32.dp)
                                    .then(if (selected) Modifier.background(AtnRed, RoundedCornerShape(16.dp)) else Modifier),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(icon, contentDescription = null, tint = if (selected) AtnCream else AtnMuted)
                            }
                            Text(label, style = labelStyle, color = if (selected) AtnCream else AtnMuted,
                                maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}
