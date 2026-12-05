package com.bhavishya.messenger.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Campaign
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Mood
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.PreferencesManager
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.RegisteredUserEntry
import com.bhavishya.messenger.data.model.ToastType
import com.bhavishya.messenger.ui.bugmode.BugModeOverlay
import com.bhavishya.messenger.ui.components.BetterUiSurfaceRole
import com.bhavishya.messenger.ui.components.DateSeparatorPill
import com.bhavishya.messenger.ui.components.EmojiGifStickerSheet
import com.bhavishya.messenger.ui.components.MessageBubbleItem
import com.bhavishya.messenger.ui.components.MorseKeyboardPanel
import com.bhavishya.messenger.ui.components.UserAvatarView
import com.bhavishya.messenger.ui.components.WelcomeSystemCard
import com.bhavishya.messenger.ui.components.betterUiGlass
import com.bhavishya.messenger.ui.components.formatDateSeparator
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
import com.bhavishya.messenger.ui.modals.ConfirmActionDialog
import com.bhavishya.messenger.ui.modals.ConfirmClearChatDialog
import com.bhavishya.messenger.ui.modals.DeviceNotificationsDialog
import com.bhavishya.messenger.ui.modals.EditMessageDialog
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
import com.bhavishya.messenger.ui.theme.LocalBetterUi
import com.bhavishya.messenger.ui.theme.LocalMessengerColors
import com.bhavishya.messenger.viewmodel.MessengerUiState
import com.bhavishya.messenger.viewmodel.MessengerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val GrayBackIcon = Color(0xFF888888)
private val NeonGreenDone = Color(0xFF4ADE80)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessengerScreen(
    viewModel: MessengerViewModel,
    state: MessengerUiState,
    onExitToLogin: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val bugState by viewModel.bugModeController.state.collectAsState()
    val colors = LocalMessengerColors.current
    val betterUi = LocalBetterUi.current
    val context = LocalContext.current
    val preferences = remember(context) { PreferencesManager(context) }
    val scope = rememberCoroutineScope()
    val compact = LocalConfiguration.current.screenWidthDp < 480

    val listState = rememberLazyListState()
    var activeActionMsgKey by remember { mutableStateOf<String?>(null) }
    var highlightedMsgId by remember { mutableStateOf<String?>(null) }

    // Panels & Search
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var drawerOpen by remember { mutableStateOf(false) }
    var emojiPickerOpen by remember { mutableStateOf(false) }
    var menuSheetOpen by remember { mutableStateOf(false) }

    // Modal targets
    var profilePreviewTarget by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var reactionQuickFor by remember { mutableStateOf<ChatMessage?>(null) }
    var reactionEmojiPickerFor by remember { mutableStateOf<ChatMessage?>(null) }
    var seenByFor by remember { mutableStateOf<ChatMessage?>(null) }
    var reactionUsersFor by remember { mutableStateOf<Triple<ChatMessage, String, List<String>>?>(null) }
    var editingDialogMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var deleteConfirmMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var kickConfirmUser by remember { mutableStateOf<String?>(null) }
    var purgeConfirmUser by remember { mutableStateOf<String?>(null) }

    var showDeviceNotifs by remember { mutableStateOf(false) }
    var showChatBgModal by remember { mutableStateOf(false) }
    var showClearChatModal by remember { mutableStateOf(false) }
    var clearChatAllChannels by remember { mutableStateOf(false) }
    var showChangeUsernameModal by remember { mutableStateOf(false) }
    var showExportModal by remember { mutableStateOf(false) }
    var showAddPasswordModal by remember { mutableStateOf(false) }
    var showBetterUiModal by remember { mutableStateOf(false) }
    var showFullSettingsModal by remember { mutableStateOf(false) }
    var showSwitchChannelModal by remember { mutableStateOf(false) }
    var showAdminUsersModal by remember { mutableStateOf(false) }
    var summonTarget by remember { mutableStateOf<String?>(null) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    // Media viewer & editors
    var showMediaGallery by remember { mutableStateOf(false) }
    var mediaViewerIndex by remember { mutableStateOf<Int?>(null) }
    var mediaOpenedFromGallery by remember { mutableStateOf(false) }
    var imageEditorTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    var videoEditorTarget by remember { mutableStateOf<Pair<String, Boolean>?>(null) }

    // Activity Result Launchers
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

    LaunchedEffect(state.loaderVisible) {
        if (!state.loaderVisible &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            state.currentDeviceNotificationsEnabled &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            !preferences.hasRequestedNotificationPermission()
        ) {
            preferences.markNotificationPermissionRequested()
            notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    // Back handler closes drawer -> search -> picker -> confirmation before exiting
    BackHandler(enabled = drawerOpen || searchOpen || emojiPickerOpen || reactionEmojiPickerFor != null || activeActionMsgKey != null) {
        when {
            drawerOpen -> drawerOpen = false
            searchOpen -> { searchOpen = false; searchQuery = "" }
            emojiPickerOpen || reactionEmojiPickerFor != null -> {
                emojiPickerOpen = false
                reactionEmojiPickerFor = null
            }
            activeActionMsgKey != null -> activeActionMsgKey = null
        }
    }

    val lastMsgKey = state.messages.lastOrNull()?.key
    val isNearBottom by remember {
        derivedStateOf {
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total <= 2 || lastVisible >= total - 3
        }
    }

    LaunchedEffect(lastMsgKey) {
        if (lastMsgKey != null && isNearBottom && state.messages.isNotEmpty()) {
            listState.scrollToItem(state.messages.size) // index 0 = WelcomeSystemCard
        }
    }

    LaunchedEffect(highlightedMsgId) {
        if (highlightedMsgId != null) {
            delay(2100L)
            highlightedMsgId = null
        }
    }

    LaunchedEffect(state.peekSettingsRequested) {
        if (state.peekSettingsRequested > 0L) {
            showFullSettingsModal = true
        }
    }

    val visibleMessages = state.messages

    val searchMatches = remember(visibleMessages, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) emptyList()
        else visibleMessages.filter {
            it.text.contains(q, ignoreCase = true) || it.name.contains(q, ignoreCase = true)
        }.reversed()
    }

    fun jumpToMessageId(targetId: String) {
        val idx = visibleMessages.indexOfFirst { it.id == targetId || it.key == targetId }
        if (idx >= 0) {
            highlightedMsgId = targetId
            scope.launch { listState.animateScrollToItem(idx + 1) } // +1 for WelcomeSystemCard
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        ChatBackgroundSurface(
            chatBackground = state.settings.chatBackground,
            customImageUrl = state.settings.chatBackgroundCustom,
            isDark = colors.isDark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                // ---- HEADER (.chat__header) ----
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                        .betterUiGlass(
                            shape = RoundedCornerShape(0.dp),
                            fallbackColor = colors.headerBg,
                            fallbackBorderColor = colors.border,
                            role = BetterUiSurfaceRole.INTERFACE
                        )
                        .padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            when {
                                drawerOpen -> drawerOpen = false
                                searchOpen -> { searchOpen = false; searchQuery = "" }
                                emojiPickerOpen -> emojiPickerOpen = false
                                else -> showLogoutConfirm = true
                            }
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = GrayBackIcon,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    UserAvatarView(
                        username = "Bhavishya",
                        profileUrl = null,
                        size = 40.dp
                    )

                    Spacer(modifier = Modifier.width(10.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "Bhavishya's Messenger",
                                color = colors.textPrimary,
                                fontFamily = LatoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (compact) 15.sp else 16.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (state.session.isAdmin) {
                                Text(
                                    text = "(Admin)",
                                    color = colors.accent,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            // Static 8.dp emerald online dot (0 idle redraws)
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(colors.onlineColor, CircleShape)
                            )
                            val chSuffix = if (state.session.userChannel != "general") " • #${state.session.userChannel}" else ""
                            Text(
                                text = "${state.onlineUsers.size} online$chSuffix",
                                color = colors.textSecondary,
                                fontFamily = LatoFontFamily,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Search toggle icon
                    IconButton(
                        onClick = { searchOpen = !searchOpen },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = "Search",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    // Menu (⋮) icon
                    IconButton(
                        onClick = { menuSheetOpen = true },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Menu",
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    // Exact .theme-switch pill toggle (Moon left / Sun right)
                    WebThemeSwitchPill(
                        isDark = colors.isDark,
                        accentColor = colors.accent,
                        compact = compact,
                        onToggle = { viewModel.toggleTheme() }
                    )
                }

                // ---- TIMELINE + OVERLAYS CONTAINER ----
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = if (compact) 6.dp else 12.dp,
                            end = if (compact) 6.dp else 12.dp,
                            top = 8.dp,
                            bottom = 16.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item(key = "__welcome_system__") {
                            WelcomeSystemCard(
                                text = "Welcome to Bhavishya's Messenger! Your messages are encrypted and secure."
                            )
                        }

                        itemsIndexed(
                            items = visibleMessages,
                            key = { idx, msg -> "${msg.key}_${msg.id}_$idx" }
                        ) { index, msg ->
                            val prev = if (index > 0) visibleMessages[index - 1] else null
                            val next = if (index < visibleMessages.lastIndex) visibleMessages[index + 1] else null

                            val curDay = formatDateSeparator(msg.timestamp)
                            val prevDay = if (prev != null) formatDateSeparator(prev.timestamp) else null
                            if (prev == null || curDay != prevDay) {
                                DateSeparatorPill(label = curDay)
                            }

                            val isOwn = !msg.isGhost && (
                                msg.userId == state.session.userId ||
                                    StringNormalizer.normalizeName(msg.name) == StringNormalizer.normalizeName(state.session.username)
                                )
                            val prevSameSender = prev != null &&
                                curDay == prevDay &&
                                StringNormalizer.normalizeName(prev.name) == StringNormalizer.normalizeName(msg.name)
                            val nextSameSender = next != null &&
                                curDay == formatDateSeparator(next.timestamp) &&
                                StringNormalizer.normalizeName(next.name) == StringNormalizer.normalizeName(msg.name)

                            val safeSenderKey = StringNormalizer.getFirebaseSafeUserKey(msg.name)
                            val senderProfileUrl = if (isOwn && state.settings.profileImage.isNotBlank()) {
                                state.settings.profileImage
                            } else {
                                state.userProfileImages[safeSenderKey]
                            }

                            val msgReactions = if (msg.reactions.isNotEmpty()) {
                                msg.reactions
                            } else {
                                state.reactionsByMessageKey[msg.key] ?: emptyMap()
                            }

                            MessageBubbleItem(
                                message = msg,
                                isOwn = isOwn,
                                isFirstInGroup = !prevSameSender,
                                isLastInGroup = !nextSameSender,
                                showChannelBadge = state.session.isAdmin && state.session.userChannel == "admin",
                                isAdminViewer = state.session.isAdmin,
                                currentUsername = state.session.username,
                                currentUserId = state.session.userId,
                                senderProfileUrl = senderProfileUrl,
                                reactionsMap = msgReactions,
                                ghostReaction = bugState.ghostReactions[msg.key],
                                searchQuery = searchQuery,
                                highlighted = highlightedMsgId != null && (msg.id == highlightedMsgId || msg.key == highlightedMsgId),
                                actionsExpanded = activeActionMsgKey == msg.key,
                                onTapMessage = {
                                    activeActionMsgKey = if (activeActionMsgKey == msg.key) null else msg.key
                                },
                                onLongPressMessage = { reactionQuickFor = msg },
                                onSwipeReply = {
                                    viewModel.startReplyTo(msg)
                                    activeActionMsgKey = null
                                },
                                onJumpToMessageId = { jumpToMessageId(it) },
                                onOpenMedia = { url, isVideo, _ ->
                                    val gallery = viewModel.getGalleryMediaItems()
                                    val targetIdx = gallery.indexOfFirst { it.url == url }
                                    if (targetIdx >= 0) {
                                        mediaOpenedFromGallery = false
                                        mediaViewerIndex = targetIdx
                                    } else {
                                        if (isVideo) videoEditorTarget = url to false
                                        else imageEditorTarget = url to false
                                    }
                                },
                                onDownloadMedia = { url, name -> viewModel.downloadMediaToDevice(url, name) },
                                onCopyText = { txt ->
                                    viewModel.copyTextToClipboard(txt)
                                    activeActionMsgKey = null
                                },
                                onOpenSeenBy = {
                                    seenByFor = msg
                                    activeActionMsgKey = null
                                },
                                onEditMessage = {
                                    editingDialogMessage = msg
                                    activeActionMsgKey = null
                                },
                                onDeleteMessage = {
                                    deleteConfirmMessage = msg
                                    activeActionMsgKey = null
                                },
                                onTapReactionChip = { emoji ->
                                    val list = msgReactions[emoji] ?: emptyList()
                                    reactionUsersFor = Triple(msg, emoji, list)
                                },
                                onOpenProfile = { senderName ->
                                    val key = StringNormalizer.getFirebaseSafeUserKey(senderName)
                                    val pUrl = if (StringNormalizer.normalizeName(senderName) == StringNormalizer.normalizeName(state.session.username) &&
                                        state.settings.profileImage.isNotBlank()
                                    ) {
                                        state.settings.profileImage
                                    } else {
                                        state.userProfileImages[key]
                                    }
                                    profilePreviewTarget = senderName to pUrl
                                },
                                onOpenReactionPicker = {
                                    reactionQuickFor = msg
                                    activeActionMsgKey = null
                                }
                            )
                        }
                    }

                    // #backgroundHistoryProgress circle (40.dp TopEnd, centered % or green checkmark)
                    state.historyLoadProgress?.let { pct ->
                        BackgroundHistoryProgressCircle(
                            percent = pct,
                            accentColor = colors.accent,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 12.dp, end = 12.dp)
                        )
                    }

                    // #scrollToBottomBtn (32.dp 145deg gradient)
                    androidx.compose.animation.AnimatedVisibility(
                        visible = !isNearBottom && visibleMessages.isNotEmpty(),
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                    ) {
                        val scrollBrush = remember(colors.accent) {
                            Brush.linearGradient(
                                colors = listOf(colors.accent, Color(0xFFA855F7)),
                                start = Offset.Zero,
                                end = Offset(100f, 120f)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(scrollBrush, CircleShape)
                                .clickable {
                                    scope.launch {
                                        listState.animateScrollToItem(visibleMessages.size)
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.KeyboardArrowDown,
                                contentDescription = "Scroll to bottom",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // #sidebarToggle (50.dp borderless circle at bottom = 144.dp, end = 20.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = 144.dp, end = 20.dp)
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(colors.accent, CircleShape)
                            .clickable { drawerOpen = true },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Group,
                            contentDescription = "Online users & channels",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                // ---- #typingIndicator (3 animated bouncing 6.dp dots) ----
                AnimatedVisibility(visible = state.typingUsers.isNotEmpty()) {
                    TypingIndicatorBar(
                        typingUsers = state.typingUsers,
                        typingColor = colors.typing,
                        textSecondary = colors.textSecondary
                    )
                }

                // ---- MORSE KEYBOARD PANEL ----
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
                        isReactionMode = reactionEmojiPickerFor != null,
                        onShowWarning = { msg -> viewModel.showToast(msg, ToastType.WARNING) },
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

                // ---- COMPOSER BANNERS + INPUT ROW ----
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .betterUiGlass(
                            shape = RoundedCornerShape(0.dp),
                            fallbackColor = colors.secondaryBg,
                            fallbackBorderColor = colors.border,
                            role = BetterUiSurfaceRole.INTERFACE
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // #replyPreview (16.dp rounded, 3-line max)
                    state.replyingTo?.let { reply ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.replyBg, RoundedCornerShape(16.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(34.dp)
                                    .background(colors.accent, RoundedCornerShape(2.dp))
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Replying to ${reply.sender}",
                                    color = colors.accent,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = reply.text.ifBlank { "Attachment" },
                                    color = colors.textPrimary,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { viewModel.cancelReply() }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Cancel reply", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // #linkPreviewInput
                    state.composerLinkPreview?.let { preview ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.inputBg, RoundedCornerShape(12.dp))
                                .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = preview.title.ifBlank { preview.siteName.ifBlank { preview.url } },
                                    color = colors.textPrimary,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = preview.url,
                                    color = colors.accent,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { viewModel.dismissComposerLinkPreview() }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Remove link preview", tint = colors.textSecondary, modifier = Modifier.size(16.dp))
                            }
                        }
                    }

                    // 124x124dp #clipboardImagePreviewBox strip
                    if (state.pendingAttachments.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.pendingAttachments.forEachIndexed { idx, att ->
                                Box(
                                    modifier = Modifier
                                        .size(124.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.inputBg, RoundedCornerShape(14.dp))
                                        .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                                ) {
                                    if (att.isVideo) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color(0xFF0E131D)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = null,
                                                tint = Color.White,
                                                modifier = Modifier.size(34.dp)
                                            )
                                            Text(
                                                text = att.fileName,
                                                color = Color.White.copy(alpha = 0.78f),
                                                fontSize = 10.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .align(Alignment.BottomCenter)
                                                    .padding(6.dp)
                                            )
                                        }
                                    } else {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(att.localPath).size(320, 320).build(),
                                            contentDescription = att.fileName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }

                                    // Edit button left of X
                                    if ((att.isImage || att.isVideo) && idx == 0) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .padding(top = 6.dp, end = 36.dp)
                                                .size(26.dp)
                                                .clip(CircleShape)
                                                .background(Color.Black.copy(alpha = 0.7f), CircleShape)
                                                .clickable {
                                                    if (att.isVideo) videoEditorTarget = att.localPath to true
                                                    else imageEditorTarget = att.localPath to true
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Default.Edit, contentDescription = "Edit attachment", tint = Color.White, modifier = Modifier.size(14.dp))
                                        }
                                    }

                                    // Close X top-right
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(26.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.75f), CircleShape)
                                            .clickable { viewModel.clearPendingAttachment() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.Close, contentDescription = "Remove", tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }

                    // Floating #voiceRecording pill
                    if (state.isRecordingVoice) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.recordingBg, RoundedCornerShape(24.dp))
                                .border(1.5.dp, colors.danger, RoundedCornerShape(24.dp))
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(colors.danger, CircleShape)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "Recording %d:%02d".format(state.recordingSeconds / 60, state.recordingSeconds % 60),
                                color = colors.textPrimary,
                                fontFamily = LatoFontFamily,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "Cancel",
                                color = colors.danger,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                modifier = Modifier
                                    .clickable { viewModel.cancelVoiceRecording() }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(colors.accent)
                                    .clickable { viewModel.stopAndSendVoiceRecording() }
                                    .padding(horizontal = 14.dp, vertical = 6.dp)
                            ) {
                                Text("Send", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }

                    // Exact .chat__input-row: [ ( Mic  Emoji(long=Morse)  "Type a secret message..."  Clip ) ]  [ Send ]
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .betterUiGlass(
                                    shape = RoundedCornerShape(24.dp),
                                    fallbackColor = colors.inputBg,
                                    fallbackBorderColor = colors.border,
                                    role = BetterUiSurfaceRole.SOFT
                                )
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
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

                            // Emoji tap = Picker, long-press = Morse Keyboard
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        onClick = { emojiPickerOpen = !emojiPickerOpen },
                                        onLongClick = { viewModel.toggleMorseMode() }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Mood,
                                    contentDescription = "Emoji or long press for Morse",
                                    tint = if (state.morseModeEnabled || emojiPickerOpen) colors.accent else colors.textSecondary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(horizontal = 6.dp, vertical = 6.dp),
                                contentAlignment = Alignment.CenterStart
                            ) {
                                if (state.composerText.isEmpty()) {
                                    Text(
                                        text = "Type a secret message...",
                                        color = colors.textSecondary,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 15.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                BasicTextField(
                                    value = state.composerText,
                                    onValueChange = { viewModel.onComposerTextChanged(it) },
                                    maxLines = 4,
                                    textStyle = TextStyle(
                                        color = colors.textPrimary,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 15.sp
                                    ),
                                    cursorBrush = SolidColor(colors.accent),
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            IconButton(
                                onClick = { attachPickerLauncher.launch("*/*") },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(Icons.Default.AttachFile, contentDescription = "Attach file", tint = colors.textSecondary, modifier = Modifier.size(20.dp))
                            }
                        }

                        // Circular purple Send button
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(colors.accent, CircleShape)
                                .clickable {
                                    viewModel.sendCurrentComposer { allChannels ->
                                        clearChatAllChannels = allChannels
                                        showClearChatModal = true
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send",
                                tint = Color.White,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            // ---- #searchOverlay + #searchContainer (Top slide-down search) ----
            AnimatedVisibility(
                visible = searchOpen,
                enter = fadeIn() + slideInVertically { -it / 2 },
                exit = fadeOut() + slideOutVertically { -it / 2 }
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.45f))
                        .clickable { searchOpen = false; searchQuery = "" }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                            .clickable(enabled = false) {}
                            .betterUiGlass(
                                shape = RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp),
                                fallbackColor = colors.secondaryBg,
                                fallbackBorderColor = colors.border,
                                role = BetterUiSurfaceRole.INTERFACE
                            )
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            IconButton(
                                onClick = { searchOpen = false; searchQuery = "" },
                                modifier = Modifier.size(40.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close search", tint = GrayBackIcon)
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(colors.searchInputBg, RoundedCornerShape(20.dp))
                                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Search, contentDescription = null, tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(modifier = Modifier.weight(1f)) {
                                    if (searchQuery.isEmpty()) {
                                        Text("Search messages...", color = colors.textSecondary, fontSize = 14.sp)
                                    }
                                    BasicTextField(
                                        value = searchQuery,
                                        onValueChange = { searchQuery = it },
                                        singleLine = true,
                                        textStyle = TextStyle(color = colors.textPrimary, fontSize = 14.sp),
                                        cursorBrush = SolidColor(colors.accent),
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                if (searchQuery.isNotEmpty()) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Clear",
                                        tint = colors.textSecondary,
                                        modifier = Modifier
                                            .size(18.dp)
                                            .clickable { searchQuery = "" }
                                    )
                                }
                            }
                        }

                        if (searchQuery.isNotBlank()) {
                            if (searchMatches.isEmpty()) {
                                Text(
                                    text = "No matching messages found.",
                                    color = colors.textSecondary,
                                    fontSize = 13.sp,
                                    modifier = Modifier.padding(8.dp)
                                )
                            } else {
                                LazyColumn(
                                    modifier = Modifier.heightIn(max = 280.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    items(searchMatches, key = { "srch_${it.key}_${it.id}" }) { match ->
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(colors.searchBg, RoundedCornerShape(10.dp))
                                                .clickable {
                                                    val tid = match.id.ifBlank { match.key }
                                                    searchOpen = false
                                                    jumpToMessageId(tid)
                                                }
                                                .padding(horizontal = 12.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(3.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(
                                                    text = match.name,
                                                    color = colors.accent,
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 12.sp
                                                )
                                                Text(
                                                    text = match.time,
                                                    color = colors.textSecondary,
                                                    fontSize = 11.sp
                                                )
                                            }
                                            val snippet = buildAnnotatedString {
                                                val text = match.text
                                                val q = searchQuery.trim()
                                                val hit = text.indexOf(q, ignoreCase = true)
                                                if (hit >= 0) {
                                                    append(text.substring(0, hit))
                                                    withStyle(SpanStyle(background = Color(0x4D7C3AED), color = Color.White, fontWeight = FontWeight.Bold)) {
                                                        append(text.substring(hit, hit + q.length))
                                                    }
                                                    append(text.substring(hit + q.length))
                                                } else {
                                                    append(text)
                                                }
                                            }
                                            Text(
                                                text = snippet,
                                                color = colors.textPrimary,
                                                fontSize = 13.sp,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // ---- FULL-SCREEN MOBILE SIDEBAR DRAWER ----
            AnimatedVisibility(
                visible = drawerOpen,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                FullScreenSidebarDrawer(
                    isAdmin = state.session.isAdmin,
                    currentUsername = state.session.username,
                    currentChannel = state.session.userChannel,
                    onlineUsers = state.onlineUsers,
                    recentChats = state.recentChats,
                    discoveredChannels = state.discoveredChannels,
                    profileImages = state.userProfileImages,
                    ownProfileImage = state.settings.profileImage,
                    onJoinChannel = { code -> viewModel.switchToChannel(code); drawerOpen = false },
                    onOpenProfile = { u, url -> profilePreviewTarget = u to url },
                    onSummonUser = { u -> summonTarget = u },
                    onKickUser = { u -> kickConfirmUser = u },
                    onPurgeUser = { u -> purgeConfirmUser = u },
                    onClose = { drawerOpen = false }
                )
            }

            // ---- CENTERED #uploadProgress CARD ----
            state.uploadProgress?.let { progress ->
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 240.dp, max = 300.dp)
                            .betterUiGlass(
                                shape = RoundedCornerShape(16.dp),
                                fallbackColor = colors.modalBg,
                                fallbackBorderColor = colors.border,
                                role = BetterUiSurfaceRole.INTERFACE
                            )
                            .padding(18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = state.uploadProgressText,
                            color = colors.textPrimary,
                            fontFamily = LatoFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        LinearProgressIndicator(
                            progress = { progress.coerceIn(0f, 1f) },
                            color = colors.accent,
                            trackColor = colors.border,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }

            // ---- CENTERED #copyNotification TOAST PILL ----
            AnimatedVisibility(
                visible = !state.copyNotificationText.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Box(
                    modifier = Modifier
                        .background(colors.success.copy(alpha = 0.94f), RoundedCornerShape(24.dp))
                        .padding(horizontal = 18.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = state.copyNotificationText.orEmpty(),
                        color = Color.White,
                        fontFamily = LatoFontFamily,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // ---- BUG / TOROSHIA OVERLAY ----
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
            onOpenChatBackground = { showChatBgModal = true },
            onOpenMediaGallery = { showMediaGallery = true },
            onOpenClearChat = { clearChatAllChannels = false; showClearChatModal = true },
            onClearSiteCache = { viewModel.clearAppCache() },
            onOpenChangeUsername = { showChangeUsernameModal = true },
            onSwitchToAdminPanel = { viewModel.switchToChannel("admin") },
            onOpenExportChat = { showExportModal = true },
            onOpenSwitchChannel = { showSwitchChannelModal = true },
            onOpenAdminUsers = {
                viewModel.fetchRegisteredUsersForAdmin()
                showAdminUsersModal = true
            },
            onOpenSettings = { showFullSettingsModal = true },
            onLogout = { showLogoutConfirm = true }
        )
    }

    profilePreviewTarget?.let { (name, img) ->
        ProfilePreviewDialog(
            username = name,
            profileImageUrl = img,
            onDownloadPhoto = { url -> viewModel.downloadUserProfile(name, url.ifBlank { null }) },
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
            profileImages = state.userProfileImages,
            onRemoveSelfReaction = { viewModel.toggleReaction(msg, emoji) },
            onDismiss = { reactionUsersFor = null }
        )
    }

    editingDialogMessage?.let { msg ->
        EditMessageDialog(
            message = msg,
            onSave = { updated -> viewModel.editMessageText(msg, updated) },
            onDismiss = { editingDialogMessage = null }
        )
    }

    deleteConfirmMessage?.let { msg ->
        ConfirmActionDialog(
            title = "Delete Message",
            message = "Delete this message permanently?",
            confirmLabel = "Delete",
            isDanger = true,
            onConfirm = { viewModel.deleteMessage(msg) },
            onDismiss = { deleteConfirmMessage = null }
        )
    }

    kickConfirmUser?.let { targetUser ->
        ConfirmActionDialog(
            title = "Kick & Purge $targetUser",
            message = "Kick $targetUser and delete their messages?",
            confirmLabel = "Kick & Purge",
            isDanger = true,
            onConfirm = { viewModel.kickAndPurgeUser(targetUser) },
            onDismiss = { kickConfirmUser = null }
        )
    }

    purgeConfirmUser?.let { targetUser ->
        ConfirmActionDialog(
            title = "Delete Messages",
            message = "Delete recent messages sent by $targetUser?",
            confirmLabel = "Delete Messages",
            isDanger = true,
            onConfirm = { viewModel.deleteRecentUserMessages(targetUser) },
            onDismiss = { purgeConfirmUser = null }
        )
    }

    if (showLogoutConfirm) {
        ConfirmActionDialog(
            title = "Logout",
            message = "Sign out and return to the login screen?",
            confirmLabel = "Logout",
            isDanger = true,
            onConfirm = {
                viewModel.logout()
                onExitToLogin()
            },
            onDismiss = { showLogoutConfirm = false }
        )
    }

    if (showDeviceNotifs) {
        DeviceNotificationsDialog(
            devices = state.devices,
            currentDeviceId = viewModel.prefs.getOrCreateDeviceId(),
            onToggleDevice = { key, enable -> viewModel.toggleRemoteDeviceNotification(key, enable) },
            onDismiss = { showDeviceNotifs = false }
        )
    }

    if (showChatBgModal) {
        ChatBackgroundDialog(
            selectedBackground = state.settings.chatBackground,
            customBackgroundUrl = state.settings.chatBackgroundCustom,
            onSelectPreset = { viewModel.selectChatBackgroundPreset(it) },
            onPickCustomImage = { customBgLauncher.launch("image/*") },
            onDismiss = { showChatBgModal = false }
        )
    }

    if (showClearChatModal) {
        ConfirmClearChatDialog(
            channelName = state.session.userChannel,
            allChannels = clearChatAllChannels,
            onConfirm = {
                if (clearChatAllChannels) viewModel.clearAllChannelsConfirmed()
                else viewModel.clearCurrentChat()
            },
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

    if (showAddPasswordModal) {
        AddSecurePasswordDialog(
            onSavePassword = { viewModel.addSecurePassword(it) },
            onDismiss = { showAddPasswordModal = false }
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

    if (showFullSettingsModal) {
        FullSettingsDialog(
            username = state.session.username,
            isAdmin = state.session.isAdmin,
            settings = state.settings,
            currentDeviceEnabled = state.currentDeviceNotificationsEnabled,
            crazyOnlineUsers = state.crazyOnlineUsers,
            crazyActiveMap = state.crazyActiveMap,
            onToggleNotifications = { viewModel.toggleNotificationsEnabled(it) },
            onToggleCurrentDeviceNotifications = { enable ->
                if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    viewModel.toggleCurrentDeviceNotifications(enable)
                }
            },
            onOpenDeviceNotifications = { showDeviceNotifs = true },
            onChangeLoadingTheme = { dyn, th -> viewModel.setLoadingScreenTheme(dyn, th) },
            onUploadProfilePicture = { profilePicLauncher.launch("image/*") },
            onOpenChangeUsername = { showChangeUsernameModal = true },
            onOpenAddPassword = { showAddPasswordModal = true },
            onOpenChatBackground = { showChatBgModal = true },
            onAdminCrazyAll = { viewModel.setRemoteCrazyAll(it) },
            onAdminCrazyUser = { uk, act -> viewModel.setRemoteCrazyUser(uk, act) },
            onToggleTheme = { viewModel.toggleTheme() },
            onToggleBetterUi = { viewModel.toggleBetterUi(it) },
            onOpenBetterUiSettings = { showBetterUiModal = true },
            onOpenMediaGallery = { showMediaGallery = true },
            onOpenExportChat = { showExportModal = true },
            onOpenClearChat = { clearChatAllChannels = false; showClearChatModal = true },
            onOpenSwitchChannel = { showSwitchChannelModal = true },
            onOpenAdminUsers = { viewModel.fetchRegisteredUsersForAdmin(); showAdminUsersModal = true },
            onDismiss = { showFullSettingsModal = false }
        )
    }

    if (showSwitchChannelModal) {
        AdminSwitchChannelDialog(
            currentChannel = state.session.userChannel,
            discoveredChannels = state.discoveredChannels,
            onSwitchChannel = { viewModel.switchToChannel(it) },
            onDismiss = { showSwitchChannelModal = false }
        )
    }

    if (showAdminUsersModal) {
        AdminUsersDialog(
            users = state.registeredUsers,
            onImpersonateUser = { target: RegisteredUserEntry -> viewModel.impersonateUserByAdmin(target) },
            onDismiss = { showAdminUsersModal = false }
        )
    }

    summonTarget?.let { user ->
        SummonUserDialog(
            targetUsername = user,
            onSendSummon = { reason -> viewModel.summonUser(user, reason) },
            onDismiss = { summonTarget = null }
        )
    }

    if (showMediaGallery) {
        val gallery = remember(state.messages) { viewModel.getGalleryMediaItems() }
        MediaGalleryDialog(
            items = gallery,
            onDismiss = { showMediaGallery = false },
            onSelectIndex = { idx ->
                showMediaGallery = false
                mediaOpenedFromGallery = true
                mediaViewerIndex = idx
            }
        )
    }

    mediaViewerIndex?.let { startIdx ->
        val gallery = remember(state.messages) { viewModel.getGalleryMediaItems() }
        FullscreenMediaViewerDialog(
            items = gallery,
            initialIndex = startIdx,
            onDismiss = {
                mediaViewerIndex = null
                if (mediaOpenedFromGallery) {
                    mediaOpenedFromGallery = false
                    showMediaGallery = true
                }
            },
            onDownload = { it -> viewModel.downloadMediaToDevice(it.url, it.fileName) },
            onEdit = { it ->
                mediaViewerIndex = null
                mediaOpenedFromGallery = false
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
private fun WebThemeSwitchPill(
    isDark: Boolean,
    accentColor: Color,
    compact: Boolean,
    onToggle: () -> Unit
) {
    val trackW = if (compact) 50.dp else 56.dp
    val trackH = if (compact) 26.dp else 30.dp
    val thumbSize = if (compact) 20.dp else 22.dp
    val thumbOffset by animateDpAsState(
        targetValue = if (isDark) (trackW - thumbSize - 3.dp) else 3.dp,
        animationSpec = tween(220),
        label = "themeSwitchThumb"
    )
    Box(
        modifier = Modifier
            .size(trackW, trackH)
            .clip(RoundedCornerShape(50))
            .background(if (isDark) accentColor else Color(0xFF4B5563), RoundedCornerShape(50))
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.CenterStart
    ) {
        // Moon left, Sun right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.DarkMode, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
            Icon(Icons.Default.LightMode, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
        }
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(thumbSize)
                .background(Color.White, CircleShape)
        )
    }
}

@Composable
private fun BackgroundHistoryProgressCircle(
    percent: Int,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val pct = percent.coerceIn(0, 100)
    val done = pct >= 100
    Box(
        modifier = modifier
            .size(40.dp)
            .background(
                color = if (done) Color(0xB814532D) else Color(0x57181B26),
                shape = CircleShape
            )
            .border(
                width = if (done) 1.5.dp else 1.dp,
                color = if (done) NeonGreenDone else Color.White.copy(alpha = 0.20f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (!done) {
            Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                drawArc(
                    color = accentColor,
                    startAngle = -90f,
                    sweepAngle = 360f * (pct / 100f),
                    useCenter = false,
                    style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }
            Text(
                text = "$pct%",
                color = Color.White,
                fontFamily = LatoFontFamily,
                fontSize = 8.sp,
                fontWeight = FontWeight.Bold
            )
        } else {
            Text(
                text = "✓",
                color = NeonGreenDone,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}

@Composable
private fun TypingIndicatorBar(
    typingUsers: List<String>,
    typingColor: Color,
    textSecondary: Color
) {
    val infinite = rememberInfiniteTransition(label = "typingDots")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(900), RepeatMode.Restart),
        label = "dotBounce"
    )
    val label = when (typingUsers.size) {
        1 -> "${typingUsers[0]} is typing..."
        2 -> "${typingUsers[0]} and ${typingUsers[1]} are typing..."
        else -> "${typingUsers.size} people are typing..."
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (i in 0..2) {
                val dist = kotlin.math.abs(phase - i).coerceAtMost(1f)
                val yOff = -(1f - dist) * 4.dp.value
                Box(
                    modifier = Modifier
                        .offset(y = yOff.dp)
                        .size(6.dp)
                        .background(typingColor, CircleShape)
                )
            }
        }
        Text(text = label, color = textSecondary, fontFamily = LatoFontFamily, fontSize = 12.sp)
    }
}

@Composable
private fun FullScreenSidebarDrawer(
    isAdmin: Boolean,
    currentUsername: String,
    currentChannel: String,
    onlineUsers: List<com.bhavishya.messenger.data.model.OnlineUser>,
    recentChats: List<com.bhavishya.messenger.data.model.RecentChatUser>,
    discoveredChannels: List<String>,
    profileImages: Map<String, String>,
    ownProfileImage: String,
    onJoinChannel: (String) -> Unit,
    onOpenProfile: (String, String?) -> Unit,
    onSummonUser: (String) -> Unit,
    onKickUser: (String) -> Unit,
    onPurgeUser: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalMessengerColors.current
    var channelInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding()
            .betterUiGlass(
                shape = RoundedCornerShape(0.dp),
                fallbackColor = colors.secondaryBg,
                role = BetterUiSurfaceRole.INTERFACE
            )
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Online & Channels",
                color = colors.textPrimary,
                fontFamily = LatoFontFamily,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                Icon(Icons.Default.Close, contentDescription = "Close sidebar", tint = colors.textSecondary)
            }
        }

        // Stacked channel switcher
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.messageBg, RoundedCornerShape(12.dp))
                .border(1.dp, colors.border, RoundedCornerShape(12.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Channel (#$currentChannel)",
                color = colors.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.inputBg, RoundedCornerShape(8.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            ) {
                if (channelInput.isEmpty()) {
                    Text("Enter channel code (e.g., 100)", color = colors.textSecondary, fontSize = 13.sp)
                }
                BasicTextField(
                    value = channelInput,
                    onValueChange = { channelInput = it },
                    singleLine = true,
                    textStyle = TextStyle(color = colors.textPrimary, fontSize = 13.sp),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Button(
                onClick = { if (channelInput.isNotBlank()) onJoinChannel(channelInput) },
                colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Join Channel", color = Color.White, fontWeight = FontWeight.Bold)
            }
            if (isAdmin && discoveredChannels.isNotEmpty()) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    discoveredChannels.forEach { ch ->
                        Text(
                            text = "#$ch",
                            color = if (ch == currentChannel) Color.White else colors.accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (ch == currentChannel) colors.accent else colors.accent.copy(alpha = 0.16f))
                                .clickable { onJoinChannel(ch) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                Text(
                    text = "Online Users (${onlineUsers.size})",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            items(onlineUsers, key = { "on_${it.key}_${it.userId}" }) { u ->
                val isSelf = StringNormalizer.normalizeName(u.username) == StringNormalizer.normalizeName(currentUsername)
                val safeKey = StringNormalizer.getFirebaseSafeUserKey(u.username)
                val pUrl = if (isSelf && ownProfileImage.isNotBlank()) ownProfileImage else u.profileImage ?: profileImages[safeKey]
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.messageBg)
                        .clickable { onOpenProfile(u.username, pUrl) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    UserAvatarView(username = u.username, profileUrl = pUrl, size = 36.dp)
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = if (isSelf) "${u.username} (You)" else u.username,
                                color = colors.textPrimary,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            if (u.isAdmin) {
                                Text(
                                    text = "Admin",
                                    color = Color.White,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .background(colors.danger, RoundedCornerShape(6.dp))
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                )
                            }
                        }
                        Text(
                            text = if (u.channel.isNotBlank()) "#${u.channel}" else "Online",
                            color = colors.onlineColor,
                            fontSize = 11.sp
                        )
                    }
                    if (isAdmin && !isSelf) {
                        IconButton(onClick = { onSummonUser(u.username) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Campaign, contentDescription = "Summon", tint = colors.warning, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onPurgeUser(u.username) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.DeleteSweep, contentDescription = "Delete messages", tint = colors.textSecondary, modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onKickUser(u.username) }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Default.Delete, contentDescription = "Kick", tint = colors.danger, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (recentChats.isNotEmpty()) {
                item {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Recent Chats (${recentChats.size})",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(recentChats, key = { "rec_${it.username}" }) { r ->
                    val safeKey = StringNormalizer.getFirebaseSafeUserKey(r.username)
                    val pUrl = r.profileImage ?: profileImages[safeKey]
                    val lastSeenText = if (r.isOnline) {
                        "Online now"
                    } else if (r.lastActive > 0L) {
                        "Last online: " + SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(r.lastActive))
                    } else {
                        "Offline"
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.messageBg.copy(alpha = 0.65f))
                            .clickable { onOpenProfile(r.username, pUrl) }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        UserAvatarView(username = r.username, profileUrl = pUrl, size = 36.dp)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(r.username, color = colors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                            Text(lastSeenText, color = colors.textSecondary, fontSize = 11.sp)
                        }
                    }
                }
            }
        }
    }
}
