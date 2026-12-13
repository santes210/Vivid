package com.vivid.app.util

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.util.Base64
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.core.app.NotificationCompat
import androidx.work.WorkerParameters
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Combina la fecha del DatePicker (medianoche UTC) con la hora elegida, en hora local. */
internal fun combineScheduledDateTime(dateUtcMillis: Long, hour: Int, minute: Int): Long {
    val utc = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
        timeInMillis = dateUtcMillis
    }
    return java.util.Calendar.getInstance().apply {
        set(java.util.Calendar.YEAR, utc.get(java.util.Calendar.YEAR))
        set(java.util.Calendar.MONTH, utc.get(java.util.Calendar.MONTH))
        set(java.util.Calendar.DAY_OF_MONTH, utc.get(java.util.Calendar.DAY_OF_MONTH))
        set(java.util.Calendar.HOUR_OF_DAY, hour)
        set(java.util.Calendar.MINUTE, minute)
        set(java.util.Calendar.SECOND, 0)
        set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
}

/**
 * Borrador de post programado, persistido en SharedPreferences como JSON.
 * La foto (si la hay) va YA comprimida en filesDir/scheduled/ para que el
 * worker no dependa de URIs de la galería (que pueden revocarse).
 */
data class ScheduledPostDraft(
    val id: String = UUID.randomUUID().toString(),
    val publishAt: Long,
    val authorUid: String,
    val kind: String, // "text" | "photo"
    val caption: String = "",
    val textStyleId: String = "sunset",
    val visibility: String = "public",
    val altText: String = "",
    val pollQuestion: String = "",
    val pollOptionA: String = "",
    val pollOptionB: String = "",
    val imagePath: String = "",
    // Multidispositivo: copia en Firestore (scheduledPosts/{id}) publicada
    // por el cron del Worker aunque este teléfono esté apagado.
    val username: String = "",
    val isPrivate: Boolean = false,
    val captionFold: String = "",
    val hashtagsJoined: String = "",
    val serverImageUrl: String = "",
    val serverStorageKey: String = "",
    val serverSynced: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id); put("publishAt", publishAt); put("authorUid", authorUid)
        put("kind", kind); put("caption", caption); put("textStyleId", textStyleId)
        put("visibility", visibility); put("altText", altText)
        put("pollQuestion", pollQuestion); put("pollOptionA", pollOptionA); put("pollOptionB", pollOptionB)
        put("imagePath", imagePath)
        put("username", username); put("isPrivate", isPrivate); put("captionFold", captionFold)
        put("hashtagsJoined", hashtagsJoined); put("serverImageUrl", serverImageUrl)
        put("serverStorageKey", serverStorageKey); put("serverSynced", serverSynced)
    }

    companion object {
        fun fromJson(obj: JSONObject): ScheduledPostDraft = ScheduledPostDraft(
            id = obj.optString("id"),
            publishAt = obj.optLong("publishAt"),
            authorUid = obj.optString("authorUid"),
            kind = obj.optString("kind", "text"),
            caption = obj.optString("caption"),
            textStyleId = obj.optString("textStyleId", "sunset"),
            visibility = obj.optString("visibility", "public"),
            altText = obj.optString("altText"),
            pollQuestion = obj.optString("pollQuestion"),
            pollOptionA = obj.optString("pollOptionA"),
            pollOptionB = obj.optString("pollOptionB"),
            imagePath = obj.optString("imagePath"),
            username = obj.optString("username"),
            isPrivate = obj.optBoolean("isPrivate", false),
            captionFold = obj.optString("captionFold"),
            hashtagsJoined = obj.optString("hashtagsJoined"),
            serverImageUrl = obj.optString("serverImageUrl"),
            serverStorageKey = obj.optString("serverStorageKey"),
            serverSynced = obj.optBoolean("serverSynced", false)
        )
    }
}

object ScheduledPostStore {
    private const val PREFS = "scheduled_posts"
    private const val KEY_ITEMS = "items"

    fun load(context: Context): List<ScheduledPostDraft> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { fromJsonSafe(arr.optJSONObject(it)) }.filterNotNull()
        }.getOrDefault(emptyList()).sortedBy { it.publishAt }
    }

    fun get(context: Context, id: String): ScheduledPostDraft? =
        load(context).firstOrNull { it.id == id }

    fun save(context: Context, draft: ScheduledPostDraft) {
        val items = load(context).filter { it.id != draft.id } + draft
        persist(context, items)
    }

    fun remove(context: Context, id: String) {
        persist(context, load(context).filter { it.id != id })
    }

    private fun fromJsonSafe(obj: JSONObject?): ScheduledPostDraft? {
        if (obj == null) return null
        return runCatching { ScheduledPostDraft.fromJson(obj) }.getOrNull()
    }

    private fun persist(context: Context, items: List<ScheduledPostDraft>) {
        val arr = JSONArray()
        items.forEach { arr.put(it.toJson()) }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_ITEMS, arr.toString()).apply()
    }
}

