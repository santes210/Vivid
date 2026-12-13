package com.vivid.app.presentation.messages

import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.vivid.app.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vivid.app.theme.LocalVividAnimationsEnabled
import com.vivid.app.theme.VividSpace
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.theme.VividShapes
import com.vivid.app.util.formatVoiceDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
internal fun RecordingBar(durationMs: Long, onCancel: () -> Unit, onSend: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
    ) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = VividSpace.s, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(Color.Red))
            Spacer(Modifier.width(10.dp))
            Text(formatVoiceDuration(durationMs), style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(VividSpace.s))
            RecordingWaveform(modifier = Modifier.weight(1f))
            IconButton(onClick = onCancel, modifier = Modifier.size(48.dp)) { Icon(Icons.Default.Close, contentDescription = "Cancelar", tint = MaterialTheme.colorScheme.onErrorContainer) }
            FilledIconButton(onClick = onSend, modifier = Modifier.size(48.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Enviar voz", modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
internal fun RecordingWaveform(modifier: Modifier = Modifier) {
    val animationsEnabled = LocalVividAnimationsEnabled.current
    val bars = 18

    if (!animationsEnabled) {
        Row(
            modifier = modifier,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(bars) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(20.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f))
                )
            }
        }
        return
    }

    val infinite = rememberInfiniteTransition(label = "wave")
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(bars) { i ->
            val anim by infinite.animateFloat(initialValue = 0.3f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = tween(420 + i * 35, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "bar$i")
            Box(modifier = Modifier.width(3.dp).height((10 + 16 * anim).dp).clip(RoundedCornerShape(2.dp)).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)))
        }
    }
}

