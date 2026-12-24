package com.khalil4ever.veyravpn.license

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.squareup.moshi.Json
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class LicenseInfoDto(
    @Json(name = "license_id") val licenseId: String = "",
    @Json(name = "key_hint") val keyHint: String = "",
    @Json(name = "status") val status: String = "",
    @Json(name = "activated_at") val activatedAt: String? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "last_auth_at") val lastAuthAt: String? = null,
    @Json(name = "customer_ref") val customerRef: String? = null,
    @Json(name = "device_bound") val deviceBound: Boolean = false
)

data class ActivateResponseDto(
    @Json(name = "activated") val activated: Boolean = false,
    @Json(name = "token") val token: String? = null,
    @Json(name = "license") val license: LicenseInfoDto? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

data class VerifyResponseDto(
    @Json(name = "valid") val valid: Boolean = false,
    @Json(name = "token") val token: String? = null,
    @Json(name = "license") val license: LicenseInfoDto? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

data class LicenseActivationRequest(
    @Json(name = "license_key") val licenseKey: String,
    @Json(name = "installation_id") val installationId: String,
    @Json(name = "device_label") val deviceLabel: String,
    @Json(name = "app_version") val appVersion: String
)

data class LicenseVerifyRequest(
    @Json(name = "installation_id") val installationId: String
)

sealed interface LicenseOutcome {
    data class Active(
        val session: StoredLicenseSession,
        val verifiedOnline: Boolean
    ) : LicenseOutcome

    data class Rejected(
        val code: String,
        val message: String,
        val shouldClearLocalSession: Boolean
    ) : LicenseOutcome

    data class NetworkError(
        val message: String,
        val fallbackSession: StoredLicenseSession? = null
    ) : LicenseOutcome
}

class LicenseRepository(
    private val vault: KeystoreLicenseVault,
    private val baseUrl: String = BuildConfig.LICENSE_API_BASE_URL,
    private val httpClient: OkHttpClient = createDefaultClient()
) {
    constructor(context: Context) : this(KeystoreLicenseVault(context))

    private val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    private val activateReqAdapter = moshi.adapter(LicenseActivationRequest::class.java)
    private val activateResAdapter = moshi.adapter(ActivateResponseDto::class.java)
    private val verifyReqAdapter = moshi.adapter(LicenseVerifyRequest::class.java)
    private val verifyResAdapter = moshi.adapter(VerifyResponseDto::class.java)

    fun getLocalSession(): StoredLicenseSession? = runCatching { vault.loadSession() }.getOrNull()

    fun getInstallationId(): String = runCatching { vault.getOrCreateInstallationId() }.getOrDefault("")

    suspend fun activateLicense(rawKey: String): LicenseOutcome = withContext(Dispatchers.IO) {
      try {
        val cleanedKey = rawKey.take(512).trim().uppercase().replace(Regex("\\s+"), "")
        if (cleanedKey.length < 10) {
            return@withContext LicenseOutcome.Rejected(
                code = "INVALID_FORMAT",
                message = "Enter a complete Godki 5.0 VPN license key.",
                shouldClearLocalSession = false
            )
        }

        val installationId = vault.getOrCreateInstallationId()
        val deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})".take(80)
        val payload = activateReqAdapter.toJson(
            LicenseActivationRequest(
                licenseKey = cleanedKey,
                installationId = installationId,
                deviceLabel = deviceLabel,
                appVersion = BuildConfig.VERSION_NAME
            )
        )

        val endpoint = baseUrl.trimEnd('/') + "/v1/license/activate"
        require(endpoint.startsWith("https://")) { "Licensing endpoint must use HTTPS." }

        val request = Request.Builder()
            .url(endpoint)
            .header("User-Agent", "VeyraVPN/${BuildConfig.VERSION_NAME}")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val dto = runCatching { activateResAdapter.fromJson(rawBody) }.getOrNull()

                if (response.isSuccessful && dto?.activated == true && !dto.token.isNullOrBlank() && dto.license != null) {
                    val session = StoredLicenseSession(
                        installationId = installationId,
                        token = dto.token,
                        licenseId = dto.license.licenseId,
                        keyHint = dto.license.keyHint,
                        status = dto.license.status,
                        activatedAt = dto.license.activatedAt,
                        expiresAt = dto.license.expiresAt,
                        lastAuthAt = dto.license.lastAuthAt,
                        customerRef = dto.license.customerRef,
                        lastVerifiedEpochMs = System.currentTimeMillis()
                    )
                    runCatching { vault.saveSession(session) }
                    LicenseOutcome.Active(session = session, verifiedOnline = true)
                } else {
                    val code = dto?.error ?: "HTTP_${response.code}"
                    val msg = dto?.message ?: mapHttpErrorMessage(response.code)
                    LicenseOutcome.Rejected(
                        code = code,
                        message = msg,
                        shouldClearLocalSession = false
                    )
                }
            }
        } catch (e: IOException) {
            LicenseOutcome.NetworkError(
                message = "Unable to reach the Godki 5.0 licensing server. Check your internet connection and try again."
            )
        } catch (e: Exception) {
            LicenseOutcome.NetworkError(
                message = "Activation failed: ${e.message ?: "Unexpected error"}"
            )
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        // Vault/Keystore, payload, endpoint (require) or request construction failures
        // must surface as an error message, never crash the app on paste/activate.
        LicenseOutcome.NetworkError(
            message = "Activation failed: ${e.message ?: "Unexpected error"}. Please try again."
        )
      }
    }

    suspend fun verifyExistingLicense(): LicenseOutcome = withContext(Dispatchers.IO) {
      try {
        val current = runCatching { vault.loadSession() }.getOrNull()
        if (current == null || !current.isActivatedLocally || current.token.isNullOrBlank()) {
            return@withContext LicenseOutcome.Rejected(
                code = "NOT_ACTIVATED",
                message = "Activate your Godki 5.0 VPN license key to continue.",
                shouldClearLocalSession = false
            )
        }

        val endpoint = baseUrl.trimEnd('/') + "/v1/license/verify"
        require(endpoint.startsWith("https://")) { "Licensing endpoint must use HTTPS." }

        val payload = verifyReqAdapter.toJson(LicenseVerifyRequest(installationId = current.installationId))
        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer ${current.token}")
            .header("User-Agent", "VeyraVPN/${BuildConfig.VERSION_NAME}")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        try {
            httpClient.newCall(request).execute().use { response ->
                val rawBody = response.body?.string().orEmpty()
                val dto = runCatching { verifyResAdapter.fromJson(rawBody) }.getOrNull()

                if (response.isSuccessful && dto?.valid == true && dto.license != null) {
                    val updated = current.copy(
                        token = dto.token ?: current.token,
                        licenseId = dto.license.licenseId,
                        keyHint = dto.license.keyHint,
                        status = dto.license.status,
                        activatedAt = dto.license.activatedAt,
                        expiresAt = dto.license.expiresAt,
                        lastAuthAt = dto.license.lastAuthAt,
                        customerRef = dto.license.customerRef,
                        lastVerifiedEpochMs = System.currentTimeMillis()
                    )
                    runCatching { vault.saveSession(updated) }
                    LicenseOutcome.Active(session = updated, verifiedOnline = true)
                } else if (response.code in listOf(401, 403, 404)) {
                    runCatching { vault.clearActivationKeepingInstallId() }
                    LicenseOutcome.Rejected(
                        code = dto?.error ?: "INVALID_SESSION",
                        message = dto?.message ?: "Your license is no longer active on this device.",
                        shouldClearLocalSession = true
                    )
                } else {
                    offlineFallbackOrError(current, dto?.message ?: mapHttpErrorMessage(response.code))
                }
            }
        } catch (_: IOException) {
            offlineFallbackOrError(
                current,
                "Offline mode: unable to contact licensing server right now."
            )
        } catch (e: Exception) {
            offlineFallbackOrError(current, e.message ?: "Unable to verify license.")
        }
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        LicenseOutcome.NetworkError(
            message = "Unable to verify license: ${e.message ?: "Unexpected error"}. Please try again."
        )
      }
    }

    fun deactivateLocalSession() {
        runCatching { vault.clearActivationKeepingInstallId() }
    }

    private fun offlineFallbackOrError(
        current: StoredLicenseSession,
        reason: String
    ): LicenseOutcome {
        val elapsedSinceVerify = System.currentTimeMillis() - current.lastVerifiedEpochMs
        val withinOfflineGrace = current.lastVerifiedEpochMs > 0L &&
            elapsedSinceVerify in 0L..OFFLINE_GRACE_MS &&
            !isLocallyExpired(current.expiresAt)

        return if (withinOfflineGrace) {
            LicenseOutcome.NetworkError(message = reason, fallbackSession = current)
        } else {
            LicenseOutcome.NetworkError(
                message = "Online license verification is required. Connect to the internet and retry.",
                fallbackSession = null
            )
        }
    }

    private fun isLocallyExpired(expiresAtIso: String?): Boolean {
        if (expiresAtIso.isNullOrBlank()) return false
        return runCatching {
            val sdf = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply {
                timeZone = java.util.TimeZone.getTimeZone("UTC")
            }
            val parsed = sdf.parse(expiresAtIso.take(19)) ?: return false
            System.currentTimeMillis() >= parsed.time
        }.getOrDefault(false)
    }

    private fun mapHttpErrorMessage(code: Int): String = when (code) {
        400 -> "Invalid license request format."
        401 -> "License session expired. Please activate again."
        403 -> "This license key is expired or revoked."
        404 -> "License key not found. Verify your key and try again."
        409 -> "This license key is already activated on another device."
        429 -> "Too many attempts. Wait a few minutes and try again."
        in 500..599 -> "Licensing server is temporarily unavailable. Try again shortly."
        else -> "License check failed (HTTP $code)."
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val OFFLINE_GRACE_MS = 72L * 60L * 60L * 1000L // 72h offline grace for previously verified Keystore token

        fun createDefaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(12L, TimeUnit.SECONDS)
            .readTimeout(15L, TimeUnit.SECONDS)
            .writeTimeout(12L, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
