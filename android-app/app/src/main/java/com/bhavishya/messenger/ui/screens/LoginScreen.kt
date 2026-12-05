package com.bhavishya.messenger.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.bhavishya.messenger.R
import com.bhavishya.messenger.data.model.LoginFormInput
import com.bhavishya.messenger.ui.theme.LatoFontFamily

@Composable
fun LoginScreen(
    isSubmitting: Boolean,
    isVerifyingModalVisible: Boolean,
    onSubmit: (LoginFormInput) -> Unit,
    onExitApp: () -> Unit,
    modifier: Modifier = Modifier
) {
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var roboId by rememberSaveable { mutableStateOf("") }
    var neuralinkNo by rememberSaveable { mutableStateOf("") }
    var teleportationId by rememberSaveable { mutableStateOf("") }

    val compact = LocalConfiguration.current.screenWidthDp < 480
    val focusManager = LocalFocusManager.current
    val passwordFocus = remember { FocusRequester() }
    val roboFocus = remember { FocusRequester() }
    val neuralinkFocus = remember { FocusRequester() }
    val teleportFocus = remember { FocusRequester() }
    var backIconFailed by remember { mutableStateOf(false) }

    fun submitForm() {
        focusManager.clearFocus(force = true)
        onSubmit(
            LoginFormInput(
                username = username.trim(),
                password = password.trim(),
                roboId = roboId.trim(),
                neuralinkNo = neuralinkNo.trim(),
                teleportationId = teleportationId.trim()
            )
        )
    }

    val containerShape = RoundedCornerShape(22.dp)
    val verifyingShape = RoundedCornerShape(20.dp)
    val backInset = if (compact) 12.dp else 15.dp
    val backSize = if (compact) 40.dp else 45.dp

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF0F172A), Color(0xFF111827))
                )
            )
    ) {
        Image(
            painter = painterResource(id = R.drawable.login_background),
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )

        // Centered .login-container card
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 72.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(if (compact) 0.95f else 0.90f)
                    .widthIn(max = 350.dp)
                    .background(Color.White.copy(alpha = 0.06f), containerShape)
                    .border(1.dp, Color.White.copy(alpha = 0.08f), containerShape)
                    .padding(
                        horizontal = if (compact) 20.dp else 25.dp,
                        vertical = if (compact) 25.dp else 30.dp
                    ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "Login",
                    color = Color.White,
                    fontFamily = LatoFontFamily,
                    fontSize = if (compact) 22.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(20.dp))

                LoginWebField(
                    label = "Username",
                    value = username,
                    onValueChange = { username = it },
                    imeAction = ImeAction.Next,
                    onImeAction = { passwordFocus.requestFocus() },
                    topMarginDp = 0
                )

                LoginWebField(
                    label = "Password",
                    value = password,
                    onValueChange = { password = it },
                    isPassword = true,
                    imeAction = ImeAction.Next,
                    onImeAction = { roboFocus.requestFocus() },
                    focusRequester = passwordFocus
                )

                LoginWebField(
                    label = "Robo ID",
                    value = roboId,
                    onValueChange = { roboId = it },
                    imeAction = ImeAction.Next,
                    onImeAction = { neuralinkFocus.requestFocus() },
                    focusRequester = roboFocus
                )

                LoginWebField(
                    label = "Neuralink No",
                    value = neuralinkNo,
                    onValueChange = { neuralinkNo = it },
                    imeAction = ImeAction.Next,
                    onImeAction = { teleportFocus.requestFocus() },
                    focusRequester = neuralinkFocus
                )

                LoginWebField(
                    label = "Teleportation ID",
                    value = teleportationId,
                    onValueChange = { teleportationId = it },
                    imeAction = ImeAction.Done,
                    onImeAction = { submitForm() },
                    focusRequester = teleportFocus
                )

                Spacer(modifier = Modifier.height(15.dp))

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            color = if (isSubmitting) Color(0xFF5B21B6) else Color(0xFF6D28D9),
                            shape = RoundedCornerShape(8.dp)
                        )
                        .clickable(enabled = !isSubmitting) { submitForm() }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = if (isSubmitting) "Logging in..." else "Login",
                        color = Color.White,
                        fontFamily = LatoFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        // Fixed top-left .back-button (Flaticon icon + vector fallback)
        Box(
            modifier = Modifier
                .statusBarsPadding()
                .padding(top = backInset, start = backInset)
                .size(backSize)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                .clickable(onClick = onExitApp)
                .padding(10.dp),
            contentAlignment = Alignment.Center
        ) {
            if (!backIconFailed) {
                AsyncImage(
                    model = "https://cdn-icons-png.flaticon.com/128/10238/10238019.png",
                    contentDescription = "Back",
                    contentScale = ContentScale.Fit,
                    onError = { backIconFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        // Centered .verification-box frosted modal card (no full-screen black dim)
        if (isVerifyingModalVisible) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    ),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth(if (compact) 0.92f else 0.90f)
                        .widthIn(max = 350.dp)
                        .background(Color(0xEB151C2C), verifyingShape)
                        .border(1.dp, Color.White.copy(alpha = 0.10f), verifyingShape)
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Verifying...",
                        color = Color.White,
                        fontFamily = LatoFontFamily,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                    AsyncImage(
                        model = "https://miro.medium.com/v2/resize:fit:1400/1*CsJ05WEGfunYMLGfsT2sXA.gif",
                        contentDescription = "Verifying animation",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(200.dp)
                            .heightIn(min = 110.dp, max = 200.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LoginWebField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    isPassword: Boolean = false,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    focusRequester: FocusRequester? = null,
    topMarginDp: Int = 10
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        if (topMarginDp > 0) {
            Spacer(modifier = Modifier.height(topMarginDp.dp))
        }
        Text(
            text = label,
            color = Color.White,
            fontFamily = LatoFontFamily,
            fontSize = 14.sp,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(5.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.White.copy(alpha = 0.12f), RoundedCornerShape(12.dp))
                .border(1.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(12.dp))
                .padding(horizontal = 15.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val baseMod = Modifier.fillMaxWidth()
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(
                    color = Color.White,
                    fontFamily = LatoFontFamily,
                    fontSize = 16.sp
                ),
                cursorBrush = SolidColor(Color(0xFFA78BFA)),
                visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (isPassword) KeyboardType.Password else KeyboardType.Text,
                    imeAction = imeAction
                ),
                keyboardActions = KeyboardActions(
                    onNext = { onImeAction() },
                    onDone = { onImeAction() }
                ),
                modifier = if (focusRequester != null) baseMod.focusRequester(focusRequester) else baseMod
            )
        }
    }
}
