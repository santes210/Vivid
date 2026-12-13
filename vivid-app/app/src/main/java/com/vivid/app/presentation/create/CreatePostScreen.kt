package com.vivid.app.presentation.create

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.InputChip
import androidx.compose.material3.SuggestionChip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material3.*
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.ui.text.style.TextAlign
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.vivid.app.R
import com.vivid.app.data.paging.ExplorePaging
import com.vivid.app.domain.model.PostVisibility
import com.vivid.app.presentation.explore.ExploreTopics
import com.vivid.app.util.Hashtags
import com.vivid.app.theme.SoraFamily
import com.vivid.app.theme.VividSpace
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.ui.components.pressPrimaryButtonShape

private enum class CreateContentType {
    POST,
    STORY,
    REEL
}

/**
 * CreatePostScreen v3 — Material You 3 + Música
 *
 * - Posts ahora pueden llevar música: del dispositivo o de la librería del APK (assets/music)
 * - Diseño Material You 3 completo con colores temáticos por defecto (primaryContainer, secondaryContainer)
 * - Preview grande con Card redondeada
 * - Selector de música estilo Reel
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun CreatePostScreen(
    navController: NavController,
    onPostCreated: () -> Unit = {},
    viewModel: CreatePostViewModel = hiltViewModel()
) {
    var selectedContentType by remember { mutableStateOf(CreateContentType.POST) }
    var altText by remember { mutableStateOf("") }
    var draftBusy by remember { mutableStateOf(false) }
    var caption by remember { mutableStateOf("") }
    var selectedImageUri by remember { mutableStateOf<Uri?>(null) }
    // Carrusel: fotos extra además de la portada (máx. 10 en total).
    var extraImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    // Post de solo texto + estilo de fondo; encuesta opcional; recorte/filtro de foto.
    var textOnly by remember { mutableStateOf(false) }
    var textStyleIndex by remember { mutableStateOf(0) }
    var pollEnabled by remember { mutableStateOf(false) }
    var pollQuestion by remember { mutableStateOf("") }
    var pollOptionA by remember { mutableStateOf("") }
    var pollOptionB by remember { mutableStateOf("") }
    var cropRatio by remember { mutableStateOf<Float?>(null) }
    var photoFilter by remember { mutableStateOf(PhotoFilterPreset.NONE) }
    val publishScope = rememberCoroutineScope()
    // Programación de publicaciones (WorkManager + borrador persistido).
    var showScheduleDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var customDateMillis by remember { mutableLongStateOf(0L) }
    var schedulePreset by remember { mutableIntStateOf(1) }
    var scheduledItems by remember { mutableStateOf<List<com.vivid.app.util.ScheduledPostDraft>>(emptyList()) }
    var scheduledRefreshKey by remember { mutableIntStateOf(0) }
    var isUploading by remember { mutableStateOf(false) }
    var uploadProgress by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Música
    var selectedTrack by remember { mutableStateOf<MusicTrack?>(null) }
    // Audiencia de la publicación: Público o Solo amigos (seguidores).
    var audience by rememberSaveable { mutableStateOf(PostVisibility.PUBLIC) }
    var selectedMusicUri by remember { mutableStateOf<Uri?>(null) }
    var showMusicSheet by remember { mutableStateOf(false) }

    // Trim de audio del dispositivo a 15s
    var pendingTrimUri by remember { mutableStateOf<Uri?>(null) }
    var pendingTrimTrack by remember { mutableStateOf<MusicTrack?>(null) }
    var showTrimSheet by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val msgScheduledEdit = stringResource(R.string.scheduled_edit_toast)
    LaunchedEffect(scheduledRefreshKey) {
        // Multidispositivo: fusiona borradores locales con los del servidor
        // (los del servidor ganan: reflejan.cancelaciones en otros equipos).
        val localItems = com.vivid.app.util.ScheduledPostStore.load(context)
        val serverItems = runCatching {
            val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
            if (uid.isBlank()) emptyList()
            else com.vivid.app.util.ScheduledPostServer.fetchMine(uid)
        }.getOrDefault(emptyList())
        scheduledItems = (serverItems + localItems.filter { local ->
            serverItems.none { it.id == local.id }
        }).sortedBy { it.publishAt }
    }
    val publishInteraction = remember { MutableInteractionSource() }
    val currentBackStackEntry by navController.currentBackStackEntryAsState()
    val capturedPhotoPathState = currentBackStackEntry
        ?.savedStateHandle
        ?.getStateFlow("capturedPhoto", "")
        ?.collectAsState()
    val capturedPhotoPath = capturedPhotoPathState?.value.orEmpty()

    val publishState by viewModel.state.collectAsState()
    LaunchedEffect(publishState) {
        when (publishState) {
            is CreatePostUiState.Idle -> { isUploading = false; errorMessage = null }
            is CreatePostUiState.Compressing -> { isUploading = true; uploadProgress = "Comprimiendo… ${(publishState as CreatePostUiState.Compressing).percent}%" }
            is CreatePostUiState.Uploading -> { isUploading = true; uploadProgress = "Subiendo imagen… ${(publishState as CreatePostUiState.Uploading).percent}%" }
            is CreatePostUiState.UploadingAudio -> { isUploading = true; uploadProgress = "Subiendo audio… ${(publishState as CreatePostUiState.UploadingAudio).percent}%" }
            is CreatePostUiState.SavingMetadata -> { isUploading = true; uploadProgress = "Guardando…" }
            is CreatePostUiState.Success -> {
                isUploading = false
                uploadProgress = "¡Publicado!"
                viewModel.reset()
                onPostCreated()
                navController.popBackStack()
            }
            is CreatePostUiState.Scheduled -> {
                isUploading = false
                uploadProgress = "¡Programado!"
                viewModel.reset()
                scheduledRefreshKey++
                onPostCreated()
                navController.popBackStack()
            }
            is CreatePostUiState.Error -> {
                isUploading = false
                errorMessage = (publishState as CreatePostUiState.Error).message
            }
        }
    }

    LaunchedEffect(capturedPhotoPath) {
        if (capturedPhotoPath.isNotBlank()) {
            selectedImageUri = Uri.parse(capturedPhotoPath)
            extraImageUris = emptyList()
            textOnly = false
            altText = ""
            errorMessage = null
            currentBackStackEntry?.savedStateHandle?.remove<String>("capturedPhoto")
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        // Photo Picker del sistema: preview, sin permisos de almacenamiento.
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            selectedImageUri = uri
            extraImageUris = emptyList()
            textOnly = false
            altText = ""
            errorMessage = null
        }
    }

    val multiImagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(9)
    ) { uris: List<Uri> ->
        if (uris.isNotEmpty()) {
            extraImageUris = (extraImageUris + uris).distinct().take(9)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (selectedContentType) {
                            CreateContentType.POST -> "Crear publicación"
                            CreateContentType.STORY -> "Crear story"
                            CreateContentType.REEL -> "Crear Reel"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.Default.Close, contentDescription = "Cerrar")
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
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(VividSpace.m),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Selector de tipo (Material You 3 FilterChips con colores temáticos)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)
            ) {
                FilterChip(
                    selected = selectedContentType == CreateContentType.POST,
                    enabled = !isUploading,
                    onClick = { selectedContentType = CreateContentType.POST },
                    label = { Text("Publicación", fontWeight = if (selectedContentType == CreateContentType.POST) FontWeight.Bold else FontWeight.Normal) },
                    leadingIcon = { Icon(Icons.Default.Image, contentDescription = null) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
                FilterChip(
                    selected = selectedContentType == CreateContentType.STORY,
                    enabled = !isUploading,
                    onClick = { selectedContentType = CreateContentType.STORY },
                    label = { Text("Story") },
                    leadingIcon = { Icon(Icons.Default.AutoAwesome, contentDescription = null) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                )
                FilterChip(
                    selected = selectedContentType == CreateContentType.REEL,
                    enabled = !isUploading,
                    onClick = { selectedContentType = CreateContentType.REEL },
                    label = { Text("Reel") },
                    leadingIcon = { Icon(Icons.Default.MovieCreation, contentDescription = null) },
                    modifier = Modifier.weight(1f),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                )
            }

            Spacer(modifier = Modifier.height(VividSpace.m))

            val draftUid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
            if (selectedContentType == CreateContentType.POST && !draftUid.isNullOrBlank()) {
                ReelDraftPanel(uid = draftUid, forPost = true,
                    current = selectedImageUri?.let { ReelDraft(it, caption, 0, -1, null, false,
                        selectedMusicUri, selectedTrack?.assetFile, selectedTrack?.title.orEmpty(),
                        selectedTrack?.artist.orEmpty(), 1f, 1f, audience.value, altText) },
                    publishing = isUploading, onBusy = { draftBusy = it },
                    onSavedPaths = { draft -> selectedImageUri = draft.video; selectedMusicUri = draft.music },
                    onRestore = { draft ->
                        selectedImageUri = draft.video; caption = draft.caption; altText = draft.altText
                        audience = PostVisibility.fromValue(draft.visibility)
                        selectedMusicUri = draft.music
                        selectedTrack = if (draft.music != null || draft.musicAsset != null)
                            MusicTrack("draft", draft.musicTitle, draft.musicArtist, "", "", draft.musicAsset, draft.music) else null
                    },
                    onDiscard = {
                        selectedImageUri = null; caption = ""; altText = ""
                        selectedMusicUri = null; selectedTrack = null; audience = PostVisibility.PUBLIC
                    })
                Spacer(Modifier.height(VividSpace.m))
            }

            // Si eligió Reel, redirigir
            if (selectedContentType == CreateContentType.REEL) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = VividExpressiveShapes.HeroCard,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(VividSpace.l),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            shape = VividExpressiveShapes.MediumCard,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(80.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                Icon(
                                    Icons.Default.MovieCreation,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(44.dp)
                                )
                            }
                        }
                        Spacer(Modifier.height(VividSpace.m))
                        Text("Crear Reel con video", style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold))
                        Spacer(Modifier.height(VividSpace.xs))
                        Text(
                            "Elige o graba → ajusta el trim → agrega música del dispositivo o de la app → publica",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(Modifier.height(VividSpace.l))
                        Button(
                            onClick = { navController.navigate("create_reel") },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = VividExpressiveShapes.SecondaryButton
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = null)
                            Spacer(Modifier.width(VividSpace.xs))
                            Text("Ir a crear Reel")
                        }
                    }
                }
                return@Column
            }

            if (selectedContentType == CreateContentType.STORY) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = VividExpressiveShapes.MediumCard,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Column(modifier = Modifier.padding(VividSpace.m)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(VividSpace.xs))
                            Text("Stories", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                        }
                        Spacer(Modifier.height(VividSpace.xs))
                        Text(
                            "Las stories duran 1 dia y puedes agregarle musica.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(VividSpace.s))
                        FilledTonalButton(
                            onClick = { navController.navigate("create_story") },
                            modifier = Modifier.fillMaxWidth(),
                            shape = VividExpressiveShapes.SecondaryButton
                        ) {
                            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Ir a crear Story")
                        }
                    }
                }
                Spacer(Modifier.height(VividSpace.m))
                return@Column
            }

            // Preview grande con Material You 3 Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = VividExpressiveShapes.HeroCard,
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(380.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        textOnly -> TextPostPreviewContent(
                            text = caption,
                            styleIndex = textStyleIndex,
                            modifier = Modifier.fillMaxSize()
                        )
                        selectedImageUri != null -> AsyncImage(
                            model = selectedImageUri,
                            contentDescription = "Imagen seleccionada",
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop,
                            colorFilter = photoFilter.previewColorFilter()
                        )
                        else -> {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(VividSpace.l)
                        ) {
                            Surface(
                                shape = VividExpressiveShapes.HeroCard,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.size(100.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                                    Icon(
                                        Icons.Default.AddPhotoAlternate,
                                        contentDescription = null,
                                        modifier = Modifier.size(48.dp),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                            Spacer(Modifier.height(VividSpace.m))
                            Text(
                                "Selecciona o toma una foto",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                "Luego puedes añadir música",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                    }
                    }
                }
            }

            Spacer(Modifier.height(VividSpace.m))

            // ── Carrusel: fotos extra sobre la portada ──
            if (!textOnly && selectedImageUri != null) {
                Spacer(Modifier.height(VividSpace.s))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Carrusel",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        "${extraImageUris.size + 1}/10",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(VividSpace.xxs))
                OutlinedButton(
                    onClick = {
                        multiImagePickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    enabled = !isUploading && extraImageUris.size < 9,
                    shape = VividExpressiveShapes.SecondaryButton
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = null)
                    Spacer(Modifier.width(VividSpace.xs))
                    Text("Añadir fotos al carrusel")
                }
                if (extraImageUris.isNotEmpty()) {
                    Spacer(Modifier.height(VividSpace.xs))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                        items(extraImageUris, key = { it.toString() }) { extraUri ->
                            Box(
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(VividExpressiveShapes.SmallCard)
                            ) {
                                AsyncImage(
                                    model = extraUri,
                                    contentDescription = "Foto extra del carrusel",
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                                IconButton(
                                    onClick = { extraImageUris = extraImageUris - extraUri },
                                    modifier = Modifier.align(Alignment.TopEnd).size(24.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = "Quitar foto",
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(VividSpace.s))
            }

            // ── Recorte y filtro de foto elegida ──
            if (!textOnly && selectedImageUri != null) {
                Text("Recorte", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(VividSpace.xxs))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                    item {
                        FilterChip(
                            selected = cropRatio == null,
                            onClick = { cropRatio = null },
                            label = { Text("Original") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = cropRatio == 1f,
                            onClick = { cropRatio = 1f },
                            label = { Text("1:1") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = cropRatio == 4f / 5f,
                            onClick = { cropRatio = 4f / 5f },
                            label = { Text("4:5") }
                        )
                    }
                    item {
                        FilterChip(
                            selected = cropRatio == 16f / 9f,
                            onClick = { cropRatio = 16f / 9f },
                            label = { Text("16:9") }
                        )
                    }
                }
                Spacer(Modifier.height(VividSpace.xs))
                Text("Filtro", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(VividSpace.xxs))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                    PhotoFilterPreset.entries.forEach { preset ->
                        item {
                            FilterChip(
                                selected = photoFilter == preset,
                                onClick = { photoFilter = preset },
                                label = { Text(preset.label) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(VividSpace.s))
            }

            // ── Fondo del post de texto ──
            if (textOnly) {
                Text("Fondo", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold))
                Spacer(Modifier.height(VividSpace.xxs))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                    com.vivid.app.presentation.feed.TextPostStyles.styles.forEachIndexed { index, style ->
                        item {
                            FilterChip(
                                selected = textStyleIndex == index,
                                onClick = { textStyleIndex = index },
                                label = { Text(style.label) }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(VividSpace.s))
            }

            // Botones Galería / Cámara / Texto — Material You 3
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VividSpace.s)
            ) {
                FilledTonalButton(
                    enabled = !isUploading,
                    onClick = { imagePickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    modifier = Modifier.weight(1f),
                    shape = VividExpressiveShapes.SecondaryButton,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Icon(Icons.Default.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(VividSpace.xs))
                    Text("Galería")
                }
                Button(
                    enabled = !isUploading,
                    onClick = { navController.navigate("camera") },
                    modifier = Modifier.weight(1f),
                    shape = VividExpressiveShapes.SecondaryButton
                ) {
                    Icon(Icons.Default.PhotoCamera, contentDescription = null)
                    Spacer(Modifier.width(VividSpace.xs))
                    Text("Cámara")
                }
                FilledTonalButton(
                    enabled = !isUploading,
                    onClick = {
                        textOnly = !textOnly
                        if (textOnly) selectedImageUri = null
                    },
                    modifier = Modifier.weight(1f),
                    shape = VividExpressiveShapes.SecondaryButton,
                    colors = if (textOnly) {
                        ButtonDefaults.filledTonalButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    } else {
                        ButtonDefaults.filledTonalButtonColors()
                    }
                ) {
                    Icon(Icons.Default.TextFields, contentDescription = null)
                    Spacer(Modifier.width(VividSpace.xs))
                    Text("Texto")
                }
            }

            Spacer(Modifier.height(20.dp))

            // ── Selector de música (Material You 3) ──
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = VividExpressiveShapes.MediumCard,
                colors = CardDefaults.cardColors(
                    containerColor = if (selectedTrack != null) MaterialTheme.colorScheme.primaryContainer
                    else MaterialTheme.colorScheme.surfaceContainerLow
                ),
                border = if (selectedTrack != null) androidx.compose.foundation.BorderStroke(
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
                        shape = VividExpressiveShapes.Media,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(22.dp))
                        }
                    }
                    Spacer(Modifier.width(VividSpace.s))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (selectedTrack != null) selectedTrack!!.title else stringResource(R.string.create_add_music),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (selectedTrack != null) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            if (selectedTrack != null) "${selectedTrack!!.artist} • ${selectedTrack!!.mood}" else "Del dispositivo o de la app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                    if (selectedTrack != null) {
                        IconButton(enabled = !isUploading, onClick = { selectedTrack = null; selectedMusicUri = null }) {
                            Icon(Icons.Default.Close, contentDescription = "Quitar música")
                        }
                    }
                    FilledTonalButton(
                        enabled = !isUploading,
                    onClick = { showMusicSheet = true },
                        shape = VividExpressiveShapes.SegmentedControl
                    ) {
                        Text(
                            stringResource(
                                if (selectedTrack != null) R.string.create_music_change
                                else R.string.create_music_pick
                            )
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // ── Audiencia — Material You: segmented buttons ──
            // "¿Quién puede ver esto?" resuelto con el componente canónico de
            // selección única de M3, en vez de un switch o un menú escondido.
            Text(
                stringResource(R.string.audience_title),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(VividSpace.xs))
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = audience == PostVisibility.PUBLIC,
                    enabled = !isUploading,
                    onClick = { audience = PostVisibility.PUBLIC },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    icon = { Icon(Icons.Outlined.Public, contentDescription = null) },
                    label = { Text(stringResource(R.string.audience_public)) }
                )
                SegmentedButton(
                    selected = audience == PostVisibility.FRIENDS,
                    enabled = !isUploading,
                    onClick = { audience = PostVisibility.FRIENDS },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    icon = { Icon(Icons.Outlined.Group, contentDescription = null) },
                    label = { Text(stringResource(R.string.audience_friends)) }
                )
            }
            Text(
                stringResource(
                    if (audience == PostVisibility.PUBLIC) R.string.audience_public_hint
                    else R.string.audience_friends_hint
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = VividSpace.xxs)
            )

            Spacer(Modifier.height(20.dp))

            // Caption con Material You 3
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it },
                enabled = !isUploading,
                label = { Text(stringResource(R.string.create_caption_label)) },
                placeholder = { Text(stringResource(R.string.create_caption_placeholder)) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 4,
                shape = VividExpressiveShapes.FieldFocused,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                )
            )

            OutlinedTextField(value = altText, onValueChange = { altText = it.take(1000) },
                enabled = !isUploading, modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.post_alt_text)) },
                supportingText = { Text(stringResource(R.string.post_alt_hint)) }, maxLines = 4)
            Spacer(Modifier.height(VividSpace.s))

            // ── Encuesta opcional (2 opciones, voto en pollVotes) ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Encuesta",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f)
                )
                Switch(checked = pollEnabled, onCheckedChange = { pollEnabled = it })
            }
            if (pollEnabled) {
                Spacer(Modifier.height(VividSpace.xs))
                OutlinedTextField(
                    value = pollQuestion,
                    onValueChange = { pollQuestion = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Pregunta") },
                    singleLine = true,
                    enabled = !isUploading
                )
                Spacer(Modifier.height(VividSpace.xs))
                OutlinedTextField(
                    value = pollOptionA,
                    onValueChange = { pollOptionA = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Opción 1") },
                    singleLine = true,
                    enabled = !isUploading
                )
                Spacer(Modifier.height(VividSpace.xs))
                OutlinedTextField(
                    value = pollOptionB,
                    onValueChange = { pollOptionB = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Opción 2") },
                    singleLine = true,
                    enabled = !isUploading
                )
                Spacer(Modifier.height(VividSpace.s))
            }

            val extractedTags = remember(caption) { Hashtags.extract(caption) }
            if (extractedTags.isNotEmpty()) {
                Spacer(Modifier.height(VividSpace.s))
                Text(
                    stringResource(R.string.create_caption_tags),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(VividSpace.xs))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(VividSpace.xs)
                ) {
                    extractedTags.forEach { tag ->
                        InputChip(
                            selected = true,
                            onClick = {},
                            label = { Text(Hashtags.display(tag)) },
                            leadingIcon = {
                                Icon(
                                    ExploreTopics.icon(tag),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            shape = VividExpressiveShapes.ChipSelected
                        )
                    }
                }
            }

            val suggestedTags = ExplorePaging.TAGS.filter { it !in extractedTags }
            if (suggestedTags.isNotEmpty()) {
                Spacer(Modifier.height(VividSpace.s))
                Text(
                    stringResource(R.string.create_suggested_tags),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(VividSpace.xs))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VividSpace.xs),
                    verticalArrangement = Arrangement.spacedBy(VividSpace.xs)
                ) {
                    suggestedTags.forEach { tag ->
                        SuggestionChip(
                            enabled = !isUploading,
                    onClick = { caption = Hashtags.appendToCaption(caption, tag) },
                            label = { Text(Hashtags.display(tag)) },
                            icon = {
                                Icon(
                                    ExploreTopics.icon(tag),
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            shape = VividExpressiveShapes.ChipUnselected
                        )
                    }
                }
            }

            Spacer(Modifier.height(20.dp))

            // Botón Publicar — Material You 3 con progreso
            Button(
                onClick = {
                    val pollQ = if (pollEnabled) pollQuestion.trim() else ""
                    val pollA = if (pollEnabled) pollOptionA.trim() else ""
                    val pollB = if (pollEnabled) pollOptionB.trim() else ""
                    val validPoll = pollQ.isEmpty() || (pollA.isNotEmpty() && pollB.isNotEmpty())
                    when {
                        selectedContentType == CreateContentType.POST && textOnly && caption.isNotBlank() && validPoll -> {
                            isUploading = true
                            errorMessage = null
                            uploadProgress = "Publicando..."
                            viewModel.publishTextPost(
                                context = context,
                                text = caption,
                                visibility = audience,
                                textStyleId = com.vivid.app.presentation.feed.TextPostStyles.styles[textStyleIndex].id,
                                pollQuestion = pollQ,
                                pollOptionA = pollA,
                                pollOptionB = pollB
                            )
                        }
                        selectedContentType == CreateContentType.POST && selectedImageUri != null && validPoll -> {
                            isUploading = true
                            errorMessage = null
                            uploadProgress = "Comprimiendo..."
                            val sourceUri = selectedImageUri!!
                            if (cropRatio != null || photoFilter != PhotoFilterPreset.NONE) {
                                publishScope.launch {
                                    val processed = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        processPickedPhoto(context, sourceUri, cropRatio, photoFilter)
                                    }
                                    viewModel.publishPost(
                                        context = context,
                                        imageUri = processed,
                                        caption = caption,
                                        musicTrack = selectedTrack,
                                        musicUri = selectedMusicUri,
                                        visibility = audience,
                                        altText = altText,
                                        pollQuestion = pollQ,
                                        pollOptionA = pollA,
                                        pollOptionB = pollB,
                                        extraImageUris = extraImageUris
                                    )
                                }
                            } else {
                                viewModel.publishPost(
                                    context = context,
                                    imageUri = sourceUri,
                                    caption = caption,
                                    musicTrack = selectedTrack,
                                    musicUri = selectedMusicUri,
                                    visibility = audience,
                                    altText = altText,
                                    pollQuestion = pollQ,
                                    pollOptionA = pollA,
                                    pollOptionB = pollB,
                                    extraImageUris = extraImageUris
                                )
                            }
                        }
                    }
                },
                enabled = !isUploading &&
                    selectedContentType == CreateContentType.POST &&
                    ((selectedImageUri != null) || (textOnly && caption.isNotBlank())),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                interactionSource = publishInteraction,
                shape = pressPrimaryButtonShape(publishInteraction),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 2.dp)
            ) {
                if (isUploading) {
                    LoadingIndicator(
                        modifier = Modifier.size(22.dp),
                        color = MaterialTheme.colorScheme.onPrimary,
                        polygons = VividMaterialShapes.LoadingSequence
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        uploadProgress,
                        fontFamily = SoraFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null)
                    Spacer(Modifier.width(VividSpace.xs))
                    Text(
                        "Publicar",
                        fontFamily = SoraFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // -- Programar para más tarde --
            Spacer(Modifier.height(VividSpace.xs))
            OutlinedButton(
                onClick = { showScheduleDialog = true },
                enabled = !isUploading &&
                    selectedContentType == CreateContentType.POST &&
                    ((selectedImageUri != null) || (textOnly && caption.isNotBlank())),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = VividExpressiveShapes.SecondaryButton
            ) {
                Icon(Icons.Default.Schedule, contentDescription = null)
                Spacer(Modifier.width(VividSpace.xs))
                Text("Programar publicación")
            }

            if (scheduledItems.isNotEmpty()) {
                Spacer(Modifier.height(VividSpace.s))
                Text(
                    "Programados",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(VividSpace.xxs))
                val dateLocale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
                scheduledItems.forEach { item ->
                    Surface(
                        shape = VividExpressiveShapes.SmallCard,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = VividSpace.xxs)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = VividSpace.s, vertical = VividSpace.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (item.kind == "photo") Icons.Default.Image else Icons.Default.Article,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(VividSpace.xs))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.caption.ifBlank { if (item.kind == "photo") "Foto" else "Post" }.take(60),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1
                                )
                                Text(
                                    java.text.SimpleDateFormat("d MMM · HH:mm", dateLocale).format(java.util.Date(item.publishAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = {
                                // Editar = cargar el borrador en el editor y
                                // cancelar el programado anterior; al tocar
                                // Programar de nuevo se guarda con la hora nueva.
                                if (item.kind == "photo" && item.imagePath.isNotBlank()) {
                                    // Copia ANTES de cancelar: cancelar borra el archivo.
                                    val srcFile = java.io.File(item.imagePath)
                                    val copyFile = java.io.File(
                                        context.cacheDir,
                                        "scheduled_edit_${System.currentTimeMillis()}.jpg"
                                    )
                                    runCatching {
                                        srcFile.inputStream().use { input ->
                                            copyFile.outputStream().use { output -> input.copyTo(output) }
                                        }
                                    }
                                    selectedImageUri = Uri.fromFile(copyFile)
                                    textOnly = false
                                } else if (item.kind == "photo" && item.serverImageUrl.isNotBlank()) {
                                    // Borrador de otro dispositivo: descargar la foto.
                                    textOnly = false
                                    publishScope.launch {
                                        val downloaded = withContext(kotlinx.coroutines.Dispatchers.IO) {
                                            runCatching {
                                                val target = java.io.File(
                                                    context.cacheDir,
                                                    "scheduled_edit_${System.currentTimeMillis()}.jpg"
                                                )
                                                java.net.URL(item.serverImageUrl).openStream().use { input ->
                                                    target.outputStream().use { output -> input.copyTo(output) }
                                                }
                                                target
                                            }.getOrNull()
                                        }
                                        if (downloaded != null && downloaded.exists()) {
                                            selectedImageUri = Uri.fromFile(downloaded)
                                        }
                                    }
                                } else {
                                    textOnly = true
                                    textStyleIndex = com.vivid.app.presentation.feed.TextPostStyles.styles
                                        .indexOfFirst { it.id == item.textStyleId }
                                        .takeIf { it >= 0 } ?: 0
                                }
                                caption = item.caption
                                altText = item.altText
                                pollEnabled = item.pollQuestion.isNotBlank()
                                pollQuestion = item.pollQuestion
                                pollOptionA = item.pollOptionA
                                pollOptionB = item.pollOptionB
                                audience = if (item.visibility == PostVisibility.FRIENDS.value) {
                                    PostVisibility.FRIENDS
                                } else {
                                    PostVisibility.PUBLIC
                                }
                                com.vivid.app.util.ScheduledPostScheduler.cancel(context, item.id)
                                scheduledRefreshKey++
                                android.widget.Toast.makeText(
                                    context,
                                    msgScheduledEdit,
                                    android.widget.Toast.LENGTH_SHORT
                                ).show()
                            }) {
                                Text("Editar")
                            }
                            TextButton(onClick = {
                                com.vivid.app.util.ScheduledPostScheduler.cancel(context, item.id)
                                scheduledRefreshKey++
                            }) {
                                Text("Cancelar", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }

            errorMessage?.let { msg ->
                Spacer(Modifier.height(VividSpace.s))
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = VividExpressiveShapes.SmallCard,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(modifier = Modifier.padding(VividSpace.s), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(VividSpace.xs))
                        Text(msg, color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Spacer(Modifier.height(VividSpace.l))
        }
    }

    // Programa con la marca elegida (preset o fecha/hora personalizadas).
    val scheduleAt: (Long) -> Unit = { publishAt ->
        showScheduleDialog = false
        val pollQ = if (pollEnabled) pollQuestion.trim() else ""
        val pollA = if (pollEnabled) pollOptionA.trim() else ""
        val pollB = if (pollEnabled) pollOptionB.trim() else ""
        if (textOnly && caption.isNotBlank()) {
            isUploading = true
            errorMessage = null
            uploadProgress = "Programando…"
            viewModel.scheduleTextPost(
                context = context,
                text = caption,
                publishAt = publishAt,
                visibility = audience,
                textStyleId = com.vivid.app.presentation.feed.TextPostStyles.styles[textStyleIndex].id,
                pollQuestion = pollQ,
                pollOptionA = pollA,
                pollOptionB = pollB
            )
        } else if (selectedImageUri != null) {
            isUploading = true
            errorMessage = null
            uploadProgress = "Programando…"
            viewModel.schedulePhotoPost(
                context = context,
                imageUri = selectedImageUri!!,
                caption = caption,
                publishAt = publishAt,
                visibility = audience,
                altText = altText,
                pollQuestion = pollQ,
                pollOptionA = pollA,
                pollOptionB = pollB
            )
        }
    }

    if (showScheduleDialog) {
        AlertDialog(
            onDismissRequest = { showScheduleDialog = false },
            title = { Text("Programar publicación") },
            text = {
                Column {
                    Text(
                        if (textOnly) "Se publicará automáticamente a la hora elegida."
                        else "Se publicará la foto elegida (sin música, recorte ni filtros) a la hora elegida.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(VividSpace.s))
                    listOf(
                        0 to "En 1 hora",
                        1 to "Mañana a las 9:00",
                        2 to "En 3 días a las 9:00",
                        3 to "Elegir fecha y hora…"
                    ).forEach { (index, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(VividExpressiveShapes.SmallCard)
                                .background(
                                    if (schedulePreset == index) MaterialTheme.colorScheme.primaryContainer
                                    else androidx.compose.ui.graphics.Color.Transparent
                                )
                                .clickable { schedulePreset = index }
                                .padding(vertical = VividSpace.xxs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = schedulePreset == index,
                                onClick = { schedulePreset = index }
                            )
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    if (schedulePreset == 3) {
                        showScheduleDialog = false
                        showDatePicker = true
                    } else {
                        scheduleAt(scheduledPresetMillis(schedulePreset))
                    }
                }) { Text("Programar") }
            },
            dismissButton = {
                TextButton(onClick = { showScheduleDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showDatePicker) {
        val datePickerState = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    customDateMillis = datePickerState.selectedDateMillis ?: 0L
                    showDatePicker = false
                    if (customDateMillis > 0L) showTimePicker = true
                }) { Text("Confirmar") }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        ) {
            DatePicker(state = datePickerState)
        }
    }

    if (showTimePicker) {
        val timePickerState = rememberTimePickerState(
            initialHour = 10,
            initialMinute = 0,
            is24Hour = true
        )
        AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("Hora de publicación") },
            text = { TimePicker(state = timePickerState) },
            confirmButton = {
                Button(onClick = {
                    val millis = com.vivid.app.util.combineScheduledDateTime(
                        customDateMillis,
                        timePickerState.hour,
                        timePickerState.minute
                    )
                    showTimePicker = false
                    if (millis > System.currentTimeMillis()) {
                        scheduleAt(millis)
                    } else {
                        errorMessage = "Elige una fecha y hora futuras"
                    }
                }) { Text("Programar") }
            },
            dismissButton = {
                TextButton(onClick = { showTimePicker = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showMusicSheet) {
        MusicSelectorBottomSheet(
            selected = selectedTrack,
            selectedUri = selectedMusicUri,
            musicVolume = 1f,
            originalVolume = 0f,
            onDismiss = { showMusicSheet = false },
            onSelected = { track, uri ->
                // Si es audio del dispositivo (uri != null), ofrecer recorte a 15s
                if (uri != null && track.artist == "Tu dispositivo") {
                    pendingTrimTrack = track
                    pendingTrimUri = uri
                    showTrimSheet = true
                    showMusicSheet = false
                } else {
                    // Asset del APK: usar directo (ya es corto, pero también se puede recortar si el usuario quiere)
                    // Para assets largos, también permitir recorte
                    if (uri != null) {
                        // uri de dispositivo ya con posible recorte previo, o asset copiado
                        pendingTrimTrack = track
                        pendingTrimUri = uri
                        showTrimSheet = true
                        showMusicSheet = false
                    } else {
                        // Asset sin uri: track.assetFile != null, se usará directo sin recorte (o recorte posterior si quiere)
                        selectedTrack = track
                        selectedMusicUri = null
                        showMusicSheet = false
                    }
                }
            },
            onRemove = { selectedTrack = null; selectedMusicUri = null },
            onVolumeChange = { _, _ -> }
        )
    }

    if (showTrimSheet && pendingTrimUri != null) {
        AudioTrimBottomSheet(
            audioUri = pendingTrimUri!!,
            originalName = pendingTrimTrack?.title ?: "Audio",
            onDismiss = {
                showTrimSheet = false
                // Si cancela el trim, usar el original sin recortar
                selectedTrack = pendingTrimTrack
                selectedMusicUri = pendingTrimUri
                pendingTrimUri = null
                pendingTrimTrack = null
            },
            onTrimConfirmed = { trimmedUri, startMs, endMs ->
                // Guardar el recorte de 15s
                selectedTrack = pendingTrimTrack?.copy(
                    title = "${pendingTrimTrack?.title ?: "Audio"} (${(endMs - startMs)/1000}s recorte)",
                    durationLabel = "${(endMs - startMs)/1000}s"
                ) ?: pendingTrimTrack
                selectedMusicUri = trimmedUri
                showTrimSheet = false
                pendingTrimUri = null
                pendingTrimTrack = null
            }
        )
    }
}

private fun scheduledPresetMillis(preset: Int): Long {
    val cal = java.util.Calendar.getInstance()
    return when (preset) {
        0 -> cal.apply { add(java.util.Calendar.HOUR_OF_DAY, 1) }.timeInMillis
        2 -> cal.apply {
            add(java.util.Calendar.DAY_OF_YEAR, 3)
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
        }.timeInMillis
        else -> cal.apply {
            add(java.util.Calendar.DAY_OF_YEAR, 1)
            set(java.util.Calendar.HOUR_OF_DAY, 9)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
        }.timeInMillis
    }
}

/** Presets de filtro para la foto elegida (preview en vivo + quemado al publicar). */
private enum class PhotoFilterPreset(val label: String) {
    NONE("Original"),
    VIVID("Vívido"),
    WARM("Cálido"),
    COOL("Frío"),
    MONO("Mono");

