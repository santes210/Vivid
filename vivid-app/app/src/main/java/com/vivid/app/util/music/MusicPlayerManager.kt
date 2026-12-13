package com.vivid.app.util.music

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.media.MediaMetadataRetriever
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.vivid.app.presentation.create.MusicCatalog
import com.vivid.app.presentation.create.MusicTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Modelo de pista para el reproductor: unifica los temas de la librería
 * Vivid (assets) y la música local del dispositivo (MediaStore).
 */
data class MusicTrackUi(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val mediaUri: Uri,
    val artworkUri: Uri? = null,
    val isAsset: Boolean = false,
    // Ruta real del archivo (DATA de MediaStore): para enriquecer metadatos/portada.
    val dataPath: String = ""
) {
    /**
     * URI realmente reproducible: los temas del APK vienen como asset://…
     * (esquema que ExoPlayer no entiende) y se copian una vez a cacheDir
     * para reproducirlos como archivo normal.
     */
    fun playableUri(context: Context?): Uri {
        if (mediaUri.scheme != "asset" || context == null) return mediaUri
        val assetPath = mediaUri.path?.removePrefix("/") ?: return mediaUri
        val file = java.io.File(context.cacheDir, "music_assets/${assetPath.substringAfterLast('/')}")
        runCatching {
            if (!file.exists() || file.length() == 0L) {
                file.parentFile?.mkdirs()
                context.assets.open(assetPath).use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
        return if (file.exists() && file.length() > 0) Uri.fromFile(file) else mediaUri
    }

    fun toMediaItem(context: Context? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setUri(playableUri(context))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(artist)
                    .setAlbumTitle(album)
                    .setArtworkUri(artworkUri)
                    .build()
            )
            .build()
}

/** "m:ss" para duraciones de pista/progreso. */
fun formatMusicTime(ms: Long): String {
    if (ms <= 0L) return "0:00"
    val totalSec = ms / 1000
    val minutes = totalSec / 60
    val seconds = totalSec % 60
    return if (minutes >= 60) {
        val hours = minutes / 60
        val mins = minutes % 60
        "%d:%02d:%02d".format(hours, mins, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

private fun parseDurationLabel(label: String): Long {
    val parts = label.split(":")
    if (parts.size != 2) return 0L
    val minutes = parts[0].toLongOrNull() ?: return 0L
    val seconds = parts[1].toLongOrNull() ?: return 0L
    return (minutes * 60 + seconds) * 1000L
}

/** Temas de la librería Vivid (assets empaquetados), como pistas reproducibles. */
fun vividLibraryTracks(): List<MusicTrackUi> =
    MusicCatalog.demoTracks.map { track: MusicTrack ->
        MusicTrackUi(
            id = "asset_${track.id}",
            title = track.title,
            artist = track.artist,
            album = track.mood,
            durationMs = parseDurationLabel(track.durationLabel),
            mediaUri = Uri.parse("asset://${track.assetFile}"),
            isAsset = true
        )
    }

/**
 * Música local del dispositivo (requiere permiso de audio concedido):
 * MediaStore de todos los volúmenes sin filtro IS_MUSIC + barrido de
 * carpetas habituales, enriquecida con metadatos/portada del propio
 * archivo y filtrada a canciones reales (>1 min, o cortas con autor).
 * Devuelve vacío si no hay permiso o no hay canciones.
 */
private fun isKnownArtist(artist: String): Boolean {
    val a = artist.trim()
    return a.isNotBlank() &&
        !a.equals("<unknown>", ignoreCase = true) &&
        !a.equals("unknown", ignoreCase = true) &&
        !a.equals("null", ignoreCase = true)
}

/** Canción "de verdad" para la biblioteca: >1 minuto, o corta pero con autor. */
private fun isRealSong(durationMs: Long, artist: String): Boolean =
    durationMs > 60_000L || (durationMs > 0L && isKnownArtist(artist))

private fun enrichFromFile(context: Context, track: MusicTrackUi): MusicTrackUi {
    val path = track.dataPath
    if (path.isBlank()) return track
    var title = track.title
    var artist = track.artist
    var album = track.album
    var duration = track.durationMs
    var artwork = track.artworkUri
    val retriever = MediaMetadataRetriever()
    try {
        retriever.setDataSource(path)
        if (title.isBlank() || title == "Sin título") {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?.takeIf { it.isNotBlank() }?.let { title = it }
        }
        if (!isKnownArtist(artist)) {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?.takeIf { isKnownArtist(it) }?.let { artist = it }
        }
        if (album.isBlank()) {
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?.takeIf { it.isNotBlank() }?.let { album = it }
        }
        if (duration <= 0L) {
            duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: duration
        }
        if (artwork == null) {
            val picture = retriever.embeddedPicture
            if (picture != null && picture.isNotEmpty()) {
                val artDir = java.io.File(context.cacheDir, "music_art").apply { mkdirs() }
                val artFile = java.io.File(artDir, "${track.id}.jpg")
                if (!artFile.exists()) artFile.writeBytes(picture)
                artwork = Uri.fromFile(artFile)
            }
        }
    } catch (_: Exception) {
        // Archivo no legible directamente (scoped storage): se conserva lo de MediaStore.
    } finally {
        runCatching { retriever.release() }
    }
    return track.copy(
        title = title,
        artist = artist,
        album = album,
        durationMs = duration,
        artworkUri = artwork
    )
}

/**
 * Busca la música del dispositivo en TODOS los sitios razonables:
 *  1. MediaStore de cada volumen (almacenamiento primario + tarjeta SD),
 *     sin filtrar por IS_MUSIC: entran descargas, podcasts y grabaciones
 *     indexadas como audio aunque no sean "música".
 *  2. Barrido de las carpetas habituales (Music, Download, Podcasts,
 *     Audiobooks, Ringtones) con resolución de su content:// en MediaStore.
 * Después enriquece autor/portada desde el propio archivo cuando falta y
 * aplica la regla de biblioteca: duración > 1 minuto, o corta con autor.
 */
suspend fun loadDeviceMusicTracks(context: Context): List<MusicTrackUi> =
    withContext(Dispatchers.IO) {
        val byPath = linkedMapOf<String, MusicTrackUi>()

        fun upsert(track: MusicTrackUi) {
            val key = track.dataPath.ifBlank { track.mediaUri.toString() }
            val previous = byPath[key]
            val richer = previous == null ||
                (previous.artworkUri == null && track.artworkUri != null) ||
                (!isKnownArtist(previous.artist) && isKnownArtist(track.artist))
            if (richer) byPath[key] = track
        }

        // 1) MediaStore en todos los volúmenes + colección interna
        val collections = mutableListOf<Uri>()
        try {
            // getVolumeList es @SystemApi en el jar público; la vía pública
            // equivalente es getExternalVolumeNames (API 30+).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                for (volumeName in MediaStore.getExternalVolumeNames(context)) {
                    runCatching { collections += MediaStore.Audio.Media.getContentUri(volumeName) }
                }
            }
        } catch (_: Exception) {
        }
        collections += MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        runCatching { collections += MediaStore.Audio.Media.INTERNAL_CONTENT_URI }

        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DATA
        )
        for (collection in collections.distinct()) {
            try {
                context.contentResolver.query(
                    collection,
                    projection,
                    "${MediaStore.Audio.Media.MIME_TYPE} LIKE ?",
                    arrayOf("audio/%"),
                    "${MediaStore.Audio.Media.TITLE} ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                    val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                    val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    while (cursor.moveToNext()) {
                        val audioId = cursor.getLong(idCol)
                        val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else 0L
                        val dataPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                        upsert(
                            MusicTrackUi(
                                id = "device_$audioId",
                                title = cursor.getString(titleCol).orEmpty()
                                    .ifBlank { dataPath.substringAfterLast('/').substringBeforeLast('.') }
                                    .ifBlank { "Sin título" },
                                artist = cursor.getString(artistCol).orEmpty(),
                                album = if (albumCol >= 0) cursor.getString(albumCol).orEmpty() else "",
                                durationMs = cursor.getLong(durationCol),
                                mediaUri = Uri.withAppendedPath(collection, audioId.toString()),
                                artworkUri = if (albumId > 0) {
                                    Uri.withAppendedPath(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumId.toString())
                                        .buildUpon().appendPath("artwork").build()
                                } else {
                                    null
                                },
                                dataPath = dataPath
                            )
                        )
                    }
                }
            } catch (_: Exception) {
                // Volumen sin permiso o sin índice: se sigue con el resto.
            }
        }

        // 2) Barrido de carpetas habituales (archivos que MediaStore no indexó como música)
        val audioExtensions = setOf("mp3", "m4a", "ogg", "oga", "flac", "wav", "aac", "opus")
        val folderPaths = listOfNotNull(
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).absolutePath }.getOrNull(),
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath }.getOrNull(),
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PODCASTS).absolutePath }.getOrNull(),
            "/storage/emulated/0/Music",
            "/storage/emulated/0/Download",
            "/storage/emulated/0/Podcasts",
            "/storage/emulated/0/Audiobooks",
            "/storage/emulated/0/Ringtones"
        ).distinct()
        for (folderPath in folderPaths) {
            val dir = java.io.File(folderPath)
            if (!dir.isDirectory) continue
            val files = runCatching {
                dir.walkTopDown()
                    .maxDepth(3)
                    .filter { it.isFile && it.extension.lowercase() in audioExtensions }
                    .toList()
            }.getOrDefault(emptyList())
            // Búsqueda por lotes en MediaStore (una query por cada 200
            // rutas) en vez de una query por archivo.
            val unresolved = files.filter { !byPath.containsKey(it.absolutePath) }
            val uriByPath = mutableMapOf<String, Uri>()
            unresolved.chunked(200).forEach { chunk ->
                runCatching {
                    val placeholders = chunk.joinToString(",") { "?" }
                    context.contentResolver.query(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DATA),
                        "${MediaStore.Audio.Media.DATA} IN ($placeholders)",
                        chunk.map { it.absolutePath }.toTypedArray(),
                        null
                    )?.use { cursor ->
                        val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                        val dataCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                        while (cursor.moveToNext()) {
                            uriByPath[cursor.getString(dataCol)] =
                                Uri.withAppendedPath(
                                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                                    cursor.getLong(idCol).toString()
                                )
                        }
                    }
                }
            }
            for (file in unresolved) {
                byPath[file.absolutePath] = MusicTrackUi(
                    id = "file_${file.absolutePath.hashCode()}",
                    title = file.name.substringBeforeLast("."),
                    artist = "",
                    album = "",
                    durationMs = 0L,
                    mediaUri = uriByPath[file.absolutePath] ?: Uri.fromFile(file),
                    dataPath = file.absolutePath
                )
            }
        }

        // 3) Enriquecer SOLO metadatos faltantes (la portada ya viene por
        // ALBUM_ID en la mayoría) y en paralelo: abrir el retriever por cada
        // canción en serie hacía el escaneo eterno en bibliotecas grandes.
        val enriched = coroutineScope {
            byPath.values.chunked(8).flatMap { chunk ->
                chunk.map { track ->
                    async(Dispatchers.IO) {
                        val needsMetadata = !isKnownArtist(track.artist) || track.durationMs <= 0L
                        if (needsMetadata) enrichFromFile(context, track) else track
                    }
                }.awaitAll()
            }
        }

        // 4) Regla de biblioteca + orden alfabético estable
        enriched
            .filter { isRealSong(it.durationMs, it.artist) }
            .sortedBy { it.title.lowercase() }
    }

