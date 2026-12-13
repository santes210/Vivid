package com.vivid.app.presentation.stories

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface

/**
 * Modelo de datos para los overlays (stickers + texto) de una Story.
 *
 * Cada overlay tiene:
 *   - position: fraccion (0..1) del tamano total para soportar
 *               cualquier orientacion/reescalado
 *   - rotation: grados
 *   - scale: tamano relativo
 *
 * Para TEXTO: text + color + fontSize
 * Para STICKER: emoji
 */
sealed interface StoryOverlay {
    val id: String
    val x: Float        // 0..1
    val y: Float        // 0..1
    val rotation: Float // grados
    val scale: Float    // 0.5..2.0

    data class TextOverlay(
        override val id: String = java.util.UUID.randomUUID().toString(),
        override val x: Float = 0.5f,
        override val y: Float = 0.5f,
        override val rotation: Float = 0f,
        override val scale: Float = 1f,
        val text: String = "Texto",
        val color: Int = Color.WHITE,
        val backgroundColor: Int? = null,
        val fontSizeSp: Float = 32f,
        val fontWeight: FontWeight = FontWeight.BOLD
    ) : StoryOverlay

    data class StickerOverlay(
        override val id: String = java.util.UUID.randomUUID().toString(),
        override val x: Float = 0.5f,
        override val y: Float = 0.5f,
        override val rotation: Float = 0f,
        override val scale: Float = 1f,
        val emoji: String = "🎉",
        val color: Int = Color.WHITE
    ) : StoryOverlay

    /**
     * Dibujo libre: ocupa todo el lienzo (x=y=0, sin rotación), los trazos
     * van en coordenadas normalizadas 0..1 para sobrevivir a cualquier
     * reescalado pantalla↔bitmap. En fotos se quema en el bitmap; en vídeo
     * viaja como metadato y el visor lo repinta encima.
     */
    data class DrawOverlay(
        override val id: String = java.util.UUID.randomUUID().toString(),
        override val x: Float = 0f,
        override val y: Float = 0f,
        override val rotation: Float = 0f,
        override val scale: Float = 1f,
        val strokes: List<DrawStroke> = emptyList()
    ) : StoryOverlay

    /**
     * Encuesta de 2 opciones. Los votos NO van en el documento de la story
     * (las reglas solo dejan a terceros tocar viewersCount): viven en la
     * subcolección `pollVotes/{uid}` con {choice, createdAt}.
     */
    data class PollOverlay(
        override val id: String = java.util.UUID.randomUUID().toString(),
        override val x: Float = 0.5f,
        override val y: Float = 0.62f,
        override val rotation: Float = 0f,
        override val scale: Float = 1f,
        val question: String = "",
        val optionA: String = "",
        val optionB: String = ""
    ) : StoryOverlay

    /** Sticker de enlace (o mención): al tocarlo en el visor abre la URL. */
    data class LinkOverlay(
        override val id: String = java.util.UUID.randomUUID().toString(),
        override val x: Float = 0.5f,
        override val y: Float = 0.78f,
        override val rotation: Float = 0f,
        override val scale: Float = 1f,
        val url: String = "",
        val label: String = ""
    ) : StoryOverlay
}

/** Un trazo de dibujo libre: puntos normalizados 0..1 + color + grosor relativo al ancho. */
data class DrawStroke(
    val points: List<Pair<Float, Float>> = emptyList(),
    val color: Int = Color.WHITE,
    val width: Float = 0.012f
)

enum class FontWeight { NORMAL, BOLD, ITALIC }

/**
 * Renderiza una lista de overlays sobre un bitmap.
 * Usado para:
 *   - Previsualizacion en pantalla
 *   - Generar bitmap final para subir a B2
 */
object StoryOverlayRenderer {

    fun renderOverlays(
        base: Bitmap,
        overlays: List<StoryOverlay>
    ): Bitmap {
        val result = base.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(result)
        val w = result.width.toFloat()
        val h = result.height.toFloat()

        overlays.forEach { overlay ->
            canvas.save()
            val cx = overlay.x * w
            val cy = overlay.y * h
            canvas.translate(cx, cy)
            canvas.rotate(overlay.rotation)
            canvas.scale(overlay.scale, overlay.scale)

            when (overlay) {
                is StoryOverlay.TextOverlay -> drawText(canvas, overlay, w, h)
                is StoryOverlay.StickerOverlay -> drawSticker(canvas, overlay)
                is StoryOverlay.DrawOverlay -> drawStrokes(canvas, overlay, w, h)
                is StoryOverlay.PollOverlay -> drawPoll(canvas, overlay, w)
                is StoryOverlay.LinkOverlay -> drawLink(canvas, overlay, w)
            }
            canvas.restore()
        }
        return result
    }

    private fun drawText(
        canvas: Canvas,
        overlay: StoryOverlay.TextOverlay,
        canvasW: Float,
        canvasH: Float
    ) {
        // Escalar fontSize proporcional al canvas (24sp -> aprox 1/15 del ancho)
        val baseSize = canvasW / 12f
        val scaledSize = baseSize * overlay.scale

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = overlay.color
            textSize = scaledSize
            textAlign = Paint.Align.CENTER
            typeface = when (overlay.fontWeight) {
                FontWeight.BOLD -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                FontWeight.ITALIC -> Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                FontWeight.NORMAL -> Typeface.DEFAULT
            }
            setShadowLayer(8f, 0f, 2f, Color.argb(160, 0, 0, 0))
        }

