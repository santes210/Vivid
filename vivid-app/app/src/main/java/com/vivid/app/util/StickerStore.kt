package com.vivid.app.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import java.io.File
import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/** Forma externa del sticker exportado. */
enum class StickerShape { NONE, CIRCLE, ROUNDED }

/**
 * Stickers personalizados del usuario: PNG estáticos (sin GIF) guardados en
 * filesDir/stickers. El editor trabaja siempre sobre un lienzo 512×512
 * transparente para que el resultado se vea igual en la vista previa, en el
 * chat y al reenviar.
 */
object CustomStickerStore {
    const val SIZE = 512

    fun dir(context: Context): File =
        File(context.filesDir, "stickers").apply { mkdirs() }

    fun list(context: Context): List<File> =
        dir(context).listFiles()
            ?.filter { it.isFile && it.extension.equals("png", ignoreCase = true) }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()

    fun save(context: Context, bitmap: Bitmap): File {
        val file = File(dir(context), "sticker_${UUID.randomUUID()}.png")
        file.outputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        return file
    }

    fun delete(context: Context, file: File) {
        runCatching { file.delete() }
        Unit
    }
}

/** Centra la imagen en un lienzo cuadrado transparente de [size]px (fit). */
internal fun stickerSquareBase(source: Bitmap, size: Int = CustomStickerStore.SIZE): Bitmap {
    if (source.width == size && source.height == size) return source
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val scale = min(size.toFloat() / source.width, size.toFloat() / source.height)
    val w = max(1, (source.width * scale).toInt())
    val h = max(1, (source.height * scale).toInt())
    val left = (size - w) / 2f
    val top = (size - h) / 2f
    canvas.drawBitmap(source, null, RectF(left, top, left + w, top + h), Paint(Paint.FILTER_BITMAP_FLAG))
    return out
}

/**
 * Quita el fondo por inundación (magic wand) desde los bordes: solo se borra
 * lo conectado con el exterior y dentro de la tolerancia respecto al color
 * de las esquinas. No toca colores interiores parecidos (ropa, brillos…).
 */
internal fun removeStickerBackground(source512: Bitmap, tolerance: Int): Bitmap {
    val w = source512.width
    val h = source512.height
    val pixels = IntArray(w * h)
    source512.getPixels(pixels, 0, w, 0, 0, w, h)

    fun cornerAvg(x: Int, y: Int): LongArray {
        val c = pixels[y * w + x]
        return longArrayOf(
            ((c shr 16) and 0xFF).toLong(),
            ((c shr 8) and 0xFF).toLong(),
            (c and 0xFF).toLong()
        )
    }
    val corners = listOf(cornerAvg(0, 0), cornerAvg(w - 1, 0), cornerAvg(0, h - 1), cornerAvg(w - 1, h - 1))
    val ref = longArrayOf(
        corners.sumOf { it[0] } / 4,
        corners.sumOf { it[1] } / 4,
        corners.sumOf { it[2] } / 4
    )
    val maxDist = tolerance * 4.4
    val maxDistSq = maxDist * maxDist

    fun matches(idx: Int): Boolean {
        val c = pixels[idx]
        if ((c ushr 24) == 0) return true // ya transparente: se propaga
        val dr = ((c shr 16) and 0xFF) - ref[0]
        val dg = ((c shr 8) and 0xFF) - ref[1]
        val db = (c and 0xFF) - ref[2]
        return (dr * dr + dg * dg + db * db).toDouble() <= maxDistSq
    }

    val visited = BooleanArray(w * h)
    val stack = ArrayDeque<Int>()
    fun push(x: Int, y: Int) {
        val idx = y * w + x
        if (!visited[idx] && matches(idx)) {
            visited[idx] = true
            stack.addLast(idx)
        }
    }
    for (x in 0 until w) { push(x, 0); push(x, h - 1) }
    for (y in 0 until h) { push(0, y); push(w - 1, y) }
    while (stack.isNotEmpty()) {
        val idx = stack.removeLast()
        pixels[idx] = Color.TRANSPARENT
        val x = idx % w
        val y = idx / w
        if (x > 0) push(x - 1, y)
        if (x < w - 1) push(x + 1, y)
        if (y > 0) push(x, y - 1)
        if (y < h - 1) push(x, y + 1)
    }

    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    out.setPixels(pixels, 0, w, 0, 0, w, h)
    return out
}

/** Render final del sticker: forma + contorno + rotación + filtro + texto. */
internal fun renderCustomSticker(
    base512: Bitmap,
    shape: StickerShape,
    rotationDeg: Float,
    outlineEnabled: Boolean,
    outlineWidthPx: Float,
    outlineColor: Int,
    colorMatrix: ColorMatrix?,
    text: String,
    textColor: Int,
    textSizePx: Float,
    textOffsetYPx: Float
): Bitmap {
    val size = CustomStickerStore.SIZE
    val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)

    canvas.save()
    if (shape != StickerShape.NONE) {
        val path = Path()
        if (shape == StickerShape.CIRCLE) {
            path.addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW)
        } else {
            path.addRoundRect(RectF(0f, 0f, size.toFloat(), size.toFloat()), size * 0.08f, size * 0.08f, Path.Direction.CW)
        }
        canvas.clipPath(path)
    }
    canvas.rotate(rotationDeg, size / 2f, size / 2f)

    // Contorno: silueta tintada del alfa dibujada desplazada en círculo.
    if (outlineEnabled && outlineWidthPx > 0.5f) {
        val silhouette = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val sc = Canvas(silhouette)
        sc.drawBitmap(base512, 0f, 0f, null)
        val tint = Paint().apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
            color = outlineColor
        }
        sc.drawRect(0f, 0f, size.toFloat(), size.toFloat(), tint)
        val radius = outlineWidthPx
        val steps = 24
        for (i in 0 until steps) {
            val a = (2.0 * Math.PI * i / steps)
            val dx = (Math.cos(a) * radius).toFloat()
            val dy = (Math.sin(a) * radius).toFloat()
            canvas.drawBitmap(silhouette, dx, dy, null)
        }
        silhouette.recycle()
    }

    val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        colorMatrix?.let { setColorFilter(android.graphics.ColorMatrixColorFilter(it)) }
    }
    canvas.drawBitmap(base512, 0f, 0f, paint)
    canvas.restore()

    val cleanText = text.trim()
    if (cleanText.isNotEmpty()) {
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor
            this.textSize = textSizePx
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
            setShadowLayer(6f, 0f, 3f, Color.argb(140, 0, 0, 0))
        }
        val metrics = textPaint.fontMetrics
        val baseline = size / 2f + textOffsetYPx - (metrics.ascent + metrics.descent) / 2f
        canvas.drawText(cleanText, size / 2f, baseline, textPaint)
    }
    return out
}

/** Presets de filtro del editor (matrices simples y predecibles). */
internal fun stickerFilterMatrix(preset: String): ColorMatrix? = when (preset) {
    "Vívido" -> ColorMatrix().apply { setSaturation(1.45f) }
    "Suave" -> ColorMatrix().apply { setSaturation(0.55f) }
    "Mono" -> ColorMatrix().apply { setSaturation(0f) }
    "Cálido" -> ColorMatrix(
        floatArrayOf(
            1.10f, 0f, 0f, 0f, 12f,
            0f, 1.02f, 0f, 0f, 4f,
            0f, 0f, 0.90f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    else -> null // "Original"
}