    fun androidMatrix(): android.graphics.ColorMatrix? = when (this) {
        NONE -> null
        VIVID -> android.graphics.ColorMatrix(floatArrayOf(
            1.35f, 0f, 0f, 0f, -12f,
            0f, 1.35f, 0f, 0f, -12f,
            0f, 0f, 1.35f, 0f, -12f,
            0f, 0f, 0f, 1f, 0f
        ))
        WARM -> android.graphics.ColorMatrix(floatArrayOf(
            1.12f, 0f, 0f, 0f, 8f,
            0f, 1.0f, 0f, 0f, 0f,
            0f, 0f, 0.88f, 0f, -8f,
            0f, 0f, 0f, 1f, 0f
        ))
        COOL -> android.graphics.ColorMatrix(floatArrayOf(
            0.90f, 0f, 0f, 0f, -6f,
            0f, 1.0f, 0f, 0f, 4f,
            0f, 0f, 1.14f, 0f, 14f,
            0f, 0f, 0f, 1f, 0f
        ))
        MONO -> android.graphics.ColorMatrix().apply { setSaturation(0f) }
    }

    fun previewColorFilter(): androidx.compose.ui.graphics.ColorFilter? =
        androidMatrix()?.let { androidMatrix ->
            androidx.compose.ui.graphics.ColorFilter.colorMatrix(
                androidx.compose.ui.graphics.ColorMatrix(androidMatrix.array)
            )
        }
}

