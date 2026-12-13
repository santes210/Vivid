package com.vivid.app.presentation.stories

import com.vivid.app.util.PushSender

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import com.vivid.app.R
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.imageLoader
import coil3.request.ImageRequest
import com.vivid.app.util.rememberPlaybackPolicy
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.vivid.app.domain.repository.ChatRepository
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import com.vivid.app.theme.VividSpace
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.ui.components.VividSnackbarHost

// Viewer model for screen
private data class ViewerStory(
    val id: String,
    val userId: String,
    val username: String,
    val avatarUrl: String,
    val avatarBase64: String,
    val mediaUrl: String,
    val mediaBase64: String,
    val videoUrl: String,
    val thumbnailUrl: String,
    val caption: String,
    val type: String,
    val expiresAt: Long,
    val highlighted: Boolean = false,
    // Overlays interactivos persistidos (vídeo): dibujo/encuesta/enlace.
    // En foto van quemados en el bitmap y aquí llegan vacíos.
    val overlays: List<StoryOverlay> = emptyList(),
    val audience: String = "public"
)

data class StoryViewer(
    val uid: String,
    val username: String,
    val avatarUrl: String,
    val avatarBase64: String,
    val viewedAt: Long,
    val liked: Boolean = false
)

@UnstableApi
@Composable
fun StoryViewerRoute(
    initialStoryId: String,
    onClose: () -> Unit
) {
    val db = FirebaseFirestore.getInstance()
    val context = LocalContext.current
    val msgStoryLikeFailed = stringResource(R.string.story_like_failed)
    val msgStoryReplySent = stringResource(R.string.story_reply_sent)
    val msgStoryReplyFailed = stringResource(R.string.story_reply_failed)
    val msgSavedToGallery = stringResource(R.string.saved_to_gallery)
    val msgSaveToGalleryFailed = stringResource(R.string.save_to_gallery_failed)
    val currentUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    val scope = rememberCoroutineScope()

    var stories by remember { mutableStateOf<List<ViewerStory>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var currentIndex by remember { mutableStateOf(0) }
    var showComments by remember { mutableStateOf(false) }
    var showViewersSheet by remember { mutableStateOf(false) }
    val interactions: StoryInteractionViewModel = androidx.hilt.navigation.compose.hiltViewModel()
    var replyFocused by remember { mutableStateOf(false) }
    var replyText by remember { mutableStateOf("") }
    var isSendingReply by remember { mutableStateOf(false) }
    var viewers by remember { mutableStateOf<List<StoryViewer>>(emptyList()) }
    var viewersCount by remember { mutableIntStateOf(0) }
    val snackbarHostState = remember { SnackbarHostState() }

    // ViewModel para limpieza con B2 (obtenido fuera del DisposableEffect, fix compilación)
    val storyCleanupViewModel: CreateStoryViewModel = androidx.hilt.navigation.compose.hiltViewModel()

    LaunchedEffect(initialStoryId, currentUserId) {
        if (currentUserId.isNotBlank()) storyCleanupViewModel.cleanExpiredStories(currentUserId)

        // ── Caché Room: mostrar stories cacheadas al instante (arranque rápido) ──
        runCatching {
            if (storyCleanupViewModel.isStoryCacheFresh()) {
                val cached = storyCleanupViewModel.getCachedStories()
                if (cached.isNotEmpty()) {
                    val cachedMapped = storyCleanupViewModel.cachedStoriesToData(cached).map { story ->
                        ViewerStory(
                            id = story.id,
                            userId = story.userId,
                            username = story.username,
                            avatarUrl = story.avatarUrl,
                            avatarBase64 = story.avatarBase64,
                            mediaUrl = story.mediaUrl,
                            mediaBase64 = story.mediaBase64,
                            videoUrl = story.videoUrl,
                            thumbnailUrl = story.thumbnailUrl,
                            caption = story.caption,
                            type = story.type,
                            expiresAt = story.expiresAt,
                            highlighted = story.highlighted,
                            overlays = story.overlays,
                            audience = story.audience
                        )
                    }
                    if (cachedMapped.isNotEmpty()) {
                        stories = cachedMapped
                        isLoading = false
                    }
                }
            }
        }

        val loadedDocs = runCatching { loadVisibleStoryDocuments(db, currentUserId) }
            .getOrDefault(emptyList())
        // Destacada expirada (perfil): no entra en la query expiresAt>now,
        // pero su doc sigue vivo — se trae directo por id para abrirla.
        val docs = if (loadedDocs.any { it.id == initialStoryId }) {
            loadedDocs
        } else {
            val direct = runCatching {
                db.collection("stories").document(initialStoryId).get().await()
                    .takeIf { it.exists() }
            }.getOrNull()
            if (direct != null) loadedDocs + direct else loadedDocs
        }
        val visibleStories = buildVisibleStories(db, currentUserId, docs)
        val docsById = docs.associateBy { it.id }
        val mappedStories = visibleStories.map { story ->
            val raw = docsById[story.id]
            ViewerStory(
                id = story.id,
                userId = story.userId,
                username = story.username,
                avatarUrl = story.avatarUrl.ifBlank { raw?.getString("userAvatar").orEmpty() },
                avatarBase64 = story.avatarBase64,
                mediaUrl = story.mediaUrl.ifBlank { raw?.getString("thumbnailUrl").orEmpty() },
                mediaBase64 = story.mediaBase64,
                videoUrl = story.videoUrl,
                thumbnailUrl = story.thumbnailUrl,
                caption = story.caption,
                type = story.type,
                expiresAt = story.expiresAt,
                highlighted = story.highlighted,
                overlays = story.overlays,
                audience = story.audience
            )
        }
        stories = mappedStories
        currentIndex = mappedStories.indexOfFirst { it.id == initialStoryId }
            .takeIf { it >= 0 }
            ?: currentIndex.coerceIn(0, (mappedStories.size - 1).coerceAtLeast(0))
        isLoading = false

        // Persistir en caché Room
        if (visibleStories.isNotEmpty()) {
            scope.launch {
                storyCleanupViewModel.cacheStories(visibleStories)
                com.vivid.app.util.VividCacheManager.markStoriesCached(context)
            }
        }
    }

    val currentStory = stories.getOrNull(currentIndex)
    val isOwner = currentStory?.userId == currentUserId
    val playbackPolicy = rememberPlaybackPolicy()

    var liked by remember(currentStory?.id) { mutableStateOf(false) }
    var likeReady by remember(currentStory?.id) { mutableStateOf(false) }
    var liking by remember(currentStory?.id) { mutableStateOf(false) }
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    var resumed by remember(lifecycleOwner) { mutableStateOf(lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) }
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ ->
            resumed = lifecycleOwner.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val paused = !resumed || replyFocused || replyText.isNotBlank() || isSendingReply || liking || showViewersSheet || showComments
    LaunchedEffect(currentStory?.id) { replyText = ""; replyFocused = false }
    DisposableEffect(currentStory?.id, currentUserId) {
        val registration = if (currentStory != null && !isOwner && currentUserId.isNotBlank())
            db.collection("stories").document(currentStory.id).collection("viewers").document(currentUserId)
                .addSnapshotListener { snapshot, error ->
                    likeReady = error == null && snapshot?.exists() == true
                    if (error == null) liked = snapshot?.getBoolean("liked") == true
                }
        else null
        onDispose { registration?.remove() }
    }

    // Precarga la siguiente foto solo en Wi-Fi (no gasta datos móviles).
    LaunchedEffect(currentIndex, stories, playbackPolicy.prefetchNextMedia) {
        if (!playbackPolicy.prefetchNextMedia) return@LaunchedEffect
        val next = stories.getOrNull(currentIndex + 1) ?: return@LaunchedEffect
        val url = next.mediaUrl.ifBlank { next.thumbnailUrl }
        if (url.isBlank()) return@LaunchedEffect
        context.imageLoader.enqueue(
            ImageRequest.Builder(context).data(url).build()
        )
    }

    // Mark viewed & listen viewers when story changes
    LaunchedEffect(currentStory?.id, currentUserId) {
        val story = currentStory ?: return@LaunchedEffect
        if (story.userId != currentUserId && currentUserId.isNotBlank()) {
            // Record view
            runCatching {
                val viewerRef = db.collection("stories").document(story.id).collection("viewers").document(currentUserId)
                val userSnap = db.collection("users").document(currentUserId).get().await()
                val username = userSnap.getString("username") ?: FirebaseAuth.getInstance().currentUser?.displayName ?: "usuario"
                val avatarUrl = userSnap.getString("avatarUrl").orEmpty()
                val avatarBase64 = userSnap.getString("avatarBase64").orEmpty()
                db.runTransaction { txn ->
                    val exists = txn.get(viewerRef).exists()
                    txn.set(viewerRef, mapOf(
                        "uid" to currentUserId,
                        "username" to username,
                        "avatarUrl" to avatarUrl,
                        "avatarBase64" to avatarBase64,
                        "viewedAt" to System.currentTimeMillis()
                    ), com.google.firebase.firestore.SetOptions.merge())
                    if (!exists) {
                        txn.update(db.collection("stories").document(story.id), "viewersCount", FieldValue.increment(1))
                    }
                    null
                }.await()
            }
        }
    }

    // Listen viewers for current story (owner)
    DisposableEffect(currentStory?.id, isOwner) {
        var reg: ListenerRegistration? = null
        if (isOwner && currentStory != null) {
            reg = db.collection("stories").document(currentStory.id).collection("viewers")
                .orderBy("viewedAt", Query.Direction.DESCENDING)
                .addSnapshotListener { snap, _ ->
                    val list = snap?.documents?.mapNotNull { d ->
                        StoryViewer(
                            uid = d.getString("uid") ?: d.id,
                            username = d.getString("username") ?: "usuario",
                            avatarUrl = d.getString("avatarUrl").orEmpty(),
                            avatarBase64 = d.getString("avatarBase64").orEmpty(),
                            viewedAt = d.getLong("viewedAt") ?: 0L,
                            liked = d.getBoolean("liked") == true
                        )
                    } ?: emptyList()
                    viewers = list
                    viewersCount = list.size
                }
            // Also fetch count from doc field as fallback
            scope.launch {
                runCatching {
                    val snap = db.collection("stories").document(currentStory.id).get().await()
                    val c = snap.getLong("viewersCount")?.toInt() ?: 0
                    if (c > viewersCount) viewersCount = c
                }
            }
        } else {
            viewers = emptyList()
            viewersCount = 0
        }
        onDispose { reg?.remove() }
    }

    LaunchedEffect(currentStory?.id, currentStory?.type, stories.size, paused) {
        val story = currentStory ?: return@LaunchedEffect
        if (story.type != "video" && !paused) {
            delay(5_500)
            if (currentIndex >= stories.lastIndex) onClose() else currentIndex++
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(stories, currentIndex, paused) {
                detectTapGestures(
                    onTap = tap@{ offset ->
                        if (paused) return@tap
                        if (offset.x < size.width / 3f) {
                            currentIndex = (currentIndex - 1).coerceAtLeast(0)
                        } else if (offset.x > 2 * size.width / 3f) {
                            if (currentIndex >= stories.lastIndex) onClose() else currentIndex++
                        } else {
                            // center tap handled by overlay close, do nothing
                        }
                    }
                )
            }
    ) {
        when {
            isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator(color = Color.White, polygons = VividMaterialShapes.LoadingSequence)
            }

            currentStory == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No hay stories", color = Color.White)
            }

            else -> {
                when (currentStory.type) {
                    "video" -> VideoStoryPlayer(
                        story = currentStory,
                        paused = paused,
                        onCompleted = {
                            if (currentIndex >= stories.lastIndex) onClose() else currentIndex++
                        }
                    )
                    else -> PhotoStoryView(currentStory)
                }

                // Overlays interactivos (dibujo repintado, encuesta votable,
                // enlace tappable) sobre el media — solo llegan en vídeo,
                // en foto ya van quemados en el bitmap.
                StoryOverlaysLayer(story = currentStory, currentUserId = currentUserId)

                // Top overlay
                StoryViewerOverlay(
                    stories = stories,
                    currentIndex = currentIndex,
                    story = currentStory,
                    viewersCount = viewersCount,
                    isOwner = isOwner,
                    onClose = onClose,
                    onViewersClick = { showViewersSheet = true },
                    onHighlightClick = {
                        val target = currentStory
                        val newValue = !target.highlighted
                        scope.launch {
                            runCatching {
                                db.collection("stories").document(target.id)
                                    .update("highlighted", newValue).await()
                            }
                            stories = stories.map {
                                if (it.id == target.id) it.copy(highlighted = newValue) else it
                            }
                        }
                    },
                    onSaveClick = {
                        val storyToSave = currentStory
                        scope.launch {
                            val saveResult = when {
                                storyToSave.type == "video" && storyToSave.videoUrl.isNotBlank() ->
                                    com.vivid.app.util.MediaSaver.saveToGallery(
                                        context, storyToSave.videoUrl,
                                        "vivid_story_${storyToSave.id}", isVideo = true
                                    )
                                storyToSave.mediaUrl.isNotBlank() ->
                                    com.vivid.app.util.MediaSaver.saveToGallery(
                                        context, storyToSave.mediaUrl,
                                        "vivid_story_${storyToSave.id}", isVideo = false
                                    )
                                storyToSave.mediaBase64.isNotBlank() -> {
                                    val bytes = runCatching {
                                        Base64.decode(storyToSave.mediaBase64, Base64.NO_WRAP)
                                    }.getOrNull()
                                    if (bytes != null) {
                                        com.vivid.app.util.MediaSaver.saveBytesToGallery(
                                            context, bytes,
                                            "vivid_story_${storyToSave.id}", isVideo = false
                                        )
                                    } else {
                                        Result.failure(IllegalStateException("Sin datos de imagen"))
                                    }
                                }
                                else -> Result.failure(IllegalStateException("Sin media"))
                            }
                            snackbarHostState.showSnackbar(
                                if (saveResult.isSuccess) msgSavedToGallery else msgSaveToGalleryFailed
                            )
                        }
                    }
                )

                // Bottom interaction bar — Material You 3
                Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().imePadding().navigationBarsPadding().padding(VividSpace.s)) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = { showComments = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.story_comments))
                        }
                    if (isOwner) {
                        // Owner: viewers pill + caption
                        if (viewersCount > 0 || true) {
                            FilledTonalButton(
                                onClick = { showViewersSheet = true },
                                modifier = Modifier.align(Alignment.CenterHorizontally),
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = Color.White.copy(alpha = 0.14f), contentColor = Color.White),
                                shape = VividExpressiveShapes.SearchBar
                            ) {
                                Icon(Icons.Filled.Visibility, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(VividSpace.xs))
                                Text(
                                    if (viewersCount == 0) "Sin vistas aún" else if (viewersCount == 1) "1 vista" else "$viewersCount vistas",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    } else {
                        // Viewer: reply bar
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = VividExpressiveShapes.HeroCard,
                            colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.14f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
                        ) {
                            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = replyText,
                                    onValueChange = { replyText = it.take(2000) },
                                    enabled = !isSendingReply,
                                    modifier = Modifier.weight(1f).onFocusChanged { replyFocused = it.isFocused },
                                    placeholder = { Text(stringResource(R.string.story_reply_private), color = Color.White.copy(alpha = 0.7f)) },
                                    maxLines = 1,
                                    singleLine = true,
                                    shape = VividExpressiveShapes.SearchBar,
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedContainerColor = Color.Black.copy(alpha = 0.35f),
                                        unfocusedContainerColor = Color.Black.copy(alpha = 0.25f),
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = Color.Transparent,
                                        unfocusedBorderColor = Color.Transparent,
                                        cursorColor = Color.White
                                    ),
                                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = Color.White)
                                )
                                IconToggleButton(checked = liked, enabled = likeReady && !liking,
                                    onCheckedChange = { wanted ->
                                        liking = true
                                        scope.launch {
                                            try {
                                                kotlinx.coroutines.withTimeout(15_000) {
                                                    db.collection("stories").document(currentStory.id).collection("viewers")
                                                        .document(currentUserId).update("liked", wanted).await()
                                                }
                                            } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
                                                snackbarHostState.showSnackbar(msgStoryLikeFailed)
                                            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                                            catch (_: Exception) { snackbarHostState.showSnackbar(msgStoryLikeFailed) }
                                            finally { liking = false }
                                        }
                                    }) {
                                    Icon(if (liked) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                                        stringResource(if (liked) R.string.story_unlike else R.string.story_like),
                                        tint = if (liked) MaterialTheme.colorScheme.primary else Color.White)
                                }
                                Spacer(Modifier.width(VividSpace.xs))
                                FilledIconButton(
                                    onClick = {
                                        val txt = replyText.trim()
                                        if (txt.isBlank() || isSendingReply) return@FilledIconButton
                                        isSendingReply = true
                                        interactions.reply(currentStory.id, currentStory.userId, txt) { success ->
                                            isSendingReply = false
                                            if (success) replyText = ""
                                            scope.launch { snackbarHostState.showSnackbar(if (success) msgStoryReplySent else msgStoryReplyFailed) }
                                        }
                                    },
                                    enabled = replyText.isNotBlank() && !isSendingReply,
                                    modifier = Modifier.size(46.dp),
                                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                                ) {
                                    if (isSendingReply) LoadingIndicator(modifier = Modifier.size(20.dp), color = MaterialTheme.colorScheme.onPrimary, polygons = VividMaterialShapes.LoadingSequence)
                                    else Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar", modifier = Modifier.size(20.dp))
                                }
                            }
                        }
                    }
                }

                }
                VividSnackbarHost(hostState = snackbarHostState, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 80.dp))
            }
        }
    }

    if (showComments && currentStory != null) {
        key(currentStory.id) { StoryCommentsSheet(currentStory.id, currentStory.userId) { showComments = false } }
    }
    if (showViewersSheet) {
        ViewersBottomSheet(
            viewers = viewers,
            viewersCount = viewersCount,
            onDismiss = { showViewersSheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ViewersBottomSheet(viewers: List<StoryViewer>, viewersCount: Int, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = VividExpressiveShapes.BottomSheet
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = VividSpace.m)) {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(modifier = Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.outlineVariant))
            }
            Spacer(Modifier.height(VividSpace.m))
            Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.size(40.dp)) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(Icons.Filled.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Spacer(Modifier.width(VividSpace.s))
                Column {
                    Text("Vistas", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
                    Text(
                        if (viewersCount == 0) "Aún nadie vio tu story" else if (viewersCount == 1) "1 persona vio tu story" else "$viewersCount personas vieron tu story",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(VividSpace.m))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f), modifier = Modifier.padding(horizontal = VividSpace.m))
            Spacer(Modifier.height(VividSpace.xs))
            if (viewers.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(180.dp), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Visibility, contentDescription = null, tint = MaterialTheme.colorScheme.outline, modifier = Modifier.size(42.dp))
                        Spacer(Modifier.height(VividSpace.xs))
                        Text("Sin vistas aún", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                        Text("Cuando alguien vea tu story aparecerá aquí", color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f), style = MaterialTheme.typography.labelSmall)
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.heightIn(max = 380.dp), contentPadding = PaddingValues(horizontal = VividSpace.m, vertical = VividSpace.xs), verticalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                    items(viewers, key = { it.uid }) { v ->
                        ViewersRow(v)
                    }
                }
            }
            Spacer(Modifier.height(VividSpace.s))
        }
    }
}

