package com.bhavishya.messenger.ui.bugmode

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import com.bhavishya.messenger.ui.theme.NightcoreFontFamily
import kotlin.random.Random

@Composable
fun BugModeOverlay(
    state: BugModeUiState,
    onAdvanceIntro: () -> Unit,
    onDismissIntro: () -> Unit,
    onAnswerAiQuestion: (String, String) -> Unit,
    onDismissAiQuestion: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!state.active) return

    val cx by animateFloatAsState(
        targetValue = state.ghostCursorX,
        animationSpec = tween(durationMillis = 850),
        label = "ghostCursorX"
    )
    val cy by animateFloatAsState(
        targetValue = state.ghostCursorY,
        animationSpec = tween(durationMillis = 850),
        label = "ghostCursorY"
    )

    val pointerPath = remember { Path() }

    Box(modifier = modifier.fillMaxSize()) {
        // Non-blocking overlay canvas for scanlines, magenta/cyan glitch slices, and -110deg ghost pointer
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // CRT / Radio scanlines
            var y = 0f
            val step = 7.dp.toPx()
            while (y < h) {
                drawLine(
                    color = Color(0xFF00FFAA).copy(alpha = 0.045f),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f
                )
                y += step
            }

            // Glitch horizontal bars
            if (state.glitchVisible) {
                val rnd = Random(state.glitchSliceSeed)
                repeat(5) {
                    val sliceY = rnd.nextFloat() * h
                    val sliceH = (6f + rnd.nextFloat() * 24f)
                    val isMagenta = rnd.nextBoolean()
                    drawRect(
                        color = (if (isMagenta) Color(0xFFFF00C8) else Color(0xFF00F0FF)).copy(alpha = 0.19f),
                        topLeft = Offset(0f, sliceY),
                        size = Size(w, sliceH)
                    )
                }
            }

            // Floating Ghost Cursor (`➤`) rotated -110deg with impact ring
            val px = cx * w
            val py = cy * h
            rotate(degrees = -110f, pivot = Offset(px, py)) {
                pointerPath.reset()
                pointerPath.moveTo(px, py)
                pointerPath.lineTo(px + 18.dp.toPx(), py + 11.dp.toPx())
                pointerPath.lineTo(px + 9.dp.toPx(), py + 13.dp.toPx())
                pointerPath.lineTo(px + 5.dp.toPx(), py + 22.dp.toPx())
                pointerPath.close()
                drawPath(pointerPath, color = Color(0xFFFF3860).copy(alpha = 0.85f))
                drawPath(pointerPath, color = Color.White.copy(alpha = 0.9f), style = Stroke(1.5.dp.toPx()))
            }
            if (state.ghostRippleKey > 0L) {
                drawCircle(
                    color = Color(0xFFFF3860).copy(alpha = 0.35f),
                    radius = 18.dp.toPx(),
                    center = Offset(px, py),
                    style = Stroke(2.dp.toPx())
                )
            }
        }

        // 5-Part Toroshia Non-Blocking Top Banner (matching NightcoreDemo.ttf speaker heading)
        if (state.showIntroPopup) {
            val (title, body) = when (state.introPart) {
                1 -> "TOROSHIA 🎈" to "Hello... you actually noticed the frequency change."
                2 -> "TOROSHIA 🎈" to "I stay inside the static between channels when nobody thinks anyone is watching."
                3 -> "TOROSHIA 🎈" to "Messages echo here longer than they look. Even the deleted ones leave shadows."
                4 -> "TOROSHIA 🎈" to "If you want me to read the room right now, send /update. Or /aidel to make me forget."
                else -> "TOROSHIA 🎈" to "We're tuned together now. Type /bug anytime if the signal gets too loud."
            }
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 68.dp, start = 16.dp, end = 16.dp)
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xEB14111D))
                    .border(1.dp, Color(0xFFA855F7), RoundedCornerShape(16.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        color = Color(0xFFFF4D8D),
                        fontFamily = NightcoreFontFamily,
                        fontSize = 22.sp
                    )
                    TextButton(onClick = onDismissIntro) {
                        Text("Skip", color = Color(0xFF9F96C0), fontSize = 12.sp, fontFamily = LatoFontFamily)
                    }
                }
                Text(
                    text = body,
                    color = Color(0xFFE5E0FF),
                    fontFamily = LatoFontFamily,
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${state.introPart} / 5",
                        color = Color(0xFF9F96C0),
                        fontSize = 12.sp,
                        fontFamily = LatoFontFamily
                    )
                    Button(
                        onClick = onAdvanceIntro,
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C3AED))
                    ) {
                        Text(if (state.introPart >= 5) "Close" else "Next", fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }

    // Toroshia AI Question Modal
    val aiQuestion = state.pendingAiQuestion
    if (!aiQuestion.isNullOrBlank()) {
        var answerText by remember(aiQuestion) { mutableStateOf("") }
        Dialog(onDismissRequest = onDismissAiQuestion) {
            Column(
                modifier = Modifier
                    .widthIn(max = 370.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF151722))
                    .border(1.dp, Color(0xFF7C3AED), RoundedCornerShape(18.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "TOROSHIA ASKS",
                    color = Color(0xFFA78BFA),
                    fontFamily = NightcoreFontFamily,
                    fontSize = 21.sp
                )
                Text(
                    text = aiQuestion,
                    color = Color.White,
                    fontFamily = LatoFontFamily,
                    fontSize = 15.sp,
                    lineHeight = 21.sp
                )
                OutlinedTextField(
                    value = answerText,
                    onValueChange = { answerText = it },
                    placeholder = { Text("Reply in chat...") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismissAiQuestion) {
                        Text("Later", color = Color.LightGray)
                    }
                    OutlinedButton(
                        enabled = answerText.isNotBlank(),
                        onClick = { onAnswerAiQuestion(aiQuestion, answerText.trim()) }
                    ) {
                        Text("Send Answer", color = Color(0xFFA78BFA), fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
