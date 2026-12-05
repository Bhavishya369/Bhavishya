package com.bhavishya.messenger.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Backspace
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FolderZip
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import com.bhavishya.messenger.core.MorseCodeEngine
import com.bhavishya.messenger.data.EmojiRepository
import com.bhavishya.messenger.data.NetworkRepository
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.EmojiEntry
import com.bhavishya.messenger.data.model.FileAttachmentData
import com.bhavishya.messenger.data.model.GiphyItem
import com.bhavishya.messenger.data.model.LinkPreviewData
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import com.bhavishya.messenger.ui.theme.LocalBetterUi
import com.bhavishya.messenger.ui.theme.LocalMessengerColors
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val EmeraldProgress = Color(0xFF34D399)

fun formatDateSeparator(timestampMs: Long): String {
    if (timestampMs <= 0L) return "Today"
    val cal = Calendar.getInstance()
    val todayYear = cal.get(Calendar.YEAR)
    val todayDay = cal.get(Calendar.DAY_OF_YEAR)
    cal.timeInMillis = timestampMs
    val y = cal.get(Calendar.YEAR)
    val d = cal.get(Calendar.DAY_OF_YEAR)
    return when {
        y == todayYear && d == todayDay -> "Today"
        y == todayYear && d == todayDay - 1 -> "Yesterday"
        else -> SimpleDateFormat("MMMM d, yyyy", Locale.US).format(Date(timestampMs))
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024.0 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx == 0) "${value.roundToInt()} B" else String.format(Locale.US, "%.1f %s", value, units[idx])
}

@Composable
fun DateSeparatorPill(label: String) {
    val colors = LocalMessengerColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .betterUiGlass(
                    shape = RoundedCornerShape(16.dp),
                    fallbackColor = colors.dateSeparatorBg,
                    fallbackBorderColor = null,
                    role = BetterUiSurfaceRole.SOFT
                )
                .padding(horizontal = 14.dp, vertical = 5.dp)
        ) {
            Text(
                text = label,
                color = colors.textPrimary,
                fontFamily = LatoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun WelcomeSystemCard(text: String) {
    val colors = LocalMessengerColors.current
    val betterUi = LocalBetterUi.current
    val fontScale = (1f + (betterUi.magnification.coerceIn(0, 100) / 200f)).coerceIn(1f, 1.5f)
    val todayLabel = remember { formatDateSeparator(System.currentTimeMillis()) }
    val timeLabel = remember { SimpleDateFormat("h:mm a", Locale.US).format(Date()) }
    val systemShape = RoundedCornerShape(topStart = 0.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 18.dp)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 6.dp)
    ) {
        DateSeparatorPill(label = todayLabel)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 3.dp),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            UserAvatarView(username = "System", profileUrl = null, size = 40.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Column(
                modifier = Modifier
                    .widthIn(max = 360.dp)
                    .betterUiGlass(
                        shape = systemShape,
                        fallbackColor = colors.messageBg,
                        role = BetterUiSurfaceRole.MESSAGE_RECEIVED
                    )
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Text(
                    text = "System",
                    color = colors.accent,
                    fontFamily = LatoFontFamily,
                    fontSize = (13f * fontScale).sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = text,
                    color = colors.textPrimary,
                    fontFamily = LatoFontFamily,
                    fontSize = (15f * fontScale).sp,
                    lineHeight = (20f * fontScale).sp
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.align(Alignment.End),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = timeLabel,
                        color = colors.textSecondary,
                        fontFamily = LatoFontFamily,
                        fontSize = 11.sp
                    )
                }
            }
        }
    }
}

