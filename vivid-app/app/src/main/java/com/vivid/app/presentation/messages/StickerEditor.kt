package com.vivid.app.presentation.messages

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividSpace
import com.vivid.app.util.StickerShape
import com.vivid.app.util.removeStickerBackground
import com.vivid.app.util.renderCustomSticker
import com.vivid.app.util.stickerFilterMatrix
import com.vivid.app.util.stickerSquareBase

/**
 * Editor de stickers personalizados desde una imagen estática:
 * forma, quitar fondo (inundación desde bordes), contorno con color y
 * grosor, rotación, filtros, y texto con color/tamaño/posición.
 * Exporta siempre un PNG transparente de 512×512 (sin GIF).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun StickerEditorDialog(
    source: Bitmap,
    onDismiss: () -> Unit,
    onSave: (Bitmap) -> Unit
) {
    var removeBg by remember { mutableStateOf(false) }
    var bgTolerance by remember { mutableFloatStateOf(35f) }
    var shape by remember { mutableStateOf(StickerShape.ROUNDED) }
    var outlineEnabled by remember { mutableStateOf(true) }
    var outlineColor by remember { mutableIntStateOf(Color.WHITE) }
    var outlineWidth by remember { mutableFloatStateOf(10f) }
    var rotation by remember { mutableFloatStateOf(0f) }
    var filterPreset by remember { mutableStateOf("Original") }
    var stickerText by remember { mutableStateOf("") }
    var textColor by remember { mutableIntStateOf(Color.BLACK) }
    var textSize by remember { mutableFloatStateOf(52f) }
    var textOffsetY by remember { mutableFloatStateOf(150f) }

    val base = remember(source, removeBg, bgTolerance.toInt()) {
        val square = stickerSquareBase(source)
        if (removeBg) removeStickerBackground(square, bgTolerance.toInt().coerceIn(0, 100)) else square
    }
    val rendered = remember(
        base, shape, rotation, outlineEnabled, outlineWidth, outlineColor,
        filterPreset, stickerText, textColor, textSize, textOffsetY
    ) {
        renderCustomSticker(
            base512 = base,
            shape = shape,
            rotationDeg = rotation,
            outlineEnabled = outlineEnabled,
            outlineWidthPx = outlineWidth,
            outlineColor = outlineColor,
            colorMatrix = stickerFilterMatrix(filterPreset),
            text = stickerText,
            textColor = textColor,
            textSizePx = textSize,
            textOffsetYPx = textOffsetY
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surfaceContainerLowest
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                CenterAlignedTopAppBar(
                    title = { Text("Crear sticker", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    },
                    actions = {
                        FilledTonalButton(onClick = { onSave(rendered) }) {
                            Icon(Icons.Filled.Check, contentDescription = null)
                            Spacer(Modifier.width(VividSpace.xxs))
                            Text("Guardar")
                        }
                    }
                )

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = VividSpace.m),
                    verticalArrangement = Arrangement.spacedBy(VividSpace.s)
                ) {
                    item {
                        // Vista previa sobre damero (transparencias visibles).
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(280.dp)
                                .clip(VividExpressiveShapes.MediumCard),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val cell = 24.dp.toPx()
                                var y = 0f
                                var row = 0
                                while (y < size.height) {
                                    var x = if (row % 2 == 0) 0f else cell
                                    while (x < size.width) {
                                        drawRect(
                                            color = androidx.compose.ui.graphics.Color(0xFFDDDDDD),
                                            topLeft = Offset(x, y),
                                            size = androidx.compose.ui.geometry.Size(cell, cell)
                                        )
                                        x += cell * 2
                                    }
                                    y += cell
                                    row++
                                }
                            }
                            Image(
                                bitmap = rendered.asImageBitmap(),
                                contentDescription = "Vista previa del sticker",
                                modifier = Modifier.size(240.dp)
                            )
                        }
                    }

                    item {
                        SectionTitle("Forma")
                        Row(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                            StickerShape.entries.forEach { option ->
                                FilterChip(
                                    selected = shape == option,
                                    onClick = { shape = option },
                                    label = {
                                        Text(
                                            when (option) {
                                                StickerShape.NONE -> "Cuadrado"
                                                StickerShape.CIRCLE -> "Círculo"
                                                StickerShape.ROUNDED -> "Redondeado"
                                            }
                                        )
                                    }
                                )
                            }
                        }
                    }

                    item {
                        SectionTitle("Fondo")
                        SwitchRow(
                            title = "Quitar fondo",
                            subtitle = "Borra el fondo desde los bordes",
                            checked = removeBg,
                            onCheckedChange = { removeBg = it }
                        )
                        if (removeBg) {
                            SliderRow("Tolerancia", bgTolerance, 5f..85f) { bgTolerance = it }
                        }
                    }

                    item {
                        SectionTitle("Contorno")
                        SwitchRow(
                            title = "Borde de sticker",
                            subtitle = "Silueta alrededor de la imagen",
                            checked = outlineEnabled,
                            onCheckedChange = { outlineEnabled = it }
                        )
                        if (outlineEnabled) {
                            ColorSwatches(
                                colors = listOf(Color.WHITE, Color.BLACK, Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW),
                                selected = outlineColor
                            ) { outlineColor = it }
                            SliderRow("Grosor", outlineWidth, 2f..28f) { outlineWidth = it }
                        }
                    }

                    item {
                        SectionTitle("Rotación y filtro")
                        SliderRow("Rotación", rotation, -30f..30f) { rotation = it }
                        Spacer(Modifier.height(VividSpace.xxs))
                        Row(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                            listOf("Original", "Vívido", "Suave", "Cálido", "Mono").forEach { preset ->
                                FilterChip(
                                    selected = filterPreset == preset,
                                    onClick = { filterPreset = preset },
                                    label = { Text(preset) }
                                )
                            }
                        }
                    }

                    item {
                        SectionTitle("Texto")
                        OutlinedTextField(
                            value = stickerText,
                            onValueChange = { stickerText = it.take(30) },
                            label = { Text("Texto del sticker (opcional)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (stickerText.isNotBlank()) {
                            ColorSwatches(
                                colors = listOf(Color.BLACK, Color.WHITE, Color.RED, Color.BLUE, Color.GREEN, Color.YELLOW, Color.MAGENTA),
                                selected = textColor
                            ) { textColor = it }
                            SliderRow("Tamaño", textSize, 24f..96f) { textSize = it }
                            SliderRow("Posición vertical", textOffsetY, -200f..200f) { textOffsetY = it }
                        }
                        Spacer(Modifier.height(VividSpace.l))
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
        modifier = Modifier.padding(bottom = VividSpace.xxs)
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun SliderRow(label: String, value: Float, range: ClosedFloatingPointRange<Float>, onChange: (Float) -> Unit) {
    Column {
        Text(
            "$label · ${value.toInt()}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Slider(value = value, onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun ColorSwatches(colors: List<Int>, selected: Int, onPick: (Int) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
        modifier = Modifier.padding(vertical = VividSpace.xs)
    ) {
        colors.forEach { colorValue ->
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(androidx.compose.ui.graphics.Color(colorValue))
                    .border(
                        width = if (selected == colorValue) 3.dp else 1.dp,
                        color = if (selected == colorValue) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape
                    )
                    .clickable { onPick(colorValue) }
            )
        }
    }
}
