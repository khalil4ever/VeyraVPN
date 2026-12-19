package com.khalil4ever.veyravpn.license

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredLicenseSession(
    @Json(name = "installationId") val installationId: String,
    @Json(name = "token") val token: String? = null,
    @Json(name = "licenseId") val licenseId: String? = null,
    @Json(name = "keyHint") val keyHint: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "activatedAt") val activatedAt: String? = null,
    @Json(name = "expiresAt") val expiresAt: String? = null,
    @Json(name = "lastAuthAt") val lastAuthAt: String? = null,
    @Json(name = "customerRef") val customerRef: String? = null,
    @Json(name = "lastVerifiedEpochMs") val lastVerifiedEpochMs: Long = 0L
) {
    val isActivatedLocally: Boolean
        get() = !token.isNullOrBlank() && !licenseId.isNullOrBlank() && status == "active"
}

/**
 * Hardware-backed Android Keystore vault storing the cryptographically random installation ID
 * and device-bound license session token using AES-256-GCM authenticated encryption.
 *
 * Any local tampering with the stored ciphertext fails GCM authentication and clears the session,
 * forcing online re-verification against the licensing backend.
 */
class KeystoreLicenseVault(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val sessionAdapter = moshi.adapter(StoredLicenseSession::class.java)

    @Synchronized
    fun getOrCreateInstallationId(): String {
        val existing = loadSession()?.installationId
        if (!existing.isNullOrBlank() && existing.length >= 32) {
            return existing
        }
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        val generated = bytes.joinToString("") { "%02x".format(it) }
        saveSession(StoredLicenseSession(installationId = generated))
        return generated
    }

    @Synchronized
    fun loadSession(): StoredLicenseSession? {
        val raw = prefs.getString(KEY_ENCRYPTED_SESSION, null) ?: return null
        return runCatching {
            val plaintext = decrypt(raw)
            sessionAdapter.fromJson(plaintext)
        }.getOrElse {
            // Tampered or key-invalidated blob: wipe immediately
            prefs.edit().remove(KEY_ENCRYPTED_SESSION).apply()
            null
        }
    }

    @Synchronized
    fun saveSession(session: StoredLicenseSession) {
        val json = sessionAdapter.toJson(session)
        val encrypted = encrypt(json)
        prefs.edit().putString(KEY_ENCRYPTED_SESSION, encrypted).apply()
    }

    @Synchronized
    fun clearActivationKeepingInstallId() {
        val installId = getOrCreateInstallationId()
        saveSession(StoredLicenseSession(installationId = installId))
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encrypt(plaintext: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(iv.size + ct.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ct, 0, combined, iv.size, ct.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decrypt(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        require(combined.size > GCM_IV_LEN + 16) { "Corrupted encrypted license vault." }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(128, combined, 0, GCM_IV_LEN)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        val pt = cipher.doFinal(combined, GCM_IV_LEN, combined.size - GCM_IV_LEN)
        return String(pt, StandardCharsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "veyra_vpn_license_vault_v1"
        private const val PREFS_NAME = "veyra_secure_license_vault"
        private const val KEY_ENCRYPTED_SESSION = "sealed_session_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_IV_LEN = 12
    }
}
