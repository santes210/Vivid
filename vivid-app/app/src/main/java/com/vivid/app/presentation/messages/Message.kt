package com.vivid.app.presentation.messages

data class Message(
    val id: String = "",
    val text: String = "",
    val senderId: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val isDelivered: Boolean = false,
    val reaction: String = "",
    val type: String = "text", // text | image | video | voice | story_reply
    val imageUrl: String = "",
    val imageKey: String = "",
    // Voice note
    val voiceUrl: String = "",
    val voiceKey: String = "",
    val voiceDurationMs: Long = 0L,
    // Story reply reference
    val replyToStoryId: String = "",
    // Última edición (0L = nunca editado). Solo mensajes de texto editables.
    // No se persiste en Room para no forzar migración; vive en Firestore.
    val lastEditedAt: Long = 0L,
    // Mensajes temporales: 0 = sin caducidad; si >0 el cliente oculta el
    // mensaje al vencer (el TTL vive en el doc del chat: messageTtlSec).
    val expiresAt: Long = 0L,
    // Encuesta de chat (type=poll): pregunta y dos opciones. Los votos
    // viven en chats/{id}/messages/{id}/pollVotes/{uid} (choice 0|1).
    val pollQuestion: String = "",
    val pollOptionA: String = "",
    val pollOptionB: String = "",
    // Nombre visible del remitente (grupos): se escribe al enviar y viaja
    // en el doc; en DM queda vacío y la UI no lo muestra.
    val senderName: String = "",
    // Respuesta citada (reply): id del mensaje citado y su resumen visible.
    val replyToId: String = "",
    val replyPreview: String = "",
    val replySenderName: String = "",
    // Foto de un solo uso: el receptor la ve una vez y se consume.
    val viewOnce: Boolean = false,
    // Encuestas de chat de hasta 4 opciones (C/D vacíos = encuesta clásica).
    val pollOptionC: String = "",
    val pollOptionD: String = ""
) {

    /** True si el mensaje temporal ya caducó a [now]. */
    fun isExpired(now: Long = System.currentTimeMillis()): Boolean =
        expiresAt in 1..now
    /** True si el mensaje fue editado al menos una vez. */
    val isEdited: Boolean get() = lastEditedAt > 0L

    /** Solo el emisor puede editar mensajes de texto no vacíos. */
    fun canBeEditedBy(userId: String): Boolean =
        userId.isNotBlank() && senderId == userId && type == "text" && text.isNotBlank()

    /**
     * Claves B2 asociadas a adjuntos del mensaje.
     *
     * No se decide por [type]: además de foto/voz actuales, los mensajes de
     * vídeo heredados pueden reutilizar [imageKey]. Así, borrar un mensaje
     * propio no deja su binario en el bucket por una etiqueta de tipo distinta.
     */
    fun mediaStorageKeys(): List<String> = listOf(imageKey, voiceKey)
        .filter { it.isNotBlank() }
        .distinct()
}
