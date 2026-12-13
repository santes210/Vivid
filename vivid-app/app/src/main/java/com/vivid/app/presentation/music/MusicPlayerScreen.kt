package com.vivid.app.presentation.music

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.theme.VividSpace
import com.vivid.app.ui.components.VividAsyncImage
import com.vivid.app.ui.components.rememberVividMorph
import com.vivid.app.util.music.MusicFavorites
import com.vivid.app.util.music.MusicHistory
import com.vivid.app.util.music.MusicPlayerManager
import com.vivid.app.util.music.MusicTrackUi
import com.vivid.app.util.music.formatMusicTime
import com.vivid.app.util.music.loadDeviceMusicTracks
import com.vivid.app.util.music.vividLibraryTracks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun hasAudioPermission(context: Context): Boolean {
    val permission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }
    return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}

private fun audioPermissionToRequest(): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Manifest.permission.READ_MEDIA_AUDIO
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

/**
 * Reproductor de música integrado (entrada desde Ajustes → Contenido).
 *
 * Biblioteca doble: tu música del dispositivo (MediaStore, con permiso de
 * audio) y la librería Vivid de assets. La reproducción va por sesión
 * Media3 (notificación del sistema + auriculares), ver MusicSessionService.
 * Todo el tema es el expresivo de la app: formas Vivid, Slider con
 * SliderState (1.5), ToggleButton, ButtonGroup de velocidad e indicadores
 * ondulados.
 */
private enum class DeviceMusicFilter { ALL, LONG, WITH_ARTIST, FAVORITES }

private enum class DeviceMusicSort { TITLE, ARTIST, LONGEST, SHORTEST }

