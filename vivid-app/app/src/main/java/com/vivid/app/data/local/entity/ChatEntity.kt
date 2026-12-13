package com.vivid.app.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "chats")
data class ChatEntity(
    @PrimaryKey val chatId: String,
    val otherUserId: String,
    val otherUserName: String,
    val otherUserAvatar: String,
    val lastMessage: String,
    val lastMessageTimestamp: Long,
    val unreadCount: Int = 0,
    val lastMessageSenderId: String = "",
    val lastMessageType: String = "text",
    val avatarBase64: String = "",
    val cachedAt: Long = System.currentTimeMillis(),
    // Organización LOCAL de la lista (no viaja a Firestore): fijar/archivar/silenciar.
    @androidx.room.ColumnInfo(defaultValue = "0") val pinned: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "0") val muted: Boolean = false,
    @androidx.room.ColumnInfo(defaultValue = "0") val archived: Boolean = false
)