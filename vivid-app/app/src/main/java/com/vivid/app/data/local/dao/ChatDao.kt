package com.vivid.app.data.local.dao

import androidx.room.*
import com.vivid.app.data.local.entity.ChatEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM chats ORDER BY lastMessageTimestamp DESC")
    fun getAllChats(): Flow<List<ChatEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertOrUpdateChat(chat: ChatEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChats(chats: List<ChatEntity>)

    @Query("SELECT * FROM chats WHERE chatId = :chatId LIMIT 1")
    suspend fun getChatById(chatId: String): ChatEntity?

    @Query("UPDATE chats SET pinned = :pinned, muted = :muted, archived = :archived WHERE chatId = :chatId")
    suspend fun updateChatOrg(chatId: String, pinned: Boolean, muted: Boolean, archived: Boolean)

    @Query("DELETE FROM chats WHERE chatId = :chatId")
    suspend fun deleteChat(chatId: String)

    @Query("DELETE FROM chats")
    suspend fun clearAllChats()

    @Query("SELECT MAX(cachedAt) FROM chats")
    suspend fun getLastCachedAt(): Long?
}