private fun hasKnownArtist(artist: String): Boolean {
    val a = artist.trim()
    return a.isNotBlank() &&
        !a.equals("<unknown>", ignoreCase = true) &&
        !a.equals("unknown", ignoreCase = true)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPlayerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val state by MusicPlayerManager.state.collectAsState()
    val favorites by MusicFavorites.favorites.collectAsState()
    val recentIds by MusicHistory.recentIds.collectAsState()
    val sleepEndsAt by MusicPlayerManager.sleepTimerEndsAtMs.collectAsState()

    LaunchedEffect(Unit) { MusicPlayerManager.init(context) }

    var permissionGranted by remember { mutableStateOf(hasAudioPermission(context)) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { permissionGranted = hasAudioPermission(context) }

    var deviceTracks by remember { mutableStateOf<List<MusicTrackUi>>(emptyList()) }
    var loadingDevice by remember { mutableStateOf(false) }
    LaunchedEffect(permissionGranted) {
        if (permissionGranted) {
            loadingDevice = true
            try {
                deviceTracks = withContext(Dispatchers.IO) { loadDeviceMusicTracks(context) }
            } catch (_: Exception) {
                deviceTracks = emptyList()
            } finally {
                loadingDevice = false
            }
        } else {
            deviceTracks = emptyList()
            loadingDevice = false
        }
    }

    var query by remember { mutableStateOf("") }
    var queue by remember { mutableStateOf<List<MusicTrackUi>>(emptyList()) }
    var deviceFilter by remember { mutableStateOf(DeviceMusicFilter.ALL) }
    var deviceSort by remember { mutableStateOf(DeviceMusicSort.TITLE) }

    fun filtered(tracks: List<MusicTrackUi>): List<MusicTrackUi> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return tracks
        return tracks.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q)
        }
    }

    val visibleDevice = remember(deviceTracks, query, deviceFilter, deviceSort, favorites) {
        val searched = filtered(deviceTracks)
        val byRule = when (deviceFilter) {
            DeviceMusicFilter.ALL -> searched
            DeviceMusicFilter.LONG -> searched.filter { it.durationMs > 60_000 }
            DeviceMusicFilter.WITH_ARTIST -> searched.filter { hasKnownArtist(it.artist) }
            DeviceMusicFilter.FAVORITES -> searched.filter { it.id in favorites }
        }
        when (deviceSort) {
            DeviceMusicSort.TITLE -> byRule.sortedBy { it.title.lowercase() }
            DeviceMusicSort.ARTIST -> byRule.sortedWith(
                compareBy({ it.artist.lowercase() }, { it.title.lowercase() })
            )
            DeviceMusicSort.LONGEST -> byRule.sortedByDescending { it.durationMs }
            DeviceMusicSort.SHORTEST -> byRule.sortedBy { it.durationMs }
        }
    }
    val deviceTotalMs = remember(deviceTracks) { deviceTracks.sumOf { it.durationMs } }
    val visibleVivid = remember(query, deviceFilter, favorites) {
        val searched = filtered(vividLibraryTracks())
        if (deviceFilter == DeviceMusicFilter.FAVORITES) {
            searched.filter { it.id in favorites }
        } else {
            searched
        }
    }
    val allTracksById = remember(deviceTracks) {
        (deviceTracks + vividLibraryTracks()).associateBy { it.id }
    }
    val historyTracks = remember(recentIds, allTracksById) {
        recentIds.mapNotNull { allTracksById[it] }.take(10)
    }
    val currentTrack = queue.getOrNull(state.index)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Reproductor de música", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                }
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(VividSpace.m),
            verticalArrangement = Arrangement.spacedBy(VividSpace.m)
        ) {
            // ── Ahora suena ──
            item {
                val morphProgress by animateFloatAsState(
                    targetValue = if (state.isPlaying) 1f else 0f,
                    label = "musicArtworkMorph"
                )
                val artworkShape = rememberVividMorph(
                    start = VividMaterialShapes.MorphResting,
                    end = VividMaterialShapes.MorphPressed,
                    progress = morphProgress
                )
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(220.dp)
                            .clip(artworkShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        val artworkModel: Any? = currentTrack?.artworkUri
                        if (artworkModel != null) {
                            VividAsyncImage(
                                model = artworkModel,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize(),
                                cacheKey = artworkModel.toString()
                            )
                        } else {
                            Icon(
                                Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(84.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(VividSpace.m))
                    Text(
                        text = state.title.ifBlank { currentTrack?.title ?: "Nada sonando todavía" },
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = state.artist.ifBlank { currentTrack?.artist ?: "Elige una canción de tu biblioteca" },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Spacer(Modifier.height(VividSpace.s))
                    if (state.isBuffering) {
                        LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(VividSpace.xxs))
                    }

                    val sliderState = rememberSliderState(
                        value = 0f,
                        trackRange = 0f..1f
                    )
                    var scrubbing by remember { mutableStateOf(false) }
                    LaunchedEffect(state.positionMs, state.durationMs) {
                        if (!scrubbing && state.durationMs > 0) {
                            sliderState.value =
                                (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                        }
                    }
                    Slider(
                        state = sliderState,
                        onValueChange = { sliderState.value = it; scrubbing = true },
                        onValueChangeFinished = {
                            scrubbing = false
                            MusicPlayerManager.seekTo(
                                context,
                                (sliderState.value * state.durationMs).toLong()
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = state.durationMs > 0
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            formatMusicTime(
                                if (scrubbing) (sliderState.value * state.durationMs).toLong()
                                else state.positionMs
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            formatMusicTime(state.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Spacer(Modifier.height(VividSpace.xs))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VividSpace.s)
                    ) {
                        ToggleButton(
                            checked = state.shuffleEnabled,
                            onCheckedChange = { MusicPlayerManager.setShuffle(context, it) }
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = "Aleatorio")
                        }
                        IconButton(onClick = { MusicPlayerManager.previous(context) }) {
                            Icon(Icons.Default.SkipPrevious, contentDescription = "Anterior", modifier = Modifier.size(32.dp))
                        }
                        FilledIconButton(
                            onClick = { MusicPlayerManager.togglePlayPause(context) },
                            modifier = Modifier.size(72.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (state.isPlaying) "Pausar" else "Reproducir",
                                modifier = Modifier.size(36.dp)
                            )
                        }
                        IconButton(onClick = { MusicPlayerManager.next(context) }) {
                            Icon(Icons.Default.SkipNext, contentDescription = "Siguiente", modifier = Modifier.size(32.dp))
                        }
                        ToggleButton(
                            checked = state.repeatMode != androidx.media3.common.Player.REPEAT_MODE_OFF,
                            onCheckedChange = { MusicPlayerManager.cycleRepeat(context) }
                        ) {
                            Icon(
                                if (state.repeatMode == androidx.media3.common.Player.REPEAT_MODE_ONE) {
                                    Icons.Default.RepeatOne
                                } else {
                                    Icons.Default.Repeat
                                },
                                contentDescription = "Repetir"
                            )
                        }
                    }

                    Spacer(Modifier.height(VividSpace.s))
                    ButtonGroup(
                        modifier = Modifier.fillMaxWidth(0.8f),
                        overflowIndicator = {}
                    ) {
                        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { speed ->
                            toggleableItem(
                                weight = 1f,
                                checked = state.playbackSpeed == speed,
                                onCheckedChange = { MusicPlayerManager.setPlaybackSpeed(context, speed) },
                                label = "${speed}×",
                                icon = { Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(16.dp)) }
                            )
                        }
                    }

                    Spacer(Modifier.height(VividSpace.xs))
                    var showTimerMenu by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(onClick = { showTimerMenu = true }) {
                            Icon(Icons.Default.Timer, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(VividSpace.xxs))
                            Text(
                                if (sleepEndsAt > 0) {
                                    val remainingMin = kotlin.math.ceil(
                                        (sleepEndsAt - System.currentTimeMillis()).coerceAtLeast(0) / 60000.0
                                    ).toInt()
                                    "Apagado en $remainingMin min"
                                } else {
                                    "Temporizador"
                                }
                            )
                        }
                        DropdownMenu(expanded = showTimerMenu, onDismissRequest = { showTimerMenu = false }) {
                            listOf(15, 30, 45, 60).forEach { minutes ->
                                DropdownMenuItem(
                                    text = { Text("$minutes minutos") },
                                    onClick = {
                                        MusicPlayerManager.setSleepTimer(context, minutes)
                                        showTimerMenu = false
                                    }
                                )
                            }
                            if (sleepEndsAt > 0) {
                                DropdownMenuItem(
                                    text = { Text("Quitar temporizador") },
                                    onClick = {
                                        MusicPlayerManager.setSleepTimer(context, 0)
                                        showTimerMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // ── A continuación (cola actual) ──
            if (queue.isNotEmpty()) {
                item {
                    Text(
                        "A continuación · ${queue.size}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                itemsIndexed(queue, key = { _, track -> "queue_${track.id}" }) { index, track ->
                    MusicTrackRow(
                        track = track,
                        isCurrent = state.index == index,
                        isPlaying = state.index == index && state.isPlaying,
                        isFavorite = track.id in favorites,
                        onClick = { MusicPlayerManager.jumpTo(context, index) }
                    )
                }
            }

            // ── Buscador ──
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    shape = VividExpressiveShapes.SearchBar,
                    placeholder = { Text("Buscar en tu música…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Limpiar búsqueda")
                            }
                        }
                    },
                    singleLine = true
                )
            }

            // ── Permiso de audio del dispositivo ──
            if (!permissionGranted) {
                item {
                    Surface(
                        shape = VividExpressiveShapes.MediumCard,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(VividSpace.m),
                            verticalArrangement = Arrangement.spacedBy(VividSpace.xs)
                        ) {
                            Text(
                                "Escucha tu música del dispositivo",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                            )
                            Text(
                                "Vivid lee solo los archivos de audio de tu teléfono (título, artista y duración) para reproducirlos aquí. Nada se sube a la nube.",
                                style = MaterialTheme.typography.bodySmall
                            )
                            FilledTonalButton(
                                onClick = { permissionLauncher.launch(audioPermissionToRequest()) }
                            ) {
                                Text("Permitir acceso a la música")
                            }
                        }
                    }
                }
            }

            // ── Recientes ──
            if (historyTracks.isNotEmpty() && query.isEmpty() && deviceFilter == DeviceMusicFilter.ALL) {
                item {
                    Text(
                        "Recientes",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                itemsIndexed(historyTracks, key = { _, track -> "hist_${track.id}" }) { index, track ->
                    MusicTrackRow(
                        track = track,
                        isCurrent = currentTrack?.id == track.id,
                        isPlaying = currentTrack?.id == track.id && state.isPlaying,
                        isFavorite = track.id in favorites,
                        onClick = {
                            queue = historyTracks
                            MusicPlayerManager.playQueue(context, historyTracks, index)
                        }
                    )
                }
            }

            if (loadingDevice) {
                item { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
            }

            // ── Tu música (dispositivo) ──
            if (permissionGranted && visibleDevice.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                        Text(
                            "Tu música · ${deviceTracks.size}",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                        )
                        Text(
                            "${visibleDevice.size} canciones · ${formatMusicTime(deviceTotalMs)} en total",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                            FilledTonalButton(onClick = {
                                queue = visibleDevice
                                MusicPlayerManager.playQueue(context, visibleDevice, 0)
                            }) {
                                Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(VividSpace.xxs))
                                Text("Reproducir todo")
                            }
                            OutlinedButton(onClick = {
                                queue = visibleDevice
                                MusicPlayerManager.playQueue(
                                    context, visibleDevice, visibleDevice.indices.random(), shuffle = true
                                )
                            }) {
                                Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(VividSpace.xxs))
                                Text("Aleatorio")
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                            item {
                                FilterChip(
                                    selected = deviceFilter == DeviceMusicFilter.ALL,
                                    onClick = { deviceFilter = DeviceMusicFilter.ALL },
                                    label = { Text("Todas") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = deviceFilter == DeviceMusicFilter.LONG,
                                    onClick = { deviceFilter = DeviceMusicFilter.LONG },
                                    label = { Text("Más de 1 min") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = deviceFilter == DeviceMusicFilter.WITH_ARTIST,
                                    onClick = { deviceFilter = DeviceMusicFilter.WITH_ARTIST },
                                    label = { Text("Con autor") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = deviceFilter == DeviceMusicFilter.FAVORITES,
                                    onClick = { deviceFilter = DeviceMusicFilter.FAVORITES },
                                    label = { Text("Favoritas") }
                                )
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                            item {
                                FilterChip(
                                    selected = deviceSort == DeviceMusicSort.TITLE,
                                    onClick = { deviceSort = DeviceMusicSort.TITLE },
                                    label = { Text("Título") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = deviceSort == DeviceMusicSort.ARTIST,
                                    onClick = { deviceSort = DeviceMusicSort.ARTIST },
                                    label = { Text("Artista") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = deviceSort == DeviceMusicSort.LONGEST,
                                    onClick = { deviceSort = DeviceMusicSort.LONGEST },
                                    label = { Text("Más largas") }
                                )
                            }
                            item {
                                FilterChip(
                                    selected = deviceSort == DeviceMusicSort.SHORTEST,
                                    onClick = { deviceSort = DeviceMusicSort.SHORTEST },
                                    label = { Text("Más cortas") }
                                )
                            }
                        }
                    }
                }
                itemsIndexed(visibleDevice, key = { _, track -> track.id }) { index, track ->
                    val isCurrent = currentTrack?.id == track.id && queue == visibleDevice
                    MusicTrackRow(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && state.isPlaying,
                        isFavorite = track.id in favorites,
                        onClick = {
                            queue = visibleDevice
                            MusicPlayerManager.playQueue(context, visibleDevice, index)
                        }
                    )
                }
            } else if (permissionGranted && !loadingDevice) {
                item {
                    Text(
                        if (deviceTracks.isEmpty()) {
                            "No se encontró música en este dispositivo."
                        } else {
                            "Ninguna canción coincide con la búsqueda o el filtro actual."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ── Librería Vivid ──
            if (visibleVivid.isNotEmpty()) {
                item {
                    Text(
                        "Librería Vivid · ${vividLibraryTracks().size}",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    )
                }
                itemsIndexed(visibleVivid, key = { _, track -> track.id }) { index, track ->
                    val isCurrent = currentTrack?.id == track.id && queue == visibleVivid
                    MusicTrackRow(
                        track = track,
                        isCurrent = isCurrent,
                        isPlaying = isCurrent && state.isPlaying,
                        isFavorite = track.id in favorites,
                        onClick = {
                            queue = visibleVivid
                            MusicPlayerManager.playQueue(context, visibleVivid, index)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun MusicTrackRow(
    track: MusicTrackUi,
    isCurrent: Boolean,
    isPlaying: Boolean,
    isFavorite: Boolean = false,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(VividExpressiveShapes.MediumCard)
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else Color.Transparent
            )
            .clickable(onClick = onClick)
            .padding(VividSpace.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(VividExpressiveShapes.SmallCard)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            VividAsyncImage(
                model = track.artworkUri,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                cacheKey = track.artworkUri?.toString()
            )
            if (track.artworkUri == null) {
                Icon(
                    Icons.Default.MusicNote,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.width(VividSpace.s))
        Column(Modifier.weight(1f)) {
            Text(
                track.title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold
                ),
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                listOf(track.artist, track.album).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        IconButton(onClick = { MusicFavorites.toggle(context, track.id) }) {
            Icon(
                if (isFavorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                contentDescription = if (isFavorite) "Quitar de favoritas" else "Marcar favorita",
                tint = if (isFavorite) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (isCurrent && isPlaying) {
            LoadingIndicator(
                modifier = Modifier.size(28.dp),
                polygons = VividMaterialShapes.LoadingSequence
            )
        } else {
            Text(
                formatMusicTime(track.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * Miniplayer global: aparece sobre la barra inferior cuando hay una pista
 * cargada (salvo en el propio reproductor y en pantallas inmersivas).
 * Tocar abre el reproductor completo.
 */
@Composable
internal fun MiniMusicPlayerBar(
    onOpenPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val state by MusicPlayerManager.state.collectAsState()
    if (!state.hasMedia) return

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        tonalElevation = 3.dp,
        shape = VividExpressiveShapes.MediumCard,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = VividSpace.s, vertical = VividSpace.xxs)
            .clickable(onClick = onOpenPlayer)
    ) {
        Column {
        Row(
            modifier = Modifier.padding(horizontal = VividSpace.s, vertical = VividSpace.xs),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                if (state.isPlaying) {
                    LoadingIndicator(
                        modifier = Modifier.size(24.dp),
                        polygons = VividMaterialShapes.LoadingSequence
                    )
                } else {
                    Icon(
                        Icons.Default.MusicNote,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
            Spacer(Modifier.width(VividSpace.s))
            Column(Modifier.weight(1f)) {
                Text(
                    state.title.ifBlank { "Sin título" },
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    state.artist,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = { MusicPlayerManager.togglePlayPause(context) }) {
                Icon(
                    if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pausar" else "Reproducir"
                )
            }
            IconButton(onClick = { MusicPlayerManager.next(context) }) {
                Icon(Icons.Default.SkipNext, contentDescription = "Siguiente")
            }
            IconButton(onClick = { MusicPlayerManager.stopAndClear(context) }) {
                Icon(Icons.Default.Close, contentDescription = "Detener")
            }
        }
        // Onda de progreso (M3 Expressive): cuánto lleva de la canción, en
        // vez de una barra lineal clásica. Determinada por posición/duración.
        LinearWavyProgressIndicator(
            progress = {
                if (state.durationMs > 0) {
                    (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f)
                } else {
                    0f
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VividSpace.s),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
        )
        }
    }
}
