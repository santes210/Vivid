package com.vivid.app.presentation.feed

import androidx.compose.runtime.Immutable

/**
 * Data models used across the feed feature.
 * Extracted from FeedScreen.kt for reuse and testability.
 */

@Immutable
data class PostData(
    val id: String, val userId: String, val username: String,
    val userProfilePicture: String, val userProfilePictureBase64: String = "",
    val imageUrl: String = "", val imageBase64: String = "",
    val storageKey: String = "",
    val videoUrl: String = "", val thumbnailUrl: String = "",
    // Clave B2 de la miniatura (vídeo): permite re-firmar el poster y usarla
    // como clave estable de caché de Coil. "" en posts legacy/foto.
    val thumbnailStorageKey: String = "",
    val isVideo: Boolean = false, val caption: String,
    val likesCount: Int = 0, val commentsCount: Int = 0,
    val timestamp: Long, val isLiked: Boolean = false,
    val isSaved: Boolean = false,
    // Optional music
    val musicTitle: String = "",
    val musicArtist: String = "",
    val musicAssetFile: String = "",
    val musicUrl: String = "",
    val musicStorageKey: String = "",
    // Hashtags del caption (minúsculas, sin "#"). Indexados en Firestore para
    // Explorar y serializados en el cache Room.
    val hashtags: List<String> = emptyList(),
    // Audiencia: "public" | "friends" (ver PostVisibility). Los posts legacy
    // sin el campo se tratan como públicos.
    val altText: String = "",
    val visibility: String = "public",
    // Archivado por el autor: fuera del feed/explorar/perfil público, solo
    // visible en la sección Archivo del perfil propio (reglas lo blindan).
    val archived: Boolean = false,
    // Post de solo texto (sin media): el renderer pinta fondo + caption grande.
    val isTextPost: Boolean = false,
    val textStyle: String = "",
    // Encuesta del post (opcional): pregunta + 2 opciones; votos en subcolección pollVotes.
    val pollQuestion: String = "",
    val pollOptionA: String = "",
    val pollOptionB: String = "",
    // Carrusel: URLs/claves de todas las fotos (la primera = imageUrl/storageKey).
    val imageUrls: List<String> = emptyList(),
    val storageKeys: List<String> = emptyList()
)

@Immutable
data class PostComment(
    val id: String,
    val userId: String,
    val username: String,
    val text: String,
    val timestamp: Long,
    val avatarUrl: String = "",
    val avatarBase64: String = "",
    val likesCount: Int = 0,
    val isLiked: Boolean = false,
    val isEdited: Boolean = false,
    val parentId: String? = null,
    val replyToUsername: String = ""
)

internal data class FeedPageResult(
    val posts: List<PostData>,
    val lastDoc: com.google.firebase.firestore.DocumentSnapshot?,
    val hasMore: Boolean = false
)

/** Minimum interval between full Room post cache writes (60 s). */
internal const val FEED_CACHE_WRITE_INTERVAL_MS = 60_000L

/** Live first-page documents win, without dropping already paginated rows. */
internal fun mergeFeedPages(current: List<PostData>, older: List<PostData>): List<PostData> =
    (current + older).distinctBy { it.id }.sortedByDescending { it.timestamp }

/** Back-stack memory only, never persisted across sign-in sessions or process death. */
internal data class FeedReturnState(
    val userId: String,
    val posts: List<PostData>,
    val paginatedIds: Set<String>,
    val cursor: com.google.firebase.firestore.DocumentSnapshot?,
    val hasMore: Boolean,
    val following: Set<String>,
    val blocked: Set<String>
)
