package com.bhavishya.messenger.ui.editors

import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil3.compose.AsyncImage
import com.bhavishya.messenger.data.NetworkRepository
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import com.bhavishya.messenger.ui.theme.LocalMessengerColors
import kotlin.math.roundToInt

data class ViewerMediaItem(
    val url: String,
    val isVideo: Boolean,
    val fileName: String,
    val senderName: String,
    val time: String
)

internal fun buildGalleryMediaItems(messages: List<ChatMessage>): List<ViewerMediaItem> = buildList {
    val imageFilePattern = Regex("""\.(jpg|jpeg|png|gif|webp|bmp)$""", RegexOption.IGNORE_CASE)
    val videoFilePattern = Regex("""\.(mp4|webm|ogg|ogv|mov|avi|wmv|mkv|flv)$""", RegexOption.IGNORE_CASE)

    messages.filterNot { it.isGhost }.forEach { message ->
        message.fileData?.let { file ->
            val isImage = file.type.startsWith("image/", ignoreCase = true) || imageFilePattern.containsMatchIn(file.name)
            val isVideo = file.type.startsWith("video/", ignoreCase = true) || videoFilePattern.containsMatchIn(file.name)
            if (file.url.isNotBlank() && (isImage || isVideo)) {
                add(
                    ViewerMediaItem(
                        url = file.url,
                        isVideo = isVideo,
                        fileName = file.name,
                        senderName = message.name,
                        time = message.time
                    )
                )
            }
        }

        val mediaType = message.mediaType
        val mediaUrl = message.mediaUrl
        if (!mediaUrl.isNullOrBlank() && (mediaType == "image" || mediaType == "video")) {
            add(
                ViewerMediaItem(
                    url = mediaUrl,
                    isVideo = mediaType == "video",
                    fileName = "${mediaType}_${message.timestamp}",
                    senderName = message.name,
                    time = message.time
                )
            )
        }
    }
}

