package com.bhavishya.messenger.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.ToastType
import com.bhavishya.messenger.ui.bugmode.BugModeOverlay
import com.bhavishya.messenger.ui.components.DateSeparatorPill
import com.bhavishya.messenger.ui.components.EmojiGifStickerSheet
import com.bhavishya.messenger.ui.components.MessageBubbleItem
import com.bhavishya.messenger.ui.components.MorseKeyboardPanel
import com.bhavishya.messenger.ui.components.UserAvatarView
import com.bhavishya.messenger.ui.components.WelcomeSystemCard
import com.bhavishya.messenger.ui.components.betterUiGlass
import com.bhavishya.messenger.ui.components.formatDateSeparator
import com.bhavishya.messenger.ui.components.formatFileSize
import com.bhavishya.messenger.ui.editors.FullscreenMediaViewerDialog
import com.bhavishya.messenger.ui.editors.ImageEditorDialog
import com.bhavishya.messenger.ui.editors.MediaGalleryDialog
import com.bhavishya.messenger.ui.editors.VideoEditorDialog
import com.bhavishya.messenger.ui.modals.AddSecurePasswordDialog
import com.bhavishya.messenger.ui.modals.AdminSwitchChannelDialog
import com.bhavishya.messenger.ui.modals.AdminUsersDialog
import com.bhavishya.messenger.ui.modals.BetterUiSettingsDialog
import com.bhavishya.messenger.ui.modals.ChangeUsernameDialog
import com.bhavishya.messenger.ui.modals.ChatBackgroundDialog
import com.bhavishya.messenger.ui.modals.ConfirmClearChatDialog
import com.bhavishya.messenger.ui.modals.DeviceNotificationsDialog
import com.bhavishya.messenger.ui.modals.ExportChatDialog
import com.bhavishya.messenger.ui.modals.FullSettingsDialog
import com.bhavishya.messenger.ui.modals.MessengerMenuBottomSheet
import com.bhavishya.messenger.ui.modals.ProfilePreviewDialog
import com.bhavishya.messenger.ui.modals.ReactionPickerDialog
import com.bhavishya.messenger.ui.modals.ReactionUsersDialog
import com.bhavishya.messenger.ui.modals.SeenByDialog
import com.bhavishya.messenger.ui.modals.SummonUserDialog
import com.bhavishya.messenger.ui.theme.ChatBackgroundSurface
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import com.bhavishya.messenger.ui.theme.LocalMessengerColors
import com.bhavishya.messenger.viewmodel.MessengerUiState
import com.bhavishya.messenger.viewmodel.MessengerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@Composable
fun MessengerScreen(
    viewModel: MessengerViewModel,
    state: MessengerUiState
) {
    val colors = LocalMessengerColors.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val listState = rememberLazyListState()
    val bugState by viewModel.bugModeController.state.collectAsState()

    val isPrivateChannel = StringNormalizer.isPrivateChannelId(state.session.userChannel)

    // UI Modal & Panel States
    var mobileSidebarOpen by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var menuSheetOpen by remember { mutableStateOf(false) }
    var emojiPickerOpen by remember { mutableStateOf(false) }
    var reactionEmojiPickerFor by remember { mutableStateOf<ChatMessage?>(null) }

    var profilePreviewTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var reactionQuickFor by remember { mutableStateOf<ChatMessage?>(null) }
    var seenByFor by remember { mutableStateOf<ChatMessage?>(null) }
    var reactionUsersFor by remember { mutableStateOf<Triple<ChatMessage, String, List<String>>?>(null) }

    var showDeviceNotifs by remember { mutableStateOf(false) }
    var showBetterUiModal by remember { mutableStateOf(false) }
    var showBackgroundModal by remember { mutableStateOf(false) }
    var showClearChatModal by remember { mutableStateOf(false) }
    var showChangeUsernameModal by remember { mutableStateOf(false) }
    var showExportModal by remember { mutableStateOf(false) }
    var showSwitchChannelModal by remember { mutableStateOf(false) }
    var showAdminUsersModal by remember { mutableStateOf(false) }
    var showSettingsModal by remember { mutableStateOf(false) }
    var showAddPasswordModal by remember { mutableStateOf(false) }
    var summonTargetUser by remember { mutableStateOf<String?>(null) }

    var showMediaGallery by remember { mutableStateOf(false) }
    var mediaViewerIndex by remember { mutableStateOf<Int?>(null) }
    var imageEditorTarget by remember { mutableStateOf<Pair<String, Boolean /*isPendingAttachment*/>?>(null) }
    var videoEditorTarget by remember { mutableStateOf<Pair<String, Boolean /*isPendingAttachment*/>?>(null) }

    var activeActionMsgKey by remember { mutableStateOf<String?>(null) }
    var highlightedMsgId by remember { mutableStateOf<String?>(null) }

    // Auto-hide floating message action pill after 3 seconds
    LaunchedEffect(activeActionMsgKey) {
        if (activeActionMsgKey != null) {
            delay(3200L)
            activeActionMsgKey = null
        }
    }

    // Bug mode brief settings peek
    LaunchedEffect(state.peekSettingsRequested) {
        if (state.peekSettingsRequested > 0L) {
            showSettingsModal = true
            delay(900L)
            showSettingsModal = false
        }
    }

    // Activity Result Launchers (Attachments, Profile Photo, Custom Background, Audio/Notification Permissions)
    val attachPickerLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { viewModel.attachFileFromUri(it) }
    }
    val profilePicLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { viewModel.uploadProfilePictureFromUri(it) }
    }
    val customBgLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        uri?.let { viewModel.uploadCustomBackgroundFromUri(it) }
    }
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) viewModel.startVoiceRecording()
        else viewModel.showToast("Microphone permission is required for voice messages.", ToastType.WARNING)
    }
    val notifPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        viewModel.toggleCurrentDeviceNotifications(granted)
    }

    // Auto-scroll to newest message on first load or when near bottom
    val lastMsgKey = state.messages.lastOrNull()?.key
    var initialScrollDone by remember { mutableStateOf(false) }
    LaunchedEffect(state.messages.size, lastMsgKey) {
        if (state.messages.isNotEmpty()) {
            val shouldScroll = !initialScrollDone ||
                (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) >= (listState.layoutInfo.totalItemsCount - 4)
            if (shouldScroll) {
                initialScrollDone = true
                listState.scrollToItem(state.messages.size) // index 0 = welcome card
            }
        }
    }

    val showScrollToBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVis = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: total
            total > 4 && lastVis < total - 3
        }
    }

    val matchingIndices = remember(state.messages, searchQuery) {
        if (searchQuery.isBlank()) emptyList()
        else state.messages.mapIndexedNotNull { idx, m ->
            if (m.text.contains(searchQuery, ignoreCase = true) || m.name.contains(searchQuery, ignoreCase = true)) idx else null
        }
    }
    var searchCursor by remember(searchQuery) { mutableIntStateOf(0) }

    fun jumpToMessageId(targetId: String) {
        val idx = state.messages.indexOfFirst { it.id == targetId || it.key == targetId }
        if (idx >= 0) {
            scope.launch {
                listState.animateScrollToItem(idx + 1)
                highlightedMsgId = targetId
                delay(1800L)
                highlightedMsgId = null
            }
        }
    }

    val onlinePulse by rememberInfiniteTransition(label = "onlineDot").animateFloat(
        initialValue = 0.45f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Reverse),
        label = "pulseAlpha"
    )

    ChatBackgroundSurface(
        chatBackground = state.settings.chatBackground,
        customImageUrl = state.settings.chatBackgroundCustom,
        isDark = colors.isDark,
        modifier = Modifier.offset {
            IntOffset(bugState.jitterX.roundToInt(), bugState.jitterY.roundToInt())
        }
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWideScreen = maxWidth >= 768.dp
            val containerW = with(density) { maxWidth.toPx() }
            val containerH = with(density) { maxHeight.toPx() }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // ---- HEADER ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .betterUiGlass(
                            shape = RoundedCornerShape(0.dp),
                            fallbackColor = colors.headerBg,
                            isInterfaceSurface = true
                        )
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        IconButton(onClick = { viewModel.logout() }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to Login", tint = colors.textPrimary)
                        }
                        UserAvatarView(
                            username = state.session.username,
                            profileImageUrl = state.settings.profileImage,
                            sizeDp = 36,
                            onClick = { profilePreviewTarget = state.session.username to state.settings.profileImage }
                        )
                        Column {
                            val titleText = when {
                                state.session.isAdmin && state.session.userChannel == "admin" -> "Admin Panel"
                                isPrivateChannel -> "Private Channel ${state.session.userChannel.uppercase()}"
                                state.session.userChannel != "general" -> "Channel CH-${state.session.userChannel}"
                                else -> "Messenger"
                            }
                            Text(
                                text = titleText,
                                color = colors.textPrimary,
                                fontFamily = LatoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(colors.success.copy(alpha = onlinePulse))
                                )
                                val channelOnlineCount = state.onlineUsers.count {
                                    (state.session.isAdmin && state.session.userChannel == "admin") || it.channel == state.session.userChannel
                                }.coerceAtLeast(1)
                                Text(
                                    text = "$channelOnlineCount online",
                                    color = colors.textSecondary,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            searchOpen = !searchOpen
                            if (!searchOpen) searchQuery = ""
                        }) {
                            Icon(Icons.Default.Search, contentDescription = "Search", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { menuSheetOpen = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Menu", tint = colors.textPrimary)
                        }
                        IconButton(onClick = { viewModel.toggleTheme() }) {
                            Icon(
                                imageVector = if (colors.isDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                contentDescription = "Toggle theme",
                                tint = if (colors.isDark) Color(0xFFFBBF24) else colors.accent
                            )
                        }
                    }
                }

                HorizontalDivider(color = colors.border.copy(alpha = 0.7f))

                // ---- SLIDE-DOWN SEARCH BAR ----
                AnimatedVisibility(visible = searchOpen) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(colors.secondaryBg)
                            .border(1.dp, colors.border)
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search messages...", fontSize = 13.sp) },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        if (matchingIndices.isNotEmpty()) {
                            Text("${searchCursor + 1}/${matchingIndices.size}", color = colors.textSecondary, fontSize = 12.sp)
                            IconButton(onClick = {
                                val next = if (searchCursor <= 0) matchingIndices.lastIndex else searchCursor - 1
                                searchCursor = next
                                scope.launch { listState.animateScrollToItem(matchingIndices[next] + 1) }
                            }) {
                                Icon(Icons.Default.KeyboardArrowUp, contentDescription = "Previous", tint = colors.textPrimary)
                            }
                            IconButton(onClick = {
                                val next = (searchCursor + 1) % matchingIndices.size
                                searchCursor = next
                                scope.launch { listState.animateScrollToItem(matchingIndices[next] + 1) }
                            }) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Next", tint = colors.textPrimary)
                            }
                        }
                        IconButton(onClick = { searchOpen = false; searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Close search", tint = colors.textSecondary)
                        }
                    }
                }

                // ---- MAIN BODY: SIDEBAR (on Tablet) + TIMELINE ----
                Row(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    if (isWideScreen) {
                        SidebarPanelContent(
                            state = state,
                            isPrivateChannel = isPrivateChannel,
                            onSelectUserAvatar = { name, img -> profilePreviewTarget = name to img },
                            onSummonUser = { summonTargetUser = it },
                            onKickUser = { viewModel.kickAndPurgeUser(it) },
                            onDeleteUserMessages = { viewModel.deleteRecentUserMessages(it) },
                            onSwitchChannel = { viewModel.switchToChannel(it) },
                            onClose = null,
                            modifier = Modifier
                                .width(260.dp)
                                .fillMaxHeight()
                        )
                        Box(modifier = Modifier.width(1.dp).fillMaxHeight().background(colors.border))
                    }

                    // Messages Area + Floating Overlays
                    Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                        LazyColumn(
                            state = listState,
                            contentPadding = PaddingValues(top = 8.dp, bottom = 12.dp),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            item(key = "welcome_card") {
                                WelcomeSystemCard(
                                    text = if (isPrivateChannel) {
                                        "End-to-end encrypted private room (${state.session.userChannel.uppercase()}). Only room password holders can read these messages."
                                    } else {
                                        "Welcome to ${if (state.session.userChannel == "general") "Secret Messenger" else "Channel CH-${state.session.userChannel}"}, ${state.session.username}!"
                                    }
                                )
                            }

                            itemsIndexed(
                                items = state.messages,
                                key = { _, m -> m.key.ifBlank { m.id } }
                            ) { idx, msg ->
                                val prev = state.messages.getOrNull(idx - 1)
                                val next = state.messages.getOrNull(idx + 1)

                                val prevDate = prev?.let { formatDateSeparator(it.timestamp) }
                                val curDate = formatDateSeparator(msg.timestamp)
                                if (idx == 0 || prevDate != curDate) {
                                    DateSeparatorPill(curDate)
                                }

                                val isFirstInGroup = prev == null || prevDate != curDate ||
                                    prev.name != msg.name || (msg.timestamp - prev.timestamp) > 120_000L
                                val isLastInGroup = next == null || formatDateSeparator(next.timestamp) != curDate ||
                                    next.name != msg.name || (next.timestamp - msg.timestamp) > 120_000L

                                val isOwn = !msg.isGhost && (
                                    (msg.userId.isNotBlank() && msg.userId == state.session.userId) ||
                                        StringNormalizer.normalizeName(msg.name) == StringNormalizer.normalizeName(state.session.username)
                                    )
                                val msgReactions = if (isPrivateChannel) {
                                    msg.reactions
                                } else {
                                    state.reactionsByMessageKey[msg.key] ?: msg.reactions
                                }

                                MessageBubbleItem(
                                    message = msg,
                                    isOwn = isOwn,
                                    isFirstInGroup = isFirstInGroup,
                                    isLastInGroup = isLastInGroup,
                                    showChannelBadge = state.session.isAdmin && state.session.userChannel == "admin",
                                    isAdminViewer = state.session.isAdmin,
                                    currentUsername = state.session.username,
                                    currentUserId = state.session.userId,
                                    senderProfileUrl = if (isOwn) state.settings.profileImage else state.userProfileImages[msg.name],
                                    reactionsMap = msgReactions,
                                    ghostReaction = bugState.ghostReactions[msg.key],
                                    searchQuery = searchQuery,
                                    highlighted = highlightedMsgId != null && (msg.id == highlightedMsgId || msg.key == highlightedMsgId),
                                    actionsExpanded = activeActionMsgKey == msg.key,
                                    onTapMessage = {
                                        activeActionMsgKey = if (activeActionMsgKey == msg.key) null else msg.key
                                    },
                                    onLongPressMessage = { reactionQuickFor = msg },
                                    onSwipeReply = { viewModel.startReplyTo(msg); activeActionMsgKey = null },
                                    onJumpToMessageId = { jumpToMessageId(it) },
                                    onOpenMedia = { url, isVideo, _ ->
                                        val gallery = viewModel.getGalleryMediaItems()
                                        val targetIdx = gallery.indexOfFirst { it.url == url }
                                        if (targetIdx >= 0) {
                                            mediaViewerIndex = targetIdx
                                        } else {
                                            if (isVideo) videoEditorTarget = url to false
                                            else imageEditorTarget = url to false
                                        }
                                    },
                                    onDownloadMedia = { url, name -> viewModel.downloadMediaToDevice(url, name) },
                                    onCopyText = { txt -> viewModel.copyTextToClipboard(txt); activeActionMsgKey = null },
                                    onOpenSeenBy = { seenByFor = msg; activeActionMsgKey = null },
                                    onEditMessage = { viewModel.startEditingMessage(msg); activeActionMsgKey = null },
                                    onDeleteMessage = { viewModel.deleteMessage(msg); activeActionMsgKey = null },
                                    onTapReactionChip = { emoji ->
                                        val list = msgReactions[emoji] ?: emptyList()
                                        reactionUsersFor = Triple(msg, emoji, list)
                                    }
                                )
                            }
                        }

                        // Top-right Deferred History Loader Ring (0..100% -> green check)
                        val histPct = state.historyLoadProgress
                        if (histPct != null) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(12.dp)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(colors.secondaryBg.copy(alpha = 0.9f))
                                    .border(1.dp, colors.border, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (histPct >= 100) {
                                    Icon(Icons.Default.Check, contentDescription = "History loaded", tint = colors.success, modifier = Modifier.size(18.dp))
                                } else {
                                    CircularProgressIndicator(
                                        progress = { histPct / 100f },
                                        color = colors.accent,
                                        strokeWidth = 3.dp,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }
                        }

                        // Scroll-to-bottom FAB
                        if (showScrollToBottom) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(end = 14.dp, bottom = 14.dp)
                                    .size(40.dp)
                                    .shadow(6.dp, CircleShape)
                                    .clip(CircleShape)
                                    .background(colors.accent)
                                    .clickable {
                                        scope.launch { listState.animateScrollToItem(state.messages.size) }
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Default.KeyboardArrowDown, contentDescription = "Jump to bottom", tint = Color.White)
                            }
                        }
                    }
                }

                // ---- TYPING INDICATOR ----
                if (state.typingUsers.isNotEmpty()) {
                    val text = if (state.typingUsers.size == 1) {
                        "${state.typingUsers.first()} is typing..."
                    } else {
                        "${state.typingUsers.take(2).joinToString(", ")} are typing..."
                    }
                    Text(
                        text = text,
                        color = colors.typing,
                        fontFamily = LatoFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }

                // ---- MORSE CODE TOOLBAR ----
                AnimatedVisibility(visible = state.morseModeEnabled) {
                    MorseKeyboardPanel(
                        soundEnabled = state.morseSoundEnabled,
                        morseBuffer = state.morseBuffer,
                        currentInputText = state.composerText,
                        onToggleSound = { viewModel.toggleMorseSound() },
                        onDot = { viewModel.morseDot() },
                        onDash = { viewModel.morseDash() },
                        onClearBuffer = { viewModel.morseClearBuffer() },
                        onSpaceOrCommit = { viewModel.morseSpaceOrCommit() },
                        onBackspace = { viewModel.morseBackspace() }
                    )
                }

                // ---- EMOJI / GIF / STICKER PICKER ----
                AnimatedVisibility(visible = emojiPickerOpen || reactionEmojiPickerFor != null) {
                    EmojiGifStickerSheet(
                        recentReactions = viewModel.prefs.getRecentReactions(),
                        network = viewModel.network,
                        onSelectEmoji = { emoji ->
                            val targetMsg = reactionEmojiPickerFor
                            if (targetMsg != null) {
                                viewModel.toggleReaction(targetMsg, emoji)
                                reactionEmojiPickerFor = null
                            } else {
                                viewModel.onComposerTextChanged(state.composerText + emoji)
                            }
                        },
                        onSelectGifOrSticker = { url ->
                            viewModel.sendGiphyMedia(url)
                            emojiPickerOpen = false
                            reactionEmojiPickerFor = null
                        },
                        onClose = {
                            emojiPickerOpen = false
                            reactionEmojiPickerFor = null
                        }
                    )
                }

                // ---- COMPOSER PREVIEW BANNERS ----
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .betterUiGlass(
                            shape = RoundedCornerShape(0.dp),
                            fallbackColor = colors.secondaryBg,
                            isInterfaceSurface = true
                        )
                ) {
                    HorizontalDivider(color = colors.border)

                    if (state.uploadProgress != null) {
                        LinearProgressIndicator(
                            progress = { state.uploadProgress },
                            color = colors.accent,
                            modifier = Modifier.fillMaxWidth().height(4.dp)
                        )
                    }

                    // Reply / Edit Banner
                    val replyingTo = state.replyingTo
                    val editingMsg = state.editingMessage
                    if (replyingTo != null || editingMsg != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.messageBg)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (editingMsg != null) "Editing message" else "Replying to ${replyingTo!!.sender}",
                                    color = colors.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = editingMsg?.text ?: replyingTo!!.text,
                                    color = colors.textSecondary,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(
                                onClick = { if (editingMsg != null) viewModel.cancelEditing() else viewModel.cancelReply() },
                                modifier = Modifier.size(28.dp)
                            ) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // Live URL Link Preview Draft Card
                    val lpDraft = state.composerLinkPreview
                    if (lpDraft != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.messageBg)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(lpDraft.siteName.ifBlank { lpDraft.url }, color = colors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                Text(lpDraft.title, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            IconButton(onClick = { viewModel.dismissComposerLinkPreview() }, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove link preview", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // Pending Attachment Preview Box (124dp with × and ✎ Edit)
                    val pending = state.pendingAttachment
                    if (pending != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.messageBg)
                                    .border(1.dp, colors.border, RoundedCornerShape(12.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (pending.isImage || pending.isVideo) {
                                    AsyncImage(
                                        model = File(pending.localPath),
                                        contentDescription = pending.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Default.Description, contentDescription = null, tint = colors.accent, modifier = Modifier.size(34.dp))
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.7f))
                                        .clickable { viewModel.clearPendingAttachment() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(13.dp))
                                }
                                if (pending.isImage || pending.isVideo) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(4.dp)
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(colors.accent)
                                            .clickable {
                                                if (pending.isImage) imageEditorTarget = pending.localPath to true
                                                else videoEditorTarget = pending.localPath to true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = "Edit attachment", tint = Color.White, modifier = Modifier.size(13.dp))
                                    }
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(pending.fileName, color = colors.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatFileSize(pending.sizeBytes), color = colors.textSecondary, fontSize = 11.sp)
                            }
                        }
                    }

                    // ---- COMPOSER BAR (Voice Recorder OR Standard Input) ----
                    if (state.isRecordingVoice) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(modifier = Modifier.size(10.dp).clip(CircleShape).background(colors.danger))
                                val mins = state.recordingSeconds / 60
                                val secs = (state.recordingSeconds % 60).toString().padStart(2, '0')
                                Text("Recording $mins:$secs", color = colors.danger, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IconButton(onClick = { viewModel.cancelVoiceRecording() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Cancel recording", tint = colors.textSecondary)
                                }
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(colors.accent)
                                        .clickable { viewModel.stopAndSendVoiceRecording() },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send voice message", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 8.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            IconButton(
                                onClick = { viewModel.toggleMorseMode() },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Dialpad,
                                    contentDescription = "Morse keyboard",
                                    tint = if (state.morseModeEnabled) colors.accent else colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(22.dp))
                                    .background(colors.inputBg)
                                    .border(1.dp, colors.border, RoundedCornerShape(22.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                if (state.composerText.isEmpty()) {
                                    Text(
                                        text = bugState.currentInputGhostHint ?: "Type a secret message...",
                                        color = if (bugState.currentInputGhostHint != null) Color(0xFFFF4D8D) else colors.textSecondary,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = state.composerText,
                                    onValueChange = { viewModel.onComposerTextChanged(it) },
                                    maxLines = 4,
                                    readOnly = state.morseModeEnabled,
                                    textStyle = TextStyle(
                                        color = colors.textPrimary,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 14.5.sp
                                    ),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (!state.morseModeEnabled) {
                                IconButton(
                                    onClick = {
                                        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                                            PackageManager.PERMISSION_GRANTED
                                        if (granted) viewModel.startVoiceRecording()
                                        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.Mic, contentDescription = "Voice message", tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                                }
                                IconButton(
                                    onClick = { emojiPickerOpen = !emojiPickerOpen },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(
                                        Icons.Default.EmojiEmotions,
                                        contentDescription = "Emoji & GIFs",
                                        tint = if (emojiPickerOpen) colors.accent else colors.textSecondary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                IconButton(
                                    onClick = { attachPickerLauncher.launch("*/*") },
                                    modifier = Modifier.size(34.dp)
                                ) {
                                    Icon(Icons.Default.AttachFile, contentDescription = "Attach file", tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                                }
                            }

                            val canSend = state.composerText.isNotBlank() || state.pendingAttachment != null
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(if (canSend) colors.accent else colors.accent.copy(alpha = 0.4f))
                                    .clickable(enabled = canSend) {
                                        viewModel.sendCurrentComposer(onRequestClearChatModal = { showClearChatModal = true })
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            // ---- MOBILE DRAGGABLE FLOATING USERS BUTTON ----
            if (!isWideScreen && !mobileSidebarOpen) {
                var fabX by remember(containerW) { mutableFloatStateOf((containerW - 180f).coerceAtLeast(24f)) }
                var fabY by remember { mutableFloatStateOf(230f) }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(fabX.roundToInt(), fabY.roundToInt()) }
                        .size(48.dp)
                        .shadow(10.dp, CircleShape)
                        .clip(CircleShape)
                        .background(colors.accent)
                        .border(1.5.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                        .pointerInput(containerW, containerH) {
                            detectDragGestures { change, dragAmount ->
                                change.consume()
                                fabX = (fabX + dragAmount.x).coerceIn(12f, (containerW - 140f).coerceAtLeast(24f))
                                fabY = (fabY + dragAmount.y).coerceIn(140f, (containerH - 260f).coerceAtLeast(160f))
                            }
                        }
                        .clickable { mobileSidebarOpen = true },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Group, contentDescription = "Online Users & Channels", tint = Color.White, modifier = Modifier.size(22.dp))
                }
            }

            // ---- MOBILE SIDEBAR DRAWER OVERLAY ----
            AnimatedVisibility(visible = !isWideScreen && mobileSidebarOpen) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.55f))
                        .clickable { mobileSidebarOpen = false }
                ) {
                    SidebarPanelContent(
                        state = state,
                        isPrivateChannel = isPrivateChannel,
                        onSelectUserAvatar = { name, img -> profilePreviewTarget = name to img },
                        onSummonUser = { summonTargetUser = it },
                        onKickUser = { viewModel.kickAndPurgeUser(it) },
                        onDeleteUserMessages = { viewModel.deleteRecentUserMessages(it) },
                        onSwitchChannel = { viewModel.switchToChannel(it); mobileSidebarOpen = false },
                        onClose = { mobileSidebarOpen = false },
                        modifier = Modifier
                            .width(300.dp)
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .clickable(enabled = false) {}
                    )
                }
            }

            // ---- BUG MODE CHAOS OVERLAY ----
            BugModeOverlay(
                state = bugState,
                onAdvanceIntro = { viewModel.bugModeController.advanceIntroPopup() },
                onDismissIntro = { viewModel.bugModeController.dismissIntroPopup() },
                onAnswerAiQuestion = { q, a -> viewModel.answerToroshiaQuestion(q, a) },
                onDismissAiQuestion = { viewModel.bugModeController.dismissAiQuestion() }
            )
        }
    }

    // ---- MODALS & DIALOGS ----
    if (menuSheetOpen) {
        MessengerMenuBottomSheet(
            isAdmin = state.session.isAdmin,
            settings = state.settings,
            currentDeviceNotificationsEnabled = state.currentDeviceNotificationsEnabled,
            onDismiss = { menuSheetOpen = false },
            onConfigureNotifications = { showDeviceNotifs = true },
            onToggleCurrentDeviceNotifications = { enable ->
                if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.toggleCurrentDeviceNotifications(enable)
                }
            },
            onToggleBetterUi = { viewModel.toggleBetterUi(it) },
            onOpenBetterUiSettings = { showBetterUiModal = true },
            onUploadProfilePicture = { profilePicLauncher.launch("image/*") },
            onOpenChatBackground = { showBackgroundModal = true },
            onOpenMediaGallery = { showMediaGallery = true },
            onOpenClearChat = { showClearChatModal = true },
            onClearSiteCache = { viewModel.clearAppCache() },
            onOpenChangeUsername = { showChangeUsernameModal = true },
            onSwitchToAdminPanel = { viewModel.switchToChannel("admin") },
            onOpenExportChat = { showExportModal = true },
            onOpenSwitchChannel = { showSwitchChannelModal = true },
            onOpenAdminUsers = {
                viewModel.fetchRegisteredUsersForAdmin()
                showAdminUsersModal = true
            },
            onOpenSettings = { showSettingsModal = true },
            onLogout = { viewModel.logout() }
        )
    }

    profilePreviewTarget?.let { (name, img) ->
        ProfilePreviewDialog(
            username = name,
            profileImageUrl = img,
            onDownloadPhoto = { url -> viewModel.downloadMediaToDevice(url, "avatar_${name}.jpg") },
            onDismiss = { profilePreviewTarget = null }
        )
    }

    reactionQuickFor?.let { targetMsg ->
        ReactionPickerDialog(
            recentReactions = viewModel.prefs.getRecentReactions(),
            onPickEmoji = { emoji -> viewModel.toggleReaction(targetMsg, emoji); reactionQuickFor = null },
            onOpenFullEmojiPicker = { reactionEmojiPickerFor = targetMsg },
            onDismiss = { reactionQuickFor = null }
        )
    }

    seenByFor?.let { msg -> SeenByDialog(msg) { seenByFor = null } }

    reactionUsersFor?.let { (msg, emoji, users) ->
        ReactionUsersDialog(
            emoji = emoji,
            users = users,
            currentUsername = state.session.username,
            onRemoveSelfReaction = { viewModel.toggleReaction(msg, emoji) },
            onDismiss = { reactionUsersFor = null }
        )
    }

    if (showDeviceNotifs) {
        DeviceNotificationsDialog(
            devices = state.devices,
            currentDeviceId = viewModel.prefs.getOrCreateDeviceId(),
            onToggleDevice = { k, en -> viewModel.toggleRemoteDeviceNotification(k, en) },
            onDismiss = { showDeviceNotifs = false }
        )
    }

    if (showBetterUiModal) {
        BetterUiSettingsDialog(
            initialConfig = state.settings.betterUi,
            otherPresets = state.otherBetterUiPresets,
            onConfigChange = { viewModel.updateBetterUiConfig(it) },
            onFetchOtherPresets = { viewModel.fetchOtherUsersBetterUiPresets() },
            onRestoreDefaults = { viewModel.restoreBetterUiDefaults() },
            onDismiss = { showBetterUiModal = false }
        )
    }

    if (showBackgroundModal) {
        ChatBackgroundDialog(
            selectedBackground = state.settings.chatBackground,
            customBackgroundUrl = state.settings.chatBackgroundCustom,
            onSelectPreset = { viewModel.selectChatBackgroundPreset(it) },
            onPickCustomImage = { customBgLauncher.launch("image/*") },
            onDismiss = { showBackgroundModal = false }
        )
    }

    if (showClearChatModal) {
        ConfirmClearChatDialog(
            channelName = state.session.userChannel,
            onConfirm = { viewModel.clearCurrentChat() },
            onDismiss = { showClearChatModal = false }
        )
    }

    if (showChangeUsernameModal) {
        ChangeUsernameDialog(
            currentUsername = state.session.username,
            onSave = { viewModel.changeUsername(it) },
            onDismiss = { showChangeUsernameModal = false }
        )
    }

    if (showExportModal) {
        ExportChatDialog(
            onExportLast100 = { viewModel.exportChat(last100Only = true) },
            onExportAll = { viewModel.exportChat(last100Only = false) },
            onDismiss = { showExportModal = false }
        )
    }

    summonTargetUser?.let { target ->
        SummonUserDialog(
            targetUsername = target,
            onSendSummon = { reason -> viewModel.summonUser(target, reason) },
            onDismiss = { summonTargetUser = null }
        )
    }

    if (showSwitchChannelModal) {
        AdminSwitchChannelDialog(
            currentChannel = state.session.userChannel,
            onSwitchChannel = { viewModel.switchToChannel(it) },
            onDismiss = { showSwitchChannelModal = false }
        )
    }

    if (showAdminUsersModal) {
        AdminUsersDialog(
            users = state.registeredUsers,
            onImpersonateUser = { viewModel.impersonateUserByAdmin(it) },
            onDismiss = { showAdminUsersModal = false }
        )
    }

    if (showAddPasswordModal) {
        AddSecurePasswordDialog(
            onSavePassword = { viewModel.addSecurePassword(it) },
            onDismiss = { showAddPasswordModal = false }
        )
    }

    if (showSettingsModal) {
        FullSettingsDialog(
            username = state.session.username,
            isAdmin = state.session.isAdmin,
            settings = state.settings,
            currentDeviceEnabled = state.currentDeviceNotificationsEnabled,
            crazyOnlineUsers = state.crazyOnlineUsers,
            crazyActiveMap = state.crazyActiveMap,
            onToggleCurrentDeviceNotifications = { viewModel.toggleCurrentDeviceNotifications(it) },
            onOpenDeviceNotifications = { showDeviceNotifs = true },
            onChangeLoadingTheme = { dyn, th -> viewModel.setLoadingScreenTheme(dyn, th) },
            onOpenChangeUsername = { showChangeUsernameModal = true },
            onOpenAddPassword = { showAddPasswordModal = true },
            onOpenChatBackground = { showBackgroundModal = true },
            onAdminCrazyAll = { viewModel.setRemoteCrazyAll(it) },
            onAdminCrazyUser = { k, a -> viewModel.setRemoteCrazyUser(k, a) },
            onDismiss = { showSettingsModal = false }
        )
    }

    if (showMediaGallery) {
        val gallery = remember(state.messages) { viewModel.getGalleryMediaItems() }
        MediaGalleryDialog(
            items = gallery,
            onDismiss = { showMediaGallery = false },
            onSelectIndex = { idx -> showMediaGallery = false; mediaViewerIndex = idx }
        )
    }

    mediaViewerIndex?.let { startIdx ->
        val gallery = remember(state.messages) { viewModel.getGalleryMediaItems() }
        FullscreenMediaViewerDialog(
            items = gallery,
            initialIndex = startIdx,
            onDismiss = { mediaViewerIndex = null },
            onDownload = { it -> viewModel.downloadMediaToDevice(it.url, it.fileName) },
            onEdit = { it ->
                mediaViewerIndex = null
                if (it.isVideo) videoEditorTarget = it.url to false
                else imageEditorTarget = it.url to false
            }
        )
    }

    imageEditorTarget?.let { (src, isPending) ->
        ImageEditorDialog(
            sourcePathOrUrl = src,
            primaryActionLabel = if (isPending) "Apply" else "Send",
            onDismiss = { imageEditorTarget = null },
            onSaveFile = { outFile ->
                imageEditorTarget = null
                if (isPending) viewModel.replacePendingAttachmentFile(outFile, isVideo = false)
                else viewModel.sendEditedMediaFile(outFile, "Edited image", isVideo = false)
            }
        )
    }

    videoEditorTarget?.let { (src, isPending) ->
        VideoEditorDialog(
            sourcePathOrUrl = src,
            primaryActionLabel = if (isPending) "Apply" else "Send",
            onDismiss = { videoEditorTarget = null },
            onExportComplete = { res ->
                videoEditorTarget = null
                if (isPending) viewModel.replacePendingAttachmentFile(res.outputFile, isVideo = true)
                else viewModel.sendEditedVideoResult(res)
            }
        )
    }
}

