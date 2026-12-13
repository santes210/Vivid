package com.vivid.app.presentation.stories

import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.navigation.NavController
import coil3.compose.rememberAsyncImagePainter
import com.google.firebase.auth.FirebaseAuth
import com.vivid.app.R
import com.vivid.app.presentation.create.MusicSelectorBottomSheet
import com.vivid.app.presentation.create.MusicTrack
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividSpace
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.ui.components.VividCelebrationIcon
import com.vivid.app.ui.components.pressPrimaryButtonShape
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * Crear Story — Material You 3 Expressive.
 *
 * FIX (2026-08-15): la Column no tenía scroll y la preview 9:16 a ancho
 * completo empujaba música, texto y el botón Publicar FUERA de la pantalla
 * (por eso "no funcionaba" Publicar: era inalcanzable). Ahora:
 *   - El botón Publicar vive en un bottomBar fijo: SIEMPRE visible.
 *   - El contenido hace scroll (verticalScroll).
 *   - La preview tiene altura contenida (max 420dp) manteniendo 9:16.
 *   - Formas del sistema expresivo (VividExpressiveShapes), no radios sueltos.
 *
 * Lo que ya hacía y se conserva:
 *   - Música del APK (assets) y del dispositivo + recorte a 15s.
 *   - Compresión de foto (ImageCompressor) y video (VideoCompressor).
 *   - expiresAt = 24h; limpieza Firestore+B2 al expirar (cleanExpiredStories).
 */
