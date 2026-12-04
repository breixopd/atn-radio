package space.breixopd.atn.ui

import android.Manifest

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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import space.breixopd.atn.BuildConfig
import space.breixopd.atn.data.AtnSettings
import space.breixopd.atn.data.deviceLocationAvailable
import space.breixopd.atn.data.TtsEngine
import space.breixopd.atn.data.VoiceModelState
import space.breixopd.atn.library.ImportedTrack
import space.breixopd.atn.library.LibraryViewModel
import space.breixopd.atn.packs.PackInfo
import space.breixopd.atn.packs.PacksUiState
import space.breixopd.atn.packs.PacksViewModel
import space.breixopd.atn.playback.PlaybackUiState
import space.breixopd.atn.playback.PlaybackViewModel
import space.breixopd.atn.playback.showsDemoCard
import space.breixopd.atn.show.GenerationProgress
import space.breixopd.atn.show.GeneratedShow
import space.breixopd.atn.ui.theme.AtnAmber
import space.breixopd.atn.ui.theme.AtnBlack
import space.breixopd.atn.ui.theme.AtnCream
import space.breixopd.atn.ui.theme.AtnGreen
import space.breixopd.atn.ui.theme.AtnMuted
import space.breixopd.atn.ui.theme.AtnRed
import space.breixopd.atn.ui.theme.AtnSurface
import space.breixopd.atn.ui.theme.AtnSurfaceRaised
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun AtnApp() {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val playbackViewModel: PlaybackViewModel = viewModel()
    val playbackState by playbackViewModel.state.collectAsState()
    val libraryViewModel: LibraryViewModel = viewModel()
    val importedTracks by libraryViewModel.tracks.collectAsState()
    val libraryError by libraryViewModel.error.collectAsState()

    val studioViewModel: StudioViewModel = viewModel()
    val studioSettings by studioViewModel.settings.collectAsState()
    val generation by studioViewModel.progress.collectAsState()
    val stoppingGeneration by studioViewModel.stopping.collectAsState()
    val generatedShows by studioViewModel.shows.collectAsState()

    val settingsViewModel: SettingsViewModel = viewModel()
    val settings by settingsViewModel.settings.collectAsState()
    val settingsMessage by settingsViewModel.message.collectAsState()
    val modelState by settingsViewModel.modelState.collectAsState()

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        settingsViewModel.refreshDeviceArea()
    }

    val packsViewModel: PacksViewModel = viewModel()
    val packsState by packsViewModel.state.collectAsState()

    LaunchedEffect(packsState.installed) {
        studioViewModel.refreshShows()
    }

    Scaffold(
        containerColor = AtnBlack,
        bottomBar = {
            AtnNavigation(currentRoute) { route ->
                navController.navigate(route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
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
                    latestShow = generatedShows.firstOrNull(),
                    onPlayPause = playbackViewModel::togglePlayPause,
                    onRetry = playbackViewModel::retryPlayback,
                    onPlayLatest = { show ->
                        playbackViewModel.playFile(
                            file = show.audioFile,
                            title = show.meta.title,
                            subtitle = "${show.meta.segmentCount} segments · ${show.meta.engine}",
                        )
                    },
                )
            }
            composable("library") {
                LibraryScreen(
                    importedTracks = importedTracks,
                    localError = libraryError,
                    onDismissLocalError = libraryViewModel::dismissError,
                    packs = packsState,
                    onImport = libraryViewModel::importUris,
                    onDelete = libraryViewModel::delete,
                    onPlayTrack = { track ->
                        playbackViewModel.playFile(
                            file = libraryViewModel.fileFor(track),
                            title = track.title,
                            subtitle = track.artist ?: "WKTT capture",
                            artist = track.artist ?: "WKTT import",
                        )
                    },
                    onPlayDemo = playbackViewModel::playDemo,
                    onRefreshPacks = packsViewModel::refresh,
                    onDownloadPack = packsViewModel::download,
                    onRemovePack = packsViewModel::remove,
                    onDismissPackMessage = packsViewModel::clearMessage,
                )
            }
            composable("studio") {
                StudioScreen(
                    settings = studioSettings,
                    modelAvailable = modelState.installed || BuildConfig.DEBUG,
                    progress = generation,
                    stopping = stoppingGeneration,
                    shows = generatedShows,
                    onGenerate = studioViewModel::generate,
                    onStop = studioViewModel::stopGeneration,
                    onDelete = studioViewModel::delete,
                    onPlay = { show ->
                        playbackViewModel.playFile(
                            file = show.audioFile,
                            title = show.meta.title,
                            subtitle = "${show.meta.segmentCount} segments · ${show.meta.engine}",
                        )
                    },
                    onRefresh = studioViewModel::refreshShows,
                    onDismissError = studioViewModel::clearError,
                    onOpenSettings = { navController.navigate("settings") },
                )
            }
            composable("settings") {
                SettingsScreen(
                    settings = settings,
                    message = settingsMessage,
                    modelState = modelState,
                    onDownloadVoiceModel = settingsViewModel::downloadVoiceModel,
                    onSaveOpenAi = settingsViewModel::saveOpenAi,
                    onSaveAzure = settingsViewModel::saveAzure,
                    onEngine = settingsViewModel::setEngine,
                    onCity = settingsViewModel::setCity,
                    onExplicit = settingsViewModel::setExplicit,
                    onShowMinutes = settingsViewModel::setShowMinutes,
                    onLiveNews = settingsViewModel::setLiveNews,
                    onLiveWeather = settingsViewModel::setLiveWeather,
                    onUseDeviceArea = settingsViewModel::setUseDeviceArea,
                    onLiveSports = settingsViewModel::setLiveSports,
                    onAutoGenerate = settingsViewModel::setAutoGenerate,
                    onDismissMessage = settingsViewModel::clearMessage,
                )
            }
        }
    }
}

