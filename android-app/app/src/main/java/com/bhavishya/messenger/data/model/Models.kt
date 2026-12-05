package com.bhavishya.messenger.data.model

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

enum class ToastType { INFO, SUCCESS, ERROR, WARNING }

@Immutable
data class ToastItem(
    val id: Long = System.nanoTime(),
    val message: String,
    val type: ToastType = ToastType.INFO
)

@Serializable
data class LoginFormInput(
    val username: String = "",
    val password: String = "",
    val roboId: String = "",
    val neuralinkNo: String = "",
    val teleportationId: String = ""
)

@Immutable
@Serializable
data class UserSession(
    val username: String = "",
    val userId: String = "",
    val isAdmin: Boolean = false,
    val userChannel: String = "general",
    val previousNonPrivateChannel: String = "general",
    val loginPassword: String = "" // Held in memory / encrypted runtime only for chat cache key
)

@Serializable
data class WrappedKey(
    val iv: String = "",
    val ciphertext: String = ""
)

@Serializable
data class PrivateChannelSession(
    val channelId: String = "",
    val roomToken: String = "",
    val roomKeyBase64Url: String = "",
    val warning: String? = null
)

@Immutable
@Serializable
data class ReplyToData(
    val id: String = "",
    val sender: String = "",
    val text: String = ""
)

@Immutable
@Serializable
data class LinkPreviewData(
    val title: String = "",
    val description: String = "",
    val image: String = "",
    val siteName: String = "",
    val url: String = ""
)

@Immutable
@Serializable
data class VoiceMessageData(
    val url: String = "",
    val duration: Double = 0.0,
    val format: String = "m4a",
    val deviceSent: Boolean = true
)

@Immutable
@Serializable
data class FileAttachmentData(
    val name: String = "",
    val size: Long = 0L,
    val url: String = "",
    val type: String = "",
    val storage: String? = null,
    val storagePath: String? = null,
    val publicId: String? = null,
    val format: String? = null,
    val resourceType: String? = null,
    val encryptionIv: String? = null
)

@Immutable
@Serializable
data class SeenByEntry(
    val name: String = "",
    val seenAt: Long = 0L
)

@Immutable
@Serializable
data class ChatMessage(
    val key: String = "", // Firebase push key or private recordId
    val id: String = "",
    val name: String = "",
    val userId: String = "",
    val text: String = "",
    val time: String = "",
    val timestamp: Long = 0L,
    val edited: Boolean = false,
    val channel: String = "general",
    val replyTo: ReplyToData? = null,
    val linkPreview: LinkPreviewData? = null,
    val voiceMessage: VoiceMessageData? = null,
    val voiceEncryptionIv: String? = null,
    val voiceMimeType: String? = null,
    val mediaType: String? = null, // "image" | "video" | "audio"
    val mediaUrl: String? = null,
    val mediaEncryptionIv: String? = null,
    val mediaMimeType: String? = null,
    val storage: String? = null,
    val storagePath: String? = null,
    val publicId: String? = null,
    val resourceType: String? = null,
    val fileData: FileAttachmentData? = null,
    val seenBy: Map<String, SeenByEntry> = emptyMap(),
    val reactions: Map<String, List<String>> = emptyMap(), // Private channel inline reactions
    val isGhost: Boolean = false // Local-only Bug Mode / Toroshia ghost message
)

@Immutable
@Serializable
data class BetterUiConfig(
    val enabled: Boolean = false,
    val transparency: Int = 4,      // 0..100
    val magnification: Int = 0,     // 0..100 (displayed as 1.00x..1.50x)
    val blur: Int = 20,             // 0..60
    val tintIntensity: Int = 18,    // 0..100
    val border: Boolean = true,
    val shadowStyle: String = "none", // none, soft, topLeft, top, topRight, deep, left, right, bottomRight
    val shadowIntensity: Int = 100, // 0..100
    val shadowColor: String = "white", // white, black
    val tintColor: String = "white",   // white, black
    val dynamicTint: Boolean = false,
    val interfaceTintMode: String = "match" // match, dark, light
) {
    fun normalizedShadowStyle(): String = when (shadowStyle) {
        "top-left" -> "topLeft"
        "top-right" -> "topRight"
        "bottom-right" -> "bottomRight"
        "none", "soft", "topLeft", "top", "topRight", "deep", "left", "right", "bottomRight" -> shadowStyle
        else -> "none"
    }

    fun normalizedTintColor(): String = when (tintColor) {
        "black", "dark" -> "black"
        else -> "white"
    }

    fun normalizedInterfaceTintMode(): String = when (interfaceTintMode) {
        "dark", "light", "match" -> interfaceTintMode
        else -> "match"
    }
}

@Immutable
@Serializable
data class UserSettingsData(
    val profileImage: String = "",
    val chatBackground: String = "default",
    val chatBackgroundCustom: String = "",
    val notificationsEnabled: Boolean = false,
    val betterUiEnabled: Boolean = false,
    val betterUi: BetterUiConfig = BetterUiConfig(),
    val theme: String = "dark",
    val loadingThemeDynamic: Boolean = true,
    val loadingTheme: String = "dark"
)

@Immutable
data class OnlineUser(
    val key: String,
    val username: String,
    val userId: String,
    val isAdmin: Boolean,
    val channel: String,
    val lastActive: Long,
    val presenceUserIds: List<String> = emptyList(),
    val profileImage: String? = null
)

@Immutable
data class RecentChatUser(
    val username: String,
    val lastActive: Long = 0L,
    val isOnline: Boolean = false,
    val channel: String = "general",
    val profileImage: String? = null
)

@Immutable
data class RegisteredUserEntry(
    val safeKey: String,
    val username: String,
    val isOnline: Boolean,
    val lastSeen: Long,
    val channel: String,
    val isAdmin: Boolean,
    val profileImage: String?
)

@Immutable
data class DeviceNotificationEntry(
    val deviceKey: String,
    val playerId: String,
    val label: String,
    val enabled: Boolean,
    val offline: Boolean,
    val lastSeen: Long
)

@Immutable
data class EmojiEntry(
    val emoji: String,
    val group: String,
    val annotation: String,
    val tags: List<String> = emptyList()
)

@Immutable
data class GiphyItem(
    val id: String,
    val title: String,
    val previewUrl: String,
    val sendUrl: String
)

data class OtherUserBetterUiPreset(
    val username: String,
    val safeKey: String,
    val enabled: Boolean,
    val profileImage: String?,
    val lastUpdated: Long,
    val config: BetterUiConfig
)

@Immutable
data class CrazyOnlineUserItem(
    val username: String,
    val userKey: String,
    val deviceCount: Int,
    val active: Boolean,
    val isAdmin: Boolean = false
)

data class PendingAttachment(
    val localPath: String,
    val fileName: String,
    val mimeType: String,
    val sizeBytes: Long,
    val isImage: Boolean,
    val isVideo: Boolean,
    val isAudio: Boolean
)

enum class StartupStage(val targetPercent: Int, val statusText: String) {
    STARTING(25, "Starting messenger"),
    LOADING_MESSAGES(75, "Loading latest messages..."),
    LOADING_RECENT(85, "Syncing recent chats..."),
    LOADING_ONLINE(88, "Checking active users..."),
    SYNCING(90, "Almost ready..."),
    READY(100, "Ready")
}
