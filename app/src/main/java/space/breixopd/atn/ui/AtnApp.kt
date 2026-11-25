package space.breixopd.atn.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import space.breixopd.atn.library.ImportedTrack
import space.breixopd.atn.library.LibraryViewModel
import space.breixopd.atn.playback.PlaybackUiState
import space.breixopd.atn.playback.PlaybackViewModel
import space.breixopd.atn.ui.theme.AtnBlack
import space.breixopd.atn.ui.theme.AtnCream
import space.breixopd.atn.ui.theme.AtnGreen
import space.breixopd.atn.ui.theme.AtnMuted
import space.breixopd.atn.ui.theme.AtnRed
import space.breixopd.atn.ui.theme.AtnSurface
import space.breixopd.atn.ui.theme.AtnSurfaceRaised

private data class AtnTab(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val tabs = listOf(
    AtnTab("live", "Live", Icons.Filled.Radio),
    AtnTab("library", "Library", Icons.Filled.LibraryMusic),
    AtnTab("studio", "Studio", Icons.Filled.Mic),
    AtnTab("settings", "Settings", Icons.Filled.Settings),
)

@Composable
fun AtnApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val playbackViewModel: PlaybackViewModel = viewModel()
    val playbackState by playbackViewModel.state.collectAsState()
    val libraryViewModel: LibraryViewModel = viewModel()
    val importedTracks by libraryViewModel.tracks.collectAsState()

    Scaffold(
        containerColor = AtnBlack,
        bottomBar = {
            NavigationBar(
                containerColor = AtnBlack,
                tonalElevation = 0.dp,
            ) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label.uppercase(), style = MaterialTheme.typography.labelMedium) },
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
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "live",
            modifier = Modifier.padding(innerPadding),
        ) {
            composable("live") {
                LiveScreen(
                    state = playbackState,
                    onPlayPause = {
                        if (playbackState.loaded) {
                            playbackViewModel.togglePlayPause()
                        } else {
                            playbackViewModel.playDemo()
                        }
                    },
                )
            }
            composable("library") {
                LibraryScreen(
                    importedTracks = importedTracks,
                    onImport = libraryViewModel::importUris,
                    onDelete = libraryViewModel::delete,
                    onPlayTrack = { track ->
                        playbackViewModel.playFile(
                            file = libraryViewModel.fileFor(track),
                            title = track.title,
                            subtitle = track.artist ?: "WKTT capture",
                        )
                    },
                    onPlayDemo = playbackViewModel::playDemo,
                )
            }
            composable("studio") { StudioScreen() }
            composable("settings") { SettingsScreen() }
        }
    }
}

@Composable
private fun LiveScreen(
    state: PlaybackUiState,
    onPlayPause: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AtnBlack),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { StationMasthead() }
        item { OnAirCard(state = state, onPlayPause = onPlayPause) }
        item {
            SectionLabel("COMING UP")
        }
        items(sampleRundown) { segment ->
            RundownRow(segment)
        }
        item {
            Text(
                text = "Weather, scores and headlines are generated from live data. Everything else is original ATN satire.",
                style = MaterialTheme.typography.bodyMedium,
                color = AtnMuted,
                modifier = Modifier.padding(top = 4.dp, bottom = 10.dp),
            )
        }
    }
}

@Composable
private fun StationMasthead() {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(AtnRed),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "ATN",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Black,
                color = AtnCream,
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "THE AMERICAN TRUTH NETWORK",
                style = MaterialTheme.typography.labelLarge,
                color = AtnCream,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "All the truth that’s fit to shout.",
                style = MaterialTheme.typography.bodyMedium,
                color = AtnMuted,
            )
        }
    }
}

@Composable
private fun OnAirCard(
    state: PlaybackUiState,
    onPlayPause: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AtnRed)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "ON AIR",
                        style = MaterialTheme.typography.labelMedium,
                        color = AtnCream,
                        fontWeight = FontWeight.Black,
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (state.isPlaying) "PLAYING NOW" else "LIVE FROM THE STUDIO",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.isPlaying) AtnGreen else AtnMuted,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = "The Truth\nwith Buck Cannon",
                style = MaterialTheme.typography.displayMedium,
                color = AtnCream,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                text = "Buck has opinions. The Standards Department has a headache.",
                style = MaterialTheme.typography.bodyLarge,
                color = AtnMuted,
            )
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(RoundedCornerShape(31.dp))
                        .background(AtnRed)
                        .clickable(onClick = onPlayPause),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (state.isPlaying) "Pause" else "Play",
                        tint = AtnCream,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (state.loaded) {
                            "${formatTime(state.positionMs)} / ${formatTime(state.durationMs)}"
                        } else {
                            "EPISODE 001 · DEMO"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = AtnCream,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = state.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AtnMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(AtnSurfaceRaised)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = "EXPLICIT",
                        style = MaterialTheme.typography.labelMedium,
                        color = AtnGreen,
                    )
                }
            }
            if (state.loaded) {
                Spacer(Modifier.height(14.dp))
                val progress = if (state.durationMs > 0L) {
                    (state.positionMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
                } else {
                    0f
                }
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = AtnRed,
                    trackColor = AtnSurfaceRaised,
                )
                if (state.isBuffering) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "BUFFERING…",
                        style = MaterialTheme.typography.labelMedium,
                        color = AtnMuted,
                    )
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

private data class RundownItem(
    val time: String,
    val title: String,
    val kind: String,
)

