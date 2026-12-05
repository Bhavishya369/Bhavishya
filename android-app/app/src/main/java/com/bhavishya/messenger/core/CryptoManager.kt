package com.bhavishya.messenger.core

import com.bhavishya.messenger.data.model.WrappedKey
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

data class PasswordDerivedParts(
    val encryptionKey: SecretKey,
    val passwordVerifier: String
)

data class EncryptedCachePayload(
    val iv: String,
    val payload: String
)

object CryptoManager {

    private const val GCM_TAG_BITS = 128
    private const val IV_LEN_BYTES = 12
    private const val CACHE_PBKDF2_ITERATIONS = 120_000
    private const val ROOM_PBKDF2_ITERATIONS = 310_000
    private val secureRandom = SecureRandom()

    fun randomBytes(length: Int): ByteArray {
        return ByteArray(length).also { secureRandom.nextBytes(it) }
    }

    fun bytesToHex(bytes: ByteArray): String {
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun generateSaltHex(): String = bytesToHex(randomBytes(16))

    fun hashUserPassword(password: String, saltHex: String): String {
        val input = "$saltHex:$password".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(input)
        return bytesToHex(digest)
    }

    fun sha256Hex(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
        return bytesToHex(digest)
    }

    fun exportChatCacheKey(key: SecretKey): String = toBase64Standard(key.encoded)

    fun importChatCacheKey(encoded: String): SecretKey? {
        return runCatching {
            val bytes = fromBase64Standard(encoded)
            if (bytes.size != 32) null else SecretKeySpec(bytes, "AES")
        }.getOrNull()
    }

    // ---- Base64 / Base64URL helpers ----

    fun toBase64Url(bytes: ByteArray): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    fun fromBase64Url(value: String): ByteArray {
        val clean = value.replace('+', '-').replace('/', '_').trimEnd('=')
        return Base64.getUrlDecoder().decode(clean)
    }

    fun toBase64Standard(bytes: ByteArray): String {
        return Base64.getEncoder().encodeToString(bytes)
    }

    fun fromBase64Standard(value: String): ByteArray {
        return Base64.getDecoder().decode(value)
    }

    // ---- Encrypted Local Chat & Toroshia Cache (PBKDF2 120,000 + AES-256-GCM) ----

    fun deriveChatCacheKey(username: String, password: String): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val salt = "bhavishya-chat-cache:$username".toByteArray(Charsets.UTF_8)
        val spec = PBEKeySpec(password.toCharArray(), salt, CACHE_PBKDF2_ITERATIONS, 256)
        val derived = factory.generateSecret(spec).encoded
        return SecretKeySpec(derived, "AES")
    }

    fun encryptCacheString(plaintext: String, key: SecretKey): EncryptedCachePayload {
        val iv = randomBytes(IV_LEN_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return EncryptedCachePayload(
            iv = toBase64Standard(iv),
            payload = toBase64Standard(ciphertext)
        )
    }

    fun decryptCacheString(ivB64: String, payloadB64: String, key: SecretKey): String {
        val iv = fromBase64Standard(ivB64)
        val ciphertext = fromBase64Standard(payloadB64)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ciphertext), Charsets.UTF_8)
    }

    // ---- Private Channels E2EE (PBKDF2 310,000 -> 512 bits split 32+32 + AES-256-GCM) ----

    fun derivePasswordParts(password: String, saltBytes: ByteArray): PasswordDerivedParts {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password.toCharArray(), saltBytes, ROOM_PBKDF2_ITERATIONS, 512)
        val bits = factory.generateSecret(spec).encoded // 64 bytes
        val encryptionKeyBytes = bits.copyOfRange(0, 32)
        val verifierBytes = bits.copyOfRange(32, 64)
        return PasswordDerivedParts(
            encryptionKey = SecretKeySpec(encryptionKeyBytes, "AES"),
            passwordVerifier = toBase64Url(verifierBytes)
        )
    }

    fun wrapRoomKey(rawRoomKey32: ByteArray, encryptionKey: SecretKey): WrappedKey {
        require(rawRoomKey32.size == 32) { "Room key must be 32 bytes" }
        val iv = randomBytes(IV_LEN_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, encryptionKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(rawRoomKey32)
        return WrappedKey(
            iv = toBase64Url(iv),
            ciphertext = toBase64Url(ciphertext)
        )
    }

    fun unwrapRoomKey(wrapped: WrappedKey, encryptionKey: SecretKey): ByteArray {
        val iv = fromBase64Url(wrapped.iv)
        val ciphertext = fromBase64Url(wrapped.ciphertext)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, encryptionKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val raw = cipher.doFinal(ciphertext)
        require(raw.size == 32) { "Unwrapped room key length must be 32 bytes" }
        return raw
    }

    fun encryptPrivateBytes(plainBytes: ByteArray, roomKey32: ByteArray): Pair<String, ByteArray> {
        require(roomKey32.size == 32) { "Private room key missing or invalid" }
        val iv = randomBytes(IV_LEN_BYTES)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(roomKey32, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        val ciphertext = cipher.doFinal(plainBytes)
        return toBase64Url(iv) to ciphertext
    }

    fun decryptPrivateBytes(ivB64Url: String, cipherBytes: ByteArray, roomKey32: ByteArray): ByteArray {
        require(roomKey32.size == 32) { "Private room key missing or invalid" }
        val iv = fromBase64Url(ivB64Url)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(roomKey32, "AES"),
            GCMParameterSpec(GCM_TAG_BITS, iv)
        )
        return cipher.doFinal(cipherBytes)
    }

    fun encryptPrivateJson(json: String, roomKey32: ByteArray): WrappedKey {
        val (ivB64Url, cipherBytes) = encryptPrivateBytes(json.toByteArray(Charsets.UTF_8), roomKey32)
        return WrappedKey(iv = ivB64Url, ciphertext = toBase64Url(cipherBytes))
    }

    fun decryptPrivateJson(ivB64Url: String, ciphertextB64Url: String, roomKey32: ByteArray): String {
        val plainBytes = decryptPrivateBytes(ivB64Url, fromBase64Url(ciphertextB64Url), roomKey32)
        return String(plainBytes, Charsets.UTF_8)
    }
}
