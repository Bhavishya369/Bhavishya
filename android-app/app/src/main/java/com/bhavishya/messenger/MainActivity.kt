package com.bhavishya.messenger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.bhavishya.messenger.ui.components.ChatLoaderOverlay
import com.bhavishya.messenger.ui.components.ToastHost
import com.bhavishya.messenger.ui.screens.LoginScreen
import com.bhavishya.messenger.ui.screens.MessengerScreen
import com.bhavishya.messenger.ui.screens.PrivateChannelGateScreen
import com.bhavishya.messenger.ui.theme.BhavishyaMessengerTheme
import com.bhavishya.messenger.viewmodel.AppRoute
import com.bhavishya.messenger.viewmodel.MessengerViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MessengerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        setContent {
            val state by viewModel.uiState.collectAsState()
            val isDark = state.settings.theme != "light"
            val loaderDark = if (state.settings.loadingThemeDynamic) {
                isDark
            } else {
                state.settings.loadingTheme != "light"
            }

            BhavishyaMessengerTheme(
                isDark = isDark,
                betterUi = state.settings.betterUi.copy(enabled = state.settings.betterUiEnabled),
                chatBackground = state.settings.chatBackground
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    when (val route = state.route) {
                        is AppRoute.Login -> {
                            LoginScreen(
                                isSubmitting = state.isSubmittingLogin,
                                isVerifyingModalVisible = state.isVerifyingLoginModal,
                                onSubmit = { viewModel.submitLogin(it) },
                                onExitApp = { finish() }
                            )
                        }

                        is AppRoute.PrivateChannelGate -> {
                            PrivateChannelGateScreen(
                                channelId = route.channelId,
                                network = viewModel.network,
                                onUnlocked = { viewModel.onPrivateChannelUnlocked(it) },
                                onReturnToLogin = { viewModel.returnFromPrivateGateToLogin() }
                            )
                        }

                        is AppRoute.Messenger -> {
                            MessengerScreen(
                                viewModel = viewModel,
                                state = state
                            )
                        }
                    }

                    ChatLoaderOverlay(
                        visible = state.loaderVisible,
                        isDark = loaderDark,
                        statusText = state.loaderStatusText,
                        progressPercent = state.loaderProgressPercent,
                        revealProgress = state.loaderRevealProgress
                    )

                    ToastHost(
                        toasts = state.toasts,
                        onDismiss = { viewModel.dismissToast(it) }
                    )
                }
            }
        }
    }
}
