package com.vivid.app.presentation.stories

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.vivid.app.theme.LocalVividAccents
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.theme.VividSpace
import com.vivid.app.ui.components.VividStoryRing
import com.vivid.app.util.CrashReporter
import kotlinx.coroutines.launch

private const val TAG = "StoriesScreen"

@Composable
fun StoriesTray(
    onStoryClick: (Story) -> Unit,
    onCreateStory: () -> Unit = {}
) {
    val db = FirebaseFirestore.getInstance()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    var stories by remember { mutableStateOf<List<Story>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var retryKey by remember { mutableIntStateOf(0) }

    // ViewModel para limpieza con borrado de B2 (fix 2026-08-09) - sin try-catch porque hiltViewModel es @Composable
    val storyViewModel: CreateStoryViewModel = androidx.hilt.navigation.compose.hiltViewModel()

    LaunchedEffect(currentUserId, retryKey) {
        if (currentUserId.isNotBlank()) {
            storyViewModel.cleanExpiredStories(currentUserId)

            // ── Caché Room: si hay stories cacheadas de menos de 7 días,
            // mostrarlas al instante (arranque rápido / offline) ──
            runCatching {
                if (storyViewModel.isStoryCacheFresh()) {
                    val cached = storyViewModel.getCachedStories()
                    if (cached.isNotEmpty()) {
                        stories = storyViewModel.cachedStoriesToData(cached)
                        isLoading = false
                    }
                }
            }

            // ── Firestore: datos frescos en tiempo real + persistir en caché ──
            loadFailed = false
            runCatching {
                val docs = loadVisibleStoryDocuments(db, currentUserId)
                buildVisibleStories(db, currentUserId, docs)
            }.onSuccess { fresh ->
                if (fresh.isNotEmpty()) {
                    stories = fresh
                    scope.launch {
                        storyViewModel.cacheStories(fresh)
                        com.vivid.app.util.VividCacheManager.markStoriesCached(context)
                    }
                }
            }.onFailure { e ->
                // Solo es un error visible si no hay nada que mostrar:
                // si la caché ya cubrió la fila, el contenido viejo gana.
                CrashReporter.recordNonFatal(TAG, e, "StoriesTray.load")
                loadFailed = stories.isEmpty()
            }
        }
        isLoading = false
    }

    if (isLoading) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            LoadingIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.primary,
                polygons = VividMaterialShapes.LoadingSequence
            )
        }
    } else if (loadFailed && stories.isEmpty()) {
        // Error compacto (la fila vive dentro del feed): mensaje + reintento
        // sin ocupar media pantalla.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VividSpace.m, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "No se pudieron cargar las historias.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = { retryKey++ }) { Text("Reintentar") }
        }
    } else {
        StoriesRow(stories = stories, onStoryClick = onStoryClick, onCreateStory = onCreateStory)
    }
}

@Composable
fun StoriesRow(
    stories: List<Story>,
    onStoryClick: (Story) -> Unit,
    onCreateStory: () -> Unit = {}
) {
    val groups = remember(stories) { groupStoriesByUser(stories) }

    LazyRow(
        contentPadding = PaddingValues(horizontal = VividSpace.m, vertical = VividSpace.xs),
        horizontalArrangement = Arrangement.spacedBy(VividSpace.m)
    ) {
        // Acción principal "Tu historia". Si el usuario ya tiene una story
        // activa, el click abre esa story (siempre se ve como no vista para él);
        // si no tiene, abre la pantalla de crear.
        item(key = "create_story") {
            val ownGroup = groups.firstOrNull { it.userId == FirebaseAuth.getInstance().currentUser?.uid }
            CreateStoryItem(
                hasActiveStory = ownGroup != null,
                onClick = {
                    if (ownGroup != null) onStoryClick(ownGroup.stories.first())
                    else onCreateStory()
                },
                onAddClick = onCreateStory
            )
        }
        // Solo mostramos los grupos de OTROS usuarios (la propia ya salió arriba)
        items(groups.filter { it.userId != FirebaseAuth.getInstance().currentUser?.uid }, key = { it.userId }) { group ->
            StoryGroupItem(group = group, onClick = { onStoryClick(group.stories.first()) })
        }
    }
}

@Composable
private fun CreateStoryItem(hasActiveStory: Boolean, onClick: () -> Unit, onAddClick: () -> Unit) {
    // Los colores del tema SE LEEN FUERA del Canvas (contexto @Composable).
    // Anillo de historias = acento de producto (magenta → coral → ámbar),
    // armonizado con el color dinámico. Es la misma rampa que el avatar hero
    // del perfil, así la marca se reconoce en los dos sitios.
    val primary = MaterialTheme.colorScheme.primary
    val storyRing = LocalVividAccents.current.storyRing
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)
    val surfaceHigh = MaterialTheme.colorScheme.surfaceContainerHigh
    val onPrimary = MaterialTheme.colorScheme.onPrimary

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable(onClickLabel = if (hasActiveStory) "Ver tu historia" else "Crear tu historia") { onClick() }
    ) {
        Box(
            modifier = Modifier.size(68.dp),
            contentAlignment = Alignment.Center
        ) {
            if (hasActiveStory) {
                // Si ya tiene story, mostramos anillo con gradiente primario→tertiario estilo IG
                Canvas(modifier = Modifier.size(64.dp)) {
                    val strokeWidth = 3.dp.toPx()
                    drawCircle(
                        brush = androidx.compose.ui.graphics.Brush.sweepGradient(storyRing),
                        radius = size.minDimension / 2 - strokeWidth,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            } else {
                // Anillo "crear" tenue
                Canvas(modifier = Modifier.size(64.dp)) {
                    val strokeWidth = 2.dp.toPx()
                    drawCircle(
                        color = outlineColor,
                        radius = size.minDimension / 2 - strokeWidth,
                        style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                    )
                }
            }
            // Insignia "+" en la esquina inferior derecha
            Box(modifier = Modifier.size(64.dp)) {
                Surface(
                    shape = CircleShape,
                    color = if (hasActiveStory) primary else surfaceHigh,
                    // El "+" SIEMPRE crea una historia nueva, aunque ya
                    // tengas una activa (si no, el tap abría la tuya).
                    modifier = Modifier
                        .size(20.dp)
                        .align(Alignment.BottomEnd)
                        .clickable(onClickLabel = "Crear historia") { onAddClick() }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Crear historia",
                            tint = if (hasActiveStory) onPrimary else primary,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(VividSpace.xxs))
        Text(
            "Tu historia",
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun StoryGroupItem(group: StoryGroup, onClick: () -> Unit) {
    // Hay historia nueva si el grupo tiene al menos una sin ver: con esa
    // señal el anillo morpha a trébol (VividStoryRing) en vez del anillo de
    // Canvas "solo gradiente" que había antes.
    val hasUnseen = group.stories.any { it.hasUnseenStory }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }
    ) {
        VividStoryRing(hasUnseenStory = hasUnseen) {
            StoryAvatar(
                username = group.username,
                avatarUrl = group.avatarUrl,
                avatarBase64 = group.avatarBase64,
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
            )
        }
        Spacer(modifier = Modifier.height(VividSpace.xxs))
        Text(
            group.username,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1
        )
    }
}

@Composable
fun StoryAvatar(
    username: String,
    avatarUrl: String,
    avatarBase64: String,
    modifier: Modifier = Modifier
) {
    com.vivid.app.ui.components.UserAvatar(
        imageUrl = avatarUrl,
        name = username,
        modifier = modifier,
        size = 56.dp
    )
}