@Composable
private fun LiveScreen(
    state: PlaybackUiState,
    latestShow: GeneratedShow?,
    onPlayPause: () -> Unit,
    onRetry: (String) -> Unit,
    onPlayLatest: (GeneratedShow) -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AtnBlack),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item { StationMasthead() }
        item { OnAirCard(state = state, onRetry = onRetry, onPlayPause = onPlayPause) }
        if (latestShow != null) {
            item {
                LatestShowCard(show = latestShow, onPlay = { onPlayLatest(latestShow) })
            }
        }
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
internal fun OnAirCard(
    state: PlaybackUiState,
    onRetry: (String) -> Unit = {},
    onPlayPause: () -> Unit,
) {
    val canPause = state.isPlaying || (state.isBuffering && state.playWhenReady)
    val showRetry = state.hasError && !canPause
    val retryId = state.failedMediaId?.takeIf { it == state.mediaId }
    val controlsEnabled = !showRetry || retryId != null
    val showDemo = state.showsDemoCard
    val timeline = if (state.loaded) PlaybackTimeline(state.positionMs, state.durationMs) else null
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
                    text = when {
                        state.isPlaying -> "PLAYING NOW"
                        showDemo -> "LIVE FROM THE STUDIO"
                        else -> "SELECTED AUDIO"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (state.isPlaying) AtnGreen else AtnMuted,
                )
            }
            Spacer(Modifier.height(18.dp))
            Text(
                text = if (showDemo) "The Truth\nwith Buck Cannon" else state.title,
                style = if (showDemo) MaterialTheme.typography.displayMedium else MaterialTheme.typography.titleLarge,
                color = AtnCream,
                maxLines = if (showDemo) Int.MAX_VALUE else 3,
                overflow = TextOverflow.Ellipsis,
            )
            if (showDemo) {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = "Buck has opinions. The Standards Department has a headache.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = AtnMuted,
                )
            }
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .clip(RoundedCornerShape(31.dp))
                        .background(if (controlsEnabled) AtnRed else AtnSurfaceRaised)
                        .clickable(enabled = controlsEnabled, role = Role.Button) {
                            if (showRetry) retryId?.let(onRetry) else onPlayPause()
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = when {
                            canPause -> Icons.Filled.Pause
                            showRetry -> Icons.Filled.Refresh
                            else -> Icons.Filled.PlayArrow
                        },
                        contentDescription = when {
                            canPause -> "Pause"
                            showRetry -> "Retry"
                            else -> "Play"
                        },
                        tint = AtnCream,
                        modifier = Modifier.size(36.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = timeline?.label(::formatTime) ?: "EPISODE 001 · DEMO",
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
                if (showDemo) {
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
            }
            if (state.hasError) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = when {
                        retryId == null -> "Can’t retry this audio. Choose it again."
                        showRetry -> "Couldn’t play this audio. Tap Retry to try again."
                        else -> "Couldn’t play this audio."
                    },
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnCream,
                )
            }
            if (state.loaded) {
                timeline?.progressFraction?.let { progress ->
                    Spacer(Modifier.height(14.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = AtnRed,
                        trackColor = AtnSurfaceRaised,
                    )
                }
                if (state.isBuffering) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = if (state.playWhenReady) "Buffering audio…" else "Paused while buffering",
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.labelMedium,
                        color = AtnMuted,
                    )
                }
            }
        }
    }
}

