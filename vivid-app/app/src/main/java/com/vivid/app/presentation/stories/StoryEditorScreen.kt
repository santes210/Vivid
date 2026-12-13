package com.vivid.app.presentation.stories

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight as ComposeFontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividShapes
import com.vivid.app.theme.VividPaints
import com.vivid.app.theme.VividSpace
import com.vivid.app.ui.components.VividAlertDialog
import com.vivid.app.ui.components.pressPrimaryButtonShape

/**
 * Editor de Story estilo Instagram.
 *
 * Funciones:
 *   - Anadir texto con posicion, color, tamano
 *   - Anadir stickers (emojis) arrastables
 *   - Mover, rotar, escalar con gestos
 *   - Exportar el resultado como bitmap para subir a B2
 *
 * Funciona para fotos Y videos (para video, renderiza los overlays
 * como un bitmap estatico que se superpone al video al exportar).
 */
@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun StoryEditorScreen(
    navController: NavController,
    inputUri: Uri,
    isVideo: Boolean,
    onPublish: (renderedBitmap: Bitmap, overlays: List<StoryOverlay>) -> Unit
) {
    val context = LocalContext.current
    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var videoPlayer by remember { mutableStateOf<ExoPlayer?>(null) }
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var overlays by remember { mutableStateOf<List<StoryOverlay>>(emptyList()) }
    var selectedOverlayId by remember { mutableStateOf<String?>(null) }
    var showTextDialog by remember { mutableStateOf(false) }
    var showStickerSheet by remember { mutableStateOf(false) }
    var showColorPicker by remember { mutableStateOf(false) }
    val nextInteraction = remember { MutableInteractionSource() }

    val density = LocalDensity.current

    // Cargar el bitmap base (para fotos) o thumbnail del video (para preview)
    LaunchedEffect(inputUri) {
        withContext(Dispatchers.IO) {
            if (!isVideo) {
                context.contentResolver.openInputStream(inputUri)?.use {
                    baseBitmap = BitmapFactory.decodeStream(it)
                }
            } else {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(context, inputUri)
                baseBitmap = retriever.getFrameAtTime(
                    500_000,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                )
                retriever.release()
            }
        }
    }

    // Setup del ExoPlayer si es video
    LaunchedEffect(inputUri, isVideo) {
        if (isVideo) {
            videoPlayer = ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(inputUri))
                repeatMode = ExoPlayer.REPEAT_MODE_ALL
                volume = 0f
                prepare()
                playWhenReady = true
            }
        }
    }
    DisposableEffect(videoPlayer) {
        onDispose { videoPlayer?.release() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Editar Story") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                actions = {
                    Button(
                        onClick = {
                            baseBitmap?.let { bmp ->
                                val rendered = StoryOverlayRenderer.renderOverlays(bmp, overlays)
                                onPublish(rendered, overlays)
                            }
                        },
                        enabled = baseBitmap != null,
                        interactionSource = nextInteraction,
                        shape = pressPrimaryButtonShape(nextInteraction)
                    ) {
                        Text("Siguiente")
                    }
                },
                // El Scaffold de navegación ya aplica safeDrawing: no
                // re-consumir los top insets (doble padding de status bar).
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        bottomBar = {
            Surface(
                modifier = Modifier.padding(12.dp),
                shape = MaterialTheme.shapes.extraLarge,
                tonalElevation = 4.dp,
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(horizontal = VividSpace.m, vertical = VividSpace.s),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    EditorToolButton(
                        icon = Icons.Default.TextFields,
                        label = "Texto",
                        onClick = { showTextDialog = true }
                    )
                    EditorToolButton(
                        icon = Icons.Default.EmojiEmotions,
                        label = "Sticker",
                        onClick = { showStickerSheet = true }
                    )
                    if (selectedOverlayId != null) {
                        EditorToolButton(
                            icon = Icons.Default.ColorLens,
                            label = "Color",
                            onClick = { showColorPicker = true }
                        )
                        EditorToolButton(
                            icon = Icons.Default.Delete,
                            label = "Borrar",
                            tint = MaterialTheme.colorScheme.error,
                            onClick = {
                                overlays = overlays.filter { it.id != selectedOverlayId }
                                selectedOverlayId = null
                            }
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            // Base: foto o video
            Box(
                modifier = Modifier
                    .aspectRatio(if (!isVideo && baseBitmap != null)
                        baseBitmap!!.width.toFloat() / baseBitmap!!.height.coerceAtLeast(1) else 9f / 16f)
                    .onSizeChanged { canvasSize = it }
                    .clip(VividExpressiveShapes.Media)
            ) {
                if (isVideo && videoPlayer != null) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                useController = false
                                player = videoPlayer
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                } else if (baseBitmap != null) {
                    Image(
                        bitmap = baseBitmap!!.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }

                // Overlays
                if (canvasSize.width > 0) {
                    overlays.forEach { overlay ->
                        OverlayItem(
                            overlay = overlay,
                            isSelected = overlay.id == selectedOverlayId,
                            onSelect = { selectedOverlayId = overlay.id },
                            onUpdate = { updated ->
                                overlays = overlays.map {
                                    if (it.id == overlay.id) updated else it
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    // Dialog para anadir texto
    if (showTextDialog) {
        TextInputDialog(
            onDismiss = { showTextDialog = false },
            onConfirm = { text ->
                if (text.isNotBlank()) {
                    overlays = overlays + StoryOverlay.TextOverlay(
                        text = text,
                        color = Color.White.toArgb()
                    )
                }
                showTextDialog = false
            }
        )
    }

    // Bottom sheet de stickers
    if (showStickerSheet) {
        ModalBottomSheet(onDismissRequest = { showStickerSheet = false }) {
            StickerPickerContent(
                onPick = { emoji ->
                    overlays = overlays + StoryOverlay.StickerOverlay(emoji = emoji)
                    showStickerSheet = false
                }
            )
        }
    }

    // Color picker
    if (showColorPicker) {
        ColorPickerDialog(
            onPick = { color ->
                overlays = overlays.map {
                    if (it.id != selectedOverlayId) it else when (it) {
                        is StoryOverlay.TextOverlay -> it.copy(color = color)
                        is StoryOverlay.StickerOverlay -> it.copy(color = color)
                        // El dibujo lleva color por trazo; encuesta/enlace no tienen color propio.
                        is StoryOverlay.DrawOverlay -> it
                        is StoryOverlay.PollOverlay -> it
                        is StoryOverlay.LinkOverlay -> it
                    }
                }
                showColorPicker = false
            },
            onDismiss = { showColorPicker = false }
        )
    }
}

@Composable
private fun OverlayItem(
    overlay: StoryOverlay,
    isSelected: Boolean,
    onSelect: () -> Unit,
    onUpdate: (StoryOverlay) -> Unit
) {
    val density = LocalDensity.current
    Box(
        modifier = Modifier
            .offset {
                androidx.compose.ui.unit.IntOffset(
                    x = (overlay.x * 1000).toInt(),  // se posiciona via .offset()
                    y = (overlay.y * 1000).toInt()
                )
            }
            .pointerInput(overlay.id) {
                detectTransformGestures { _, pan, zoom, rotation ->
                    onSelect()
                    val updated = when (overlay) {
                        is StoryOverlay.TextOverlay -> overlay.copy(
                            x = (overlay.x + pan.x / 1000f).coerceIn(0f, 1f),
                            y = (overlay.y + pan.y / 1000f).coerceIn(0f, 1f),
                            scale = (overlay.scale * zoom).coerceIn(0.5f, 3f),
                            rotation = overlay.rotation + rotation
                        )
                        is StoryOverlay.StickerOverlay -> overlay.copy(
                            x = (overlay.x + pan.x / 1000f).coerceIn(0f, 1f),
                            y = (overlay.y + pan.y / 1000f).coerceIn(0f, 1f),
                            scale = (overlay.scale * zoom).coerceIn(0.5f, 3f),
                            rotation = overlay.rotation + rotation
                        )
                        is StoryOverlay.PollOverlay -> overlay.copy(
                            x = (overlay.x + pan.x / 1000f).coerceIn(0f, 1f),
                            y = (overlay.y + pan.y / 1000f).coerceIn(0f, 1f),
                            scale = (overlay.scale * zoom).coerceIn(0.5f, 3f),
                            rotation = overlay.rotation + rotation
                        )
                        is StoryOverlay.LinkOverlay -> overlay.copy(
                            x = (overlay.x + pan.x / 1000f).coerceIn(0f, 1f),
                            y = (overlay.y + pan.y / 1000f).coerceIn(0f, 1f),
                            scale = (overlay.scale * zoom).coerceIn(0.5f, 3f),
                            rotation = overlay.rotation + rotation
                        )
                        // El dibujo es de lienzo completo: no se mueve por gesto.
                        is StoryOverlay.DrawOverlay -> overlay
                    }
                    onUpdate(updated)
                }
            }
            .padding(VividSpace.xs)
            .background(
                color = if (isSelected) Color.White.copy(alpha = 0.2f) else Color.Transparent,
                shape = VividShapes.extraSmall
            )
    ) {
        when (overlay) {
            is StoryOverlay.TextOverlay -> {
                Text(
                    text = overlay.text,
                    color = Color(overlay.color),
                    fontSize = (overlay.fontSizeSp * overlay.scale).sp,
                    fontWeight = if (overlay.fontWeight == FontWeight.BOLD)
                        ComposeFontWeight.Bold else ComposeFontWeight.Normal,
                    modifier = Modifier
                        .graphicsLayer(rotationZ = overlay.rotation)
                )
            }
            is StoryOverlay.StickerOverlay -> {
                Text(
                    text = overlay.emoji,
                    fontSize = (48 * overlay.scale).sp,
                    modifier = Modifier
                        .graphicsLayer(rotationZ = overlay.rotation)
                )
            }
            is StoryOverlay.DrawOverlay -> {
                // Los trazos se pintan sobre el bitmap al exportar; aqui no
                // hay capa de dibujo interactiva en este editor legacy.
            }
            is StoryOverlay.PollOverlay -> {
                Text(
                    text = overlay.question,
                    color = Color.White,
                    fontSize = (20 * overlay.scale).sp,
                    fontWeight = ComposeFontWeight.Bold,
                    modifier = Modifier
                        .graphicsLayer(rotationZ = overlay.rotation)
                )
            }
            is StoryOverlay.LinkOverlay -> {
                Text(
                    text = overlay.label.ifBlank { overlay.url },
                    color = Color.White,
                    fontSize = (18 * overlay.scale).sp,
                    modifier = Modifier
                        .graphicsLayer(rotationZ = overlay.rotation)
                )
            }
        }
    }
}

@Composable
private fun EditorToolButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = MaterialTheme.colorScheme.onSurface
) {
    FilledTonalButton(onClick = onClick, shape = MaterialTheme.shapes.extraLarge,
        colors = ButtonDefaults.filledTonalButtonColors(contentColor = tint)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun TextInputDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    VividAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Agregar texto") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Escribe...") },
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text) }) { Text("OK") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
        }
    )
}

@Composable
private fun StickerPickerContent(onPick: (String) -> Unit) {
    Column(modifier = Modifier.padding(VividSpace.m)) {
        Text(
            "Elige un sticker",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(bottom = VividSpace.s)
        )
        StickerLibrary.categories.forEach { (category, stickers) ->
            Text(
                category,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = VividSpace.xxs)
            )
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                modifier = Modifier.padding(bottom = VividSpace.xs)
            ) {
                items(stickers) { emoji ->
                    Text(
                        emoji,
                        fontSize = 32.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .padding(VividSpace.s)
                            .clickable { onPick(emoji) }
                    )
                }
            }
        }
        Spacer(Modifier.height(VividSpace.m))
    }
}

@Composable
private fun ColorPickerDialog(onPick: (Int) -> Unit, onDismiss: () -> Unit) {
    val colors = VividPaints.StoryText
    VividAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Color") },
        text = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                modifier = Modifier.fillMaxWidth()
            ) {
                colors.forEach { c ->
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(c)
                            .pointerInput(c) {
                                detectTapGestures(onTap = { onPick(c.toArgb()) })
                            }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("OK") }
        }
    )
}
