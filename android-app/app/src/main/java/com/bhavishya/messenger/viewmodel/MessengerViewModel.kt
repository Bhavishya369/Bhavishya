package com.bhavishya.messenger.viewmodel

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.bhavishya.messenger.MainActivity
import com.bhavishya.messenger.MessengerApplication
import com.bhavishya.messenger.R
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.bhavishya.messenger.core.CryptoManager
import com.bhavishya.messenger.core.MorseCodeEngine
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.ApiException
import com.bhavishya.messenger.data.FirebaseRepository
import com.bhavishya.messenger.data.NetworkRepository
import com.bhavishya.messenger.data.PreferencesManager
import com.bhavishya.messenger.data.model.BetterUiConfig
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.CrazyOnlineUserItem
import com.bhavishya.messenger.data.model.DeviceNotificationEntry
import com.bhavishya.messenger.data.model.FileAttachmentData
import com.bhavishya.messenger.data.model.LinkPreviewData
import com.bhavishya.messenger.data.model.LoginFormInput
import com.bhavishya.messenger.data.model.OnlineUser
import com.bhavishya.messenger.data.model.OtherUserBetterUiPreset
import com.bhavishya.messenger.data.model.PendingAttachment
import com.bhavishya.messenger.data.model.PrivateChannelSession
import com.bhavishya.messenger.data.model.RecentChatUser
import com.bhavishya.messenger.data.model.RegisteredUserEntry
import com.bhavishya.messenger.data.model.ReplyToData
import com.bhavishya.messenger.data.model.SeenByEntry
import com.bhavishya.messenger.data.model.StartupStage
import com.bhavishya.messenger.data.model.ToastItem
import com.bhavishya.messenger.data.model.ToastType
import com.bhavishya.messenger.data.model.UserSession
import com.bhavishya.messenger.data.model.UserSettingsData
import com.bhavishya.messenger.data.model.VoiceMessageData
import com.bhavishya.messenger.ui.bugmode.BugModeController
import com.bhavishya.messenger.ui.editors.VideoEditResult
import com.bhavishya.messenger.ui.editors.ViewerMediaItem
import com.bhavishya.messenger.ui.editors.buildGalleryMediaItems
import com.onesignal.OneSignal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import javax.crypto.SecretKey

sealed class AppRoute {
    data object Login : AppRoute()
    data class PrivateChannelGate(val channelId: String) : AppRoute()
    data object Messenger : AppRoute()
}

data class MessengerUiState(
    val route: AppRoute = AppRoute.Login,
    val session: UserSession = UserSession(),
    val isSubmittingLogin: Boolean = false,
    val isVerifyingLoginModal: Boolean = false,
    val loaderVisible: Boolean = false,
    val loaderStatusText: String = StartupStage.STARTING.statusText,
    val loaderProgressPercent: Int = 0,
    val loaderRevealProgress: Float = 1f,
    val settings: UserSettingsData = UserSettingsData(),
    val currentDeviceNotificationsEnabled: Boolean = true,
    val messages: List<ChatMessage> = emptyList(),
    val reactionsByMessageKey: Map<String, Map<String, List<String>>> = emptyMap(),
    val typingUsers: List<String> = emptyList(),
    val onlineUsers: List<OnlineUser> = emptyList(),
    val allRawOnlineUsers: List<OnlineUser> = emptyList(),
    val recentChats: List<RecentChatUser> = emptyList(),
    val userProfileImages: Map<String, String> = emptyMap(),
    val devices: List<DeviceNotificationEntry> = emptyList(),
    val registeredUsers: List<RegisteredUserEntry> = emptyList(),
    val otherBetterUiPresets: List<OtherUserBetterUiPreset> = emptyList(),
    val crazyOnlineUsers: List<CrazyOnlineUserItem> = emptyList(),
    val crazyActiveMap: Map<String, Boolean> = emptyMap(),
    val discoveredChannels: List<String> = listOf("general", "admin"),
    val historyLoadProgress: Int? = null, // null = hidden, 0..100
    val composerText: String = "",
    val replyingTo: ReplyToData? = null,
    val editingMessage: ChatMessage? = null,
    val pendingAttachments: List<PendingAttachment> = emptyList(),
    val composerLinkPreview: LinkPreviewData? = null,
    val uploadProgress: Float? = null,
    val uploadProgressText: String = "Uploading file...",
    val copyNotificationText: String? = null,
    val isRecordingVoice: Boolean = false,
    val recordingSeconds: Int = 0,
    val morseModeEnabled: Boolean = false,
    val morseSoundEnabled: Boolean = true,
    val morseBuffer: String = "",
    val toasts: List<ToastItem> = emptyList(),
    val peekSettingsRequested: Long = 0L
) {
    val pendingAttachment: PendingAttachment?
        get() = pendingAttachments.firstOrNull()
}

class MessengerViewModel(application: Application) : AndroidViewModel(application), DefaultLifecycleObserver {

    val prefs = PreferencesManager(application)
    val firebaseRepo = FirebaseRepository()
    val network = NetworkRepository()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _uiState = MutableStateFlow(MessengerUiState())
    val uiState: StateFlow<MessengerUiState> = _uiState.asStateFlow()

    val bugModeController = BugModeController(
        context = application,
        prefs = prefs,
        network = network,
        scope = viewModelScope,
        onShowToast = { msg -> showToast(msg, ToastType.INFO) },
        onInjectGhostMessage = { ghost ->
            _uiState.update { st ->
                st.copy(messages = (st.messages + ghost).sortedBy { it.timestamp })
            }
        },
        onRemoveGhostMessage = { ghostKey ->
            _uiState.update { st ->
                st.copy(messages = st.messages.filterNot { it.key == ghostKey })
            }
        },
        onPeekSettingsBriefly = {
            _uiState.update { it.copy(peekSettingsRequested = System.currentTimeMillis()) }
        }
    )

