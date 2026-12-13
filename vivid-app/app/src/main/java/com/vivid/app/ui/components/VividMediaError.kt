package com.vivid.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrokenImage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.vivid.app.R
import com.vivid.app.theme.VividSpace

/**
 * Estado de error único para previews/imágenes que no cargan (URL firmada
 * caducada, sin red, 404…): antes cada pantalla improvisaba el suyo — el
 * Feed tenía icono+texto+reintentar, Explorar un bloque de color plano y
 * Perfil un icono genérico. Este componente unifica los tres.
 *
 * [onRetry] opcional: re-disparar la carga (p. ej. re-firmar y reintentar).
 * [containerColor]: fondo; por defecto el mismo `surfaceContainerLow` de
 * las celdas de grid para que la celda no parpadee al pasar a error.
 */
@Composable
fun VividMediaError(
    modifier: Modifier = Modifier,
    message: String? = null,
    onRetry: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow
) {
    Column(
        modifier = modifier.fillMaxSize().background(containerColor).padding(VividSpace.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Filled.BrokenImage,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            modifier = Modifier.size(VividSpace.l)
        )
        Text(
            text = message ?: stringResource(R.string.feed_loading_image_error),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (onRetry != null) {
            TextButton(onClick = onRetry) {
                Text(stringResource(R.string.feed_retry))
            }
        }
    }
}
