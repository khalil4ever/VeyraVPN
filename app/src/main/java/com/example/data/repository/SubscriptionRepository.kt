package com.example.data.repository

import com.example.data.api.SubscriptionFeedResponse
import com.example.data.api.VpnFeedApiService
import com.example.data.preferences.UserPreferencesRepository
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import java.security.GeneralSecurityException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

enum class SubscriptionMatchSource {
    EMAIL,
    ACCESS_KEY,
    DEVICE_ID,
    FREE_TIER,
    NONE
}

data class ResolvedSubscription(
    val subscriptionId: String = "",
    val hasPaidSubscription: Boolean = false,
    val isAccessActive: Boolean = true,
    val isEnteredKeyInvalid: Boolean = false,
    val tier: String = "free",
    val tierLabel: String = "Free Tier",
    val statusCode: String = "free",
    val statusLabel: String = "Free Tier",
    val subscriberName: String = "",
    val email: String = "",
    val accessKey: String = "",
    val billingCycle: String = "",
    val priceZmw: Double = 0.0,
    val expiryDate: String = "",
    val autoRenew: Boolean = false,
    val isSuspended: Boolean = false,
    val isExpired: Boolean = false,
    val deviceLimit: Int = 1,
    val activeDeviceIds: List<String> = emptyList(),
    val isDeviceAuthorized: Boolean = true,
    val enforceDeviceBinding: Boolean = false,
    val enforceBandwidthCap: Boolean = false,
    val allowFreeTierFallback: Boolean = true,
    val bandwidthLimitGb: Double = 0.0,
    val serverUsedBandwidthGb: Double = 0.0,
    val usedBandwidthGb: Double = 0.0,
    val isBandwidthExceeded: Boolean = false,
    val localUsedBytes: Long = 0L,
    val effectiveUsedBytes: Long = 0L,
    val bandwidthLimitBytes: Long = 0L,
    val remainingBytes: Long = 0L,
    val allowedProtocols: List<String> = emptyList(),
    val matchedBy: SubscriptionMatchSource = SubscriptionMatchSource.FREE_TIER,
    val statusMessage: String = "Enter a valid access key to check your account and subscription.",
    val feedUpdatedAt: String = ""
) {
    val hasDataCap: Boolean
        get() = bandwidthLimitGb > 0.0 || bandwidthLimitBytes > 0L

    val usageRatio: Float
        get() {
            val limit = if (bandwidthLimitBytes > 0L) {
                bandwidthLimitBytes
            } else {
                SubscriptionRepository.gbToBytes(bandwidthLimitGb)
            }
            if (limit <= 0L) return 0f
            val used = if (effectiveUsedBytes > 0L) {
                effectiveUsedBytes
            } else {
                SubscriptionRepository.gbToBytes(usedBandwidthGb)
            }
            return (used.toDouble() / limit.toDouble()).toFloat().coerceIn(0f, 1f)
        }

    val isLowDataWarning: Boolean
        get() = hasDataCap && !isBandwidthExceeded && usageRatio >= 0.8f
}

sealed interface SubscriptionLookupResult {
    data class Success(val subscription: ResolvedSubscription) : SubscriptionLookupResult
    data class Error(
        val message: String,
        val isNetworkError: Boolean = false
    ) : SubscriptionLookupResult
}

sealed interface VpnAccessEvaluation {
    data class Granted(val subscription: ResolvedSubscription) : VpnAccessEvaluation
    data class GraceTrial(val subscription: ResolvedSubscription) : VpnAccessEvaluation
    data class Denied(
        val reason: String,
        val subscription: ResolvedSubscription? = null,
        val isNetworkError: Boolean = false
    ) : VpnAccessEvaluation
}

interface SubscriptionCacheStore {
    suspend fun loadCachedSubscriptionJson(): String?
    suspend fun saveCachedSubscriptionJson(json: String)
    suspend fun loadTrackedBandwidthUsage(): Pair<String, Long> = "" to 0L
}

