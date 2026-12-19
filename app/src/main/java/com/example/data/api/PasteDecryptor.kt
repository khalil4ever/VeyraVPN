package com.example.data.api

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object PasteDecryptor {
    private const val AES_ALGORITHM = "AES"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BYTES = 16
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val AES_256_KEY_LENGTH_BYTES = 32

    fun decryptAes256GcmToUtf8(encryptedBase64Payload: String, keyBase64: String): String {
        val cleanKey = keyBase64.trim().trim('"', '\'')
        if (cleanKey.isEmpty() || cleanKey.startsWith("YOUR_", ignoreCase = true)) {
            throw IllegalStateException("PASTE_DECRYPTION_KEY is not configured in AI Studio Secrets.")
        }

        val keyBytes = decodeBase64(cleanKey)
        require(keyBytes.size == AES_256_KEY_LENGTH_BYTES) {
            "AES-256-GCM key must decode to 32 bytes (was ${keyBytes.size})."
        }

        val unwrappedPayload = unwrapPayload(encryptedBase64Payload)
        if (unwrappedPayload.isEmpty()) {
            throw IOException("Encrypted paste payload is empty.")
        }

        if (
            unwrappedPayload.startsWith("<") ||
            unwrappedPayload.contains("<html", ignoreCase = true) ||
            unwrappedPayload.contains("<!doctype", ignoreCase = true)
        ) {
            throw IOException("Captive portal HTML response received instead of encrypted payload.")
        }

        if (unwrappedPayload.startsWith("{") && unwrappedPayload.endsWith("}")) {
            return unwrappedPayload
        }

        val rawBytes = decodeBase64(unwrappedPayload)
        require(rawBytes.size > GCM_IV_LENGTH_BYTES + GCM_TAG_LENGTH_BYTES) {
            "Encrypted paste payload is too short."
        }

        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        val keySpec = SecretKeySpec(keyBytes, AES_ALGORITHM)
        val gcmSpec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, rawBytes, 0, GCM_IV_LENGTH_BYTES)
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec)

        val plainBytes = cipher.doFinal(
            rawBytes,
            GCM_IV_LENGTH_BYTES,
            rawBytes.size - GCM_IV_LENGTH_BYTES
        )
        return String(plainBytes, StandardCharsets.UTF_8)
    }

    private fun unwrapPayload(raw: String): String {
        var trimmed = raw.trim().removePrefix("\ufeff")
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            trimmed = trimmed.substring(1, trimmed.length - 1).trim()
        }

        if (
            !trimmed.startsWith("{") ||
            !trimmed.endsWith("}") ||
            trimmed.contains("\"_streamVault") ||
            trimmed.contains("\"servers\"") ||
            trimmed.contains("\"versionCode\"")
        ) {
            return trimmed
        }

        val wrapperRegex = Regex("\"(?:content|data|payload|encrypted|cipher|ciphertext)\"\\s*:\\s*\"([^\"]+)\"")
        val match = wrapperRegex.find(trimmed)
        return match?.groupValues?.get(1)?.trim() ?: trimmed
    }

    internal fun decodeBase64(input: String): ByteArray {
        val out = ByteArrayOutputStream((input.length * 3) / 4 + 3)
        var acc = 0
        var count = 0
        var seenPadding = false

        for (i in 0 until input.length) {
            val ch = input[i]
            when (ch) {
                '\t', '\n', '\r', ' ' -> continue
                '=' -> seenPadding = true
                else -> {
                    if (seenPadding) {
                        throw IllegalArgumentException("Unexpected data after Base64 padding.")
                    }
                    val v = when {
                        ch in 'A'..'Z' -> ch - 'A'
                        ch in 'a'..'z' -> (ch - 'a') + 26
                        ch in '0'..'9' -> (ch - '0') + 52
                        ch == '+' || ch == '-' -> 62
                        ch == '/' || ch == '_' -> 63
                        else -> throw IllegalArgumentException("Invalid Base64 character.")
                    }
                    acc = (acc shl 6) or v
                    count++
                    if (count == 4) {
                        out.write((acc ushr 16) and 0xFF)
                        out.write((acc ushr 8) and 0xFF)
                        out.write(acc and 0xFF)
                        acc = 0
                        count = 0
                    }
                }
            }
        }

        when (count) {
            1 -> throw IllegalArgumentException("Truncated Base64 input.")
            2 -> out.write((acc ushr 4) and 0xFF)
            3 -> {
                out.write((acc ushr 10) and 0xFF)
                out.write((acc ushr 2) and 0xFF)
            }
        }

        return out.toByteArray()
    }
}
