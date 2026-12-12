package com.bhavishya.messenger.data

import android.util.Base64
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.model.GiphyItem
import com.bhavishya.messenger.data.model.LinkPreviewData
import com.bhavishya.messenger.data.model.LoginFormInput
import com.bhavishya.messenger.data.model.WrappedKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.regex.Pattern

class ApiException(val statusCode: Int, message: String, val retryAfterSeconds: Int = 0) : Exception(message)

data class CloudinaryUploadResult(
    val secureUrl: String,
    val publicId: String,
    val resourceType: String,
    val format: String,
    val bytes: Long
)

data class SupabaseUploadResult(
    val publicUrl: String,
    val storagePath: String
)

data class PrivateMessageRecord(
    val messageId: String,
    val iv: String,
    val ciphertext: String,
    val createdAt: String,
    val updatedAt: String
)

data class PrivateChallengeResult(
    val configured: Boolean,
    val salt: String
)

data class MessengerLoginResult(
    val allowed: Boolean,
    val isAdmin: Boolean = false,
    val channel: String = "general",
    val customToken: String = "",
    val username: String = ""
)

data class PrivateAccessResult(
    val token: String,
    val passwordSalt: String,
    val passwordWrappedKey: WrappedKey
)

object AppConfig {
    const val PUSH_SERVER_URL = "https://secret-messenger-push.onrender.com"
    const val ONESIGNAL_APP_ID = "453e37ab-e655-4aee-a716-1234072cf2a8"
    const val CLOUDINARY_CLOUD_NAME = "dbjmbf92h"
    const val CLOUDINARY_UPLOAD_PRESET = "chat_upload"
    const val SUPABASE_URL = "https://aouzfetjvfmvqrnswseq.supabase.co"
    const val SUPABASE_TUS_URL = "https://aouzfetjvfmvqrnswseq.storage.supabase.co/storage/v1/upload/resumable"
    const val SUPABASE_ANON_KEY = "sb_publishable_p8Bp4oomauG6Sszp5cvY5Q_88wJrPyt"
    const val SUPABASE_BUCKET = "chat-files"
    const val GIPHY_API_KEY = "vOZ9DUETgO57IEWcNxTNjpDVMrZC4G4I"
    const val EMAILJS_SERVICE_ID = "service_o5fuvdj"
    const val EMAILJS_TEMPLATE_ID = "template_gfzy3aw"
    const val EMAILJS_PUBLIC_KEY = "IlVJwCd-9iAQIiHI7"
    const val TOROSHIA_AI_URL = "https://bhavishya-meteor.onrender.com/ask"
}

class NetworkRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(90, TimeUnit.SECONDS)
        .build()

    private val aiClient = client.newBuilder()
        .readTimeout(75, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaTypeOrNull()

    // ---- Push Server ----

    suspend fun saveOneSignalPlayerId(
        idToken: String,
        username: String,
        playerId: String,
        deviceId: String,
        deviceLabel: String,
        enabled: Boolean
    ) = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("username", username)
            put("playerId", playerId)
            put("deviceId", deviceId)
            put("label", deviceLabel)
            put("deviceLabel", deviceLabel)
            put("enabled", enabled)
        }
        val req = Request.Builder()
            .url("${AppConfig.PUSH_SERVER_URL}/save-onesignal-id")
            .header("Authorization", "Bearer $idToken")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        runCatching { client.newCall(req).execute().use { } }
    }

    suspend fun markUserOffline(
        idToken: String,
        username: String,
        deviceId: String,
        notifyWhenOffline: Boolean
    ) = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("username", username)
            put("deviceId", deviceId)
            put("offline", true)
            put("notifyWhenOffline", notifyWhenOffline)
        }
        val req = Request.Builder()
            .url("${AppConfig.PUSH_SERVER_URL}/mark-user-offline")
            .header("Authorization", "Bearer $idToken")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        runCatching { client.newCall(req).execute().use { } }
    }

    suspend fun summonUser(
        idToken: String,
        targetUsername: String,
        senderUsername: String,
        reason: String
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("targetUsername", targetUsername)
            put("senderUsername", senderUsername)
            put("reason", reason)
        }
        val req = Request.Builder()
            .url("${AppConfig.PUSH_SERVER_URL}/summon-user")
            .header("Authorization", "Bearer $idToken")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
            if (!resp.isSuccessful) {
                throw ApiException(resp.code, obj.optString("error", "Failed to summon user (${resp.code})"))
            }
            obj.optString("message", "Summoned $targetUsername")
        }
    }

    // ---- Messenger Authentication API ----

    suspend fun messengerLogin(input: LoginFormInput, deviceUserId: String): MessengerLoginResult =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("username", input.username.trim())
                put("password", input.password)
                put("robo_id", input.roboId.trim())
                put("deviceUserId", deviceUserId)
            }
            val request = Request.Builder()
                .url("${AppConfig.PUSH_SERVER_URL}/messenger/login")
                .header("Cache-Control", "no-store")
                .post(body.toString().toRequestBody(jsonMediaType))
                .build()
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
                if (response.code == 401) {
                    return@withContext MessengerLoginResult(allowed = false)
                }
                if (!response.isSuccessful) {
                    throw ApiException(
                        response.code,
                        obj.optString("error", "Messenger sign-in failed (${response.code}).")
                    )
                }
                MessengerLoginResult(
                    allowed = obj.optBoolean("ok", false),
                    isAdmin = obj.optBoolean("isAdmin", false),
                    channel = obj.optString("channel", "general"),
                    customToken = obj.optString("customToken", ""),
                    username = obj.optString("username", input.username.trim())
                )
            }
        }

    suspend fun renameMessengerUsername(idToken: String, newUsername: String): Pair<String, String> =
        withContext(Dispatchers.IO) {
            val obj = executePrivateJson(
                "/messenger/rename",
                method = "POST",
                body = JSONObject().put("username", newUsername),
                bearerToken = idToken
            )
            obj.optString("customToken") to obj.optString("username", newUsername)
        }

    suspend fun changeMessengerPassword(idToken: String, newPassword: String) =
        withContext(Dispatchers.IO) {
            executePrivateJson(
                "/messenger/password",
                method = "POST",
                body = JSONObject().put("password", newPassword),
                bearerToken = idToken
            )
        }

    suspend fun toggleMessengerReaction(idToken: String, messageKey: String, emoji: String, action: String = "toggle") =
        withContext(Dispatchers.IO) {
            executePrivateJson(
                "/messenger/reactions",
                method = "POST",
                body = JSONObject()
                    .put("messageKey", messageKey)
                    .put("emoji", emoji)
                    .put("action", action),
                bearerToken = idToken
            )
        }

    suspend fun fetchSharedBetterUiSettings(idToken: String): JSONObject =
        withContext(Dispatchers.IO) {
            executePrivateJson(
                "/messenger/public-settings",
                method = "GET",
                bearerToken = idToken
            )
        }

    suspend fun markMessengerMessagesSeen(idToken: String, messageKeys: List<String>) =
        withContext(Dispatchers.IO) {
            executePrivateJson(
                "/messenger/messages/seen",
                method = "POST",
                body = JSONObject().put("messageKeys", JSONArray(messageKeys.take(100))),
                bearerToken = idToken
            )
        }

    // ---- Private Channels API ----

    private fun executePrivateJson(
        path: String,
        method: String = "GET",
        body: JSONObject? = null,
        bearerToken: String? = null
    ): JSONObject {
        val builder = Request.Builder().url("${AppConfig.PUSH_SERVER_URL}$path")
        if (!bearerToken.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $bearerToken")
        }
        when (method) {
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(jsonMediaType))
            "PUT" -> builder.put((body?.toString() ?: "{}").toRequestBody(jsonMediaType))
            "DELETE" -> builder.delete()
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            val obj = runCatching { JSONObject(raw) }.getOrNull() ?: JSONObject()
            if (!resp.isSuccessful) {
                throw ApiException(
                    statusCode = resp.code,
                    message = obj.optString("error", "Private channel request failed (${resp.code})."),
                    retryAfterSeconds = obj.optInt("retryAfterSeconds", 0)
                )
            }
            return obj
        }
    }

    suspend fun privateChallenge(channelId: String): PrivateChallengeResult = withContext(Dispatchers.IO) {
        val obj = executePrivateJson(
            "/private-channels/challenge",
            method = "POST",
            body = JSONObject().put("channelId", channelId)
        )
        PrivateChallengeResult(
            configured = obj.optBoolean("configured", false),
            salt = obj.optString("salt", "")
        )
    }

    suspend fun privateRequestSetupOtp(channelId: String, email: String) = withContext(Dispatchers.IO) {
        executePrivateJson(
            "/private-channels/setup/request-otp",
            method = "POST",
            body = JSONObject().put("channelId", channelId).put("email", email)
        )
    }

    suspend fun privateRequestRecoveryOtp(channelId: String) = withContext(Dispatchers.IO) {
        executePrivateJson(
            "/private-channels/recovery/request",
            method = "POST",
            body = JSONObject().put("channelId", channelId)
        )
    }

    suspend fun privateVerifyOtp(channelId: String, code: String, purpose: String, email: String? = null): String =
        withContext(Dispatchers.IO) {
            val body = JSONObject().apply {
                put("channelId", channelId)
                put("code", code)
                put("purpose", purpose)
                if (!email.isNullOrBlank()) put("email", email)
            }
            val obj = executePrivateJson("/private-channels/recovery/verify", method = "POST", body = body)
            obj.optString("resetToken")
        }

    suspend fun privateSetupChannel(
        channelId: String,
        setupToken: String,
        email: String,
        passwordSalt: String,
        passwordVerifier: String,
        passwordWrappedKey: WrappedKey,
        roomKeyBase64Url: String
    ): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("channelId", channelId)
            put("setupToken", setupToken)
            put("email", email)
            put("passwordSalt", passwordSalt)
            put("passwordVerifier", passwordVerifier)
            put("passwordWrappedKey", JSONObject().apply {
                put("iv", passwordWrappedKey.iv)
                put("ciphertext", passwordWrappedKey.ciphertext)
            })
            put("roomKey", roomKeyBase64Url)
        }
        val obj = executePrivateJson("/private-channels/setup", method = "POST", body = body)
        obj.optBoolean("created", false)
    }

    suspend fun privateAccessChannel(channelId: String, passwordVerifier: String): PrivateAccessResult =
        withContext(Dispatchers.IO) {
            val obj = executePrivateJson(
                "/private-channels/access",
                method = "POST",
                body = JSONObject().put("channelId", channelId).put("passwordVerifier", passwordVerifier)
            )
            val channelObj = obj.getJSONObject("channel")
            val wrappedObj = channelObj.getJSONObject("passwordWrappedKey")
            PrivateAccessResult(
                token = obj.getString("token"),
                passwordSalt = channelObj.getString("passwordSalt"),
                passwordWrappedKey = WrappedKey(
                    iv = wrappedObj.getString("iv"),
                    ciphertext = wrappedObj.getString("ciphertext")
                )
            )
        }

    suspend fun privateEscrowKey(channelId: String, roomToken: String, roomKeyBase64Url: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                executePrivateJson(
                    "/private-channels/key-escrow",
                    method = "POST",
                    body = JSONObject().put("channelId", channelId).put("roomKey", roomKeyBase64Url),
                    bearerToken = roomToken
                )
                true
            }.getOrDefault(false)
        }

    suspend fun privateGetRecoveryMetadata(channelId: String, resetToken: String): String =
        withContext(Dispatchers.IO) {
            val encoded = URLEncoder.encode(channelId, "UTF-8")
            val obj = executePrivateJson(
                "/private-channels/recovery/metadata?channelId=$encoded",
                method = "GET",
                bearerToken = resetToken
            )
            obj.getString("roomKey")
        }

    suspend fun privateResetPassword(
        channelId: String,
        resetToken: String,
        passwordSalt: String,
        passwordVerifier: String,
        passwordWrappedKey: WrappedKey
    ): String = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("channelId", channelId)
            put("resetToken", resetToken)
            put("passwordSalt", passwordSalt)
            put("passwordVerifier", passwordVerifier)
            put("passwordWrappedKey", JSONObject().apply {
                put("iv", passwordWrappedKey.iv)
                put("ciphertext", passwordWrappedKey.ciphertext)
            })
        }
        val obj = executePrivateJson("/private-channels/recovery/reset", method = "POST", body = body)
        obj.optString("token")
    }

    suspend fun privateFetchMessages(channelId: String, token: String, after: String = ""): List<PrivateMessageRecord> =
        withContext(Dispatchers.IO) {
            val encChannel = URLEncoder.encode(channelId, "UTF-8")
            val encAfter = URLEncoder.encode(after, "UTF-8")
            val obj = executePrivateJson(
                "/private-channels/messages?channelId=$encChannel&after=$encAfter",
                method = "GET",
                bearerToken = token
            )
            val arr = obj.optJSONArray("messages") ?: JSONArray()
            buildList {
                for (i in 0 until arr.length()) {
                    val rec = arr.optJSONObject(i) ?: continue
                    val id = rec.optString("message_id")
                    if (id.isNotBlank()) {
                        add(
                            PrivateMessageRecord(
                                messageId = id,
                                iv = rec.optString("iv"),
                                ciphertext = rec.optString("ciphertext"),
                                createdAt = rec.optString("created_at"),
                                updatedAt = rec.optString("updated_at")
                            )
                        )
                    }
                }
            }
        }

    suspend fun privatePostMessage(
        channelId: String,
        token: String,
        messageId: String,
        iv: String,
        ciphertext: String
    ) = withContext(Dispatchers.IO) {
        executePrivateJson(
            "/private-channels/messages",
            method = "POST",
            body = JSONObject().apply {
                put("channelId", channelId)
                put("messageId", messageId)
                put("iv", iv)
                put("ciphertext", ciphertext)
            },
            bearerToken = token
        )
    }

    suspend fun privateUpdateMessage(
        channelId: String,
        token: String,
        messageId: String,
        iv: String,
        ciphertext: String
    ) = withContext(Dispatchers.IO) {
        val encId = URLEncoder.encode(messageId, "UTF-8")
        executePrivateJson(
            "/private-channels/messages/$encId",
            method = "PUT",
            body = JSONObject().apply {
                put("channelId", channelId)
                put("iv", iv)
                put("ciphertext", ciphertext)
            },
            bearerToken = token
        )
    }

    suspend fun privateDeleteMessage(channelId: String, token: String, messageId: String) =
        withContext(Dispatchers.IO) {
            val encId = URLEncoder.encode(messageId, "UTF-8")
            val encCh = URLEncoder.encode(channelId, "UTF-8")
            executePrivateJson(
                "/private-channels/messages/$encId?channelId=$encCh",
                method = "DELETE",
                bearerToken = token
            )
        }

    suspend fun privateClearMessages(channelId: String, token: String) =
        withContext(Dispatchers.IO) {
            val encCh = URLEncoder.encode(channelId, "UTF-8")
            executePrivateJson(
                "/private-channels/messages?channelId=$encCh",
                method = "DELETE",
                bearerToken = token
            )
        }

    // ---- Cloudinary Upload ----

    suspend fun uploadBytesToCloudinary(
        bytes: ByteArray,
        fileName: String,
        mimeType: String,
        resourceType: String, // "image" | "video" | "raw"
        onProgress: (Float) -> Unit = {}
    ): CloudinaryUploadResult = withContext(Dispatchers.IO) {
        val tempFile = File.createTempFile("cld_up_", "_${StringNormalizer.sanitizeChatFileName(fileName)}")
        try {
            tempFile.writeBytes(bytes)
            uploadFileToCloudinary(tempFile, fileName, mimeType, resourceType, onProgress)
        } finally {
            tempFile.delete()
        }
    }

    suspend fun uploadFileToCloudinary(
        file: File,
        fileName: String,
        mimeType: String,
        resourceType: String,
        onProgress: (Float) -> Unit = {}
    ): CloudinaryUploadResult = withContext(Dispatchers.IO) {
        val endpoint = "https://api.cloudinary.com/v1_1/${AppConfig.CLOUDINARY_CLOUD_NAME}/$resourceType/upload"
        val totalSize = file.length()
        val chunkThreshold = 20L * 1024L * 1024L

        if (totalSize <= chunkThreshold) {
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("upload_preset", AppConfig.CLOUDINARY_UPLOAD_PRESET)
                .addFormDataPart(
                    "file",
                    fileName,
                    file.readBytes().toRequestBody(mimeType.toMediaTypeOrNull())
                )
                .build()
            onProgress(0.25f)
            val req = Request.Builder().url(endpoint).post(body).build()
            client.newCall(req).execute().use { resp ->
                val raw = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = runCatching { JSONObject(raw).optJSONObject("error")?.optString("message") }.getOrNull()
                    throw ApiException(resp.code, err ?: "Cloudinary upload failed (${resp.code})")
                }
                val obj = JSONObject(raw)
                onProgress(1f)
                return@withContext CloudinaryUploadResult(
                    secureUrl = obj.getString("secure_url"),
                    publicId = obj.optString("public_id"),
                    resourceType = obj.optString("resource_type", resourceType),
                    format = obj.optString("format"),
                    bytes = obj.optLong("bytes", totalSize)
                )
            }
        } else {
            val uniqueUploadId = UUID.randomUUID().toString()
            val chunkSize = (20 * 1024 * 1024)
            var offset = 0L
            var lastResponseObj: JSONObject? = null
            FileInputStream(file).use { fis ->
                val buffer = ByteArray(chunkSize)
                while (offset < totalSize) {
                    val toRead = minOf(chunkSize.toLong(), totalSize - offset).toInt()
                    var readTotal = 0
                    while (readTotal < toRead) {
                        val n = fis.read(buffer, readTotal, toRead - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val end = offset + readTotal
                    val partBody = MultipartBody.Builder()
                        .setType(MultipartBody.FORM)
                        .addFormDataPart("upload_preset", AppConfig.CLOUDINARY_UPLOAD_PRESET)
                        .addFormDataPart(
                            "file",
                            fileName,
                            buffer.copyOf(readTotal).toRequestBody("application/octet-stream".toMediaTypeOrNull())
                        )
                        .build()
                    val req = Request.Builder()
                        .url(endpoint)
                        .header("X-Unique-Upload-Id", uniqueUploadId)
                        .header("Content-Range", "bytes $offset-${end - 1}/$totalSize")
                        .post(partBody)
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val raw = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            throw ApiException(resp.code, "Chunked Cloudinary upload failed (${resp.code})")
                        }
                        lastResponseObj = runCatching { JSONObject(raw) }.getOrNull()
                    }
                    offset = end
                    onProgress((offset.toFloat() / totalSize.toFloat()).coerceIn(0f, 0.99f))
                }
            }
            val obj = lastResponseObj ?: throw ApiException(500, "Empty Cloudinary chunk response")
            onProgress(1f)
            return@withContext CloudinaryUploadResult(
                secureUrl = obj.getString("secure_url"),
                publicId = obj.optString("public_id"),
                resourceType = obj.optString("resource_type", resourceType),
                format = obj.optString("format"),
                bytes = obj.optLong("bytes", totalSize)
            )
        }
    }

    // ---- Supabase Storage Upload (Direct + TUS Resumable > 6MB) ----

    suspend fun uploadFileToSupabase(
        file: File,
        userId: String,
        originalName: String,
        mimeType: String,
        onProgress: (Float) -> Unit = {}
    ): SupabaseUploadResult = withContext(Dispatchers.IO) {
        val safeName = StringNormalizer.sanitizeChatFileName(originalName)
        val objectName = "${userId}_${System.currentTimeMillis()}_$safeName"
        val encodedObject = URLEncoder.encode(objectName, "UTF-8").replace("+", "%20")
        val contentType = mimeType.ifBlank { "application/octet-stream" }
        val totalSize = file.length()
        val resumableThreshold = 6L * 1024L * 1024L

        if (totalSize <= resumableThreshold) {
            val req = Request.Builder()
                .url("${AppConfig.SUPABASE_URL}/storage/v1/object/${AppConfig.SUPABASE_BUCKET}/$encodedObject")
                .header("apikey", AppConfig.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer ${AppConfig.SUPABASE_ANON_KEY}")
                .header("x-upsert", "false")
                .header("cache-control", "3600")
                .post(file.readBytes().toRequestBody(contentType.toMediaTypeOrNull()))
                .build()
            onProgress(0.3f)
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw ApiException(resp.code, "Supabase upload failed (${resp.code})")
                }
            }
            onProgress(1f)
        } else {
            fun b64(v: String) = Base64.encodeToString(v.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            val uploadMeta = listOf(
                "bucketName ${b64(AppConfig.SUPABASE_BUCKET)}",
                "objectName ${b64(objectName)}",
                "contentType ${b64(contentType)}",
                "cacheControl ${b64("3600")}"
            ).joinToString(",")
            val createReq = Request.Builder()
                .url(AppConfig.SUPABASE_TUS_URL)
                .header("apikey", AppConfig.SUPABASE_ANON_KEY)
                .header("Authorization", "Bearer ${AppConfig.SUPABASE_ANON_KEY}")
                .header("Tus-Resumable", "1.0.0")
                .header("Upload-Length", totalSize.toString())
                .header("Upload-Metadata", uploadMeta)
                .post(ByteArray(0).toRequestBody(null))
                .build()
            val uploadUrl = client.newCall(createReq).execute().use { resp ->
                if (!resp.isSuccessful) throw ApiException(resp.code, "Supabase TUS init failed (${resp.code})")
                resp.header("Location") ?: throw ApiException(500, "Missing TUS Location header")
            }.let { loc ->
                if (loc.startsWith("http")) loc else "https://aouzfetjvfmvqrnswseq.storage.supabase.co$loc"
            }

            val chunkSize = 6 * 1024 * 1024
            var offset = 0L
            FileInputStream(file).use { fis ->
                val buf = ByteArray(chunkSize)
                while (offset < totalSize) {
                    val toRead = minOf(chunkSize.toLong(), totalSize - offset).toInt()
                    var readTotal = 0
                    while (readTotal < toRead) {
                        val n = fis.read(buf, readTotal, toRead - readTotal)
                        if (n <= 0) break
                        readTotal += n
                    }
                    val patchReq = Request.Builder()
                        .url(uploadUrl)
                        .header("apikey", AppConfig.SUPABASE_ANON_KEY)
                        .header("Authorization", "Bearer ${AppConfig.SUPABASE_ANON_KEY}")
                        .header("Tus-Resumable", "1.0.0")
                        .header("Upload-Offset", offset.toString())
                        .header("Content-Type", "application/offset+octet-stream")
                        .patch(buf.copyOf(readTotal).toRequestBody("application/offset+octet-stream".toMediaTypeOrNull()))
                        .build()
                    client.newCall(patchReq).execute().use { resp ->
                        if (!resp.isSuccessful) throw ApiException(resp.code, "Supabase TUS patch failed (${resp.code})")
                    }
                    offset += readTotal
                    onProgress((offset.toFloat() / totalSize.toFloat()).coerceIn(0f, 1f))
                }
            }
        }

        val publicUrl = "${AppConfig.SUPABASE_URL}/storage/v1/object/public/${AppConfig.SUPABASE_BUCKET}/$encodedObject"
        SupabaseUploadResult(publicUrl = publicUrl, storagePath = objectName)
    }

    // ---- Download Raw Bytes (for private encrypted media or downloads) ----

    suspend fun downloadBytes(url: String): ByteArray = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiException(resp.code, "Download failed (${resp.code})")
            resp.body?.bytes() ?: ByteArray(0)
        }
    }

    // ---- Giphy API ----

    suspend fun fetchGiphy(isSticker: Boolean, query: String, offset: Int): List<GiphyItem> =
        withContext(Dispatchers.IO) {
            val type = if (isSticker) "stickers" else "gifs"
            val endpoint = if (query.isBlank()) "trending" else "search"
            val qParam = if (query.isBlank()) "" else "&q=${URLEncoder.encode(query, "UTF-8")}&lang=en"
            val url = "https://api.giphy.com/v1/$type/$endpoint?api_key=${AppConfig.GIPHY_API_KEY}&limit=24&offset=$offset&rating=pg-13$qParam"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext emptyList()
                val raw = resp.body?.string().orEmpty()
                val arr = JSONObject(raw).optJSONArray("data") ?: return@withContext emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val images = item.optJSONObject("images") ?: continue
                        val fixedWidth = images.optJSONObject("fixed_width")?.optString("url").orEmpty()
                        val downsampled = images.optJSONObject("fixed_width_downsampled")?.optString("url").orEmpty()
                        val medium = images.optJSONObject("downsized_medium")?.optString("url").orEmpty()
                        val downsized = images.optJSONObject("downsized")?.optString("url").orEmpty()
                        val original = images.optJSONObject("original")?.optString("url").orEmpty()
                        val preview = downsampled.ifBlank { fixedWidth }.ifBlank { downsized }.ifBlank { original }
                        val send = fixedWidth.ifBlank { downsampled }.ifBlank { medium }.ifBlank { downsized }.ifBlank { original }
                        if (send.isNotBlank()) {
                            add(
                                GiphyItem(
                                    id = item.optString("id"),
                                    title = item.optString("title"),
                                    previewUrl = preview,
                                    sendUrl = send
                                )
                            )
                        }
                    }
                }
            }
        }

    // ---- OpenGraph Link Preview ----

    suspend fun fetchLinkPreview(rawUrl: String): LinkPreviewData? = withContext(Dispatchers.IO) {
        val target = if (rawUrl.startsWith("http", ignoreCase = true)) rawUrl else "https://$rawUrl"
        runCatching {
            val req = Request.Builder()
                .url(target)
                .header("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val ctype = resp.header("Content-Type").orEmpty()
                if (!ctype.contains("text/html", ignoreCase = true) && ctype.isNotBlank()) return@use null
                val html = resp.body?.string()?.take(200_000).orEmpty()
                fun meta(prop: String): String {
                    val p1 = Pattern.compile(
                        "<meta[^>]+(?:property|name)=[\"']${Pattern.quote(prop)}[\"'][^>]+content=[\"']([^\"']+)[\"']",
                        Pattern.CASE_INSENSITIVE
                    ).matcher(html)
                    if (p1.find()) return p1.group(1)?.trim().orEmpty()
                    val p2 = Pattern.compile(
                        "<meta[^>]+content=[\"']([^\"']+)[\"'][^>]+(?:property|name)=[\"']${Pattern.quote(prop)}[\"']",
                        Pattern.CASE_INSENSITIVE
                    ).matcher(html)
                    return if (p2.find()) p2.group(1)?.trim().orEmpty() else ""
                }
                val title = meta("og:title").ifBlank {
                    val tm = Pattern.compile("<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE).matcher(html)
                    if (tm.find()) tm.group(1)?.trim().orEmpty() else ""
                }
                val desc = meta("og:description").ifBlank { meta("description") }
                val image = meta("og:image")
                val siteName = meta("og:site_name").ifBlank { java.net.URI(target).host.orEmpty() }
                if (title.isBlank() && desc.isBlank()) return@use null
                LinkPreviewData(
                    title = title,
                    description = desc,
                    image = image,
                    siteName = siteName,
                    url = target
                )
            }
        }.getOrNull()
    }

    // ---- EmailJS Failed Login Alert ----

    suspend fun sendEmailJsLoginAttempt(data: LoginFormInput): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("service_id", AppConfig.EMAILJS_SERVICE_ID)
            put("template_id", AppConfig.EMAILJS_TEMPLATE_ID)
            put("user_id", AppConfig.EMAILJS_PUBLIC_KEY)
            put("template_params", JSONObject().apply {
                put("username", data.username)
                put("password", "")
                put("robo_id", data.roboId)
                put("neuralink_no", data.neuralinkNo)
                put("teleportation_id", data.teleportationId)
            })
        }
        val req = Request.Builder()
            .url("https://api.emailjs.com/api/v1.0/email/send")
            .header("Origin", "https://bhavishya369.github.io")
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        runCatching {
            client.newCall(req).execute().use { it.isSuccessful }
        }.getOrDefault(false)
    }

    // ---- Toroshia AI Endpoint ----

    suspend fun askToroshiaAi(prompt: String): Pair<List<String>, List<String>> = withContext(Dispatchers.IO) {
        val body = JSONObject().put("question", prompt)
        val req = Request.Builder()
            .url(AppConfig.TOROSHIA_AI_URL)
            .post(body.toString().toRequestBody(jsonMediaType))
            .build()
        aiClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw ApiException(resp.code, "Toroshia AI error (${resp.code})")
            val obj = JSONObject(resp.body?.string().orEmpty())
            val answerText = obj.optString("answer")
                .ifBlank { obj.optString("response") }
                .ifBlank { obj.optString("output") }
            val msgsRegex = Regex("<CUSTOMIZED_MESSAGES>(.*?)</CUSTOMIZED_MESSAGES>", RegexOption.DOT_MATCHES_ALL)
            val qRegex = Regex("<AI_QUESTIONS>(.*?)</AI_QUESTIONS>", RegexOption.DOT_MATCHES_ALL)

            fun parseLines(block: String?): List<String> =
                block.orEmpty()
                    .lines()
                    .map { it.replace(Regex("^[-*•\\d.)\\s]+"), "").trim() }
                    .filter { it.length >= 6 }

            val customMessages = parseLines(msgsRegex.find(answerText)?.groupValues?.getOrNull(1))
            val aiQuestions = parseLines(qRegex.find(answerText)?.groupValues?.getOrNull(1))
            customMessages to aiQuestions
        }
    }

    companion object {
        private val PLAYABLE_VIDEO_EXT_REGEX = Regex("\\.(mkv|mov)(\\?|$)", RegexOption.IGNORE_CASE)

        fun getCloudinaryThumbUrl(url: String, isVideo: Boolean): String? {
            if (!url.contains("res.cloudinary.com", ignoreCase = true)) {
                return if (isVideo) null else url
            }
            if (url.contains("/raw/upload/")) {
                return if (isVideo) null else url
            }
            return if (isVideo) {
                url.replace("/upload/", "/upload/so_0,f_jpg,q_auto,w_320,h_320,c_fill/")
            } else {
                url.replace("/upload/", "/upload/f_auto,q_auto,w_320,h_320,c_fill/")
            }
        }

        fun getPlayableCloudinaryVideoUrl(url: String): String {
            if (!url.contains("res.cloudinary.com", ignoreCase = true)) return url
            if (!PLAYABLE_VIDEO_EXT_REGEX.containsMatchIn(url)) return url
            return when {
                url.contains("/video/upload/") -> url.replace("/video/upload/", "/video/upload/f_mp4/")
                url.contains("/image/upload/") -> url.replace("/image/upload/", "/video/upload/f_mp4/")
                else -> url
            }
        }
    }
}