@Composable
private fun ViewersRow(v: StoryViewer) {
    Row(modifier = Modifier.fillMaxWidth().clip(VividExpressiveShapes.SmallCard).clickable {}.padding(VividSpace.xs), verticalAlignment = Alignment.CenterVertically) {
        // Avatar
        com.vivid.app.ui.components.UserAvatar(
            imageUrl = v.avatarUrl,
            name = v.username,
            size = 44.dp
        )
        Spacer(Modifier.width(VividSpace.s))
        Column(modifier = Modifier.weight(1f)) {
            Text(v.username, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold))
            Text(timeAgo(v.viewedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (v.liked) Icon(Icons.Default.Favorite, stringResource(R.string.story_liked), tint = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun PlaceholderAvatar(username: String) {
    Box(modifier = Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer), contentAlignment = Alignment.Center) {
        Text(username.firstOrNull()?.uppercaseChar()?.toString() ?: "?", color = MaterialTheme.colorScheme.onPrimaryContainer, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
    }
}

private fun timeAgo(ts: Long): String {
    if (ts <= 0) return "hace un momento"
    val d = System.currentTimeMillis() - ts
    return when {
        d < 60_000 -> "hace segundos"
        d < 3_600_000 -> "hace ${d / 60_000}m"
        d < 86_400_000 -> "hace ${d / 3_600_000}h"
        else -> "hace ${d / 86_400_000}d"
    }
}

@Composable
private fun StoryViewerOverlay(
    stories: List<ViewerStory>,
    currentIndex: Int,
    story: ViewerStory,
    viewersCount: Int,
    isOwner: Boolean,
    onClose: () -> Unit,
    onViewersClick: () -> Unit,
    onSaveClick: (() -> Unit)? = null,
    onHighlightClick: (() -> Unit)? = null
) {
    // safeDrawing: pantalla inmersiva (el Scaffold no aplica insets), así
    // la cabecera de la story evita el notch/cutout incluso en borderless.
    Column(modifier = Modifier.fillMaxWidth().safeDrawingPadding().padding(VividSpace.m)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(VividSpace.xxs)) {
            stories.forEachIndexed { idx, _ ->
                LinearWavyProgressIndicator(
                    progress = { if (idx < currentIndex) 1f else if (idx == currentIndex) 0.55f else 0f },
                    modifier = Modifier.weight(1f).height(2.dp).clip(MaterialTheme.shapes.extraSmall),
                    color = Color.White,
                    trackColor = Color.White.copy(alpha = 0.3f)
                )
            }
        }
        Spacer(Modifier.height(VividSpace.s))
        Row(verticalAlignment = Alignment.CenterVertically) {
            StoryHeaderAvatar(story)
            Spacer(Modifier.width(VividSpace.xs))
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(story.username, color = Color.White, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    if (story.audience == "close_friends") {
                        Spacer(Modifier.width(VividSpace.xxs))
                        Surface(
                            shape = VividExpressiveShapes.ChipSelected,
                            color = Color(0xFF2E7D32),
                            contentColor = Color.White
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = VividSpace.xxs, vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Star, contentDescription = null, modifier = Modifier.size(11.dp))
                                Spacer(Modifier.width(2.dp))
                                Text("Mejores amigos", style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold))
                            }
                        }
                    }
                }
                if (isOwner && viewersCount > 0) {
                    Text("$viewersCount vistas", color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall)
                }
            }
            Spacer(Modifier.weight(1f))
            if (isOwner && onHighlightClick != null) {
                IconButton(onClick = onHighlightClick) {
                    Icon(
                        Icons.Default.Bookmark,
                        contentDescription = if (story.highlighted) "Quitar de destacadas" else "Destacar en el perfil",
                        tint = if (story.highlighted) MaterialTheme.colorScheme.primary else Color.White
                    )
                }
            }
            if (isOwner) {
                FilledTonalIconButton(onClick = onViewersClick, modifier = Modifier.size(48.dp), colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.White.copy(alpha = 0.18f), contentColor = Color.White)) {
                    Icon(Icons.Filled.Visibility, contentDescription = "Vistas", modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
            }
            if (onSaveClick != null) {
                IconButton(onClick = onSaveClick) {
                    Icon(Icons.Default.Download, contentDescription = stringResource(R.string.story_save), tint = Color.White)
                }
            }
            IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White) }
        }
        if (story.caption.isNotBlank()) {
            Spacer(Modifier.height(VividSpace.xs))
            Surface(shape = VividExpressiveShapes.Media, color = Color.Black.copy(alpha = 0.35f)) {
                Text(story.caption, color = Color.White, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(horizontal = VividSpace.s, vertical = 6.dp))
            }
        }
    }
}

