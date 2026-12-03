package com.bhavishya.messenger.ui.components

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.ClickableText
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AddReaction
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import com.bhavishya.messenger.core.MorseCodeEngine
import com.bhavishya.messenger.data.EmojiCategoryMeta
import com.bhavishya.messenger.data.EmojiRepository
import com.bhavishya.messenger.data.NetworkRepository
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.EmojiEntry
import com.bhavishya.messenger.data.model.GiphyItem
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import com.bhavishya.messenger.ui.theme.LocalMessengerColors
import com.bhavishya.messenger.ui.theme.NightcoreFontFamily
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

fun formatDateSeparator(timestampMs: Long): String {
    val msgCal = Calendar.getInstance().apply { timeInMillis = timestampMs }
    val todayCal = Calendar.getInstance()
    val yestCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }

    fun sameDay(a: Calendar, b: Calendar): Boolean =
        a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR)

    return when {
        sameDay(msgCal, todayCal) -> "Today"
        sameDay(msgCal, yestCal) -> "Yesterday"
        else -> {
            val diffDays = ((todayCal.timeInMillis - msgCal.timeInMillis) / (1000L * 60 * 60 * 24)).toInt()
            when {
                diffDays in 0..6 -> SimpleDateFormat("EEEE", Locale.US).format(Date(timestampMs))
                msgCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) ->
                    SimpleDateFormat("MMMM d", Locale.US).format(Date(timestampMs))
                else -> SimpleDateFormat("MMMM d, yyyy", Locale.US).format(Date(timestampMs))
            }
        }
    }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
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
        Text(
            text = label,
            color = colors.textSecondary,
            fontFamily = LatoFontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(colors.secondaryBg.copy(alpha = 0.85f))
                .border(1.dp, colors.border.copy(alpha = 0.7f), RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@Composable
fun WelcomeSystemCard(text: String) {
    val colors = LocalMessengerColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = colors.textSecondary,
            fontFamily = LatoFontFamily,
            fontSize = 12.sp,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(colors.secondaryBg.copy(alpha = 0.78f))
                .border(1.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
fun UserAvatarView(
    username: String,
    profileImageUrl: String?,
    sizeDp: Int,
    onClick: (() -> Unit)? = null
) {
    val colors = LocalMessengerColors.current
    val initial = username.trim().firstOrNull()?.uppercase() ?: "U"
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(colors.accent)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = initial,
            color = Color.White,
            fontFamily = LatoFontFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (sizeDp * 0.44f).sp
        )
        if (!profileImageUrl.isNullOrBlank()) {
            AsyncImage(
                model = profileImageUrl,
                contentDescription = "$username avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MessageBubbleItem(
    message: ChatMessage,
    isOwn: Boolean,
    isFirstInGroup: Boolean,
    isLastInGroup: Boolean,
    showChannelBadge: Boolean,
    isAdminViewer: Boolean,
    currentUsername: String,
    currentUserId: String,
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
    onTapReactionChip: (emoji: String) -> Unit
) {
    val colors = LocalMessengerColors.current
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current

    var swipeOffsetX by remember { mutableFloatStateOf(0f) }
    var swipeTriggered by remember { mutableStateOf(false) }

    val highlightColor by animateColorAsState(
        targetValue = if (highlighted) colors.accent.copy(alpha = 0.35f) else Color.Transparent,
        animationSpec = tween(400),
        label = "msgHighlight"
    )

    val bubbleShape = if (isOwn) {
        RoundedCornerShape(
            topStart = 18.dp,
            topEnd = if (isFirstInGroup) 4.dp else 18.dp,
            bottomStart = 18.dp,
            bottomEnd = 18.dp
        )
    } else {
        RoundedCornerShape(
            topStart = if (isFirstInGroup) 4.dp else 18.dp,
            topEnd = 18.dp,
            bottomStart = 18.dp,
            bottomEnd = 18.dp
        )
    }

    val bubbleBg = when {
        message.isGhost -> Color(0xFF1A1024).copy(alpha = 0.88f)
        isOwn -> colors.ownMessageBg
        else -> colors.messageBg
    }
    val bubbleTextColor = if (isOwn && !colors.isDark) Color.White else colors.textPrimary
    val bubbleSecondaryTextColor = if (isOwn && !colors.isDark) Color.White.copy(alpha = 0.82f) else colors.textSecondary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(highlightColor, RoundedCornerShape(12.dp))
            .padding(
                top = if (isFirstInGroup) 6.dp else 2.dp,
                bottom = if (isLastInGroup) 4.dp else 1.dp,
                start = 10.dp,
                end = 10.dp
            )
            .offset { IntOffset(swipeOffsetX.roundToInt(), 0) }
            .pointerInput(message.key) {
                detectHorizontalDragGestures(
                    onHorizontalDrag = { _, dragAmount ->
                        if (dragAmount > 0 || swipeOffsetX > 0f) {
                            swipeOffsetX = (swipeOffsetX + dragAmount).coerceIn(0f, 110f)
                            if (swipeOffsetX > 80f && !swipeTriggered) {
                                swipeTriggered = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        }
                    },
                    onDragEnd = {
                        if (swipeTriggered && !message.isGhost) {
                            onSwipeReply()
                        }
                        swipeOffsetX = 0f
                        swipeTriggered = false
                    },
                    onDragCancel = {
                        swipeOffsetX = 0f
                        swipeTriggered = false
                    }
                )
            },
        horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = if (isOwn) Arrangement.End else Arrangement.Start,
            modifier = Modifier.fillMaxWidth()
        ) {
            if (!isOwn) {
                if (isFirstInGroup) {
                    UserAvatarView(username = message.name, profileImageUrl = senderProfileUrl, sizeDp = 30)
                } else {
                    Spacer(Modifier.width(30.dp))
                }
                Spacer(Modifier.width(8.dp))
            }

            Column(
                horizontalAlignment = if (isOwn) Alignment.End else Alignment.Start,
                modifier = Modifier.widthIn(max = 295.dp)
            ) {
                Column(
                    modifier = Modifier
                        .betterUiGlass(
                            shape = bubbleShape,
                            fallbackColor = bubbleBg,
                            fallbackBorderColor = if (message.isGhost) Color(0xFFFF4D8D).copy(alpha = 0.6f) else null
                        )
                        .combinedClickable(
                            onClick = { if (!message.isGhost) onTapMessage() },
                            onLongClick = {
                                if (!message.isGhost) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    onLongPressMessage()
                                }
                            }
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    // Sender Header (only first in group for received messages, or ghost)
                    if ((!isOwn && isFirstInGroup) || message.isGhost) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = message.name,
                                color = if (message.isGhost) Color(0xFFFF4D8D) else colors.accent,
                                fontFamily = if (message.isGhost) NightcoreFontFamily else LatoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = if (message.isGhost) 15.sp else 12.sp
                            )
                            if (showChannelBadge && message.channel != "general") {
                                Text(
                                    text = "CH-${message.channel}",
                                    color = Color.White,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(colors.accent.copy(alpha = 0.85f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    // Reply Quote Block
                    if (message.replyTo != null && message.replyTo.id.isNotBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = if (colors.isDark || isOwn) 0.24f else 0.06f))
                                .clickable { onJumpToMessageId(message.replyTo.id) }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(3.dp)
                                    .height(30.dp)
                                    .clip(CircleShape)
                                    .background(if (isOwn && !colors.isDark) Color.White else colors.accent)
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = message.replyTo.sender,
                                    color = if (isOwn && !colors.isDark) Color.White else colors.accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = LatoFontFamily
                                )
                                Text(
                                    text = message.replyTo.text,
                                    color = bubbleSecondaryTextColor,
                                    fontSize = 12.sp,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    fontFamily = LatoFontFamily
                                )
                            }
                        }
                    }

                    // Voice Message Bubble
                    if (message.voiceMessage != null && message.voiceMessage.url.isNotBlank()) {
                        VoiceMessageBubblePlayer(
                            url = message.voiceMessage.url,
                            durationSec = message.voiceMessage.duration,
                            accentColor = if (isOwn && !colors.isDark) Color.White else colors.accent,
                            textColor = bubbleTextColor,
                            secondaryColor = bubbleSecondaryTextColor
                        )
                    }

                    // Image / Video / Audio Media
                    val mediaUrl = message.mediaUrl
                    val mediaType = message.mediaType
                    if (!mediaUrl.isNullOrBlank() && !mediaType.isNullOrBlank()) {
                        when (mediaType) {
                            "image" -> {
                                AsyncImage(
                                    model = mediaUrl,
                                    contentDescription = "Shared image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(210.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenMedia(mediaUrl, false, "image") }
                                )
                            }
                            "video" -> {
                                val thumb = if (mediaUrl.startsWith("http")) {
                                    NetworkRepository.getCloudinaryThumbUrl(mediaUrl, true)
                                } else mediaUrl
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(200.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color.Black)
                                        .clickable { onOpenMedia(mediaUrl, true, "video") },
                                    contentAlignment = Alignment.Center
                                ) {
                                    AsyncImage(
                                        model = thumb,
                                        contentDescription = "Video thumbnail",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.6f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = "Play video", tint = Color.White, modifier = Modifier.size(30.dp))
                                    }
                                }
                            }
                            "audio" -> {
                                VoiceMessageBubblePlayer(
                                    url = mediaUrl,
                                    durationSec = 0.0,
                                    accentColor = if (isOwn && !colors.isDark) Color.White else colors.accent,
                                    textColor = bubbleTextColor,
                                    secondaryColor = bubbleSecondaryTextColor
                                )
                            }
                        }
                    }

                    // File Attachment Card
                    if (message.fileData != null && message.fileData.url.isNotBlank()) {
                        val f = message.fileData
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = if (colors.isDark || isOwn) 0.2f else 0.07f))
                                .clickable { onDownloadMedia(f.url, f.name.ifBlank { "attachment" }) }
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Description,
                                contentDescription = null,
                                tint = if (isOwn && !colors.isDark) Color.White else colors.accent,
                                modifier = Modifier.size(28.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = f.name,
                                    color = bubbleTextColor,
                                    fontFamily = LatoFontFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = formatFileSize(f.size),
                                    color = bubbleSecondaryTextColor,
                                    fontFamily = LatoFontFamily,
                                    fontSize = 11.sp
                                )
                            }
                            Icon(
                                imageVector = Icons.Default.Download,
                                contentDescription = "Download file",
                                tint = bubbleTextColor,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    // Link Preview Card
                    if (message.linkPreview != null && message.linkPreview.url.isNotBlank()) {
                        val lp = message.linkPreview
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(Color.Black.copy(alpha = if (colors.isDark || isOwn) 0.22f else 0.06f))
                                .border(1.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                .clickable {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(lp.url)))
                                    }
                                }
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            if (lp.image.isNotBlank()) {
                                AsyncImage(
                                    model = lp.image,
                                    contentDescription = lp.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(110.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                )
                            }
                            if (lp.siteName.isNotBlank()) {
                                Text(lp.siteName.uppercase(), color = bubbleSecondaryTextColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                            if (lp.title.isNotBlank()) {
                                Text(lp.title, color = bubbleTextColor, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            if (lp.description.isNotBlank()) {
                                Text(lp.description, color = bubbleSecondaryTextColor, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }

                    // Auto-linked Message Text with Search Term Highlighting
                    if (message.text.isNotBlank()) {
                        LinkedMessageText(
                            text = message.text,
                            textColor = bubbleTextColor,
                            linkColor = if (isOwn && !colors.isDark) Color(0xFFD6E9FF) else Color(0xFF60A5FA),
                            searchQuery = searchQuery,
                            onUrlClick = { url ->
                                val normalized = if (url.startsWith("http", ignoreCase = true)) url else "https://$url"
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(normalized)))
                                }
                            }
                        )
                    }

                    // Time + Edited + Seen indicator footer
                    Row(
                        modifier = Modifier.align(Alignment.End),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (message.edited) {
                            Text(
                                text = "edited",
                                color = bubbleSecondaryTextColor,
                                fontSize = 10.sp,
                                fontStyle = FontStyle.Italic
                            )
                        }
                        Text(
                            text = message.time,
                            color = bubbleSecondaryTextColor,
                            fontSize = 10.sp,
                            fontFamily = LatoFontFamily
                        )
                        if (isOwn && message.seenBy.isNotEmpty() && !message.isGhost) {
                            val seenOthersCount = message.seenBy.values.count { it.name != currentUsername }
                            if (seenOthersCount > 0) {
                                Icon(
                                    imageVector = Icons.Default.Visibility,
                                    contentDescription = "Seen",
                                    tint = if (isOwn && !colors.isDark) Color.White else Color(0xFF60A5FA),
                                    modifier = Modifier
                                        .size(13.dp)
                                        .clickable(onClick = onOpenSeenBy)
                                )
                            }
                        }
                    }
                }

                // Reaction Badges Row + Ghost Reaction
                val effectiveReactions = remember(reactionsMap, ghostReaction) {
                    val m = reactionsMap.toMutableMap()
                    if (!ghostReaction.isNullOrBlank() && !m.containsKey(ghostReaction)) {
                        m[ghostReaction] = listOf("Toroshia:ghost")
                    }
                    m
                }
                if (effectiveReactions.isNotEmpty()) {
                    val selfIdentity = "$currentUsername:$currentUserId"
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        effectiveReactions.forEach { (emoji, users) ->
                            val isMine = users.contains(selfIdentity) || users.any { it.startsWith("$currentUsername:") }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(if (isMine) colors.accent.copy(alpha = 0.28f) else colors.secondaryBg.copy(alpha = 0.9f))
                                    .border(
                                        1.dp,
                                        if (isMine) colors.accent else colors.border,
                                        RoundedCornerShape(999.dp)
                                    )
                                    .clickable { onTapReactionChip(emoji) }
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(emoji, fontSize = 13.sp)
                                Text(
                                    text = users.size.toString(),
                                    color = colors.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // Tap Floating Action Pill (React, Copy, Reply, Download, Seen by, Edit, Delete)
                AnimatedVisibility(visible = actionsExpanded && !message.isGhost) {
                    Row(
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.secondaryBg.copy(alpha = 0.96f))
                            .border(1.dp, colors.border, RoundedCornerShape(999.dp))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ActionPillIcon(Icons.Default.AddReaction, "React", onClick = onLongPressMessage)
                        if (message.text.isNotBlank()) {
                            ActionPillIcon(Icons.Default.ContentCopy, "Copy") { onCopyText(message.text) }
                        }
                        ActionPillIcon(Icons.AutoMirrored.Filled.Reply, "Reply", onClick = onSwipeReply)

                        val dlUrl = message.mediaUrl ?: message.fileData?.url ?: message.voiceMessage?.url
                        val dlName = message.fileData?.name ?: when (message.mediaType) {
                            "image" -> "image_${message.timestamp}.jpg"
                            "video" -> "video_${message.timestamp}.mp4"
                            "audio" -> "audio_${message.timestamp}.m4a"
                            else -> "voice_${message.timestamp}.m4a"
                        }
                        if (!dlUrl.isNullOrBlank()) {
                            ActionPillIcon(Icons.Default.Download, "Download") { onDownloadMedia(dlUrl, dlName) }
                        }

                        if (isOwn) {
                            ActionPillIcon(Icons.Default.Visibility, "Seen by", onClick = onOpenSeenBy)
                        }
                        if ((isOwn || isAdminViewer) && message.text.isNotBlank()) {
                            ActionPillIcon(Icons.Default.Edit, "Edit", onClick = onEditMessage)
                        }
                        if (isOwn || isAdminViewer) {
                            ActionPillIcon(Icons.Default.Delete, "Delete", tint = colors.danger, onClick = onDeleteMessage)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionPillIcon(
    icon: ImageVector,
    label: String,
    tint: Color? = null,
    onClick: () -> Unit
) {
    val colors = LocalMessengerColors.current
    IconButton(onClick = onClick, modifier = Modifier.size(32.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint ?: colors.textPrimary,
            modifier = Modifier.size(17.dp)
        )
    }
}

@Suppress("DEPRECATION")
@Composable
private fun LinkedMessageText(
    text: String,
    textColor: Color,
    linkColor: Color,
    searchQuery: String,
    onUrlClick: (String) -> Unit
) {
    val urlPattern = remember {
        Regex("""((https?://|www\.)[^\s<>"']+)""", RegexOption.IGNORE_CASE)
    }
    val annotated = remember(text, searchQuery, textColor, linkColor) {
        buildAnnotatedString {
            append(text)
            urlPattern.findAll(text).forEach { match ->
                addStyle(
                    style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline),
                    start = match.range.first,
                    end = match.range.last + 1
                )
                addStringAnnotation(
                    tag = "URL",
                    annotation = match.value,
                    start = match.range.first,
                    end = match.range.last + 1
                )
            }
            if (searchQuery.isNotBlank()) {
                var idx = text.indexOf(searchQuery, ignoreCase = true)
                while (idx >= 0) {
                    addStyle(
                        style = SpanStyle(background = Color(0xFFFACC15), color = Color.Black),
                        start = idx,
                        end = idx + searchQuery.length
                    )
                    idx = text.indexOf(searchQuery, idx + searchQuery.length, ignoreCase = true)
                }
            }
        }
    }
    ClickableText(
        text = annotated,
        style = TextStyle(
            color = textColor,
            fontFamily = LatoFontFamily,
            fontSize = 14.5.sp,
            lineHeight = 20.sp
        ),
        onClick = { offset ->
            annotated.getStringAnnotations(tag = "URL", start = offset, end = offset)
                .firstOrNull()?.let { onUrlClick(it.item) }
        }
    )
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
    var isPlaying by remember { mutableStateOf(false) }
    var totalDurationMs by remember(url, durationSec) {
        mutableLongStateOf((durationSec * 1000).roundToInt().toLong().coerceAtLeast(0L))
    }
    var currentPosMs by remember(url) { mutableLongStateOf(0L) }
    var player by remember { mutableStateOf<ExoPlayer?>(null) }

    DisposableEffect(url) {
        onDispose {
            player?.release()
            player = null
        }
    }

    LaunchedEffect(isPlaying) {
        while (isPlaying) {
            val p = player
            if (p != null) {
                currentPosMs = p.currentPosition
                if (p.duration > 0L) totalDurationMs = p.duration
            }
            delay(100L)
        }
    }

    fun togglePlay() {
        val existing = player
        if (existing == null) {
            val created = ExoPlayer.Builder(context).build().apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                prepare()
                addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY && duration > 0L) {
                            totalDurationMs = duration
                        }
                        if (playbackState == Player.STATE_ENDED) {
                            isPlaying = false
                            seekTo(0)
                            currentPosMs = 0L
                        }
                    }

                    override fun onIsPlayingChanged(playing: Boolean) {
                        isPlaying = playing
                    }
                })
                playWhenReady = true
            }
            player = created
        } else {
            if (isPlaying) existing.pause() else existing.play()
        }
    }

    fun fmt(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "${sec / 60}:${(sec % 60).toString().padStart(2, '0')}"
    }

    val frac = if (totalDurationMs > 0L) (currentPosMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) else 0f

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.widthIn(min = 205.dp, max = 250.dp)
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.22f))
                .clickable { togglePlay() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = "Play voice message",
                tint = textColor,
                modifier = Modifier.size(22.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            // 40-bar voice waveform visualization matching login.js
            Canvas(modifier = Modifier.fillMaxWidth().height(24.dp)) {
                val bars = 32
                val barW = size.width / (bars * 1.55f)
                val gap = barW * 0.55f
                val activeCount = (frac * bars).roundToInt()
                for (i in 0 until bars) {
                    val hFrac = (0.3f + 0.65f * abs(sin(i * 0.72f + 0.4f))).coerceIn(0.25f, 1f)
                    val bh = size.height * hFrac
                    val x = i * (barW + gap)
                    val y = (size.height - bh) * 0.5f
                    drawRoundRect(
                        color = if (i <= activeCount && isPlaying || i < activeCount) accentColor else secondaryColor.copy(alpha = 0.42f),
                        topLeft = Offset(x, y),
                        size = Size(barW, bh),
                        cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
                    )
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(if (isPlaying || currentPosMs > 0L) currentPosMs else totalDurationMs), color = secondaryColor, fontSize = 10.sp)
                Icon(Icons.Default.Mic, contentDescription = null, tint = secondaryColor, modifier = Modifier.size(12.dp))
            }
        }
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
    val decodedLetter = MorseCodeEngine.decode(morseBuffer)
    val suggestions = remember(currentInputText) { MorseCodeEngine.getNextSuggestions(currentInputText) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.secondaryBg)
            .border(1.dp, colors.border)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Buffer / Decoded Letter / Next Suggestion / Audio Toggle Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Buffer: ${MorseCodeEngine.formatBufferDisplay(morseBuffer).ifEmpty { "—" }}",
                    color = colors.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    fontFamily = LatoFontFamily
                )
                Text(
                    text = "Letter: ${decodedLetter ?: if (morseBuffer.isEmpty()) "Waiting" else "?"}",
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    fontFamily = LatoFontFamily
                )
            }
            IconButton(onClick = onToggleSound, modifier = Modifier.size(28.dp)) {
                Icon(
                    imageVector = if (soundEnabled) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                    contentDescription = "Toggle Morse sound",
                    tint = if (soundEnabled) colors.success else colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Text(
            text = "Next letter hints: ${suggestions.joinToString("  ")}",
            color = colors.textSecondary,
            fontSize = 11.sp,
            fontFamily = LatoFontFamily
        )

        // Dot & Dash Keys
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(62.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.messageBg)
                    .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                    .clickable(onClick = onDot),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("•", color = colors.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("DOT (.)", color = colors.textSecondary, fontSize = 10.sp)
                }
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(62.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.messageBg)
                    .border(1.dp, colors.border, RoundedCornerShape(14.dp))
                    .clickable(onClick = onDash),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("—", color = colors.textPrimary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("DASH (-)", color = colors.textSecondary, fontSize = 10.sp)
                }
            }
        }

        // CLR / SPACE (Commit letter) / Backspace
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.inputBg)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .clickable(onClick = onClearBuffer),
                contentAlignment = Alignment.Center
            ) {
                Text("CLR", color = colors.textSecondary, fontWeight = FontWeight.Bold, fontSize = 12.sp)
            }
            Box(
                modifier = Modifier
                    .weight(3f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.accent.copy(alpha = 0.22f))
                    .border(1.dp, colors.accent, RoundedCornerShape(10.dp))
                    .clickable(onClick = onSpaceOrCommit),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (morseBuffer.isNotEmpty()) "COMMIT '${decodedLetter ?: "?"}'" else "SPACE",
                    color = colors.textPrimary,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.inputBg)
                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                    .clickable(onClick = onBackspace),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = "Backspace", tint = colors.textPrimary, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
