package com.vivid.app.presentation.feed

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import android.widget.Toast
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.compose.SubcomposeAsyncImage
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import com.vivid.app.R
import com.vivid.app.theme.LocalVividAnimationsEnabled
import com.vivid.app.theme.VividSpace
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividShapes
import com.vivid.app.theme.VividMaterialShapes
import com.vivid.app.ui.components.DoubleTapLikeBox
import com.vivid.app.ui.components.UserAvatar
import com.vivid.app.ui.components.VividHashtagCaption
import com.vivid.app.ui.components.VividLikeButton
import com.vivid.app.ui.haptics.rememberVividHaptics
import com.vivid.app.util.MediaSaver
import com.vivid.app.util.SettingsManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import androidx.compose.ui.text.style.TextAlign
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ── Skeleton loading state (M3) ──

@Composable
internal fun FeedSkeleton() {
    val animationsEnabled = LocalVividAnimationsEnabled.current
    val alpha = if (animationsEnabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "skeleton")
        infiniteTransition.animateFloat(
            initialValue = 0.3f, targetValue = 0.7f,
            animationSpec = infiniteRepeatable(tween(800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "skeletonAlpha"
        ).value
    } else 0.5f

    Column(Modifier.fillMaxWidth().padding(VividSpace.m)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
            Spacer(Modifier.width(VividSpace.s))
            Column {
                Box(Modifier.width(120.dp).height(14.dp).clip(VividShapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
                Spacer(Modifier.height(VividSpace.xxs))
                Box(Modifier.width(80.dp).height(10.dp).clip(VividShapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
            }
        }
        Spacer(Modifier.height(VividSpace.s))
        Box(Modifier.fillMaxWidth().height(300.dp).clip(VividExpressiveShapes.MediumCard).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
        Spacer(Modifier.height(VividSpace.s))
        Box(Modifier.width(200.dp).height(14.dp).clip(VividShapes.extraSmall).background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = alpha)))
    }
}

// ── Error state ──

@Composable
internal fun FeedErrorState(onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(VividSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Contenedor con la forma expresiva (Cookie9Sided) en vez de un ícono
        // suelto de 64dp: mantiene la semántica de error (errorContainer) pero
        // grita "Material Expressive". Igual patrón que VividEmptyState.
        Surface(
            shape = VividMaterialShapes.EmptyStateContainer,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier.size(104.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.WifiOff,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
        Spacer(Modifier.height(VividSpace.m))
        Text(
            stringResource(R.string.feed_error_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(VividSpace.xs))
        Text(
            stringResource(R.string.feed_error_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(VividSpace.m))
        FilledTonalButton(onClick = onRetry) {
            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(VividSpace.xs))
            Text(stringResource(R.string.feed_error_retry))
        }
    }
}

// ── Empty state ──

@Composable
internal fun FeedEmptyState() {
    Column(
        modifier = Modifier.fillMaxWidth().padding(VividSpace.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        // Contenedor con la forma expresiva (Cookie9Sided) en surfaceContainerHigh
        // con el ícono en onSurfaceVariant: el detalle que grita "Material
        // Expressive", en vez de un PhotoLibrary de 72dp flotando en un Column.
        Surface(
            shape = VividMaterialShapes.EmptyStateContainer,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier.size(104.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    Icons.Default.PhotoLibrary,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Spacer(Modifier.height(VividSpace.m))
        Text(
            stringResource(R.string.feed_empty_title),
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(Modifier.height(VividSpace.xs))
        Text(
            stringResource(R.string.feed_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

// ── InlineFollowButton ──

@Composable
internal fun InlineFollowButton(
    isFollowing: Boolean,
    hasPendingRequest: Boolean,
    onClick: () -> Unit
) {
    val label = when {
        isFollowing -> stringResource(R.string.follow_button_following)
        hasPendingRequest -> stringResource(R.string.follow_button_requested)
        else -> stringResource(R.string.follow_button_follow)
    }
    val containerColor = when {
        isFollowing -> MaterialTheme.colorScheme.surfaceContainerHighest
        hasPendingRequest -> MaterialTheme.colorScheme.surfaceContainerHighest
        else -> MaterialTheme.colorScheme.primary
    }
    val contentColor = when {
        isFollowing -> MaterialTheme.colorScheme.onSurface
        hasPendingRequest -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> MaterialTheme.colorScheme.onPrimary
    }
    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = containerColor, contentColor = contentColor),
        contentPadding = PaddingValues(horizontal = VividSpace.m, vertical = 2.dp),
        modifier = Modifier.height(32.dp),
        shape = RoundedCornerShape(8.dp)
    ) { Text(label, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)) }
}

// ── Post author avatar ──

@Composable
internal fun PostAuthorAvatar(
    post: PostData,
    onClick: (() -> Unit)? = null
) {
    UserAvatar(
        imageUrl = post.userProfilePicture,
        name = post.username,
        // El avatar es el ancla de la transición compartida hacia el perfil:
        // el mismo círculo crece hasta la cabecera en vez de cortar a negro.
        userId = post.userId,
        size = 44.dp,
        contentDescription = stringResource(R.string.avatar_description),
        modifier = if (onClick == null) {
            Modifier
        } else {
            Modifier.clip(CircleShape).clickable(onClick = onClick)
        }
    )
}

// ── Post image ──

@Composable
fun PostImage(
    imageBase64: String,
    imageUrl: String,
    username: String,
    modifier: Modifier = Modifier,
    useDefaultHeight: Boolean = true,
    storageKey: String = "",
    onUrlExpired: () -> Unit = {},
    altText: String = "",
    isTextPost: Boolean = false,
    textStyle: String = "",
    caption: String = "",
    imageUrls: List<String> = emptyList(),
    storageKeys: List<String> = emptyList()
) {
    val containerModifier = if (useDefaultHeight) modifier.fillMaxWidth().heightIn(max = 500.dp) else modifier.fillMaxSize()

    Box(
        modifier = containerModifier.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        when {
            // Case 0: post de solo texto (degradado expresivo + caption grande)
            isTextPost -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(com.vivid.app.presentation.feed.TextPostStyles.brush(textStyle)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = androidx.compose.ui.graphics.Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(VividSpace.l)
                    )
                }
            }
            // Case 1: Base64 image (fallback when B2 fails)
            imageBase64.isNotBlank() -> {
                var bitmap by remember(imageBase64) { mutableStateOf<Bitmap?>(null) }
                var isLoading by remember(imageBase64) { mutableStateOf(true) }
                var hasError by remember(imageBase64) { mutableStateOf(false) }

                LaunchedEffect(imageBase64) {
                    isLoading = true
                    hasError = false
                    bitmap = withContext(Dispatchers.IO) {
                        try {
                            val bytes = try {
                                Base64.decode(imageBase64, Base64.NO_WRAP)
                            } catch (_: Exception) {
                                Base64.decode(imageBase64, Base64.DEFAULT)
                            }
                            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        } catch (_: Exception) { null }
                    }
                    hasError = bitmap == null
                    isLoading = false
                }

                when {
                    isLoading -> LoadingIndicator(
                        // Misma secuencia de polígonos de Vivid que el resto de
                        // la app, para que la espera "sepa" a marca aquí también.
                        polygons = VividMaterialShapes.LoadingSequence
                    )
                    hasError || bitmap == null -> Icon(
                        Icons.Default.BrokenImage,
                        contentDescription = stringResource(R.string.feed_loading_image_error),
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = altText.ifBlank { "Post de $username" },
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Fit
                    )
                }
            }

            // Case 1b: Carrusel de varias fotos (pager + contador + puntos)
            imageUrls.size > 1 && imageBase64.isBlank() -> {
                val pagerState = rememberPagerState(pageCount = { imageUrls.size })
                Box(Modifier.fillMaxSize()) {
                    HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                        SubcomposeAsyncImage(
                            model = imageUrls[page],
                            contentDescription = altText.ifBlank { "Post de $username" },
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Fit,
                            loading = {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    LoadingIndicator(
                                        modifier = Modifier.size(36.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                        polygons = VividMaterialShapes.LoadingSequence
                                    )
                                }
                            },
                            error = {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Default.BrokenImage,
                                        contentDescription = "Error",
                                        modifier = Modifier.size(32.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                    )
                                }
                            }
                        )
                    }
                    Surface(
                        shape = VividExpressiveShapes.ChipSelected,
                        color = androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.55f),
                        contentColor = androidx.compose.ui.graphics.Color.White,
                        modifier = Modifier.align(Alignment.TopEnd).padding(VividSpace.s)
                    ) {
                        Text(
                            "${pagerState.currentPage + 1}/${imageUrls.size}",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.padding(horizontal = VividSpace.xs, vertical = 2.dp)
                        )
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = VividSpace.xs),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        repeat(imageUrls.size) { dot ->
                            val selected = pagerState.currentPage == dot
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) androidx.compose.ui.graphics.Color.White else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.45f))
                                    .size(if (selected) 8.dp else 6.dp)
                            )
                        }
                    }
                }
            }
            // Case 2: Remote URL (B2 with signed URL)
            imageUrl.isNotBlank() -> {
                var hasNotifiedExpired by remember(storageKey, imageUrl) { mutableStateOf(false) }

                SubcomposeAsyncImage(
                    model = imageUrl,
                    contentDescription = altText.ifBlank { "Post de $username" },
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit,
                    loading = {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            LoadingIndicator(
                                modifier = Modifier.size(36.dp),
                                color = MaterialTheme.colorScheme.primary,
                                polygons = VividMaterialShapes.LoadingSequence
                            )
                        }
                    },
                    error = {
                        if (storageKey.isNotBlank() && !hasNotifiedExpired) {
                            hasNotifiedExpired = true
                            onUrlExpired()
                        }
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Default.BrokenImage,
                                    contentDescription = "Error",
                                    modifier = Modifier.size(32.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                                Spacer(Modifier.height(VividSpace.xxs))
                                Text(
                                    stringResource(R.string.feed_loading_image_error),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                )
                                if (storageKey.isNotBlank() && !hasNotifiedExpired) {
                                    TextButton(onClick = {
                                        hasNotifiedExpired = true
                                        onUrlExpired()
                                    }) { Text(stringResource(R.string.feed_retry)) }
                                }
                            }
                        }
                    },
                    onError = {
                        if (storageKey.isNotBlank() && !hasNotifiedExpired) {
                            hasNotifiedExpired = true
                            onUrlExpired()
                        }
                    }
                )
            }

            // Case 3: no image (avoid infinite spinner)
            else -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.AccountCircle,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.width(VividSpace.xs))
                    Text(
                        username,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/**
 * Encuesta de un post: votos en `posts/{id}/pollVotes/{uid}` (reglas: leer
 * si puedes ver el post, votar solo tu documento con choice 0/1).
 */
@Composable
private fun PostPollCard(post: PostData, currentUserId: String) {
    val db = remember { com.google.firebase.firestore.FirebaseFirestore.getInstance() }
    val scope = rememberCoroutineScope()
    var votesA by remember(post.id) { mutableIntStateOf(0) }
    var votesB by remember(post.id) { mutableIntStateOf(0) }
    var myChoice by remember(post.id) { mutableStateOf(-1) }

    DisposableEffect(post.id, currentUserId) {
        val registration = db.collection("posts").document(post.id)
            .collection("pollVotes")
            .addSnapshotListener { snap, error ->
                if (error != null || snap == null) return@addSnapshotListener
                var totalA = 0
                var totalB = 0
                var mine = -1
                for (doc in snap.documents) {
                    val choice = (doc.getLong("choice") ?: 0L).toInt()
                    if (choice == 0) totalA++ else if (choice == 1) totalB++
                    if (doc.id == currentUserId) mine = choice
                }
                votesA = totalA
                votesB = totalB
                myChoice = mine
            }
        onDispose { registration.remove() }
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = VividSpace.s, vertical = VividSpace.xs),
        verticalArrangement = Arrangement.spacedBy(VividSpace.xs)
    ) {
        Text(
            post.pollQuestion,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
        )
        listOf(post.pollOptionA to 0, post.pollOptionB to 1).forEach { (label, choice) ->
            val votes = if (choice == 0) votesA else votesB
            val total = votesA + votesB
            val selected = myChoice == choice
            Surface(
                shape = VividExpressiveShapes.MediumCard,
                color = if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = currentUserId.isNotBlank()) {
                        scope.launch {
                            runCatching {
                                db.collection("posts").document(post.id)
                                    .collection("pollVotes").document(currentUserId)
                                    .set(
                                        mapOf(
                                            "choice" to choice.toLong(),
                                            "createdAt" to com.google.firebase.firestore.FieldValue.serverTimestamp()
                                        ),
                                        com.google.firebase.firestore.SetOptions.merge()
                                    ).await()
                            }
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.padding(VividSpace.s),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    if (total > 0) {
                        Text(
                            "${(votes * 100 + total / 2) / total}%",
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

// ── PostCard ──

@Composable
internal fun PostCard(
    post: PostData,
    currentUserId: String,
    isFollowingAuthor: Boolean,
    hasPendingRequestToAuthor: Boolean,
    onOpenPost: (PostData) -> Unit,
    onOpenAuthorProfile: (String) -> Unit = {},
    onOpenComments: (PostData) -> Unit,
    onOpenDetails: (PostData) -> Unit,
    onEditPost: (PostData) -> Unit,
    onDeletePost: (PostData) -> Unit,
    onArchivePost: (PostData) -> Unit = {},
    onToggleFollow: (String) -> Unit,
    onToggleSave: (PostData) -> Unit,
    onToggleLike: (PostData) -> Unit,
    onShare: (PostData) -> Unit,
    onReportPost: (String, String, String) -> Unit = { _, _, _ -> },
    onImageUrlExpired: (PostData) -> Unit = {},
    onMusicUrlExpired: (PostData) -> Unit = {},
    onVideoUrlExpired: (PostData) -> Unit = {},
    onHashtagClick: (String) -> Unit = {},
    onNotInterested: ((PostData) -> Unit)? = null,
    onMuteAuthor: ((PostData) -> Unit)? = null
) {
    val haptics = rememberVividHaptics()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var translatedCaption by remember(post.id) { mutableStateOf<String?>(null) }
    var showTranslated by remember(post.id) { mutableStateOf(false) }
    var translating by remember(post.id) { mutableStateOf(false) }
    val msgSavedToGallery = stringResource(R.string.saved_to_gallery)
    val msgSaveToGalleryFailed = stringResource(R.string.save_to_gallery_failed)

    Column(modifier = Modifier.fillMaxWidth()) {
        // ── Header ──
        Row(
            modifier = Modifier.fillMaxWidth().padding(VividSpace.s),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PostAuthorAvatar(post) { onOpenAuthorProfile(post.userId) }
            Spacer(Modifier.width(VividSpace.s))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onOpenAuthorProfile(post.userId) }
            ) {
                Text(post.username, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Text(formatTimestamp(post.timestamp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            if (post.userId != currentUserId && currentUserId.isNotBlank()) {
                InlineFollowButton(
                    isFollowing = isFollowingAuthor,
                    hasPendingRequest = hasPendingRequestToAuthor,
                    onClick = {
                        haptics.toggle(!isFollowingAuthor)
                        onToggleFollow(post.userId)
                    }
                )
            }

            var showMenu by remember { mutableStateOf(false) }
            Box {
                IconButton(
                    onClick = {
                        haptics.longPress()
                        showMenu = true
                    }
                ) { Icon(Icons.Default.MoreVert, stringResource(R.string.feed_more_options)) }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    if (post.userId != currentUserId) {
                        onNotInterested?.let { action ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.discovery_not_interested)) },
                                onClick = { showMenu = false; action(post) })
                        }
                        onMuteAuthor?.let { action ->
                            DropdownMenuItem(text = { Text(stringResource(R.string.discovery_mute_author)) },
                                onClick = { showMenu = false; action(post) })
                        }
                    }
                    if (post.userId == currentUserId) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.action_archive)) }, onClick = { showMenu = false; onArchivePost(post) }, leadingIcon = { Icon(Icons.Default.Archive, null) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.feed_edit)) }, onClick = { showMenu = false; onEditPost(post) }, leadingIcon = { Icon(Icons.Default.Edit, null) })
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.feed_delete), color = MaterialTheme.colorScheme.error) },
                            onClick = { showMenu = false; onDeletePost(post) },
                            leadingIcon = { Icon(Icons.Default.Delete, null, tint = MaterialTheme.colorScheme.error) }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_listen_post)) },
                        onClick = {
                            showMenu = false
                            if (com.vivid.app.util.TextSpeaker.isSpeaking()) {
                                com.vivid.app.util.TextSpeaker.stop()
                            } else {
                                com.vivid.app.util.TextSpeaker.speak(
                                    context,
                                    "${post.username}. ${post.caption}"
                                )
                            }
                        },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.VolumeUp, null) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.action_save_to_device)) },
                        onClick = {
                            showMenu = false
                            val saveUrl = if (post.isVideo) post.videoUrl else post.imageUrl
                            scope.launch {
                                val result = MediaSaver.saveToGallery(
                                    context, saveUrl, "vivid_${post.id}", post.isVideo
                                )
                                Toast.makeText(
                                    context,
                                    if (result.isSuccess) msgSavedToGallery else msgSaveToGalleryFailed,
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        },
                        leadingIcon = { Icon(Icons.Default.Download, null) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.feed_report_post), color = MaterialTheme.colorScheme.error) },
                        onClick = { showMenu = false; onReportPost(post.id, post.username, post.caption) },
                        leadingIcon = { Icon(Icons.Default.Warning, null, tint = MaterialTheme.colorScheme.error) }
                    )
                }
            }
        }

        // ── Media content ──
        // Doble toque = like (nunca deslike) + corazón; un toque abre el post.
        DoubleTapLikeBox(
            isLiked = post.isLiked,
            onLike = { onToggleLike(post) },
            onTap = { onOpenPost(post) },
            modifier = Modifier.fillMaxWidth()
        ) {
            when {
                post.isVideo && post.videoUrl.isNotBlank() -> PostVideoPlayer(
                    videoUrl = post.videoUrl,
                    thumbnailUrl = post.thumbnailUrl,
                    onUrlExpired = { onVideoUrlExpired(post) }
                )
                else -> PostImage(
                    imageBase64 = post.imageBase64,
                    imageUrl = post.imageUrl,
                    username = post.username,
                    altText = post.altText,
                    storageKey = post.storageKey,
                    onUrlExpired = { onImageUrlExpired(post) },
                    isTextPost = post.isTextPost,
                    textStyle = post.textStyle,
                    caption = post.caption,
                    imageUrls = post.imageUrls,
                    storageKeys = post.storageKeys
                )
            }
        }

        if (post.pollQuestion.isNotBlank()) {
            PostPollCard(post = post, currentUserId = currentUserId)
        }

        if (post.isVideo) {
            TextButton(onClick = { onOpenPost(post) }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.content_video_open))
            }
        }

        // ── Optional music (Material You 3) ──
        if (post.musicTitle.isNotBlank() || post.musicUrl.isNotBlank() || post.musicAssetFile.isNotBlank()) {
            PostMusicChip(post = post, onMusicUrlExpired = { onMusicUrlExpired(post) })
        }

        // ── Actions ──
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = VividSpace.xs, vertical = VividSpace.xxs), verticalAlignment = Alignment.CenterVertically) {
            VividLikeButton(
                isLiked = post.isLiked,
                onToggle = { onToggleLike(post) }
            )
            IconButton(onClick = { onOpenComments(post) }) { Icon(Icons.Default.ChatBubbleOutline, stringResource(R.string.feed_comment)) }
            IconButton(onClick = { onOpenDetails(post) }) { Icon(Icons.Default.Info, stringResource(R.string.feed_details)) }

            Spacer(Modifier.weight(1f))

            IconButton(
                onClick = {
                    haptics.toggle(!post.isSaved)
                    onToggleSave(post)
                }
            ) {
                Icon(
                    if (post.isSaved) Icons.Default.Bookmark else Icons.Default.BookmarkBorder,
                    stringResource(R.string.feed_save),
                    tint = if (post.isSaved) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                )
            }
            IconButton(
                onClick = {
                    haptics.confirm()
                    onShare(post)
                }
            ) { Icon(Icons.Default.Share, stringResource(R.string.feed_share)) }
        }

        // ── Likes count ──
        if (post.likesCount > 0 && !SettingsManager.hideLikesCount) {
            Text(
                stringResource(R.string.feed_likes_count, post.likesCount),
                modifier = Modifier.padding(horizontal = VividSpace.m),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
        }

        // ── Caption ──
        // Los #hashtags son tocables: abren Explorar filtrado por el tag.
        if (post.caption.isNotBlank()) {
            Row(
                modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.xxs),
                verticalAlignment = Alignment.Top
            ) {
                Text(post.username, style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                Spacer(Modifier.width(6.dp))
                VividHashtagCaption(
                    caption = if (showTranslated && translatedCaption != null) translatedCaption!! else post.caption,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    onHashtagClick = onHashtagClick
                )
                IconButton(
                    onClick = {
                        if (showTranslated) {
                            showTranslated = false
                        } else if (translatedCaption != null) {
                            showTranslated = true
                        } else if (!translating) {
                            translating = true
                            scope.launch {
                                val result = com.vivid.app.util.TextTranslator.translateIfNeeded(
                                    context, post.caption
                                )
                                translating = false
                                result.onSuccess { translated ->
                                    translatedCaption = translated
                                    showTranslated = translated != post.caption
                                    if (translated == post.caption) {
                                        android.widget.Toast.makeText(
                                            context,
                                            "Ya está en tu idioma o no se pudo detectar otro",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                }.onFailure {
                                    android.widget.Toast.makeText(
                                        context,
                                        "No se pudo traducir (descarga el modelo e inténtalo de nuevo)",
                                        android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    },
                    enabled = !translating,
                    modifier = Modifier.size(36.dp)
                ) {
                    if (translating) {
                        LoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            polygons = VividMaterialShapes.LoadingSequence
                        )
                    } else {
                        Icon(
                            Icons.Default.Translate,
                            contentDescription = if (showTranslated) "Ver original" else "Traducir",
                            tint = if (showTranslated) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // ── Comments count ──
        if (post.commentsCount > 0) {
            TextButton(onClick = { onOpenComments(post) }, modifier = Modifier.padding(horizontal = VividSpace.xs)) {
                Text(
                    stringResource(R.string.feed_view_comments, post.commentsCount),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Respiro interno del card: M3 recomienda 8-12dp entre tarjetas,
        // el espacio externo lo da el LazyColumn (12dp). Aquí solo dejamos
        // un pequeño padding inferior para que el contenido no pegue al borde
        // redondeado del surfaceContainerLow.
        Spacer(Modifier.height(VividSpace.xs))
    }
}

// ── Utility ──

internal fun formatTimestamp(ts: Long): String {
    if (ts <= 0) return ""
    return try { SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(ts)) } catch (_: Exception) { "" }
}