class PrefsSubscriptionCacheStore(
    private val preferencesRepository: UserPreferencesRepository
) : SubscriptionCacheStore {

    override suspend fun loadCachedSubscriptionJson(): String? =
        preferencesRepository.preferencesFlow.first().cachedSubscriptionJson

    override suspend fun saveCachedSubscriptionJson(json: String) {
        preferencesRepository.saveCachedSubscriptionJson(json)
    }

    override suspend fun loadTrackedBandwidthUsage(): Pair<String, Long> {
        val prefs = preferencesRepository.preferencesFlow.first()
        return prefs.trackedUsageScopeKey to prefs.trackedUsageBytes
    }
}

class SubscriptionRepository(
    private val apiService: VpnFeedApiService,
    private val cacheStore: SubscriptionCacheStore? = null
) {
    constructor(
        apiService: VpnFeedApiService,
        preferencesRepository: UserPreferencesRepository
    ) : this(apiService, PrefsSubscriptionCacheStore(preferencesRepository))

    private val moshi: Moshi = VpnFeedApiService.createMoshi()
    private val subAdapter: JsonAdapter<SubscriptionFeedResponse> =
        moshi.adapter(SubscriptionFeedResponse::class.java)

    private suspend fun withLocalBandwidthUsage(resolved: ResolvedSubscription): ResolvedSubscription {
        val (scopeKey, trackedBytes) = runCatching {
            cacheStore?.loadTrackedBandwidthUsage()
        }.getOrNull() ?: ("" to 0L)
        return applyLocalBandwidthUsage(resolved, scopeKey, trackedBytes)
    }

    suspend fun fetchSubscriptionForUser(
        email: String?,
        androidDeviceId: String,
        accessKeyInput: String? = null,
        preferCacheWhenNoInternet: Boolean = false
    ): SubscriptionLookupResult {
        val builtIn = resolveBuiltInKey(accessKeyInput, androidDeviceId, currentIsoDate())
        if (builtIn != null) {
            return SubscriptionLookupResult.Success(builtIn)
        }

        return withContext(Dispatchers.IO) {
            if (preferCacheWhenNoInternet && cacheStore != null) {
                val cachedFeed = runCatching {
                    cacheStore.loadCachedSubscriptionJson()?.let { subAdapter.fromJson(it) }
                }.getOrNull()

                if (cachedFeed != null) {
                    val resolved = withLocalBandwidthUsage(
                        resolveForUser(cachedFeed, email, androidDeviceId, accessKeyInput)
                    )
                    if (!resolved.isEnteredKeyInvalid) {
                        return@withContext SubscriptionLookupResult.Success(resolved)
                    }
                }
            }

            try {
                val feed = apiService.getSubscriptions()
                runCatching {
                    val json = subAdapter.toJson(feed)
                    if (cacheStore != null && json != null) {
                        cacheStore.saveCachedSubscriptionJson(json)
                    }
                }
                val resolved = withLocalBandwidthUsage(
                    resolveForUser(feed, email, androidDeviceId, accessKeyInput)
                )
                SubscriptionLookupResult.Success(resolved)
            } catch (e: Exception) {
                val isMissingSecret = e is IllegalStateException &&
                    e.message?.contains("PASTE_DECRYPTION_KEY") == true
                val isCryptoError = isMissingSecret ||
                    e is GeneralSecurityException ||
                    e is IllegalArgumentException

                if (!isCryptoError && cacheStore != null) {
                    val cachedFeed = runCatching {
                        cacheStore.loadCachedSubscriptionJson()?.let { subAdapter.fromJson(it) }
                    }.getOrNull()
                    if (cachedFeed != null) {
                        val resolved = withLocalBandwidthUsage(
                            resolveForUser(cachedFeed, email, androidDeviceId, accessKeyInput)
                        )
                        return@withContext SubscriptionLookupResult.Success(resolved)
                    }
                }

                val message = when {
                    isMissingSecret -> "PASTE_DECRYPTION_KEY is not configured in the AI Studio Secrets panel."
                    isCryptoError -> "Unable to decrypt subscription service payload."
                    else -> "Unable to reach verification server without active data. Connect to Wi-Fi once to sync your access key."
                }
                SubscriptionLookupResult.Error(message, isNetworkError = !isCryptoError)
            }
        }
    }

    suspend fun cacheAndResolveSubscription(
        feed: SubscriptionFeedResponse,
        email: String?,
        androidDeviceId: String,
        accessKeyInput: String? = null
    ): VpnAccessEvaluation = withContext(Dispatchers.IO) {
        runCatching {
            val json = subAdapter.toJson(feed)
            if (cacheStore != null && json != null) {
                cacheStore.saveCachedSubscriptionJson(json)
            }
        }
        val resolved = withLocalBandwidthUsage(
            resolveForUser(feed, email, androidDeviceId, accessKeyInput)
        )
        evaluateResolvedSubscription(resolved, !accessKeyInput.isNullOrBlank())
    }

    suspend fun evaluateVpnAccess(
        email: String?,
        androidDeviceId: String,
        accessKeyInput: String? = null,
        preferCacheWhenNoInternet: Boolean = false
    ): VpnAccessEvaluation {
        val hasEnteredKey = !accessKeyInput.isNullOrBlank()
        return when (val lookup = fetchSubscriptionForUser(email, androidDeviceId, accessKeyInput, preferCacheWhenNoInternet)) {
            is SubscriptionLookupResult.Success -> {
                evaluateResolvedSubscription(lookup.subscription, hasEnteredKey)
            }
            is SubscriptionLookupResult.Error -> {
                if (hasEnteredKey) {
                    VpnAccessEvaluation.Denied(
                        reason = lookup.message,
                        isNetworkError = lookup.isNetworkError
                    )
                } else {
                    VpnAccessEvaluation.GraceTrial(
                        ResolvedSubscription(
                            hasPaidSubscription = false,
                            isAccessActive = false,
                            statusCode = "unverified",
                            statusLabel = "6-Hour Trial",
                            statusMessage = "Enter a valid access key within 6 hours to keep VPN connected."
                        )
                    )
                }
            }
        }
    }

    companion object {
        const val TRIAL_DURATION_SECONDS: Int = 5_184_000
        const val TRIAL_DURATION_MS: Long = 5_184_000_000L
        const val BYTES_PER_GB: Long = 1_073_741_824L

        fun resolveBuiltInKey(
            accessKeyInput: String?,
            androidDeviceId: String?,
            todayIsoDate: String? = currentIsoDate()
        ): ResolvedSubscription? {
            // Veyra VPN enforces backend one-device licensing via LicenseRepository; no hardcoded client-side keys.
            return null
        }

        fun currentIsoDate(): String {
            val formatter = SimpleDateFormat("yyyy-MM-dd", Locale.US)
            formatter.timeZone = TimeZone.getTimeZone("UTC")
            return formatter.format(Date())
        }

        fun gbToBytes(gb: Double): Long {
            if (gb <= 0.0) return 0L
            return (gb * BYTES_PER_GB.toDouble()).toLong().coerceAtLeast(0L)
        }

        fun formatQuotaGb(gb: Double): String {
            if (gb <= 0.0) return "Unlimited"
            val rounded = gb.toLong().toDouble()
            if (abs(gb - rounded) < 0.01) {
                return "${gb.toLong()} GB"
            }
            return String.format(Locale.US, "%.2f GB", gb)
                .replace(Regex("0+$"), "")
                .replace(Regex("\\.$"), "")
        }

        fun formatBytesReadable(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1_048_576L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                safe < BYTES_PER_GB -> String.format(Locale.US, "%.1f MB", safe / 1_048_576.0)
                else -> String.format(Locale.US, "%.2f GB", safe / BYTES_PER_GB.toDouble())
            }
        }

        fun usageScopeKey(accessKey: String, expiryDate: String, bandwidthLimitGb: Double): String {
            val normalizedKey = accessKey.trim().uppercase(Locale.US)
            if (normalizedKey.isEmpty()) return ""
            val normalizedExpiry = expiryDate.trim()
            val normalizedLimit = String.format(Locale.US, "%.3f", bandwidthLimitGb.coerceAtLeast(0.0))
            return "$normalizedKey|$normalizedExpiry|$normalizedLimit"
        }

        fun applyLocalBandwidthUsage(
            resolved: ResolvedSubscription,
            trackedScopeKey: String,
            trackedBytes: Long
        ): ResolvedSubscription {
            if (!resolved.hasPaidSubscription) return resolved

            val scopeKey = usageScopeKey(
                resolved.accessKey,
                resolved.expiryDate,
                resolved.bandwidthLimitGb
            )
            val matchedLocalBytes = if (scopeKey.isBlank() || trackedScopeKey != scopeKey) {
                0L
            } else {
                trackedBytes.coerceAtLeast(0L)
            }

            val serverUsedBytes = gbToBytes(resolved.serverUsedBandwidthGb)
            val effectiveUsedBytes = serverUsedBytes + matchedLocalBytes
            val limitBytes = gbToBytes(resolved.bandwidthLimitGb)
            val hasCap = limitBytes > 0L
            val remainingBytes = if (hasCap) {
                (limitBytes - effectiveUsedBytes).coerceAtLeast(0L)
            } else {
                0L
            }
            val effectiveUsedGb = effectiveUsedBytes / BYTES_PER_GB.toDouble()
            val exceededByUsage = hasCap && effectiveUsedBytes >= limitBytes

            if (!exceededByUsage) {
                return resolved.copy(
                    usedBandwidthGb = effectiveUsedGb,
                    localUsedBytes = matchedLocalBytes,
                    effectiveUsedBytes = effectiveUsedBytes,
                    bandwidthLimitBytes = limitBytes,
                    remainingBytes = remainingBytes
                )
            }

            val blockedByHigherPriority = resolved.isSuspended ||
                resolved.isExpired ||
                !resolved.isDeviceAuthorized

            return resolved.copy(
                isAccessActive = false,
                statusCode = if (blockedByHigherPriority) resolved.statusCode else "bandwidth_limit",
                statusLabel = if (blockedByHigherPriority) resolved.statusLabel else "Data Finished",
                usedBandwidthGb = effectiveUsedGb,
                isBandwidthExceeded = true,
                localUsedBytes = matchedLocalBytes,
                effectiveUsedBytes = effectiveUsedBytes,
                bandwidthLimitBytes = limitBytes,
                remainingBytes = 0L,
                statusMessage = if (blockedByHigherPriority) {
                    resolved.statusMessage
                } else {
                    "Your ${formatQuotaGb(resolved.bandwidthLimitGb)} data bundle is finished. Please request a subscription to continue."
                }
            )
        }

        fun evaluateResolvedSubscription(
            resolved: ResolvedSubscription,
            hasEnteredAccessKey: Boolean
        ): VpnAccessEvaluation {
            if (resolved.isEnteredKeyInvalid) {
                return VpnAccessEvaluation.Denied(
                    reason = resolved.statusMessage.ifBlank { "Entered access key is not valid." },
                    subscription = resolved
                )
            }

            if (resolved.hasPaidSubscription) {
                return if (resolved.isAccessActive) {
                    VpnAccessEvaluation.Granted(resolved)
                } else {
                    VpnAccessEvaluation.Denied(
                        reason = resolved.statusMessage.ifBlank { "Subscription is not active." },
                        subscription = resolved
                    )
                }
            }

            if (hasEnteredAccessKey) {
                return VpnAccessEvaluation.Denied(
                    reason = resolved.statusMessage.ifBlank { "Entered access key is not valid." },
                    subscription = resolved
                )
            }

            if (resolved.allowFreeTierFallback) {
                return VpnAccessEvaluation.GraceTrial(resolved)
            }

            return VpnAccessEvaluation.Denied(
                reason = resolved.statusMessage.ifBlank { "A valid access key matching this Device ID is required." },
                subscription = resolved
            )
        }

        private fun buildRegisteredDeviceIds(
            deviceId: String,
            activeDeviceIds: List<String>
        ): List<String> = buildList {
            val trimmedPrimary = deviceId.trim()
            if (trimmedPrimary.isNotEmpty()) {
                add(trimmedPrimary)
            }
            for (raw in activeDeviceIds) {
                val trimmed = raw.trim()
                if (trimmed.isNotEmpty() && none { it.equals(trimmed, ignoreCase = true) }) {
                    add(trimmed)
                }
            }
        }

        fun resolveForUser(
            feed: SubscriptionFeedResponse,
            email: String?,
            androidDeviceId: String,
            accessKeyInput: String? = null,
            todayIsoDate: String = currentIsoDate()
        ): ResolvedSubscription {
            val builtIn = resolveBuiltInKey(accessKeyInput, androidDeviceId, todayIsoDate)
            if (builtIn != null) return builtIn

            val normalizedEmail = email?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedKey = accessKeyInput?.trim()?.takeIf { it.isNotEmpty() }
            val normalizedDeviceId = androidDeviceId.trim().takeIf {
                it.isNotEmpty() && !it.equals("Unavailable", ignoreCase = true)
            }

            val keyMatches = normalizedKey?.let { key ->
                feed.subscriptions.filter { it.accessKey.equals(key, ignoreCase = true) }
            }.orEmpty()

            val keyRecord = keyMatches.firstOrNull { record ->
                val registered = buildRegisteredDeviceIds(record.deviceId, record.activeDeviceIds)
                normalizedDeviceId != null && registered.any { it.equals(normalizedDeviceId, ignoreCase = true) }
            } ?: keyMatches.firstOrNull()

            val fallbackKeyEntry = normalizedKey?.let { key ->
                feed.activeKeys.entries.firstOrNull { it.key.equals(key, ignoreCase = true) }
            }

            if (normalizedKey != null && keyRecord == null && fallbackKeyEntry == null) {
                return ResolvedSubscription(
                    hasPaidSubscription = false,
                    isAccessActive = false,
                    isEnteredKeyInvalid = true,
                    tier = "invalid",
                    tierLabel = "Invalid Key",
                    statusCode = "invalid_key",
                    statusLabel = "Invalid Key",
                    email = normalizedEmail.orEmpty(),
                    accessKey = normalizedKey,
                    enforceDeviceBinding = feed.enforceDeviceBinding,
                    enforceBandwidthCap = feed.enforceBandwidthCap,
                    allowFreeTierFallback = feed.allowFreeTierFallback,
                    matchedBy = SubscriptionMatchSource.NONE,
                    statusMessage = "Access key \"$normalizedKey\" is not valid.",
                    feedUpdatedAt = feed.updatedAt
                )
            }

            val emailRecord = if (normalizedKey == null && normalizedEmail != null) {
                feed.subscriptions.firstOrNull { it.email.equals(normalizedEmail, ignoreCase = true) }
            } else {
                null
            }

            val matchedRecord = keyRecord ?: emailRecord
            val matchSource = when {
                keyRecord != null -> SubscriptionMatchSource.ACCESS_KEY
                emailRecord != null -> SubscriptionMatchSource.EMAIL
                else -> SubscriptionMatchSource.NONE
            }

            if (matchedRecord != null) {
                val registeredDeviceIds = if (matchedRecord.deviceLimit > 1 || matchedRecord.deviceId.isBlank()) {
                    buildRegisteredDeviceIds(matchedRecord.deviceId, matchedRecord.activeDeviceIds)
                } else {
                    listOf(matchedRecord.deviceId.trim())
                }

                val deviceAuthorized = normalizedDeviceId != null &&
                    registeredDeviceIds.any { it.equals(normalizedDeviceId, ignoreCase = true) }

                val expiry = matchedRecord.expiryDate.trim()
                val expiredByDate = Regex("\\d{4}-\\d{2}-\\d{2}").matches(expiry) && expiry < todayIsoDate
                val expiredByStatus = matchedRecord.status.equals("expired", ignoreCase = true)
                val isExpired = expiredByDate || expiredByStatus
                val isSuspended = matchedRecord.suspended || matchedRecord.status.equals("suspended", ignoreCase = true)

                val limitBytes = gbToBytes(matchedRecord.bandwidthLimitGb)
                val serverUsedBytes = gbToBytes(matchedRecord.usedBandwidthGb)
                val bandwidthExceeded = limitBytes > 0L && serverUsedBytes >= limitBytes
                val remainingBytes = if (limitBytes > 0L) {
                    (limitBytes - serverUsedBytes).coerceAtLeast(0L)
                } else {
                    0L
                }

                val statusSaysActive = matchedRecord.status.equals("active", ignoreCase = true) ||
                    matchedRecord.accessGranted
                val activeAccess = statusSaysActive &&
                    matchedRecord.accessGranted &&
                    !isSuspended &&
                    !isExpired &&
                    deviceAuthorized &&
                    !bandwidthExceeded

                val resolvedTier = matchedRecord.tier.trim().ifBlank { "basic" }
                val resolvedTierLabel = matchedRecord.tierLabel.trim().ifBlank {
                    resolvedTier.replaceFirstChar { it.uppercase(Locale.ROOT) }
                }

                val (statusCode, statusLabel, message) = when {
                    isSuspended -> Triple(
                        "suspended",
                        "Suspended",
                        "This subscription is currently suspended."
                    )
                    isExpired -> Triple(
                        "expired",
                        "Expired",
                        "Subscription expired on $expiry."
                    )
                    !deviceAuthorized -> Triple(
                        "device_mismatch",
                        "Device Mismatch",
                        if (registeredDeviceIds.isEmpty()) {
                            "No Device Identifier ID is registered for this access key."
                        } else {
                            "Your Device Identifier ID does not match this access key's account."
                        }
                    )
                    bandwidthExceeded -> Triple(
                        "bandwidth_limit",
                        "Data Finished",
                        "Your ${formatQuotaGb(matchedRecord.bandwidthLimitGb)} data bundle is finished. Please request a subscription to continue."
                    )
                    activeAccess -> Triple(
                        "active",
                        "Active",
                        if (expiry.isNotBlank()) "Valid until $expiry" else "Subscription is active"
                    )
                    else -> Triple(
                        matchedRecord.status.ifBlank { "inactive" }.lowercase(Locale.US),
                        "Inactive",
                        "Subscription access is currently inactive."
                    )
                }

                return ResolvedSubscription(
                    subscriptionId = matchedRecord.id,
                    hasPaidSubscription = true,
                    isAccessActive = activeAccess,
                    isEnteredKeyInvalid = false,
                    tier = resolvedTier,
                    tierLabel = resolvedTierLabel,
                    statusCode = statusCode,
                    statusLabel = statusLabel,
                    subscriberName = matchedRecord.subscriberName.ifBlank { matchedRecord.email },
                    email = matchedRecord.email,
                    accessKey = matchedRecord.accessKey,
                    billingCycle = matchedRecord.billingCycle,
                    priceZmw = matchedRecord.priceZmw,
                    expiryDate = expiry,
                    autoRenew = matchedRecord.autoRenew,
                    isSuspended = isSuspended,
                    isExpired = isExpired,
                    deviceLimit = matchedRecord.deviceLimit,
                    activeDeviceIds = registeredDeviceIds,
                    isDeviceAuthorized = deviceAuthorized,
                    enforceDeviceBinding = feed.enforceDeviceBinding,
                    enforceBandwidthCap = feed.enforceBandwidthCap || limitBytes > 0L,
                    allowFreeTierFallback = feed.allowFreeTierFallback,
                    bandwidthLimitGb = matchedRecord.bandwidthLimitGb,
                    serverUsedBandwidthGb = matchedRecord.usedBandwidthGb,
                    usedBandwidthGb = matchedRecord.usedBandwidthGb,
                    isBandwidthExceeded = bandwidthExceeded,
                    localUsedBytes = 0L,
                    effectiveUsedBytes = serverUsedBytes,
                    bandwidthLimitBytes = limitBytes,
                    remainingBytes = remainingBytes,
                    allowedProtocols = matchedRecord.allowedProtocols,
                    matchedBy = matchSource,
                    statusMessage = message,
                    feedUpdatedAt = feed.updatedAt
                )
            }

            if (fallbackKeyEntry != null) {
                val dto = fallbackKeyEntry.value
                val registeredDeviceIds = if (dto.deviceLimit > 1 || dto.deviceId.isBlank()) {
                    buildRegisteredDeviceIds(dto.deviceId, dto.activeDeviceIds)
                } else {
                    listOf(dto.deviceId.trim())
                }

                val deviceAuthorized = normalizedDeviceId != null &&
                    registeredDeviceIds.any { it.equals(normalizedDeviceId, ignoreCase = true) }

                val expiry = dto.expiryDate.trim()
                val isExpired = Regex("\\d{4}-\\d{2}-\\d{2}").matches(expiry) && expiry < todayIsoDate

                val limitBytes = gbToBytes(dto.bandwidthLimitGb)
                val serverUsedBytes = gbToBytes(dto.usedBandwidthGb)
                val bandwidthExceeded = limitBytes > 0L && serverUsedBytes >= limitBytes
                val remainingBytes = if (limitBytes > 0L) {
                    (limitBytes - serverUsedBytes).coerceAtLeast(0L)
                } else {
                    0L
                }

                val activeAccess = !isExpired && deviceAuthorized && !bandwidthExceeded
                val tier = dto.tier.trim().ifBlank { "basic" }
                val tierLabel = tier.replaceFirstChar { it.uppercase(Locale.ROOT) }

                val statusCode = when {
                    isExpired -> "expired"
                    !deviceAuthorized -> "device_mismatch"
                    bandwidthExceeded -> "bandwidth_limit"
                    else -> "active"
                }
                val statusLabel = when {
                    isExpired -> "Expired"
                    !deviceAuthorized -> "Device Mismatch"
                    bandwidthExceeded -> "Data Finished"
                    else -> "Active"
                }
                val statusMessage = when {
                    isExpired -> "Subscription expired on $expiry."
                    !deviceAuthorized -> if (registeredDeviceIds.isEmpty()) {
                        "No Device Identifier ID is registered for this access key."
                    } else {
                        "Your Device Identifier ID does not match this access key's account."
                    }
                    bandwidthExceeded -> "Your ${formatQuotaGb(dto.bandwidthLimitGb)} data bundle is finished. Please request a subscription to continue."
                    expiry.isNotBlank() -> "Valid until $expiry"
                    else -> "Access key is active"
                }

                return ResolvedSubscription(
                    subscriptionId = fallbackKeyEntry.key,
                    hasPaidSubscription = true,
                    isAccessActive = activeAccess,
                    isEnteredKeyInvalid = false,
                    tier = tier,
                    tierLabel = tierLabel,
                    statusCode = statusCode,
                    statusLabel = statusLabel,
                    subscriberName = dto.subscriberName.trim(),
                    email = dto.email.trim().ifBlank { normalizedEmail.orEmpty() },
                    accessKey = fallbackKeyEntry.key,
                    expiryDate = expiry,
                    isExpired = isExpired,
                    deviceLimit = dto.deviceLimit,
                    activeDeviceIds = registeredDeviceIds,
                    isDeviceAuthorized = deviceAuthorized,
                    enforceDeviceBinding = feed.enforceDeviceBinding,
                    enforceBandwidthCap = feed.enforceBandwidthCap || limitBytes > 0L,
                    allowFreeTierFallback = feed.allowFreeTierFallback,
                    bandwidthLimitGb = dto.bandwidthLimitGb,
                    serverUsedBandwidthGb = dto.usedBandwidthGb,
                    usedBandwidthGb = dto.usedBandwidthGb,
                    isBandwidthExceeded = bandwidthExceeded,
                    localUsedBytes = 0L,
                    effectiveUsedBytes = serverUsedBytes,
                    bandwidthLimitBytes = limitBytes,
                    remainingBytes = remainingBytes,
                    allowedProtocols = dto.allowedProtocols,
                    matchedBy = SubscriptionMatchSource.ACCESS_KEY,
                    statusMessage = statusMessage,
                    feedUpdatedAt = feed.updatedAt
                )
            }

            return ResolvedSubscription(
                hasPaidSubscription = false,
                isAccessActive = feed.allowFreeTierFallback,
                isEnteredKeyInvalid = false,
                tier = "free",
                tierLabel = if (feed.allowFreeTierFallback) "Free Tier" else "No Active Plan",
                statusCode = if (feed.allowFreeTierFallback) "free" else "unsubscribed",
                statusLabel = if (feed.allowFreeTierFallback) "Free Tier" else "Inactive",
                email = normalizedEmail.orEmpty(),
                accessKey = "",
                enforceDeviceBinding = feed.enforceDeviceBinding,
                enforceBandwidthCap = feed.enforceBandwidthCap,
                allowFreeTierFallback = feed.allowFreeTierFallback,
                matchedBy = if (feed.allowFreeTierFallback) {
                    SubscriptionMatchSource.FREE_TIER
                } else {
                    SubscriptionMatchSource.NONE
                },
                statusMessage = if (normalizedEmail != null) {
                    "No paid subscription linked to $normalizedEmail. Enter an access key to unlock unlimited VPN."
                } else {
                    "Enter a valid access key to view account details and unlock unlimited VPN (6-hour trial without a key)."
                },
                feedUpdatedAt = feed.updatedAt
            )
        }
    }
}
