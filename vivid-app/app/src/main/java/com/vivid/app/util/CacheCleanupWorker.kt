package com.vivid.app.util

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.flow.first
import java.io.File

/**
 * Limpieza diaria: archivos temporales de edición abandonados y mensajes
 * temporales caducados de todos los chats cacheados (Firestore propios + B2
 * + Room), aunque las conversaciones no se abran.
 */
class CacheCleanupWorker(appContext: Context, params: WorkerParameters) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result = runCatching {
        val cutoff = System.currentTimeMillis() - 24L * 60L * 60L * 1000L
        applicationContext.cacheDir.walkTopDown()
            .filter { it.isFile && VividCacheManager.isTemporaryFile(it) && it.lastModified() < cutoff }
            .forEach { it.delete() }

        runCatching {
            val entryPoint = dagger.hilt.android.EntryPointAccessors.fromApplication(
                applicationContext,
                com.vivid.app.di.VividCacheEntryPoint::class.java
            )
            val chats = entryPoint.database().chatDao().getAllChats()
                .first()
            val chatRepository = entryPoint.chatRepository()
            chats.forEach { chat ->
                runCatching { chatRepository.cleanupExpiredMessages(chat.chatId) }
            }
        }
        Result.success()
    }.getOrElse { Result.retry() }
}
