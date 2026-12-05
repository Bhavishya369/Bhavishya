package com.bhavishya.messenger.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bhavishya.messenger.core.CryptoManager
import com.bhavishya.messenger.data.ApiException
import com.bhavishya.messenger.data.NetworkRepository
import com.bhavishya.messenger.data.PreferencesManager
import com.bhavishya.messenger.data.model.PrivateChannelSession
import com.bhavishya.messenger.ui.theme.LatoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class GatePanel {
    ENTER,
    SETUP,
    SETUP_OTP,
    FORGOT,
    RECOVERY_OTP,
    RESET
}

@Composable
fun PrivateChannelGateScreen(
    channelId: String,
    network: NetworkRepository,
    onUnlocked: (PrivateChannelSession) -> Unit,
    onReturnToLogin: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val prefs = remember(context) { PreferencesManager(context) }
    val compact = LocalConfiguration.current.screenWidthDp < 420

    var activePanel by remember { mutableStateOf(GatePanel.ENTER) }
    var gateVisible by remember { mutableStateOf(false) }
    var isBusy by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Checking private channel setup…") }
    var statusIsError by remember { mutableStateOf(false) }
    var statusIsSuccess by remember { mutableStateOf(false) }

    var enterPassword by remember { mutableStateOf("") }
    var setupEmail by remember { mutableStateOf("") }
    var setupPassword by remember { mutableStateOf("") }
    var setupPasswordConfirm by remember { mutableStateOf("") }
    var setupOtp by remember { mutableStateOf("") }
    var setupToken by remember { mutableStateOf("") }

    var recoveryOtp by remember { mutableStateOf("") }
    var recoveryToken by remember { mutableStateOf("") }
    var cachedRecoveryRawKeyB64 by remember { mutableStateOf("") }
    var newRoomPassword by remember { mutableStateOf("") }
    var newRoomPasswordConfirm by remember { mutableStateOf("") }

    fun currentOtpPurpose(): String =
        if (activePanel == GatePanel.SETUP || activePanel == GatePanel.SETUP_OTP) "setup" else "recovery"

    var resendSecondsRemaining by remember(channelId, activePanel) {
        val purpose = if (activePanel == GatePanel.SETUP || activePanel == GatePanel.SETUP_OTP) "setup" else "recovery"
        val until = prefs.getPrivateOtpCooldownUntil(channelId, purpose)
        val rem = ((until - System.currentTimeMillis()) / 1000L).toInt().coerceAtLeast(0)
        mutableIntStateOf(rem)
    }

    fun startOtpCooldown(seconds: Int = 120, purpose: String = currentOtpPurpose()) {
        val sec = seconds.coerceAtLeast(1)
        resendSecondsRemaining = sec
        prefs.setPrivateOtpCooldownUntil(channelId, purpose, System.currentTimeMillis() + sec * 1000L)
    }

    LaunchedEffect(resendSecondsRemaining) {
        if (resendSecondsRemaining > 0) {
            delay(1000L)
            resendSecondsRemaining -= 1
        }
    }

    fun setStatus(text: String, error: Boolean = false, success: Boolean = false) {
        statusText = text
        statusIsError = error
        statusIsSuccess = success
    }

    fun handleNetworkError(e: Throwable, fallback: String) {
        val msg = e.message?.takeIf { it.isNotBlank() } ?: fallback
        setStatus(msg, error = true)
        if (e is ApiException && e.retryAfterSeconds > 0) {
            if (e.retryAfterSeconds > resendSecondsRemaining) {
                startOtpCooldown(e.retryAfterSeconds)
            }
        }
    }

    LaunchedEffect(channelId) {
        gateVisible = false
        setStatus("Checking private channel setup…")
        try {
            val res = network.privateChallenge(channelId)
            gateVisible = true
            if (res.configured) {
                activePanel = GatePanel.ENTER
                setStatus("This channel is locked. Enter its password or verify your recovery email to reset it.")
            } else {
                activePanel = GatePanel.SETUP
                setStatus("This channel has not been set up yet. Verify your email and set its password below.")
            }
        } catch (e: Exception) {
            gateVisible = true
            val msg = e.message.orEmpty().lowercase()
            if ((e is ApiException && e.statusCode == 404) || msg.contains("not set up") || msg.contains("not found") || msg.contains("404")) {
                activePanel = GatePanel.SETUP
                setStatus("This channel is not set up yet. Verify your email and set a password below.")
            } else {
                activePanel = GatePanel.ENTER
                handleNetworkError(e, "Unable to reach the private channel server.")
            }
        }
    }

    fun unlockChannel(password: String, existingSaltBase64Url: String? = null) {
        scope.launch {
            isBusy = true
            setStatus("Unlocking private channel…")
            try {
                val saltB64Url = if (!existingSaltBase64Url.isNullOrBlank()) {
                    existingSaltBase64Url
                } else {
                    val ch = network.privateChallenge(channelId)
                    if (!ch.configured || ch.salt.isBlank()) {
                        activePanel = GatePanel.SETUP
                        setStatus("This private channel does not exist yet. Complete setup below.", error = true)
                        return@launch
                    }
                    ch.salt
                }

                val parts = withContext(Dispatchers.Default) {
                    CryptoManager.derivePasswordParts(password, CryptoManager.fromBase64Url(saltB64Url))
                }
                val access = network.privateAccessChannel(channelId, parts.passwordVerifier)
                val rawRoomKey = withContext(Dispatchers.Default) {
                    CryptoManager.unwrapRoomKey(access.passwordWrappedKey, parts.encryptionKey)
                }
                val roomKeyB64Url = CryptoManager.toBase64Url(rawRoomKey)
                val escrowOk = network.privateEscrowKey(channelId, access.token, roomKeyB64Url)
                val warning = if (!escrowOk) {
                    "This channel opened, but email password recovery could not be enabled."
                } else null

                setStatus("Private channel unlocked. Opening messenger…", success = true)
                onUnlocked(
                    PrivateChannelSession(
                        channelId = channelId,
                        roomToken = access.token,
                        roomKeyBase64Url = roomKeyB64Url,
                        warning = warning
                    )
                )
            } catch (e: Exception) {
                handleNetworkError(e, "Unable to open this private channel.")
            } finally {
                isBusy = false
            }
        }
    }

    val lightInk = Color(0xFF1D1D1F)
    val mutedInk = Color(0xFF6E6E73)
    val accentBlue = Color(0xFF0071E3)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFFF5F5F7), Color(0xFFEEF2F7))
                )
            )
    ) {
        // Subtle radial Apple blue highlight glow
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF0071E3).copy(alpha = 0.12f), Color.Transparent),
                        radius = 900f
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 3-Column Topbar (hides brand label on compact screens)
            Row(
                modifier = Modifier
                    .widthIn(max = 560.dp)
                    .fillMaxWidth()
                    .padding(bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!compact) {
                    Text(
                        text = "Bhavishya",
                        color = lightInk,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp,
                        modifier = Modifier.clickable(onClick = onReturnToLogin)
                    )
                } else {
                    Spacer(Modifier.size(64.dp, 1.dp))
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "PRIVATE CHANNEL",
                        color = mutedInk,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = channelId.uppercase(),
                        color = lightInk,
                        fontFamily = LatoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    )
                }
                OutlinedButton(
                    onClick = onReturnToLogin,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = "Return to login",
                        color = accentBlue,
                        fontFamily = LatoFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Plain Status Banner
            Text(
                text = statusText,
                color = when {
                    statusIsError -> Color(0xFFD70015)
                    statusIsSuccess -> Color(0xFF1F7A3E)
                    else -> mutedInk
                },
                fontFamily = LatoFontFamily,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp)
            )

            Spacer(Modifier.height(16.dp))

            val arriveAlpha by animateFloatAsState(
                targetValue = if (gateVisible) 1f else 0f,
                animationSpec = tween(320),
                label = "gateArriveAlpha"
            )
            val arriveScale by animateFloatAsState(
                targetValue = if (gateVisible) 1f else 0.96f,
                animationSpec = tween(320),
                label = "gateArriveScale"
            )

            if (!gateVisible) {
                CircularProgressIndicator(color = accentBlue, modifier = Modifier.padding(32.dp))
            } else {
                Column(
                    modifier = Modifier
                        .widthIn(max = 440.dp)
                        .fillMaxWidth()
                        .alpha(arriveAlpha)
                        .scale(arriveScale)
                        .shadow(18.dp, RoundedCornerShape(28.dp), ambientColor = Color(0x18000000))
                        .clip(RoundedCornerShape(28.dp))
                        .background(Color.White.copy(alpha = 0.88f))
                        .border(1.dp, Color.White, RoundedCornerShape(28.dp))
                        .padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    when (activePanel) {
                        GatePanel.ENTER -> {
                            Text("Enter this private channel", color = lightInk, fontFamily = LatoFontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text("Enter the channel password to unlock its encrypted messages.", color = mutedInk, fontFamily = LatoFontFamily, fontSize = 14.sp)
                            ApplePasswordInput(
                                label = "Channel password",
                                value = enterPassword,
                                onValueChange = { enterPassword = it }
                            )
                            ApplePrimaryButton("Unlock channel", enabled = !isBusy) {
                                if (enterPassword.isNotEmpty()) unlockChannel(enterPassword)
                            }
                            TextButton(
                                onClick = {
                                    activePanel = GatePanel.FORGOT
                                    setStatus("Verify your recovery email to set a new channel password.")
                                },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("Forgot password?", color = accentBlue, fontFamily = LatoFontFamily, fontWeight = FontWeight.Medium)
                            }
                            HorizontalDivider(color = Color(0xFFE5E5EA))
                            Text("First time using this channel?", color = mutedInk, fontFamily = LatoFontFamily, fontSize = 13.sp)
                            OutlinedButton(
                                onClick = {
                                    activePanel = GatePanel.SETUP
                                    setStatus("Verify your recovery email and set a password for this channel.")
                                },
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.fillMaxWidth().height(46.dp)
                            ) {
                                Text("Set up this channel", color = accentBlue, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold)
                            }
                        }

                        GatePanel.SETUP -> {
                            Text("Set up this private channel", color = lightInk, fontFamily = LatoFontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text(
                                "Choose a channel password and recovery email. Your password is never sent to the server. For email OTP recovery, an encrypted copy of the room key is stored by the recovery service so your messages remain available after a password reset.",
                                color = mutedInk,
                                fontFamily = LatoFontFamily,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                            AppleTextInput(
                                label = "Recovery email",
                                value = setupEmail,
                                onValueChange = { setupEmail = it },
                                keyboardType = KeyboardType.Email
                            )
                            ApplePasswordInput("Channel password (min 8 characters)", setupPassword) { setupPassword = it }
                            ApplePasswordInput("Confirm channel password", setupPasswordConfirm) { setupPasswordConfirm = it }
                            ApplePrimaryButton("Verify email", enabled = !isBusy) {
                                val email = setupEmail.trim().lowercase()
                                when {
                                    !email.contains("@") || !email.contains(".") ->
                                        setStatus("Enter a valid recovery email address.", error = true)
                                    setupPassword.length < 8 ->
                                        setStatus("Use a channel password with at least 8 characters.", error = true)
                                    setupPassword != setupPasswordConfirm ->
                                        setStatus("Both channel password entries must match.", error = true)
                                    else -> {
                                        scope.launch {
                                            isBusy = true
                                            setStatus("Sending email verification code…")
                                            try {
                                                network.privateRequestSetupOtp(channelId, email)
                                                setupOtp = ""
                                                startOtpCooldown(120, "setup")
                                                activePanel = GatePanel.SETUP_OTP
                                                setStatus("Enter the six-digit verification code sent to $email.", success = true)
                                            } catch (e: Exception) {
                                                handleNetworkError(e, "Unable to send verification code.")
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    }
                                }
                            }
                            TextButton(
                                onClick = {
                                    activePanel = GatePanel.ENTER
                                    setStatus("Enter the channel password to unlock this room.")
                                },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("I already have a password", color = accentBlue, fontFamily = LatoFontFamily)
                            }
                        }

                        GatePanel.SETUP_OTP -> {
                            Text("Verify your email", color = lightInk, fontFamily = LatoFontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text("Enter the six-digit code sent to the email address you provided.", color = mutedInk, fontFamily = LatoFontFamily, fontSize = 14.sp)
                            OtpSixDigitRow(code = setupOtp, onCodeChanged = { setupOtp = it })
                            ApplePrimaryButton("Verify code", enabled = !isBusy && setupOtp.length == 6) {
                                scope.launch {
                                    isBusy = true
                                    setStatus("Verifying code and setting up channel…")
                                    try {
                                        val email = setupEmail.trim().lowercase()
                                        val token = network.privateVerifyOtp(channelId, setupOtp, "setup", email)
                                        setupToken = token
                                        val saltBytes = CryptoManager.randomBytes(16)
                                        val roomKey = CryptoManager.randomBytes(32)
                                        val parts = withContext(Dispatchers.Default) {
                                            CryptoManager.derivePasswordParts(setupPassword, saltBytes)
                                        }
                                        val wrapped = withContext(Dispatchers.Default) {
                                            CryptoManager.wrapRoomKey(roomKey, parts.encryptionKey)
                                        }
                                        val saltB64 = CryptoManager.toBase64Url(saltBytes)
                                        val created = network.privateSetupChannel(
                                            channelId = channelId,
                                            setupToken = token,
                                            email = email,
                                            passwordSalt = saltB64,
                                            passwordVerifier = parts.passwordVerifier,
                                            passwordWrappedKey = wrapped,
                                            roomKeyBase64Url = CryptoManager.toBase64Url(roomKey)
                                        )
                                        if (created) {
                                            unlockChannel(setupPassword, saltB64)
                                        } else {
                                            activePanel = GatePanel.ENTER
                                            setStatus("This channel is already set up. Enter its channel password to unlock.", error = true)
                                        }
                                    } catch (e: Exception) {
                                        handleNetworkError(e, "Verification failed. Please check the code.")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            }
                            ResendOtpButton(resendSecondsRemaining, !isBusy) {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        val email = setupEmail.trim().lowercase()
                                        network.privateRequestSetupOtp(channelId, email)
                                        startOtpCooldown(120, "setup")
                                        setStatus("Sent a fresh code to $email.", success = true)
                                    } catch (e: Exception) {
                                        handleNetworkError(e, "Unable to resend verification code.")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            }
                            TextButton(
                                onClick = { activePanel = GatePanel.SETUP },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("Back", color = accentBlue, fontFamily = LatoFontFamily)
                            }
                        }

                        GatePanel.FORGOT -> {
                            Text("Reset channel password", color = lightInk, fontFamily = LatoFontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text("We’ll send a verification code to the recovery email saved for this channel.", color = mutedInk, fontFamily = LatoFontFamily, fontSize = 14.sp)
                            ApplePrimaryButton("Send verification code", enabled = !isBusy) {
                                scope.launch {
                                    isBusy = true
                                    setStatus("Sending recovery verification code…")
                                    try {
                                        network.privateRequestRecoveryOtp(channelId)
                                        recoveryOtp = ""
                                        startOtpCooldown(120, "recovery")
                                        activePanel = GatePanel.RECOVERY_OTP
                                        setStatus("Enter the six-digit recovery code sent to your email.", success = true)
                                    } catch (e: Exception) {
                                        handleNetworkError(e, "Unable to send recovery code.")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            }
                            TextButton(
                                onClick = { activePanel = GatePanel.ENTER },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("Back to password entry", color = accentBlue, fontFamily = LatoFontFamily)
                            }
                        }

                        GatePanel.RECOVERY_OTP -> {
                            Text("Verify your email", color = lightInk, fontFamily = LatoFontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            OtpSixDigitRow(code = recoveryOtp, onCodeChanged = { recoveryOtp = it })
                            ApplePrimaryButton("Verify code", enabled = !isBusy && recoveryOtp.length == 6) {
                                scope.launch {
                                    isBusy = true
                                    setStatus("Verifying recovery code…")
                                    try {
                                        recoveryToken = network.privateVerifyOtp(channelId, recoveryOtp, "recovery")
                                        cachedRecoveryRawKeyB64 = runCatching {
                                            network.privateGetRecoveryMetadata(channelId, recoveryToken)
                                        }.getOrDefault("")
                                        activePanel = GatePanel.RESET
                                        setStatus("Verification complete. Choose your new channel password.", success = true)
                                    } catch (e: Exception) {
                                        handleNetworkError(e, "Recovery verification failed.")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            }
                            ResendOtpButton(resendSecondsRemaining, !isBusy) {
                                scope.launch {
                                    isBusy = true
                                    try {
                                        network.privateRequestRecoveryOtp(channelId)
                                        startOtpCooldown(120, "recovery")
                                        setStatus("Sent a fresh recovery code.", success = true)
                                    } catch (e: Exception) {
                                        handleNetworkError(e, "Unable to resend recovery code.")
                                    } finally {
                                        isBusy = false
                                    }
                                }
                            }
                            TextButton(
                                onClick = { activePanel = GatePanel.FORGOT },
                                modifier = Modifier.align(Alignment.CenterHorizontally)
                            ) {
                                Text("Back", color = accentBlue, fontFamily = LatoFontFamily)
                            }
                        }

                        GatePanel.RESET -> {
                            Text("Choose a new password", color = lightInk, fontFamily = LatoFontFamily, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                            Text("Your email is verified. Choose a new password to restore access to this channel’s messages.", color = mutedInk, fontFamily = LatoFontFamily, fontSize = 14.sp)
                            ApplePasswordInput("New channel password (min 8 characters)", newRoomPassword) { newRoomPassword = it }
                            ApplePasswordInput("Confirm new password", newRoomPasswordConfirm) { newRoomPasswordConfirm = it }
                            ApplePrimaryButton("Reset password", enabled = !isBusy) {
                                when {
                                    newRoomPassword.length < 8 ->
                                        setStatus("Use a password with at least 8 characters.", error = true)
                                    newRoomPassword != newRoomPasswordConfirm ->
                                        setStatus("Both password entries must match.", error = true)
                                    else -> {
                                        scope.launch {
                                            isBusy = true
                                            setStatus("Restoring channel key and saving new password…")
                                            try {
                                                val rawKeyB64 = cachedRecoveryRawKeyB64.ifBlank {
                                                    network.privateGetRecoveryMetadata(channelId, recoveryToken)
                                                }
                                                val rawKey = CryptoManager.fromBase64Url(rawKeyB64)
                                                val newSalt = CryptoManager.randomBytes(16)
                                                val parts = withContext(Dispatchers.Default) {
                                                    CryptoManager.derivePasswordParts(newRoomPassword, newSalt)
                                                }
                                                val wrapped = withContext(Dispatchers.Default) {
                                                    CryptoManager.wrapRoomKey(rawKey, parts.encryptionKey)
                                                }
                                                val token = network.privateResetPassword(
                                                    channelId = channelId,
                                                    resetToken = recoveryToken,
                                                    passwordSalt = CryptoManager.toBase64Url(newSalt),
                                                    passwordVerifier = parts.passwordVerifier,
                                                    passwordWrappedKey = wrapped
                                                )
                                                onUnlocked(
                                                    PrivateChannelSession(
                                                        channelId = channelId,
                                                        roomToken = token,
                                                        roomKeyBase64Url = rawKeyB64
                                                    )
                                                )
                                            } catch (e: Exception) {
                                                handleNetworkError(e, "Unable to reset private channel password.")
                                            } finally {
                                                isBusy = false
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Text(
                text = "Private channel content is not stored in the public Firebase chat database.",
                color = mutedInk,
                fontFamily = LatoFontFamily,
                fontSize = 12.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun AppleTextInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    keyboardType: KeyboardType = KeyboardType.Text
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFF1D1D1F), fontFamily = LatoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFF2F4F8))
                .border(1.dp, Color(0xFFD2D6DE), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                textStyle = TextStyle(color = Color(0xFF1D1D1F), fontFamily = LatoFontFamily, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                cursorBrush = SolidColor(Color(0xFF0071E3)),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ApplePasswordInput(
    label: String,
    value: String,
    onValueChange: (String) -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = Color(0xFF1D1D1F), fontFamily = LatoFontFamily, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFFF2F4F8))
                .border(1.dp, Color(0xFFD2D6DE), RoundedCornerShape(14.dp))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = true,
                visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
                textStyle = TextStyle(color = Color(0xFF1D1D1F), fontFamily = LatoFontFamily, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                cursorBrush = SolidColor(Color(0xFF0071E3)),
                modifier = Modifier.fillMaxWidth().padding(end = 32.dp)
            )
            IconButton(
                onClick = { visible = !visible },
                modifier = Modifier.align(Alignment.CenterEnd).size(30.dp)
            ) {
                Icon(
                    imageVector = if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                    contentDescription = "Show password",
                    tint = Color(0xFF6E6E73),
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun ApplePrimaryButton(
    text: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(13.dp)
    val gradBrush = Brush.linearGradient(
        colors = listOf(Color(0xFF6D28D9), Color(0xFF4F46E5))
    )
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(0.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContainerColor = Color(0xFF6D28D9).copy(alpha = 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .background(if (enabled) gradBrush else Brush.linearGradient(listOf(Color(0xFF8B5CF6).copy(0.45f), Color(0xFF6366F1).copy(0.45f))))
    ) {
        Text(text, fontFamily = LatoFontFamily, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color.White)
    }
}

@Composable
private fun ResendOtpButton(secondsLeft: Int, enabled: Boolean, onResend: () -> Unit) {
    val canClick = enabled && secondsLeft <= 0
    val label = if (secondsLeft > 0) {
        val m = secondsLeft / 60
        val s = secondsLeft % 60
        "Resend code in $m:${s.toString().padStart(2, '0')}"
    } else "Resend code"
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = canClick, onClick = onResend)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Refresh,
            contentDescription = null,
            tint = if (canClick) Color(0xFF0071E3) else Color(0xFF8E8E93),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = if (canClick) Color(0xFF0071E3) else Color(0xFF8E8E93),
            fontFamily = LatoFontFamily,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium
        )
    }
}

@Composable
private fun OtpSixDigitRow(
    code: String,
    onCodeChanged: (String) -> Unit
) {
    val requesters = remember { List(6) { FocusRequester() } }
    val clipboard = LocalClipboardManager.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Verification code",
                color = Color(0xFF1D1D1F),
                fontFamily = LatoFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Paste code",
                color = Color(0xFF0071E3),
                fontFamily = LatoFontFamily,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable {
                        val clipText = clipboard.getText()?.text.orEmpty().filter { it.isDigit() }.take(6)
                        if (clipText.isNotEmpty()) onCodeChanged(clipText)
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
        for (idx in 0 until 6) {
            val ch = code.getOrNull(idx)?.toString().orEmpty()
            Box(
                modifier = Modifier
                    .size(width = 44.dp, height = 52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xFFF2F4F8))
                    .border(
                        width = if (ch.isNotEmpty()) 1.5.dp else 1.dp,
                        color = if (ch.isNotEmpty()) Color(0xFF0071E3) else Color(0xFFD2D6DE),
                        shape = RoundedCornerShape(14.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                BasicTextField(
                    value = ch,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }
                        if (digits.length >= 6) {
                            onCodeChanged(digits.take(6))
                            requesters[5].requestFocus()
                        } else if (digits.isNotEmpty()) {
                            val d = digits.last()
                            val padded = code.padEnd(6, ' ').toCharArray()
                            padded[idx] = d
                            val cleaned = String(padded).replace(" ", "")
                            onCodeChanged(cleaned.take(6))
                            if (idx < 5) requesters[idx + 1].requestFocus()
                        } else {
                            if (idx < code.length) {
                                onCodeChanged(code.removeRange(idx, idx + 1))
                            }
                        }
                    },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = Color(0xFF1D1D1F),
                        fontFamily = LatoFontFamily,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    cursorBrush = SolidColor(Color(0xFF0071E3)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .focusRequester(requesters[idx])
                        .onPreviewKeyEvent { ev ->
                            if (ev.type == KeyEventType.KeyDown && ev.key == Key.Backspace && ch.isEmpty() && idx > 0) {
                                requesters[idx - 1].requestFocus()
                                true
                            } else false
                        }
                )
            }
        }
    }
    }
}
