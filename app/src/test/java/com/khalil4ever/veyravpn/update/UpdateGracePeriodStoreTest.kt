package com.khalil4ever.veyravpn.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateGracePeriodStoreTest {

    @Test
    fun allowsSkipDuringTwoDayGraceWindow() {
        val detectedAt = 1_700_000_000_000L
        val afterOneDay = detectedAt + (24L * 60L * 60L * 1000L)

        val info = UpdateGracePeriodStore.computeEnforcement(
            trackedVersionCode = 6,
            firstDetectedEpochMs = detectedAt,
            serverMandatory = false,
            nowMs = afterOneDay
        )

        assertFalse(info.isMandatoryNow)
        assertEquals(24L * 60L * 60L * 1000L, info.remainingGraceMillis)
        assertEquals("1d 00h 00m", info.formattedCountdown)
    }

    @Test
    fun enforcesMandatoryUpdateAfterExactlyTwoDays() {
        val detectedAt = 1_700_000_000_000L
        val afterTwoDays = detectedAt + UpdateGracePeriodStore.GRACE_PERIOD_MILLIS

        val info = UpdateGracePeriodStore.computeEnforcement(
            trackedVersionCode = 6,
            firstDetectedEpochMs = detectedAt,
            serverMandatory = false,
            nowMs = afterTwoDays
        )

        assertTrue(info.isMandatoryNow)
        assertEquals(0L, info.remainingGraceMillis)
        assertEquals("Update required now", info.formattedCountdown)
    }

    @Test
    fun enforcesMandatoryImmediatelyWhenFlaggedByServer() {
        val detectedAt = 1_700_000_000_000L
        val info = UpdateGracePeriodStore.computeEnforcement(
            trackedVersionCode = 6,
            firstDetectedEpochMs = detectedAt,
            serverMandatory = true,
            nowMs = detectedAt + 5_000L
        )

        assertTrue(info.isMandatoryNow)
        assertEquals("Update required now", info.formattedCountdown)
    }
}
