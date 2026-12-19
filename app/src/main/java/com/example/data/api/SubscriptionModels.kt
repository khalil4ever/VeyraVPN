package com.example.data.api

import com.squareup.moshi.Json

data class SubscriptionFeedResponse(
    @Json(name = "_streamVaultVpnSubscriptions")
    val streamVaultVpnSubscriptions: Boolean = false,
    @Json(name = "_version")
    val version: String = "",
    val publishedAtEpochMs: Long = 0L,
    val updatedAt: String = "",
    val enforceDeviceBinding: Boolean = false,
    val enforceBandwidthCap: Boolean = false,
    val allowFreeTierFallback: Boolean = true,
    val totalSubscribers: Int = 0,
    val activeSubscribers: Int = 0,
    val vipSubscribers: Int = 0,
    val subscriptions: List<SubscriptionRecordDto> = emptyList(),
    val activeKeys: Map<String, ActiveSubscriptionKeyDto> = emptyMap()
)

data class SubscriptionRecordDto(
    val id: String = "",
    val subscriberName: String = "",
    val email: String = "",
    val accessKey: String = "",
    val deviceId: String = "",
    val tier: String = "",
    val tierLabel: String = "",
    val billingCycle: String = "",
    val priceZmw: Double = 0.0,
    val deviceLimit: Int = 1,
    val activeDeviceIds: List<String> = emptyList(),
    val bandwidthLimitGb: Double = 0.0,
    val usedBandwidthGb: Double = 0.0,
    val allowedProtocols: List<String> = emptyList(),
    val expiryDate: String = "",
    val autoRenew: Boolean = false,
    val suspended: Boolean = false,
    val status: String = "",
    val accessGranted: Boolean = false,
    val notes: String = "",
    val createdAt: String = "",
    val updatedAt: String = ""
)

data class ActiveSubscriptionKeyDto(
    val subscriberName: String = "",
    val email: String = "",
    val deviceId: String = "",
    val tier: String = "",
    val expiryDate: String = "",
    val deviceLimit: Int = 1,
    val activeDeviceIds: List<String> = emptyList(),
    val bandwidthLimitGb: Double = 0.0,
    val usedBandwidthGb: Double = 0.0,
    val allowedProtocols: List<String> = emptyList()
)
