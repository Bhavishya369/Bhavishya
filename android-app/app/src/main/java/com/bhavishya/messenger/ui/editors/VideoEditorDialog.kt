package com.bhavishya.messenger.ui.editors

import android.net.Uri
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.abs

data class VideoEditResult(
    val outputFile: File,
    val isTrimmed: Boolean,
    val isMuted: Boolean
)

@OptIn(UnstableApi::class)
@Composable
fun VideoEditorDialog(
    sourcePathOrUrl: String,
    primaryActionLabel: String,
    onDismiss: () -> Unit,
    onExportComplete: (VideoEditResult) -> Unit
) {
    val context = LocalContext.current

    var durationMs by remember { mutableLongStateOf(0L) }
    var trimStartMs by remember { mutableLongStateOf(0L) }
    var trimEndMs by remember { mutableLongStateOf(0L) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var isMuted by remember { mutableStateOf(true) } // Matches video-editor.js default (muted = true)

    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var statusText by remember { mutableStateOf("Drag edges to trim • Audio muted by default") }

    val mediaUri = remember(sourcePathOrUrl) {
        if (sourcePathOrUrl.startsWith("http", ignoreCase = true) || sourcePathOrUrl.startsWith("content://")) {
            Uri.parse(sourcePathOrUrl)
        } else {
            Uri.fromFile(File(sourcePathOrUrl))
        }
    }

    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(mediaUri))
            prepare()
            volume = 0f
        }
    }

    DisposableEffect(Unit) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY && durationMs == 0L && player.duration > 0L) {
                    durationMs = player.duration
                    trimStartMs = 0L
                    trimEndMs = player.duration
                }
                if (playbackState == Player.STATE_ENDED) {
                    isPlaying = false
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    LaunchedEffect(isPlaying, trimEndMs) {
        while (isPlaying) {
            playheadMs = player.currentPosition
            if (trimEndMs > 0 && playheadMs >= trimEndMs) {
                player.pause()
                player.seekTo(trimStartMs)
                playheadMs = trimStartMs
                isPlaying = false
            }
            delay(50L)
        }
    }

    fun formatSec(ms: Long): String {
        val total = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(total / 60L, total % 60L)
    }

    fun startExport() {
        val totalDur = durationMs.coerceAtLeast(1000L)
        val effEnd = if (trimEndMs > trimStartMs) trimEndMs else totalDur
        val trimmed = trimStartMs > 200L || (totalDur - effEnd) > 200L

        if (!trimmed && !isMuted && !sourcePathOrUrl.startsWith("http") && !sourcePathOrUrl.startsWith("content")) {
            onExportComplete(VideoEditResult(File(sourcePathOrUrl), isTrimmed = false, isMuted = false))
            return
        }

        isExporting = true
        exportProgress = 0f
        statusText = "Processing video with Media3…"

        val outFile = File(context.cacheDir, "edited_video_${System.currentTimeMillis()}.mp4")
        val clippedItem = MediaItem.Builder()
            .setUri(mediaUri)
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder()
                    .setStartPositionMs(trimStartMs)
                    .setEndPositionMs(effEnd)
                    .build()
            )
            .build()

        val edited = EditedMediaItem.Builder(clippedItem)
            .setRemoveAudio(isMuted)
            .build()

        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    isExporting = false
                    onExportComplete(VideoEditResult(outFile, isTrimmed = trimmed, isMuted = isMuted))
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    isExporting = false
                    statusText = "Export failed: ${exportException.message ?: "Error"}"
                }
            })
            .build()

        transformer.start(edited, outFile.absolutePath)

        // Track Media3 Transformer export progress
        android.os.Handler(android.os.Looper.getMainLooper()).let { handler ->
            val holder = ProgressHolder()
            val tick = object : Runnable {
                override fun run() {
                    if (!isExporting) return
                    val state = transformer.getProgress(holder)
                    if (state == Transformer.PROGRESS_STATE_AVAILABLE) {
                        exportProgress = (holder.progress / 100f).coerceIn(0f, 0.99f)
                    }
                    handler.postDelayed(this, 120L)
                }
            }
            handler.postDelayed(tick, 120L)
        }
    }

    Dialog(
        onDismissRequest = { if (!isExporting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !isExporting)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0D0F14))
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize()
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF151821))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(enabled = !isExporting, onClick = onDismiss) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
                        }
                        Column {
                            Text("Edit Video", color = Color.White, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                            Text("Duration ${formatSec(durationMs)}", color = Color.LightGray, fontFamily = LatoFontFamily, fontSize = 11.sp)
                        }
                    }
                    Button(
                        enabled = durationMs > 0L && !isExporting,
                        onClick = {
                            player.pause()
                            startExport()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2563EB)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(primaryActionLabel, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold)
                    }
                }

                // Video Preview Surface (tap toggles play/pause, auto-hides 72dp circle while playing)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(Color.Black)
                        .clickable {
                            if (isPlaying) player.pause() else {
                                if (player.currentPosition < trimStartMs || player.currentPosition >= trimEndMs) {
                                    player.seekTo(trimStartMs)
                                }
                                player.play()
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    AndroidView(
                        factory = { ctx ->
                            PlayerView(ctx).apply {
                                this.player = player
                                useController = false
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (!isPlaying) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.58f))
                                .border(1.5.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.PlayArrow,
                                contentDescription = "Play",
                                tint = Color.White,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }

                    // Bottom-left M:SS / M:SS time counter pill
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.Black.copy(alpha = 0.65f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "${formatSec(playheadMs)} / ${formatSec(durationMs)}",
                            color = Color.White,
                            fontFamily = LatoFontFamily,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

            // CapCut-style Dual-Handle Trim Timeline & Toolbar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF151821))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isExporting) {
                    LinearProgressIndicator(
                        progress = { exportProgress },
                        color = Color(0xFF7C3AED),
                        trackColor = Color(0xFF2D3142),
                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(CircleShape)
                    )
                }

                // Time Readout Row: Start / Selected / End
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Start: ${formatSec(trimStartMs)}", color = Color.LightGray, fontSize = 12.sp, fontFamily = LatoFontFamily)
                    Text(
                        "Selected: ${formatSec((trimEndMs - trimStartMs).coerceAtLeast(0L))}",
                        color = Color(0xFFA78BFA),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = LatoFontFamily
                    )
                    Text("End: ${formatSec(trimEndMs)}", color = Color.LightGray, fontSize = 12.sp, fontFamily = LatoFontFamily)
                }

                // Dual-Handle Trim Track (32dp bar + 22x44dp handles, un-clamped seek)
                val total = durationMs.coerceAtLeast(1L).toFloat()
                var dragHandle by remember { mutableStateOf("none") }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0xFF222634))
                        .pointerInput(durationMs) {
                            detectTapGestures { offset ->
                                val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val seekMs = (frac * total).toLong().coerceIn(0L, durationMs)
                                player.seekTo(seekMs)
                                playheadMs = seekMs
                            }
                        }
                        .pointerInput(durationMs) {
                            detectDragGestures(
                                onDragStart = { start ->
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val lx = (trimStartMs / total) * w
                                    val rx = (trimEndMs / total) * w
                                    dragHandle = when {
                                        abs(start.x - lx) < 56f -> "left"
                                        abs(start.x - rx) < 56f -> "right"
                                        else -> "playhead"
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val w = size.width.toFloat().coerceAtLeast(1f)
                                    val ms = ((change.position.x / w).coerceIn(0f, 1f) * total).toLong()
                                    val minGap = 200L // 0.2s minimum gap
                                    when (dragHandle) {
                                        "left" -> {
                                            trimStartMs = ms.coerceIn(0L, (trimEndMs - minGap).coerceAtLeast(0L))
                                            player.seekTo(trimStartMs)
                                            playheadMs = trimStartMs
                                        }
                                        "right" -> {
                                            trimEndMs = ms.coerceIn((trimStartMs + minGap).coerceAtMost(durationMs), durationMs)
                                            player.seekTo(trimEndMs)
                                            playheadMs = trimEndMs
                                        }
                                        "playhead" -> {
                                            val s = ms.coerceIn(0L, durationMs)
                                            player.seekTo(s)
                                            playheadMs = s
                                        }
                                    }
                                },
                                onDragEnd = { dragHandle = "none" }
                            )
                        }
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val w = size.width
                        val h = size.height
                        val trackH = 32.dp.toPx().coerceAtMost(h)
                        val trackTop = (h - trackH) * 0.5f
                        val startX = (trimStartMs / total) * w
                        val endX = (trimEndMs / total) * w
                        val playX = (playheadMs / total) * w

                        // Inactive outside areas
                        drawRect(Color.Black.copy(alpha = 0.55f), Offset(0f, trackTop), Size(startX, trackH))
                        drawRect(Color.Black.copy(alpha = 0.55f), Offset(endX, trackTop), Size((w - endX).coerceAtLeast(0f), trackH))

                        // Active Blue Range Frame
                        drawRoundRect(
                            color = Color(0xFF3B82F6),
                            topLeft = Offset(startX, trackTop),
                            size = Size((endX - startX).coerceAtLeast(4f), trackH),
                            cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 2.5.dp.toPx())
                        )

                        // Left & Right 22x44dp Grab Handles with grip lines
                        val handleW = 22.dp.toPx()
                        val handleH = 44.dp.toPx().coerceAtMost(h)
                        val handleTop = (h - handleH) * 0.5f
                        val leftHandleX = (startX - handleW * 0.5f).coerceIn(0f, (w - handleW).coerceAtLeast(0f))
                        val rightHandleX = (endX - handleW * 0.5f).coerceIn(0f, (w - handleW).coerceAtLeast(0f))
                        drawRoundRect(
                            color = Color(0xFF3B82F6),
                            topLeft = Offset(leftHandleX, handleTop),
                            size = Size(handleW, handleH),
                            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(leftHandleX + handleW * 0.5f, handleTop + 10.dp.toPx()),
                            end = Offset(leftHandleX + handleW * 0.5f, handleTop + handleH - 10.dp.toPx()),
                            strokeWidth = 2.dp.toPx()
                        )
                        drawRoundRect(
                            color = Color(0xFF3B82F6),
                            topLeft = Offset(rightHandleX, handleTop),
                            size = Size(handleW, handleH),
                            cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                        )
                        drawLine(
                            color = Color.White,
                            start = Offset(rightHandleX + handleW * 0.5f, handleTop + 10.dp.toPx()),
                            end = Offset(rightHandleX + handleW * 0.5f, handleTop + handleH - 10.dp.toPx()),
                            strokeWidth = 2.dp.toPx()
                        )

                        // Playhead Line
                        drawLine(
                            color = Color.White,
                            start = Offset(playX, 0f),
                            end = Offset(playX, h),
                            strokeWidth = 2.5.dp.toPx()
                        )
                    }
                }

                // Toolbar Buttons: Preview / Audio (green when on) / Reset (keeps mute state)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = {
                            player.seekTo(trimStartMs)
                            player.play()
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Preview", color = Color.White, fontSize = 12.sp)
                    }
                    Button(
                        enabled = !isExporting,
                        onClick = {
                            isMuted = !isMuted
                            player.volume = if (isMuted) 0f else 1f
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isMuted) Color(0xFF374151) else Color(0xFF10B981)
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isMuted) "Muted" else "Audio on", color = Color.White, fontSize = 12.sp)
                    }
                    OutlinedButton(
                        enabled = !isExporting,
                        onClick = {
                            trimStartMs = 0L
                            trimEndMs = durationMs
                            player.seekTo(0L)
                            playheadMs = 0L
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Reset", color = Color.White, fontSize = 12.sp)
                    }
                }

                Text(
                    text = statusText,
                    color = Color.Gray,
                    fontSize = 11.sp,
                    fontFamily = LatoFontFamily
                )
            }
            }

            if (isExporting) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.6f)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(min = 240.dp, max = 300.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF151821))
                            .border(1.dp, Color(0xFF2D3142), RoundedCornerShape(16.dp))
                            .padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = Color(0xFF3B82F6))
                        Text("Processing video...", color = Color.White, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        LinearProgressIndicator(
                            progress = { exportProgress.coerceIn(0f, 1f) },
                            color = Color(0xFF3B82F6),
                            trackColor = Color(0xFF2D3142),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}