/**
 * Controlador singleton del reproductor (sesión Media3).
 *
 * Se conecta de forma perezosa al primer uso (al abrir el reproductor o al
 * pulsar play); las acciones solicitadas antes de conectar quedan encoladas
 * en [pendingAction] y se aplican al conectar. Expone estado como
 * StateFlow para que la pantalla y el miniplayer se recomposan solos.
 */
object MusicPlayerManager {

    data class UiState(
        val hasMedia: Boolean = false,
        val isPlaying: Boolean = false,
        val isBuffering: Boolean = false,
        val index: Int = -1,
        val title: String = "",
        val artist: String = "",
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val shuffleEnabled: Boolean = false,
        val repeatMode: Int = Player.REPEAT_MODE_OFF,
        val playbackSpeed: Float = 1f
    )

    val state = MutableStateFlow(UiState())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var connecting = false
    private var pendingAction: ((MediaController) -> Unit)? = null
    private var appContext: Context? = null

    /** Fin del temporizador de apagado (epoch ms, 0 = desactivado). */
    val sleepTimerEndsAtMs = MutableStateFlow(0L)
    private var sleepJob: kotlinx.coroutines.Job? = null

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
        MusicFavorites.init(appCtx)
        MusicHistory.init(appCtx)
        if (controller != null || connecting) return
        connecting = true
        try {
            val token = SessionToken(appCtx, ComponentName(appCtx, MusicSessionService::class.java))
            val future = MediaController.Builder(appCtx, token).buildAsync()
            future.addListener(
                {
                    connecting = false
                    controller = try {
                        future.get()
                    } catch (_: Exception) {
                        null
                    }
                    val ready = controller
                    if (ready != null) {
                        ready.addListener(ControllerListener())
                        syncFromController()
                        pendingAction?.invoke(ready)
                    }
                    pendingAction = null
                },
                ContextCompat.getMainExecutor(appCtx)
            )
        } catch (_: Exception) {
            connecting = false
        }
        scope.launch {
            while (true) {
                delay(500)
                val ctl = controller ?: continue
                if (ctl.isPlaying) {
                    val duration = ctl.duration.takeIf { it != C.TIME_UNSET } ?: 0L
                    state.value = state.value.copy(
                        positionMs = ctl.currentPosition,
                        durationMs = duration
                    )
                }
            }
        }
    }

    private fun withController(context: Context, action: (MediaController) -> Unit) {
        init(context)
        val ctl = controller
        if (ctl != null) {
            action(ctl)
        } else {
            pendingAction = action
        }
    }

    fun playQueue(
        context: Context,
        tracks: List<MusicTrackUi>,
        startIndex: Int,
        shuffle: Boolean = false
    ) {
        if (tracks.isEmpty()) return
        val items = tracks.map { it.toMediaItem(context) }
        val start = startIndex.coerceIn(0, items.lastIndex)
        withController(context) { ctl ->
            ctl.setMediaItems(items)
            ctl.shuffleModeEnabled = shuffle
            ctl.seekToDefaultPosition(start)
            ctl.prepare()
            ctl.play()
            syncFromController()
            MusicHistory.record(context, tracks[start].id)
        }
    }

    /** Salta a una posición de la cola actual (sección "A continuación"). */
    fun jumpTo(context: Context, index: Int) = withController(context) { ctl ->
        if (index in 0 until ctl.mediaItemCount) {
            ctl.seekToDefaultPosition(index)
            ctl.play()
        }
    }

    /** Temporizador de apagado: pausa al llegar a cero (0 = quitar). */
    fun setSleepTimer(context: Context, minutes: Int) {
        init(context)
        sleepJob?.cancel()
        sleepJob = null
        if (minutes <= 0) {
            sleepTimerEndsAtMs.value = 0L
            return
        }
        val endsAt = System.currentTimeMillis() + minutes * 60_000L
        sleepTimerEndsAtMs.value = endsAt
        sleepJob = scope.launch {
            delay(minutes * 60_000L)
            controller?.pause()
            sleepTimerEndsAtMs.value = 0L
        }
    }

    fun togglePlayPause(context: Context) {
        withController(context) { ctl ->
            if (ctl.isPlaying) ctl.pause() else ctl.play()
        }
    }

    fun next(context: Context) = withController(context) { it.seekToNextMediaItem() }

    fun previous(context: Context) = withController(context) { it.seekToPreviousMediaItem() }

    fun seekTo(context: Context, positionMs: Long) =
        withController(context) { it.seekTo(positionMs.coerceAtLeast(0)) }

    fun setShuffle(context: Context, enabled: Boolean) = withController(context) {
        // Media3 1.11: el shuffle es booleano (shuffleModeEnabled).
        it.shuffleModeEnabled = enabled
    }

    fun cycleRepeat(context: Context) = withController(context) {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun setPlaybackSpeed(context: Context, speed: Float) =
        withController(context) { it.setPlaybackSpeed(speed) }

    fun stopAndClear(context: Context) = withController(context) { ctl ->
        ctl.stop()
        ctl.clearMediaItems()
        state.value = UiState()
    }

    private fun syncFromController() {
        val ctl = controller ?: return
        val metadata = ctl.mediaMetadata
        val duration = ctl.duration.takeIf { it != C.TIME_UNSET } ?: 0L
        state.value = UiState(
            hasMedia = ctl.mediaItemCount > 0,
            isPlaying = ctl.isPlaying,
            isBuffering = ctl.playbackState == Player.STATE_BUFFERING,
            index = ctl.currentMediaItemIndex,
            title = metadata.title?.toString().orEmpty(),
            artist = metadata.artist?.toString().orEmpty(),
            positionMs = ctl.currentPosition,
            durationMs = duration,
            shuffleEnabled = ctl.shuffleModeEnabled,
            repeatMode = ctl.repeatMode,
            playbackSpeed = ctl.playbackParameters.speed
        )
    }

    private class ControllerListener : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) = MusicPlayerManager.syncFromController()
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            MusicPlayerManager.syncFromController()
            // Historial para la sección "Recientes" (mediaId = MusicTrackUi.id).
            mediaItem?.mediaId?.takeIf { it.isNotBlank() }?.let { playedId ->
                MusicPlayerManager.appContext?.let { ctx -> MusicHistory.record(ctx, playedId) }
            }
        }
        override fun onPlaybackStateChanged(playbackState: Int) = MusicPlayerManager.syncFromController()
        override fun onRepeatModeChanged(repeatMode: Int) = MusicPlayerManager.syncFromController()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = MusicPlayerManager.syncFromController()
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) =
            MusicPlayerManager.syncFromController()
    }
}

