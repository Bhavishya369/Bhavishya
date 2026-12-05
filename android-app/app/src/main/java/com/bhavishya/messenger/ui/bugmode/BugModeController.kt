package com.bhavishya.messenger.ui.bugmode

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.EmojiRepository
import com.bhavishya.messenger.data.NetworkRepository
import com.bhavishya.messenger.data.PreferencesManager
import com.bhavishya.messenger.data.ToroshiaDailyCache
import com.bhavishya.messenger.data.model.ChatMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKey
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

data class BugModeUiState(
    val active: Boolean = false,
    val remoteForced: Boolean = false,
    val ghostCursorX: Float = 0.5f,
    val ghostCursorY: Float = 0.5f,
    val ghostRippleKey: Long = 0L,
    val jitterX: Float = 0f,
    val jitterY: Float = 0f,
    val glitchSliceSeed: Long = 0L,
    val glitchVisible: Boolean = false,
    val currentInputGhostHint: String? = null,
    val ghostReactions: Map<String, String> = emptyMap(),
    val showIntroPopup: Boolean = false,
    val introPart: Int = 1,
    val pendingAiQuestion: String? = null,
    val aiStatusMessage: String? = null
)

class BugModeController(
    private val context: Context,
    private val prefs: PreferencesManager,
    private val network: NetworkRepository,
    private val scope: CoroutineScope,
    private val onShowToast: (String) -> Unit,
    private val onInjectGhostMessage: (ChatMessage) -> Unit,
    private val onRemoveGhostMessage: (String) -> Unit,
    private val onPeekSettingsBriefly: () -> Unit
) {
    private val _state = MutableStateFlow(BugModeUiState())
    val state: StateFlow<BugModeUiState> = _state.asStateFlow()

    private var bugLines: List<String> = emptyList()
    private var aiCustomMessages: MutableList<String> = mutableListOf()
    private var aiQuestions: MutableList<String> = mutableListOf()
    private val injectedGhostKeys = ArrayDeque<String>()
    private var activeChannel: String = "general"

    private var radioPlayer: MediaPlayer? = null
    private var mainLoopJob: Job? = null
    private var ghostBurstJob: Job? = null
    private var aiFetchJob: Job? = null

    private val chaosToasts = listOf(
        "UI STATE: mildly haunted",
        "Signal bleed detected in channel buffer",
        "Somebody else read that before you sent it",
        "PACKET DRIFT // 404.3 Hz",
        "Do not look behind the header",
        "Toroshia tuned the static"
    )
    private val ghostReactionPool = listOf("👁", "👻", "🤔", "💀", "🫥")

    fun activate(
        username: String,
        channel: String,
        recentMessages: List<ChatMessage>,
        cacheKey: SecretKey?,
        remoteForced: Boolean = false
    ) {
        if (_state.value.active) {
            if (remoteForced) _state.update { it.copy(remoteForced = true) }
            return
        }

        activeChannel = channel
        _state.update { it.copy(active = true, remoteForced = remoteForced) }
        onShowToast(if (remoteForced) "Bug mode activated remotely." else "Bug mode enabled. Type /bug again to exit.")

        if (!prefs.hasShownToroshiaIntroLifetime(username)) {
            prefs.markToroshiaIntroShownLifetime(username)
            _state.update { it.copy(showIntroPopup = true, introPart = 1) }
        }

        startTerrorRadioLoop()
        startVisualAndDraftChaos(username, channel, recentMessages)
        if (!StringNormalizer.isPrivateChannelId(channel)) {
            ensureDailyToroshiaAi(username, recentMessages, cacheKey, forceRefresh = false)
        }
    }

    fun deactivate(silent: Boolean = false) {
        if (!_state.value.active) return
        mainLoopJob?.cancel(); mainLoopJob = null
        ghostBurstJob?.cancel(); ghostBurstJob = null
        while (injectedGhostKeys.isNotEmpty()) {
            onRemoveGhostMessage(injectedGhostKeys.removeFirst())
        }
        stopTerrorRadioLoop()
        _state.update {
            BugModeUiState(active = false, remoteForced = false)
        }
        if (!silent) onShowToast("Bug mode disabled.")
    }

    fun advanceIntroPopup() {
        val current = _state.value.introPart
        if (current >= 5) {
            _state.update { it.copy(showIntroPopup = false, introPart = 1) }
        } else {
            _state.update { it.copy(introPart = current + 1) }
        }
    }

    fun dismissIntroPopup() {
        _state.update { it.copy(showIntroPopup = false) }
    }

    fun dismissAiQuestion() {
        _state.update { it.copy(pendingAiQuestion = null) }
    }

    fun forceAiRefresh(
        username: String,
        recentMessages: List<ChatMessage>,
        cacheKey: SecretKey?,
        channel: String = activeChannel
    ) {
        if (StringNormalizer.isPrivateChannelId(channel)) {
            onShowToast("Toroshia AI is disabled inside private channels.")
            return
        }
        onShowToast("Asking Toroshia to study recent messages...")
        ensureDailyToroshiaAi(username, recentMessages, cacheKey, forceRefresh = true)
    }

    fun clearAiData(username: String) {
        prefs.clearToroshiaCache(username)
        aiCustomMessages.clear()
        aiQuestions.clear()
        _state.update { it.copy(pendingAiQuestion = null, aiStatusMessage = null) }
        onShowToast("Cleared Toroshia AI messages and questions.")
    }

    private fun startVisualAndDraftChaos(
        username: String,
        channel: String,
        recentMessages: List<ChatMessage>
    ) {
        mainLoopJob?.cancel()
        mainLoopJob = scope.launch {
            if (bugLines.isEmpty()) {
                bugLines = EmojiRepository.loadBugModeLines(context)
            }
            var tick = 0
            while (isActive && _state.value.active) {
                tick++
                // Smooth ghost cursor glide + occasional click ripple
                val nx = (0.12f + Random.nextFloat() * 0.76f)
                val ny = (0.12f + Random.nextFloat() * 0.74f)
                _state.update {
                    it.copy(
                        ghostCursorX = nx,
                        ghostCursorY = ny,
                        ghostRippleKey = if (tick % 2 == 0) System.nanoTime() else it.ghostRippleKey
                    )
                }

                // Glitch slice & jitter pulse
                if (tick % 3 == 0) {
                    _state.update {
                        it.copy(
                            glitchVisible = true,
                            glitchSliceSeed = System.nanoTime(),
                            jitterX = (Random.nextFloat() - 0.5f) * 8f,
                            jitterY = (Random.nextFloat() - 0.5f) * 6f
                        )
                    }
                    playGlitchBeep()
                    delay(260L)
                    _state.update { it.copy(glitchVisible = false, jitterX = 0f, jitterY = 0f) }
                }

                // Cycle eerie composer draft hint
                if (tick % 4 == 0) {
                    val pool = aiCustomMessages.ifEmpty { bugLines }
                    val picked = pool.randomOrNull()?.take(90)
                    _state.update { it.copy(currentInputGhostHint = picked) }
                }

                // Periodic chaos toast & transient ghost reaction / message
                if (tick % 7 == 0) {
                    onShowToast(chaosToasts.random())
                }

                if (tick % 9 == 0 && recentMessages.isNotEmpty()) {
                    val target = recentMessages.takeLast(12).randomOrNull()
                    if (target != null) {
                        val emoji = ghostReactionPool.random()
                        _state.update {
                            it.copy(ghostReactions = it.ghostReactions + (target.key to emoji))
                        }
                        launch {
                            delay(4200L)
                            _state.update { it.copy(ghostReactions = it.ghostReactions - target.key) }
                        }
                    }
                }

                if (tick % 12 == 0) {
                    val pool = aiCustomMessages.ifEmpty { bugLines }
                    val line = (pool.randomOrNull() ?: "listening...").replace("{user}", username, ignoreCase = true)
                    val ghostKey = "ghost_${System.currentTimeMillis()}"
                    while (injectedGhostKeys.size >= 3) {
                        val oldest = injectedGhostKeys.removeFirst()
                        onRemoveGhostMessage(oldest)
                    }
                    injectedGhostKeys.addLast(ghostKey)
                    onInjectGhostMessage(
                        ChatMessage(
                            key = ghostKey,
                            id = ghostKey,
                            name = "Toroshia",
                            userId = "toroshia_ghost",
                            text = line,
                            time = SimpleDateFormat("hh:mm a", Locale.US).format(Date()),
                            timestamp = System.currentTimeMillis(),
                            channel = channel,
                            isGhost = true
                        )
                    )
                }

                if (tick % 18 == 0) {
                    onPeekSettingsBriefly()
                }

                if (tick % 15 == 0 && aiQuestions.isNotEmpty() && _state.value.pendingAiQuestion == null) {
                    _state.update { it.copy(pendingAiQuestion = aiQuestions.randomOrNull()) }
                }

                delay(1800L)
            }
        }
    }

    private fun ensureDailyToroshiaAi(
        username: String,
        recentMessages: List<ChatMessage>,
        cacheKey: SecretKey?,
        forceRefresh: Boolean
    ) {
        if (StringNormalizer.isPrivateChannelId(activeChannel)) return
        aiFetchJob?.cancel()
        aiFetchJob = scope.launch {
            val todayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
            val cached = prefs.loadToroshiaCache(username, cacheKey)
            if (!forceRefresh && cached != null && cached.dateKey == todayKey &&
                (cached.messages.isNotEmpty() || cached.questions.isNotEmpty())
            ) {
                aiCustomMessages = cached.messages.toMutableList()
                aiQuestions = cached.questions.toMutableList()
                if (aiQuestions.isNotEmpty()) {
                    _state.update { it.copy(pendingAiQuestion = aiQuestions.first()) }
                }
                return@launch
            }

            val contextLines = recentMessages
                .filter { !it.isGhost && it.text.isNotBlank() }
                .takeLast(30)
                .joinToString("\n") { "${it.name}: ${it.text.take(120)}" }
                .ifBlank { "$username just opened Messenger." }

            val prompt = buildString {
                appendLine("You are Toroshia, an eerie playful ghost living inside a secret messenger app.")
                appendLine("Current user: $username")
                appendLine("Recent messages:")
                appendLine(contextLines)
                appendLine()
                appendLine("Reply with TWO blocks:")
                appendLine("<CUSTOMIZED_MESSAGES>")
                appendLine("1. (5 short creepy-playful personalized chat whispers mentioning topics or people above)")
                appendLine("</CUSTOMIZED_MESSAGES>")
                appendLine("<AI_QUESTIONS>")
                appendLine("1. (3 intriguing spooky questions to ask $username inside a popup)")
                appendLine("</AI_QUESTIONS>")
            }

            runCatching {
                val (msgs, qs) = network.askToroshiaAi(prompt)
                aiCustomMessages = msgs.toMutableList()
                aiQuestions = qs.toMutableList()
                prefs.saveToroshiaCache(username, ToroshiaDailyCache(todayKey, msgs, qs), cacheKey)
                if (forceRefresh) {
                    onShowToast("Toroshia AI updated (${msgs.size} whispers, ${qs.size} questions).")
                }
                if (_state.value.active && qs.isNotEmpty()) {
                    _state.update { it.copy(pendingAiQuestion = qs.first()) }
                }
            }.onFailure { err ->
                if (forceRefresh) {
                    onShowToast(err.message ?: "Toroshia AI did not respond.")
                }
            }
        }
    }

    private fun startTerrorRadioLoop() {
        runCatching {
            val afd = context.assets.openFd("terror_radio.wav")
            val mp = MediaPlayer().apply {
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                afd.close()
                isLooping = true
                setVolume(0.14f, 0.14f)
                prepare()
                start()
            }
            radioPlayer = mp
        }
    }

    private fun stopTerrorRadioLoop() {
        runCatching {
            radioPlayer?.stop()
            radioPlayer?.release()
        }
        radioPlayer = null
    }

    private fun playGlitchBeep() {
        scope.launch(Dispatchers.Default) {
            runCatching {
                val freq = listOf(190.0, 420.0, 880.0, 1260.0).random()
                val durMs = Random.nextInt(45, 95)
                val sr = 16000
                val n = (sr * durMs / 1000).coerceAtLeast(1)
                val samples = ShortArray(n)
                for (i in 0 until n) {
                    val v = sin(2.0 * PI * i * freq / sr) * 0.12
                    samples[i] = (v * Short.MAX_VALUE).toInt().toShort()
                }
                val track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setSampleRate(sr)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(maxOf(n * 2, AudioTrack.getMinBufferSize(sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)))
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(samples, 0, n)
                track.play()
                delay(durMs.toLong() + 20L)
                track.stop()
                track.release()
            }
        }
    }

    fun release() {
        deactivate(silent = true)
        if (StringNormalizer.isPrivateChannelId(activeChannel)) return
        aiFetchJob?.cancel()
    }
}
