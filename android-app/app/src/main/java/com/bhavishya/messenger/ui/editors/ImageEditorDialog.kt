package com.bhavishya.messenger.ui.editors

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.URL
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

enum class ImageEditorTool { BRUSH, TEXT, ERASER, CROP }

private data class EditorStroke(
    val points: List<Offset>, // normalized 0..1 relative to image rect
    val color: Color,
    val widthRatio: Float,
    val isEraser: Boolean = false
)

private data class EditorTextAnnotation(
    val id: Long = System.nanoTime(),
    val text: String,
    val pos: Offset, // normalized 0..1
    val color: Color,
    val sizeRatio: Float
)

private data class EditorSnapshot(
    val bitmap: Bitmap,
    val strokes: List<EditorStroke>,
    val texts: List<EditorTextAnnotation>
)

@Composable
fun ImageEditorDialog(
    sourcePathOrUrl: String,
    primaryActionLabel: String,
    onDismiss: () -> Unit,
    onSaveFile: (File) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val textMeasurer = rememberTextMeasurer()

    var baseBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var isSaving by remember { mutableStateOf(false) }

    var activeTool by remember { mutableStateOf(ImageEditorTool.BRUSH) }
    var selectedColor by remember { mutableStateOf(Color(0xFFFF3B30)) }
    var brushSize by remember { mutableFloatStateOf(5f) }
    var textDraft by remember { mutableStateOf("") }
    var showColorPicker by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }

    val strokes = remember { mutableStateListOf<EditorStroke>() }
    val texts = remember { mutableStateListOf<EditorTextAnnotation>() }
    val activeStrokePoints = remember { mutableStateListOf<Offset>() }
    val undoStack = remember { mutableStateListOf<EditorSnapshot>() }
    var draggingTextIndex by remember { mutableIntStateOf(-1) }
    var selectedTextIndex by remember { mutableIntStateOf(-1) }

    // Normalized crop rect (0..1)
    var cropRect by remember { mutableStateOf(Rect(0.1f, 0.1f, 0.9f, 0.9f)) }
    var dragCropMode by remember { mutableStateOf("none") } // "tl", "tr", "bl", "br", "move"

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }

    LaunchedEffect(sourcePathOrUrl) {
        isLoading = true
        loadError = null
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                if (sourcePathOrUrl.startsWith("http", ignoreCase = true)) {
                    URL(sourcePathOrUrl).openStream().use { BitmapFactory.decodeStream(it) }
                } else {
                    BitmapFactory.decodeFile(sourcePathOrUrl)
                }
            }.getOrNull()
        }
        if (loaded == null) {
            loadError = "Unable to load image for editing."
        } else {
            baseBitmap = loaded
        }
        isLoading = false
    }

    fun pushUndoSnapshot() {
        val bmp = baseBitmap ?: return
        if (undoStack.size >= 30) undoStack.removeAt(0)
        undoStack.add(
            EditorSnapshot(
                bitmap = bmp,
                strokes = strokes.toList(),
                texts = texts.toList()
            )
        )
    }

    fun computeImageDisplayRect(bmp: Bitmap, cw: Float, ch: Float): Rect {
        if (cw <= 0f || ch <= 0f) return Rect.Zero
        val imgAspect = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
        val boxAspect = cw / ch
        val dw: Float
        val dh: Float
        if (imgAspect > boxAspect) {
            dw = cw
            dh = cw / imgAspect
        } else {
            dh = ch
            dw = ch * imgAspect
        }
        val left = (cw - dw) * 0.5f
        val top = (ch - dh) * 0.5f
        return Rect(left, top, left + dw, top + dh)
    }

    fun toNormalized(pt: Offset, imgRect: Rect): Offset {
        if (imgRect.width <= 0f || imgRect.height <= 0f) return Offset(0.5f, 0.5f)
        return Offset(
            ((pt.x - imgRect.left) / imgRect.width).coerceIn(0f, 1f),
            ((pt.y - imgRect.top) / imgRect.height).coerceIn(0f, 1f)
        )
    }

    fun fromNormalized(norm: Offset, imgRect: Rect): Offset {
        return Offset(
            imgRect.left + norm.x * imgRect.width,
            imgRect.top + norm.y * imgRect.height
        )
    }

    fun renderFinalBitmap(bmp: Bitmap): Bitmap {
        val out = bmp.copy(Bitmap.Config.ARGB_8888, true)
        val outCanvas = Canvas(out)
        val w = out.width.toFloat()
        val h = out.height.toFloat()
        val refDim = min(w, h)

        val strokeLayer = Bitmap.createBitmap(out.width.coerceAtLeast(1), out.height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val strokeCanvas = Canvas(strokeLayer)
        val clearXfer = PorterDuffXfermode(PorterDuff.Mode.CLEAR)

        strokes.forEach { st ->
            if (st.points.isEmpty()) return@forEach
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (st.isEraser) android.graphics.Color.TRANSPARENT else st.color.toArgb()
                if (st.isEraser) xfermode = clearXfer
                style = Paint.Style.STROKE
                strokeWidth = st.widthRatio * refDim
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val p = android.graphics.Path()
            val first = Offset(st.points.first().x * w, st.points.first().y * h)
            p.moveTo(first.x, first.y)
            for (i in 1 until st.points.size) {
                val cur = st.points[i]
                p.lineTo(cur.x * w, cur.y * h)
            }
            if (st.points.size == 1) {
                p.lineTo(first.x + 0.5f, first.y)
            }
            strokeCanvas.drawPath(p, paint)
        }
        outCanvas.drawBitmap(strokeLayer, 0f, 0f, null)

        texts.forEach { t ->
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = t.color.toArgb()
                textSize = t.sizeRatio * refDim
                textAlign = Paint.Align.CENTER
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            outCanvas.drawText(t.text, t.pos.x * w, t.pos.y * h, paint)
        }
        return out
    }

    fun applyCrop() {
        val bmp = baseBitmap ?: return
        pushUndoSnapshot()
        val composed = renderFinalBitmap(bmp)
        val sx = (cropRect.left * composed.width).roundToInt().coerceIn(0, composed.width - 2)
        val sy = (cropRect.top * composed.height).roundToInt().coerceIn(0, composed.height - 2)
        val sw = ((cropRect.right - cropRect.left) * composed.width).roundToInt().coerceIn(2, composed.width - sx)
        val sh = ((cropRect.bottom - cropRect.top) * composed.height).roundToInt().coerceIn(2, composed.height - sy)
        baseBitmap = Bitmap.createBitmap(composed, sx, sy, sw, sh)
        strokes.clear()
        texts.clear()
        cropRect = Rect(0.1f, 0.1f, 0.9f, 0.9f)
        activeTool = ImageEditorTool.BRUSH
    }

    fun addTextAnnotation(normPos: Offset = Offset(0.5f, 0.5f)) {
        val label = textDraft.trim()
        if (label.isEmpty()) return
        pushUndoSnapshot()
        texts.add(
            EditorTextAnnotation(
                text = label,
                pos = normPos,
                color = selectedColor,
                sizeRatio = ((brushSize * 2.2f).coerceIn(16f, 84f)) / 600f
            )
        )
        textDraft = ""
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0D0F14))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF151821))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel", tint = Color.White)
                    }
                    Text(
                        text = "Image Editor",
                        color = Color.White,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(
                        enabled = undoStack.isNotEmpty(),
                        onClick = {
                            val snap = undoStack.removeAt(undoStack.lastIndex)
                            baseBitmap = snap.bitmap
                            strokes.clear(); strokes.addAll(snap.strokes)
                            texts.clear(); texts.addAll(snap.texts)
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.Undo,
                            contentDescription = "Undo",
                            tint = if (undoStack.isNotEmpty()) Color.White else Color.Gray
                        )
                    }
                    IconButton(
                        enabled = strokes.isNotEmpty() || texts.isNotEmpty(),
                        onClick = { showClearConfirm = true }
                    ) {
                        Icon(Icons.Default.DeleteSweep, contentDescription = "Clear", tint = Color.White)
                    }
                    Button(
                        enabled = baseBitmap != null && !isSaving,
                        onClick = {
                            val bmp = baseBitmap ?: return@Button
                            scope.launch {
                                isSaving = true
                                val outFile = withContext(Dispatchers.IO) {
                                    val rendered = renderFinalBitmap(bmp)
                                    val f = File(context.cacheDir, "edited_image_${System.currentTimeMillis()}.png")
                                    FileOutputStream(f).use { fos ->
                                        rendered.compress(Bitmap.CompressFormat.PNG, 95, fos)
                                    }
                                    f
                                }
                                isSaving = false
                                onSaveFile(outFile)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED)),
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                        } else {
                            Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(primaryActionLabel, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Canvas Workspace (#1B2436 -> #0B0F18 + #editorStatus pill)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xFF1B2436), Color(0xFF0B0F18))))
                    .onSizeChanged { canvasSize = it },
                contentAlignment = Alignment.Center
            ) {
                when {
                    isLoading -> CircularProgressIndicator(color = Color(0xFF7C3AED))
                    loadError != null -> Text(loadError!!, color = Color(0xFFEF4444), fontFamily = LatoFontFamily)
                    baseBitmap != null -> {
                        val bmp = baseBitmap!!
                        val imgRect = computeImageDisplayRect(bmp, canvasSize.width.toFloat(), canvasSize.height.toFloat())
                        val minCanvasDim = min(imgRect.width, imgRect.height).coerceAtLeast(1f)

                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .pointerInput(activeTool, bmp, selectedColor, brushSize) {
                                    detectTapGestures { tapOffset ->
                                        val rect = computeImageDisplayRect(bmp, size.width.toFloat(), size.height.toFloat())
                                        if (!rect.contains(tapOffset)) return@detectTapGestures
                                        val norm = toNormalized(tapOffset, rect)
                                        when (activeTool) {
                                            ImageEditorTool.BRUSH -> {
                                                pushUndoSnapshot()
                                                strokes.add(
                                                    EditorStroke(
                                                        points = listOf(norm, Offset((norm.x + 0.001f).coerceAtMost(1f), norm.y)),
                                                        color = selectedColor,
                                                        widthRatio = brushSize / 600f,
                                                        isEraser = false
                                                    )
                                                )
                                            }
                                            ImageEditorTool.TEXT -> {
                                                val hitIdx = texts.indexOfLast { hypot(it.pos, norm) < 0.12f }
                                                if (hitIdx >= 0) {
                                                    selectedTextIndex = hitIdx
                                                } else if (textDraft.isNotBlank()) {
                                                    addTextAnnotation(norm)
                                                    selectedTextIndex = texts.lastIndex
                                                }
                                            }
                                            ImageEditorTool.ERASER -> {
                                                pushUndoSnapshot()
                                                val threshold = (brushSize * 1.4f) / min(rect.width, rect.height)
                                                texts.removeAll { hypot(it.pos, norm) < threshold * 2.2f }
                                                strokes.add(
                                                    EditorStroke(
                                                        points = listOf(norm, Offset((norm.x + 0.001f).coerceAtMost(1f), norm.y)),
                                                        color = Color.Transparent,
                                                        widthRatio = (brushSize * 1.3f) / 600f,
                                                        isEraser = true
                                                    )
                                                )
                                            }
                                            else -> Unit
                                        }
                                    }
                                }
                                .pointerInput(activeTool, bmp, selectedColor, brushSize) {
                                    detectDragGestures(
                                        onDragStart = { startOffset ->
                                            val rect = computeImageDisplayRect(bmp, size.width.toFloat(), size.height.toFloat())
                                            val norm = toNormalized(startOffset, rect)
                                            when (activeTool) {
                                                ImageEditorTool.BRUSH, ImageEditorTool.ERASER -> {
                                                    pushUndoSnapshot()
                                                    activeStrokePoints.clear()
                                                    activeStrokePoints.add(norm)
                                                }
                                                ImageEditorTool.TEXT -> {
                                                    draggingTextIndex = texts.indexOfLast { hypot(it.pos, norm) < 0.14f }
                                                    selectedTextIndex = draggingTextIndex
                                                    if (draggingTextIndex >= 0) pushUndoSnapshot()
                                                }
                                                ImageEditorTool.CROP -> {
                                                    val cornerTol = 0.07f
                                                    dragCropMode = when {
                                                        abs(norm.x - cropRect.left) < cornerTol && abs(norm.y - cropRect.top) < cornerTol -> "tl"
                                                        abs(norm.x - cropRect.right) < cornerTol && abs(norm.y - cropRect.top) < cornerTol -> "tr"
                                                        abs(norm.x - cropRect.left) < cornerTol && abs(norm.y - cropRect.bottom) < cornerTol -> "bl"
                                                        abs(norm.x - cropRect.right) < cornerTol && abs(norm.y - cropRect.bottom) < cornerTol -> "br"
                                                        cropRect.contains(norm) -> "move"
                                                        else -> "none"
                                                    }
                                                }
                                            }
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            val rect = computeImageDisplayRect(bmp, size.width.toFloat(), size.height.toFloat())
                                            val norm = toNormalized(change.position, rect)
                                            val dx = dragAmount.x / rect.width.coerceAtLeast(1f)
                                            val dy = dragAmount.y / rect.height.coerceAtLeast(1f)
                                            when (activeTool) {
                                                ImageEditorTool.BRUSH, ImageEditorTool.ERASER -> activeStrokePoints.add(norm)
                                                ImageEditorTool.TEXT -> {
                                                    if (draggingTextIndex in texts.indices) {
                                                        val cur = texts[draggingTextIndex]
                                                        texts[draggingTextIndex] = cur.copy(
                                                            pos = Offset(
                                                                (cur.pos.x + dx).coerceIn(0.02f, 0.95f),
                                                                (cur.pos.y + dy).coerceIn(0.05f, 0.98f)
                                                            )
                                                        )
                                                    }
                                                }
                                                ImageEditorTool.CROP -> {
                                                    val minSpan = 0.1f
                                                    cropRect = when (dragCropMode) {
                                                        "tl" -> cropRect.copy(
                                                            left = norm.x.coerceIn(0f, cropRect.right - minSpan),
                                                            top = norm.y.coerceIn(0f, cropRect.bottom - minSpan)
                                                        )
                                                        "tr" -> cropRect.copy(
                                                            right = norm.x.coerceIn(cropRect.left + minSpan, 1f),
                                                            top = norm.y.coerceIn(0f, cropRect.bottom - minSpan)
                                                        )
                                                        "bl" -> cropRect.copy(
                                                            left = norm.x.coerceIn(0f, cropRect.right - minSpan),
                                                            bottom = norm.y.coerceIn(cropRect.top + minSpan, 1f)
                                                        )
                                                        "br" -> cropRect.copy(
                                                            right = norm.x.coerceIn(cropRect.left + minSpan, 1f),
                                                            bottom = norm.y.coerceIn(cropRect.top + minSpan, 1f)
                                                        )
                                                        "move" -> {
                                                            val cw = cropRect.width
                                                            val ch = cropRect.height
                                                            val nl = (cropRect.left + dx).coerceIn(0f, 1f - cw)
                                                            val nt = (cropRect.top + dy).coerceIn(0f, 1f - ch)
                                                            Rect(nl, nt, nl + cw, nt + ch)
                                                        }
                                                        else -> cropRect
                                                    }
                                                }
                                            }
                                        },
                                        onDragEnd = {
                                            if ((activeTool == ImageEditorTool.BRUSH || activeTool == ImageEditorTool.ERASER) && activeStrokePoints.size >= 2) {
                                                strokes.add(
                                                    EditorStroke(
                                                        points = activeStrokePoints.toList(),
                                                        color = if (activeTool == ImageEditorTool.ERASER) Color.Transparent else selectedColor,
                                                        widthRatio = if (activeTool == ImageEditorTool.ERASER) (brushSize * 1.3f) / 600f else brushSize / 600f,
                                                        isEraser = activeTool == ImageEditorTool.ERASER
                                                    )
                                                )
                                            }
                                            activeStrokePoints.clear()
                                            draggingTextIndex = -1
                                            dragCropMode = "none"
                                        }
                                    )
                                }
                        ) {
                            // Checkerboard behind image rect for transparent areas
                            val tilePx = 14.dp.toPx()
                            val cols = ((imgRect.width / tilePx).toInt() + 1).coerceAtMost(80)
                            val rows = ((imgRect.height / tilePx).toInt() + 1).coerceAtMost(80)
                            for (r in 0 until rows) {
                                for (c in 0 until cols) {
                                    val tx = imgRect.left + c * tilePx
                                    val ty = imgRect.top + r * tilePx
                                    val tw = min(tilePx, imgRect.right - tx)
                                    val th = min(tilePx, imgRect.bottom - ty)
                                    if (tw > 0f && th > 0f) {
                                        drawRect(
                                            color = if ((r + c) % 2 == 0) Color(0xFF232836) else Color(0xFF1A1E2A),
                                            topLeft = Offset(tx, ty),
                                            size = Size(tw, th)
                                        )
                                    }
                                }
                            }

                            drawImage(
                                image = bmp.asImageBitmap(),
                                dstOffset = IntOffset(imgRect.left.roundToInt(), imgRect.top.roundToInt()),
                                dstSize = IntSize(imgRect.width.roundToInt().coerceAtLeast(1), imgRect.height.roundToInt().coerceAtLeast(1))
                            )

                            val allStrokes = if (activeStrokePoints.size >= 2) {
                                val isEr = activeTool == ImageEditorTool.ERASER
                                strokes + EditorStroke(
                                    points = activeStrokePoints,
                                    color = if (isEr) Color.Transparent else selectedColor,
                                    widthRatio = if (isEr) (brushSize * 1.3f) / 600f else brushSize / 600f,
                                    isEraser = isEr
                                )
                            } else strokes

                            // Isolated saveLayer so Eraser uses BlendMode.Clear without punching through image
                            drawIntoCanvas { canvas ->
                                canvas.saveLayer(imgRect, androidx.compose.ui.graphics.Paint())
                                allStrokes.forEach { st ->
                                    if (st.points.isEmpty()) return@forEach
                                    val path = Path()
                                    val p0 = fromNormalized(st.points.first(), imgRect)
                                    path.moveTo(p0.x, p0.y)
                                    for (i in 1 until st.points.size) {
                                        val p = fromNormalized(st.points[i], imgRect)
                                        path.lineTo(p.x, p.y)
                                    }
                                    drawPath(
                                        path = path,
                                        color = if (st.isEraser) Color.Black else st.color,
                                        blendMode = if (st.isEraser) BlendMode.Clear else BlendMode.SrcOver,
                                        style = Stroke(
                                            width = st.widthRatio * minCanvasDim,
                                            cap = StrokeCap.Round,
                                            join = StrokeJoin.Round
                                        )
                                    )
                                }
                                canvas.restore()
                            }

                            texts.forEachIndexed { idx, t ->
                                val pos = fromNormalized(t.pos, imgRect)
                                val spVal = ((t.sizeRatio * minCanvasDim) / density).coerceIn(12f, 64f).sp
                                val layout = textMeasurer.measure(
                                    text = t.text,
                                    style = TextStyle(color = t.color, fontSize = spVal, fontWeight = FontWeight.Bold)
                                )
                                val topLeft = Offset(pos.x - layout.size.width * 0.5f, pos.y - layout.size.height * 0.5f)
                                drawText(textLayoutResult = layout, topLeft = topLeft)
                                if (activeTool == ImageEditorTool.TEXT && idx == selectedTextIndex) {
                                    drawRect(
                                        color = Color(0xFF3B82F6),
                                        topLeft = Offset(topLeft.x - 6.dp.toPx(), topLeft.y - 4.dp.toPx()),
                                        size = Size(layout.size.width + 12.dp.toPx(), layout.size.height + 8.dp.toPx()),
                                        style = Stroke(
                                            width = 1.5.dp.toPx(),
                                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                                        )
                                    )
                                }
                            }

                            if (activeTool == ImageEditorTool.CROP) {
                                val crLeft = imgRect.left + cropRect.left * imgRect.width
                                val crTop = imgRect.top + cropRect.top * imgRect.height
                                val crRight = imgRect.left + cropRect.right * imgRect.width
                                val crBottom = imgRect.top + cropRect.bottom * imgRect.height
                                val dim = Color.Black.copy(alpha = 0.55f)

                                // Dimmed regions outside crop rect
                                drawRect(dim, Offset(imgRect.left, imgRect.top), Size(imgRect.width, crTop - imgRect.top))
                                drawRect(dim, Offset(imgRect.left, crBottom), Size(imgRect.width, imgRect.bottom - crBottom))
                                drawRect(dim, Offset(imgRect.left, crTop), Size(crLeft - imgRect.left, crBottom - crTop))
                                drawRect(dim, Offset(crRight, crTop), Size(imgRect.right - crRight, crBottom - crTop))

                                // Dashed border
                                drawRect(
                                    color = Color.White,
                                    topLeft = Offset(crLeft, crTop),
                                    size = Size(crRight - crLeft, crBottom - crTop),
                                    style = Stroke(
                                        width = 2.dp.toPx(),
                                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                                    )
                                )

                                // 4 Corner Handles
                                listOf(
                                    Offset(crLeft, crTop),
                                    Offset(crRight, crTop),
                                    Offset(crLeft, crBottom),
                                    Offset(crRight, crBottom)
                                ).forEach { corner ->
                                    drawCircle(color = Color(0xFF7C3AED), radius = 9.dp.toPx(), center = corner)
                                    drawCircle(color = Color.White, radius = 9.dp.toPx(), center = corner, style = Stroke(2.dp.toPx()))
                                }
                            }
                        }

                        // Top #editorStatus pill
                        val statusLabel = when (activeTool) {
                            ImageEditorTool.BRUSH -> "Brush • ${brushSize.roundToInt()}px"
                            ImageEditorTool.ERASER -> "Eraser • Drag over strokes"
                            ImageEditorTool.TEXT -> "Text • Tap canvas or drag"
                            ImageEditorTool.CROP -> "Crop • Drag handles then Apply"
                        }
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 10.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(Color.Black.copy(alpha = 0.62f))
                                .padding(horizontal = 14.dp, vertical = 5.dp)
                        ) {
                            Text(statusLabel, color = Color.White, fontFamily = LatoFontFamily, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        }

                        if (activeTool == ImageEditorTool.CROP) {
                            Button(
                                onClick = { applyCrop() },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF10B981)),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 16.dp)
                            ) {
                                Text("Apply Crop", color = Color.White, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            // Bottom Controls Panel
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF151821))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (activeTool == ImageEditorTool.TEXT) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = textDraft,
                            onValueChange = { textDraft = it },
                            placeholder = { Text("Type text (tap image or press Add)", fontSize = 13.sp) },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontSize = 14.sp),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { addTextAnnotation() }) {
                            Text("Add", color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold)
                        }
                    }
                }

                // Color Swatches & Size Slider
                val palette = listOf(
                    Color(0xFFFF3B30), Color(0xFFFFFFFF), Color(0xFF000000),
                    Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF0A84FF),
                    Color(0xFF7C3AED), Color(0xFFFF2D55)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        palette.forEach { c ->
                            Box(
                                modifier = Modifier
                                    .size(26.dp)
                                    .clip(CircleShape)
                                    .background(c)
                                    .border(
                                        width = if (selectedColor == c) 2.5.dp else 1.dp,
                                        color = if (selectedColor == c) Color(0xFFA78BFA) else Color.White.copy(alpha = 0.35f),
                                        shape = CircleShape
                                    )
                                    .clickable { selectedColor = c }
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.sweepGradient(
                                        listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red)
                                    )
                                )
                                .border(1.5.dp, Color.White.copy(alpha = 0.7f), CircleShape)
                                .clickable { showColorPicker = true },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.Palette, contentDescription = "Custom color", tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("${brushSize.roundToInt()}px", color = Color.LightGray, fontSize = 12.sp)
                }

                Slider(
                    value = brushSize,
                    onValueChange = { brushSize = it },
                    valueRange = 1f..50f,
                    colors = SliderDefaults.colors(
                        thumbColor = Color(0xFF7C3AED),
                        activeTrackColor = Color(0xFF7C3AED)
                    ),
                    modifier = Modifier.height(28.dp)
                )

                // Tool Switcher Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    EditorToolChip("Brush", Icons.Default.Brush, activeTool == ImageEditorTool.BRUSH) {
                        activeTool = ImageEditorTool.BRUSH
                    }
                    EditorToolChip("Text", Icons.Default.TextFields, activeTool == ImageEditorTool.TEXT) {
                        activeTool = ImageEditorTool.TEXT
                    }
                    EditorToolChip("Eraser", Icons.Default.AutoFixHigh, activeTool == ImageEditorTool.ERASER) {
                        activeTool = ImageEditorTool.ERASER
                    }
                    EditorToolChip("Crop", Icons.Default.Crop, activeTool == ImageEditorTool.CROP) {
                        activeTool = ImageEditorTool.CROP
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        Dialog(onDismissRequest = { showClearConfirm = false }) {
            Column(
                modifier = Modifier
                    .widthIn(max = 320.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF151821))
                    .border(1.dp, Color(0xFF2D3142), RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Clear All Edits?", color = Color.White, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("Remove all brush strokes and text annotations?", color = Color.LightGray, fontSize = 13.sp)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showClearConfirm = false }) { Text("Cancel", color = Color.Gray) }
                    Button(
                        onClick = {
                            pushUndoSnapshot()
                            strokes.clear()
                            texts.clear()
                            showClearConfirm = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444))
                    ) { Text("Clear", color = Color.White) }
                }
            }
        }
    }

    if (showColorPicker) {
        val hsv = remember(selectedColor) {
            FloatArray(3).also { android.graphics.Color.colorToHSV(selectedColor.toArgb(), it) }
        }
        var hue by remember(showColorPicker) { mutableFloatStateOf(hsv[0]) }
        var sat by remember(showColorPicker) { mutableFloatStateOf(hsv[1]) }
        var valBri by remember(showColorPicker) { mutableFloatStateOf(hsv[2]) }
        val previewColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, valBri)))

        Dialog(onDismissRequest = { showColorPicker = false }) {
            Column(
                modifier = Modifier
                    .widthIn(max = 330.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF151821))
                    .border(1.dp, Color(0xFF2D3142), RoundedCornerShape(16.dp))
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text("Custom Color", color = Color.White, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Box(modifier = Modifier.size(28.dp).clip(CircleShape).background(previewColor).border(1.dp, Color.White, CircleShape))
                }
                Text("Hue", color = Color.LightGray, fontSize = 12.sp)
                Slider(value = hue, onValueChange = { hue = it }, valueRange = 0f..360f)
                Text("Saturation", color = Color.LightGray, fontSize = 12.sp)
                Slider(value = sat, onValueChange = { sat = it }, valueRange = 0f..1f)
                Text("Brightness", color = Color.LightGray, fontSize = 12.sp)
                Slider(value = valBri, onValueChange = { valBri = it }, valueRange = 0f..1f)
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = { showColorPicker = false }) { Text("Cancel", color = Color.Gray) }
                    Button(
                        onClick = {
                            selectedColor = previewColor
                            showColorPicker = false
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED))
                    ) { Text("Select", color = Color.White) }
                }
            }
        }
    }
}

private fun hypot(a: Offset, b: Offset): Float {
    val dx = a.x - b.x
    val dy = a.y - b.y
    return sqrt(dx * dx + dy * dy)
}

@Composable
private fun EditorToolChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Color(0xFF7C3AED).copy(alpha = 0.28f) else Color.Transparent)
            .border(
                1.dp,
                if (selected) Color(0xFF7C3AED) else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Icon(icon, contentDescription = label, tint = if (selected) Color(0xFFC4B5FD) else Color.LightGray, modifier = Modifier.size(20.dp))
        Text(label, color = if (selected) Color.White else Color.Gray, fontSize = 11.sp, fontFamily = LatoFontFamily)
    }
}