    private var chatCacheKey: SecretKey? = null
    private var presenceSessionId: String? = null
    private var heartbeatJob: Job? = null
    private var typingTimeoutJob: Job? = null
    private var linkPreviewJob: Job? = null
    private var privatePollJob: Job? = null
    private var privateReconcileJob: Job? = null
    private var privateLatestCreatedAt: String = ""
    private var currentPrivateSession: PrivateChannelSession? = null
    private var voiceRecorder: MediaRecorder? = null
    private var voiceOutputFile: File? = null
    private var recordingTimerJob: Job? = null
    private var seenMarkedKeys = HashSet<String>()
    private val seenProfileUsers = HashSet<String>()
    private val messageKeySet = HashSet<String>()
    private var lastTypingSentAt = 0L
    private val composerUrlRegex = Regex("""((https?://|www\.)[^\s<>"']+)""", RegexOption.IGNORE_CASE)
    private var isAppInForeground = true
    private var initialLoadCompletedAt = 0L

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
        firebaseRepo.attachServerTimeAndConnectionObservers()
        restoreExistingSessionIfValid()
    }

    override fun onStart(owner: LifecycleOwner) {
        isAppInForeground = true
        val st = _uiState.value
        if (st.route == AppRoute.Messenger && st.session.username.isNotBlank()) {
            startPresenceTracking()
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        isAppInForeground = false
        val st = _uiState.value
        if (st.route == AppRoute.Messenger && st.session.username.isNotBlank()) {
            val notifyOffline = st.settings.notificationsEnabled && st.currentDeviceNotificationsEnabled
            val deviceId = prefs.getOrCreateDeviceId()
            firebaseRepo.setUserOfflineState(
                presenceSessionId = presenceSessionId,
                username = st.session.username,
                deviceId = deviceId,
                notifyWhenOffline = notifyOffline,
                removeStatus = true
            )
            viewModelScope.launch {
                runCatching {
                    val idToken = firebaseRepo.getMessengerIdToken()
                    network.markUserOffline(idToken, st.session.username, deviceId, notifyOffline)
                }
            }
        }
    }

    private fun maybePostLocalMessageNotification(msg: ChatMessage) {
        val st = _uiState.value
        if (!st.settings.notificationsEnabled || !st.currentDeviceNotificationsEnabled) return
        val ctx = getApplication<Application>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val body = when {
            msg.text.isNotBlank() -> msg.text
            msg.mediaType == "image" -> "Sent an image"
            msg.mediaType == "video" -> "Sent a video"
            msg.voiceMessage != null -> "Sent a voice message"
            msg.fileData != null -> "Shared ${msg.fileData.name}"
            else -> "New message"
        }
        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            ctx,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notif = NotificationCompat.Builder(ctx, MessengerApplication.CHANNEL_MESSAGES)
            .setSmallIcon(R.drawable.ic_stat_messenger)
            .setContentTitle("${msg.name} (${msg.channel})")
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        nm?.notify(msg.key.hashCode(), notif)
    }

    fun showToast(message: String, type: ToastType = ToastType.INFO) {
        val item = ToastItem(message = message, type = type)
        _uiState.update { it.copy(toasts = (it.toasts + item).takeLast(3)) }
        viewModelScope.launch {
            delay(3200L)
            dismissToast(item.id)
        }
    }

    fun dismissToast(id: Long) {
        _uiState.update { it.copy(toasts = it.toasts.filterNot { t -> t.id == id }) }
    }

    private fun restoreExistingSessionIfValid() {
        val saved = prefs.getSavedSession() ?: return
        viewModelScope.launch {
            val hasFirebaseUser = firebaseRepo.awaitMessengerAuth()
            val claims = if (hasFirebaseUser) firebaseRepo.getMessengerClaims() else emptyMap()
            val validSession = claims["messenger"] == true &&
                claims["username"] == saved.username &&
                claims["admin"] == saved.isAdmin &&
                (claims["admin"] == true || claims["channel"] == saved.userChannel) &&
                claims["deviceUserId"] == saved.userId

            if (!validSession) {
                firebaseRepo.signOutMessenger()
                prefs.clearSession()
                return@launch
            }

            chatCacheKey = prefs.getChatCacheSessionKey(saved.username)
            val cachedSettings = prefs.getCachedUserSettings(saved.username)
            val selfSafeKey = StringNormalizer.getFirebaseSafeUserKey(saved.username)
            val initialProfiles = buildMap {
                val img = cachedSettings.profileImage.ifBlank { prefs.getCachedProfileImage(selfSafeKey).orEmpty() }
                if (img.isNotBlank()) put(selfSafeKey, img)
            }
            _uiState.update {
                it.copy(
                    session = saved,
                    currentDeviceNotificationsEnabled = prefs.isCurrentDeviceNotificationsEnabled(),
                    settings = cachedSettings,
                    userProfileImages = initialProfiles
                )
            }
            if (StringNormalizer.isPrivateChannelId(saved.userChannel)) {
                val pSess = prefs.getPrivateChannelSession(saved.userChannel)
                if (pSess != null) {
                    currentPrivateSession = pSess
                    enterMessengerAndStartLoader()
                } else {
                    _uiState.update { it.copy(route = AppRoute.PrivateChannelGate(saved.userChannel)) }
                }
            } else {
                enterMessengerAndStartLoader()
            }
        }
    }

    // ---- Login & Auth ----

    fun submitLogin(input: LoginFormInput) {
        if (input.username.isBlank() || input.password.isBlank() ||
            input.neuralinkNo.isBlank() || input.teleportationId.isBlank()
        ) {
            showToast("Please fill in all required fields", ToastType.ERROR)
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingLogin = true) }
            try {
                val deviceUserId = prefs.getOrCreateUserId(input.username)
                val res = network.messengerLogin(input, deviceUserId)
                if (res.allowed && res.customToken.isNotBlank()) {
                    firebaseRepo.signInMessenger(res.customToken)
                    val effectiveUsername = res.username.ifBlank { input.username.trim() }
                    prefs.associateUserId(effectiveUsername, deviceUserId)
                    val derivedKey = withContext(Dispatchers.Default) {
                        CryptoManager.deriveChatCacheKey(effectiveUsername, input.password)
                    }
                    chatCacheKey = derivedKey
                    prefs.saveChatCacheSessionKey(effectiveUsername, derivedKey)
                    val prevNonPrivate = prefs.getSavedSession()?.previousNonPrivateChannel ?: "general"
                    val session = UserSession(
                        username = effectiveUsername,
                        userId = deviceUserId,
                        isAdmin = res.isAdmin,
                        userChannel = res.channel,
                        previousNonPrivateChannel = if (StringNormalizer.isPrivateChannelId(res.channel)) prevNonPrivate else res.channel,
                        loginPassword = input.password
                    )
                    prefs.saveSession(session)
                    _uiState.update {
                        it.copy(
                            session = session,
                            isSubmittingLogin = false,
                            currentDeviceNotificationsEnabled = prefs.isCurrentDeviceNotificationsEnabled(),
                            settings = prefs.getCachedUserSettings(session.username)
                        )
                    }

                    if (StringNormalizer.isPrivateChannelId(res.channel)) {
                        _uiState.update { it.copy(route = AppRoute.PrivateChannelGate(res.channel)) }
                    } else {
                        enterMessengerAndStartLoader()
                    }
                } else {
                    _uiState.update { it.copy(isVerifyingLoginModal = true) }
                    launch { network.sendEmailJsLoginAttempt(input) }
                    delay(2000L)
                    _uiState.update { it.copy(isVerifyingLoginModal = false, isSubmittingLogin = false) }
                    showToast("Invalid credentials or verification failed.", ToastType.ERROR)
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isSubmittingLogin = false, isVerifyingLoginModal = false) }
                showToast(e.message ?: "An error occurred. Please try again.", ToastType.ERROR)
            }
        }
    }

    fun onPrivateChannelUnlocked(pSession: PrivateChannelSession) {
        prefs.savePrivateChannelSession(pSession)
        currentPrivateSession = pSession
        if (!pSession.warning.isNullOrBlank()) {
            showToast(pSession.warning, ToastType.WARNING)
        }
        enterMessengerAndStartLoader()
    }

    fun returnFromPrivateGateToLogin() {
        val current = _uiState.value.session
        val restoredChannel = current.previousNonPrivateChannel.ifBlank { "general" }
        prefs.clearSession()
        viewModelScope.launch { firebaseRepo.signOutMessenger() }
        _uiState.update {
            it.copy(
                route = AppRoute.Login,
                session = UserSession(previousNonPrivateChannel = restoredChannel)
            )
        }
    }

    // ---- Messenger Initialization & Loader Sequence ----

    private fun enterMessengerAndStartLoader() {
        val session = _uiState.value.session
        messageKeySet.clear()
        _uiState.update {
            it.copy(
                route = AppRoute.Messenger,
                loaderVisible = true,
                loaderStatusText = StartupStage.STARTING.statusText,
                loaderProgressPercent = StartupStage.STARTING.targetPercent,
                loaderRevealProgress = 0f,
                messages = emptyList(),
                reactionsByMessageKey = emptyMap(),
                typingUsers = emptyList()
            )
        }

        viewModelScope.launch {
            val isPrivate = StringNormalizer.isPrivateChannelId(session.userChannel)

            // 1. Load Settings (25%)
            val remoteSettings = firebaseRepo.loadUserSettingsOnce(session.username)
            prefs.saveCachedUserSettings(session.username, remoteSettings)
            _uiState.update {
                it.copy(
                    settings = remoteSettings,
                    loaderStatusText = StartupStage.LOADING_MESSAGES.statusText,
                    loaderProgressPercent = StartupStage.LOADING_MESSAGES.targetPercent
                )
            }

            // Observe settings & devices live
            firebaseRepo.observeUserSettings(session.username) { live ->
                prefs.saveCachedUserSettings(session.username, live)
                _uiState.update { it.copy(settings = live) }
            }
            firebaseRepo.observeDeviceNotifications(session.username) { list ->
                _uiState.update { it.copy(devices = list) }
            }

            // 2. Load cached messages first if non-private, then remote messages (75%)
            if (!isPrivate) {
                val cached = withContext(Dispatchers.Default) {
                    prefs.loadEncryptedChatCache(session.username, session.userChannel, chatCacheKey)
                }
                if (cached.isNotEmpty()) {
                    _uiState.update { it.copy(messages = cached) }
                }
                val initial = runCatching {
                    firebaseRepo.loadInitialChatMessages(session.isAdmin, session.userChannel)
                }.getOrDefault(cached)
                mergeMessagesAndUpdateRecent(initial)
                scheduleChatCacheSave(session.username, session.userChannel, initial)
            } else {
                syncPrivateMessages(fullHistory = true)
            }

            _uiState.update {
                it.copy(
                    loaderStatusText = StartupStage.LOADING_RECENT.statusText,
                    loaderProgressPercent = StartupStage.LOADING_RECENT.targetPercent
                )
            }

            // 3. Presence, Online Status, Typing, Reactions, Activity, Crazy Mode (88%)
            startPresenceTracking()
            firebaseRepo.observeStatus(session.isAdmin, session.userChannel) { grouped, raw, crazy ->
                _uiState.update { st ->
                    st.copy(
                        onlineUsers = grouped,
                        allRawOnlineUsers = raw,
                        crazyOnlineUsers = crazy
                    )
                }
                rebuildRecentChats()
                preloadProfiles(grouped.map { it.username })
            }
            if (session.isAdmin) {
                viewModelScope.launch {
                    val channels = firebaseRepo.discoverChannelsFromRecentChat()
                    _uiState.update { it.copy(discoveredChannels = channels) }
                }
            }
            firebaseRepo.observeTyping(session.userId, session.userChannel) { typers ->
                _uiState.update { it.copy(typingUsers = typers) }
            }
            firebaseRepo.startActivityRegistration(session.username, session.userId)
            firebaseRepo.logActivity("messenger_entered", mapOf("channel" to session.userChannel))
            firebaseRepo.clearInitialCrazyStateForUser(session.username)
            firebaseRepo.observeCrazyModeUsers(
                currentUsername = session.username,
                isAdmin = session.isAdmin,
                onSelfRemoteChanged = { active ->
                    val st = _uiState.value
                    if (active) {
                        bugModeController.activate(st.session.username, st.session.userChannel, st.messages, chatCacheKey, remoteForced = true)
                    } else if (bugModeController.state.value.remoteForced) {
                        bugModeController.deactivate(silent = false)
                    }
                },
                onActiveMapChanged = { map ->
                    _uiState.update { it.copy(crazyActiveMap = map) }
                }
            )

            _uiState.update {
                it.copy(
                    loaderStatusText = StartupStage.SYNCING.statusText,
                    loaderProgressPercent = StartupStage.SYNCING.targetPercent
                )
            }

            // 4. Live Chat Listeners / Private Channel Polling
            if (isPrivate) {
                startPrivatePollingLoop()
            } else {
                attachPublicRealtimeListeners()
                startDeferredHistoryLoad()
            }

            syncOneSignalSubscription()

            _uiState.update {
                it.copy(
                    loaderStatusText = StartupStage.READY.statusText,
                    loaderProgressPercent = 100
                )
            }
            delay(220L)
            // Trigger Compose Choreographer-driven wavy curtain lift, then unmount overlay
            _uiState.update { it.copy(loaderRevealProgress = 1f) }
            delay(560L)
            _uiState.update { it.copy(loaderVisible = false) }
        }
    }

    private fun attachPublicRealtimeListeners() {
        val sess = _uiState.value.session
        initialLoadCompletedAt = System.currentTimeMillis()
        firebaseRepo.attachRealtimeChatListener(
            isAdmin = sess.isAdmin,
            userChannel = sess.userChannel,
            onAdded = { msg ->
                if (msg.key.isNotBlank() && messageKeySet.contains(msg.key)) return@attachRealtimeChatListener
                val cur = _uiState.value.messages
                if (msg.key.isNotBlank() || cur.none { it.key == msg.key }) {
                    val updated = if (cur.isEmpty() || msg.timestamp >= cur.last().timestamp) {
                        cur + msg
                    } else {
                        (cur + msg).sortedBy { it.timestamp }
                    }
                    mergeMessagesAndUpdateRecent(updated)
                    scheduleChatCacheSave(sess.username, sess.userChannel, updated)
                    if (msg.name != sess.username && !seenMarkedKeys.contains(msg.key)) {
                        seenMarkedKeys.add(msg.key)
                        viewModelScope.launch { runCatching { network.markMessengerMessagesSeen(firebaseRepo.getMessengerIdToken(), listOf(msg.key)) } }
                    }
                    if (!isAppInForeground && msg.timestamp > initialLoadCompletedAt && msg.name != sess.username) {
                        maybePostLocalMessageNotification(msg)
                    }
                }
            },
            onChanged = { msg ->
                val updated = _uiState.value.messages.map { if (it.key == msg.key) msg else it }
                mergeMessagesAndUpdateRecent(updated)
            },
            onRemoved = { key ->
                messageKeySet.remove(key)
                val updated = _uiState.value.messages.filterNot { it.key == key }
                _uiState.update { it.copy(messages = updated) }
            }
        )
        // Mark initial latest 20 incoming messages as seen
        val toMark = _uiState.value.messages
            .takeLast(20)
            .filter { it.name != sess.username && !it.seenBy.containsKey(StringNormalizer.getFirebaseSafeUserKey(sess.username)) }
            .map { it.key }
        if (toMark.isNotEmpty()) {
            seenMarkedKeys.addAll(toMark)
            viewModelScope.launch { runCatching { network.markMessengerMessagesSeen(firebaseRepo.getMessengerIdToken(), toMark) } }
        }
    }

    private fun startDeferredHistoryLoad() {
        val curMsgs = _uiState.value.messages
        val oldest = curMsgs.minOfOrNull { it.timestamp } ?: return
        val sess = _uiState.value.session
        viewModelScope.launch {
            _uiState.update { it.copy(historyLoadProgress = 5) }
            val older = runCatching {
                firebaseRepo.loadOlderChatHistory(oldest, sess.isAdmin, sess.userChannel) { pct ->
                    _uiState.update { it.copy(historyLoadProgress = pct) }
                }
            }.getOrDefault(emptyList())
            if (older.isNotEmpty()) {
                val combined = withContext(Dispatchers.Default) {
                    (_uiState.value.messages + older)
                        .distinctBy { it.key }
                        .sortedBy { it.timestamp }
                }
                mergeMessagesAndUpdateRecent(combined)
            }
            _uiState.update { it.copy(historyLoadProgress = 100) }
            delay(1400L)
            _uiState.update { it.copy(historyLoadProgress = null) }
        }
    }

    private fun mergeMessagesAndUpdateRecent(list: List<ChatMessage>) {
        messageKeySet.clear()
        list.forEach { if (it.key.isNotBlank()) messageKeySet.add(it.key) }
        _uiState.update { it.copy(messages = list) }
        if (!StringNormalizer.isPrivateChannelId(_uiState.value.session.userChannel)) {
            firebaseRepo.observeReactions(list.map { it.key }.toSet()) { reactions ->
                _uiState.update { it.copy(reactionsByMessageKey = reactions) }
            }
        }
        rebuildRecentChats()
        preloadProfiles(list.map { it.name }.distinct())
    }

    private fun preloadProfiles(usernames: List<String>) {
        usernames
            .filter { it.isNotBlank() }
            .distinctBy { StringNormalizer.getFirebaseSafeUserKey(it) }
            .forEach { username ->
                val profileKey = StringNormalizer.getFirebaseSafeUserKey(username)
                if (!seenProfileUsers.add(profileKey)) return@forEach
                val cached = prefs.getCachedProfileImage(profileKey)
                if (!cached.isNullOrBlank()) {
                    _uiState.update { state ->
                        if (state.userProfileImages[profileKey] == cached) state
                        else state.copy(userProfileImages = state.userProfileImages + (profileKey to cached))
                    }
                }
                firebaseRepo.observeProfileImage(
                    username = username,
                    onUpdate = { imageUrl ->
                        prefs.saveCachedProfileImage(profileKey, imageUrl)
                        _uiState.update { state ->
                            val images = state.userProfileImages.toMutableMap()
                            if (imageUrl.isNullOrBlank()) images.remove(profileKey)
                            else images[profileKey] = imageUrl
                            state.copy(userProfileImages = images)
                        }
                        rebuildRecentChats()
                    },
                    onError = { _ ->
                        seenProfileUsers.remove(profileKey)
                    }
                )
            }
    }

    private var cacheSaveJob: Job? = null
    private var recentChatsJob: Job? = null

    /** Debounced, off-main-thread encrypted cache write (was running AES + JSON of 200 msgs on UI thread per message). */
    private fun scheduleChatCacheSave(username: String, channel: String, messages: List<ChatMessage>) {
        val key = chatCacheKey ?: return
        cacheSaveJob?.cancel()
        cacheSaveJob = viewModelScope.launch(Dispatchers.Default) {
            delay(800L)
            prefs.saveEncryptedChatCache(username, channel, messages, key)
        }
    }

    /** Coalesces bursts of updates (presence, new messages) into a single background rebuild. */
    private fun rebuildRecentChats() {
        if (recentChatsJob?.isActive == true) return
        recentChatsJob = viewModelScope.launch {
            delay(150L)
            val list = withContext(Dispatchers.Default) { computeRecentChats() }
            _uiState.update { it.copy(recentChats = list) }
        }
    }

    private fun computeRecentChats(): List<RecentChatUser> {
        val st = _uiState.value
        val sess = st.session
        val visits = prefs.getRecentChatVisits(sess.username)
        val onlineNames = st.onlineUsers.associateBy { StringNormalizer.normalizeName(it.username) }
        val lastFromMessages = st.messages
            .filter { !it.isGhost && it.name.isNotBlank() }
            .groupBy { it.name }
            .mapValues { (_, list) -> list.maxOf { it.timestamp } to (list.last().channel) }

        val allNames = (
            visits.keys +
                lastFromMessages.keys +
                if (sess.isAdmin) st.onlineUsers.map { it.username } else emptyList()
            ).distinct()

        val list = allNames.map { uname ->
            val online = onlineNames[StringNormalizer.normalizeName(uname)]
            val msgMeta = lastFromMessages[uname]
            val ts = maxOf(online?.lastActive ?: 0L, msgMeta?.first ?: 0L, visits[uname] ?: 0L)
            val safeKey = StringNormalizer.getFirebaseSafeUserKey(uname)
            RecentChatUser(
                username = uname,
                lastActive = ts,
                isOnline = online != null,
                channel = online?.channel ?: msgMeta?.second ?: "general",
                profileImage = st.userProfileImages[safeKey]
            )
        }.sortedByDescending { it.lastActive }
        return list
    }

    private fun startPresenceTracking() {
        val st = _uiState.value
        val sess = st.session
        if (sess.username.isBlank()) return
        val sessionId = presenceSessionId ?: "${sess.userId}_${UUID.randomUUID().toString().take(8)}".also {
            presenceSessionId = it
        }
        val deviceId = prefs.getOrCreateDeviceId()
        firebaseRepo.startPresence(
            presenceSessionId = sessionId,
            username = sess.username,
            userId = sess.userId,
            isAdmin = sess.isAdmin,
            userChannel = sess.userChannel,
            notificationsEnabled = st.settings.notificationsEnabled,
            currentDeviceEnabled = st.currentDeviceNotificationsEnabled,
            deviceId = deviceId
        )
        heartbeatJob?.cancel()
        heartbeatJob = viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                val cur = _uiState.value
                firebaseRepo.sendPresenceHeartbeat(sessionId, cur.session.username, cur.session.userChannel)
            }
        }
    }

    private fun syncOneSignalSubscription() {
        val st = _uiState.value
        val playerId = runCatching { OneSignal.User.pushSubscription.id }.getOrNull().orEmpty()
        if (playerId.isNotBlank() && st.session.username.isNotBlank()) {
            viewModelScope.launch {
                val idToken = runCatching { firebaseRepo.getMessengerIdToken() }.getOrNull() ?: return@launch
                network.saveOneSignalPlayerId(
                    idToken = idToken,
                    username = st.session.username,
                    playerId = playerId,
                    deviceId = prefs.getOrCreateDeviceId(),
                    deviceLabel = prefs.getDeviceLabel(),
                    enabled = st.settings.notificationsEnabled && st.currentDeviceNotificationsEnabled
                )
            }
        }
    }

    // ---- Private Channels E2EE Sync ----

    private fun startPrivatePollingLoop() {
        privatePollJob?.cancel()
        privateReconcileJob?.cancel()
        privateLatestCreatedAt = ""
        privatePollJob = viewModelScope.launch {
            while (isActive) {
                delay(3000L)
                syncPrivateMessages(fullHistory = false)
            }
        }
        privateReconcileJob = viewModelScope.launch {
            while (isActive) {
                delay(30_000L)
                syncPrivateMessages(fullHistory = true)
            }
        }
    }

    private suspend fun syncPrivateMessages(fullHistory: Boolean) {
        val sess = _uiState.value.session
        val pSess = currentPrivateSession ?: return
        val roomKey = runCatching { CryptoManager.fromBase64Url(pSess.roomKeyBase64Url) }.getOrNull() ?: return
        try {
            val records = network.privateFetchMessages(
                channelId = pSess.channelId,
                token = pSess.roomToken,
                after = if (fullHistory) "" else privateLatestCreatedAt
            )
            val decrypted = mutableListOf<ChatMessage>()
            for (rec in records) {
                val msg = runCatching {
                    val plain = CryptoManager.decryptPrivateJson(rec.iv, rec.ciphertext, roomKey)
                    val parsed = json.decodeFromString<ChatMessage>(plain)
                    hydratePrivateMedia(
                        parsed.copy(
                            key = rec.messageId,
                            id = parsed.id.ifBlank { rec.messageId },
                            channel = pSess.channelId
                        ),
                        roomKey
                    )
                }.getOrNull()
                if (msg != null) decrypted.add(msg)
                if (rec.createdAt > privateLatestCreatedAt) privateLatestCreatedAt = rec.createdAt
            }

            if (fullHistory) {
                val sorted = decrypted.sortedBy { it.timestamp }
                mergeMessagesAndUpdateRecent(sorted)
            } else if (decrypted.isNotEmpty()) {
                val map = _uiState.value.messages.associateBy { it.key }.toMutableMap()
                decrypted.forEach { map[it.key] = it }
                mergeMessagesAndUpdateRecent(map.values.sortedBy { it.timestamp })
            }
        } catch (e: ApiException) {
            if (e.statusCode == 401) {
                prefs.clearPrivateChannelSession(pSess.channelId)
                currentPrivateSession = null
                stopAllMessengerJobs()
                showToast("Private channel session expired. Enter password again.", ToastType.WARNING)
                _uiState.update { it.copy(route = AppRoute.PrivateChannelGate(pSess.channelId)) }
            }
        } catch (_: Exception) {
        }
    }

    private suspend fun hydratePrivateMedia(msg: ChatMessage, roomKey: ByteArray): ChatMessage {
        var hydrated = msg
        runCatching {
            if (msg.voiceMessage != null && !msg.voiceEncryptionIv.isNullOrBlank()) {
                val enc = network.downloadBytes(msg.voiceMessage.url)
                val dec = CryptoManager.decryptPrivateBytes(msg.voiceEncryptionIv, enc, roomKey)
                val mime = msg.voiceMimeType?.lowercase(Locale.ROOT).orEmpty()
                val fmt = msg.voiceMessage.format.lowercase(Locale.ROOT)
                val ext = when {
                    mime.contains("webm") || fmt == "webm" -> "webm"
                    mime.contains("ogg") || fmt == "ogg" -> "ogg"
                    mime.contains("mpeg") || mime.contains("mp3") || fmt == "mp3" -> "mp3"
                    else -> "m4a"
                }
                val f = File(getApplication<Application>().cacheDir, "priv_voice_${msg.id}.$ext")
                if (!f.exists()) f.writeBytes(dec)
                hydrated = hydrated.copy(voiceMessage = msg.voiceMessage.copy(url = Uri.fromFile(f).toString()))
            } else if (msg.fileData != null && !msg.fileData.encryptionIv.isNullOrBlank()) {
                val enc = network.downloadBytes(msg.fileData.url)
                val dec = CryptoManager.decryptPrivateBytes(msg.fileData.encryptionIv, enc, roomKey)
                val safe = StringNormalizer.sanitizeChatFileName(msg.fileData.name)
                val f = File(getApplication<Application>().cacheDir, "priv_file_${msg.id}_$safe")
                if (!f.exists()) f.writeBytes(dec)
                hydrated = hydrated.copy(fileData = msg.fileData.copy(url = Uri.fromFile(f).toString()))
            } else if (!msg.mediaUrl.isNullOrBlank() && !msg.mediaEncryptionIv.isNullOrBlank()) {
                val enc = network.downloadBytes(msg.mediaUrl)
                val dec = CryptoManager.decryptPrivateBytes(msg.mediaEncryptionIv, enc, roomKey)
                val mime = msg.mediaMimeType?.lowercase(Locale.ROOT).orEmpty()
                val ext = when {
                    mime.contains("webm") -> "webm"
                    msg.mediaType == "video" -> "mp4"
                    mime.contains("gif") -> "gif"
                    mime.contains("webp") -> "webp"
                    mime.contains("png") -> "png"
                    else -> "jpg"
                }
                val f = File(getApplication<Application>().cacheDir, "priv_media_${msg.id}.$ext")
                if (!f.exists()) f.writeBytes(dec)
                hydrated = hydrated.copy(mediaUrl = Uri.fromFile(f).toString())
            }
        }
        return hydrated
    }

    // ---- Composer, Sending, Editing, Replies, Slash Commands, Morse ----

    fun onComposerTextChanged(newText: String) {
        _uiState.update { it.copy(composerText = newText) }
        val sess = _uiState.value.session
        if (!StringNormalizer.isPrivateChannelId(sess.userChannel)) {
            if (newText.isNotEmpty()) {
                val now = System.currentTimeMillis()
                if (now - lastTypingSentAt > 900L) {
                    lastTypingSentAt = now
                    firebaseRepo.setTyping(sess.userId, sess.userChannel, sess.username)
                }
                typingTimeoutJob?.cancel()
                typingTimeoutJob = viewModelScope.launch {
                    delay(1500L)
                    lastTypingSentAt = 0L
                    firebaseRepo.clearTyping(sess.userId, sess.userChannel)
                }
            } else {
                lastTypingSentAt = 0L
                typingTimeoutJob?.cancel()
                firebaseRepo.clearTyping(sess.userId, sess.userChannel)
            }
        }

        // URL detection for live composer link preview
        linkPreviewJob?.cancel()
        val maybeUrl = newText.contains("http", ignoreCase = true) || newText.contains("www.", ignoreCase = true)
        val urlMatch = if (maybeUrl) composerUrlRegex.find(newText) else null
        if (urlMatch == null) {
            if (_uiState.value.composerLinkPreview != null) {
                _uiState.update { it.copy(composerLinkPreview = null) }
            }
        } else {
            val rawUrl = urlMatch.value
            linkPreviewJob = viewModelScope.launch {
                delay(500L)
                val lp = network.fetchLinkPreview(rawUrl)
                _uiState.update { it.copy(composerLinkPreview = lp) }
            }
        }
    }

    fun dismissComposerLinkPreview() {
        _uiState.update { it.copy(composerLinkPreview = null) }
    }

    fun startReplyTo(message: ChatMessage) {
        val snippet = when {
            message.text.isNotBlank() -> message.text.take(80)
            message.mediaType == "image" -> "📷 Photo"
            message.mediaType == "video" -> "🎥 Video"
            message.voiceMessage != null -> "🎤 Voice message"
            message.fileData != null -> "📎 ${message.fileData.name}"
            else -> "Message"
        }
        _uiState.update {
            it.copy(replyingTo = ReplyToData(id = message.id, sender = message.name, text = snippet), editingMessage = null)
        }
    }

    fun cancelReply() {
        _uiState.update { it.copy(replyingTo = null) }
    }

    fun startEditingMessage(message: ChatMessage) {
        _uiState.update {
            it.copy(editingMessage = message, replyingTo = null, composerText = message.text)
        }
    }

    fun cancelEditing() {
        _uiState.update { it.copy(editingMessage = null, composerText = "") }
    }

    fun toggleMorseMode() {
        _uiState.update { it.copy(morseModeEnabled = !it.morseModeEnabled, morseBuffer = "") }
    }

    fun toggleMorseSound() {
        _uiState.update { it.copy(morseSoundEnabled = !it.morseSoundEnabled) }
    }

    fun morseDot() {
        val st = _uiState.value
        MorseCodeEngine.playBeep(viewModelScope, 90, 650.0, st.morseSoundEnabled)
        _uiState.update { it.copy(morseBuffer = it.morseBuffer + ".") }
    }

    fun morseDash() {
        val st = _uiState.value
        MorseCodeEngine.playBeep(viewModelScope, 270, 650.0, st.morseSoundEnabled)
        _uiState.update { it.copy(morseBuffer = it.morseBuffer + "-") }
    }

    fun morseClearBuffer() {
        val st = _uiState.value
        if (st.morseBuffer.isNotEmpty()) {
            MorseCodeEngine.playBeep(viewModelScope, 50, 400.0, st.morseSoundEnabled)
        }
        _uiState.update { it.copy(morseBuffer = "") }
    }

    fun morseSpaceOrCommit() {
        val st = _uiState.value
        if (st.morseBuffer.isNotEmpty()) {
            val decoded = MorseCodeEngine.decode(st.morseBuffer)
            MorseCodeEngine.playBeep(viewModelScope, 60, 500.0, st.morseSoundEnabled)
            val appended = decoded ?: "[${st.morseBuffer}]"
            _uiState.update { it.copy(composerText = it.composerText + appended, morseBuffer = "") }
        } else {
            MorseCodeEngine.playBeep(viewModelScope, 40, 450.0, st.morseSoundEnabled)
            _uiState.update { it.copy(composerText = it.composerText + " ") }
        }
    }

    fun morseBackspace() {
        val st = _uiState.value
        if (st.morseBuffer.isNotEmpty()) {
            MorseCodeEngine.playBeep(viewModelScope, 50, 800.0, st.morseSoundEnabled)
            _uiState.update { it.copy(morseBuffer = it.morseBuffer.dropLast(1)) }
        } else if (st.composerText.isNotEmpty()) {
            MorseCodeEngine.playBeep(viewModelScope, 50, 800.0, st.morseSoundEnabled)
            _uiState.update { it.copy(composerText = it.composerText.dropLast(1)) }
        }
    }

    fun attachFileFromUri(uri: Uri) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val info = withContext(Dispatchers.IO) {
                val cr = ctx.contentResolver
                val mime = cr.getType(uri) ?: "application/octet-stream"
                var name = "attachment_${System.currentTimeMillis()}"
                var size = 0L
                cr.query(uri, null, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                        if (nameIdx >= 0) name = c.getString(nameIdx) ?: name
                        if (sizeIdx >= 0) size = c.getLong(sizeIdx)
                    }
                }
                val safeName = StringNormalizer.sanitizeChatFileName(name)
                val dest = File(ctx.cacheDir, "pending_${System.currentTimeMillis()}_$safeName")
                cr.openInputStream(uri)?.use { inp ->
                    FileOutputStream(dest).use { out -> inp.copyTo(out) }
                }
                if (size <= 0L) size = dest.length()
                PendingAttachment(
                    localPath = dest.absolutePath,
                    fileName = name,
                    mimeType = mime,
                    sizeBytes = size,
                    isImage = mime.startsWith("image/", ignoreCase = true),
                    isVideo = mime.startsWith("video/", ignoreCase = true),
                    isAudio = mime.startsWith("audio/", ignoreCase = true)
                )
            }
            if (info.isImage || info.isVideo) {
                val existing = _uiState.value.pendingAttachments
                val isDuplicate = withContext(Dispatchers.IO) {
                    val newBytes = File(info.localPath).readBytes()
                    existing.any { prev ->
                        prev.sizeBytes == info.sizeBytes && runCatching {
                            File(prev.localPath).readBytes().contentEquals(newBytes)
                        }.getOrDefault(false)
                    }
                }
                if (isDuplicate) {
                    showToast("This media is already attached.", ToastType.INFO)
                } else {
                    _uiState.update { it.copy(pendingAttachments = it.pendingAttachments + info) }
                    showToast("Media ready. Edit it or press Send to share it.", ToastType.INFO)
                }
            } else {
                // Non-image/video files upload & send immediately (matching login.js:13514)
                val reply = _uiState.value.replyingTo
                _uiState.update { it.copy(replyingTo = null) }
                uploadAndSendAttachment(info, "Shared a file: ${info.fileName}", reply)
            }
        }
    }

    fun replacePendingAttachmentFile(file: File, isVideo: Boolean) {
        val replacement = PendingAttachment(
            localPath = file.absolutePath,
            fileName = file.name,
            mimeType = if (isVideo) "video/mp4" else "image/png",
            sizeBytes = file.length(),
            isImage = !isVideo,
            isVideo = isVideo,
            isAudio = false
        )
        _uiState.update { st ->
            val rest = if (st.pendingAttachments.size > 1) st.pendingAttachments.drop(1) else emptyList()
            st.copy(pendingAttachments = listOf(replacement) + rest)
        }
    }

    fun clearPendingAttachment() {
        _uiState.update { it.copy(pendingAttachments = emptyList()) }
    }

    fun editMessageText(message: ChatMessage, newText: String) {
        val trimmed = newText.trim()
        if (trimmed.isEmpty()) return
        val sess = _uiState.value.session
        viewModelScope.launch {
            if (StringNormalizer.isPrivateChannelId(sess.userChannel)) {
                val nowTime = SimpleDateFormat("hh:mm a", Locale.US).format(Date())
                updatePrivateMessage(message.copy(text = trimmed, edited = true, time = nowTime))
            } else {
                firebaseRepo.editMessage(message.key, trimmed)
            }
        }
    }

    fun sendCurrentComposer(onRequestClearChatModal: (allChannels: Boolean) -> Unit) {
        val st = _uiState.value
        val trimmed = st.composerText.trim()

        // Slash Commands (matching login.js:9639-9707)
        when {
            trimmed.equals("/bug", ignoreCase = true) -> {
                _uiState.update { it.copy(composerText = "") }
                if (bugModeController.state.value.active) {
                    if (bugModeController.state.value.remoteForced) {
                        showToast("Bug Mode is currently controlled by an admin.", ToastType.WARNING)
                    } else {
                        bugModeController.deactivate()
                    }
                } else {
                    bugModeController.activate(st.session.username, st.session.userChannel, st.messages, chatCacheKey)
                }
                return
            }
            trimmed.equals("/update", ignoreCase = true) -> {
                _uiState.update { it.copy(composerText = "") }
                if (StringNormalizer.isPrivateChannelId(st.session.userChannel)) {
                    showToast("AI chat-history tools are not available in private channels.", ToastType.WARNING)
                } else {
                    showToast("Sending complete chat history to AI...", ToastType.INFO)
                    bugModeController.forceAiRefresh(st.session.username, st.messages, chatCacheKey)
                }
                return
            }
            trimmed.equals("/aidel", ignoreCase = true) -> {
                _uiState.update { it.copy(composerText = "") }
                bugModeController.clearAiData(st.session.username)
                return
            }
            trimmed.equals("/morse", ignoreCase = true) -> {
                _uiState.update { it.copy(composerText = "") }
                toggleMorseMode()
                return
            }
            trimmed == "/clear chat" -> {
                _uiState.update { it.copy(composerText = "") }
                if (StringNormalizer.isPrivateChannelId(st.session.userChannel)) {
                    showToast("Clear chat is not available in private channels yet.", ToastType.WARNING)
                } else {
                    onRequestClearChatModal(false)
                }
                return
            }
            trimmed == "/clear all channels" && st.session.isAdmin -> {
                _uiState.update { it.copy(composerText = "") }
                onRequestClearChatModal(true)
                return
            }
        }

        // Editing Existing Message
        val editing = st.editingMessage
        if (editing != null) {
            if (trimmed.isEmpty()) return
            _uiState.update { it.copy(editingMessage = null, composerText = "") }
            editMessageText(editing, trimmed)
            return
        }

        // Pending Media Upload (send text message first if present, then each pending media item)
        val pendingList = st.pendingAttachments
        if (pendingList.isNotEmpty()) {
            val reply = st.replyingTo
            val linkPreview = st.composerLinkPreview
            _uiState.update {
                it.copy(
                    pendingAttachments = emptyList(),
                    composerText = "",
                    replyingTo = null,
                    composerLinkPreview = null
                )
            }
            firebaseRepo.clearTyping(st.session.userId, st.session.userChannel)
            if (trimmed.isNotEmpty()) {
                val now = System.currentTimeMillis()
                persistNewMessage(
                    ChatMessage(
                        id = "msg_${now}_${st.session.userId}",
                        name = st.session.username,
                        userId = st.session.userId,
                        text = trimmed,
                        time = SimpleDateFormat("hh:mm a", Locale.US).format(Date(now)),
                        timestamp = now,
                        channel = st.session.userChannel,
                        replyTo = reply,
                        linkPreview = linkPreview
                    )
                )
            }
            viewModelScope.launch {
                pendingList.forEachIndexed { index, att ->
                    uploadAndSendAttachmentSync(att, "", if (index == 0 && trimmed.isEmpty()) reply else null)
                }
            }
            return
        }

        if (trimmed.isEmpty()) return
        val reply = st.replyingTo
        val linkPreview = st.composerLinkPreview
        _uiState.update { it.copy(composerText = "", replyingTo = null, composerLinkPreview = null) }
        firebaseRepo.clearTyping(st.session.userId, st.session.userChannel)

        val now = System.currentTimeMillis()
        val msg = ChatMessage(
            id = "msg_${now}_${st.session.userId}",
            name = st.session.username,
            userId = st.session.userId,
            text = trimmed,
            time = SimpleDateFormat("hh:mm a", Locale.US).format(Date(now)),
            timestamp = now,
            channel = st.session.userChannel,
            replyTo = reply,
            linkPreview = linkPreview
        )
        persistNewMessage(msg)
    }

    fun sendGiphyMedia(url: String) {
        val st = _uiState.value
        val sess = st.session
        val reply = st.replyingTo
        _uiState.update { it.copy(replyingTo = null) }
        val now = System.currentTimeMillis()
        val msg = ChatMessage(
            id = "msg_${now}_${sess.userId}",
            name = sess.username,
            userId = sess.userId,
            text = "",
            time = SimpleDateFormat("hh:mm a", Locale.US).format(Date(now)),
            timestamp = now,
            channel = sess.userChannel,
            replyTo = reply,
            mediaType = "image",
            mediaUrl = url
        )
        persistNewMessage(msg)
    }

    fun sendEditedMediaFile(file: File, captionText: String, isVideo: Boolean) {
        val att = PendingAttachment(
            localPath = file.absolutePath,
            fileName = file.name,
            mimeType = if (isVideo) "video/mp4" else "image/png",
            sizeBytes = file.length(),
            isImage = !isVideo,
            isVideo = isVideo,
            isAudio = false
        )
        uploadAndSendAttachment(att, captionText, _uiState.value.replyingTo)
    }

    fun sendEditedVideoResult(res: VideoEditResult) {
        val label = when {
            res.isTrimmed && res.isMuted -> "Trimmed & muted video"
            res.isTrimmed -> "Trimmed video"
            res.isMuted -> "Muted video"
            else -> "Video"
        }
        sendEditedMediaFile(res.outputFile, label, isVideo = true)
    }

    private fun uploadAndSendAttachment(att: PendingAttachment, caption: String, reply: ReplyToData?) {
        viewModelScope.launch {
            uploadAndSendAttachmentSync(att, caption, reply)
        }
    }

    private suspend fun uploadAndSendAttachmentSync(att: PendingAttachment, caption: String, reply: ReplyToData?) {
        val sess = _uiState.value.session
        val isPrivate = StringNormalizer.isPrivateChannelId(sess.userChannel)
        val file = File(att.localPath)
        if (!file.exists()) {
            showToast("Attachment file no longer exists.", ToastType.ERROR)
            return
        }

        try {
            _uiState.update { it.copy(uploadProgress = 0.05f, uploadProgressText = "Uploading ${att.fileName}...") }
            val now = System.currentTimeMillis()
            val timeStr = SimpleDateFormat("hh:mm a", Locale.US).format(Date(now))
            val msgId = "msg_${now}_${sess.userId}"

                if (isPrivate) {
                    val roomKey = CryptoManager.fromBase64Url(currentPrivateSession!!.roomKeyBase64Url)
                    val (ivB64, cipherBytes) = withContext(Dispatchers.Default) {
                        CryptoManager.encryptPrivateBytes(file.readBytes(), roomKey)
                    }
                    val cld = network.uploadBytesToCloudinary(
                        bytes = cipherBytes,
                        fileName = "private-${UUID.randomUUID()}.bin",
                        mimeType = "application/octet-stream",
                        resourceType = "raw"
                    ) { p -> _uiState.update { it.copy(uploadProgress = p) } }

                    val msg = when {
                        att.isImage -> ChatMessage(
                            id = msgId, name = sess.username, userId = sess.userId, text = caption,
                            time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                            mediaType = "image", mediaUrl = cld.secureUrl,
                            mediaEncryptionIv = ivB64, mediaMimeType = att.mimeType,
                            storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                        )
                        att.isVideo -> ChatMessage(
                            id = msgId, name = sess.username, userId = sess.userId, text = caption,
                            time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                            mediaType = "video", mediaUrl = cld.secureUrl,
                            mediaEncryptionIv = ivB64, mediaMimeType = att.mimeType,
                            storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                        )
                        else -> ChatMessage(
                            id = msgId, name = sess.username, userId = sess.userId, text = caption,
                            time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                            fileData = FileAttachmentData(
                                name = att.fileName, size = att.sizeBytes, url = cld.secureUrl,
                                type = att.mimeType, storage = "cloudinary", publicId = cld.publicId,
                                resourceType = cld.resourceType, encryptionIv = ivB64
                            )
                        )
                    }
                    persistPrivateMessage(msg)
                } else {
                    val isDocOrArchive = Regex("\\.(pdf|docx?|xlsx?|pptx?|txt|csv|zip|rar|7z)$", RegexOption.IGNORE_CASE)
                        .containsMatchIn(att.fileName)
                    if (!att.isImage && !att.isVideo && !att.isAudio && isDocOrArchive) {
                        val supa = network.uploadFileToSupabase(
                            file = file,
                            userId = sess.userId,
                            originalName = att.fileName,
                            mimeType = att.mimeType
                        ) { p -> _uiState.update { it.copy(uploadProgress = p) } }
                        val msg = ChatMessage(
                            id = msgId, name = sess.username, userId = sess.userId, text = caption,
                            time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                            fileData = FileAttachmentData(
                                name = att.fileName, size = att.sizeBytes, url = supa.publicUrl,
                                type = att.mimeType, storage = "supabase", storagePath = supa.storagePath
                            )
                        )
                        firebaseRepo.sendMessage(msg)
                    } else {
                        val resType = when {
                            att.isImage -> "image"
                            att.isVideo || att.isAudio -> "video"
                            else -> "raw"
                        }
                        val cld = network.uploadFileToCloudinary(
                            file = file,
                            fileName = att.fileName,
                            mimeType = att.mimeType,
                            resourceType = resType
                        ) { p -> _uiState.update { it.copy(uploadProgress = p) } }

                        val msg = when {
                            att.isImage -> ChatMessage(
                                id = msgId, name = sess.username, userId = sess.userId, text = caption,
                                time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                                mediaType = "image", mediaUrl = cld.secureUrl,
                                storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                            )
                            att.isVideo -> ChatMessage(
                                id = msgId, name = sess.username, userId = sess.userId, text = caption,
                                time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                                mediaType = "video", mediaUrl = cld.secureUrl,
                                storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                            )
                            att.isAudio -> ChatMessage(
                                id = msgId, name = sess.username, userId = sess.userId, text = caption,
                                time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                                mediaType = "audio", mediaUrl = cld.secureUrl,
                                storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                            )
                            else -> ChatMessage(
                                id = msgId, name = sess.username, userId = sess.userId, text = caption,
                                time = timeStr, timestamp = now, channel = sess.userChannel, replyTo = reply,
                                fileData = FileAttachmentData(
                                    name = att.fileName, size = att.sizeBytes, url = cld.secureUrl,
                                    type = att.mimeType, storage = "cloudinary", publicId = cld.publicId,
                                    format = cld.format, resourceType = cld.resourceType
                                )
                            )
                        }
                        firebaseRepo.sendMessage(msg)
                    }
                }
            firebaseRepo.logActivity("file_shared", mapOf("name" to att.fileName, "size" to att.sizeBytes))
        } catch (e: Exception) {
            showToast(e.message ?: "Upload failed.", ToastType.ERROR)
        } finally {
            _uiState.update { it.copy(uploadProgress = null) }
        }
    }

    // ---- Voice Recording ----

    @Suppress("DEPRECATION")
    fun startVoiceRecording() {
        val ctx = getApplication<Application>()
        runCatching {
            val out = File(ctx.cacheDir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(ctx)
            } else {
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(96000)
                setAudioSamplingRate(44100)
                setOutputFile(out.absolutePath)
                prepare()
                start()
            }
            voiceRecorder = recorder
            voiceOutputFile = out
            _uiState.update { it.copy(isRecordingVoice = true, recordingSeconds = 0) }
            recordingTimerJob?.cancel()
            recordingTimerJob = viewModelScope.launch {
                while (isActive) {
                    delay(1000L)
                    _uiState.update { it.copy(recordingSeconds = it.recordingSeconds + 1) }
                }
            }
        }.onFailure {
            showToast("Unable to start microphone: ${it.message}", ToastType.ERROR)
        }
    }

    fun cancelVoiceRecording() {
        recordingTimerJob?.cancel()
        runCatching { voiceRecorder?.stop() }
        runCatching { voiceRecorder?.release() }
        voiceRecorder = null
        voiceOutputFile?.delete()
        voiceOutputFile = null
        _uiState.update { it.copy(isRecordingVoice = false, recordingSeconds = 0) }
    }

    fun stopAndSendVoiceRecording() {
        recordingTimerJob?.cancel()
        val recordedSeconds = _uiState.value.recordingSeconds
        val out = voiceOutputFile
        runCatching { voiceRecorder?.stop() }
        runCatching { voiceRecorder?.release() }
        voiceRecorder = null
        voiceOutputFile = null
        _uiState.update { it.copy(isRecordingVoice = false, recordingSeconds = 0) }
        if (out == null || !out.exists()) return

        viewModelScope.launch {
            val durSec = withContext(Dispatchers.IO) {
                runCatching {
                    val mmr = MediaMetadataRetriever()
                    mmr.setDataSource(out.absolutePath)
                    val ms = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toDoubleOrNull() ?: 0.0
                    mmr.release()
                    if (ms > 0) ms / 1000.0 else recordedSeconds.toDouble().coerceAtLeast(1.0)
                }.getOrDefault(recordedSeconds.toDouble().coerceAtLeast(1.0))
            }

            val sess = _uiState.value.session
            val isPrivate = StringNormalizer.isPrivateChannelId(sess.userChannel)
            val now = System.currentTimeMillis()
            val timeStr = SimpleDateFormat("hh:mm a", Locale.US).format(Date(now))
            val msgId = "msg_${now}_${sess.userId}"

            try {
                _uiState.update { it.copy(uploadProgress = 0.2f) }
                if (isPrivate) {
                    val roomKey = CryptoManager.fromBase64Url(currentPrivateSession!!.roomKeyBase64Url)
                    val (ivB64, cipherBytes) = withContext(Dispatchers.Default) {
                        CryptoManager.encryptPrivateBytes(out.readBytes(), roomKey)
                    }
                    val cld = network.uploadBytesToCloudinary(
                        bytes = cipherBytes,
                        fileName = "private-voice-${UUID.randomUUID()}.bin",
                        mimeType = "application/octet-stream",
                        resourceType = "raw"
                    ) { p -> _uiState.update { it.copy(uploadProgress = p) } }
                    persistPrivateMessage(
                        ChatMessage(
                            id = msgId, name = sess.username, userId = sess.userId, text = "",
                            time = timeStr, timestamp = now, channel = sess.userChannel,
                            voiceMessage = VoiceMessageData(url = cld.secureUrl, duration = durSec, format = "m4a", deviceSent = true),
                            voiceEncryptionIv = ivB64, voiceMimeType = "audio/mp4",
                            storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                        )
                    )
                } else {
                    val cld = network.uploadFileToCloudinary(
                        file = out,
                        fileName = out.name,
                        mimeType = "audio/mp4",
                        resourceType = "video"
                    ) { p -> _uiState.update { it.copy(uploadProgress = p) } }
                    firebaseRepo.sendMessage(
                        ChatMessage(
                            id = msgId, name = sess.username, userId = sess.userId, text = "",
                            time = timeStr, timestamp = now, channel = sess.userChannel,
                            voiceMessage = VoiceMessageData(url = cld.secureUrl, duration = durSec, format = "m4a", deviceSent = true),
                            storage = "cloudinary", publicId = cld.publicId, resourceType = cld.resourceType
                        )
                    )
                }
            } catch (e: Exception) {
                showToast(e.message ?: "Failed to send voice message.", ToastType.ERROR)
            } finally {
                _uiState.update { it.copy(uploadProgress = null) }
            }
        }
    }

    private fun persistNewMessage(msg: ChatMessage) {
        viewModelScope.launch {
            try {
                if (StringNormalizer.isPrivateChannelId(msg.channel)) {
                    persistPrivateMessage(msg)
                } else {
                    firebaseRepo.sendMessage(msg)
                }
                firebaseRepo.logActivity("message_sent", mapOf("channel" to msg.channel))
            } catch (e: Exception) {
                showToast(e.message ?: "Failed to send message.", ToastType.ERROR)
            }
        }
    }

    private suspend fun persistPrivateMessage(msg: ChatMessage) {
        val pSess = currentPrivateSession ?: return
        val roomKey = CryptoManager.fromBase64Url(pSess.roomKeyBase64Url)
        val cleanPayload = json.encodeToString(msg)
        val wrapped = withContext(Dispatchers.Default) { CryptoManager.encryptPrivateJson(cleanPayload, roomKey) }
        val messageId = msg.id.replace(Regex("[^A-Za-z0-9_-]"), "_").take(120)
        network.privatePostMessage(pSess.channelId, pSess.roomToken, messageId, wrapped.iv, wrapped.ciphertext)
        syncPrivateMessages(fullHistory = false)
    }

    private suspend fun updatePrivateMessage(msg: ChatMessage) {
        val pSess = currentPrivateSession ?: return
        val roomKey = CryptoManager.fromBase64Url(pSess.roomKeyBase64Url)
        val wrapped = withContext(Dispatchers.Default) {
            CryptoManager.encryptPrivateJson(json.encodeToString(msg), roomKey)
        }
        network.privateUpdateMessage(pSess.channelId, pSess.roomToken, msg.key, wrapped.iv, wrapped.ciphertext)
        syncPrivateMessages(fullHistory = false)
    }

    fun deleteMessage(message: ChatMessage) {
        val sess = _uiState.value.session
        viewModelScope.launch {
            runCatching {
                if (StringNormalizer.isPrivateChannelId(sess.userChannel)) {
                    val pSess = currentPrivateSession ?: return@launch
                    network.privateDeleteMessage(pSess.channelId, pSess.roomToken, message.key)
                    syncPrivateMessages(fullHistory = true)
                } else {
                    firebaseRepo.deleteMessage(message.key)
                }
                showToast("Message deleted", ToastType.SUCCESS)
            }.onFailure {
                showToast("Failed to delete message", ToastType.ERROR)
            }
        }
    }

    fun toggleReaction(message: ChatMessage, emoji: String) {
        val sess = _uiState.value.session
        prefs.saveRecentReaction(emoji)
        if (StringNormalizer.isPrivateChannelId(sess.userChannel)) {
            val reactions = message.reactions.toMutableMap()
            val users = reactions[emoji]?.toMutableList() ?: mutableListOf()
            val identity = "${sess.username}:${sess.userId}"
            if (users.contains(identity)) users.remove(identity) else users.add(identity)
            if (users.isEmpty()) reactions.remove(emoji) else reactions[emoji] = users
            val updated = message.copy(reactions = reactions)
            _uiState.update { st ->
                st.copy(messages = st.messages.map { if (it.key == message.key) updated else it })
            }
            viewModelScope.launch { updatePrivateMessage(updated) }
        } else {
            viewModelScope.launch {
                runCatching {
                    val idToken = firebaseRepo.getMessengerIdToken()
                    network.toggleMessengerReaction(idToken, message.key, emoji)
                }.onFailure {
                    showToast(it.message ?: "Failed to update reaction.", ToastType.ERROR)
                }
            }
        }
    }

    fun clearAllChannelsConfirmed() {
        if (!_uiState.value.session.isAdmin) return
        viewModelScope.launch {
            runCatching {
                firebaseRepo.clearAllChannels()
                showToast("All channels cleared!", ToastType.SUCCESS)
            }.onFailure {
                showToast("Unable to clear all channels.", ToastType.ERROR)
            }
        }
    }

    fun clearCurrentChat() {
        val sess = _uiState.value.session
        viewModelScope.launch {
            runCatching {
                if (StringNormalizer.isPrivateChannelId(sess.userChannel)) {
                    val pSess = currentPrivateSession ?: return@launch
                    network.privateClearMessages(pSess.channelId, pSess.roomToken)
                    _uiState.update { it.copy(messages = emptyList()) }
                } else {
                    firebaseRepo.clearChannelMessages(sess.userChannel, sess.isAdmin, sess.userId)
                }
                showToast("Chat cleared", ToastType.SUCCESS)
            }.onFailure {
                showToast("Unable to clear chat.", ToastType.ERROR)
            }
        }
    }

    // ---- Settings, Profile Picture, Background, Username, Security ----

    fun toggleTheme() {
        val next = if (_uiState.value.settings.theme == "dark") "light" else "dark"
        updateAndSaveSettings { it.copy(theme = next) }
    }

    private var betterUiSaveJob: Job? = null

    fun toggleBetterUi(enabled: Boolean) {
        updateAndSaveSettings { it.copy(betterUiEnabled = enabled, betterUi = it.betterUi.copy(enabled = enabled)) }
    }

    fun updateBetterUiConfig(cfg: BetterUiConfig, saveToFirebase: Boolean = true) {
        val sess = _uiState.value.session
        val next = _uiState.value.settings.copy(betterUi = cfg.copy(enabled = _uiState.value.settings.betterUiEnabled))
        prefs.saveCachedUserSettings(sess.username, next)
        _uiState.update { it.copy(settings = next) }
        if (saveToFirebase && sess.username.isNotBlank()) {
            betterUiSaveJob?.cancel()
            betterUiSaveJob = viewModelScope.launch {
                delay(280L)
                firebaseRepo.saveUserSettings(sess.username, _uiState.value.settings)
            }
        }
    }

    fun restoreBetterUiDefaults() {
        updateAndSaveSettings {
            val def = BetterUiConfig(enabled = it.betterUiEnabled)
            it.copy(betterUi = def)
        }
        showToast("Better UI restored to defaults", ToastType.SUCCESS)
    }

    fun selectChatBackgroundPreset(preset: String) {
        updateAndSaveSettings { it.copy(chatBackground = preset) }
    }

    fun setLoadingScreenTheme(dynamic: Boolean, theme: String) {
        updateAndSaveSettings { it.copy(loadingThemeDynamic = dynamic, loadingTheme = theme) }
    }

    fun toggleCurrentDeviceNotifications(enabled: Boolean) {
        prefs.setCurrentDeviceNotificationsEnabled(enabled)
        _uiState.update { it.copy(currentDeviceNotificationsEnabled = enabled) }
        val st = _uiState.value
        if (enabled && !st.settings.notificationsEnabled) {
            updateAndSaveSettings { it.copy(notificationsEnabled = true) }
        }
        syncOneSignalSubscription()
        showToast(if (enabled) "Notifications enabled for this device" else "Notifications disabled for this device", ToastType.SUCCESS)
    }

    fun toggleNotificationsEnabled(enabled: Boolean) {
        updateAndSaveSettings { it.copy(notificationsEnabled = enabled) }
        syncOneSignalSubscription()
        startPresenceTracking()
        showToast(if (enabled) "Notifications enabled for general chat" else "Notifications disabled", ToastType.SUCCESS)
    }

    fun toggleRemoteDeviceNotification(deviceKey: String, enabled: Boolean) {
        val uname = _uiState.value.session.username
        viewModelScope.launch {
            firebaseRepo.toggleDeviceNotification(uname, deviceKey, enabled)
        }
    }

    fun uploadProfilePictureFromUri(uri: Uri) {
        uploadSettingsImage(uri, isProfile = true)
    }

    fun uploadCustomBackgroundFromUri(uri: Uri) {
        uploadSettingsImage(uri, isProfile = false)
    }

    private fun uploadSettingsImage(uri: Uri, isProfile: Boolean) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val bytes = withContext(Dispatchers.IO) {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            } ?: return@launch
            if (bytes.size > 5 * 1024 * 1024) {
                showToast("Image must be 5 MB or smaller.", ToastType.ERROR)
                return@launch
            }
            try {
                showToast("Uploading image...", ToastType.INFO)
                val cld = network.uploadBytesToCloudinary(
                    bytes = bytes,
                    fileName = if (isProfile) "avatar_${System.currentTimeMillis()}.jpg" else "bg_${System.currentTimeMillis()}.jpg",
                    mimeType = "image/jpeg",
                    resourceType = "image"
                )
                updateAndSaveSettings { s ->
                    if (isProfile) s.copy(profileImage = cld.secureUrl)
                    else s.copy(chatBackground = "custom", chatBackgroundCustom = cld.secureUrl)
                }
                showToast(if (isProfile) "Profile picture updated!" else "Custom background updated!", ToastType.SUCCESS)
            } catch (e: Exception) {
                showToast(e.message ?: "Image upload failed.", ToastType.ERROR)
            }
        }
    }

    fun changeUsername(newName: String) {
        val cur = _uiState.value.session
        if (newName == cur.username || newName.isBlank()) return
        viewModelScope.launch {
            try {
                val idToken = firebaseRepo.getMessengerIdToken()
                val (customToken, effectiveName) = network.renameMessengerUsername(idToken, newName)
                firebaseRepo.signInMessenger(customToken)
                val oldSettings = _uiState.value.settings
                prefs.updateUsernameInSession(effectiveName)
                val newSess = cur.copy(username = effectiveName)
                _uiState.update { it.copy(session = newSess) }
                firebaseRepo.saveUserSettings(effectiveName, oldSettings)
                firebaseRepo.updateUsernameInMessages(cur.userId, effectiveName, cur.isAdmin, cur.userChannel)
                firebaseRepo.observeUserSettings(effectiveName) { live ->
                    prefs.saveCachedUserSettings(effectiveName, live)
                    _uiState.update { it.copy(settings = live) }
                }
                firebaseRepo.observeDeviceNotifications(effectiveName) { list ->
                    _uiState.update { it.copy(devices = list) }
                }
                firebaseRepo.observeCrazyModeUsers(
                    currentUsername = effectiveName,
                    isAdmin = cur.isAdmin,
                    onSelfRemoteChanged = { active ->
                        val st = _uiState.value
                        if (active) {
                            bugModeController.activate(st.session.username, st.session.userChannel, st.messages, chatCacheKey, remoteForced = true)
                        } else if (bugModeController.state.value.remoteForced) {
                            bugModeController.deactivate(silent = false)
                        }
                    },
                    onActiveMapChanged = { map ->
                        _uiState.update { it.copy(crazyActiveMap = map) }
                    }
                )
                startPresenceTracking()
                showToast("Username changed to $effectiveName", ToastType.SUCCESS)
            } catch (e: Exception) {
                showToast(e.message ?: "Could not change username.", ToastType.ERROR)
            }
        }
    }

    fun addSecurePassword(newPassword: String) {
        val uname = _uiState.value.session.username
        viewModelScope.launch {
            runCatching {
                val idToken = firebaseRepo.getMessengerIdToken()
                network.changeMessengerPassword(idToken, newPassword)
                chatCacheKey = withContext(Dispatchers.Default) {
                    CryptoManager.deriveChatCacheKey(uname, newPassword)
                }
                showToast("Secure password saved!", ToastType.SUCCESS)
            }.onFailure {
                showToast(it.message ?: "Failed to save password.", ToastType.ERROR)
            }
        }
    }

    fun fetchOtherUsersBetterUiPresets() {
        val uname = _uiState.value.session.username
        viewModelScope.launch {
            val list = runCatching {
                val idToken = firebaseRepo.getMessengerIdToken()
                val response = network.fetchSharedBetterUiSettings(idToken)
                firebaseRepo.parseOtherUsersBetterUi(response.optJSONObject("users") ?: org.json.JSONObject(), uname)
            }.getOrDefault(emptyList())
            _uiState.update { it.copy(otherBetterUiPresets = list) }
        }
    }

    fun fetchRegisteredUsersForAdmin() {
        viewModelScope.launch {
            val list = runCatching { firebaseRepo.fetchAllUsersForAdmin() }.getOrDefault(emptyList())
            _uiState.update { it.copy(registeredUsers = list) }
        }
    }

    fun impersonateUserByAdmin(target: RegisteredUserEntry) {
        val cur = _uiState.value.session
        if (!cur.isAdmin) return
        stopAllMessengerJobs()
        val newSess = cur.copy(username = target.username, isAdmin = true)
        prefs.saveSession(newSess)
        _uiState.update { it.copy(session = newSess) }
        enterMessengerAndStartLoader()
        showToast("Switched to user ${target.username}", ToastType.SUCCESS)
    }

    fun switchToChannel(rawCode: String) {
        val cur = _uiState.value.session
        val target = when {
            rawCode.equals("general", ignoreCase = true) -> "general"
            rawCode.equals("admin", ignoreCase = true) && cur.isAdmin -> "admin"
            Regex("^p-\\d{3}$", RegexOption.IGNORE_CASE).matches(rawCode.trim()) -> rawCode.trim().lowercase()
            Regex("^\\d{3}$").matches(rawCode.trim()) -> rawCode.trim()
            Regex("^ch-\\d{3}$", RegexOption.IGNORE_CASE).matches(rawCode.trim()) -> rawCode.trim().drop(3)
            else -> rawCode.trim()
        }
        if (target == cur.userChannel) return

        stopAllMessengerJobs()
        prefs.updateChannelInSession(target)
        val nextSession = cur.copy(
            userChannel = target,
            previousNonPrivateChannel = if (StringNormalizer.isPrivateChannelId(target)) cur.previousNonPrivateChannel else target
        )
        _uiState.update { it.copy(session = nextSession) }

        if (StringNormalizer.isPrivateChannelId(target)) {
            val cachedPriv = prefs.getPrivateChannelSession(target)
            if (cachedPriv != null) {
                currentPrivateSession = cachedPriv
                enterMessengerAndStartLoader()
            } else {
                _uiState.update { it.copy(route = AppRoute.PrivateChannelGate(target)) }
            }
        } else {
            currentPrivateSession = null
            enterMessengerAndStartLoader()
        }
    }

    fun kickAndPurgeUser(targetUsername: String) {
        viewModelScope.launch {
            firebaseRepo.kickAndPurgeUserByAdmin(targetUsername)
            showToast("Removed $targetUsername and deleted their messages", ToastType.SUCCESS)
        }
    }

    fun deleteRecentUserMessages(targetUsername: String) {
        viewModelScope.launch {
            firebaseRepo.deleteAllMessagesFromUser(targetUsername)
            showToast("Deleted messages from $targetUsername", ToastType.SUCCESS)
        }
    }

    fun summonUser(targetUsername: String, reason: String) {
        val sender = _uiState.value.session.username
        viewModelScope.launch {
            runCatching {
                val idToken = firebaseRepo.getMessengerIdToken()
                val resp = network.summonUser(idToken, targetUsername, sender, reason)
                showToast(resp, ToastType.SUCCESS)
            }.onFailure { err ->
                showToast(err.message ?: "Failed to summon $targetUsername", ToastType.ERROR)
            }
        }
    }

    fun setRemoteCrazyAll(active: Boolean) {
        val st = _uiState.value
        val keys = if (active) {
            st.crazyOnlineUsers.filterNot { it.isAdmin }.map { it.userKey }
        } else {
            st.crazyOnlineUsers.map { it.userKey }
        }
        viewModelScope.launch {
            firebaseRepo.setRemoteCrazyModeBatch(keys, active, st.session.username)
        }
    }

    fun setRemoteCrazyUser(userKey: String, active: Boolean) {
        val uname = _uiState.value.session.username
        viewModelScope.launch {
            firebaseRepo.setRemoteCrazyMode(userKey, active, uname)
        }
    }

    fun answerToroshiaQuestion(question: String, answer: String) {
        bugModeController.dismissAiQuestion()
        val sess = _uiState.value.session
        val now = System.currentTimeMillis()
        persistNewMessage(
            ChatMessage(
                id = "msg_${now}_${sess.userId}",
                name = sess.username,
                userId = sess.userId,
                text = "Re: \"$question\"\n$answer",
                time = SimpleDateFormat("hh:mm a", Locale.US).format(Date(now)),
                timestamp = now,
                channel = sess.userChannel
            )
        )
    }

    // ---- Utilities: Copy, Download, Clear Cache, Export Chat ----

    fun copyTextToClipboard(text: String) {
        val cm = getApplication<Application>().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Message", text))
        _uiState.update { it.copy(copyNotificationText = "Message copied to clipboard!") }
        viewModelScope.launch {
            delay(2200L)
            _uiState.update { it.copy(copyNotificationText = null) }
        }
    }

    fun downloadUserProfile(username: String, profileImageUrl: String?) {
        if (!profileImageUrl.isNullOrBlank()) {
            val ext = when {
                profileImageUrl.contains("image/png", true) || profileImageUrl.contains(".png", true) -> "png"
                profileImageUrl.contains("image/webp", true) || profileImageUrl.contains(".webp", true) -> "webp"
                profileImageUrl.contains("image/gif", true) || profileImageUrl.contains(".gif", true) -> "gif"
                else -> "jpg"
            }
            downloadMediaToDevice(profileImageUrl, "profile_${username}.$ext")
        } else {
            val nowIso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date())
            val jsonText = "{\n  \"username\": \"$username\",\n  \"downloadedAt\": \"$nowIso\",\n  \"source\": \"Chat Application\"\n}"
            val safeName = StringNormalizer.sanitizeChatFileName("profile_${username}.json")
            viewModelScope.launch {
                val ctx = getApplication<Application>()
                runCatching {
                    withContext(Dispatchers.IO) {
                        val bytes = jsonText.toByteArray(Charsets.UTF_8)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            val values = ContentValues().apply {
                                put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                                put(MediaStore.Downloads.MIME_TYPE, "application/json")
                                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                            }
                            val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                                ?: error("Cannot create Downloads entry")
                            ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                        } else {
                            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                            dir.mkdirs()
                            File(dir, safeName).writeBytes(bytes)
                        }
                    }
                    showToast("Saved $safeName to Downloads", ToastType.SUCCESS)
                }.onFailure { err ->
                    showToast("Download failed: ${err.message}", ToastType.ERROR)
                }
            }
        }
    }

    fun clearAppCache() {
        val ctx = getApplication<Application>()
        prefs.clearAllChatCaches()
        runCatching {
            SingletonImageLoader.get(ctx).diskCache?.clear()
            SingletonImageLoader.get(ctx).memoryCache?.clear()
            ctx.cacheDir.listFiles()?.forEach { f ->
                if (!f.name.startsWith("pending_")) f.deleteRecursively()
            }
        }
        showToast("Site & media cache cleared!", ToastType.SUCCESS)
    }

    fun downloadMediaToDevice(urlOrPath: String, fileName: String) {
        viewModelScope.launch {
            val ctx = getApplication<Application>()
            val safeName = StringNormalizer.sanitizeChatFileName(fileName)
            runCatching {
                showToast("Downloading $safeName...", ToastType.INFO)
                val bytes = withContext(Dispatchers.IO) {
                    when {
                        urlOrPath.startsWith("data:", ignoreCase = true) -> {
                            val comma = urlOrPath.indexOf(',')
                            val payload = if (comma >= 0) urlOrPath.substring(comma + 1) else urlOrPath
                            android.util.Base64.decode(payload, android.util.Base64.DEFAULT)
                        }
                        urlOrPath.startsWith("http", ignoreCase = true) -> network.downloadBytes(urlOrPath)
                        urlOrPath.startsWith("file://") -> File(Uri.parse(urlOrPath).path!!).readBytes()
                        else -> File(urlOrPath).readBytes()
                    }
                }
                withContext(Dispatchers.IO) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, safeName)
                            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        }
                        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                            ?: error("Cannot create Downloads entry")
                        ctx.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                    } else {
                        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                        dir.mkdirs()
                        File(dir, safeName).writeBytes(bytes)
                    }
                }
                showToast("Saved $safeName to Downloads", ToastType.SUCCESS)
            }.onFailure { err ->
                showToast("Download failed: ${err.message}", ToastType.ERROR)
            }
        }
    }

    fun exportChat(last100Only: Boolean) {
        val st = _uiState.value
        val list = if (last100Only) st.messages.filter { !it.isGhost }.takeLast(100)
        else st.messages.filter { !it.isGhost }
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val fileName = "chat_${st.session.userChannel}_$dateStr.txt"

        val content = buildString {
            appendLine("=== Bhavishya Messenger Export (${st.session.userChannel}) ===")
            appendLine("Exported at: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
            appendLine("Messages: ${list.size}")
            appendLine("==============================================")
            appendLine()
            list.forEach { m ->
                append("[${m.time}] ${m.name}: ")
                if (m.text.isNotBlank()) append(m.text)
                if (!m.mediaUrl.isNullOrBlank()) append(" [${m.mediaType}: ${m.mediaUrl}]")
                if (m.fileData != null) append(" [file: ${m.fileData.name} (${m.fileData.url})]")
                if (m.voiceMessage != null) append(" [voice: ${m.voiceMessage.duration}s]")
                appendLine()
            }
        }

        val ctx = getApplication<Application>()
        viewModelScope.launch {
            val exportedFile = withContext(Dispatchers.IO) {
                val f = File(ctx.cacheDir, fileName)
                f.writeText(content, Charsets.UTF_8)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        val values = ContentValues().apply {
                            put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                            put(MediaStore.Downloads.MIME_TYPE, "text/plain")
                            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                        }
                        ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)?.let { uri ->
                            ctx.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray()) }
                        }
                    }
                }
                f
            }
            showToast("Exported $fileName", ToastType.SUCCESS)
            runCatching {
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", exportedFile)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val chooser = Intent.createChooser(share, "Share Exported Chat").apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.startActivity(chooser)
            }
        }
    }

    fun getGalleryMediaItems(): List<ViewerMediaItem> {
        return buildGalleryMediaItems(_uiState.value.messages)
    }

    private fun updateAndSaveSettings(transform: (UserSettingsData) -> UserSettingsData) {
        val sess = _uiState.value.session
        val next = transform(_uiState.value.settings)
        prefs.saveCachedUserSettings(sess.username, next)
        _uiState.update { it.copy(settings = next) }
        if (sess.username.isNotBlank()) {
            viewModelScope.launch {
                firebaseRepo.saveUserSettings(sess.username, next)
            }
        }
    }

    fun logout() {
        val st = _uiState.value
        val deviceId = prefs.getOrCreateDeviceId()
        val oldPresenceSessionId = presenceSessionId
        val notifyOffline = st.settings.notificationsEnabled && st.currentDeviceNotificationsEnabled
        stopAllMessengerJobs()
        seenProfileUsers.clear()
        prefs.clearSession()
        chatCacheKey = null
        currentPrivateSession = null
        presenceSessionId = null
        _uiState.update {
            MessengerUiState(route = AppRoute.Login, currentDeviceNotificationsEnabled = it.currentDeviceNotificationsEnabled)
        }

        viewModelScope.launch {
            if (st.session.username.isNotBlank()) {
                runCatching {
                    firebaseRepo.setUserOfflineStateAndWait(
                        presenceSessionId = oldPresenceSessionId,
                        username = st.session.username,
                        deviceId = deviceId,
                        notifyWhenOffline = notifyOffline,
                        removeStatus = true
                    )
                }
                runCatching {
                    val idToken = firebaseRepo.getMessengerIdToken()
                    network.markUserOffline(idToken, st.session.username, deviceId, notifyOffline)
                }
            }
            firebaseRepo.signOutMessenger()
        }
    }

    private fun stopAllMessengerJobs() {
        heartbeatJob?.cancel(); heartbeatJob = null
        typingTimeoutJob?.cancel(); typingTimeoutJob = null
        linkPreviewJob?.cancel(); linkPreviewJob = null
        privatePollJob?.cancel(); privatePollJob = null
        privateReconcileJob?.cancel(); privateReconcileJob = null
        cacheSaveJob?.cancel(); cacheSaveJob = null
        recentChatsJob?.cancel(); recentChatsJob = null
        betterUiSaveJob?.cancel(); betterUiSaveJob = null
        lastTypingSentAt = 0L
        messageKeySet.clear()
        seenProfileUsers.clear()
        cancelVoiceRecording()
        bugModeController.deactivate(silent = true)
        firebaseRepo.detachAllMessengerListeners()
    }

    override fun onCleared() {
        super.onCleared()
        ProcessLifecycleOwner.get().lifecycle.removeObserver(this)
        stopAllMessengerJobs()
        bugModeController.release()
    }
}