@Composable
private fun LatestShowCard(show: GeneratedShow, onPlay: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onPlay) {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = "Play latest episode",
                    tint = AtnRed,
                    modifier = Modifier.size(34.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "LATEST EPISODE",
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnGreen,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = show.meta.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = AtnCream,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${formatTime(show.meta.durationMs)} · ${show.meta.engine}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnMuted,
                )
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
    localError: String?,
    onDismissLocalError: () -> Unit,
    packs: PacksUiState,
    onImport: (List<Uri>) -> Unit,
    onDelete: (ImportedTrack) -> Unit,
    onPlayTrack: (ImportedTrack) -> Unit,
    onPlayDemo: () -> Unit,
    onRefreshPacks: () -> Unit,
    onDownloadPack: (PackInfo) -> Unit,
    onRemovePack: (PackInfo) -> Unit,
    onDismissPackMessage: () -> Unit,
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("PACKS")
                Spacer(Modifier.weight(1f))
                TextButton(onClick = onRefreshPacks) {
                    Text("Refresh", color = AtnAmber, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        packs.message?.let { message ->
            item {
                PackNotice(message = message, isError = false, onDismiss = onDismissPackMessage)
            }
        }
        packs.error?.let { error ->
            item {
                PackNotice(message = error, isError = true, onDismiss = onDismissPackMessage)
            }
        }
        if (packs.loading && packs.packs.isEmpty()) {
            item {
                Text(
                    "Checking the ATN pack index…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AtnMuted,
                )
            }
        } else if (packs.packs.isEmpty() && packs.error == null) {
            item {
                Text(
                    "No packs are published yet. Generate a show in Studio, or check back later.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AtnMuted,
                )
            }
        }
        items(items = packs.packs, key = { it.id }) { pack ->
            PackRow(
                pack = pack,
                installed = packs.installed[pack.id] ?: 0,
                downloading = packs.downloadingId == pack.id,
                progress = if (packs.downloadingId == pack.id) packs.progress else 0f,
                onDownload = { onDownloadPack(pack) },
                onRemove = { onRemovePack(pack) },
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
        localError?.let { message ->
            item { PackNotice(message = message, isError = true, onDismiss = onDismissLocalError) }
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
private fun PackRow(
    pack: PackInfo,
    installed: Int,
    downloading: Boolean,
    progress: Float,
    onDownload: () -> Unit,
    onRemove: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = pack.title,
                style = MaterialTheme.typography.titleMedium,
                color = AtnCream,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = pack.description,
                style = MaterialTheme.typography.bodyMedium,
                color = AtnMuted,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = buildString {
                    append(pack.showCount)
                    append(if (pack.showCount == 1) " show" else " shows")
                    if (pack.bytes > 0) {
                        append(" · ")
                        append(formatBytes(pack.bytes))
                    }
                    if (installed > 0) append(" · $installed installed")
                },
                style = MaterialTheme.typography.labelMedium,
                color = AtnAmber,
            )
            if (downloading) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier.fillMaxWidth(),
                    color = AtnRed,
                    trackColor = AtnSurfaceRaised,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${(progress * 100).roundToInt()}% · keep the app open",
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnMuted,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                if (installed > 0) {
                    ConfirmRemoval(
                        itemId = pack.id,
                        title = pack.title,
                        explanation = "This removes the shows installed by this pack from this device.",
                        onRemove = onRemove,
                    ) { ask ->
                        TextButton(onClick = ask, enabled = !downloading) {
                            Text("Remove", color = AtnMuted)
                        }
                    }
                }
                Button(
                    onClick = onDownload,
                    enabled = !downloading && installed == 0,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AtnRed,
                        contentColor = AtnCream,
                        disabledContainerColor = AtnSurfaceRaised,
                        disabledContentColor = AtnMuted,
                    ),
                ) {
                    Text(
                        when {
                            downloading -> "Installing…"
                            installed > 0 -> "Installed"
                            else -> "Install"
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PackNotice(
    message: String,
    isError: Boolean,
    onDismiss: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) AtnRed.copy(alpha = 0.18f) else AtnGreen.copy(alpha = 0.16f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, top = 6.dp, end = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = AtnCream,
            )
            TextButton(onClick = onDismiss) {
                Text("Dismiss", color = AtnAmber)
            }
        }
    }
}

@Composable
internal fun ConfirmRemoval(
    itemId: String,
    title: String,
    explanation: String,
    onRemove: () -> Unit,
    trigger: @Composable (() -> Unit) -> Unit,
) {
    // If the row changes or leaves the composition, discard the pending action.
    var confirming by remember(itemId) { mutableStateOf(false) }
    trigger { confirming = true }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("Remove “$title”?") },
            text = { Text(explanation) },
            confirmButton = {
                TextButton(onClick = {
                    // Ignore a second tap before Compose removes the dialog.
                    if (confirming) {
                        confirming = false
                        onRemove()
                    }
                }) { Text("Remove from device") }
            },
            dismissButton = {
                TextButton(onClick = { confirming = false }) { Text("Keep it") }
            },
        )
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
            ConfirmRemoval(
                itemId = track.id,
                title = track.title,
                explanation = "Only the imported copy in ATN will be removed. Your original audio file stays where it is.",
                onRemove = onDelete,
            ) { ask ->
                IconButton(onClick = ask) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove ${track.title}", tint = AtnMuted)
                }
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
private fun StudioScreen(
    settings: AtnSettings,
    modelAvailable: Boolean,
    progress: GenerationProgress,
    stopping: Boolean,
    shows: List<GeneratedShow>,
    onGenerate: () -> Unit,
    onStop: () -> Unit,
    onDelete: (GeneratedShow) -> Unit,
    onPlay: (GeneratedShow) -> Unit,
    onRefresh: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AtnBlack),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Text("STUDIO", style = MaterialTheme.typography.displayLarge, color = AtnCream)
        }
        item {
            GenerateCard(
                settings = settings,
                modelAvailable = modelAvailable,
                progress = progress,
                stopping = stopping,
                onGenerate = onGenerate,
                onStop = onStop,
                onDismissError = onDismissError,
                onOpenSettings = onOpenSettings,
            )
        }
        item { ControlRoomCard(settings) }
        item { SectionLabel("RECENT SHOWS") }
        if (shows.isEmpty()) {
            item { EmptyStudioCard() }
        } else {
            items(items = shows, key = { it.meta.id }) { show ->
                ShowRow(
                    show = show,
                    onPlay = { onPlay(show) },
                    onDelete = { onDelete(show) },
                )
            }
        }
        item {
            TextButton(onClick = onRefresh) {
                Text("Refresh shows", color = AtnMuted)
            }
        }
    }
}

@Composable
private fun ControlRoomCard(settings: AtnSettings) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text("CONTROL ROOM", style = MaterialTheme.typography.labelMedium, color = AtnRed)
            Spacer(Modifier.height(10.dp))
            SettingRow(
                label = "VOICE",
                value = when {
                    settings.ttsEngine == TtsEngine.AZURE && settings.hasAzure -> "Azure Neural TTS"
                    settings.ttsEngine == TtsEngine.AZURE -> "Azure — key missing"
                    else -> "On-device Kokoro"
                },
            )
            SettingRow(label = "LENGTH", value = "${settings.showMinutes} minutes")
            val area = settings.deviceArea?.takeIf {
                settings.useDeviceArea && it.isFresh(System.currentTimeMillis())
            }
            SettingRow(label = "HOME CITY", value = settings.homeCity)
            if (area?.locality != null) SettingRow(label = "LAST AREA", value = area.locality)
            SettingRow(label = "DAILY SHOW", value = if (settings.autoGenerate) "Around 6:00 AM" else "Off")
            val live = listOfNotNull(
                "weather".takeIf { settings.liveWeather },
                "scores".takeIf { settings.liveSports },
                "headlines".takeIf { settings.liveNews },
            )
            SettingRow(label = "LIVE DATA", value = if (live.isEmpty()) "Off" else live.joinToString(" · "))
            SettingRow(
                label = "LANGUAGE",
                value = if (settings.explicitLanguage) "Explicit, uncensored" else "Clean",
            )
        }
    }
}

