package com.vivid.app.util.music

import android.content.ComponentName
import android.content.Context
import android.net.Uri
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
    val isAsset: Boolean = false
) {
    fun toMediaItem(): MediaItem =
        MediaItem.Builder()
            .setUri(mediaUri)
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
 * Música local del dispositivo vía MediaStore (requiere permiso de audio
 * concedido: READ_MEDIA_AUDIO en API 33+, READ_EXTERNAL_STORAGE antes).
 * Devuelve vacío si no hay permiso o no hay canciones.
 */
suspend fun loadDeviceMusicTracks(context: Context): List<MusicTrackUi> =
    withContext(Dispatchers.IO) {
        val tracks = mutableListOf<MusicTrackUi>()
        try {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.ALBUM_ID
            )
            context.contentResolver.query(
                collection,
                projection,
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durationCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                while (cursor.moveToNext()) {
                    val audioId = cursor.getLong(idCol)
                    val albumId = cursor.getLong(albumIdCol)
                    tracks += MusicTrackUi(
                        id = "device_$audioId",
                        title = cursor.getString(titleCol).orEmpty().ifBlank { "Sin título" },
                        artist = cursor.getString(artistCol).orEmpty()
                            .takeUnless { it.isBlank() || it == "<unknown>" } ?: "Artista desconocido",
                        album = cursor.getString(albumCol).orEmpty(),
                        durationMs = cursor.getLong(durationCol),
                        mediaUri = Uri.withAppendedPath(collection, audioId.toString()),
                        artworkUri = if (albumId > 0) {
                            Uri.withAppendedPath(MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI, albumId.toString())
                                .buildUpon().appendPath("artwork").build()
                        } else {
                            null
                        }
                    )
                }
            }
        } catch (_: Exception) {
            // Sin permiso (SecurityException) o sin MediaStore: lista vacía y
            // la UI muestra el botón de permiso.
        }
        tracks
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

    fun init(context: Context) {
        val appCtx = context.applicationContext
        appContext = appCtx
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

    fun playQueue(context: Context, tracks: List<MusicTrackUi>, startIndex: Int) {
        if (tracks.isEmpty()) return
        val items = tracks.map { it.toMediaItem() }
        val start = startIndex.coerceIn(0, items.lastIndex)
        withController(context) { ctl ->
            ctl.setMediaItems(items)
            ctl.seekToDefaultPosition(start)
            ctl.prepare()
            ctl.play()
            syncFromController()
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
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = MusicPlayerManager.syncFromController()
        override fun onPlaybackStateChanged(playbackState: Int) = MusicPlayerManager.syncFromController()
        override fun onRepeatModeChanged(repeatMode: Int) = MusicPlayerManager.syncFromController()
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = MusicPlayerManager.syncFromController()
        override fun onPlaybackParametersChanged(playbackParameters: androidx.media3.common.PlaybackParameters) =
            MusicPlayerManager.syncFromController()
    }
}
