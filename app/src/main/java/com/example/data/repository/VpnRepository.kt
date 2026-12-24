package com.example.data.repository

import com.example.data.api.VpnFeedApiService
import com.example.data.api.VpnFeedResponse
import com.example.data.api.VpnServerDto
import com.example.data.preferences.UserPreferencesRepository
import com.example.vpn.PayloadHandshakeHelper
import com.squareup.moshi.JsonAdapter
import com.squareup.moshi.Moshi
import java.security.GeneralSecurityException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

data class ProbeResult(
    val serverId: String,
    val latencyMs: Int?,
    val reachable: Boolean,
    val detail: String
)

sealed interface FeedLoadResult {
    data class Updated(
        val feed: VpnFeedResponse,
        val previousVersion: Int?,
        val newVersion: Int
    ) : FeedLoadResult

    data class UpToDate(
        val feed: VpnFeedResponse,
        val currentVersion: Int
    ) : FeedLoadResult

    data class CachedFallback(
        val feed: VpnFeedResponse,
        val currentVersion: Int,
        val reason: String
    ) : FeedLoadResult

    data class Error(val message: String) : FeedLoadResult
}

interface ConfigCacheStore {
    suspend fun loadCachedFeed(): Pair<String?, Int>
    suspend fun saveCachedFeed(json: String, versionCode: Int)
}

class PrefsConfigCacheStore(
    private val preferencesRepository: UserPreferencesRepository
) : ConfigCacheStore {

    override suspend fun loadCachedFeed(): Pair<String?, Int> {
        val prefs = preferencesRepository.preferencesFlow.first()
        return prefs.cachedFeedJson to prefs.cachedConfigVersion
    }

    override suspend fun saveCachedFeed(json: String, versionCode: Int) {
        preferencesRepository.saveCachedFeed(json, versionCode)
    }
}

class VpnRepository(
    private val apiService: VpnFeedApiService,
    private val cacheStore: ConfigCacheStore
) {
    constructor(
        apiService: VpnFeedApiService,
        preferencesRepository: UserPreferencesRepository
    ) : this(apiService, PrefsConfigCacheStore(preferencesRepository))

    private val moshi: Moshi = VpnFeedApiService.createMoshi()
    private val feedAdapter: JsonAdapter<VpnFeedResponse> =
        moshi.adapter(VpnFeedResponse::class.java)

    suspend fun fetchVpnFeed(): FeedLoadResult = withContext(Dispatchers.IO) {
        val (cachedJson, storedVersion) = runCatching { cacheStore.loadCachedFeed() }
            .getOrDefault(null to 0)
        val cachedFeed = cachedJson?.let { json ->
            runCatching { feedAdapter.fromJson(json) }.getOrNull()
        }
        val currentVersion = cachedFeed?.let { maxOf(storedVersion, it.versionCode) }

        try {
            val remote = apiService.getVpnFeed()
            val hasRemoteServers = remote.activeConfigs.isNotEmpty() || remote.servers.isNotEmpty()
            if (!hasRemoteServers && cachedFeed != null && currentVersion != null) {
                return@withContext FeedLoadResult.CachedFallback(
                    feed = cachedFeed,
                    currentVersion = currentVersion,
                    reason = "Remote configuration contained no servers. Keeping Config #$currentVersion."
                )
            }

            if (cachedFeed != null && currentVersion != null && remote.versionCode <= currentVersion) {
                return@withContext FeedLoadResult.UpToDate(
                    feed = cachedFeed,
                    currentVersion = currentVersion
                )
            }

            val json = feedAdapter.toJson(remote)
            if (json != null) {
                cacheStore.saveCachedFeed(json, remote.versionCode)
            }
            FeedLoadResult.Updated(
                feed = remote,
                previousVersion = currentVersion,
                newVersion = remote.versionCode
            )
        } catch (e: Exception) {
            val isMissingSecret = e is IllegalStateException &&
                e.message?.contains("PASTE_DECRYPTION_KEY") == true
            val isCryptoError = isMissingSecret ||
                e is GeneralSecurityException ||
                e is IllegalArgumentException

            if (cachedFeed != null && currentVersion != null) {
                val reason = when {
                    isMissingSecret -> "PASTE_DECRYPTION_KEY missing in Secrets. Using Config #$currentVersion."
                    isCryptoError -> "Unable to decrypt update. Using Config #$currentVersion."
                    else -> "Unable to check for updates. Using Config #$currentVersion."
                }
                FeedLoadResult.CachedFallback(
                    feed = cachedFeed,
                    currentVersion = currentVersion,
                    reason = reason
                )
            } else {
                val message = when {
                    isMissingSecret -> "PASTE_DECRYPTION_KEY is not configured in the AI Studio Secrets panel."
                    isCryptoError -> "Unable to decrypt server configuration. Verify your decryption key."
                    else -> "Unable to sync server list. Please check your connection."
                }
                FeedLoadResult.Error(message)
            }
        }
    }

    suspend fun getCachedFeed(): VpnFeedResponse? = withContext(Dispatchers.IO) {
        val (cachedJson, _) = runCatching { cacheStore.loadCachedFeed() }
            .getOrDefault(null to 0)
        cachedJson?.let { json ->
            runCatching { feedAdapter.fromJson(json) }.getOrNull()
        }
    }

    suspend fun benchmarkAllServers(servers: List<VpnServerDto>): Map<String, ProbeResult> =
        coroutineScope {
            servers.map { server ->
                async(Dispatchers.IO) {
                    server.id to probeServer(server)
                }
            }.awaitAll().toMap()
        }

    suspend fun probeServer(server: VpnServerDto): ProbeResult = withContext(Dispatchers.IO) {
      try {
        val upgraded = PayloadHandshakeHelper.openUpgradedSocket(
            server = server,
            vpnService = null,
            timeoutMs = 3500
        )
        if (upgraded != null) {
            runCatching { upgraded.socket.close() }
            ProbeResult(
                serverId = server.id,
                latencyMs = upgraded.rttMs,
                reachable = true,
                detail = "${server.protocolLabel} (${upgraded.rttMs}ms)"
            )
        } else {
            ProbeResult(
                serverId = server.id,
                latencyMs = null,
                reachable = false,
                detail = "Unavailable"
            )
        }
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        // A single bad server probe must never crash benchmarking/dashboard.
        ProbeResult(serverId = server.id, latencyMs = null, reachable = false, detail = "Unavailable")
      }
    }
}