@Composable
private fun StoryHeaderAvatar(story: ViewerStory) {
    com.vivid.app.ui.components.UserAvatar(
        imageUrl = story.avatarUrl,
        name = story.username,
        size = 32.dp
    )
}

@UnstableApi
@Composable
private fun VideoStoryPlayer(story: ViewerStory, paused: Boolean, onCompleted: () -> Unit) {
    val latestCompleted by rememberUpdatedState(onCompleted)
    val player = com.vivid.app.util.rememberPooledExoPlayer(
        mediaUrl = story.videoUrl,
        playWhenReady = !paused,
        repeatMode = Player.REPEAT_MODE_OFF
    )
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED) latestCompleted()
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }
    AndroidView(factory = { ctx -> PlayerView(ctx).apply { useController = false; this.player = player } }, modifier = Modifier.fillMaxSize())
}

@Composable
private fun PhotoStoryView(story: ViewerStory) {
    val bitmap = remember(story.mediaBase64) { decodeBase64Bitmap(story.mediaBase64) }
    when {
        // Fotos nuevas se suben a B2: mediaUrl trae la URL firmada.
        story.mediaUrl.isNotBlank() -> com.vivid.app.ui.components.VividAsyncImage(
            model = story.mediaUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 100.dp),
            contentScale = ContentScale.Fit,
            placeholderColor = Color.Black,
            errorColor = Color.Black
        )
        bitmap != null -> Image(bitmap = bitmap.asImageBitmap(), contentDescription = null, modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 100.dp), contentScale = ContentScale.Fit)
        story.thumbnailUrl.isNotBlank() -> com.vivid.app.ui.components.VividAsyncImage(
            model = story.thumbnailUrl,
            contentDescription = null,
            modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 100.dp),
            contentScale = ContentScale.Fit,
            placeholderColor = Color.Black,
            errorColor = Color.Black
        )
        else -> Box(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 100.dp), contentAlignment = Alignment.Center) { Text("Story", color = Color.White) }
    }
}