/** Favoritos del reproductor (ids de MusicTrackUi), persistidos en el dispositivo. */
object MusicFavorites {
    private const val PREFS = "music_favorites"
    private const val KEY = "favorite_ids"

    val favorites = MutableStateFlow<Set<String>>(emptySet())

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        favorites.value = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getStringSet(KEY, emptySet()).orEmpty().toSet()
    }

    fun toggle(context: Context, trackId: String) {
        init(context)
        val next = if (trackId in favorites.value) favorites.value - trackId
        else favorites.value + trackId
        favorites.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putStringSet(KEY, next).apply()
    }

    fun isFavorite(trackId: String): Boolean = trackId in favorites.value
}

/** Historial reciente (ids en orden, más reciente primero, máximo 20). */
object MusicHistory {
    private const val PREFS = "music_history"
    private const val KEY = "recent_ids"
    private const val MAX = 20

    val recentIds = MutableStateFlow<List<String>>(emptyList())

    @Volatile
    private var loaded = false

    fun init(context: Context) {
        if (loaded) return
        loaded = true
        val raw = context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY, "")
            .orEmpty()
        recentIds.value = raw.split(",").filter { it.isNotBlank() }
    }

    fun record(context: Context, trackId: String) {
        init(context)
        val next = (listOf(trackId) + recentIds.value.filter { it != trackId }).take(MAX)
        recentIds.value = next
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY, next.joinToString(",")).apply()
    }
}
