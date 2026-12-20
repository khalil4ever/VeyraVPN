package com.khalil4ever.veyravpn.update

import android.content.Context
import java.util.Locale

data class UpdateEnforcementInfo(
    val trackedVersionCode: Int,
    val firstDetectedEpochMs: Long,
    val deadlineEpochMs: Long,
    val remainingGraceMillis: Long,
    val isMandatoryNow: Boolean,
    val formattedCountdown: String
)

/**
 * Persists the exact moment a newer Godki 5.0 VPN release is first detected on this device
 * and enforces a 2-day (48-hour) grace period before the update becomes mandatory and
 * non-cancelable.
 */
class UpdateGracePeriodStore(context: Context) {

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun clearIfInstalled(installedVersionCode: Int) {
        val tracked = prefs.getInt(KEY_TRACKED_VERSION_CODE, -1)
        if (tracked in 1..installedVersionCode) {
            prefs.edit()
                .remove(KEY_TRACKED_VERSION_CODE)
                .remove(KEY_FIRST_DETECTED_MS)
                .apply()
        }
    }

    fun recordOrGetFirstDetectedEpochMs(
        remoteVersionCode: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Long {
        val tracked = prefs.getInt(KEY_TRACKED_VERSION_CODE, -1)
        val storedMs = prefs.getLong(KEY_FIRST_DETECTED_MS, -1L)

        // Preserve original timer for this remote version (and if an even newer version arrives
        // while an older un-installed update was already ticking, keep the earlier first-detected
        // timestamp so pushing a hotfix does not endlessly reset the 2-day deadline).
        if (tracked > 0 && storedMs > 0L && remoteVersionCode >= tracked) {
            if (remoteVersionCode > tracked) {
                prefs.edit().putInt(KEY_TRACKED_VERSION_CODE, remoteVersionCode).apply()
            }
            return storedMs
        }

        prefs.edit()
            .putInt(KEY_TRACKED_VERSION_CODE, remoteVersionCode)
            .putLong(KEY_FIRST_DETECTED_MS, nowMs)
            .apply()
        return nowMs
    }

    fun evaluateEnforcement(
        remoteVersionCode: Int,
        serverMandatory: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ): UpdateEnforcementInfo {
        val firstDetected = recordOrGetFirstDetectedEpochMs(remoteVersionCode, nowMs)
        return computeEnforcement(
            trackedVersionCode = remoteVersionCode,
            firstDetectedEpochMs = firstDetected,
            serverMandatory = serverMandatory,
            nowMs = nowMs
        )
    }

    companion object {
        private const val PREFS_NAME = "godki_update_enforcement_v1"
        private const val KEY_TRACKED_VERSION_CODE = "tracked_version_code"
        private const val KEY_FIRST_DETECTED_MS = "first_detected_epoch_ms"

        const val GRACE_PERIOD_MILLIS: Long = 2L * 24L * 60L * 60L * 1000L // 48 hours

        fun computeEnforcement(
            trackedVersionCode: Int,
            firstDetectedEpochMs: Long,
            serverMandatory: Boolean,
            nowMs: Long = System.currentTimeMillis(),
            gracePeriodMillis: Long = GRACE_PERIOD_MILLIS
        ): UpdateEnforcementInfo {
            val safeElapsed = (nowMs - firstDetectedEpochMs).coerceAtLeast(0L)
            val deadline = firstDetectedEpochMs + gracePeriodMillis
            val remaining = (gracePeriodMillis - safeElapsed).coerceAtLeast(0L)
            val mandatoryNow = serverMandatory || remaining <= 0L
            return UpdateEnforcementInfo(
                trackedVersionCode = trackedVersionCode,
                firstDetectedEpochMs = firstDetectedEpochMs,
                deadlineEpochMs = deadline,
                remainingGraceMillis = remaining,
                isMandatoryNow = mandatoryNow,
                formattedCountdown = formatGraceRemaining(remaining, mandatoryNow)
            )
        }

        fun formatGraceRemaining(remainingMillis: Long, isMandatoryNow: Boolean): String {
            if (isMandatoryNow || remainingMillis <= 0L) return "Update required now"
            val totalSeconds = remainingMillis / 1000L
            val days = totalSeconds / 86_400L
            val hours = (totalSeconds % 86_400L) / 3_600L
            val minutes = (totalSeconds % 3_600L) / 60L
            val seconds = totalSeconds % 60L
            return when {
                days > 0L -> String.format(Locale.US, "%dd %02dh %02dm", days, hours, minutes)
                hours > 0L -> String.format(Locale.US, "%02dh %02dm %02ds", hours, minutes, seconds)
                else -> String.format(Locale.US, "%02dm %02ds", minutes, seconds)
            }
        }
    }
}
