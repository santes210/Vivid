package com.vivid.app.presentation.feed

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * Fondos para posts de solo texto ("postType" = "text" en Firestore).
 * El id se guarda en el documento (`textStyle`) y aquí se resuelve el
 * degradado: mismo catálogo en creador, feed, explorar y perfil.
 */
object TextPostStyles {

    data class Style(val id: String, val label: String, val colors: List<Color>)

    val styles: List<Style> = listOf(
        Style("sunset", "Atardecer", listOf(Color(0xFFFB8C00), Color(0xFFE91E63), Color(0xFF8E24AA))),
        Style("ocean", "Océano", listOf(Color(0xFF1565C0), Color(0xFF00897B), Color(0xFF26A69A))),
        Style("forest", "Bosque", listOf(Color(0xFF2E7D32), Color(0xFF558B2F), Color(0xFF9CCC65))),
        Style("candy", "Caramelo", listOf(Color(0xFFF48FB1), Color(0xFFBA68C8), Color(0xFF7986CB))),
        Style("night", "Noche", listOf(Color(0xFF1A237E), Color(0xFF283593), Color(0xFF455A64))),
        Style("lemon", "Limón", listOf(Color(0xFFF9A825), Color(0xFFFB8C00), Color(0xFFF06292)))
    )

    fun byId(id: String?): Style = styles.firstOrNull { it.id == id } ?: styles.first()

    @Composable
    fun brush(id: String?): Brush = Brush.linearGradient(byId(id).colors)
}