@Composable
private fun SidebarPanelContent(
    state: MessengerUiState,
    isPrivateChannel: Boolean,
    onSelectUserAvatar: (String, String?) -> Unit,
    onSummonUser: (String) -> Unit,
    onKickUser: (String) -> Unit,
    onDeleteUserMessages: (String) -> Unit,
    onSwitchChannel: (String) -> Unit,
    onClose: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val colors = LocalMessengerColors.current
    var channelCodeInput by remember { mutableStateOf("") }

    val channelOnlineUsers = remember(state.onlineUsers, state.session) {
        state.onlineUsers.filter {
            (state.session.isAdmin && state.session.userChannel == "admin") || it.channel == state.session.userChannel
        }
    }

    Column(
        modifier = modifier
            .background(colors.secondaryBg)
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("People & Channels", color = colors.textPrimary, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            if (onClose != null) {
                IconButton(onClick = onClose, modifier = Modifier.size(30.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close sidebar", tint = colors.textSecondary)
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                Text("ONLINE USERS", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }

            // Current User First
            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.accent.copy(alpha = 0.16f))
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    UserAvatarView(state.session.username, state.settings.profileImage, 30) {
                        onSelectUserAvatar(state.session.username, state.settings.profileImage)
                    }
                    Text(
                        text = "${state.session.username} (you)",
                        color = colors.textPrimary,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )
                    if (state.session.isAdmin) {
                        Text(
                            text = "Admin",
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(colors.accent)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }

            itemsIndexed(channelOnlineUsers.filter { it.username != state.session.username }) { _, user ->
                val avatar = state.userProfileImages[user.username]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.messageBg)
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    UserAvatarView(user.username, avatar, 30) { onSelectUserAvatar(user.username, avatar) }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(user.username, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        if (user.isAdmin) Text("Admin", color = colors.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                    if (state.session.isAdmin) {
                        IconButton(onClick = { onKickUser(user.username) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.Close, contentDescription = "Kick user", tint = colors.danger, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            // Channels (Admin Only)
            if (state.session.isAdmin) {
                item {
                    HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 4.dp))
                    Text("CHANNELS (ADMIN)", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                item {
                    val discovered = (listOf("general", "admin") + state.allRawOnlineUsers.map { it.channel }).distinct()
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        discovered.forEach { ch ->
                            val cnt = state.allRawOnlineUsers.count { it.channel == ch }
                            val selected = ch == state.session.userChannel
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (selected) colors.accent.copy(alpha = 0.25f) else colors.messageBg)
                                    .clickable { onSwitchChannel(ch) }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = when (ch) {
                                        "general" -> "General Chat"
                                        "admin" -> "Admin Panel"
                                        else -> "Channel $ch"
                                    },
                                    color = colors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text("$cnt online", color = colors.textSecondary, fontSize = 11.sp)
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedTextField(
                                value = channelCodeInput,
                                onValueChange = { channelCodeInput = it },
                                placeholder = { Text("100 or p-100", fontSize = 12.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            Button(
                                enabled = channelCodeInput.isNotBlank(),
                                onClick = { onSwitchChannel(channelCodeInput); channelCodeInput = "" },
                                colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                            ) { Text("Join", fontSize = 12.sp) }
                        }
                    }
                }
            }

            // Recent Chats
            if (!isPrivateChannel && state.recentChats.isNotEmpty()) {
                item {
                    HorizontalDivider(color = colors.border, modifier = Modifier.padding(vertical = 4.dp))
                    Text("RECENT CHATS", color = colors.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                itemsIndexed(state.recentChats.take(25)) { _, rc ->
                    val rel = if (rc.isOnline) "Online now" else formatRelativeSeen(rc.lastActive)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.messageBg)
                            .padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        UserAvatarView(rc.username, rc.profileImage, 30) {
                            onSelectUserAvatar(rc.username, rc.profileImage)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(rc.username, color = colors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(rel, color = if (rc.isOnline) colors.success else colors.textSecondary, fontSize = 11.sp)
                        }
                        IconButton(onClick = { onSummonUser(rc.username) }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.NotificationsActive, contentDescription = "Summon", tint = colors.accent, modifier = Modifier.size(16.dp))
                        }
                        if (state.session.isAdmin) {
                            IconButton(onClick = { onDeleteUserMessages(rc.username) }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete messages", tint = colors.danger, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatRelativeSeen(ts: Long): String {
    if (ts <= 0L) return "Offline"
    val diffSec = ((System.currentTimeMillis() - ts) / 1000L).coerceAtLeast(0L)
    return when {
        diffSec < 60 -> "Just now"
        diffSec < 3600 -> "${diffSec / 60}m ago"
        diffSec < 86400 -> "${diffSec / 3600}h ago"
        else -> "${diffSec / 86400}d ago"
    }
}