@Composable
private fun StoryOverlaysLayer(story: ViewerStory, currentUserId: String) {
    if (story.overlays.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Dibujo libre: trazos normalizados repintados sobre el media.
        val drawOverlays = story.overlays.filterIsInstance<StoryOverlay.DrawOverlay>()
        if (drawOverlays.isNotEmpty()) {
            Canvas(Modifier.fillMaxSize()) {
                for (overlay in drawOverlays) {
                    for (stroke in overlay.strokes) {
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
                            style = Stroke(
                                width = stroke.width * size.width,
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )
                    }
                }
            }
        }

        // Encuesta votable (votos en pollVotes/{uid}, agregados en cliente).
        story.overlays.filterIsInstance<StoryOverlay.PollOverlay>().firstOrNull()?.let { poll ->
            StoryPollVotingCard(
                storyId = story.id,
                poll = poll,
                currentUserId = currentUserId,
                modifier = Modifier.offset(x = maxWidth * poll.x, y = maxHeight * poll.y)
            )
        }

        // Enlace: pill tappable que abre la URL en el navegador.
        story.overlays.filterIsInstance<StoryOverlay.LinkOverlay>().firstOrNull()?.let { link ->
            Surface(
                shape = VividExpressiveShapes.ChipSelected,
                color = Color.White,
                contentColor = Color.Black,
                modifier = Modifier
                    .offset(x = maxWidth * link.x, y = maxHeight * link.y)
                    .clickable { runCatching { uriHandler.openUri(link.url) } }
            ) {
                Text(
                    text = link.label.ifBlank { link.url.substringAfter("://").substringBefore('/') },
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.xs)
                )
            }
        }
    }
}