        // Fondo semitransparente detras del texto (estilo IG)
        overlay.backgroundColor?.let { bgColor ->
            val bounds = Rect()
            textPaint.getTextBounds(overlay.text, 0, overlay.text.length, bounds)
            val padding = scaledSize * 0.3f
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
            }
            canvas.drawRoundRect(
                bounds.left - padding,
                bounds.top - padding,
                bounds.right + padding,
                bounds.bottom + padding,
                padding, padding,
                bgPaint
            )
        }

        // Texto centrado en el origen (porque hicimos translate al cx,cy)
        canvas.drawText(overlay.text, 0f, scaledSize / 3f, textPaint)
    }

    private fun drawSticker(
        canvas: Canvas,
        overlay: StoryOverlay.StickerOverlay
    ) {
        val size = 280f * overlay.scale
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            textAlign = Paint.Align.CENTER
        }
        // Y offset para centrar el emoji verticalmente
        canvas.drawText(overlay.emoji, 0f, size / 3f, paint)
    }

    private fun drawStrokes(
        canvas: Canvas,
        overlay: StoryOverlay.DrawOverlay,
        canvasW: Float,
        canvasH: Float
    ) {
        // El lienzo ya está en el origen (x=y=0 en este overlay): los puntos
        // normalizados se mapean directo al tamaño del bitmap.
        for (stroke in overlay.strokes) {
            if (stroke.points.size < 2) continue
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = stroke.color
                strokeWidth = stroke.width * canvasW * overlay.scale
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
                setShadowLayer(6f, 0f, 2f, Color.argb(160, 0, 0, 0))
            }
            val path = android.graphics.Path()
            stroke.points.forEachIndexed { index, point ->
                val px = point.first * canvasW
                val py = point.second * canvasH
                if (index == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            canvas.drawPath(path, paint)
        }
    }

    private fun drawPoll(canvas: Canvas, overlay: StoryOverlay.PollOverlay, canvasW: Float) {
        val boxW = canvasW * 0.62f
        val boxH = canvasW * 0.30f
        val left = -boxW / 2f
        val top = -boxH / 2f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(235, 24, 24, 28) }
        canvas.drawRoundRect(left, top, left + boxW, top + boxH, canvasW * 0.04f, canvasW * 0.04f, bg)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = canvasW * 0.05f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText(overlay.question, 0f, top + boxH * 0.32f, titlePaint)

        val optionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = canvasW * 0.042f
            textAlign = Paint.Align.CENTER
        }
        val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(60, 255, 255, 255)
            style = Paint.Style.STROKE
            strokeWidth = canvasW * 0.004f
        }
        val pillW = boxW * 0.86f
        val pillH = boxH * 0.24f
        val firstTop = top + boxH * 0.42f
        listOf(overlay.optionA, overlay.optionB).forEachIndexed { index, label ->
            val pillTop = firstTop + index * (pillH + boxH * 0.06f)
            canvas.drawRoundRect(-pillW / 2f, pillTop, pillW / 2f, pillTop + pillH, pillH / 2f, pillH / 2f, pillPaint)
            canvas.drawText(label, 0f, pillTop + pillH * 0.68f, optionPaint)
        }
    }

    private fun drawLink(canvas: Canvas, overlay: StoryOverlay.LinkOverlay, canvasW: Float) {
        val label = overlay.label.ifBlank { overlay.url.substringAfter("://").substringBefore('/') }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = canvasW * 0.042f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bounds = Rect()
        textPaint.getTextBounds(label, 0, label.length, bounds)
        val padX = canvasW * 0.05f
        val padY = canvasW * 0.028f
        val pillW = bounds.width() + padX * 2f
        val pillH = bounds.height() + padY * 2f
        val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(-pillW / 2f, -pillH / 2f, pillW / 2f, pillH / 2f, pillH / 2f, pillH / 2f, bg)
        canvas.drawText(label, 0f, bounds.height() / 2f, textPaint)
    }
}

/**
 * Biblioteca de stickers predefinidos.
 *
 * Para anadir mas: descargar emojis Unicode o PNGs pequenos.
 * Si quieres PNGs personalizados, cambialo por:
 *   val bmp = BitmapFactory.decodeResource(context.resources, R.drawable.sticker_xxx)
 */
object StickerLibrary {
    val categories = mapOf(
        "Reacciones" to listOf("🎉", "🔥", "❤️", "😍", "😂", "😎", "🤩", "🥳"),
        "Emociones" to listOf("🤔", "😴", "😭", "🥺", "😡", "🤯", "😱", "🤮"),
        "Simbolos" to listOf("✨", "⭐", "💫", "🌟", "💯", "🚀", "💪", "👑"),
        "Comida" to listOf("🍕", "🍔", "🍰", "🍩", "🍦", "🌮", "🍿", "🥗"),
        "Lugares" to listOf("🌍", "🏖️", "🏔️", "🌆", "🎢", "🎡", "🏰", "🗽")
    )

    fun all(): List<String> = categories.values.flatten()
}
