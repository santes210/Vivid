package com.vivid.app.domain.repository

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await

enum class ActivityKind { FOLLOWER, POST_LIKE, COMMENT, STORY_VIEWER, STORY_LIKE }

@androidx.compose.runtime.Immutable
data class ActivityItem(
    val actorUid: String,
    val username: String,
    val displayName: String,
    val avatarUrl: String,
    val kind: ActivityKind,
    val detail: String,
    val timestamp: Long
)

/**
 * Centro de actividades derivado de los datos que ya existen (sin colección
 * nueva en servidor): seguidores, likes y comentarios en mis publicaciones
 * recientes, y vistas/me gusta en mis historias. Se ordena por fecha y se
 * enriquece con el perfil de cada actor cuando el doc no lo trae.
 */
class ActivityRepository(
    private val firestore: FirebaseFirestore,
    private val auth: FirebaseAuth
) {
    private val currentUserId get() = auth.currentUser?.uid.orEmpty()

    suspend fun getMyActivity(limit: Int = 60): List<ActivityItem> {
        val me = currentUserId
        if (me.isBlank()) return emptyList()
        val items = mutableListOf<ActivityItem>()
        val knownActors = mutableMapOf<String, Triple<String, String, String>>()

        suspend fun actorProfile(uid: String, known: Triple<String, String, String>?): Triple<String, String, String> {
            known?.let { return it }
            knownActors[uid]?.let { return it }
            val doc = runCatching { firestore.collection("users").document(uid).get().await() }.getOrNull()
            val profile = Triple(
                doc?.getString("username") ?: "usuario",
                doc?.getString("displayName") ?: doc?.getString("username") ?: "Usuario",
                doc?.getString("avatarUrl").orEmpty()
            )
            knownActors[uid] = profile
            return profile
        }

        // Seguidores (doc {timestamp} bajo users/{me}/followers/{uid}).
        runCatching {
            val followers = firestore.collection("users").document(me)
                .collection("followers").get().await().documents
            followers.forEach { doc ->
                if (doc.id == me) return@forEach
                val (username, displayName, avatar) = actorProfile(doc.id, null)
                items += ActivityItem(
                    actorUid = doc.id,
                    username = username,
                    displayName = displayName,
                    avatarUrl = avatar,
                    kind = ActivityKind.FOLLOWER,
                    detail = "empezó a seguirte",
                    timestamp = doc.getLong("timestamp") ?: 0L
                )
            }
        }

        // Mis publicaciones recientes: likes y comentarios.
        val myPosts = runCatching {
            firestore.collection("posts").whereEqualTo("userId", me).limit(50).get().await().documents
        }.getOrDefault(emptyList()).sortedByDescending { it.getLong("timestamp") ?: 0L }.take(20)

        for (postDoc in myPosts) {
            runCatching {
                val likes = postDoc.reference.collection("likes").get().await().documents
                likes.forEach { likeDoc ->
                    val actorId = likeDoc.getString("userId") ?: likeDoc.id
                    if (actorId == me) return@forEach
                    val (username, displayName, avatar) = actorProfile(actorId, null)
                    items += ActivityItem(
                        actorUid = actorId,
                        username = username,
                        displayName = displayName,
                        avatarUrl = avatar,
                        kind = ActivityKind.POST_LIKE,
                        detail = "le dio me gusta a tu publicación",
                        timestamp = likeDoc.getLong("timestamp") ?: 0L
                    )
                }
            }
            runCatching {
                val comments = postDoc.reference.collection("comments")
                    .orderBy("timestamp", com.google.firebase.firestore.Query.Direction.DESCENDING)
                    .limit(10).get().await().documents
                comments.forEach { commentDoc ->
                    val actorId = commentDoc.getString("userId").orEmpty()
                    if (actorId.isBlank() || actorId == me) return@forEach
                    val known = Triple(
                        commentDoc.getString("username") ?: "usuario",
                        commentDoc.getString("username") ?: "Usuario",
                        commentDoc.getString("avatarUrl").orEmpty()
                    )
                    val (username, displayName, avatar) = actorProfile(actorId, known)
                    items += ActivityItem(
                        actorUid = actorId,
                        username = username,
                        displayName = displayName,
                        avatarUrl = avatar,
                        kind = ActivityKind.COMMENT,
                        detail = "comentó: “${commentDoc.getString("text").orEmpty().take(80)}”",
                        timestamp = commentDoc.getLong("timestamp") ?: 0L
                    )
                }
            }
        }

        // Mis historias: vistas y me gusta.
        val myStories = runCatching {
            firestore.collection("stories").whereEqualTo("userId", me).limit(20).get().await().documents
        }.getOrDefault(emptyList())
        for (storyDoc in myStories) {
            runCatching {
                val viewers = storyDoc.reference.collection("viewers").get().await().documents
                viewers.forEach { viewerDoc ->
                    val actorId = viewerDoc.getString("uid") ?: viewerDoc.id
                    if (actorId == me) return@forEach
                    val known = Triple(
                        viewerDoc.getString("username") ?: "usuario",
                        viewerDoc.getString("username") ?: "Usuario",
                        viewerDoc.getString("avatarUrl").orEmpty()
                    )
                    val (username, displayName, avatar) = actorProfile(actorId, known)
                    val liked = viewerDoc.getBoolean("liked") == true
                    items += ActivityItem(
                        actorUid = actorId,
                        username = username,
                        displayName = displayName,
                        avatarUrl = avatar,
                        kind = if (liked) ActivityKind.STORY_LIKE else ActivityKind.STORY_VIEWER,
                        detail = if (liked) "le dio me gusta a tu historia" else "vio tu historia",
                        timestamp = viewerDoc.getLong("viewedAt") ?: 0L
                    )
                }
            }
        }

        return items
            .sortedByDescending { it.timestamp }
            .distinctBy { "${it.actorUid}|${it.kind}|${it.timestamp}|${it.detail}" }
            .take(limit)
    }
}