@Composable
private fun StoryPollVotingCard(
    storyId: String,
    poll: StoryOverlay.PollOverlay,
    currentUserId: String,
    modifier: Modifier = Modifier
) {
    val db = FirebaseFirestore.getInstance()
    val scope = rememberCoroutineScope()
    var votesA by remember(storyId) { mutableIntStateOf(0) }
    var votesB by remember(storyId) { mutableIntStateOf(0) }
    var myChoice by remember(storyId) { mutableStateOf(-1) }

    DisposableEffect(storyId, currentUserId) {
        var totalA = 0
        var totalB = 0
        var mine = -1
        val registration = db.collection("stories").document(storyId)
            .collection("pollVotes")
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                totalA = 0; totalB = 0; mine = -1
                for (doc in snap.documents) {
                    val choice = (doc.getLong("choice") ?: 0L).toInt()
                    if (choice == 0) totalA++ else if (choice == 1) totalB++
                    if (doc.id == currentUserId) mine = choice
                }
                votesA = totalA; votesB = totalB; myChoice = mine
            }
        onDispose { registration.remove() }
    }

    fun optionLabel(label: String, votes: Int): String {
        val total = votesA + votesB
        if (total == 0) return label
        val pct = (votes * 100 + total / 2) / total
        return "$label · $pct%"
    }

    Surface(
        shape = VividExpressiveShapes.MediumCard,
        color = Color(0xFF18181C).copy(alpha = 0.92f),
        contentColor = Color.White,
        modifier = modifier.width(240.dp)
    ) {
        Column(
            modifier = Modifier.padding(VividSpace.s),
            verticalArrangement = Arrangement.spacedBy(VividSpace.xxs)
        ) {
            Text(
                poll.question,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
            listOf(poll.optionA to 0, poll.optionB to 1).forEach { (label, choice) ->
                val selected = myChoice == choice
                Surface(
                    shape = VividExpressiveShapes.ChipSelected,
                    color = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else Color.White,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(enabled = currentUserId.isNotBlank()) {
                            scope.launch {
                                runCatching {
                                    db.collection("stories").document(storyId)
                                        .collection("pollVotes").document(currentUserId)
                                        .set(
                                            mapOf(
                                                "choice" to choice.toLong(),
                                                "createdAt" to FieldValue.serverTimestamp()
                                            ),
                                            SetOptions.merge()
                                        ).await()
                                }
                            }
                        }
                ) {
                    Text(
                        optionLabel(label, if (choice == 0) votesA else votesB),
                        modifier = Modifier.padding(horizontal = VividSpace.s, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        }
    }
}

private fun decodeBase64Bitmap(base64: String): Bitmap? {
    if (base64.isBlank()) return null
    return try {
        val bytes = Base64.decode(base64, Base64.NO_WRAP)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    } catch (_: Exception) { null }
}