fun EmojiGifStickerSheet(
    recentReactions: List<String>,
    network: NetworkRepository,
    onSelectEmoji: (String) -> Unit,
    onSelectGifOrSticker: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalMessengerColors.current
    val context = LocalContext.current

    var activeTab by remember { mutableStateOf("emoji") } // "emoji" | "gifs" | "stickers"
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("recent") }
    var emojis by remember { mutableStateOf<List<EmojiEntry>>(emptyList()) }
    var giphyItems by remember { mutableStateOf<List<GiphyItem>>(emptyList()) }
    var isLoadingGiphy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        emojis = EmojiRepository.loadEmojis(context)
    }

    LaunchedEffect(activeTab, searchQuery) {
        if (activeTab == "gifs" || activeTab == "stickers") {
            delay(320L)
            isLoadingGiphy = true
            giphyItems = network.fetchGiphy(isSticker = activeTab == "stickers", query = searchQuery, offset = 0)
            isLoadingGiphy = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .height(310.dp)
            .background(colors.secondaryBg)
            .border(1.dp, colors.border)
    ) {
        // Tab header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("emoji" to "Emoji", "gifs" to "GIFs", "stickers" to "Stickers").forEach { (id, title) ->
                    val sel = activeTab == id
                    Text(
                        text = title,
                        color = if (sel) Color.White else colors.textSecondary,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (sel) colors.accent else colors.messageBg)
                            .clickable { activeTab = id }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
            Text(
                text = "Close",
                color = colors.accent,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                modifier = Modifier.clickable(onClick = onClose).padding(6.dp)
            )
        }

        // Search Box
        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = {
                Text(
                    when (activeTab) {
                        "gifs" -> "Search GIFs (Giphy)..."
                        "stickers" -> "Search Stickers (Giphy)..."
                        else -> "Search emojis..."
                    },
                    fontSize = 13.sp
                )
            },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 2.dp)
        )

        if (activeTab == "emoji") {
            if (searchQuery.isBlank()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(EmojiRepository.CATEGORIES) { cat: EmojiCategoryMeta ->
                        val sel = selectedCategory == cat.id
                        Text(
                            text = "${cat.icon} ${cat.label}",
                            fontSize = 12.sp,
                            color = if (sel) Color.White else colors.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (sel) colors.accent else colors.messageBg)
                                .clickable { selectedCategory = cat.id }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            val filteredEmojis = remember(emojis, selectedCategory, searchQuery, recentReactions) {
                if (searchQuery.isNotBlank()) {
                    val q = searchQuery.trim().lowercase()
                    emojis.filter {
                        it.annotation.lowercase().contains(q) || it.tags.any { t -> t.lowercase().contains(q) }
                    }.take(160)
                } else if (selectedCategory == "recent") {
                    recentReactions.map { EmojiEntry(it, "recent", it) }
                } else {
                    emojis.filter { it.group == selectedCategory }.take(200)
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(8),
                contentPadding = PaddingValues(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filteredEmojis) { entry ->
                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onSelectEmoji(entry.emoji) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(entry.emoji, fontSize = 24.sp)
                    }
                }
            }
        } else {
            if (isLoadingGiphy) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accent)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    contentPadding = PaddingValues(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(giphyItems) { item ->
                        AsyncImage(
                            model = item.previewUrl,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.messageBg)
                                .clickable { onSelectGifOrSticker(item.sendUrl) }
                        )
                    }
                }
            }
        }
    }
}