@Composable
private fun TextPostPreviewContent(text: String, styleIndex: Int, modifier: Modifier = Modifier) {
    val style = com.vivid.app.presentation.feed.TextPostStyles.styles[styleIndex.coerceIn(0, com.vivid.app.presentation.feed.TextPostStyles.styles.lastIndex)]
    Box(
        modifier = modifier.background(androidx.compose.ui.graphics.Brush.linearGradient(style.colors)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text.ifBlank { "Escribe tu texto…" },
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = androidx.compose.ui.graphics.Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(VividSpace.l)
        )
    }
}

/** Recorte centrado + filtro sobre la foto elegida; devuelve Uri del JPEG procesado (o la original si algo falla). */
private fun processPickedPhoto(
    context: android.content.Context,
    uri: Uri,
    cropRatio: Float?,
    filter: PhotoFilterPreset
): Uri {
    return try {
        val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { input ->
            android.graphics.BitmapFactory.decodeStream(input, null, bounds)
        }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 2048) sample *= 2
        val decodeOptions = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
        var bitmap = context.contentResolver.openInputStream(uri)?.use { input ->
            android.graphics.BitmapFactory.decodeStream(input, null, decodeOptions)
        } ?: return uri

        if (cropRatio != null && cropRatio > 0f) {
            val currentRatio = bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)
            val cropped = if (currentRatio > cropRatio) {
                val newWidth = (bitmap.height * cropRatio).toInt().coerceIn(1, bitmap.width)
                val x = (bitmap.width - newWidth) / 2
                android.graphics.Bitmap.createBitmap(bitmap, x, 0, newWidth, bitmap.height)
            } else {
                val newHeight = (bitmap.width / cropRatio).toInt().coerceIn(1, bitmap.height)
                val y = (bitmap.height - newHeight) / 2
                android.graphics.Bitmap.createBitmap(bitmap, 0, y, bitmap.width, newHeight)
            }
            if (cropped !== bitmap) {
                bitmap.recycle()
                bitmap = cropped
            }
        }

        val matrix = filter.androidMatrix()
        if (matrix != null) {
            val filtered = android.graphics.Bitmap.createBitmap(
                bitmap.width, bitmap.height, android.graphics.Bitmap.Config.ARGB_8888
            )
            val canvas = android.graphics.Canvas(filtered)
            val paint = android.graphics.Paint().apply { colorFilter = android.graphics.ColorMatrixColorFilter(matrix) }
            canvas.drawBitmap(bitmap, 0f, 0f, paint)
            bitmap.recycle()
            bitmap = filtered
        }

        val outFile = java.io.File(context.cacheDir, "post_crop_${System.currentTimeMillis()}.jpg")
        outFile.outputStream().use { out ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out)
        }
        bitmap.recycle()
        Uri.fromFile(outFile)
    } catch (_: Exception) {
        uri
    }
}