private val sampleRundown = listOf(
    RundownItem("00:00", "Cold open: the city council’s $4 million traffic study", "BUCK"),
    RundownItem("03:20", "Caller Thunderdome: Gary from the HOA", "CALLER"),
    RundownItem("07:05", "Ad break: Liberty Jerky", "AD"),
    RundownItem("08:10", "Weather for your actual location", "LIVE"),
    RundownItem("09:40", "The scoreboard nobody asked for", "LIVE"),
    RundownItem("11:15", "Standards Department correction", "STANDARDS"),
)

@Composable
private fun RundownRow(item: RundownItem) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = item.time,
            style = MaterialTheme.typography.labelMedium,
            color = AtnMuted,
            modifier = Modifier.width(48.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleMedium,
                color = AtnCream,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.kind,
                style = MaterialTheme.typography.labelMedium,
                color = if (item.kind == "LIVE") AtnGreen else AtnMuted,
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = AtnMuted,
    )
}

@Composable
private fun LibraryScreen(
    importedTracks: List<ImportedTrack>,
    onImport: (List<Uri>) -> Unit,
    onDelete: (ImportedTrack) -> Unit,
    onPlayTrack: (ImportedTrack) -> Unit,
    onPlayDemo: () -> Unit,
) {
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) onImport(uris)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AtnBlack),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("LIBRARY", style = MaterialTheme.typography.displayLarge, color = AtnCream)
            Spacer(Modifier.height(6.dp))
            Text(
                "Generated shows, downloaded packs and your own WKTT captures.",
                style = MaterialTheme.typography.bodyLarge,
                color = AtnMuted,
            )
        }
        item {
            PlaceholderCard(
                eyebrow = "ATN ORIGINAL",
                title = "The Truth with Buck Cannon",
                body = "Episode 001 · The War on Christmas Lights",
                action = "Play",
                onAction = onPlayDemo,
            )
        }
        item {
            PlaceholderCard(
                eyebrow = "LOCAL IMPORT",
                title = "WKTT captures",
                body = "Import your own audio files. They stay on this device.",
                action = "Import",
                onAction = { importLauncher.launch(arrayOf("audio/*")) },
            )
        }
        if (importedTracks.isNotEmpty()) {
            item {
                SectionLabel("ON THIS DEVICE")
            }
            items(items = importedTracks, key = { it.id }) { track ->
                ImportedTrackRow(
                    track = track,
                    onPlay = { onPlayTrack(track) },
                    onDelete = { onDelete(track) },
                )
            }
        }
    }
}

@Composable
private fun ImportedTrackRow(
    track: ImportedTrack,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPlay) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play ${track.title}",
                    tint = AtnRed,
                    modifier = Modifier.size(30.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = AtnCream,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = buildString {
                        append(track.artist ?: "WKTT capture")
                        if (track.durationMs > 0) {
                            append(" · ")
                            append(formatTime(track.durationMs))
                        }
                        if (track.sizeBytes > 0) {
                            append(" · ")
                            append(formatBytes(track.sizeBytes))
                        }
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(
                    imageVector = Icons.Filled.Delete,
                    contentDescription = "Delete ${track.title}",
                    tint = AtnMuted,
                )
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024) return "%.1f KB".format(kb)
    return "%.1f MB".format(kb / 1024.0)
}

@Composable
private fun StudioScreen() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AtnBlack),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("STUDIO", style = MaterialTheme.typography.displayLarge, color = AtnCream)
            Spacer(Modifier.height(6.dp))
            Text(
                "Build a fresh show on the phone. No server, no waiting for a pack.",
                style = MaterialTheme.typography.bodyLarge,
                color = AtnMuted,
            )
        }
        item {
            PlaceholderCard(
                eyebrow = "NEXT BROADCAST",
                title = "The Truth with Buck Cannon",
                body = "News · Weather · Sports · Callers · Ads\nExplicit language on",
                action = "Generate",
            )
        }
        item {
            Text(
                "Generation uses your OpenAI key for scripts, then Azure or on-device voices for audio. Keys stay in encrypted storage on this phone.",
                style = MaterialTheme.typography.bodyMedium,
                color = AtnMuted,
            )
        }
    }
}

@Composable
private fun SettingsScreen() {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AtnBlack),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("SETTINGS", style = MaterialTheme.typography.displayLarge, color = AtnCream)
            Spacer(Modifier.height(6.dp))
            Text(
                "Voices, keys, location and playback.",
                style = MaterialTheme.typography.bodyLarge,
                color = AtnMuted,
            )
        }
        item {
            PlaceholderCard(
                eyebrow = "OPENAI",
                title = "Script engine",
                body = "Add an API key to generate scripts.",
                action = "Configure",
            )
        }
        item {
            PlaceholderCard(
                eyebrow = "VOICE",
                title = "Text to speech",
                body = "Azure Neural TTS with on-device fallback.",
                action = "Configure",
            )
        }
    }
}

@Composable
private fun PlaceholderCard(
    eyebrow: String,
    title: String,
    body: String,
    action: String,
    onAction: (() -> Unit)? = null,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(eyebrow, style = MaterialTheme.typography.labelMedium, color = AtnRed)
            Spacer(Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = AtnCream)
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = AtnMuted)
            Spacer(Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(AtnSurfaceRaised)
                    .then(
                        if (onAction != null) Modifier.clickable(onClick = onAction) else Modifier,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Text(action, style = MaterialTheme.typography.labelLarge, color = AtnCream)
            }
        }
    }
}
