package com.jarvis.assistant.memory

import android.util.Base64
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Client-side AES-GCM payload encryption. The current key is derived from the
 * pairing code, which is also presented to the Worker for device authentication;
 * therefore this is not end-to-end encryption against the Worker operator.
 */
internal object MemoryPayloadCrypto {
    private const val PREFIX = "jv1:"
    private const val ITERATIONS = 210_000
    private val salt = "JARVIS|shared-memory|E2EE|v1".toByteArray(Charsets.UTF_8)

    fun deriveKey(pairingCode: String): String {
        require(pairingCode.length >= 32) { "Pairing code must contain at least 32 characters" }
        val spec = PBEKeySpec(pairingCode.toCharArray(), salt, ITERATIONS, 256)
        val raw = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        spec.clearPassword()
        return Base64.encodeToString(raw, Base64.NO_WRAP)
    }

    fun encrypt(plainText: String, encodedKey: String): String {
        if (plainText.isEmpty()) return plainText
        val key = SecretKeySpec(Base64.decode(encodedKey, Base64.NO_WRAP), "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val packed = cipher.iv + cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        return PREFIX + Base64.encodeToString(packed, Base64.NO_WRAP)
    }

    fun decrypt(value: String, encodedKey: String): String {
        if (!value.startsWith(PREFIX)) return value // legacy cloud rows from before E2EE
        val packed = Base64.decode(value.removePrefix(PREFIX), Base64.NO_WRAP)
        require(packed.size > 12) { "Invalid encrypted memory payload" }
        val key = SecretKeySpec(Base64.decode(encodedKey, Base64.NO_WRAP), "AES")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, packed.copyOfRange(0, 12)))
        return String(cipher.doFinal(packed.copyOfRange(12, packed.size)), Charsets.UTF_8)
    }
}
