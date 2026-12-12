package com.bhavishya.messenger.data

import android.os.Build
import com.bhavishya.messenger.core.CryptoManager
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.model.BetterUiConfig
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.CrazyOnlineUserItem
import com.bhavishya.messenger.data.model.DeviceNotificationEntry
import com.bhavishya.messenger.data.model.FileAttachmentData
import com.bhavishya.messenger.data.model.LinkPreviewData
import com.bhavishya.messenger.data.model.LoginFormInput
import com.bhavishya.messenger.data.model.OnlineUser
import com.bhavishya.messenger.data.model.OtherUserBetterUiPreset
import com.bhavishya.messenger.data.model.RegisteredUserEntry
import com.bhavishya.messenger.data.model.ReplyToData
import com.bhavishya.messenger.data.model.SeenByEntry
import com.bhavishya.messenger.data.model.UserSettingsData
import com.bhavishya.messenger.data.model.VoiceMessageData
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.ChildEventListener
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.DatabaseReference
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import org.json.JSONObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class FirebaseRepository {

    val db: FirebaseDatabase by lazy {
        FirebaseDatabase.getInstance("https://secret-notes-6c2ca-default-rtdb.firebaseio.com")
    }

    private var chatQuery: Query? = null
    private var chatChildListener: ChildEventListener? = null
    private val reactionListeners = mutableMapOf<String, Pair<DatabaseReference, ValueEventListener>>()
    private val reactionsCache = mutableMapOf<String, Map<String, List<String>>>()
    private var typingListener: ValueEventListener? = null
    private var typingQuery: Query? = null
    private var statusListener: ValueEventListener? = null
    private var statusQuery: Query? = null
    private var connectedListener: ValueEventListener? = null
    private var offsetListener: ValueEventListener? = null
    private var settingsRef: DatabaseReference? = null
    private var settingsListener: ValueEventListener? = null
    private var devicesRef: DatabaseReference? = null
    private var devicesListener: ValueEventListener? = null
    private var crazyUsersListener: ValueEventListener? = null
    private var crazyUsersRef: DatabaseReference? = null
    private val profileImageListeners = mutableMapOf<String, Pair<DatabaseReference, ValueEventListener>>()

    @Volatile
    var serverTimeOffsetMs: Long = 0L
        private set

    @Volatile
    var lastLocalSettingsWriteAt: Long = 0L

    fun approxServerNow(): Long = System.currentTimeMillis() + serverTimeOffsetMs

    // ---- Firebase Messenger Auth ----

    suspend fun signInMessenger(customToken: String) {
        require(customToken.isNotBlank()) { "Missing messenger sign-in token." }
        FirebaseAuth.getInstance().signInWithCustomToken(customToken).await()
    }

    suspend fun getMessengerIdToken(): String {
        val user = FirebaseAuth.getInstance().currentUser
            ?: throw IllegalStateException("Sign in again before continuing.")
        return user.getIdToken(false).await().token
            ?: throw IllegalStateException("Could not refresh the messenger session.")
    }

    suspend fun awaitMessengerAuth(): Boolean = suspendCancellableCoroutine { continuation ->
        val auth = FirebaseAuth.getInstance()
        val listener = object : FirebaseAuth.AuthStateListener {
            override fun onAuthStateChanged(firebaseAuth: FirebaseAuth) {
                firebaseAuth.removeAuthStateListener(this)
                if (continuation.isActive) continuation.resume(firebaseAuth.currentUser != null)
            }
        }
        auth.addAuthStateListener(listener)
        continuation.invokeOnCancellation { auth.removeAuthStateListener(listener) }
    }

    suspend fun getMessengerClaims(): Map<String, Any> {
        val user = FirebaseAuth.getInstance().currentUser ?: return emptyMap()
        return user.getIdToken(false).await().claims
    }

    suspend fun signOutMessenger() {
        FirebaseAuth.getInstance().signOut()
    }

    // ---- Chat Parsing & Listeners ----

    fun parseSnapshotToMessage(snap: DataSnapshot): ChatMessage? {
        val key = snap.key ?: return null
        val map = snap.value as? Map<*, *> ?: return null
        val timestamp = (map["timestamp"] as? Number)?.toLong()
            ?: map["timestamp"]?.toString()?.toLongOrNull()
            ?: System.currentTimeMillis()

        val replyMap = map["replyTo"] as? Map<*, *>
        val replyTo = if (replyMap != null) {
            ReplyToData(
                id = replyMap["id"]?.toString().orEmpty(),
                sender = replyMap["sender"]?.toString().orEmpty(),
                text = replyMap["text"]?.toString().orEmpty()
            )
        } else null

        val lpMap = map["linkPreview"] as? Map<*, *>
        val linkPreview = if (lpMap != null) {
            LinkPreviewData(
                title = lpMap["title"]?.toString().orEmpty(),
                description = lpMap["description"]?.toString().orEmpty(),
                image = lpMap["image"]?.toString().orEmpty(),
                siteName = lpMap["siteName"]?.toString().orEmpty(),
                url = lpMap["url"]?.toString().orEmpty()
            )
        } else null

        val voiceMap = map["voiceMessage"] as? Map<*, *>
        val voiceMessage = if (voiceMap != null) {
            VoiceMessageData(
                url = voiceMap["url"]?.toString().orEmpty(),
                duration = (voiceMap["duration"] as? Number)?.toDouble() ?: 0.0,
                format = voiceMap["format"]?.toString() ?: "m4a",
                deviceSent = voiceMap["deviceSent"] as? Boolean ?: true
            )
        } else null

        val fileMap = map["fileData"] as? Map<*, *>
        val fileData = if (fileMap != null) {
            FileAttachmentData(
                name = fileMap["name"]?.toString().orEmpty(),
                size = (fileMap["size"] as? Number)?.toLong() ?: 0L,
                url = fileMap["url"]?.toString().orEmpty(),
                type = fileMap["type"]?.toString().orEmpty(),
                storage = fileMap["storage"]?.toString(),
                storagePath = fileMap["storagePath"]?.toString(),
                publicId = fileMap["publicId"]?.toString(),
                format = fileMap["format"]?.toString(),
                resourceType = fileMap["resourceType"]?.toString(),
                encryptionIv = fileMap["encryptionIv"]?.toString()
            )
        } else null

        val seenRaw = map["seenBy"] as? Map<*, *>
        val seenMap = buildMap<String, SeenByEntry> {
            seenRaw?.forEach { (k, v) ->
                val vm = v as? Map<*, *>
                if (k != null && vm != null) {
                    put(
                        k.toString(),
                        SeenByEntry(
                            name = vm["name"]?.toString().orEmpty(),
                            seenAt = (vm["seenAt"] as? Number)?.toLong() ?: 0L
                        )
                    )
                }
            }
        }

        val inlineReactionsRaw = map["reactions"] as? Map<*, *>
        val inlineReactions = buildMap<String, List<String>> {
            inlineReactionsRaw?.forEach { (emojiKey, usersVal) ->
                val emoji = emojiKey?.toString()
                val users = (usersVal as? List<*>)?.mapNotNull { it?.toString() }.orEmpty()
                if (!emoji.isNullOrBlank() && users.isNotEmpty()) {
                    put(emoji, users)
                }
            }
        }

        val rawMediaUrl = map["mediaUrl"]?.toString()?.takeIf { it.isNotBlank() }
        val rawMediaMime = map["mediaMimeType"]?.toString()?.takeIf { it.isNotBlank() }
        val rawMediaType = map["mediaType"]?.toString()?.takeIf { it.isNotBlank() }
        val resolvedMediaType = rawMediaType ?: rawMediaUrl?.let { url ->
            val lower = url.lowercase(Locale.ROOT)
            when {
                rawMediaMime?.startsWith("video/") == true || Regex("\\.(mp4|webm|mov|mkv|avi)(\\?|$)").containsMatchIn(lower) -> "video"
                rawMediaMime?.startsWith("audio/") == true || Regex("\\.(mp3|wav|ogg|m4a|aac)(\\?|$)").containsMatchIn(lower) -> "audio"
                rawMediaMime?.startsWith("image/") == true || lower.startsWith("data:image/") || Regex("\\.(jpg|jpeg|png|gif|webp|bmp|svg)(\\?|$)").containsMatchIn(lower) -> "image"
                else -> null
            }
        }
        val rawTime = map["time"]?.toString().orEmpty().ifBlank {
            if (timestamp > 0L) SimpleDateFormat("hh:mm a", Locale.US).format(Date(timestamp)) else ""
        }

        return ChatMessage(
            key = key,
            id = map["id"]?.toString() ?: key,
            name = map["name"]?.toString() ?: "Unknown",
            userId = map["userId"]?.toString().orEmpty(),
            text = map["text"]?.toString().orEmpty(),
            time = rawTime,
            timestamp = timestamp,
            edited = map["edited"] as? Boolean ?: false,
            channel = (map["channel"]?.toString() ?: "general").ifBlank { "general" },
            replyTo = replyTo,
            linkPreview = linkPreview,
            voiceMessage = voiceMessage,
            mediaType = resolvedMediaType,
            mediaUrl = rawMediaUrl,
            mediaMimeType = rawMediaMime,
            storage = map["storage"]?.toString(),
            storagePath = map["storagePath"]?.toString(),
            publicId = map["publicId"]?.toString(),
            resourceType = map["resourceType"]?.toString(),
            fileData = fileData,
            seenBy = seenMap,
            reactions = inlineReactions
        )
    }

    fun messageMatchesChannel(msg: ChatMessage, isAdmin: Boolean, userChannel: String): Boolean {
        if (isAdmin && userChannel == "admin") return true
        val messageChannel = msg.channel.ifBlank { "general" }
        return messageChannel == userChannel
    }

    suspend fun loadInitialChatMessages(isAdmin: Boolean, userChannel: String): List<ChatMessage> {
        val snapshots = if (isAdmin) {
            listOf(
                db.getReference("chat").orderByChild("timestamp").limitToLast(250).get().await()
            )
        } else if (userChannel == "general") {
            listOf(
                db.getReference("chat").orderByChild("channel").equalTo("general").limitToLast(250).get().await(),
                db.getReference("chat").orderByChild("channel").equalTo(null).limitToLast(250).get().await()
            )
        } else {
            listOf(
                db.getReference("chat").orderByChild("channel").equalTo(userChannel).limitToLast(250).get().await()
            )
        }
        val collected = snapshots.flatMap { snap ->
            withContext(Dispatchers.Default) { snap.children.mapNotNull { parseSnapshotToMessage(it) } }
        }.filter { messageMatchesChannel(it, isAdmin, userChannel) }
        return withContext(Dispatchers.Default) {
            collected.distinctBy { it.key }.sortedBy { it.timestamp }.takeLast(250)
        }
    }

    suspend fun loadOlderChatHistory(
        oldestLoadedTimestamp: Long,
        isAdmin: Boolean,
        userChannel: String,
        onProgress: (Int) -> Unit
    ): List<ChatMessage> {
        onProgress(10)
        val snapshots = if (isAdmin) {
            listOf(
                db.getReference("chat")
                    .orderByChild("timestamp")
                    .endAt((oldestLoadedTimestamp - 1).toDouble())
                    .limitToLast(400)
                    .get()
                    .await()
            )
        } else if (userChannel == "general") {
            listOf(
                db.getReference("chat").orderByChild("channel").equalTo("general").get().await(),
                db.getReference("chat").orderByChild("channel").equalTo(null).get().await()
            )
        } else {
            listOf(db.getReference("chat").orderByChild("channel").equalTo(userChannel).get().await())
        }
        val older = snapshots.flatMap { snap ->
            withContext(Dispatchers.Default) { snap.children.mapNotNull { parseSnapshotToMessage(it) } }
        }.filter { messageMatchesChannel(it, isAdmin, userChannel) && it.timestamp < oldestLoadedTimestamp }
        onProgress(100)
        return withContext(Dispatchers.Default) {
            older.distinctBy { it.key }.sortedBy { it.timestamp }.takeLast(400)
        }
    }

    fun attachRealtimeChatListener(
        isAdmin: Boolean,
        userChannel: String,
        onAdded: (ChatMessage) -> Unit,
        onChanged: (ChatMessage) -> Unit,
        onRemoved: (String) -> Unit
    ) {
        detachRealtimeChatListener()
        val query = if (isAdmin) {
            db.getReference("chat").orderByChild("timestamp").limitToLast(200)
        } else {
            db.getReference("chat").orderByChild("channel").equalTo(userChannel).limitToLast(200)
        }
        val listener = object : ChildEventListener {
            override fun onChildAdded(snapshot: DataSnapshot, previousChildName: String?) {
                val msg = parseSnapshotToMessage(snapshot) ?: return
                if (messageMatchesChannel(msg, isAdmin, userChannel)) onAdded(msg)
            }

            override fun onChildChanged(snapshot: DataSnapshot, previousChildName: String?) {
                val msg = parseSnapshotToMessage(snapshot) ?: return
                if (messageMatchesChannel(msg, isAdmin, userChannel)) onChanged(msg)
            }

            override fun onChildRemoved(snapshot: DataSnapshot) {
                snapshot.key?.let { onRemoved(it) }
            }

            override fun onChildMoved(snapshot: DataSnapshot, previousChildName: String?) {}
            override fun onCancelled(error: DatabaseError) {}
        }
        query.addChildEventListener(listener)
        chatQuery = query
        chatChildListener = listener
    }

    fun detachRealtimeChatListener() {
        chatChildListener?.let { chatQuery?.removeEventListener(it) }
        chatChildListener = null
        chatQuery = null
    }

    suspend fun sendMessage(message: ChatMessage): String {
        val ref = db.getReference("chat").push()
        val payload = hashMapOf<String, Any>(
            "id" to message.id.ifBlank { "msg_${System.currentTimeMillis()}_${message.userId}" },
            "name" to message.name,
            "userId" to message.userId,
            "text" to message.text,
            "time" to message.time,
            "timestamp" to message.timestamp,
            "channel" to message.channel
        )
        if (message.edited) payload["edited"] = true
        message.replyTo?.let {
            payload["replyTo"] = mapOf("id" to it.id, "sender" to it.sender, "text" to it.text)
        }
        message.linkPreview?.let {
            payload["linkPreview"] = mapOf(
                "title" to it.title,
                "description" to it.description,
                "image" to it.image,
                "siteName" to it.siteName,
                "url" to it.url
            )
        }
        message.voiceMessage?.let {
            payload["voiceMessage"] = mapOf(
                "url" to it.url,
                "duration" to it.duration,
                "format" to it.format,
                "deviceSent" to it.deviceSent
            )
        }
        message.mediaType?.let { payload["mediaType"] = it }
        message.mediaUrl?.let { payload["mediaUrl"] = it }
        message.storage?.let { payload["storage"] = it }
        message.storagePath?.let { payload["storagePath"] = it }
        message.publicId?.let { payload["publicId"] = it }
        message.resourceType?.let { payload["resourceType"] = it }
        message.fileData?.let { f ->
            val fMap = hashMapOf<String, Any>(
                "name" to f.name,
                "size" to f.size,
                "url" to f.url,
                "type" to f.type
            )
            f.storage?.let { fMap["storage"] = it }
            f.storagePath?.let { fMap["storagePath"] = it }
            f.publicId?.let { fMap["publicId"] = it }
            f.format?.let { fMap["format"] = it }
            f.resourceType?.let { fMap["resourceType"] = it }
            payload["fileData"] = fMap
        }
        ref.setValue(payload).await()
        return ref.key ?: ""
    }

    suspend fun editMessage(key: String, newText: String) {
        val formattedTime = SimpleDateFormat("hh:mm a", Locale.US).format(Date())
        db.getReference("chat/$key").updateChildren(
            mapOf("text" to newText, "edited" to true, "time" to formattedTime)
        ).await()
    }

    suspend fun deleteMessage(key: String) {
        db.getReference("chat/$key").removeValue().await()
    }

    suspend fun clearChannelMessages(channel: String, isAdmin: Boolean) {
        if (isAdmin && channel == "admin") {
            clearAllChannels()
            return
        }
        val snap = db.getReference("chat").orderByChild("channel").equalTo(channel).get().await()
        val updates = hashMapOf<String, Any?>()
        snap.children.forEach { child ->
            val key = child.key ?: return@forEach
            updates["chat/$key"] = null
        }
        if (channel == "general") {
            val legacyGeneral = db.getReference("chat").orderByChild("channel").equalTo(null).get().await()
            legacyGeneral.children.forEach { child ->
                val key = child.key ?: return@forEach
                updates["chat/$key"] = null
            }
        }
        if (updates.isNotEmpty()) db.reference.updateChildren(updates).await()
    }

    suspend fun clearAllChannels() {
        db.getReference("chat").removeValue().await()
        db.getReference("reactions").removeValue().await()
    }

    suspend fun deleteAllMessagesFromUser(targetUsername: String) {
        val normTarget = StringNormalizer.normalizeName(targetUsername)
        val snap = db.getReference("chat").get().await()
        val updates = hashMapOf<String, Any?>()
        snap.children.forEach { child ->
            val name = child.child("name").value?.toString() ?: ""
            if (StringNormalizer.normalizeName(name) == normTarget || name == targetUsername) {
                val key = child.key ?: return@forEach
                updates["chat/$key"] = null
                updates["reactions/$key"] = null
            }
        }
        if (updates.isNotEmpty()) db.reference.updateChildren(updates).await()
    }

    suspend fun updateUsernameInMessages(
        userId: String,
        newUsername: String,
        isAdmin: Boolean,
        userChannel: String
    ) {
        val snapshots = if (isAdmin && userChannel == "admin") {
            listOf(db.getReference("chat").orderByChild("userId").equalTo(userId).get().await())
        } else if (userChannel == "general") {
            listOf(
                db.getReference("chat").orderByChild("channel").equalTo("general").get().await(),
                db.getReference("chat").orderByChild("channel").equalTo(null).get().await()
            )
        } else {
            listOf(db.getReference("chat").orderByChild("channel").equalTo(userChannel).get().await())
        }
        val updates = hashMapOf<String, Any>()
        snapshots.forEach { snap ->
            snap.children.forEach inner@{ child ->
                if (child.child("userId").value?.toString() != userId) return@inner
                val key = child.key ?: return@inner
                updates["chat/$key/name"] = newUsername
            }
        }
        if (updates.isNotEmpty()) db.reference.updateChildren(updates).await()
    }

    suspend fun markMessagesAsSeen(messageKeys: List<String>, username: String) {
        if (messageKeys.isEmpty()) return
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val updates = hashMapOf<String, Any>()
        messageKeys.forEach { key ->
            updates["chat/$key/seenBy/$safeKey"] = mapOf(
                "name" to username,
                "seenAt" to ServerValue.TIMESTAMP
            )
        }
        runCatching { db.reference.updateChildren(updates).await() }
    }

    // ---- Reactions ----

    fun observeReactions(
        messageKeys: Set<String>,
        onUpdate: (Map<String, Map<String, List<String>>>) -> Unit
    ) {
        val desired = messageKeys.filter { it.isNotBlank() }.toSet()
        reactionListeners.keys.filter { it !in desired }.toList().forEach { key ->
            reactionListeners.remove(key)?.let { (ref, listener) -> ref.removeEventListener(listener) }
            reactionsCache.remove(key)
        }

        desired.forEach { messageKey ->
            if (reactionListeners.containsKey(messageKey)) return@forEach
            val ref = db.getReference("reactions/$messageKey")
            val listener = object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val emojiMap = HashMap<String, List<String>>()
                    for (emojiSnap in snapshot.children) {
                        val emoji = emojiSnap.key ?: continue
                        val users = emojiSnap.children.mapNotNull { it.value?.toString() }
                        if (users.isNotEmpty()) emojiMap[emoji] = users
                    }
                    reactionsCache[messageKey] = emojiMap
                    onUpdate(reactionsCache.toMap())
                }

                override fun onCancelled(error: DatabaseError) {}
            }
            ref.addValueEventListener(listener)
            reactionListeners[messageKey] = ref to listener
        }
        onUpdate(reactionsCache.toMap())
    }


    // ---- Typing Indicator ----

    fun setTyping(userId: String, userChannel: String, username: String) {
        val ref = db.getReference("typing/${userId}_$userChannel")
        ref.setValue(mapOf("username" to username, "userId" to userId, "channel" to userChannel, "timestamp" to ServerValue.TIMESTAMP))
        ref.onDisconnect().removeValue()
    }

    fun clearTyping(userId: String, userChannel: String) {
        db.getReference("typing/${userId}_$userChannel").removeValue()
    }

    fun observeTyping(
        currentUserId: String,
        userChannel: String,
        onTypingUsersChanged: (List<String>) -> Unit
    ) {
        typingListener?.let { typingQuery?.removeEventListener(it) }
        val query = db.getReference("typing").orderByChild("channel").equalTo(userChannel)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val now = approxServerNow()
                val typers = mutableListOf<String>()
                for (child in snapshot.children) {
                    val key = child.key ?: continue
                    if (!key.endsWith("_$userChannel")) continue
                    val uid = key.removeSuffix("_$userChannel")
                    if (uid == currentUserId) continue
                    val name = child.child("username").value?.toString() ?: continue
                    val ts = (child.child("timestamp").value as? Number)?.toLong() ?: continue
                    if (now - ts <= 3_500L) {
                        typers.add(name)
                    }
                }
                onTypingUsersChanged(typers.distinct())
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        query.addValueEventListener(listener)
        typingQuery = query
        typingListener = listener
    }

    // ---- Presence, Server Offset, Status & Kick ----

    fun attachServerTimeAndConnectionObservers() {
        offsetListener?.let { db.getReference(".info/serverTimeOffset").removeEventListener(it) }
        val oListener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                serverTimeOffsetMs = (snapshot.value as? Number)?.toLong() ?: 0L
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        db.getReference(".info/serverTimeOffset").addValueEventListener(oListener)
        offsetListener = oListener
    }

    fun startPresence(
        presenceSessionId: String,
        username: String,
        userId: String,
        isAdmin: Boolean,
        userChannel: String,
        notificationsEnabled: Boolean,
        currentDeviceEnabled: Boolean,
        deviceId: String
    ) {
        connectedListener?.let { db.getReference(".info/connected").removeEventListener(it) }
        val statusRef = db.getReference("status/$presenceSessionId")
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val safeDeviceKey = StringNormalizer.getFirebaseSafeDeviceKey(deviceId)
        val userRef = db.getReference("users/$safeKey")

        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (snapshot.getValue(Boolean::class.java) != true) return
                statusRef.onDisconnect().removeValue()
                statusRef.setValue(
                    mapOf(
                        "username" to username,
                        "userId" to userId,
                        "online" to true,
                        "lastActive" to ServerValue.TIMESTAMP,
                        "isAdmin" to isAdmin,
                        "channel" to userChannel
                    )
                )

                userRef.updateChildren(
                    mapOf(
                        "username" to username,
                        "online" to true,
                        "lastSeen" to ServerValue.TIMESTAMP,
                        "channel" to userChannel,
                        "lastChatVisitAt" to ServerValue.TIMESTAMP,
                        "chatNotificationSentSinceLastVisit" to false,
                        "notifyWhenOffline" to false
                    )
                )
                userRef.onDisconnect().updateChildren(
                    mapOf(
                        "online" to false,
                        "lastSeen" to ServerValue.TIMESTAMP,
                        "notifyWhenOffline" to (notificationsEnabled && currentDeviceEnabled)
                    )
                )
                db.getReference("users/$safeKey/devices/$safeDeviceKey").updateChildren(
                    mapOf("offline" to false, "lastSeen" to ServerValue.TIMESTAMP)
                )
                db.getReference("users/$safeKey/devices/$safeDeviceKey").onDisconnect().updateChildren(
                    mapOf("offline" to true, "lastSeen" to ServerValue.TIMESTAMP)
                )
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        db.getReference(".info/connected").addValueEventListener(listener)
        connectedListener = listener
    }

    fun sendPresenceHeartbeat(presenceSessionId: String, username: String, userChannel: String) {
        db.getReference("status/$presenceSessionId").updateChildren(
            mapOf("lastActive" to ServerValue.TIMESTAMP, "online" to true, "channel" to userChannel)
        )
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        db.getReference("users/$safeKey").updateChildren(
            mapOf("lastSeen" to ServerValue.TIMESTAMP, "online" to true)
        )
    }

    fun setUserOfflineState(
        presenceSessionId: String?,
        username: String,
        deviceId: String,
        notifyWhenOffline: Boolean,
        removeStatus: Boolean
    ) {
        if (removeStatus && !presenceSessionId.isNullOrBlank()) {
            db.getReference("status/$presenceSessionId").removeValue()
        }
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val safeDeviceKey = StringNormalizer.getFirebaseSafeDeviceKey(deviceId)
        db.getReference("users/$safeKey").updateChildren(
            mapOf(
                "online" to false,
                "lastSeen" to ServerValue.TIMESTAMP,
                "notifyWhenOffline" to notifyWhenOffline
            )
        )
        db.getReference("users/$safeKey/devices/$safeDeviceKey").updateChildren(
            mapOf("offline" to true, "lastSeen" to ServerValue.TIMESTAMP)
        )
    }

    suspend fun setUserOfflineStateAndWait(
        presenceSessionId: String?,
        username: String,
        deviceId: String,
        notifyWhenOffline: Boolean,
        removeStatus: Boolean
    ) {
        if (removeStatus && !presenceSessionId.isNullOrBlank()) {
            db.getReference("status/$presenceSessionId").removeValue().await()
        }
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val safeDeviceKey = StringNormalizer.getFirebaseSafeDeviceKey(deviceId)
        db.getReference("users/$safeKey").updateChildren(
            mapOf(
                "online" to false,
                "lastSeen" to ServerValue.TIMESTAMP,
                "notifyWhenOffline" to notifyWhenOffline
            )
        ).await()
        db.getReference("users/$safeKey/devices/$safeDeviceKey").updateChildren(
            mapOf("offline" to true, "lastSeen" to ServerValue.TIMESTAMP)
        ).await()
    }

    fun observeStatus(
        isAdmin: Boolean,
        userChannel: String,
        onStatusSnapshot: (onlineUsers: List<OnlineUser>, allRawEntries: List<OnlineUser>, crazyOnline: List<CrazyOnlineUserItem>) -> Unit
    ) {
        statusListener?.let { statusQuery?.removeEventListener(it) }
        val query = if (isAdmin) db.getReference("status")
            else db.getReference("status").orderByChild("channel").equalTo(userChannel)
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val now = approxServerNow()
                val staleCutoff = 300_000L
                val rawList = mutableListOf<OnlineUser>()
                val grouped = LinkedHashMap<String, OnlineUser>()
                val crazyMap = LinkedHashMap<String, MutableList<String>>()
                val staleKeys = HashMap<String, Any?>()

                for (child in snapshot.children) {
                    val key = child.key ?: continue
                    val map = child.value as? Map<*, *> ?: continue
                    val isOnline = map["online"] as? Boolean ?: false
                    val lastActive = (map["lastActive"] as? Number)?.toLong() ?: 0L
                    if (!isOnline || (lastActive > 0L && now - lastActive > staleCutoff)) {
                        if (!isOnline) staleKeys[key] = null
                        continue
                    }
                    val uname = map["username"]?.toString() ?: continue
                    val uid = map["userId"]?.toString().orEmpty()
                    val isAdm = map["isAdmin"] as? Boolean ?: false
                    val ch = map["channel"]?.toString() ?: "general"
                    val entry = OnlineUser(
                        key = key,
                        username = uname,
                        userId = uid,
                        isAdmin = isAdm,
                        channel = ch,
                        lastActive = lastActive,
                        presenceUserIds = listOf(uid)
                    )
                    rawList.add(entry)
                    val groupKey = "username:${StringNormalizer.getFirebaseSafeUserKey(uname)}"
                    val prev = grouped[groupKey]
                    grouped[groupKey] = if (prev == null) entry else prev.copy(
                        isAdmin = prev.isAdmin || isAdm,
                        lastActive = maxOf(prev.lastActive, lastActive),
                        presenceUserIds = (prev.presenceUserIds + uid).distinct()
                    )
                    crazyMap.getOrPut(uname) { mutableListOf() }.add(key)
                }

                if (isAdmin && staleKeys.isNotEmpty()) {
                    db.getReference("status").updateChildren(staleKeys)
                }

                val adminMap = grouped.values.associateBy { it.username }
                val crazyList = crazyMap.map { (uname, ids) ->
                    CrazyOnlineUserItem(
                        username = uname,
                        userKey = StringNormalizer.getCrazyModeUserKey(uname),
                        deviceCount = ids.size,
                        active = false,
                        isAdmin = adminMap[uname]?.isAdmin == true
                    )
                }
                onStatusSnapshot(grouped.values.toList(), rawList, crazyList)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        query.addValueEventListener(listener)
        statusQuery = query
        statusListener = listener
    }

    suspend fun kickAndPurgeUserByAdmin(targetUsername: String) {
        val normTarget = StringNormalizer.normalizeName(targetUsername)
        val statusSnap = db.getReference("status").get().await()
        val updates = hashMapOf<String, Any?>()
        val targetUserIds = HashSet<String>()
        statusSnap.children.forEach { child ->
            val uname = child.child("username").value?.toString().orEmpty()
            if (StringNormalizer.normalizeName(uname) == normTarget || uname == targetUsername) {
                child.key?.let { updates["status/$it"] = null }
                child.child("userId").value?.toString()?.takeIf { it.isNotBlank() }?.let { targetUserIds.add(it) }
            }
        }
        val chatSnap = db.getReference("chat").get().await()
        chatSnap.children.forEach { child ->
            val name = child.child("name").value?.toString().orEmpty()
            val uid = child.child("userId").value?.toString().orEmpty()
            if (StringNormalizer.normalizeName(name) == normTarget || name == targetUsername || (uid.isNotBlank() && targetUserIds.contains(uid))) {
                val key = child.key ?: return@forEach
                updates["chat/$key"] = null
                updates["reactions/$key"] = null
            }
        }
        if (updates.isNotEmpty()) db.reference.updateChildren(updates).await()
    }

    suspend fun discoverChannelsFromRecentChat(): List<String> {
        val snap = runCatching {
            db.getReference("chat").orderByChild("timestamp").limitToLast(200).get().await()
        }.getOrNull() ?: return listOf("general", "admin")
        val set = LinkedHashSet<String>()
        set.add("general")
        set.add("admin")
        snap.children.forEach { child ->
            val ch = child.child("channel").value?.toString()?.trim()
            if (!ch.isNullOrBlank()) set.add(ch)
        }
        return set.toList()
    }

    // ---- User Settings, Profiles, Devices & Users List ----

    private fun parseBetterUi(raw: Map<*, *>?): BetterUiConfig {
        if (raw == null) return BetterUiConfig()
        val rawCfg = BetterUiConfig(
            enabled = raw["enabled"] as? Boolean ?: false,
            transparency = ((raw["transparency"] as? Number)?.toInt() ?: 4).coerceIn(0, 100),
            magnification = ((raw["magnification"] as? Number)?.toInt() ?: 0).coerceIn(0, 100),
            blur = ((raw["blur"] as? Number)?.toInt() ?: 20).coerceIn(0, 60),
            tintIntensity = ((raw["tintIntensity"] as? Number)?.toInt() ?: 18).coerceIn(0, 100),
            border = raw["border"] as? Boolean ?: true,
            shadowStyle = raw["shadowStyle"]?.toString() ?: "none",
            shadowIntensity = ((raw["shadowIntensity"] as? Number)?.toInt() ?: 100).coerceIn(0, 100),
            shadowColor = if (raw["shadowColor"]?.toString() == "black") "black" else "white",
            tintColor = raw["tintColor"]?.toString() ?: "white",
            dynamicTint = raw["dynamicTint"] as? Boolean ?: false,
            interfaceTintMode = raw["interfaceTintMode"]?.toString() ?: "match"
        )
        return rawCfg.copy(
            shadowStyle = rawCfg.normalizedShadowStyle(),
            tintColor = rawCfg.normalizedTintColor(),
            interfaceTintMode = rawCfg.normalizedInterfaceTintMode()
        )
    }

    private fun parseUserSettings(snap: DataSnapshot): UserSettingsData {
        val raw = snap.value as? Map<*, *> ?: return UserSettingsData()
        val betterMap = raw["betterUi"] as? Map<*, *>
        return UserSettingsData(
            profileImage = raw["profileImage"]?.toString().orEmpty(),
            chatBackground = raw["chatBackground"]?.toString() ?: "default",
            chatBackgroundCustom = raw["chatBackgroundCustom"]?.toString().orEmpty(),
            notificationsEnabled = raw["notificationsEnabled"] as? Boolean ?: false,
            betterUiEnabled = raw["betterUiEnabled"] as? Boolean ?: (betterMap?.get("enabled") as? Boolean ?: false),
            betterUi = parseBetterUi(betterMap),
            theme = if (raw["theme"]?.toString() == "light") "light" else "dark",
            loadingThemeDynamic = raw["loadingThemeDynamic"] as? Boolean ?: true,
            loadingTheme = if (raw["loadingTheme"]?.toString() == "light") "light" else "dark"
        )
    }

    suspend fun loadUserSettingsOnce(username: String): UserSettingsData {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val snap = runCatching { db.getReference("users/$safeKey/settings").get().await() }.getOrNull()
        return if (snap != null && snap.exists()) parseUserSettings(snap) else UserSettingsData()
    }

    fun observeUserSettings(username: String, onUpdate: (UserSettingsData) -> Unit) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val ref = db.getReference("users/$safeKey/settings")
        settingsListener?.let { settingsRef?.removeEventListener(it) }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (System.currentTimeMillis() - lastLocalSettingsWriteAt <= 2000L) return
                if (snapshot.exists()) onUpdate(parseUserSettings(snapshot))
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(listener)
        settingsRef = ref
        settingsListener = listener
    }

    suspend fun saveUserSettings(username: String, settings: UserSettingsData) {
        lastLocalSettingsWriteAt = System.currentTimeMillis()
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val normShadow = settings.betterUi.normalizedShadowStyle()
        val normTint = settings.betterUi.normalizedTintColor()
        val normInterfaceTint = settings.betterUi.normalizedInterfaceTintMode()
        val payload = mapOf(
            "profileImage" to settings.profileImage,
            "chatBackground" to settings.chatBackground,
            "chatBackgroundCustom" to settings.chatBackgroundCustom,
            "notificationsEnabled" to settings.notificationsEnabled,
            "betterUiEnabled" to settings.betterUiEnabled,
            "betterUi" to mapOf(
                "enabled" to settings.betterUiEnabled,
                "transparency" to settings.betterUi.transparency,
                "magnification" to settings.betterUi.magnification,
                "blur" to settings.betterUi.blur,
                "tintIntensity" to settings.betterUi.tintIntensity,
                "border" to settings.betterUi.border,
                "shadowStyle" to normShadow,
                "shadowIntensity" to settings.betterUi.shadowIntensity,
                "shadowColor" to settings.betterUi.shadowColor,
                "tintColor" to normTint,
                "dynamicTint" to settings.betterUi.dynamicTint,
                "interfaceTintMode" to normInterfaceTint,
                "tintMode" to settings.theme
            ),
            "theme" to settings.theme,
            "loadingThemeDynamic" to settings.loadingThemeDynamic,
            "loadingTheme" to settings.loadingTheme,
            "lastUpdated" to ServerValue.TIMESTAMP
        )
        db.getReference("users/$safeKey/settings").setValue(payload).await()
    }

    fun observeDeviceNotifications(username: String, onUpdate: (List<DeviceNotificationEntry>) -> Unit) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val ref = db.getReference("users/$safeKey/devices")
        devicesListener?.let { devicesRef?.removeEventListener(it) }
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val out = snapshot.children.mapNotNull { child ->
                    val dk = child.key ?: return@mapNotNull null
                    val map = child.value as? Map<*, *> ?: return@mapNotNull null
                    DeviceNotificationEntry(
                        deviceKey = dk,
                        playerId = map["playerId"]?.toString().orEmpty(),
                        label = map["label"]?.toString().orEmpty().ifBlank { dk },
                        enabled = map["enabled"] as? Boolean ?: true,
                        offline = map["offline"] as? Boolean ?: false,
                        lastSeen = (map["lastSeen"] as? Number)?.toLong() ?: 0L
                    )
                }.sortedByDescending { it.lastSeen }
                onUpdate(out)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(listener)
        devicesRef = ref
        devicesListener = listener
    }

    suspend fun toggleDeviceNotification(username: String, deviceKey: String, enabled: Boolean) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        db.getReference("users/$safeKey/devices/$deviceKey").updateChildren(
            mapOf("enabled" to enabled, "lastUpdated" to ServerValue.TIMESTAMP)
        ).await()
    }

    suspend fun fetchAllUsersForAdmin(): List<RegisteredUserEntry> {
        val snap = db.getReference("users").get().await()
        return snap.children.mapNotNull { child ->
            val key = child.key ?: return@mapNotNull null
            val uname = child.child("username").value?.toString()?.takeIf { it.isNotBlank() } ?: key
            RegisteredUserEntry(
                safeKey = key,
                username = uname,
                isOnline = child.child("online").value as? Boolean ?: false,
                lastSeen = (child.child("lastSeen").value as? Number)?.toLong() ?: 0L,
                channel = child.child("channel").value?.toString() ?: "general",
                isAdmin = child.child("isAdmin").value as? Boolean ?: false,
                profileImage = child.child("settings/profileImage").value?.toString()?.takeIf { it.isNotBlank() }
            )
        }.sortedWith(compareByDescending<RegisteredUserEntry> { it.isOnline }.thenByDescending { it.lastSeen })
    }

    fun parseOtherUsersBetterUi(users: JSONObject, currentUsername: String): List<OtherUserBetterUiPreset> {
        val selfSafeKey = StringNormalizer.getFirebaseSafeUserKey(currentUsername)
        val out = mutableListOf<OtherUserBetterUiPreset>()
        val keys = users.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (key == selfSafeKey) continue
            val user = users.optJSONObject(key) ?: continue
            val better = user.optJSONObject("betterUi") ?: continue
            val betterMap = HashMap<String, Any?>()
            val betterKeys = better.keys()
            while (betterKeys.hasNext()) {
                val betterKey = betterKeys.next()
                betterMap[betterKey] = better.opt(betterKey)
            }
            val username = user.optString("username", key).ifBlank { key }
            out.add(
                OtherUserBetterUiPreset(
                    username = username,
                    safeKey = key,
                    enabled = better.optBoolean("enabled", false),
                    profileImage = user.optString("profileImage").takeIf { it.isNotBlank() },
                    lastUpdated = user.optLong("lastUpdated", 0L),
                    config = parseBetterUi(betterMap)
                )
            )
        }
        return out.sortedByDescending { it.lastUpdated }
    }

    suspend fun fetchProfileImageMap(usernames: List<String>): Map<String, String> = coroutineScope {
        val pairs = usernames.distinct().map { name ->
            async {
                val safeKey = StringNormalizer.getFirebaseSafeUserKey(name)
                val snap = runCatching { db.getReference("users/$safeKey/settings/profileImage").get().await() }.getOrNull()
                val url = snap?.value?.toString()?.takeIf { it.isNotBlank() }
                if (url != null) name to url else null
            }
        }.awaitAll()
        buildMap {
            pairs.forEach { pair ->
                if (pair != null) put(pair.first, pair.second)
            }
        }
    }

    fun observeProfileImage(
        username: String,
        onUpdate: (String?) -> Unit,
        onError: (Exception) -> Unit
    ) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        if (profileImageListeners.containsKey(safeKey)) return

        val ref = db.getReference("users/$safeKey/settings/profileImage")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                onUpdate(snapshot.value?.toString()?.takeIf { it.isNotBlank() })
            }

            override fun onCancelled(error: DatabaseError) {
                ref.removeEventListener(this)
                profileImageListeners.remove(safeKey)
                onError(error.toException())
            }
        }
        profileImageListeners[safeKey] = ref to listener
        ref.addValueEventListener(listener)
    }

    // ---- Activity Register ----

    private var activeSessionId: String? = null
    private var activeSafeUserKey: String? = null

    fun startActivityRegistration(username: String, userId: String) {
        val safeKey = StringNormalizer.getFirebaseSafeUserKey(username)
        val sessionId = "session_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        activeSessionId = sessionId
        activeSafeUserKey = safeKey
        val ref = db.getReference("register/$safeKey/$sessionId")
        val now = System.currentTimeMillis()
        val readable = SimpleDateFormat("M/d/yyyy, h:mm:ss a", Locale.US).format(Date(now))
        ref.setValue(
            mapOf(
                "username" to username,
                "userId" to userId,
                "page" to "android-app://com.bhavishya.messenger",
                "entryTime" to ServerValue.TIMESTAMP,
                "entryTimeClient" to now,
                "entryTimeReadable" to readable,
                "status" to "active",
                "userAgent" to "BhavishyaAndroid/1.0 (${Build.MANUFACTURER} ${Build.MODEL}; Android ${Build.VERSION.RELEASE})",
                "viewport" to mapOf("width" to 0, "height" to 0)
            )
        )
        ref.onDisconnect().updateChildren(
            mapOf(
                "leftTime" to ServerValue.TIMESTAMP,
                "leftTimeClient" to System.currentTimeMillis(),
                "status" to "left"
            )
        )
    }

    fun logActivity(type: String, details: Map<String, Any> = emptyMap()) {
        val safeKey = activeSafeUserKey ?: return
        val sessionId = activeSessionId ?: return
        val now = System.currentTimeMillis()
        val readable = SimpleDateFormat("h:mm:ss a", Locale.US).format(Date(now))
        db.getReference("register/$safeKey/$sessionId/activities").push().setValue(
            mapOf(
                "type" to type,
                "details" to details,
                "clientTime" to now,
                "timeReadable" to readable,
                "timestamp" to ServerValue.TIMESTAMP
            )
        )
    }

    fun finalizeActivityRegistration() {
        val safeKey = activeSafeUserKey ?: return
        val sessionId = activeSessionId ?: return
        logActivity("session_left")
        val now = System.currentTimeMillis()
        val readable = SimpleDateFormat("M/d/yyyy, h:mm:ss a", Locale.US).format(Date(now))
        db.getReference("register/$safeKey/$sessionId").updateChildren(
            mapOf(
                "leftTime" to ServerValue.TIMESTAMP,
                "leftTimeClient" to now,
                "leftTimeReadable" to readable,
                "status" to "left"
            )
        )
        activeSessionId = null
        activeSafeUserKey = null
    }

    // ---- Crazy Mode (Remote Admin Bug Mode) ----

    suspend fun clearInitialCrazyStateForUser(username: String) {
        val key = StringNormalizer.getCrazyModeUserKey(username)
        runCatching { db.getReference("crazyMode/users/$key").removeValue().await() }
    }

    fun observeCrazyModeUsers(
        currentUsername: String,
        isAdmin: Boolean,
        onSelfRemoteChanged: (Boolean) -> Unit,
        onActiveMapChanged: (Map<String, Boolean>) -> Unit
    ) {
        val selfKey = StringNormalizer.getCrazyModeUserKey(currentUsername)
        crazyUsersListener?.let { crazyUsersRef?.removeEventListener(it) }
        val ref = if (isAdmin) db.getReference("crazyMode/users")
            else db.getReference("crazyMode/users/$selfKey")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val map = HashMap<String, Boolean>()
                if (isAdmin) {
                    for (child in snapshot.children) {
                        val key = child.key ?: continue
                        map[key] = child.child("active").value as? Boolean ?: false
                    }
                } else {
                    map[selfKey] = snapshot.child("active").value as? Boolean ?: false
                }
                onActiveMapChanged(map)
                onSelfRemoteChanged(map[selfKey] == true)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        ref.addValueEventListener(listener)
        crazyUsersRef = ref
        crazyUsersListener = listener
    }

    suspend fun setRemoteCrazyMode(userKey: String, active: Boolean, adminUsername: String) {
        val ref = db.getReference("crazyMode/users/$userKey")
        if (active) {
            ref.setValue(
                mapOf(
                    "active" to true,
                    "updatedAt" to ServerValue.TIMESTAMP,
                    "updatedBy" to adminUsername
                )
            ).await()
        } else {
            ref.removeValue().await()
        }
    }

    suspend fun setRemoteCrazyModeBatch(userKeys: List<String>, active: Boolean, adminUsername: String) {
        val updates = hashMapOf<String, Any?>()
        userKeys.forEach { key ->
            updates["crazyMode/users/$key"] = if (active) {
                mapOf(
                    "active" to true,
                    "updatedAt" to ServerValue.TIMESTAMP,
                    "updatedBy" to adminUsername
                )
            } else null
        }
        if (updates.isNotEmpty()) db.reference.updateChildren(updates).await()
    }

    fun detachAllMessengerListeners() {
        detachRealtimeChatListener()
        reactionListeners.values.forEach { (ref, listener) -> ref.removeEventListener(listener) }
        reactionListeners.clear()
        reactionsCache.clear()
        typingListener?.let { typingQuery?.removeEventListener(it) }
        statusListener?.let { statusQuery?.removeEventListener(it) }
        connectedListener?.let { db.getReference(".info/connected").removeEventListener(it) }
        offsetListener?.let { db.getReference(".info/serverTimeOffset").removeEventListener(it) }
        settingsListener?.let { settingsRef?.removeEventListener(it) }
        devicesListener?.let { devicesRef?.removeEventListener(it) }
        crazyUsersListener?.let { crazyUsersRef?.removeEventListener(it) }
        typingListener = null
        typingQuery = null
        statusListener = null
        statusQuery = null
        connectedListener = null
        offsetListener = null
        settingsRef = null
        settingsListener = null
        devicesRef = null
        devicesListener = null
        crazyUsersListener = null
        crazyUsersRef = null
        profileImageListeners.values.forEach { (ref, listener) ->
            ref.removeEventListener(listener)
        }
        profileImageListeners.clear()
    }
}