@Composable
private fun SettingRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = AtnMuted,
            modifier = Modifier.width(92.dp),
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = AtnCream,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun GenerateCard(
    settings: AtnSettings,
    modelAvailable: Boolean,
    progress: GenerationProgress,
    stopping: Boolean,
    onGenerate: () -> Unit,
    onStop: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val setupMessage = when {
        !settings.hasOpenAiKey -> "Add an OpenAI API key to write a new episode."
        settings.ttsEngine == TtsEngine.AZURE && !settings.hasAzure ->
            "Add your Azure Speech key and region, or switch to on-device voices."
        settings.ttsEngine == TtsEngine.DEVICE && !modelAvailable ->
            "Download the on-device voice model once to generate offline speech."
        else -> null
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = if (progress.active) "IN THE STUDIO" else "NEXT BROADCAST",
                style = MaterialTheme.typography.labelMedium,
                color = AtnRed,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "The Truth with Buck Cannon",
                style = MaterialTheme.typography.headlineLarge,
                color = AtnCream,
            )
            Spacer(Modifier.height(8.dp))
            val description = when {
                stopping -> "Finishing the current request before stopping."
                progress.active -> "Keep the app open while your episode is being made."
                setupMessage != null -> setupMessage
                progress.stage == "Generation stopped" -> "Generation stopped."
                else -> "${settings.showMinutes}-minute episode"
            }
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                color = if (!progress.active && setupMessage != null) AtnAmber else AtnMuted,
            )
            Spacer(Modifier.height(18.dp))

            if (progress.active) {
                LinearProgressIndicator(
                    progress = { progress.percent.coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = AtnRed,
                    trackColor = AtnSurfaceRaised,
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (stopping) "Stopping…" else progress.stage,
                        style = MaterialTheme.typography.titleMedium,
                        color = AtnCream,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${(progress.percent * 100).roundToInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = AtnGreen,
                    )
                }
                if (!stopping && progress.detail.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = progress.detail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = AtnMuted,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = onStop, enabled = !stopping) {
                    Text("Stop generation")
                }
            } else {
                Button(
                    onClick = if (setupMessage == null) onGenerate else onOpenSettings,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AtnRed,
                        contentColor = AtnCream,
                        disabledContainerColor = AtnSurfaceRaised,
                        disabledContentColor = AtnMuted,
                    ),
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (setupMessage == null) "Generate show" else "Open Settings",
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }

            val error = progress.error
            if (error != null) {
                Spacer(Modifier.height(14.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = AtnSurfaceRaised),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "GENERATION FAILED",
                            style = MaterialTheme.typography.labelMedium,
                            color = AtnRed,
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = AtnCream,
                        )
                        TextButton(onClick = onDismissError) {
                            Text("Dismiss", color = AtnMuted)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyStudioCard() {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "No episodes yet.",
                style = MaterialTheme.typography.titleMedium,
                color = AtnCream,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Generate the first show. It will be saved here for offline playback in the car.",
                style = MaterialTheme.typography.bodyMedium,
                color = AtnMuted,
            )
        }
    }
}

