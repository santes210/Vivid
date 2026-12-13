package com.vivid.app.presentation.messages

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.*
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.FileCopy
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import coil3.compose.AsyncImage
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.vivid.app.R
import com.vivid.app.theme.LocalVividAnimationsEnabled
import com.vivid.app.theme.VividSpace
import com.vivid.app.theme.VividExpressiveShapes
import com.vivid.app.util.formatVoiceDuration
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.compose.runtime.DisposableEffect
import com.vivid.app.ui.components.VividSnackbarHost
import com.vivid.app.ui.components.UserAvatar
import com.vivid.app.ui.components.VividAlertDialog
import com.vivid.app.ui.components.VividDialogTone


@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun ChatScreen(
    chatId: String,
    receiverId: String,
    otherUserName: String = "Usuario",
    onBack: () -> Unit = {},
    onOpenProfile: (String) -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val msgFinishRecording = stringResource(R.string.chat_reel_finish_recording)
    val msgChatExported = stringResource(R.string.chat_exported)
    val msgChatExportFailed = stringResource(R.string.chat_export_failed)
    val msgForwarded = stringResource(R.string.chat_forwarded)
    val currentUserId = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
    val clipboardManager = LocalClipboardManager.current
    val animationsEnabled = LocalVividAnimationsEnabled.current
    val messages: List<Message> = viewModel.messages.collectAsState(initial = emptyList()).value
    val canMessage: Boolean = viewModel.canMessage.collectAsState(initial = true).value
    val isOtherTyping: Boolean = viewModel.isOtherTyping.collectAsState().value
    val isRecording: Boolean = viewModel.isRecording.collectAsState().value
    val recDuration: Long = viewModel.recordingDurationMs.collectAsState().value
    val userMessage: String? = viewModel.userMessage.collectAsState().value
    val snackbarHostState = remember { SnackbarHostState() }

    val textSendPhase by viewModel.textSendPhase.collectAsState()
    var messageText by remember(currentUserId, chatId) { mutableStateOf(viewModel.draftText(chatId)) }
    var showMenu by remember { mutableStateOf(false) }
    var showTtlDialog by remember { mutableStateOf(false) }
    var showPollDialog by remember { mutableStateOf(false) }
    var pollQuestionInput by remember { mutableStateOf("") }
    var pollOptionAInput by remember { mutableStateOf("") }
    var pollOptionBInput by remember { mutableStateOf("") }
    var pollOptionCInput by remember { mutableStateOf("") }
    var pollOptionDInput by remember { mutableStateOf("") }
    var showStickerSheet by remember { mutableStateOf(false) }
    var stickerCategory by remember { mutableStateOf("Recientes") }
    var recentStickers by remember { mutableStateOf(loadRecentStickers(context)) }
    var customStickers by remember { mutableStateOf(com.vivid.app.util.CustomStickerStore.list(context)) }
    var stickerEditorSource by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var groupParticipantCount by remember(chatId) { mutableIntStateOf(0) }
    var replyTarget by remember(chatId) { mutableStateOf<Message?>(null) }
    val sendStickerAndRemember = { emoji: String ->
        viewModel.sendStickerMessage(chatId, receiverId, emoji, replyTarget)
        replyTarget = null
        val updated = (listOf(emoji) + recentStickers.filter { it != emoji }).take(18)
        recentStickers = updated
        saveRecentStickers(context, updated)
        showStickerSheet = false
    }
    var messageTtlSec by remember(chatId) { mutableLongStateOf(0L) }
    // Gestión de grupos (solo visible si chatId empieza por group_).
    var showRenameGroup by remember { mutableStateOf(false) }
    var renameGroupInput by remember { mutableStateOf("") }
    var showMembersDialog by remember { mutableStateOf(false) }
    var showLeaveGroupDialog by remember { mutableStateOf(false) }
    var showAddMemberDialog by remember { mutableStateOf(false) }
    var addMemberCandidates by remember { mutableStateOf<List<Triple<String, String, String>>>(emptyList()) }
    var addMemberSelected by remember { mutableStateOf<String?>(null) }
    var groupParticipants by remember(chatId) { mutableStateOf<List<String>>(emptyList()) }
    var groupParticipantNames by remember(chatId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var groupParticipantAvatars by remember(chatId) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var groupCreatedBy by remember(chatId) { mutableStateOf("") }
    var groupAdmins by remember(chatId) { mutableStateOf<List<String>>(emptyList()) }
    // Reenvío y búsqueda en la conversación.
    var showForwardDialog by remember { mutableStateOf(false) }
    var forwardSource by remember { mutableStateOf<Message?>(null) }
    var forwardCandidates by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var searchQueryInput by remember { mutableStateOf("") }
    var pinnedMessageId by remember(chatId) { mutableStateOf<String?>(null) }
    DisposableEffect(chatId) {
        val registration = com.google.firebase.firestore.FirebaseFirestore.getInstance()
            .collection("chats").document(chatId)
            .addSnapshotListener { snap, error ->
                if (error == null && snap != null) {
                    pinnedMessageId = snap.getString("pinnedMessageId")
                    messageTtlSec = snap.getLong("messageTtlSec") ?: 0L
                    groupParticipantCount = (snap.get("participants") as? List<*>)?.size ?: 0
                    groupParticipants = (snap.get("participants") as? List<*>)
                        ?.mapNotNull { it as? String }.orEmpty()
                    groupParticipantNames = (snap.get("participantNames") as? Map<*, *>).orEmpty()
                        .mapNotNull { (k, v) ->
                            val ks = k as? String; val vs = v as? String
                            if (ks != null && vs != null) ks to vs else null
                        }.toMap()
                    groupParticipantAvatars = (snap.get("participantAvatars") as? Map<*, *>).orEmpty()
                        .mapNotNull { (k, v) ->
                            val ks = k as? String; val vs = v as? String
                            if (ks != null && vs != null) ks to vs else null
                        }.toMap()
                    groupCreatedBy = snap.getString("createdBy").orEmpty()
                    groupAdmins = (snap.get("admins") as? List<*>)
                        ?.mapNotNull { it as? String }.orEmpty()
                }
            }
        onDispose { registration.remove() }
    }
    var showAttachMenu by remember { mutableStateOf(false) }
    var activeReactionMessageId by remember { mutableStateOf<String?>(null) }
    var selectedMessageForOptions by remember { mutableStateOf<Message?>(null) }
    var editingMessage by remember { mutableStateOf<Message?>(null) }
    var pendingDelete by remember { mutableStateOf<Message?>(null) }

    val imageUploads: List<ImageUpload> = viewModel.imageUploads.collectAsState(initial = emptyList()).value
    val voiceUploads: List<VoiceUpload> = viewModel.voiceUploads.collectAsState(initial = emptyList()).value
    var viewerImageUrl by remember { mutableStateOf<String?>(null) }
    var pendingConsumeViewOnce by remember { mutableStateOf<Message?>(null) }
    val closeImageViewer = {
        viewerImageUrl = null
        pendingConsumeViewOnce?.let { viewModel.consumeViewOnce(chatId, it) }
        pendingConsumeViewOnce = null
    }
    var viewerReelId by remember(chatId) { mutableStateOf<String?>(null) }
    var viewerCollection by remember(chatId) { mutableStateOf("reels") }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.sendImage(chatId, receiverId, uri, replyTarget)
            replyTarget = null
        }
    }

    // Creador de stickers: imagen estática (sin GIF) -> editor -> PNG 512.
    val stickerImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bmp = decodeStaticImageDownscaled(context, uri)
            if (bmp != null) {
                stickerEditorSource = bmp
            } else {
                android.widget.Toast.makeText(
                    context,
                    "Solo imágenes estáticas (sin GIF)",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    val viewOnceImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.sendImage(chatId, receiverId, uri, replyTarget, viewOnce = true)
            replyTarget = null
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) viewModel.startVoiceRecording()
        else viewModel.onMicrophonePermissionDenied()
    }

    val listState = rememberLazyListState()

    LaunchedEffect(chatId, receiverId, otherUserName) {
        viewModel.openChat(chatId, receiverId, otherUserName)
    }

    // Foto real del otro usuario para la cabecera: la ruta de navegación solo
    // trae id y nombre, así que se consulta el perfil aquí. Si tarda o falla,
    // UserAvatar muestra su bloque de carga y luego la letra inicial.
    var otherUserAvatar by remember(receiverId) { mutableStateOf("") }
    LaunchedEffect(receiverId) {
        if (receiverId.isBlank()) return@LaunchedEffect
        otherUserAvatar = runCatching {
            FirebaseFirestore.getInstance()
                .collection("users")
                .document(receiverId)
                .get()
                .await()
                .getString("avatarUrl")
        }.getOrNull().orEmpty()
    }

    // Candidatos a añadir al grupo: a quienes sigo y aún no están dentro.
    LaunchedEffect(showAddMemberDialog, currentUserId) {
        if (showAddMemberDialog && currentUserId.isNotBlank()) {
            val memberIds = runCatching {
                FirebaseFirestore.getInstance()
                    .collection("users").document(currentUserId)
                    .collection("following").get().await().documents.map { it.id }
            }.getOrDefault(emptyList())
            addMemberCandidates = memberIds.filter { it !in groupParticipants }.mapNotNull { memberId ->
                val userDoc = runCatching {
                    FirebaseFirestore.getInstance()
                        .collection("users").document(memberId).get().await()
                }.getOrNull() ?: return@mapNotNull null
                Triple(
                    memberId,
                    userDoc.getString("username").orEmpty(),
                    userDoc.getString("displayName").orEmpty()
                )
            }
        }
    }

    // Chats destino para reenviar (excluye el actual).
    LaunchedEffect(showForwardDialog, currentUserId) {
        if (showForwardDialog && currentUserId.isNotBlank()) {
            val docs = runCatching {
                FirebaseFirestore.getInstance()
                    .collection("chats")
                    .whereArrayContains("participants", currentUserId)
                    .limit(30).get().await().documents
            }.getOrDefault(emptyList())
            forwardCandidates = docs.mapNotNull { doc ->
                if (doc.id == chatId) return@mapNotNull null
                val groupName = doc.getString("groupName").orEmpty()
                val participants = (doc.get("participants") as? List<*>)
                    ?.mapNotNull { it as? String }.orEmpty()
                val otherId = participants.firstOrNull { it != currentUserId }
                val names = doc.get("participantNames") as? Map<*, *>
                val name = groupName.ifBlank {
                    (names?.get(otherId) as? String) ?: "Usuario"
                }
                doc.id to name
            }
        }
    }

    LaunchedEffect(userMessage) {
        userMessage?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeUserMessage(message)
        }
    }

    LaunchedEffect(
        messages.size,
        imageUploads.size,
        voiceUploads.size,
        isOtherTyping,
        animationsEnabled
    ) {
        if (messages.isNotEmpty() || isOtherTyping) {
            // Mantener el chat abajo; sin movimiento, saltar directamente al último mensaje.
            try {
                if (animationsEnabled) listState.animateScrollToItem(0)
                else listState.scrollToItem(0)
            } catch (_: Exception) {
                // La lista puede cambiar mientras se ejecuta el desplazamiento.
            }
        }
    }

    Scaffold(
        snackbarHost = { VividSnackbarHost(snackbarHostState) },
        topBar = {
            CenterAlignedTopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                    }
                },
                title = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.clickable { if (receiverId.isNotBlank()) onOpenProfile(receiverId) }
                    ) {
                        // Avatar real del otro usuario (antes: letra sobre un
                        // gradiente que ignoraba la foto). Con userId el avatar
                        // es el ancla de la transición compartida hacia el
                        // perfil: el círculo viaja de la cabecera del chat a la
                        // cabecera del perfil.
                        UserAvatar(
                            imageUrl = otherUserAvatar,
                            name = otherUserName,
                            userId = receiverId.ifBlank { null },
                            size = 40.dp
                        )
                        Spacer(Modifier.width(VividSpace.s))
                        Column {
                            Text(
                                otherUserName,
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                            )
                            if (isOtherTyping) {
                                Text(
                                    stringResource(R.string.msg_typing),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            } else {
                                Text(
                                    if (chatId.startsWith("group_") && groupParticipantCount > 1) {
                                        "$groupParticipantCount participantes"
                                    } else if (canMessage) stringResource(R.string.chat_online) else stringResource(R.string.account_private),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (canMessage) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                },
                actions = {
                    IconButton(onClick = {
                        searchQueryInput = ""
                        showSearchDialog = true
                    }) {
                        Icon(Icons.Default.Search, contentDescription = stringResource(R.string.chat_search_in))
                    }
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Opciones")
                        }
                        DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Ver perfil") },
                                onClick = {
                                    showMenu = false
                                    if (receiverId.isNotBlank()) onOpenProfile(receiverId)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.chat_export)) },
                                onClick = {
                                    showMenu = false
                                    scope.launch {
                                        val result = com.vivid.app.util.MediaSaver.saveBytesToDownloads(
                                            context,
                                            viewModel.buildChatExport(otherUserName).toByteArray(Charsets.UTF_8),
                                            "vivid_chat_$chatId.txt",
                                            "text/plain"
                                        )
                                        android.widget.Toast.makeText(
                                            context,
                                            if (result.isSuccess) msgChatExported else msgChatExportFailed,
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                    }
                                },
                                leadingIcon = { Icon(Icons.Default.Download, null) }
                            )
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        "Temporales: " + when (messageTtlSec) {
                                            86_400L -> "24 horas"
                                            604_800L -> "7 días"
                                            else -> "desactivados"
                                        }
                                    )
                                },
                                onClick = {
                                    showMenu = false
                                    showTtlDialog = true
                                },
                                leadingIcon = { Icon(Icons.Default.Schedule, null) }
                            )
                            if (chatId.startsWith("group_")) {
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chat_group_rename)) },
                                    onClick = {
                                        showMenu = false
                                        renameGroupInput = otherUserName
                                        showRenameGroup = true
                                    },
                                    leadingIcon = { Icon(Icons.Default.Edit, null) }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.chat_group_members) + " (${groupParticipants.size})") },
                                    onClick = {
                                        showMenu = false
                                        showMembersDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Default.Group, null) }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            stringResource(R.string.chat_group_leave),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        showMenu = false
                                        showLeaveGroupDialog = true
                                    },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Logout,
                                            null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { padding ->
        val bgBrush = Brush.verticalGradient(
            colors = listOf(
                MaterialTheme.colorScheme.background,
                MaterialTheme.colorScheme.surfaceContainer
            )
        )

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .padding(padding)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                if (textSendPhase != TextSendPhase.IDLE) {
                    Text(
                        text = stringResource(when (textSendPhase) {
                            TextSendPhase.SENDING -> R.string.chat_sending
                            TextSendPhase.SENT -> R.string.chat_sent
                            else -> R.string.chat_send_failed
                        }),
                        modifier = Modifier.padding(horizontal = VividSpace.m),
                        color = if (textSendPhase == TextSendPhase.FAILED) MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                when {
                    !canMessage -> {
                        Box(
                            modifier = Modifier.weight(1f).fillMaxWidth().padding(VividSpace.l),
                            contentAlignment = Alignment.Center
                        ) {
                            Surface(
                                shape = VividExpressiveShapes.SearchBar,
                                color = MaterialTheme.colorScheme.errorContainer,
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f))
                            ) {
                                Column(modifier = Modifier.padding(VividSpace.l), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("No puedes enviar mensajes", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.error)
                                    Spacer(Modifier.height(VividSpace.xs))
                                    Text("Esta cuenta es privada y todavía no la sigues.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }

                    messages.isEmpty() && imageUploads.none { it.phase != ImageUpload.Phase.DONE } && voiceUploads.isEmpty() && !isOtherTyping -> {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth().padding(VividSpace.l), contentAlignment = Alignment.Center) {
                            Surface(shape = VividExpressiveShapes.HeroCard, color = MaterialTheme.colorScheme.surfaceContainer) {
                                Column(modifier = Modifier.padding(VividSpace.l), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text("Aún no hay mensajes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                    Spacer(Modifier.height(VividSpace.xs))
                                    Text("Envía el primer mensaje para empezar la conversación.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                                }
                            }
                        }
                    }

                    else -> {
                        val listItems = remember(messages, imageUploads, voiceUploads) {
                            buildList {
                                messages.reversed().forEach { add(MessageListItem.ChatMessage(it)) }
                                imageUploads.filter { it.phase != ImageUpload.Phase.DONE }.reversed().forEach { add(MessageListItem.Upload(it)) }
                                voiceUploads.filter { it.phase != ImageUpload.Phase.DONE }.reversed().forEach { add(MessageListItem.Voice(it)) }
                            }
                        }

                        // Mensaje fijado: banner con salto al mensaje original.
                        val pinnedMessage = messages.firstOrNull { it.id == pinnedMessageId }
                        if (pinnedMessage != null) {
                            Surface(
                                shape = VividExpressiveShapes.SmallCard,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = VividSpace.m, vertical = VividSpace.xxs)
                                    .clickable {
                                        val idx = listItems.indexOfFirst { item ->
                                            (item as? MessageListItem.ChatMessage)?.message?.id == pinnedMessage.id
                                        }
                                        if (idx >= 0) {
                                            scope.launch {
                                                listState.animateScrollToItem(idx + if (isOtherTyping) 1 else 0)
                                            }
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = VividSpace.s, vertical = VividSpace.xs),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.PushPin, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(VividSpace.xs))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            stringResource(R.string.chat_pinned_title),
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            when (pinnedMessage.type) {
                                                "image" -> "📷 Imagen"
                                                "voice" -> "🎤 Nota de voz"
                                                "poll" -> "📊 " + pinnedMessage.pollQuestion.ifBlank { pinnedMessage.text }
                                                "sticker" -> pinnedMessage.text
                                                else -> pinnedMessage.text
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = VividSpace.m, vertical = VividSpace.m),
                            verticalArrangement = Arrangement.spacedBy(VividSpace.xxs),
                            reverseLayout = true
                        ) {
                            // Typing indicator as first item (bottom)
                            if (isOtherTyping) {
                                item(key = "typing") {
                                    TypingIndicatorBubble()
                                }
                            }
                            itemsIndexed(listItems, key = { _, item -> item.key }) { index, item ->
                                when (item) {
                                    is MessageListItem.Upload -> {
                                        UploadBubble(upload = item.upload, onRetry = { viewModel.retryImageUpload(chatId, receiverId, item.upload.localId) }, onDismiss = { viewModel.dismissImageUpload(item.upload.localId) })
                                    }
                                    is MessageListItem.Voice -> {
                                        VoiceUploadBubble(
                                            upload = item.upload,
                                            onRetry = {
                                                viewModel.retryVoiceUpload(chatId, receiverId, item.upload.localId)
                                            },
                                            onDismiss = { viewModel.dismissVoiceUpload(item.upload.localId) }
                                        )
                                    }
                                    is MessageListItem.ChatMessage -> {
                                        val message = item.message
                                        val isMine = message.senderId == currentUserId
                                        val reversed = messages.reversed()
                                        val prevMsg = if (index < reversed.size - 1) reversed[index + 1] else null
                                        val nextMsg = if (index > 0) reversed[index - 1] else null
                                        val isSameAsPrev = prevMsg?.senderId == message.senderId
                                        val isSameAsNext = nextMsg?.senderId == message.senderId
                                        val showDateHeader = prevMsg == null || !isSameDay(message.timestamp, prevMsg.timestamp)
                                        val isGroupStart = isSameAsPrev != true
                                        val isGroupEnd = isSameAsNext != true

                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(top = if (isGroupStart) 10.dp else 1.dp)
                                        ) {
                                            if (showDateHeader) DateHeaderPill(timestamp = message.timestamp)
                                            // En grupos, el nombre del remitente encabeza su bloque.
                                            if (chatId.startsWith("group_") && isGroupStart && !isMine && message.senderName.isNotBlank()) {
                                                Text(
                                                    message.senderName,
                                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(start = VividSpace.s, bottom = VividSpace.xxs)
                                                )
                                            }
                                            MessageBubble(
                                                message = message,
                                                isMine = isMine,
                                                isGroupStart = isGroupStart,
                                                isGroupEnd = isGroupEnd,
                                                onLongPress = {
                                                    // Long-press SOLO abre la barra de reacciones.
                                                    // Copiar/eliminar viven en el botón "⋯" de esa barra,
                                                    // así la ventana de opciones no tapa las reacciones.
                                                    activeReactionMessageId = message.id
                                                    selectedMessageForOptions = null
                                                },
                                                onDoubleTap = { viewModel.reactToMessage(chatId, message.id, "❤️") },
                                                onImageClick = { url -> viewerImageUrl = url },
                                                onViewOnceTap = { msg ->
                                                    pendingConsumeViewOnce = msg
                                                    viewerImageUrl = msg.imageUrl
                                                },
                                                onOpenReel = { id ->
                                                    if (isRecording) {
                                                        android.widget.Toast.makeText(context,
                                                            msgFinishRecording,
                                                            android.widget.Toast.LENGTH_SHORT).show()
                                                    } else { viewerCollection = "reels"; viewerReelId = id }
                                                },
                                                onOpenPost = { id ->
                                                    if (!isRecording) { viewerCollection = "posts"; viewerReelId = id }
                                                    else android.widget.Toast.makeText(context, msgFinishRecording, android.widget.Toast.LENGTH_SHORT).show()
                                                },
                                                pauseMedia = viewerReelId != null,
                                                chatId = chatId,
                                                onResignImage = { msg -> viewModel.refreshImageUrl(msg.id, msg.imageKey) },
                                                onResignVoice = { msg -> viewModel.refreshVoiceUrl(msg.id, msg.voiceKey) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Input bar (or recording bar) ──
                if (canMessage) {
                    if (isRecording) {
                        RecordingBar(
                            durationMs = recDuration,
                            onCancel = { viewModel.stopVoiceRecording(cancel = true) },
                            onSend = {
                                val file = viewModel.stopVoiceRecording(cancel = false)
                                if (file != null) {
                                    val dur = recDuration.coerceAtLeast(900L)
                                    viewModel.sendVoice(chatId, receiverId, file, dur, replyTarget)
                                    replyTarget = null
                                }
                            }
                        )
                    } else {
                        if (replyTarget != null) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = VividSpace.s, vertical = VividSpace.xxs),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Reply, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(VividSpace.xxs))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            replyTarget!!.senderName.ifBlank { stringResource(R.string.chat_replying_to) },
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                            maxLines = 1
                                        )
                                        Text(
                                            replyPreviewOf(replyTarget!!),
                                            style = MaterialTheme.typography.bodySmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(onClick = { replyTarget = null }) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.chat_cancel_reply))
                                    }
                                }
                            }
                        }
                        // ── Composer tipo dock: anclado al borde inferior, sin sombras ──
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            shape = RoundedCornerShape(28.dp),
                            tonalElevation = 2.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .navigationBarsPadding()
                                .imePadding()
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = VividSpace.xs),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalIconButton(
                                    onClick = { showAttachMenu = true },
                                    modifier = Modifier.size(44.dp),
                                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                ) {
                                    Icon(Icons.Default.Add, contentDescription = "Adjuntar", modifier = Modifier.size(22.dp))
                                }
                                Spacer(Modifier.width(VividSpace.xs))
                                OutlinedTextField(
                                    value = messageText,
                                    enabled = textSendPhase != TextSendPhase.SENDING,
                                    onValueChange = {
                                        messageText = it
                                        viewModel.saveDraft(chatId, it)
                                        viewModel.onTextChanged(chatId, it)
                                    },
                                    modifier = Modifier.weight(1f),
                                    placeholder = { Text("Escribe un mensaje…") },
                                    maxLines = 4,
                                    shape = RoundedCornerShape(28.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedBorderColor = Color.Transparent,
                                        unfocusedBorderColor = Color.Transparent,
                                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                )
                                Spacer(modifier = Modifier.width(VividSpace.xs))
                                if (messageText.isNotBlank()) {
                                    FilledIconButton(
                                        enabled = (receiverId.isNotBlank() || chatId.startsWith("group_")) && textSendPhase != TextSendPhase.SENDING,
                                        onClick = {
                                            val text = messageText
                                            if (text.isNotBlank()) {
                                                viewModel.sendMessage(chatId, text, receiverId, replyTarget) {
                                                    if (messageText == text) messageText = ""
                                                    replyTarget = null
                                                }
                                            }
                                        },
                                        modifier = Modifier.size(48.dp),
                                        shape = CircleShape,
                                        colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary)
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = stringResource(R.string.cd_send_message), modifier = Modifier.size(20.dp))
                                    }
                                } else {
                                    FilledTonalIconButton(
                                        onClick = {
                                            val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                                            if (hasPerm) viewModel.startVoiceRecording()
                                            else permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                        },
                                        modifier = Modifier.size(46.dp),
                                        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer)
                                    ) {
                                        Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.cd_voice_message), modifier = Modifier.size(22.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(
                visible = activeReactionMessageId != null,
                enter = if (animationsEnabled) fadeIn() + scaleIn() else EnterTransition.None,
                exit = if (animationsEnabled) fadeOut() + scaleOut() else ExitTransition.None,
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    // Scrim invisible: tocar fuera cierra la barra de reacciones
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                activeReactionMessageId = null
                                selectedMessageForOptions = null
                            }
                    )
                    // Menú de reacciones expresivo: superficie tonal plana, sin sombras ni bordes
                    Surface(
                        shape = VividExpressiveShapes.HeroCard,
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shadowElevation = 0.dp,
                        tonalElevation = 0.dp,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 92.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = VividSpace.xs),
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            listOf("❤️", "🥰", "😂", "😮", "😢", "🫶", "🔥", "🙃").forEach { emoji ->
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Transparent,
                                    modifier = Modifier.clickable {
                                        activeReactionMessageId?.let { msgId -> viewModel.reactToMessage(chatId, msgId, emoji) }
                                        activeReactionMessageId = null
                                        selectedMessageForOptions = null
                                    }
                                ) {
                                    Text(text = emoji, fontSize = 27.sp, modifier = Modifier.padding(5.dp))
                                }
                            }
                            // Botón "⋯": abre copiar/eliminar SIN tapar las reacciones
                            VerticalDivider(
                                modifier = Modifier
                                    .height(28.dp)
                                    .padding(horizontal = VividSpace.xs),
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            )
                            IconButton(
                                onClick = {
                                    val targetId = activeReactionMessageId
                                    activeReactionMessageId = null
                                    selectedMessageForOptions = messages.firstOrNull { it.id == targetId }
                                },
                                modifier = Modifier.size(36.dp)
                            ) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "Más opciones (copiar, eliminar)",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedMessageForOptions?.let { message ->
        ModalBottomSheet(
            onDismissRequest = { selectedMessageForOptions = null; activeReactionMessageId = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                Text("Opciones del Mensaje", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.padding(bottom = VividSpace.xs))
                when (message.type) {
                    "image" -> {
                        ListItem(headlineContent = { Text("Ver imagen") }, supportingContent = { Text("Imagen adjunta", maxLines = 1) }, leadingContent = { Icon(Icons.Filled.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }, modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable { viewerImageUrl = message.imageUrl; selectedMessageForOptions = null; activeReactionMessageId = null }, colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                    }
                    "voice" -> {
                        ListItem(headlineContent = { Text("Nota de voz") }, supportingContent = { Text(formatVoiceDuration(message.voiceDurationMs), maxLines = 1) }, leadingContent = { Icon(Icons.Filled.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }, modifier = Modifier.clip(VividExpressiveShapes.SmallCard), colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                    }
                    else -> {
                        ListItem(headlineContent = { Text("Copiar texto") }, supportingContent = { Text(message.text.take(80), maxLines = 1) }, leadingContent = { Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = MaterialTheme.colorScheme.primary) }, modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable { clipboardManager.setText(AnnotatedString(message.text)); selectedMessageForOptions = null; activeReactionMessageId = null }, colors = ListItemDefaults.colors(containerColor = Color.Transparent))
                    }
                }
                ListItem(
                    headlineContent = { Text(stringResource(if (pinnedMessageId == message.id) R.string.chat_unpin else R.string.chat_pin)) },
                    supportingContent = { Text(message.text.take(40), maxLines = 1) },
                    leadingContent = { Icon(Icons.Filled.PushPin, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        viewModel.setPinnedMessage(chatId, if (pinnedMessageId == message.id) null else message.id)
                        selectedMessageForOptions = null
                        activeReactionMessageId = null
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.chat_reply)) },
                    supportingContent = { Text(replyPreviewOf(message), maxLines = 1) },
                    leadingContent = { Icon(Icons.Filled.Reply, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        replyTarget = message
                        selectedMessageForOptions = null
                        activeReactionMessageId = null
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.chat_forward)) },
                    supportingContent = { Text(stringResource(R.string.chat_forward_subtitle), maxLines = 1) },
                    leadingContent = { Icon(Icons.Filled.Forward, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        forwardSource = message
                        showForwardDialog = true
                        selectedMessageForOptions = null
                        activeReactionMessageId = null
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                if (message.canBeEditedBy(currentUserId)) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.msg_edit)) },
                        supportingContent = { Text(stringResource(R.string.msg_edited).take(40), maxLines = 1) },
                        leadingContent = { Icon(Icons.Filled.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                        modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                            editingMessage = message
                            selectedMessageForOptions = null
                            activeReactionMessageId = null
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                }
                if (message.senderId == currentUserId) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
                    ListItem(
                        headlineContent = {
                            Text(
                                stringResource(R.string.msg_delete),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold)
                            )
                        },
                        supportingContent = { Text(stringResource(R.string.msg_delete_confirm_body)) },
                        leadingContent = { Icon(Icons.Filled.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                        modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                            pendingDelete = message
                            selectedMessageForOptions = null
                            activeReactionMessageId = null
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                    )
                }
                Spacer(Modifier.height(VividSpace.m))
            }
        }
    }

    pendingDelete?.let { message ->
        VividAlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.msg_delete_confirm_title), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.msg_delete_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.deleteMessage(chatId, message)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.msg_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringResource(R.string.action_cancel)) }
            },
            tone = VividDialogTone.Destructive
        )
    }

    editingMessage?.let { msg ->
        var draft by remember(msg.id) { mutableStateOf(msg.text) }
        VividAlertDialog(
            onDismissRequest = { editingMessage = null },
            title = { Text(stringResource(R.string.msg_edit_title), fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 5,
                    shape = VividExpressiveShapes.FieldResting
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = draft.trim()
                        if (trimmed.isNotBlank() && trimmed != msg.text) {
                            viewModel.editMessage(chatId, msg.id, trimmed)
                        }
                        editingMessage = null
                    },
                    enabled = draft.trim().isNotBlank()
                ) { Text(stringResource(R.string.msg_edit_save)) }
            },
            dismissButton = {
                TextButton(onClick = { editingMessage = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        )
    }

    // ── Adjuntos en bottom sheet (composer) ──
    if (showAttachMenu) {
        ModalBottomSheet(
            onDismissRequest = { showAttachMenu = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = VividSpace.l)
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.spacedBy(VividSpace.xxs)
            ) {
                Text(
                    "Adjuntar",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(bottom = VividSpace.xxs)
                )
                ListItem(
                    headlineContent = { Text("Enviar foto") },
                    supportingContent = { Text("Desde tu galería") },
                    leadingContent = { Icon(Icons.Filled.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        showAttachMenu = false
                        imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text("Foto de un solo uso") },
                    supportingContent = { Text("Se borra tras verse una vez") },
                    leadingContent = { Icon(Icons.Filled.VisibilityOff, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        showAttachMenu = false
                        viewOnceImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text("Encuesta") },
                    supportingContent = { Text("Pregunta con dos opciones para votar") },
                    leadingContent = { Icon(Icons.Filled.Poll, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        showAttachMenu = false
                        pollQuestionInput = ""
                        pollOptionAInput = ""
                        pollOptionBInput = ""
                        pollOptionCInput = ""
                        pollOptionDInput = ""
                        showPollDialog = true
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text("Stickers") },
                    supportingContent = { Text("Envía un emoji gigante") },
                    leadingContent = { Icon(Icons.Filled.EmojiEmotions, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        showAttachMenu = false
                        showStickerSheet = true
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text("Ver perfil") },
                    supportingContent = { Text("@$otherUserName") },
                    leadingContent = { Icon(Icons.Filled.Person, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        showAttachMenu = false
                        if (receiverId.isNotBlank()) onOpenProfile(receiverId)
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
                ListItem(
                    headlineContent = { Text("Copiar chat ID") },
                    supportingContent = { Text("Para soporte o depuración") },
                    leadingContent = { Icon(Icons.Filled.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    modifier = Modifier.clip(VividExpressiveShapes.SmallCard).clickable {
                        clipboardManager.setText(AnnotatedString(chatId))
                        showAttachMenu = false
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent)
                )
            }
        }
    }

    if (showRenameGroup) {
        AlertDialog(
            onDismissRequest = { showRenameGroup = false },
            title = { Text(stringResource(R.string.chat_group_rename)) },
            text = {
                OutlinedTextField(
                    value = renameGroupInput,
                    onValueChange = { renameGroupInput = it.take(60) },
                    label = { Text(stringResource(R.string.chat_group_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    enabled = renameGroupInput.isNotBlank(),
                    onClick = {
                        viewModel.renameGroup(chatId, renameGroupInput.trim())
                        showRenameGroup = false
                    }
                ) { Text(stringResource(R.string.action_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showRenameGroup = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showMembersDialog) {
        val isCreator = groupCreatedBy.isNotBlank() && groupCreatedBy == currentUserId
        val isManager = isCreator || currentUserId in groupAdmins
        AlertDialog(
            onDismissRequest = { showMembersDialog = false },
            title = { Text(stringResource(R.string.chat_group_members) + " (${groupParticipants.size})") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    groupParticipants.forEach { memberId ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = VividSpace.xxs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            UserAvatar(
                                imageUrl = groupParticipantAvatars[memberId].orEmpty(),
                                name = groupParticipantNames[memberId].orEmpty().ifBlank { "Usuario" },
                                userId = memberId,
                                size = 40.dp
                            )
                            Spacer(Modifier.width(VividSpace.xs))
                            Column(Modifier.weight(1f)) {
                                val label = buildString {
                                    append(groupParticipantNames[memberId].orEmpty().ifBlank { "Usuario" })
                                    if (memberId == currentUserId) append(" (" + stringResource(R.string.chat_group_you) + ")")
                                    if (memberId == groupCreatedBy) append(" · " + stringResource(R.string.chat_group_creator))
                                }
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                            }
                            if (isCreator && memberId != currentUserId) {
                                IconButton(
                                    onClick = {
                                        viewModel.setGroupAdmin(
                                            chatId, memberId, memberId !in groupAdmins
                                        )
                                    }
                                ) {
                                    Icon(
                                        Icons.Filled.AdminPanelSettings,
                                        contentDescription = if (memberId in groupAdmins) "Quitar admin" else "Hacer admin",
                                        tint = if (memberId in groupAdmins) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            if (isManager && memberId != currentUserId) {
                                IconButton(onClick = { viewModel.removeGroupMember(chatId, memberId) }) {
                                    Icon(
                                        Icons.Default.PersonRemove,
                                        contentDescription = stringResource(R.string.chat_group_remove_member),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                    if (isManager) {
                        Spacer(Modifier.height(VividSpace.xs))
                        FilledTonalButton(
                            onClick = {
                                showMembersDialog = false
                                addMemberSelected = null
                                showAddMemberDialog = true
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null)
                            Spacer(Modifier.width(VividSpace.xxs))
                            Text(stringResource(R.string.chat_group_add_member))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showMembersDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showAddMemberDialog) {
        AlertDialog(
            onDismissRequest = { showAddMemberDialog = false },
            title = { Text(stringResource(R.string.chat_group_add_member)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (addMemberCandidates.isEmpty()) {
                        Text(
                            "No sigues a nadie que no esté ya en el grupo.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    addMemberCandidates.forEach { (memberId, username, displayName) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(VividExpressiveShapes.SmallCard)
                                .clickable { addMemberSelected = memberId }
                                .padding(vertical = VividSpace.xxs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = addMemberSelected == memberId,
                                onClick = { addMemberSelected = memberId }
                            )
                            Column {
                                Text(displayName.ifBlank { username }, style = MaterialTheme.typography.bodyLarge)
                                Text("@$username", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = addMemberSelected != null,
                    onClick = {
                        addMemberSelected?.let { viewModel.addGroupMember(chatId, it) }
                        showAddMemberDialog = false
                    }
                ) { Text("Añadir") }
            },
            dismissButton = {
                TextButton(onClick = { showAddMemberDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showLeaveGroupDialog) {
        VividAlertDialog(
            onDismissRequest = { showLeaveGroupDialog = false },
            title = { Text(stringResource(R.string.chat_group_leave), fontWeight = FontWeight.Bold) },
            text = { Text(stringResource(R.string.chat_group_leave_body)) },
            confirmButton = {
                Button(
                    onClick = {
                        showLeaveGroupDialog = false
                        viewModel.leaveGroup(chatId) { onBack() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text(stringResource(R.string.chat_group_leave)) }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveGroupDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            tone = VividDialogTone.Destructive
        )
    }

    if (showForwardDialog) {
        AlertDialog(
            onDismissRequest = { showForwardDialog = false },
            title = { Text(stringResource(R.string.chat_forward_to)) },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    if (forwardCandidates.isEmpty()) {
                        Text(
                            stringResource(R.string.chat_no_other_chats),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    forwardCandidates.forEach { (targetChatId, targetName) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(VividExpressiveShapes.SmallCard)
                                .clickable {
                                    forwardSource?.let { src ->
                                        viewModel.forwardMessage(targetChatId, src)
                                    }
                                    showForwardDialog = false
                                    android.widget.Toast.makeText(
                                        context, msgForwarded, android.widget.Toast.LENGTH_SHORT
                                    ).show()
                                }
                                .padding(vertical = VividSpace.xs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (targetChatId.startsWith("group_")) Icons.Filled.Group else Icons.Filled.Person,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(VividSpace.xs))
                            Text(targetName, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showForwardDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showSearchDialog) {
        val searchLocale = androidx.compose.ui.platform.LocalLocale.current.platformLocale
        val query = searchQueryInput.trim()
        val results = if (query.isEmpty()) {
            emptyList()
        } else {
            messages.filter { msg ->
                val haystack = msg.text + " " + msg.pollQuestion + " " + replyPreviewOf(msg)
                haystack.contains(query, ignoreCase = true)
            }.reversed().take(20)
        }
        AlertDialog(
            onDismissRequest = { showSearchDialog = false },
            title = { Text(stringResource(R.string.chat_search_in)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    OutlinedTextField(
                        value = searchQueryInput,
                        onValueChange = { searchQueryInput = it },
                        label = { Text(stringResource(R.string.chat_search_hint)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(VividSpace.xs))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 340.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        if (query.isNotEmpty() && results.isEmpty()) {
                            Text(
                                stringResource(R.string.chat_no_results, query),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        results.forEach { result ->
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(VividExpressiveShapes.SmallCard)
                                    .clickable {
                                        val reversedIndex = messages.reversed()
                                            .indexOfFirst { it.id == result.id }
                                        if (reversedIndex >= 0) {
                                            scope.launch {
                                                listState.animateScrollToItem(
                                                    reversedIndex + if (isOtherTyping) 1 else 0
                                                )
                                            }
                                        }
                                        showSearchDialog = false
                                    }
                                    .padding(vertical = VividSpace.xxs)
                            ) {
                                val who = if (result.senderId == currentUserId) "Tú"
                                else result.senderName.ifBlank { otherUserName }
                                Text(
                                    "$who · ${SimpleDateFormat("HH:mm", searchLocale).format(Date(result.timestamp))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    replyPreviewOf(result),
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSearchDialog = false }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }

    if (showTtlDialog) {
        AlertDialog(
            onDismissRequest = { showTtlDialog = false },
            title = { Text("Mensajes temporales") },
            text = {
                Column {
                    Text(
                        "Los mensajes nuevos se borrarán al caducar. Los ya enviados no cambian.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(VividSpace.s))
                    listOf(
                        0L to "Desactivados",
                        86_400L to "24 horas",
                        604_800L to "7 días"
                    ).forEach { (seconds, label) ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(VividExpressiveShapes.SmallCard)
                                .clickable {
                                    viewModel.setChatTtl(chatId, seconds)
                                    showTtlDialog = false
                                }
                                .padding(vertical = VividSpace.xxs),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = messageTtlSec == seconds,
                                onClick = {
                                    viewModel.setChatTtl(chatId, seconds)
                                    showTtlDialog = false
                                }
                            )
                            Text(label, style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showTtlDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showPollDialog) {
        AlertDialog(
            onDismissRequest = { showPollDialog = false },
            title = { Text("Nueva encuesta") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(VividSpace.xs)) {
                    OutlinedTextField(
                        value = pollQuestionInput,
                        onValueChange = { pollQuestionInput = it.take(200) },
                        label = { Text("Pregunta") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOptionAInput,
                        onValueChange = { pollOptionAInput = it.take(80) },
                        label = { Text("Opción A") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOptionBInput,
                        onValueChange = { pollOptionBInput = it.take(80) },
                        label = { Text("Opción B") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOptionCInput,
                        onValueChange = { pollOptionCInput = it.take(80) },
                        label = { Text("Opción C (opcional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = pollOptionDInput,
                        onValueChange = { pollOptionDInput = it.take(80) },
                        label = { Text("Opción D (opcional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = pollQuestionInput.isNotBlank() && pollOptionAInput.isNotBlank() && pollOptionBInput.isNotBlank(),
                    onClick = {
                        viewModel.sendPollMessage(
                            chatId, receiverId,
                            pollQuestionInput.trim(), pollOptionAInput.trim(), pollOptionBInput.trim(),
                            optionC = pollOptionCInput.trim(),
                            optionD = pollOptionDInput.trim(),
                            replyTo = replyTarget
                        )
                        replyTarget = null
                        showPollDialog = false
                    }
                ) { Text("Enviar encuesta") }
            },
            dismissButton = {
                TextButton(onClick = { showPollDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (showStickerSheet) {
        ModalBottomSheet(
            onDismissRequest = { showStickerSheet = false },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = VividSpace.m)
                    .padding(bottom = VividSpace.l)
                    .navigationBarsPadding()
            ) {
                Text(
                    "Stickers",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    modifier = Modifier.padding(bottom = VividSpace.s)
                )
                FilledTonalButton(
                    onClick = {
                        stickerImagePicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier.fillMaxWidth().padding(bottom = VividSpace.s),
                    shape = VividExpressiveShapes.SecondaryButton
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(VividSpace.xxs))
                    Text("Crear sticker desde imagen")
                }
                val stickerCategories = linkedMapOf(
                    "Mis stickers" to emptyList<String>(),
                    "Recientes" to recentStickers.ifEmpty {
                        listOf("😂", "🥰", "🔥", "❤️", "👍", "🎉")
                    },
                    "Caras" to listOf(
                        "😂", "🥰", "😍", "🤣", "😊", "😎", "🤔", "😴", "🥺",
                        "😭", "😡", "👀", "😘", "🤩", "😇", "🫠", "🥳", "😅"
                    ),
                    "Gestos" to listOf(
                        "👍", "👏", "🙏", "💪", "🫶", "✌️", "🤙", "👌", "🖐️",
                        "👋", "🤝", "💕", "❤️", "🔥", "💯", "✅", "👎", "🙌"
                    ),
                    "Objetos" to listOf(
                        "🍿", "☕", "⚽", "🎮", "🎵", "📸", "🚀", "💸", "🎂",
                        "🏆", "💡", "🎁", "📱", "🎧", "🚗", "✈️", "🏠", "🌹"
                    ),
                    "Fiesta" to listOf(
                        "🎉", "🎊", "🥳", "🎈", "🎆", "✨", "🌟", "💖", "💕",
                        "❤️", "🔥", "💯", "🎂", "🍾", "🎁", "🎀", "⭐", "💥"
                    )
                )
                // Categorías como chips M3 Expressive de selección única.
                androidx.compose.foundation.layout.FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VividSpace.xxs),
                    modifier = Modifier.padding(bottom = VividSpace.s)
                ) {
                    stickerCategories.keys.forEach { category ->
                        FilterChip(
                            selected = stickerCategory == category,
                            onClick = { stickerCategory = category },
                            label = { Text(category) }
                        )
                    }
                }
                val stickers = stickerCategories[stickerCategory].orEmpty()
                if (stickerCategory == "Mis stickers") {
                    if (customStickers.isEmpty()) {
                        Text(
                            "Todavía no tienes stickers personalizados. Crea el primero con el botón de arriba.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(4),
                            modifier = Modifier.fillMaxWidth().height(300.dp),
                            horizontalArrangement = Arrangement.spacedBy(VividSpace.xxs),
                            verticalArrangement = Arrangement.spacedBy(VividSpace.xxs)
                        ) {
                            items(customStickers, key = { it.name }) { file ->
                                Box(
                                    modifier = Modifier
                                        .clip(VividExpressiveShapes.SmallCard)
                                        .clickable {
                                            viewModel.sendCustomSticker(chatId, receiverId, file)
                                            showStickerSheet = false
                                        }
                                ) {
                                    AsyncImage(
                                        model = file,
                                        contentDescription = "Mi sticker",
                                        modifier = Modifier.fillMaxWidth().aspectRatio(1f).padding(VividSpace.xxs)
                                    )
                                    IconButton(
                                        onClick = {
                                            com.vivid.app.util.CustomStickerStore.delete(context, file)
                                            customStickers = com.vivid.app.util.CustomStickerStore.list(context)
                                        },
                                        modifier = Modifier.align(Alignment.TopEnd).size(28.dp)
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Borrar sticker", modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                } else if (stickers.isEmpty()) {
                    Text(
                        "Aún no has enviado stickers. Elige uno de otra categoría.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        modifier = Modifier.fillMaxWidth().height(300.dp),
                        horizontalArrangement = Arrangement.spacedBy(VividSpace.xxs),
                        verticalArrangement = Arrangement.spacedBy(VividSpace.xxs)
                    ) {
                        items(stickers, key = { it }) { emoji ->
                            Box(
                                modifier = Modifier
                                    .clip(VividExpressiveShapes.SmallCard)
                                    .clickable { sendStickerAndRemember(emoji) }
                                    .padding(VividSpace.xxs),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(emoji, fontSize = 32.sp)
                            }
                        }
                    }
                }
            }
        }
    }

    stickerEditorSource?.let { bmp ->
        StickerEditorDialog(
            source = bmp,
            onDismiss = { stickerEditorSource = null },
            onSave = { rendered ->
                com.vivid.app.util.CustomStickerStore.save(context, rendered)
                customStickers = com.vivid.app.util.CustomStickerStore.list(context)
                stickerCategory = "Mis stickers"
                stickerEditorSource = null
                android.widget.Toast.makeText(
                    context,
                    "Sticker guardado en Mis stickers",
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        )
    }

    viewerReelId?.let { id ->
        ChatReelViewer(reelId = id, onClose = { viewerReelId = null }, collection = viewerCollection)
    }

    viewerImageUrl?.let { url ->
        Dialog(onDismissRequest = { closeImageViewer() }, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
            Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.96f)).clickable { closeImageViewer() }, contentAlignment = Alignment.Center) {
                var scale by remember { mutableStateOf(1f) }
                var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
                Box(modifier = Modifier.fillMaxSize().pointerInput(Unit) { detectTransformGestures { _, pan, zoom, _ -> scale = (scale * zoom).coerceIn(1f, 4f); offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan } }, contentAlignment = Alignment.Center) {
                    AsyncImage(model = url, contentDescription = "Imagen del chat", modifier = Modifier.fillMaxWidth().padding(VividSpace.m).graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y), contentScale = ContentScale.Fit)
                }
                // safeDrawing: overlay inmersivo (el Scaffold no aplica
                // insets en chat), se cubre notch/cutout incluso borderless.
                Surface(modifier = Modifier.align(Alignment.TopCenter).safeDrawingPadding().padding(horizontal = VividSpace.l, vertical = VividSpace.s), shape = VividExpressiveShapes.SearchBar, color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 6.dp) {
                    Row(modifier = Modifier.padding(horizontal = VividSpace.m, vertical = VividSpace.xs), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VividSpace.m)) {
                        Text(text = "Visor de Imagen", style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { closeImageViewer() }, modifier = Modifier.size(48.dp)) { Icon(Icons.Filled.Close, contentDescription = "Cerrar", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(20.dp)) }
                    }
                }
            }
        }
    }
}



private fun loadRecentStickers(context: android.content.Context): List<String> {
    val raw = context.getSharedPreferences("chat_stickers", android.content.Context.MODE_PRIVATE)
        .getString("recent", "").orEmpty()
    return raw.split(",").map { it.trim() }.filter { it.isNotBlank() }.take(18)
}

private fun saveRecentStickers(context: android.content.Context, stickers: List<String>) {
    context.getSharedPreferences("chat_stickers", android.content.Context.MODE_PRIVATE)
        .edit().putString("recent", stickers.joinToString(",")).apply()
}


/** Decodifica una imagen estática (rechaza GIF) reducida a máx. 1024px para el editor. */
private fun decodeStaticImageDownscaled(context: android.content.Context, uri: Uri): Bitmap? {
    return runCatching {
        if (context.contentResolver.getType(uri) == "image/gif") return null
        context.contentResolver.openInputStream(uri)?.use { input ->
            val header = ByteArray(6)
            val read = input.read(header)
            if (read >= 4 && header[0] == 'G'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte()) {
                return null
            }
        } ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        var w = bounds.outWidth
        var h = bounds.outHeight
        while (maxOf(w, h) > 1024) {
            sample *= 2
            w /= 2
            h /= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()
}
