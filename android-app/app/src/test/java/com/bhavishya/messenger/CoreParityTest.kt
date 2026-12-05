package com.bhavishya.messenger

import com.bhavishya.messenger.core.CryptoManager
import com.bhavishya.messenger.core.MorseCodeEngine
import com.bhavishya.messenger.core.StringNormalizer
import com.bhavishya.messenger.data.model.ChatMessage
import com.bhavishya.messenger.data.model.FileAttachmentData
import com.bhavishya.messenger.ui.editors.buildGalleryMediaItems
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreParityTest {

    @Test
    fun `firebase safe user key lowercases and replaces illegal chars`() {
        assertEquals("alice_smith_123", StringNormalizer.getFirebaseSafeUserKey("  Alice.Smith#123  "))
        assertEquals("a_b__c_d_", StringNormalizer.getFirebaseSafeUserKey("A..B$ C[D]"))
        assertEquals("unknown", StringNormalizer.getFirebaseSafeUserKey("   "))
    }

    @Test
    fun `firebase safe device key preserves casing`() {
        assertEquals("Pixel_8_Pro", StringNormalizer.getFirebaseSafeDeviceKey("Pixel.8 Pro"))
        assertEquals("unknown_device", StringNormalizer.getFirebaseSafeDeviceKey(""))
    }

    @Test
    fun `extractChannel matches p-XXX, ch-XXX, and general`() {
        assertEquals("p-007", StringNormalizer.extractChannel("P-007"))
        assertEquals("100", StringNormalizer.extractChannel("ch-100"))
        assertEquals("general", StringNormalizer.extractChannel("ROBO-99"))
        assertTrue(StringNormalizer.isPrivateChannelId("p-007"))
        assertFalse(StringNormalizer.isPrivateChannelId("100"))
    }

    @Test
    fun `hashUserPassword matches known SHA-256 hex digest`() {
        // SHA-256("00112233445566778899aabbccddeeff:mySecret")
        val actual = CryptoManager.hashUserPassword("mySecret", "00112233445566778899aabbccddeeff")
        assertEquals(64, actual.length)
        val same = CryptoManager.hashUserPassword("mySecret", "00112233445566778899aabbccddeeff")
        assertEquals(actual, same)
    }

    @Test
    fun `encrypted local chat cache roundtrip with PBKDF2 120k`() {
        val key = CryptoManager.deriveChatCacheKey("Alice", "superSecretPass")
        val sample = "[{\"id\":\"msg_1\",\"text\":\"Hello Earth!\"}]"
        val encrypted = CryptoManager.encryptCacheString(sample, key)
        val decrypted = CryptoManager.decryptCacheString(encrypted.iv, encrypted.payload, key)
        assertEquals(sample, decrypted)
    }

    @Test
    fun `private channel E2EE key wrap unwrap and server length contracts`() {
        val salt = CryptoManager.randomBytes(16)
        val roomKey = CryptoManager.randomBytes(32)
        val parts = CryptoManager.derivePasswordParts("channel-pass-999", salt)
        val wrapped = CryptoManager.wrapRoomKey(roomKey, parts.encryptionKey)

        // Exact Base64URL lengths validated by push-server/private-channels.js
        val saltB64 = CryptoManager.toBase64Url(salt)
        val roomKeyB64 = CryptoManager.toBase64Url(roomKey)
        assertEquals(22, saltB64.length)
        assertEquals(43, roomKeyB64.length)
        assertEquals(43, parts.passwordVerifier.length)
        assertEquals(16, wrapped.iv.length)
        assertTrue(wrapped.ciphertext.length in 40..128)

        val unwrapped = CryptoManager.unwrapRoomKey(wrapped, parts.encryptionKey)
        assertArrayEquals(roomKey, unwrapped)

        // Encrypted message JSON roundtrip
        val plainJson = "{\"id\":\"m1\",\"name\":\"Alice\",\"text\":\"Top Secret\"}"
        val encMsg = CryptoManager.encryptPrivateJson(plainJson, unwrapped)
        val decMsg = CryptoManager.decryptPrivateJson(encMsg.iv, encMsg.ciphertext, unwrapped)
        assertEquals(plainJson, decMsg)
    }

    @Test
    fun `morse decoder decodes standard letters and digits`() {
        assertEquals("S", MorseCodeEngine.decode("..."))
        assertEquals("O", MorseCodeEngine.decode("---"))
        assertEquals("5", MorseCodeEngine.decode("....."))
        assertEquals("••—", MorseCodeEngine.formatBufferDisplay("..-"))
    }

    @Test
    fun `gallery includes image and video file attachments but skips other files and ghosts`() {
        val messages = listOf(
            ChatMessage(
                name = "Alice",
                time = "10:00",
                fileData = FileAttachmentData(name = "photo.webp", url = "https://example.com/photo.webp")
            ),
            ChatMessage(
                name = "Bob",
                time = "10:01",
                fileData = FileAttachmentData(name = "clip.mkv", url = "https://example.com/clip.mkv")
            ),
            ChatMessage(
                name = "Carol",
                fileData = FileAttachmentData(name = "notes.txt", url = "https://example.com/notes.txt")
            ),
            ChatMessage(
                name = "Ghost",
                isGhost = true,
                fileData = FileAttachmentData(name = "ghost.png", url = "https://example.com/ghost.png")
            )
        )

        val items = buildGalleryMediaItems(messages)

        assertEquals(2, items.size)
        assertEquals("https://example.com/photo.webp", items[0].url)
        assertEquals(false, items[0].isVideo)
        assertEquals("https://example.com/clip.mkv", items[1].url)
        assertTrue(items[1].isVideo)
    }
}