object ScheduledPostServer {
    private fun toMap(draft: ScheduledPostDraft): Map<String, Any> = mapOf(
        "authorUid" to draft.authorUid,
        "publishAt" to draft.publishAt,
        "kind" to draft.kind,
        "caption" to draft.caption,
        "textStyleId" to draft.textStyleId,
        "visibility" to draft.visibility,
        "altText" to draft.altText,
        "pollQuestion" to draft.pollQuestion,
        "pollOptionA" to draft.pollOptionA,
        "pollOptionB" to draft.pollOptionB,
        "username" to draft.username.ifBlank { "usuario" },
        "isPrivate" to draft.isPrivate,
        "captionFold" to draft.captionFold.ifBlank { draft.caption },
        "hashtags" to draft.hashtagsJoined.split(",").map { it.trim() }.filter { it.isNotBlank() },
        "imageUrl" to draft.serverImageUrl,
        "storageKey" to draft.serverStorageKey
    )

    suspend fun upsert(draft: ScheduledPostDraft) {
        FirebaseFirestore.getInstance()
            .collection("scheduledPosts").document(draft.id)
            .set(toMap(draft)).await()
    }

    suspend fun deleteNow(id: String) {
        FirebaseFirestore.getInstance()
            .collection("scheduledPosts").document(id)
            .delete().await()
    }

    fun deleteAsync(id: String) {
        runCatching {
            FirebaseFirestore.getInstance()
                .collection("scheduledPosts").document(id).delete()
        }
    }

    suspend fun fetchMine(uid: String): List<ScheduledPostDraft> {
        if (uid.isBlank()) return emptyList()
        val docs = FirebaseFirestore.getInstance()
            .collection("scheduledPosts")
            .whereEqualTo("authorUid", uid)
            .get().await().documents
        return docs.map { doc ->
            ScheduledPostDraft(
                id = doc.id,
                publishAt = doc.getLong("publishAt") ?: 0L,
                authorUid = doc.getString("authorUid").orEmpty(),
                kind = doc.getString("kind") ?: "text",
                caption = doc.getString("caption").orEmpty(),
                textStyleId = doc.getString("textStyleId") ?: "sunset",
                visibility = doc.getString("visibility") ?: "public",
                altText = doc.getString("altText").orEmpty(),
                pollQuestion = doc.getString("pollQuestion").orEmpty(),
                pollOptionA = doc.getString("pollOptionA").orEmpty(),
                pollOptionB = doc.getString("pollOptionB").orEmpty(),
                username = doc.getString("username").orEmpty(),
                isPrivate = doc.getBoolean("isPrivate") ?: false,
                captionFold = doc.getString("captionFold").orEmpty(),
                hashtagsJoined = (doc.get("hashtags") as? List<*>)
                    ?.mapNotNull { it as? String }.orEmpty().joinToString(","),
                serverImageUrl = doc.getString("imageUrl").orEmpty(),
                serverStorageKey = doc.getString("storageKey").orEmpty(),
                serverSynced = true
            )
        }.sortedBy { it.publishAt }
    }
}

object ScheduledPostScheduler {
    suspend fun schedule(context: Context, draft: ScheduledPostDraft) {
        // Primero el servidor (multidispositivo); si falla (offline), el
        // worker local publicará como respaldo y no marcará synced.
        val synced = runCatching { ScheduledPostServer.upsert(draft) }.isSuccess
        val toSave = draft.copy(serverSynced = synced)
        ScheduledPostStore.save(context, toSave)
        enqueue(context, toSave)
    }

    fun cancel(context: Context, id: String) {
        ScheduledPostServer.deleteAsync(id)
        val draft = ScheduledPostStore.get(context, id)
        ScheduledPostStore.remove(context, id)
        draft?.imagePath?.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(workName(id))
    }

    fun workName(id: String): String = "scheduled_post:$id"

    private fun enqueue(context: Context, draft: ScheduledPostDraft) {
        val delayMs = (draft.publishAt - System.currentTimeMillis()).coerceAtLeast(0L)
        val data = androidx.work.Data.Builder()
            .putString(ScheduledPostWorker.KEY_ID, draft.id)
            .build()
        val request = OneTimeWorkRequestBuilder<ScheduledPostWorker>()
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setConstraints(
                Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
            )
            .setInputData(data)
            .addTag("scheduled_posts")
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            workName(draft.id),
            ExistingWorkPolicy.REPLACE,
            request
        )
        Log.d("ScheduledPosts", "Programado ${draft.id} en ${delayMs}ms")
    }
}