@Composable
internal fun TypingIndicatorBubble() {
    val animationsEnabled = LocalVividAnimationsEnabled.current
    if (!animationsEnabled) {
        Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.Start) {
            Surface(shape = VividExpressiveShapes.MediumCard, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 0.dp, shadowElevation = 0.dp, modifier = Modifier.widthIn(max = 120.dp)) {
                Row(modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    repeat(3) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)))
                    }
                    Spacer(Modifier.width(VividSpace.xxs))
                    Text(stringResource(R.string.msg_typing), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        return
    }

    val infinite = rememberInfiniteTransition(label = "typing")
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.Start) {
        Surface(shape = VividExpressiveShapes.MediumCard, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 0.dp, shadowElevation = 0.dp, modifier = Modifier.widthIn(max = 120.dp)) {
            Row(modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.s), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(3) { idx ->
                    val delayMs = idx * 200
                    val scale by infinite.animateFloat(initialValue = 0.6f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = tween(500, delayMillis = delayMs, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = "dot$idx")
                    val alpha by infinite.animateFloat(initialValue = 0.45f, targetValue = 1f, animationSpec = infiniteRepeatable(animation = tween(500, delayMillis = delayMs), repeatMode = RepeatMode.Reverse), label = "a$idx")
                    Box(modifier = Modifier.size((8 * scale).dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = alpha)))
                }
                Spacer(Modifier.width(VividSpace.xxs))
                Text(stringResource(R.string.msg_typing), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
internal fun DateHeaderPill(timestamp: Long) {
    // Separador de fecha discreto: solo texto centrado, sin píldora ni sombra
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
        Text(
            text = formatDateHeader(timestamp),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.5.sp
            )
        )
    }
}

internal sealed interface MessageListItem {
    val key: String
    data class ChatMessage(val message: Message) : MessageListItem { override val key get() = message.id }
    data class Upload(val upload: ImageUpload) : MessageListItem { override val key get() = "upload_${upload.localId}" }
    data class Voice(val upload: VoiceUpload) : MessageListItem { override val key get() = "vup_${upload.localId}" }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubble(
    message: Message,
    isMine: Boolean,
    isGroupStart: Boolean,
    isGroupEnd: Boolean,
    onLongPress: () -> Unit = {},
    onDoubleTap: () -> Unit = {},
    onImageClick: (String) -> Unit = {},
    onResignImage: (Message) -> Unit = {},
    onViewOnceTap: (Message) -> Unit = {},
    onResignVoice: (Message) -> Unit = {},
    onOpenReel: (String) -> Unit = {},
    onOpenPost: (String) -> Unit = {},
    pauseMedia: Boolean = false,
    chatId: String = ""
) {
    val sharedReelId = remember(message.text) {
        com.vivid.app.presentation.reels.ReelLinks.fromMessage(message.text)
    }
    val sharedPostId = remember(message.text) { com.vivid.app.presentation.reels.ReelLinks.postFromMessage(message.text) }
    val alignment = if (isMine) Alignment.CenterEnd else Alignment.CenterStart
    // La esquina inferior junto al autor funciona como una cola sutil: el resto
    // conserva 20dp. Es la silueta asimétrica característica de un chat M3 moderno.
    val bubbleShape = if (isMine) {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 4.dp)
    } else {
        RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 20.dp)
    }
    // Burbujas con colores tonales del usuario: primario para las mías, neutro para las suyas.
    // Sin sombras ni degradados (M3 Expressive: superficies planas con jerarquía tonal).
    val bubbleColor = if (isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest
    val contentColor = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = alignment) {
        Column(horizontalAlignment = if (isMine) Alignment.End else Alignment.Start) {
            Box(contentAlignment = Alignment.BottomEnd) {
                Surface(shape = bubbleShape, color = bubbleColor, tonalElevation = 0.dp, shadowElevation = 0.dp, modifier = Modifier.widthIn(max = 280.dp).pointerInput(message.id) { detectTapGestures(onLongPress = { onLongPress() }, onDoubleTap = { onDoubleTap() }) }) {
                    Box(modifier = Modifier.padding(horizontal = if (message.type == "image") 4.dp else 14.dp, vertical = if (message.type == "image" || message.type == "voice") 8.dp else 9.dp)) {
                      Column {
                        // Cita del mensaje al que responde (reply).
                        if (message.replyToId.isNotBlank()) {
                            Surface(
                                shape = VividExpressiveShapes.SmallCard,
                                color = if (isMine) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = VividSpace.xs, vertical = VividSpace.xxs),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Reply, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(VividSpace.xxs))
                                    Column {
                                        Text(
                                            message.replySenderName.ifBlank { stringResource(R.string.chat_quoted_fallback) },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1
                                        )
                                        Text(
                                            message.replyPreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        when (message.type) {
                            "image" -> ImageMessageContent(message = message, isMine = isMine, onImageClick = onImageClick, onResignImage = onResignImage, onViewOnceTap = onViewOnceTap, onLongPress = onLongPress, onDoubleTap = onDoubleTap)
                            "voice" -> VoiceMessageContent(message = message, isMine = isMine, onResignVoice = onResignVoice, playbackAllowed = !pauseMedia)
                            "sticker" -> Column {
                                val stickerCd = stringResource(R.string.chat_sticker_cd)
                                if (message.imageUrl.isNotBlank()) {
                                    com.vivid.app.ui.components.VividAsyncImage(
                                        model = message.imageUrl,
                                        contentDescription = stickerCd,
                                        modifier = Modifier.size(180.dp).clip(VividExpressiveShapes.Media)
                                    )
                                } else {
                                Text(
                                    text = message.text,
                                    fontSize = 72.sp,
                                    lineHeight = 80.sp,
                                    modifier = Modifier.semantics { contentDescription = stickerCd }
                                )
                                }
                                Spacer(Modifier.height(3.dp))
                                MessageMetaRow(message = message, isMine = isMine)
                            }
                            "poll" -> PollMessageContent(message = message, chatId = chatId, isMine = isMine)
                            "story_reply" -> StoryReplyContent(message = message, isMine = isMine)
                            else -> Column {
                                val sharedNote = remember(message.text) {
                                    com.vivid.app.presentation.reels.ShareSelection.noteFromMessage(message.text)
                                }
                                if (sharedNote != null && (sharedReelId != null || sharedPostId != null)) {
                                    Text(com.vivid.app.util.SettingsManager.filterOffensiveWords(sharedNote),
                                        color = contentColor, style = MaterialTheme.typography.bodyLarge)
                                    Spacer(Modifier.height(8.dp))
                                }
                                if (sharedReelId != null) {
                                    FilledTonalButton(onClick = { onOpenReel(sharedReelId) }, shape = VividExpressiveShapes.MediumCard) {
                                        Icon(Icons.Default.PlayCircle, null, modifier = Modifier.size(36.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Column {
                                            Text(stringResource(R.string.chat_reel_card), fontWeight = FontWeight.Bold)
                                            Text(stringResource(R.string.chat_reel_watch), style = MaterialTheme.typography.labelSmall)
                                        }
                                    }
                                } else if (sharedPostId != null) {
                                    FilledTonalButton(onClick = { onOpenPost(sharedPostId) }, shape = VividExpressiveShapes.MediumCard) {
                                        Text(stringResource(R.string.content_post_card))
                                    }
                                } else {
                                    Text(text = com.vivid.app.util.SettingsManager.filterOffensiveWords(message.text), color = contentColor, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 20.sp))
                                }
                                Spacer(Modifier.height(3.dp))
                                MessageMetaRow(message = message, isMine = isMine)
                            }
                        }
                      }
                    }
                }
                if (message.reaction.isNotBlank()) {
                    Box(modifier = Modifier.offset(x = if (isMine) (-4).dp else 4.dp, y = 12.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surface).border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f), CircleShape).clickable { onDoubleTap() }.padding(horizontal = 5.dp, vertical = 1.dp), contentAlignment = Alignment.Center) { Text(text = message.reaction, fontSize = 13.sp) }
                }
            }
            if (message.reaction.isNotBlank()) Spacer(Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ImageMessageContent(message: Message, isMine: Boolean, onImageClick: (String) -> Unit, onResignImage: (Message) -> Unit, onViewOnceTap: (Message) -> Unit = {}, onLongPress: () -> Unit = {}, onDoubleTap: () -> Unit = {}) {
    var resignAttempted by remember(message.id) { mutableStateOf(false) }
    Column {
        if (message.viewOnce && !isMine) {
            // Placeholder de un solo uso: tocar abre el visor y, al cerrarlo,
            // el mensaje se consume (ver ChatScreen.closeImageViewer).
            Box(
                modifier = Modifier
                    .size(200.dp)
                    .clip(VividExpressiveShapes.Media)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .clickable { onViewOnceTap(message) },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(36.dp)
                    )
                    Spacer(Modifier.height(VividSpace.xs))
                    Text("Foto de un solo uso", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold))
                    Text(
                        "Toca para verla una vez",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            MessageMetaRow(message = message, isMine = isMine)
            return@Column
        }
        Box(modifier = Modifier.defaultMinSize(minWidth = 160.dp, minHeight = 160.dp).sizeIn(maxWidth = 240.dp, maxHeight = 320.dp).clip(VividExpressiveShapes.Media).combinedClickable(onClick = { onImageClick(message.imageUrl) }, onLongClick = { onLongPress() }, onDoubleClick = { onDoubleTap() })) {
            // Placeholder mientras baja la imagen: la burbuja ya tiene su
            // tamaño desde el primer frame (antes: burbuja vacía que "estallaba").
            com.vivid.app.ui.components.VividAsyncImage(
                model = message.imageUrl,
                contentDescription = "Imagen del chat",
                modifier = Modifier.fillMaxSize(),
                onError = { if (message.imageKey.isNotBlank() && !resignAttempted) { resignAttempted = true; onResignImage(message) } }
            )
        }
        Spacer(Modifier.height(3.dp))
        MessageMetaRow(message = message, isMine = isMine)
    }
}

@Composable
internal fun PollMessageContent(message: Message, chatId: String, isMine: Boolean) {
    val db = remember { FirebaseFirestore.getInstance() }
    val currentUserId = remember { FirebaseAuth.getInstance().currentUser?.uid.orEmpty() }
    val scope = rememberCoroutineScope()
    var votesA by remember(message.id) { mutableIntStateOf(0) }
    var votesB by remember(message.id) { mutableIntStateOf(0) }
    var votesC by remember(message.id) { mutableIntStateOf(0) }
    var votesD by remember(message.id) { mutableIntStateOf(0) }
    var myChoice by remember(message.id) { mutableIntStateOf(-1) }

    DisposableEffect(message.id, chatId) {
        if (chatId.isBlank()) {
            onDispose { }
        } else {
            val registration = db.collection("chats").document(chatId)
                .collection("messages").document(message.id)
                .collection("pollVotes")
                .addSnapshotListener { snap, error ->
                    if (error != null || snap == null) return@addSnapshotListener
                    var totalA = 0
                    var totalB = 0
                    var totalC = 0
                    var totalD = 0
                    var mine = -1
                    for (doc in snap.documents) {
                        val choice = (doc.getLong("choice") ?: 0L).toInt()
                        when (choice) {
                            0 -> totalA++
                            1 -> totalB++
                            2 -> totalC++
                            3 -> totalD++
                        }
                        if (doc.id == currentUserId) mine = choice
                    }
                    votesA = totalA
                    votesB = totalB
                    votesC = totalC
                    votesD = totalD
                    myChoice = mine
                }
            onDispose { registration.remove() }
        }
    }

    Column(modifier = Modifier.widthIn(min = 200.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Poll, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(VividSpace.xxs))
            Text(
                text = message.pollQuestion.ifBlank { message.text },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
        }
        Spacer(Modifier.height(VividSpace.xxs))
        val pollOptions = listOf(
            message.pollOptionA to 0,
            message.pollOptionB to 1,
            message.pollOptionC to 2,
            message.pollOptionD to 3
        ).filter { it.first.isNotBlank() }
        val totalVotesAll = votesA + votesB + votesC + votesD
        fun votesFor(choice: Int): Int = when (choice) {
            0 -> votesA
            1 -> votesB
            2 -> votesC
            else -> votesD
        }
        pollOptions.forEach { (label, choice) ->
            val selected = myChoice == choice
            Surface(
                shape = VividExpressiveShapes.ChipSelected,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = VividSpace.xxs)
                    .clickable(enabled = chatId.isNotBlank() && currentUserId.isNotBlank()) {
                        scope.launch {
                            runCatching {
                                db.collection("chats").document(chatId)
                                    .collection("messages").document(message.id)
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
                Column(modifier = Modifier.padding(horizontal = VividSpace.s, vertical = VividSpace.xxs)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = "Tu voto", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(VividSpace.xxs))
                        }
                        val total = totalVotesAll
                        if (total > 0) {
                            val votes = votesFor(choice)
                            Text(
                                "${(votes * 100 + total / 2) / total}%",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                    val totalVotes = totalVotesAll
                    if (totalVotes > 0) {
                        Spacer(Modifier.height(VividSpace.xxs))
                        val fraction = votesFor(choice).toFloat() / totalVotes
                        LinearWavyProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(VividShapes.extraSmall),
                            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceContainer
                        )
                    }
                }
            }
        }
        val totalAll = votesA + votesB + votesC + votesD
        if (totalAll > 0) {
            Text(
                "$totalAll voto(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(3.dp))
        MessageMetaRow(message = message, isMine = isMine)
    }
}

@Composable
internal fun VoiceMessageContent(message: Message, isMine: Boolean, onResignVoice: (Message) -> Unit, playbackAllowed: Boolean = true) {
    var isPlaying by remember(message.id) { mutableStateOf(false) }
    var progress by remember(message.id) { mutableFloatStateOf(0f) }
    var showError by remember { mutableStateOf(false) }
    // rememberSaveable: la transcripción sobrevive a salir de pantalla y volver.
    var transcript by rememberSaveable(message.id) { mutableStateOf<String?>(null) }
    var transcriptError by remember(message.id) { mutableStateOf<String?>(null) }
    var transcribing by remember(message.id) { mutableStateOf(false) }
    val transcribeScope = rememberCoroutineScope()
    val ctx = LocalContext.current
    val player = remember(message.voiceUrl) {
        ExoPlayer.Builder(ctx).build().apply {
            // Caché local: las notas de voz de B2 no se re-descargan en cada escucha
            if (com.vivid.app.util.VideoCacheManager.isCacheable(message.voiceUrl)) {
                setMediaSource(com.vivid.app.util.VideoCacheManager.buildCachedMediaSource(ctx, message.voiceUrl))
            } else {
                setMediaItem(MediaItem.fromUri(message.voiceUrl))
            }
            prepare()
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(playbackAllowed) {
        if (!playbackAllowed) { isPlaying = false; player.pause() }
    }

    val totalMs = message.voiceDurationMs.coerceAtLeast(1L)
    LaunchedEffect(isPlaying, message.id) {
        if (isPlaying) {
            player.play()
            while (isPlaying) {
                progress = (player.currentPosition.toFloat() / totalMs).coerceIn(0f, 1f)
                if (player.playbackState == Player.STATE_ENDED || progress >= 1f) {
                    progress = 1f
                    isPlaying = false
                    player.pause()
                    player.seekTo(0)
                    break
                }
                delay(100)
            }
        } else {
            player.pause()
        }
    }

    Column(modifier = Modifier.widthIn(min = 210.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledIconButton(
                onClick = { isPlaying = !isPlaying },
                modifier = Modifier.size(40.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                    modifier = Modifier.size(20.dp)
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                // Waveform que avanza con la reproducción
                VoiceWaveform(progress = progress, isMine = isMine)
                Spacer(Modifier.height(VividSpace.xxs))
                Text(
                    text = if (isPlaying) {
                        "${formatVoiceDuration((progress * totalMs).toLong())} / ${formatVoiceDuration(totalMs)}"
                    } else {
                        formatVoiceDuration(totalMs)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        Spacer(Modifier.height(VividSpace.xxs))
        MessageMetaRow(message = message, isMine = isMine, showResignVoice = showError, onResignVoice = onResignVoice)
        if (transcript != null) {
            Spacer(Modifier.height(VividSpace.xxs))
            Text(
                text = transcript!!,
                style = MaterialTheme.typography.bodySmall,
                color = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else if (message.voiceUrl.isNotBlank()) {
            Column {
                TextButton(
                    onClick = {
                        if (!transcribing) {
                            transcribing = true
                            transcriptError = null
                            transcribeScope.launch {
                                val result = com.vivid.app.util.VoiceTranscriber.transcribeUrl(ctx, message.voiceUrl)
                                transcribing = false
                                result.onSuccess { transcript = it }
                                    .onFailure { error ->
                                        transcriptError = error.message
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "No se pudo transcribir el audio"
                                    }
                            }
                        }
                    },
                    enabled = !transcribing,
                    contentPadding = PaddingValues(horizontal = VividSpace.xxs, vertical = 0.dp)
                ) {
                    Icon(Icons.Default.Subtitles, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(VividSpace.xxs))
                    Text(if (transcribing) "Transcribiendo…" else "Transcribir")
                }
                if (transcriptError != null) {
                    Text(
                        text = transcriptError!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
internal fun VoiceWaveform(progress: Float, isMine: Boolean) {
    val barHeights = listOf(5, 10, 7, 13, 9, 15, 8, 12, 6, 14, 10, 16, 7, 11, 9, 13, 6, 12, 8, 14)
    val activeColor = if (isMine) {
        MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.9f)
    } else {
        MaterialTheme.colorScheme.primary
    }
    val idleColor = activeColor.copy(alpha = 0.3f)
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
        barHeights.forEachIndexed { index, h ->
            val played = index < (barHeights.size * progress).toInt()
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(h.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(if (played) activeColor else idleColor)
            )
        }
    }
}

@Composable
internal fun StoryReplyContent(message: Message, isMine: Boolean) {
    val contentColor = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
    Column {
        Surface(
            shape = VividExpressiveShapes.Media,
            color = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.14f) else MaterialTheme.colorScheme.primaryContainer
        ) {
            Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = VividSpace.xs), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, tint = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(VividSpace.xs))
                Text("Respuesta a story", style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer else contentColor)
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(text = com.vivid.app.util.SettingsManager.filterOffensiveWords(message.text), color = contentColor, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 20.sp))
        Spacer(Modifier.height(3.dp))
        MessageMetaRow(message = message, isMine = isMine)
    }
}

@Composable
internal fun MessageMetaRow(message: Message, isMine: Boolean, showResignVoice: Boolean = false, onResignVoice: (Message) -> Unit = {}) {
    // Local observable: Locale.getDefault() en un composable no es
    // configuration-aware (lint NonObservableLocale) y quedaría stale si
    // el usuario cambia el idioma del sistema con el chat abierto.
    val locale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
    val metaColor = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End) {
        if (message.isEdited) {
            Text(
                text = stringResource(R.string.msg_edited),
                style = MaterialTheme.typography.labelSmall,
                color = metaColor
            )
            Spacer(Modifier.width(VividSpace.xxs))
        }
        Text(
            text = SimpleDateFormat("HH:mm", locale).format(Date(message.timestamp)),
            style = MaterialTheme.typography.labelSmall,
            color = metaColor
        )
        if (isMine) {
            Spacer(Modifier.width(3.dp))
            val icon: ImageVector
            val tint: Color
            val receiptCd: String
            when {
                message.isRead -> {
                    icon = Icons.Filled.DoneAll
                    tint = MaterialTheme.colorScheme.tertiary
                    receiptCd = stringResource(R.string.msg_read)
                }
                message.isDelivered -> {
                    icon = Icons.Filled.DoneAll
                    tint = metaColor
                    receiptCd = stringResource(R.string.msg_delivered)
                }
                else -> {
                    icon = Icons.Filled.Check
                    tint = metaColor
                    receiptCd = stringResource(R.string.msg_sent)
                }
            }
            Icon(icon, contentDescription = receiptCd, tint = tint, modifier = Modifier.size(12.dp))
        }
    }
}

@Composable
internal fun UploadBubble(upload: ImageUpload, onRetry: () -> Unit, onDismiss: () -> Unit) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(shape = VividExpressiveShapes.MediumCard, color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column(modifier = Modifier.widthIn(max = 260.dp).padding(horizontal = 14.dp, vertical = VividSpace.s)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(text = when (upload.phase) { ImageUpload.Phase.COMPRESSING -> "Comprimiendo imagen…"; ImageUpload.Phase.UPLOADING -> "Subiendo imagen… ${upload.progress}%"; ImageUpload.Phase.DONE -> "Imagen enviada"; ImageUpload.Phase.FAILED -> "No se pudo enviar la imagen" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                when (upload.phase) {
                    ImageUpload.Phase.COMPRESSING -> { Spacer(Modifier.height(10.dp)); CircularWavyProgressIndicator(modifier = Modifier.fillMaxWidth().height(4.dp), color = MaterialTheme.colorScheme.primary) }
                    ImageUpload.Phase.UPLOADING -> { Spacer(Modifier.height(10.dp)); LinearWavyProgressIndicator(progress = { upload.progress / 100f }, modifier = Modifier.fillMaxWidth().height(6.dp).clip(VividShapes.extraSmall), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainer) }
                    ImageUpload.Phase.FAILED -> { Spacer(Modifier.height(VividSpace.xxs)); Row(modifier = Modifier.align(Alignment.End), verticalAlignment = Alignment.CenterVertically) { TextButton(onClick = onDismiss) { Text("Descartar") }; TextButton(onClick = onRetry) { Text("Reintentar", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold) } } }
                    ImageUpload.Phase.DONE -> Unit
                }
            }
        }
    }
}

@Composable
internal fun VoiceUploadBubble(
    upload: VoiceUpload,
    onRetry: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Surface(shape = VividExpressiveShapes.MediumCard, color = MaterialTheme.colorScheme.primaryContainer) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = VividSpace.s),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Icons.Filled.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.widthIn(max = 240.dp)) {
                    Text(
                        text = if (upload.phase == ImageUpload.Phase.FAILED) {
                            upload.error ?: "No se pudo enviar la voz"
                        } else {
                            "Subiendo nota de voz… ${upload.progress}%"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (upload.phase == ImageUpload.Phase.UPLOADING) {
                        Spacer(Modifier.height(6.dp))
                        LinearWavyProgressIndicator(
                            progress = { upload.progress / 100f },
                            modifier = Modifier.width(160.dp).height(6.dp).clip(VividShapes.extraSmall)
                        )
                    }
                    if (upload.phase == ImageUpload.Phase.FAILED) {
                        Row(modifier = Modifier.align(Alignment.End)) {
                            TextButton(onClick = onDismiss) { Text("Descartar") }
                            TextButton(onClick = onRetry) { Text("Reintentar") }
                        }
                    }
                }
            }
        }
    }
}

internal fun isSameDay(t1: Long, t2: Long): Boolean { val df = SimpleDateFormat("yyyyMMdd", Locale.getDefault()); return df.format(Date(t1)) == df.format(Date(t2)) }
internal fun formatDateHeader(timestamp: Long): String { val now = System.currentTimeMillis(); return when { isSameDay(timestamp, now) -> "Hoy"; isSameDay(timestamp, now - 86_400_000) -> "Ayer"; else -> SimpleDateFormat("d 'de' MMMM", Locale.getDefault()).format(Date(timestamp)) } }