@Composable
fun UserAvatarView(
    username: String,
    profileUrl: String?,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val colors = LocalMessengerColors.current
    val context = LocalContext.current
    val initial = username.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val gradientBrush = remember(colors.accent) {
        Brush.linearGradient(
            colors = listOf(colors.accent, Color(0xFFA855F7)),
            start = Offset.Zero,
            end = Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        )
    }
    var imageFailed by remember(profileUrl) { mutableStateOf(false) }

    val baseMod = modifier
        .size(size)
        .clip(CircleShape)
        .background(gradientBrush, CircleShape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Box(
        modifier = baseMod,
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = Color.White,
            fontFamily = LatoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp
        )
        if (!profileUrl.isNullOrBlank() && !imageFailed) {
            val req = remember(profileUrl, context) {
                ImageRequest.Builder(context)
                    .data(profileUrl)
                    .size(200, 200)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = username,
                contentScale = ContentScale.Crop,
                onError = { imageFailed = true },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MessageBubbleItem(
    message: ChatMessage,
    isOwn: Boolean,
    isFirstInGroup: Boolean,
    @Suppress("UNUSED_PARAMETER") isLastInGroup: Boolean,
    showChannelBadge: Boolean,
    isAdminViewer: Boolean,
    @Suppress("UNUSED_PARAMETER") currentUsername: String,
    @Suppress("UNUSED_PARAMETER") currentUserId: String,
    senderProfileUrl: String?,
    reactionsMap: Map<String, List<String>>,
    ghostReaction: String?,
    searchQuery: String,
    highlighted: Boolean,
    actionsExpanded: Boolean,
    onTapMessage: () -> Unit,
    onLongPressMessage: () -> Unit,
    onSwipeReply: () -> Unit,
    onJumpToMessageId: (String) -> Unit,
    onOpenMedia: (url: String, isVideo: Boolean, name: String) -> Unit,
    onDownloadMedia: (url: String, name: String) -> Unit,
    onCopyText: (String) -> Unit,
    onOpenSeenBy: () -> Unit,
    onEditMessage: () -> Unit,
    onDeleteMessage: () -> Unit,
    onTapReactionChip: (emoji: String) -> Unit,
    onOpenProfile: (username: String) -> Unit = {},
    onOpenReactionPicker: () -> Unit = { onLongPressMessage() },
    modifier: Modifier = Modifier
) {
    val colors = LocalMessengerColors.current
    val betterUi = LocalBetterUi.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val compact = LocalConfiguration.current.screenWidthDp < 480
    val fontScale = (1f + (betterUi.magnification.coerceIn(0, 100) / 200f)).coerceIn(1f, 1.5f)

    var swipeOffsetX by remember { mutableFloatStateOf(0f) }
    var swipeTriggered by remember { mutableStateOf(false) }

    val highlightOverlayColor by animateColorAsState(
        targetValue = if (highlighted) colors.accent.copy(alpha = 0.24f) else Color.Transparent,
        animationSpec = tween(260),
        label = "msgHighlight"
    )
    val activeShift by animateDpAsState(
        targetValue = if (actionsExpanded) (if (isOwn) (-6).dp else 6.dp) else 0.dp,
        animationSpec = tween(160),
        label = "msgActiveShift"
    )

    val bubbleShape = when {
        isOwn -> RoundedCornerShape(18.dp)
        isFirstInGroup -> RoundedCornerShape(topStart = 0.dp, topEnd = 18.dp, bottomEnd = 18.dp, bottomStart = 18.dp)
        else -> RoundedCornerShape(18.dp)
    }

    val textColor = if (isOwn) Color.White else colors.textPrimary
    val secondaryColor = if (isOwn) Color.White.copy(alpha = 0.78f) else colors.textSecondary
    val isGhost = message.isGhost

    val combinedReactions = remember(reactionsMap, ghostReaction) {
        if (ghostReaction.isNullOrBlank()) {
            reactionsMap
        } else {
            val map = reactionsMap.toMutableMap()
            val cur = map[ghostReaction].orEmpty()
            if ("Bug" !in cur && "Toroshia" !in cur) {
                map[ghostReaction] = cur + "Toroshia"
            }
            map
        }
    }

    val canEdit = !isGhost && (isOwn || isAdminViewer) && message.text.isNotBlank()
    val canDelete = !isGhost && (isOwn || isAdminViewer)
    val canSeenBy = !isGhost && isOwn
    val downloadInfo: Pair<String, String>? = when {
        !message.mediaUrl.isNullOrBlank() -> {
            val ext = if (message.mediaType == "video") "mp4" else if (message.mediaType == "audio") "m4a" else "jpg"
            message.mediaUrl to "media_${message.timestamp}.$ext"
        }
        message.fileData != null && message.fileData.url.isNotBlank() -> {
            message.fileData.url to message.fileData.name.ifBlank { "file_${message.timestamp}" }
        }
        else -> null
    }
    val copyPayload = message.text.ifBlank { message.linkPreview?.url.orEmpty() }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(highlightOverlayColor, RoundedCornerShape(12.dp))
            .padding(
                horizontal = if (compact) 4.dp else 8.dp,
                vertical = if (isFirstInGroup) 4.dp else 2.dp
            )
            .offset { IntOffset((swipeOffsetX * 0.45f).roundToInt(), 0) }
            .pointerInput(message.key, isGhost) {
                if (isGhost) return@pointerInput
                detectHorizontalDragGestures(
                    onDragEnd = {
                        if (swipeTriggered) {
                            onSwipeReply()
                        }
                        swipeOffsetX = 0f
                        swipeTriggered = false
                    },
                    onDragCancel = {
                        swipeOffsetX = 0f
                        swipeTriggered = false
                    }
                ) { _, dragAmount ->
                    val maxPx = 72.dp.toPx()
                    val next = (swipeOffsetX + dragAmount).let {
                        if (isOwn) it.coerceIn(-maxPx, 0f) else it.coerceIn(0f, maxPx)
                    }
                    swipeOffsetX = next
                    if (!swipeTriggered && abs(next) > 48.dp.toPx()) {
                        swipeTriggered = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                }
            },
        horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .offset(x = activeShift),
            horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
            verticalAlignment = Alignment.Top
        ) {
            if (!isOwn) {
                if (isFirstInGroup) {
                    UserAvatarView(
                        username = message.name,
                        profileUrl = senderProfileUrl,
                        size = 40.dp,
                        onClick = { onOpenProfile(message.name) }
                    )
                } else {
                    Spacer(modifier = Modifier.width(40.dp))
                }
                Spacer(modifier = Modifier.width(8.dp))
            }

            Column(
                horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
                modifier = Modifier.widthIn(max = if (compact) 304.dp else 440.dp)
            ) {
                Box(
                    modifier = Modifier
                        .betterUiGlass(
                            shape = bubbleShape,
                            fallbackColor = if (isOwn) colors.ownMessageBg else colors.messageBg,
                            role = if (isOwn) BetterUiSurfaceRole.MESSAGE_SENT else BetterUiSurfaceRole.MESSAGE_RECEIVED
                        )
                        .combinedClickable(
                            onClick = { if (!isGhost) onTapMessage() },
                            onLongClick = {
                                if (!isGhost) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLongPressMessage()
                                }
                            }
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        // 1. Sender header
                        if ((!isOwn && isFirstInGroup) || showChannelBadge) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!isOwn && isFirstInGroup) {
                                    Text(
                                        text = message.name,
                                        color = colors.accent,
                                        fontFamily = LatoFontFamily,
                                        fontSize = (13f * fontScale).sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.clickable { onOpenProfile(message.name) }
                                    )
                                }
                                if (showChannelBadge && message.channel.isNotBlank()) {
                                    Text(
                                        text = "#${message.channel}",
                                        color = secondaryColor,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(6.dp))
                                            .padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }

                        // 2. Reply quote
                        message.replyTo?.let { reply ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(colors.replyBg, RoundedCornerShape(8.dp))
                                    .clickable { onJumpToMessageId(reply.id) }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(28.dp)
                                        .background(colors.accent, RoundedCornerShape(2.dp))
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = reply.sender.ifBlank { "Message" },
                                        color = if (isOwn) Color.White else colors.accent,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = reply.text.ifBlank { "Attachment" },
                                        color = secondaryColor,
                                        fontFamily = LatoFontFamily,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // 3. Message text with #4D7C3AED search match highlight
                        if (message.text.isNotBlank()) {
                            val highlightedAnnotated = remember(message.text, searchQuery) {
                                buildHighlightedText(message.text, searchQuery)
                            }
                            Text(
                                text = highlightedAnnotated,
                                color = textColor,
                                fontFamily = LatoFontFamily,
                                fontSize = (15f * fontScale).sp,
                                lineHeight = (20f * fontScale).sp
                            )
                        }

                        // 4. Link Preview (max 300dp, edge-to-edge 150dp image, Title -> Description -> Accent Domain)
                        message.linkPreview?.let { preview ->
                            MessageLinkPreviewCard(
                                preview = preview,
                                textColor = textColor,
                                secondaryColor = secondaryColor,
                                accentColor = if (isOwn) Color(0xFFD8B4FE) else colors.accent,
                                onOpenUrl = { url ->
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                    }
                                }
                            )
                        }

                        // 5. Voice Message (25dp pill, 36dp accent circle, 40 bars, #34D399 seekable bar)
                        message.voiceMessage?.let { voice ->
                            VoiceMessageBubblePlayer(
                                url = voice.url,
                                durationSec = voice.duration,
                                accentColor = colors.accent,
                                textColor = textColor,
                                secondaryColor = secondaryColor
                            )
                        }

                        // 6. File Attachment Card
                        message.fileData?.let { file ->
                            FileAttachmentBubbleCard(
                                file = file,
                                accentColor = colors.accent,
                                textColor = textColor,
                                secondaryColor = secondaryColor,
                                onOpenMedia = { isVideo -> onOpenMedia(file.url, isVideo, file.name) },
                                onDownload = { onDownloadMedia(file.url, file.name) }
                            )
                        }

                        // 7. Media Image / Video / Audio
                        if (!message.mediaUrl.isNullOrBlank()) {
                            val mUrl = message.mediaUrl
                            when (message.mediaType) {
                                "audio" -> {
                                    VoiceMessageBubblePlayer(
                                        url = mUrl,
                                        durationSec = 0.0,
                                        accentColor = colors.accent,
                                        textColor = textColor,
                                        secondaryColor = secondaryColor
                                    )
                                }
                                "video" -> {
                                    val thumbUrl = remember(mUrl) {
                                        NetworkRepository.getCloudinaryThumbUrl(mUrl, isVideo = true)
                                    }
                                    val playableUrl = remember(mUrl) {
                                        NetworkRepository.getPlayableCloudinaryVideoUrl(mUrl)
                                    }
                                    Box(
                                        modifier = Modifier
                                            .widthIn(min = 180.dp, max = 250.dp)
                                            .heightIn(min = 120.dp, max = 250.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFF0E131D))
                                            .clickable {
                                                onOpenMedia(playableUrl, true, "video_${message.timestamp}.mp4")
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!thumbUrl.isNullOrBlank()) {
                                            val req = remember(thumbUrl, context) {
                                                ImageRequest.Builder(context)
                                                    .data(thumbUrl)
                                                    .size(640, 640)
                                                    .build()
                                            }
                                            AsyncImage(
                                                model = req,
                                                contentDescription = "Video thumbnail",
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier
                                                    .widthIn(max = 250.dp)
                                                    .heightIn(min = 120.dp, max = 250.dp)
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .background(Color.Black.copy(alpha = 0.62f), CircleShape)
                                                .border(1.5.dp, Color.White.copy(alpha = 0.8f), CircleShape),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.PlayArrow,
                                                contentDescription = "Play video",
                                                tint = Color.White,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                        if (thumbUrl.isNullOrBlank()) {
                                            Text(
                                                text = "Video",
                                                color = Color.White.copy(alpha = 0.78f),
                                                fontSize = 11.sp,
                                                modifier = Modifier
                                                    .align(Alignment.BottomStart)
                                                    .padding(8.dp)
                                            )
                                        }
                                    }
                                }
                                else -> {
                                    val req = remember(mUrl, context) {
                                        ImageRequest.Builder(context)
                                            .data(mUrl)
                                            .size(720, 720)
                                            .build()
                                    }
                                    AsyncImage(
                                        model = req,
                                        contentDescription = "Image",
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier
                                            .widthIn(min = 80.dp, max = 250.dp)
                                            .heightIn(min = 70.dp, max = 300.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable {
                                                onOpenMedia(mUrl, false, "image_${message.timestamp}.jpg")
                                            }
                                    )
                                }
                            }
                        }

                        // 8. Metadata row: time + subtle 4dp-rounded "edited" pill after time (no inline eye)
                        Row(
                            modifier = Modifier.align(Alignment.End),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = message.time,
                                color = secondaryColor,
                                fontFamily = LatoFontFamily,
                                fontSize = 11.sp
                            )
                            if (message.edited) {
                                Text(
                                    text = "edited",
                                    color = secondaryColor,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 10.sp,
                                    modifier = Modifier
                                        .background(
                                            color = if (isOwn) Color.White.copy(alpha = 0.16f) else Color.Black.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(4.dp)
                                        )
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    // Overlaid top-right .message__actions floating pill (zero height shift)
                    if (actionsExpanded && !isGhost) {
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 8.dp, y = (-6).dp)
                                .background(Color.Black.copy(alpha = 0.72f), RoundedCornerShape(20.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(20.dp))
                                .padding(horizontal = 4.dp, vertical = 3.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            MessageActionCircle(Icons.Default.AddReaction, "React") { onOpenReactionPicker() }
                            if (copyPayload.isNotBlank()) {
                                MessageActionCircle(Icons.Default.ContentCopy, "Copy") { onCopyText(copyPayload) }
                            }
                            MessageActionCircle(Icons.AutoMirrored.Filled.Reply, "Reply") { onSwipeReply() }
                            if (downloadInfo != null) {
                                MessageActionCircle(Icons.Default.Download, "Download") {
                                    onDownloadMedia(downloadInfo.first, downloadInfo.second)
                                }
                            }
                            if (canSeenBy) {
                                MessageActionCircle(Icons.Default.Visibility, "Seen by") { onOpenSeenBy() }
                            }
                            if (canEdit) {
                                MessageActionCircle(Icons.Default.Edit, "Edit") { onEditMessage() }
                            }
                            if (canDelete) {
                                MessageActionCircle(Icons.Default.Delete, "Delete") { onDeleteMessage() }
                            }
                        }
                    }
                }

                // Overlapping bottom reaction badges (hides count when size == 1)
                if (combinedReactions.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .offset(y = (-6).dp)
                            .padding(horizontal = 8.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        combinedReactions.entries.forEach { (emoji, users) ->
                            if (users.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .betterUiGlass(
                                            shape = RoundedCornerShape(12.dp),
                                            fallbackColor = colors.secondaryBg.copy(alpha = 0.96f),
                                            fallbackBorderColor = colors.border,
                                            role = BetterUiSurfaceRole.SOFT
                                        )
                                        .clickable { onTapReactionChip(emoji) }
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(text = emoji, fontSize = 12.sp)
                                    if (users.size > 1) {
                                        Text(
                                            text = users.size.toString(),
                                            color = colors.textPrimary,
                                            fontFamily = LatoFontFamily,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageActionCircle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.14f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Color.White,
            modifier = Modifier.size(15.dp)
        )
    }
}

@Composable
private fun MessageLinkPreviewCard(
    preview: LinkPreviewData,
    textColor: Color,
    secondaryColor: Color,
    accentColor: Color,
    onOpenUrl: (String) -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .widthIn(max = 300.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
            .clickable { onOpenUrl(preview.url) }
    ) {
        if (preview.image.isNotBlank()) {
            val req = remember(preview.image, context) {
                ImageRequest.Builder(context)
                    .data(preview.image)
                    .size(640, 360)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = preview.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(150.dp)
            )
        }
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (preview.title.isNotBlank()) {
                Text(
                    text = preview.title,
                    color = textColor,
                    fontFamily = LatoFontFamily,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (preview.description.isNotBlank()) {
                Text(
                    text = preview.description,
                    color = secondaryColor,
                    fontFamily = LatoFontFamily,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val domain = preview.siteName.ifBlank {
                runCatching { Uri.parse(preview.url).host.orEmpty() }.getOrDefault("")
            }
            if (domain.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = domain,
                        color = accentColor,
                        fontFamily = LatoFontFamily,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun FileAttachmentBubbleCard(
    file: FileAttachmentData,
    accentColor: Color,
    textColor: Color,
    secondaryColor: Color,
    onOpenMedia: (isVideo: Boolean) -> Unit,
    onDownload: () -> Unit
) {
    val isImage = file.type.startsWith("image/", ignoreCase = true) ||
        file.name.matches(Regex(""".*\.(jpg|jpeg|png|gif|webp|bmp)$""", RegexOption.IGNORE_CASE))
    val isVideo = file.type.startsWith("video/", ignoreCase = true) ||
        file.name.matches(Regex(""".*\.(mp4|webm|ogg|mov|avi|mkv|flv)$""", RegexOption.IGNORE_CASE))
    val isAudio = file.type.startsWith("audio/", ignoreCase = true) ||
        file.name.matches(Regex(""".*\.(mp3|wav|ogg|m4a|aac|flac)$""", RegexOption.IGNORE_CASE))

    val icon = when {
        isImage -> Icons.Default.Image
        isVideo -> Icons.Default.VideoFile
        isAudio -> Icons.Default.AudioFile
        file.name.endsWith(".pdf", true) -> Icons.Default.PictureAsPdf
        file.name.matches(Regex(""".*\.(zip|rar|7z|tar|gz)$""", RegexOption.IGNORE_CASE)) -> Icons.Default.FolderZip
        file.name.matches(Regex(""".*\.(kt|java|js|ts|py|html|css|json|xml)$""", RegexOption.IGNORE_CASE)) -> Icons.Default.Code
        file.name.matches(Regex(""".*\.(doc|docx|txt|md|csv)$""", RegexOption.IGNORE_CASE)) -> Icons.Default.Description
        else -> Icons.AutoMirrored.Filled.InsertDriveFile
    }

    Row(
        modifier = Modifier
            .widthIn(min = 210.dp, max = 285.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.16f), RoundedCornerShape(12.dp))
            .clickable {
                when {
                    isImage -> onOpenMedia(false)
                    isVideo -> onOpenMedia(true)
                    isAudio -> onOpenMedia(false)
                    else -> onDownload()
                }
            }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .background(accentColor, RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = file.name.ifBlank { "Attachment" },
                color = textColor,
                fontFamily = LatoFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = formatFileSize(file.size),
                color = secondaryColor,
                fontFamily = LatoFontFamily,
                fontSize = 11.sp
            )
        }
        Box(
            modifier = Modifier
                .size(30.dp)
                .clip(CircleShape)
                .background(accentColor, CircleShape)
                .clickable(onClick = onDownload),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Download,
                contentDescription = "Download",
                tint = Color.White,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

private object SharedVoiceAudioHost {
    private var activePlayer: ExoPlayer? = null
    private var activeId: String? = null
    private var onDeactivatePrevious: (() -> Unit)? = null

    fun acquire(
        context: android.content.Context,
        id: String,
        url: String,
        onDurationKnown: (Long) -> Unit,
        onEnded: () -> Unit,
        onExternalStop: () -> Unit
    ): ExoPlayer {
        if (activeId == id && activePlayer != null) {
            return activePlayer!!
        }
        releaseCurrent()
        val created = ExoPlayer.Builder(context.applicationContext).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(url)))
            prepare()
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_READY && duration > 0L) {
                        onDurationKnown(duration)
                    }
                    if (playbackState == Player.STATE_ENDED) {
                        seekTo(0L)
                        pause()
                        onEnded()
                    }
                }
            })
        }
        activePlayer = created
        activeId = id
        onDeactivatePrevious = onExternalStop
        return created
    }

    fun isCurrent(id: String): Boolean = activeId == id

    fun getCurrent(): ExoPlayer? = activePlayer

    fun releaseIfOwner(id: String) {
        if (activeId == id) {
            releaseCurrent()
        }
    }

    private fun releaseCurrent() {
        onDeactivatePrevious?.invoke()
        onDeactivatePrevious = null
        activePlayer?.release()
        activePlayer = null
        activeId = null
    }
}

@Composable
private fun VoiceMessageBubblePlayer(
    url: String,
    durationSec: Double,
    accentColor: Color,
    textColor: Color,
    secondaryColor: Color
) {
    val context = LocalContext.current
    val instanceId = remember(url) { "$url#${System.nanoTime()}" }
    var isPlaying by remember { mutableStateOf(false) }
    var totalDurationMs by remember(url, durationSec) {
        mutableLongStateOf((durationSec * 1000).roundToInt().toLong().coerceAtLeast(0L))
    }
    var positionMs by remember(url) { mutableLongStateOf(0L) }

    val bars = remember(url) {
        val seed = url.hashCode()
        FloatArray(40) { idx ->
            val v = abs(((seed * (idx + 7)) xor (idx * 31)) % 100) / 100f
            0.25f + v * 0.72f
        }
    }

    DisposableEffect(instanceId) {
        onDispose {
            SharedVoiceAudioHost.releaseIfOwner(instanceId)
        }
    }

    LaunchedEffect(isPlaying, instanceId) {
        while (isPlaying) {
            val p = if (SharedVoiceAudioHost.isCurrent(instanceId)) SharedVoiceAudioHost.getCurrent() else null
            if (p != null) {
                positionMs = p.currentPosition.coerceAtLeast(0L)
                if (p.duration > 0L) totalDurationMs = p.duration
            } else {
                isPlaying = false
            }
            delay(80L)
        }
    }

    fun togglePlay() {
        val p = SharedVoiceAudioHost.acquire(
            context = context,
            id = instanceId,
            url = url,
            onDurationKnown = { totalDurationMs = it },
            onEnded = {
                isPlaying = false
                positionMs = 0L
            },
            onExternalStop = {
                isPlaying = false
            }
        )
        if (isPlaying) {
            p.pause()
            isPlaying = false
        } else {
            p.play()
            isPlaying = true
        }
    }

    fun seekToFraction(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        val targetMs = (totalDurationMs * clamped).roundToInt().toLong().coerceAtLeast(0L)
        positionMs = targetMs
        if (SharedVoiceAudioHost.isCurrent(instanceId)) {
            SharedVoiceAudioHost.getCurrent()?.seekTo(targetMs)
        }
    }

    fun fmt(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(sec / 60L, sec % 60L)
    }

    val progress = if (totalDurationMs > 0L) (positionMs.toFloat() / totalDurationMs).coerceIn(0f, 1f) else 0f

    Column(
        modifier = Modifier
            .widthIn(min = 210.dp, max = 270.dp)
            .background(Color.Black.copy(alpha = 0.16f), RoundedCornerShape(25.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(accentColor, CircleShape)
                    .clickable { togglePlay() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            // 40-bar waveform
            Canvas(
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .pointerInput(totalDurationMs) {
                        detectTapGestures { offset ->
                            if (size.width > 0) {
                                seekToFraction(offset.x / size.width.toFloat())
                            }
                        }
                    }
            ) {
                val barCount = bars.size
                val slot = size.width / barCount
                val barW = (slot * 0.56f).coerceAtLeast(1.5f)
                for (i in 0 until barCount) {
                    val frac = (i + 0.5f) / barCount
                    val bh = size.height * bars[i]
                    val top = (size.height - bh) * 0.5f
                    drawRoundRect(
                        color = if (frac <= progress) EmeraldProgress else textColor.copy(alpha = 0.42f),
                        topLeft = Offset(i * slot, top),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }
            }

            Text(
                text = if (isPlaying || positionMs > 0L) fmt(positionMs) else fmt(totalDurationMs),
                color = secondaryColor,
                fontFamily = LatoFontFamily,
                fontSize = 11.sp
            )
        }

        // Seekable #34D399 emerald progress bar
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .padding(horizontal = 4.dp)
                .pointerInput(totalDurationMs) {
                    detectTapGestures { offset ->
                        if (size.width > 0) {
                            seekToFraction(offset.x / size.width.toFloat())
                        }
                    }
                }
                .pointerInput(totalDurationMs) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        if (size.width > 0) {
                            seekToFraction(change.position.x / size.width.toFloat())
                        }
                    }
                }
        ) {
            val trackY = size.height * 0.5f
            val trackH = 3.dp.toPx()
            drawRoundRect(
                color = textColor.copy(alpha = 0.22f),
                topLeft = Offset(0f, trackY - trackH * 0.5f),
                size = Size(size.width, trackH),
                cornerRadius = CornerRadius(trackH, trackH)
            )
            val fillW = size.width * progress
            if (fillW > 0f) {
                drawRoundRect(
                    color = EmeraldProgress,
                    topLeft = Offset(0f, trackY - trackH * 0.5f),
                    size = Size(fillW, trackH),
                    cornerRadius = CornerRadius(trackH, trackH)
                )
            }
            drawCircle(
                color = EmeraldProgress,
                radius = 5.dp.toPx(),
                center = Offset(fillW.coerceIn(0f, size.width), trackY)
            )
        }
    }
}

private fun buildHighlightedText(text: String, query: String) = buildAnnotatedString {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) {
        append(text)
        return@buildAnnotatedString
    }
    val lower = text.lowercase()
    val q = trimmed.lowercase()
    var cursor = 0
    while (cursor < text.length) {
        val hit = lower.indexOf(q, cursor)
        if (hit < 0) {
            append(text.substring(cursor))
            break
        }
        if (hit > cursor) {
            append(text.substring(cursor, hit))
        }
        withStyle(SpanStyle(background = Color(0x4D7C3AED), color = Color.White, fontWeight = FontWeight.SemiBold)) {
            append(text.substring(hit, hit + q.length))
        }
        cursor = hit + q.length
    }
}

@Composable
fun MorseKeyboardPanel(
    soundEnabled: Boolean,
    morseBuffer: String,
    currentInputText: String,
    onToggleSound: () -> Unit,
    onDot: () -> Unit,
    onDash: () -> Unit,
    onClearBuffer: () -> Unit,
    onSpaceOrCommit: () -> Unit,
    onBackspace: () -> Unit
) {
    val colors = LocalMessengerColors.current
    val scope = rememberCoroutineScope()
    val decodedLetter = MorseCodeEngine.decode(morseBuffer)
    val suggestions = remember(currentInputText) { MorseCodeEngine.getNextSuggestions(currentInputText) }

    val dotInteraction = remember { MutableInteractionSource() }
    val dashInteraction = remember { MutableInteractionSource() }
    val dotPressed by dotInteraction.collectIsPressedAsState()
    val dashPressed by dashInteraction.collectIsPressedAsState()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .betterUiGlass(
                shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp),
                fallbackColor = colors.menuBg,
                fallbackBorderColor = colors.border,
                role = BetterUiSurfaceRole.INTERFACE
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Two-card status display from morse-keyboard.css
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(colors.inputBg, RoundedCornerShape(10.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "CURRENT BUFFER",
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = if (morseBuffer.isEmpty()) "—" else MorseCodeEngine.formatBufferDisplay(morseBuffer),
                    color = colors.textPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .background(colors.inputBg, RoundedCornerShape(10.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "DECODED LETTER",
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = decodedLetter ?: "—",
                    color = colors.accent,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
            }
        }

        // Next letter suggestions
        if (suggestions.isNotEmpty()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Next:",
                    color = colors.textSecondary,
                    fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.CenterVertically)
                )
                suggestions.forEach { s ->
                    Text(
                        text = s,
                        color = colors.accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .background(colors.accent.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }

        // Large Dot & Dash keys with green active press state
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (dotPressed) colors.success else colors.accent,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable(interactionSource = dotInteraction, indication = null) {
                        MorseCodeEngine.playBeep(scope, 90, enabled = soundEnabled)
                        onDot()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "· DOT",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (dashPressed) colors.success else colors.accent,
                        RoundedCornerShape(12.dp)
                    )
                    .clickable(interactionSource = dashInteraction, indication = null) {
                        MorseCodeEngine.playBeep(scope, 240, enabled = soundEnabled)
                        onDash()
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "− DASH",
                    color = Color.White,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Space / Commit, Backspace, Clear
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1.4f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.inputBg, RoundedCornerShape(10.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .clickable { onSpaceOrCommit() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (morseBuffer.isEmpty()) "Space" else "Commit",
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.inputBg, RoundedCornerShape(10.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .clickable { onBackspace() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Backspace,
                    contentDescription = "Backspace",
                    tint = colors.textPrimary,
                    modifier = Modifier.size(18.dp)
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.danger.copy(alpha = 0.16f), RoundedCornerShape(10.dp))
                    .border(1.dp, colors.danger.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
                    .clickable { onClearBuffer() },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Clear",
                    color = colors.danger,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // Full-width 44.dp sound toggle
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.inputBg, RoundedCornerShape(10.dp))
                .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                .clickable { onToggleSound() },
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                contentDescription = "Sound toggle",
                tint = if (soundEnabled) colors.success else colors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = if (soundEnabled) "Morse Sound: ON" else "Morse Sound: OFF",
                color = colors.textPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun EmojiGifStickerSheet(
    recentReactions: List<String>,
    network: NetworkRepository,
    onSelectEmoji: (String) -> Unit,
    onSelectGifOrSticker: (String) -> Unit,
    onClose: () -> Unit,
    isReactionMode: Boolean = false,
    onShowWarning: ((String) -> Unit)? = null
) {
    val colors = LocalMessengerColors.current
    val context = LocalContext.current

    var activeTab by remember { mutableStateOf("emoji") } // "emoji" | "gifs" | "stickers"
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("recent") }
    var emojis by remember { mutableStateOf<List<EmojiEntry>>(emptyList()) }
    var giphyItems by remember { mutableStateOf<List<GiphyItem>>(emptyList()) }
    var giphyLoading by remember { mutableStateOf(false) }
    var giphyLoadingMore by remember { mutableStateOf(false) }
    var giphyHasMore by remember { mutableStateOf(true) }
    var giphyOffset by remember { mutableIntStateOf(0) }
    val giphyGridState = rememberLazyGridState()

    LaunchedEffect(Unit) {
        emojis = EmojiRepository.loadEmojis(context)
    }

    LaunchedEffect(activeTab, searchQuery) {
        if (activeTab == "emoji" || isReactionMode) return@LaunchedEffect
        giphyLoading = true
        giphyOffset = 0
        giphyHasMore = true
        val fetched = network.fetchGiphy(
            isSticker = activeTab == "stickers",
            query = searchQuery.trim(),
            offset = 0
        )
        giphyItems = fetched
        giphyHasMore = fetched.size >= 18
        giphyLoading = false
    }

    val shouldLoadMoreGiphy by remember {
        derivedStateOf {
            val total = giphyGridState.layoutInfo.totalItemsCount
            val lastVisible = giphyGridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1
            total > 0 && lastVisible >= total - 4
        }
    }

    LaunchedEffect(shouldLoadMoreGiphy, activeTab, searchQuery) {
        if (shouldLoadMoreGiphy && !giphyLoading && !giphyLoadingMore && giphyHasMore && activeTab != "emoji" && !isReactionMode) {
            giphyLoadingMore = true
            val nextOffset = giphyItems.size
            val more = network.fetchGiphy(
                isSticker = activeTab == "stickers",
                query = searchQuery.trim(),
                offset = nextOffset
            )
            if (more.isEmpty()) {
                giphyHasMore = false
            } else {
                giphyItems = (giphyItems + more).distinctBy { it.id }
                giphyOffset = giphyItems.size
            }
            giphyLoadingMore = false
        }
    }

    val filteredEmojis = remember(emojis, selectedCategory, searchQuery, recentReactions) {
        val q = searchQuery.trim().lowercase()
        if (q.isNotEmpty()) {
            emojis.filter {
                it.annotation.lowercase().contains(q) ||
                    it.tags.any { tag -> tag.lowercase().contains(q) } ||
                    it.emoji == q
            }.take(160)
        } else if (selectedCategory == "recent") {
            recentReactions.map { EmojiEntry(it, "recent", it) }
        } else {
            emojis.filter { it.group == selectedCategory }.take(180)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 270.dp, max = 355.dp)
            .betterUiGlass(
                shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
                fallbackColor = colors.menuBg,
                fallbackBorderColor = colors.border,
                role = BetterUiSurfaceRole.INTERFACE
            )
    ) {
        // Search row + Close button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .background(colors.emojiSearchBg, RoundedCornerShape(20.dp))
                    .border(1.dp, colors.border, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "Search",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = when (activeTab) {
                                "gifs" -> "Search GIFs..."
                                "stickers" -> "Search Stickers..."
                                else -> "Search emojis..."
                            },
                            color = colors.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = TextStyle(color = colors.textPrimary, fontSize = 13.sp),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
            IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Close",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Category strip when on Emoji tab
        if (activeTab == "emoji") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                CategoryEmojiTab(
                    icon = "🕒",
                    selected = selectedCategory == "recent",
                    accentColor = colors.accent
                ) { selectedCategory = "recent" }

                EmojiRepository.CATEGORIES.forEach { cat ->
                    CategoryEmojiTab(
                        icon = cat.icon,
                        selected = selectedCategory == cat.id,
                        accentColor = colors.accent
                    ) { selectedCategory = cat.id }
                }
            }
        }

        // Content area
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (activeTab == "emoji") {
                if (filteredEmojis.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = if (selectedCategory == "recent") "No recent emojis yet" else "No emojis found",
                            color = colors.textSecondary,
                            fontSize = 13.sp
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(8),
                        contentPadding = PaddingValues(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredEmojis, key = { "${selectedCategory}_${it.emoji}_${it.annotation}" }) { entry ->
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onSelectEmoji(entry.emoji) },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(text = entry.emoji, fontSize = 22.sp)
                            }
                        }
                    }
                }
            } else if (isReactionMode) {
                Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                    Text(
                        text = "Reaction mode supports only emoji.",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            } else if (giphyLoading && giphyItems.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent, modifier = Modifier.size(28.dp))
                }
            } else if (giphyItems.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (activeTab == "stickers") "No stickers found" else "No GIFs found",
                        color = colors.textSecondary,
                        fontSize = 13.sp
                    )
                }
            } else {
                LazyVerticalGrid(
                    state = giphyGridState,
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(giphyItems, key = { it.id }) { item ->
                        AsyncImage(
                            model = item.previewUrl.ifBlank { item.sendUrl },
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.06f))
                                .clickable { onSelectGifOrSticker(item.sendUrl) }
                        )
                    }
                }
            }
        }

        // Bottom footer: Emoji | GIF | Sticker tabs (#emojiPicker footer)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.14f))
                .border(1.dp, colors.border)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            PickerFooterTab("Emoji", activeTab == "emoji", colors.accent, colors.textSecondary) {
                activeTab = "emoji"
            }
            PickerFooterTab("GIF", activeTab == "gifs", colors.accent, colors.textSecondary) {
                if (isReactionMode) {
                    onShowWarning?.invoke("Reaction mode supports only emoji.")
                } else {
                    activeTab = "gifs"
                }
            }
            PickerFooterTab("Sticker", activeTab == "stickers", colors.accent, colors.textSecondary) {
                if (isReactionMode) {
                    onShowWarning?.invoke("Reaction mode supports only emoji.")
                } else {
                    activeTab = "stickers"
                }
            }
        }
    }
}

@Composable
private fun CategoryEmojiTab(
    icon: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) accentColor.copy(alpha = 0.24f) else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text = icon, fontSize = 16.sp)
    }
}

@Composable
private fun PickerFooterTab(
    label: String,
    selected: Boolean,
    accentColor: Color,
    textSecondary: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) accentColor.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accentColor else textSecondary,
            fontFamily = LatoFontFamily,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