class ScheduledPostWorker(context: Context, params: WorkerParameters) :
    CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val id = inputData.getString(KEY_ID) ?: return Result.failure()
        val draft = ScheduledPostStore.get(applicationContext, id) ?: return Result.success()
        val user = FirebaseAuth.getInstance().currentUser
        // Sin sesión o con otra cuenta: nunca publicar bajo otra identidad.
        if (user == null || user.uid != draft.authorUid) {
            return if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
        // Multidispositivo: si el borrador estaba en el servidor y ya no
        // está, el cron del Worker lo publicó (o se canceló en otro
        // dispositivo): no duplicar.
        if (draft.serverSynced) {
            val stillThere = runCatching {
                FirebaseFirestore.getInstance()
                    .collection("scheduledPosts").document(id).get().await().exists()
            }.getOrDefault(false)
            if (!stillThere) {
                ScheduledPostStore.remove(applicationContext, draft.id)
                draft.imagePath.takeIf { it.isNotBlank() }
                    ?.let { runCatching { File(it).delete() } }
                return Result.success()
            }
        }
        return try {
            publish(draft)
            if (draft.serverSynced) {
                runCatching { ScheduledPostServer.deleteNow(draft.id) }
            }
            runCatching { notifyPublished(draft) }
            ScheduledPostStore.remove(applicationContext, draft.id)
            draft.imagePath.takeIf { it.isNotBlank() }?.let { runCatching { File(it).delete() } }
            Result.success()
        } catch (e: Exception) {
            Log.w("ScheduledPostWorker", "Fallo publicando programado $id (intento $runAttemptCount)", e)
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    private fun notifyPublished(draft: ScheduledPostDraft) {
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE)
            as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    "scheduled_posts",
                    "Publicaciones programadas",
                    NotificationManager.IMPORTANCE_DEFAULT
                )
            )
        }
        val text = draft.caption.ifBlank {
            if (draft.kind == "photo") "Foto programada" else "Post de texto"
        }
        val notification = NotificationCompat.Builder(applicationContext, "scheduled_posts")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Tu publicación programada se publicó")
            .setContentText(text.take(90))
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(draft.id.hashCode(), notification) }
    }

    private suspend fun publish(draft: ScheduledPostDraft) {
        val firestore = FirebaseFirestore.getInstance()
        val uid = draft.authorUid
        val userDoc = firestore.collection("users").document(uid).get().await()
        val username = userDoc.getString("username")
            ?: FirebaseAuth.getInstance().currentUser?.displayName
            ?: FirebaseAuth.getInstance().currentUser?.email?.substringBefore('@')
            ?: "usuario"
        val isPrivate = userDoc.getBoolean("isPrivate") ?: false
        val postId = "post_${uid}_${System.currentTimeMillis()}"
        val now = System.currentTimeMillis()

        val data = mutableMapOf<String, Any>(
            "userId" to uid,
            "username" to username,
            "isPrivate" to isPrivate,
            "caption" to draft.caption,
            "altText" to draft.altText,
            "captionFold" to TextFold.fold(draft.caption),
            "likesCount" to 0L,
            "commentsCount" to 0L,
            "timestamp" to now,
            "hashtags" to Hashtags.extract(draft.caption),
            "visibility" to draft.visibility
        )
        if (draft.pollQuestion.isNotBlank()) {
            data["pollQuestion"] = draft.pollQuestion
            data["pollOptionA"] = draft.pollOptionA
            data["pollOptionB"] = draft.pollOptionB
        }

        if (draft.kind == "photo") {
            val file = File(draft.imagePath)
            require(file.exists() && file.length() > 0) { "La foto programada ya no existe" }
            var storageKey = "posts/$uid/$now.jpg"
            // Si al programar ya se subió (copia del servidor), reutilizarla.
            var uploadedUrl = draft.serverImageUrl
            if (uploadedUrl.isNotBlank() && draft.serverStorageKey.isNotBlank()) {
                storageKey = draft.serverStorageKey
            } else {
                uploadedUrl = ""
                runCatching {
                    val storage = dagger.hilt.android.EntryPointAccessors.fromApplication(
                        applicationContext,
                        com.vivid.app.di.VividCacheEntryPoint::class.java
                    ).storageProvider()
                    uploadedUrl = storage.uploadFile(file.absolutePath, storageKey)
                }
            }
            if (uploadedUrl.isNotBlank()) {
                data["imageUrl"] = uploadedUrl
                data["storageKey"] = storageKey
                data["provider"] = "backblaze-direct"
            } else {
                // Fallback base64 solo si cabe (foto ya comprimida al programar).
                val bytes = file.readBytes()
                require(bytes.size <= 900_000) { "Foto demasiado grande sin almacenamiento" }
                data["imageBase64"] = Base64.encodeToString(bytes, Base64.NO_WRAP)
                data["provider"] = "scheduled-local"
            }
        } else {
            data["postType"] = "text"
            data["textStyle"] = draft.textStyleId
            data["imageUrl"] = ""
            data["videoUrl"] = ""
            data["storageKey"] = ""
            data["provider"] = "text"
        }

        firestore.collection("posts").document(postId).set(data).await()
        runCatching {
            firestore.collection("users").document(uid)
                .set(
                    mapOf(
                        "postsCount" to FieldValue.increment(1),
                        "updatedAt" to System.currentTimeMillis()
                    ),
                    SetOptions.merge()
                ).await()
        }
    }

    companion object {
        const val KEY_ID = "scheduled_id"
    }
}