@Composable
fun MediaGalleryDialog(
    items: List<ViewerMediaItem>,
    onDismiss: () -> Unit,
    onSelectIndex: (Int) -> Unit
) {
    val colors = LocalMessengerColors.current
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            color = colors.secondaryBg,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.headerBg)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Media (${items.size})",
                        color = colors.textPrimary,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close", tint = colors.textPrimary)
                    }
                }

                if (items.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "No images or videos shared in this channel yet.",
                            color = colors.textSecondary,
                            fontFamily = LatoFontFamily,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        contentPadding = PaddingValues(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(items) { index, item ->
                            val thumb = if (item.url.startsWith("http")) {
                                NetworkRepository.getCloudinaryThumbUrl(item.url, item.isVideo)
                            } else item.url
                            Box(
                                modifier = Modifier
                                    .aspectRatio(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (item.isVideo) Color(0xFF0E131D) else colors.messageBg)
                                    .border(1.dp, colors.border, RoundedCornerShape(10.dp))
                                    .clickable { onSelectIndex(index) }
                            ) {
                                if (!thumb.isNullOrBlank()) {
                                    AsyncImage(
                                        model = thumb,
                                        contentDescription = item.fileName,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                if (item.isVideo) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .align(Alignment.Center)
                                            .clip(CircleShape)
                                            .background(Color.Black.copy(alpha = 0.6f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White)
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(Color.Black.copy(alpha = 0.68f))
                                        .padding(horizontal = 5.dp, vertical = 2.dp)
                                ) {
                                    Text(
                                        text = if (item.isVideo) "Video" else "Image",
                                        color = Color.White,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold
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

@Composable
fun FullscreenMediaViewerDialog(
    items: List<ViewerMediaItem>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onDownload: (ViewerMediaItem) -> Unit,
    onEdit: (ViewerMediaItem) -> Unit
) {
    val context = LocalContext.current
    var currentIndex by remember(initialIndex, items.size) {
        mutableIntStateOf(initialIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)))
    }
    val item = items.getOrNull(currentIndex) ?: return

    var scale by remember(currentIndex) { mutableFloatStateOf(1f) }
    var offset by remember(currentIndex) { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var swipeDragAccum by remember(currentIndex) { mutableFloatStateOf(0f) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF07090D))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Content
            if (item.isVideo) {
                val playableUrl = remember(item.url) {
                    NetworkRepository.getPlayableCloudinaryVideoUrl(item.url)
                }
                var videoError by remember(playableUrl) { mutableStateOf(false) }
                val player = remember(playableUrl) {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(MediaItem.fromUri(Uri.parse(playableUrl)))
                        prepare()
                        playWhenReady = true
                    }
                }
                DisposableEffect(playableUrl) {
                    val listener = object : Player.Listener {
                        override fun onPlayerError(error: PlaybackException) {
                            videoError = true
                        }
                    }
                    player.addListener(listener)
                    onDispose {
                        player.removeListener(listener)
                        player.release()
                    }
                }
                if (videoError) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(Icons.Default.VideoFile, contentDescription = null, tint = Color(0xFFA78BFA), modifier = Modifier.size(54.dp))
                        Text(
                            text = item.fileName.ifBlank { "Unsupported video format" },
                            color = Color.White,
                            fontFamily = LatoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        Text(
                            text = "This format cannot be streamed directly on this device.",
                            color = Color.LightGray,
                            fontFamily = LatoFontFamily,
                            fontSize = 13.sp
                        )
                        Button(
                            onClick = { onDownload(item) },
                            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED))
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Download Video", color = Color.White)
                        }
                    }
                } else {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize().padding(vertical = 64.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSizeChanged { viewportSize = it }
                        .pointerInput(currentIndex) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.05f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2f
                                    }
                                }
                            )
                        }
                        .pointerInput(currentIndex, items.size) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                val newScale = (scale * zoom).coerceIn(1f, 4f)
                                scale = newScale
                                if (newScale <= 1.02f) {
                                    offset = Offset.Zero
                                    swipeDragAccum += pan.x
                                    if (swipeDragAccum > 130f && currentIndex > 0) {
                                        swipeDragAccum = 0f
                                        currentIndex -= 1
                                    } else if (swipeDragAccum < -130f && currentIndex < items.lastIndex) {
                                        swipeDragAccum = 0f
                                        currentIndex += 1
                                    }
                                } else {
                                    swipeDragAccum = 0f
                                    val maxX = viewportSize.width * ((newScale - 1f) * 0.5f + 0.25f)
                                    val maxY = viewportSize.height * ((newScale - 1f) * 0.5f + 0.25f)
                                    val candidate = offset + pan
                                    offset = Offset(
                                        candidate.x.coerceIn(-maxX, maxX),
                                        candidate.y.coerceIn(-maxY, maxY)
                                    )
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AsyncImage(
                        model = item.url,
                        contentDescription = item.fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
                }
            }

            // Header bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
                    }
                    Column {
                        Text(
                            text = if (item.isVideo) "Video Viewer (${currentIndex + 1}/${items.size})" else "Image Viewer (${currentIndex + 1}/${items.size})",
                            color = Color.White,
                            fontFamily = LatoFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                        if (item.senderName.isNotBlank()) {
                            Text(
                                text = "${item.senderName} • ${item.time}",
                                color = Color.LightGray,
                                fontFamily = LatoFontFamily,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
                Row {
                    IconButton(onClick = { onDownload(item) }) {
                        Icon(Icons.Default.Download, contentDescription = "Download", tint = Color.White)
                    }
                    IconButton(onClick = { onEdit(item) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Edit", tint = Color.White)
                    }
                }
            }

            // Navigation Arrows if multiple items
            if (currentIndex > 0) {
                IconButton(
                    onClick = { currentIndex -= 1 },
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 8.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous", tint = Color.White)
                }
            }
            if (currentIndex < items.lastIndex) {
                IconButton(
                    onClick = { currentIndex += 1 },
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 8.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.55f))
                ) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next", tint = Color.White)
                }
            }

            // Zoom Pill for Images
            if (!item.isVideo) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 20.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.Black.copy(alpha = 0.7f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(onClick = { scale = (scale - 0.5f).coerceAtLeast(1f); if (scale == 1f) offset = Offset.Zero }) {
                        Icon(Icons.Default.ZoomOut, contentDescription = "Zoom out", tint = Color.White)
                    }
                    Text(
                        text = "${(scale * 100).roundToInt()}%",
                        color = Color.White,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        modifier = Modifier.clickable { scale = 1f; offset = Offset.Zero }
                    )
                    IconButton(onClick = { scale = (scale + 0.5f).coerceAtMost(4f) }) {
                        Icon(Icons.Default.ZoomIn, contentDescription = "Zoom in", tint = Color.White)
                    }
                }
            }
        }
    }
}