@Composable
private fun ShowRow(
    show: GeneratedShow,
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
                    contentDescription = "Play ${show.meta.title}",
                    tint = AtnRed,
                    modifier = Modifier.size(30.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = show.meta.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = AtnCream,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${formatDate(show.meta.createdAt)} · ${formatTime(show.meta.durationMs)}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnMuted,
                )
                Text(
                    text = "${show.meta.segmentCount} segments · ${show.meta.engine}",
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            ConfirmRemoval(
                itemId = show.meta.id,
                title = show.meta.title,
                explanation = "This removes the saved audio and script from this device.",
                onRemove = onDelete,
            ) { ask ->
                IconButton(onClick = ask) {
                    Icon(Icons.Filled.Delete, contentDescription = "Remove ${show.meta.title}", tint = AtnMuted)
                }
            }
        }
    }
}

private fun formatDate(epochMs: Long): String =
    SimpleDateFormat("MMM d · h:mm a", Locale.US).format(Date(epochMs))

@Composable
private fun SettingsScreen(
    settings: AtnSettings,
    message: String?,
    modelState: VoiceModelState,
    onDownloadVoiceModel: () -> Unit,
    onSaveOpenAi: (String, String) -> Unit,
    onSaveAzure: (String, String) -> Unit,
    onEngine: (TtsEngine) -> Unit,
    onCity: (String) -> Unit,
    onExplicit: (Boolean) -> Unit,
    onShowMinutes: (Int) -> Unit,
    onLiveNews: (Boolean) -> Unit,
    onLiveWeather: (Boolean) -> Unit,
    onUseDeviceArea: (Boolean) -> Unit,
    onLiveSports: (Boolean) -> Unit,
    onAutoGenerate: (Boolean) -> Unit,
    onDismissMessage: () -> Unit,
) {
    var openAiKey by remember(settings.openAiKey) { mutableStateOf(settings.openAiKey) }
    var model by remember(settings.openAiModel) { mutableStateOf(settings.openAiModel) }
    var azureKey by remember(settings.azureKey) { mutableStateOf(settings.azureKey) }
    var region by remember(settings.azureRegion) { mutableStateOf(settings.azureRegion) }
    var city by remember(settings.homeCity) { mutableStateOf(settings.homeCity) }
    val locationPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { permissions ->
        onUseDeviceArea(permissions.values.any { it })
    }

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
        if (message != null) {
            item { MessageBanner(message = message, onDismiss = onDismissMessage) }
        }
        item {
            SettingsCard(eyebrow = "SCRIPT ENGINE", title = "OpenAI") {
                var visible by remember { mutableStateOf(false) }
                OutlinedTextField(
                    value = openAiKey,
                    onValueChange = { openAiKey = it },
                    label = { Text("API key") },
                    placeholder = { Text("sk-…") },
                    singleLine = true,
                    visualTransformation = if (visible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    trailingIcon = {
                        IconButton(onClick = { visible = !visible }) {
                            Icon(
                                imageVector = if (visible) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (visible) "Hide key" else "Show key",
                            )
                        }
                    },
                    colors = atnFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = model,
                    onValueChange = { model = it },
                    label = { Text("Model") },
                    singleLine = true,
                    colors = atnFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { onSaveOpenAi(openAiKey, model) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AtnRed,
                        contentColor = AtnCream,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("SAVE OPENAI SETTINGS", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "Used only for scripts. Stored encrypted on this phone.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AtnMuted,
                )
            }
        }
        item {
            SettingsCard(eyebrow = "VOICE", title = "Text to speech") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    EngineChip(
                        label = "On-device",
                        selected = settings.ttsEngine == TtsEngine.DEVICE,
                        onClick = { onEngine(TtsEngine.DEVICE) },
                        modifier = Modifier.weight(1f),
                    )
                    EngineChip(
                        label = "Azure",
                        selected = settings.ttsEngine == TtsEngine.AZURE,
                        onClick = { onEngine(TtsEngine.AZURE) },
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(12.dp))
                Text("ON-DEVICE MODEL", style = MaterialTheme.typography.labelMedium, color = AtnMuted)
                Spacer(Modifier.height(6.dp))
                when {
                    modelState.installed -> {
                        Text(
                            "Kokoro-82M is installed. 92 MB, 38 voices, fully offline.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AtnGreen,
                        )
                    }
                    modelState.downloading -> {
                        Text(
                            if (modelState.progress > 0f) {
                                "Downloading Kokoro-82M… ${(modelState.progress * 100).toInt()}%"
                            } else {
                                "Downloading Kokoro-82M…"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = AtnCream,
                        )
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { modelState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp),
                            color = AtnRed,
                            trackColor = AtnSurfaceRaised,
                        )
                    }
                    else -> {
                        Text(
                            "Release builds download the 92 MB Kokoro-82M weights once. " +
                                "Debug builds bundle them in the APK.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AtnMuted,
                        )
                        if (modelState.error != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                modelState.error,
                                style = MaterialTheme.typography.bodyMedium,
                                color = AtnRed,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        Button(
                            onClick = onDownloadVoiceModel,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AtnSurfaceRaised,
                                contentColor = AtnCream,
                            ),
                            shape = RoundedCornerShape(10.dp),
                        ) {
                            Text("DOWNLOAD VOICE MODEL", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = azureKey,
                    onValueChange = { azureKey = it },
                    label = { Text("Azure Speech key") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    colors = atnFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = region,
                    onValueChange = { region = it },
                    label = { Text("Azure region") },
                    placeholder = { Text("eastus") },
                    singleLine = true,
                    colors = atnFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = { onSaveAzure(azureKey, region) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AtnRed,
                        contentColor = AtnCream,
                    ),
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Text("SAVE AZURE SETTINGS", style = MaterialTheme.typography.labelLarge)
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = if (settings.hasAzure) {
                        "Azure is configured. F0 includes 0.5M neural characters per month."
                    } else {
                        "Azure is optional. On-device Kokoro is free and runs offline."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (settings.hasAzure) AtnGreen else AtnMuted,
                )
            }
        }
        item {
            SettingsCard(eyebrow = "STATION", title = "Show defaults") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = city,
                        onValueChange = { city = it },
                        label = { Text("Home city") },
                        singleLine = true,
                        colors = atnFieldColors(),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { onCity(city) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AtnSurfaceRaised,
                            contentColor = AtnCream,
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Text("SAVE", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("SHOW LENGTH", style = MaterialTheme.typography.labelMedium, color = AtnMuted)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AtnSettings.SHOW_LENGTHS.forEach { minutes ->
                        FilterChip(
                            selected = settings.showMinutes == minutes,
                            onClick = { onShowMinutes(minutes) },
                            label = { Text("$minutes min") },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = AtnSurfaceRaised,
                                labelColor = AtnMuted,
                                selectedContainerColor = AtnRed,
                                selectedLabelColor = AtnCream,
                            ),
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                SettingSwitchRow(
                    title = "Explicit language",
                    description = "Uncensored swearing. No bleeps.",
                    checked = settings.explicitLanguage,
                    onChange = onExplicit,
                )
                SettingSwitchRow(
                    title = "Use phone location",
                    description = "Local news and weather. Daily shows use your last area for up to 24 hours, then use Home city.",
                    checked = settings.useDeviceArea,
                    onChange = { enabled ->
                        if (!enabled) onUseDeviceArea(false)
                        else locationPermissions.launch(
                            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        )
                    },
                )
                SettingSwitchRow(
                    title = "Live weather",
                    description = "Open-Meteo forecast for your area or Home city.",
                    checked = settings.liveWeather,
                    onChange = onLiveWeather,
                )
                SettingSwitchRow(
                    title = "Live scores",
                    description = "ESPN scoreboards for the major leagues.",
                    checked = settings.liveSports,
                    onChange = onLiveSports,
                )
                SettingSwitchRow(
                    title = "Live headlines",
                    description = "Google News RSS, rewritten as commentary.",
                    checked = settings.liveNews,
                    onChange = onLiveNews,
                )
                SettingSwitchRow(
                    title = "Daily episode",
                    description = "Around 6:00 AM when online. Skips days when you've already made a show.",
                    checked = settings.autoGenerate,
                    onChange = onAutoGenerate,
                )
            }
        }
        item {
            SettingsCard(eyebrow = "ABOUT", title = "ATN Radio ${BuildConfig.VERSION_NAME}") {
                Text(
                    "Original satire from The American Truth Network. WKTT audio is never bundled; import your own captures in the Library.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AtnMuted,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "git.breixopd.space/brei-bcb22a9e/atn-radio",
                    style = MaterialTheme.typography.labelMedium,
                    color = AtnAmber,
                )
            }
        }
    }
}

@Composable
private fun SettingsCard(
    eyebrow: String,
    title: String,
    content: @Composable () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurface),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(eyebrow, style = MaterialTheme.typography.labelMedium, color = AtnRed)
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.titleLarge, color = AtnCream)
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun EngineChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        modifier = modifier,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = AtnSurfaceRaised,
            labelColor = AtnMuted,
            selectedContainerColor = AtnRed,
            selectedLabelColor = AtnCream,
        ),
    )
}

@Composable
private fun SettingSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = AtnCream)
            Text(description, style = MaterialTheme.typography.bodyMedium, color = AtnMuted)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AtnCream,
                checkedTrackColor = AtnRed,
                uncheckedThumbColor = AtnMuted,
                uncheckedTrackColor = AtnSurfaceRaised,
            ),
        )
    }
}

@Composable
private fun MessageBanner(message: String, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = AtnSurfaceRaised),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = AtnGreen,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDismiss) {
                Text("OK", color = AtnMuted)
            }
        }
    }
}

@Composable
private fun atnFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = AtnCream,
    unfocusedTextColor = AtnCream,
    focusedBorderColor = AtnRed,
    unfocusedBorderColor = AtnSurfaceRaised,
    focusedLabelColor = AtnCream,
    unfocusedLabelColor = AtnMuted,
    cursorColor = AtnRed,
    focusedContainerColor = AtnSurface,
    unfocusedContainerColor = AtnSurface,
)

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