@OptIn(ExperimentalMaterial3Api::class)
@UnstableApi
@Composable
fun CreateStoryScreen(
    navController: NavController,
    viewModel: CreateStoryViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val publishInteraction = remember { MutableInteractionSource() }
    val state by viewModel.state.collectAsState()
    var mediaUri by remember { mutableStateOf<Uri?>(null) }
    var mediaType by remember { mutableStateOf<MediaKind?>(null) }
    var caption by remember { mutableStateOf("") }
    // Audiencia: false = todos (según privacidad de cuenta); true = solo
    // mejores amigos (closeFriends del autor).
    var closeFriendsOnly by remember { mutableStateOf(false) }
    var closeFriendsCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        if (uid.isNotBlank()) {
            closeFriendsCount = runCatching {
                com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("users").document(uid).get()
                    .await()
                    .get("closeFriends").let { (it as? List<*>)?.size ?: 0 }
            }.getOrDefault(0)
        }
    }

    // Overlays interactivos (dibujo / encuesta / enlace): en foto se queman
    // en el bitmap al publicar; en vídeo viajan como metadatos en el doc.
    var drawStrokes by remember { mutableStateOf<List<DrawStroke>>(emptyList()) }
    var currentStroke by remember { mutableStateOf<List<Pair<Float, Float>>?>(null) }
    var drawMode by remember { mutableStateOf(false) }
    var drawColor by remember { mutableStateOf(android.graphics.Color.WHITE) }
    var pollOverlay by remember { mutableStateOf<StoryOverlay.PollOverlay?>(null) }
    var linkOverlay by remember { mutableStateOf<StoryOverlay.LinkOverlay?>(null) }
    var showPollDialog by remember { mutableStateOf(false) }
    var showLinkDialog by remember { mutableStateOf(false) }
    var previewSize by remember { mutableStateOf(IntSize.Zero) }
    val publishScope = rememberCoroutineScope()

    // Al cambiar de medio se limpia el lienzo: los trazos eran del anterior.
    LaunchedEffect(mediaUri) {
        drawStrokes = emptyList()
        currentStroke = null
        drawMode = false
        pollOverlay = null
        linkOverlay = null
    }

    // Música: soporta tanto APK (asset) como dispositivo (Uri)
    var selectedTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var selectedAudioUri by remember { mutableStateOf<Uri?>(null) }
    var audioFileName by remember { mutableStateOf<String?>(null) }
    var showMusicSheet by remember { mutableStateOf(false) }

    // Trim de audio a 15s
    var pendingTrimUri by remember { mutableStateOf<Uri?>(null) }
    var pendingTrimTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var showTrimSheet by remember { mutableStateOf(false) }

    val backStackEntry = navController.currentBackStackEntry
    val recordedFlow = backStackEntry?.savedStateHandle?.getStateFlow("recordedVideo", "")
    val recordedPathState = recordedFlow?.collectAsState(initial = "")
    val recordedPath = recordedPathState?.value ?: ""

    // Limpieza oportunista: borra stories propias ya expiradas (Firestore + B2)
    LaunchedEffect(Unit) {
        FirebaseAuth.getInstance().currentUser?.uid?.let { uid ->
            viewModel.cleanExpiredStories(uid)
        }
    }

    LaunchedEffect(recordedPath) {
        if (recordedPath.isNotBlank()) {
            mediaUri = Uri.parse(recordedPath)
            mediaType = MediaKind.VIDEO
            viewModel.reset()
            backStackEntry?.savedStateHandle?.remove<String>("recordedVideo")
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            mediaUri = it
            mediaType = MediaKind.PHOTO
            selectedAudioUri = null
            selectedTrack = null
            audioFileName = null
            viewModel.reset()
        }
    }

    val videoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        uri?.let {
            mediaUri = it
            mediaType = MediaKind.VIDEO
            viewModel.reset()
        }
    }

    val fallbackImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            mediaUri = it
            mediaType = MediaKind.PHOTO
            selectedAudioUri = null
            selectedTrack = null
            audioFileName = null
            viewModel.reset()
        }
    }
    val fallbackVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            mediaUri = it
            mediaType = MediaKind.VIDEO
            viewModel.reset()
        }
    }

    // Helper para resolver nombre de archivo de audio del dispositivo
    fun resolveAudioName(uri: Uri): String {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (cursor.moveToFirst() && nameIdx >= 0) cursor.getString(nameIdx) else "audio"
            } ?: "audio"
        } catch (_: Exception) { "audio" }
    }

    LaunchedEffect(state) {
        if (state is CreateStoryUiState.Success) {
            delay(800)
            navController.popBackStack()
        }
    }

    val isBusy = state !is CreateStoryUiState.Idle &&
        state !is CreateStoryUiState.Error &&
        state !is CreateStoryUiState.Success

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Crear story", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar")
                    }
                },
                actions = {
                    // Chip informativo 24h — expressive, comunica la regla del producto
                    Surface(
                        shape = VividExpressiveShapes.ChipSelected,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.padding(end = VividSpace.s)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Schedule,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(VividSpace.xxs))
                            Text(
                                "24 h",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                // El Scaffold de navegación ya aplica safeDrawing: no
                // re-consumir los top insets (doble padding de status bar).
                windowInsets = WindowInsets(0, 0, 0, 0)
            )
        },
        // FIX CLAVE: el botón Publicar vive aquí, anclado abajo, SIEMPRE visible.
        bottomBar = {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                tonalElevation = 3.dp
            ) {
                Column(
                    // El Scaffold de navegación (safeDrawing) ya empuja esta
                    // bottomBar por encima de la nav bar: el
                    // navigationBarsPadding() anterior la pagaba dos veces.
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = VividSpace.m, vertical = VividSpace.s)
                ) {
                    (state as? CreateStoryUiState.Error)?.let { err ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                            shape = VividExpressiveShapes.SmallCard,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(VividSpace.s),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Spacer(Modifier.width(VividSpace.xs))
                                Text(
                                    err.message,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = { viewModel.reset() }) {
                                    Text("Reintentar", color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    Button(
                        onClick = {
                            mediaUri?.let { uri ->
                                when (mediaType) {
                                    MediaKind.VIDEO -> {
                                        // Resolver audio: si es asset del APK, copiar a cache y obtener Uri
                                        val finalAudioUri = when {
                                            selectedAudioUri != null -> selectedAudioUri
                                            selectedTrack?.assetFile != null -> {
                                                try {
                                                    val assetPath = selectedTrack!!.assetFile!!
                                                    val input = context.assets.open(assetPath)
                                                    val tempFile = java.io.File(
                                                        context.cacheDir,
                                                        "story_asset_${System.currentTimeMillis()}_${assetPath.substringAfterLast("/")}"
                                                    )
                                                    tempFile.outputStream().use { out -> input.copyTo(out) }
                                                    input.close()
                                                    Uri.fromFile(tempFile)
                                                } catch (e: Exception) { null }
                                            }
                                            selectedTrack?.uri != null -> selectedTrack?.uri
                                            else -> null
                                        }
                                        viewModel.publishVideoStory(
                                            context, uri, caption, finalAudioUri,
                                            audience = if (closeFriendsOnly) "close_friends" else "public",
                                            overlays = buildList {
                                                if (drawStrokes.isNotEmpty()) {
                                                    add(StoryOverlay.DrawOverlay(strokes = drawStrokes))
                                                }
                                                pollOverlay?.let { add(it) }
                                                linkOverlay?.let { add(it) }
                                            }
                                        )
                                    }
                                    MediaKind.PHOTO -> {
                                        // Foto: los overlays se queman en el
                                        // bitmap antes de subir (mismo resultado
                                        // que ver el visor en una foto).
                                        val photoOverlays = buildList {
                                            if (drawStrokes.isNotEmpty()) {
                                                add(StoryOverlay.DrawOverlay(strokes = drawStrokes))
                                            }
                                            pollOverlay?.let { add(it) }
                                            linkOverlay?.let { add(it) }
                                        }
                                        if (photoOverlays.isEmpty()) {
                                            viewModel.publishPhotoStory(context, uri, caption, if (closeFriendsOnly) "close_friends" else "public")
                                        } else {
                                            publishScope.launch {
                                                val rendered = withContext(Dispatchers.IO) {
                                                    renderStoryPhotoWithOverlays(context, uri, photoOverlays)
                                                }
                                                viewModel.publishPhotoStory(context, rendered, caption, if (closeFriendsOnly) "close_friends" else "public")
                                            }
                                        }
                                    }
                                    null -> {}
                                }
                            }
                        },
                        enabled = mediaUri != null && !isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        interactionSource = publishInteraction,
                shape = pressPrimaryButtonShape(publishInteraction)
                    ) {
                        if (isBusy) {
                            LoadingIndicator(
                                modifier = Modifier.size(22.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                polygons = VividMaterialShapes.LoadingSequence
                            )
                            Spacer(Modifier.width(10.dp))
                            val label = when (state) {
                                is CreateStoryUiState.Trimming -> "Recortando 15s…"
                                is CreateStoryUiState.Compressing -> "Comprimiendo…"
                                is CreateStoryUiState.MixingAudio -> "Mezclando audio…"
                                is CreateStoryUiState.Watermarking -> "Marca de agua…"
                                is CreateStoryUiState.Uploading -> "Subiendo…"
                                else -> "Publicando…"
                            }
                            Text(label)
                        } else if (state is CreateStoryUiState.Success) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null)
                            Spacer(Modifier.width(VividSpace.xs))
                            Text("¡Publicada!", fontWeight = FontWeight.Bold)
                        } else {
                            Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                            Spacer(Modifier.width(VividSpace.xs))
                            Text("Publicar story", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // FIX CLAVE: scroll — antes el contenido se cortaba sin remedio
                .verticalScroll(rememberScrollState())
                .padding(horizontal = VividSpace.m),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(VividSpace.xs))

            // ── Preview 9:16 con altura CONTENIDA (antes devoraba la pantalla) ──
            Card(
                shape = VividExpressiveShapes.HeroCard,
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(containerColor = Color.Black)
            ) {
                Box(
                    modifier = Modifier
                        .heightIn(max = 420.dp)
                        .aspectRatio(9f / 16f, matchHeightConstraintsFirst = true)
                        .clip(VividExpressiveShapes.HeroCard)
                        .onSizeChanged { previewSize = it },
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        mediaUri == null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.padding(VividSpace.l)
                            ) {
                                Surface(
                                    shape = VividExpressiveShapes.SelectedContainerActive,
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    modifier = Modifier.size(80.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                        Icon(
                                            Icons.Default.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(40.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(VividSpace.m))
                                Text(
                                    "Elige foto o video",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                                )
                                Text(
                                    "Dura 24 horas y se borra sola",
                                    color = Color.White.copy(alpha = 0.7f),
                                    style = MaterialTheme.typography.bodySmall,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                        mediaType == MediaKind.VIDEO -> VideoPreview(mediaUri!!)
                        else -> Image(
                            painter = rememberAsyncImagePainter(mediaUri),
                            contentScale = ContentScale.Fit,
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // ── Overlays interactivos (dibujo / encuesta / enlace) ──
                    if (mediaUri != null) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(drawMode, drawColor) {
                                    if (!drawMode) return@pointerInput
                                    detectDragGestures(
                                        onDragStart = { offset ->
                                            currentStroke = listOf(
                                                (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) to
                                                    (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            )
                                        },
                                        onDrag = { change, _ ->
                                            change.consume()
                                            val px = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            val py = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            currentStroke = (currentStroke ?: emptyList()) + (px to py)
                                        },
                                        onDragEnd = {
                                            val stroke = currentStroke
                                            if (stroke != null && stroke.size > 1) {
                                                drawStrokes = drawStrokes + DrawStroke(stroke, drawColor)
                                            }
                                            currentStroke = null
                                        },
                                        onDragCancel = { currentStroke = null }
                                    )
                                }
                        ) {
                            val allStrokes = buildList {
                                addAll(drawStrokes)
                                currentStroke?.let { add(DrawStroke(it, drawColor)) }
                            }
                            for (stroke in allStrokes) {
                                if (stroke.points.size < 2) continue
                                val path = Path().apply {
                                    stroke.points.forEachIndexed { index, point ->
                                        val px = point.first * size.width
                                        val py = point.second * size.height
                                        if (index == 0) moveTo(px, py) else lineTo(px, py)
                                    }
                                }
                                drawPath(
                                    path,
                                    color = Color(stroke.color),
                                    style = Stroke(width = stroke.width * size.width, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )
                            }
                        }

                        pollOverlay?.let { poll ->
                            StoryPollPreviewCard(
                                poll = poll,
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (poll.x * previewSize.width).toInt(),
                                            (poll.y * previewSize.height).toInt()
                                        )
                                    }
                                    .pointerInput(poll.id) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val w = previewSize.width.coerceAtLeast(1)
                                            val h = previewSize.height.coerceAtLeast(1)
                                            pollOverlay = poll.copy(
                                                x = (poll.x + dragAmount.x / w).coerceIn(0.15f, 0.85f),
                                                y = (poll.y + dragAmount.y / h).coerceIn(0.1f, 0.9f)
                                            )
                                        }
                                    }
                            )
                        }
                        linkOverlay?.let { link ->
                            StoryLinkPreviewPill(
                                link = link,
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (link.x * previewSize.width).toInt(),
                                            (link.y * previewSize.height).toInt()
                                        )
                                    }
                                    .pointerInput(link.id) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val w = previewSize.width.coerceAtLeast(1)
                                            val h = previewSize.height.coerceAtLeast(1)
                                            linkOverlay = link.copy(
                                                x = (link.x + dragAmount.x / w).coerceIn(0.15f, 0.85f),
                                                y = (link.y + dragAmount.y / h).coerceIn(0.1f, 0.9f)
                                            )
                                        }
                                    }
                            )
                        }
                    }

                    if (mediaType == MediaKind.VIDEO && mediaUri != null) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.6f),
                            shape = VividExpressiveShapes.ChipSelected,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(VividSpace.s)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Default.ContentCut,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Auto-recorte 15s", color = Color.White, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    when (val s = state) {
                        is CreateStoryUiState.Trimming -> ProgressOverlay("Recortando a 15s… ${s.percent}%")
                        is CreateStoryUiState.Compressing -> ProgressOverlay("Comprimiendo… ${s.percent}%")
                        is CreateStoryUiState.MixingAudio -> ProgressOverlay("Mezclando audio… ${s.percent}%")
                        is CreateStoryUiState.Watermarking -> ProgressOverlay("Marca de agua… ${s.percent}%")
                        is CreateStoryUiState.Uploading -> ProgressOverlay("Subiendo… ${s.percent}%")
                        is CreateStoryUiState.SavingMetadata -> ProgressOverlay("Guardando…")
                        is CreateStoryUiState.Success -> ProgressOverlay(
                            stringResource(R.string.published_title),
                            success = true
                        )
                        else -> {}
                    }
                }
            }

            Spacer(Modifier.height(VividSpace.m))

            // ── Herramientas de overlay (dibujo / encuesta / enlace) ──
            if (mediaUri != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalButton(
                        onClick = { drawMode = !drawMode },
                        shape = VividExpressiveShapes.SecondaryButton,
                        colors = if (drawMode) {
                            ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                        } else {
                            ButtonDefaults.filledTonalButtonColors()
                        }
                    ) { Text(if (drawMode) "Dibujando…" else "Dibujar") }
                    if (drawStrokes.isNotEmpty()) {
                        FilledTonalButton(
                            onClick = { drawStrokes = drawStrokes.dropLast(1) },
                            shape = VividExpressiveShapes.SecondaryButton
                        ) { Text("Deshacer") }
                    }
                    FilledTonalButton(
                        onClick = { showPollDialog = true },
                        shape = VividExpressiveShapes.SecondaryButton
                    ) { Text("Encuesta") }
                    FilledTonalButton(
                        onClick = { showLinkDialog = true },
                        shape = VividExpressiveShapes.SecondaryButton
                    ) { Text("Enlace") }
                }
                if (drawMode) {
                    Spacer(Modifier.height(VividSpace.xs))
                    Row(horizontalArrangement = Arrangement.spacedBy(VividSpace.s)) {
                        listOf(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.BLACK,
                            0xFFE53935.toInt(),
                            0xFFFFEB3B.toInt(),
                            0xFF00BCD4.toInt()
                        ).forEach { colorValue ->
                            Surface(
                                shape = CircleShape,
                                color = Color(colorValue),
                                border = if (drawColor == colorValue) {
                                    BorderStroke(3.dp, MaterialTheme.colorScheme.primary)
                                } else {
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                                },
                                modifier = Modifier
                                    .size(32.dp)
                                    .clickable { drawColor = colorValue }
                            ) {}
                        }
                    }
                }
                Spacer(Modifier.height(VividSpace.s))
            }

            if (mediaUri == null) {
                // ── Selección de medio: tiles expresivos ──
                Row(
                    horizontalArrangement = Arrangement.spacedBy(VividSpace.s),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    FilledTonalButton(
                        onClick = {
                            try {
                                videoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                            } catch (_: Exception) { fallbackVideoLauncher.launch("video/*") }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = VividExpressiveShapes.SecondaryButton,
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(Icons.Default.VideoLibrary, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Video")
                    }
                    FilledTonalButton(
                        onClick = {
                            try {
                                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            } catch (_: Exception) { fallbackImageLauncher.launch("image/*") }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp),
                        shape = VividExpressiveShapes.SecondaryButton
                    ) {
                        Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Foto")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { navController.navigate("camera_video") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = VividExpressiveShapes.PrimaryButton
                ) {
                    Icon(Icons.Default.Videocam, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Grabar video ahora")
                }
            } else {
                // ── Música (video): card expresiva con MusicSelectorBottomSheet ──
                if (mediaType == MediaKind.VIDEO) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = VividExpressiveShapes.MediumCard,
                        colors = CardDefaults.cardColors(
                            containerColor = if (selectedTrack != null) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        border = if (selectedTrack != null) BorderStroke(
                            1.dp,
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                        ) else null
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Surface(
                                shape = VividExpressiveShapes.AvatarSquircle,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(44.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Icon(
                                        Icons.Filled.MusicNote,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(VividSpace.s))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    if (selectedTrack != null) selectedTrack!!.title else stringResource(R.string.create_add_music),
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = if (selectedTrack != null) MaterialTheme.colorScheme.onPrimaryContainer
                                    else MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1
                                )
                                Text(
                                    if (selectedTrack != null) "${selectedTrack!!.artist} • ${selectedTrack!!.mood}"
                                    else "Del dispositivo o de la app",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                            if (selectedTrack != null) {
                                IconButton(onClick = {
                                    selectedTrack = null
                                    selectedAudioUri = null
                                    audioFileName = null
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Quitar música")
                                }
                            }
                            FilledTonalButton(
                                onClick = { showMusicSheet = true },
                                shape = VividExpressiveShapes.SegmentedControl
                            ) {
                                Text(if (selectedTrack != null) "Cambiar" else "Elegir")
                            }
                        }
                    }
                    Spacer(Modifier.height(VividSpace.s))
                } else {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = VividExpressiveShapes.SmallCard,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
                    ) {
                        Row(
                            modifier = Modifier.padding(VividSpace.s),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.width(VividSpace.xs))
                            Text(
                                "Para stories con música usa video. Con foto, la música viene pronto.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(Modifier.height(VividSpace.s))
                }

                Row(horizontalArrangement = Arrangement.spacedBy(VividSpace.s), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            mediaUri = null
                            mediaType = null
                            selectedTrack = null
                            selectedAudioUri = null
                            audioFileName = null
                            viewModel.reset()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                        shape = VividExpressiveShapes.SecondaryButton
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Cambiar")
                    }
                    if (mediaType == MediaKind.VIDEO) {
                        Button(
                            onClick = { showMusicSheet = true },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp),
                            shape = VividExpressiveShapes.SecondaryButton
                        ) {
                            Icon(Icons.Default.MusicNote, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Música")
                        }
                    }
                }
            }

            Spacer(Modifier.height(VividSpace.m))

            // ── Audiencia de la story ──
            Text(
                "Quién puede verla",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(VividSpace.xxs))
            Row(
                horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                modifier = Modifier.fillMaxWidth()
            ) {
                FilterChip(
                    selected = !closeFriendsOnly,
                    onClick = { closeFriendsOnly = false },
                    label = { Text("Todos") },
                    leadingIcon = {
                        Icon(Icons.Default.Public, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
                FilterChip(
                    selected = closeFriendsOnly,
                    onClick = { closeFriendsOnly = true },
                    label = { Text("Mejores amigos") },
                    leadingIcon = {
                        Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                )
            }
            if (closeFriendsOnly && closeFriendsCount == 0) {
                Text(
                    "No tienes mejores amigos: esta story solo la verás tú. Añádelos en Ajustes → Mejores amigos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.height(VividSpace.s))

            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it },
                label = { Text("Texto") },
                placeholder = { Text("Escribe algo…") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 2,
                shape = VividExpressiveShapes.FieldFocused,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                )
            )

            Spacer(Modifier.height(VividSpace.l))
        }
    }

    if (showPollDialog) {
        StoryPollDialog(
            initial = pollOverlay,
            onDismiss = { showPollDialog = false },
            onConfirm = { pollOverlay = it; showPollDialog = false }
        )
    }
    if (showLinkDialog) {
        StoryLinkDialog(
            initial = linkOverlay,
            onDismiss = { showLinkDialog = false },
            onConfirm = { linkOverlay = it; showLinkDialog = false }
        )
    }

    if (showMusicSheet) {
        MusicSelectorBottomSheet(
            selected = selectedTrack,
            selectedUri = selectedAudioUri,
            musicVolume = 1f,
            originalVolume = 0.3f,
            onDismiss = { showMusicSheet = false },
            onSelected = { track, uri ->
                // Si el usuario eligió audio del dispositivo (uri != null) → ofrecer recorte a 15s
                if (uri != null) {
                    pendingTrimTrack = track
                    pendingTrimUri = uri
                    showTrimSheet = true
                    showMusicSheet = false
                } else if (track.assetFile != null) {
                    // Asset del APK: copiar a cache y ofrecer recorte también
                    try {
                        val assetPath = track.assetFile
                        val input = context.assets.open(assetPath)
                        val tempFile = java.io.File(
                            context.cacheDir,
                            "story_asset_${System.currentTimeMillis()}_${assetPath.substringAfterLast("/")}"
                        )
                        tempFile.outputStream().use { out -> input.copyTo(out) }
                        input.close()
                        val assetUri = Uri.fromFile(tempFile)
                        pendingTrimTrack = track
                        pendingTrimUri = assetUri
                        showTrimSheet = true
                        showMusicSheet = false
                    } catch (_: Exception) {
                        // Si falla el copy, usar directo sin recorte
                        selectedTrack = track
                        selectedAudioUri = uri
                        audioFileName = track.title
                        showMusicSheet = false
                    }
                } else {
                    selectedTrack = track
                    selectedAudioUri = uri
                    audioFileName = track.title
                    showMusicSheet = false
                }
            },
            onRemove = { selectedTrack = null; selectedAudioUri = null; audioFileName = null },
            onVolumeChange = { _, _ -> }
        )
    }

    if (showTrimSheet && pendingTrimUri != null) {
        com.vivid.app.presentation.create.AudioTrimBottomSheet(
            audioUri = pendingTrimUri!!,
            originalName = pendingTrimTrack?.title ?: "Audio",
            onDismiss = {
                // Si cancela recorte, usar original sin recortar
                showTrimSheet = false
                selectedTrack = pendingTrimTrack
                selectedAudioUri = pendingTrimUri
                audioFileName = pendingTrimTrack?.title
                pendingTrimUri = null
                pendingTrimTrack = null
            },
            onTrimConfirmed = { trimmedUri, startMs, endMs ->
                selectedTrack = pendingTrimTrack?.copy(
                    title = "${pendingTrimTrack?.title} (${(endMs - startMs) / 1000}s recorte)",
                    durationLabel = "${(endMs - startMs) / 1000}s"
                ) ?: pendingTrimTrack
                selectedAudioUri = trimmedUri
                audioFileName = "${pendingTrimTrack?.title} recortado ${startMs / 1000}-${endMs / 1000}s"
                showTrimSheet = false
                pendingTrimUri = null
                pendingTrimTrack = null
            }
        )
    }
}

private enum class MediaKind { PHOTO, VIDEO }

@Composable
private fun StoryPollPreviewCard(poll: StoryOverlay.PollOverlay, modifier: Modifier = Modifier) {
    Surface(
        shape = VividExpressiveShapes.MediumCard,
        color = Color(0xFF18181C).copy(alpha = 0.92f),
        contentColor = Color.White,
        modifier = modifier.width(220.dp)
    ) {
        Column(
            modifier = Modifier.padding(VividSpace.s),
            verticalArrangement = Arrangement.spacedBy(VividSpace.xxs)
        ) {
            Text(poll.question, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
            Surface(shape = VividExpressiveShapes.ChipSelected, color = Color.White.copy(alpha = 0.14f)) {
                Text(poll.optionA, modifier = Modifier.padding(horizontal = VividSpace.s, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            }
            Surface(shape = VividExpressiveShapes.ChipSelected, color = Color.White.copy(alpha = 0.14f)) {
                Text(poll.optionB, modifier = Modifier.padding(horizontal = VividSpace.s, vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun StoryLinkPreviewPill(link: StoryOverlay.LinkOverlay, modifier: Modifier = Modifier) {
    Surface(
        shape = VividExpressiveShapes.ChipSelected,
        color = Color.White,
        contentColor = Color.Black,
        modifier = modifier
    ) {
        Text(
            text = link.label.ifBlank {
                link.url.substringAfter("://").substringBefore('/')
            },
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.xs)
        )
    }
}

@Composable
private fun StoryPollDialog(
    initial: StoryOverlay.PollOverlay?,
    onDismiss: () -> Unit,
    onConfirm: (StoryOverlay.PollOverlay) -> Unit
) {
    var question by remember { mutableStateOf(initial?.question ?: "") }
    var optionA by remember { mutableStateOf(initial?.optionA ?: "") }
    var optionB by remember { mutableStateOf(initial?.optionB ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Encuesta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(VividSpace.s)) {
                OutlinedTextField(value = question, onValueChange = { question = it }, label = { Text("Pregunta") }, singleLine = true)
                OutlinedTextField(value = optionA, onValueChange = { optionA = it }, label = { Text("Opción 1") }, singleLine = true)
                OutlinedTextField(value = optionB, onValueChange = { optionB = it }, label = { Text("Opción 2") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                enabled = question.isNotBlank() && optionA.isNotBlank() && optionB.isNotBlank(),
                onClick = {
                    onConfirm(
                        StoryOverlay.PollOverlay(
                            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                            x = initial?.x ?: 0.5f,
                            y = initial?.y ?: 0.62f,
                            question = question.trim(),
                            optionA = optionA.trim(),
                            optionB = optionB.trim()
                        )
                    )
                }
            ) { Text("Añadir") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun StoryLinkDialog(
    initial: StoryOverlay.LinkOverlay?,
    onDismiss: () -> Unit,
    onConfirm: (StoryOverlay.LinkOverlay) -> Unit
) {
    var url by remember { mutableStateOf(initial?.url ?: "") }
    var label by remember { mutableStateOf(initial?.label ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enlace") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(VividSpace.s)) {
                OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text("URL (web o de perfil)") }, singleLine = true)
                OutlinedTextField(value = label, onValueChange = { label = it }, label = { Text("Texto del sticker (opcional)") }, singleLine = true)
            }
        },
        confirmButton = {
            TextButton(
                enabled = url.isNotBlank(),
                onClick = {
                    val clean = url.trim()
                    onConfirm(
                        StoryOverlay.LinkOverlay(
                            id = initial?.id ?: java.util.UUID.randomUUID().toString(),
                            x = initial?.x ?: 0.5f,
                            y = initial?.y ?: 0.78f,
                            url = if (clean.startsWith("http://") || clean.startsWith("https://")) clean else "https://$clean",
                            label = label.trim()
                        )
                    )
                }
            ) { Text("Añadir") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

/** Quema los overlays en el bitmap de la foto (mismo pipeline que el editor huérfano). */
private fun renderStoryPhotoWithOverlays(
    context: android.content.Context,
    uri: Uri,
    overlays: List<StoryOverlay>
): Uri {
    return try {
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it)
        } ?: return uri
        val rendered = StoryOverlayRenderer.renderOverlays(bitmap, overlays)
        val outFile = java.io.File(context.cacheDir, "story_overlay_${System.currentTimeMillis()}.jpg")
        outFile.outputStream().use { out ->
            rendered.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        }
        if (rendered !== bitmap) rendered.recycle()
        bitmap.recycle()
        Uri.fromFile(outFile)
    } catch (_: Exception) {
        uri
    }
}

@Composable
private fun VideoPreview(uri: Uri) {
    val context = LocalContext.current
    val player = remember(uri) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(uri))
            repeatMode = ExoPlayer.REPEAT_MODE_ALL
            volume = 0f
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(
        factory = { ctx -> PlayerView(ctx).apply { useController = false; this.player = player } },
        modifier = Modifier.fillMaxSize()
    )
}

@Composable
private fun ProgressOverlay(label: String, success: Boolean = false) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (success) VividCelebrationIcon(size = 72.dp)
            else LoadingIndicator(modifier = Modifier.size(64.dp), color = Color.White, polygons = VividMaterialShapes.LoadingSequence)
            Spacer(Modifier.height(VividSpace.s))
            Text(label, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
    }
}
