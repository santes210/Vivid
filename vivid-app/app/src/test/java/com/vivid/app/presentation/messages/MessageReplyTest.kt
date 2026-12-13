package com.vivid.app.presentation.messages

import org.junit.Assert.assertEquals
import org.junit.Test

class MessageReplyTest {

    @Test fun `preview labels by type`() {
        assertEquals("📷 Imagen", replyPreviewOf(Message(type = "image", imageUrl = "u")))
        assertEquals("🎤 Nota de voz", replyPreviewOf(Message(type = "voice", voiceUrl = "u")))
        assertEquals(
            "📊 ¿Pizza?",
            replyPreviewOf(Message(type = "poll", text = "x", pollQuestion = "¿Pizza?"))
        )
        assertEquals("🔥", replyPreviewOf(Message(type = "sticker", text = "🔥")))
        assertEquals("hola", replyPreviewOf(Message(type = "text", text = "hola")))
    }

    @Test fun `preview truncates long text`() {
        val long = "a".repeat(200)
        assertEquals(120, replyPreviewOf(Message(type = "text", text = long)).length)
    }

    @Test fun `sender label falls back to Mensaje`() {
        assertEquals("Mensaje", replySenderLabelOf(Message(senderName = "")))
        assertEquals("Ana", replySenderLabelOf(Message(senderName = "Ana")))
    }
}
