package com.dx.wifimusicsandbox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatsNewTest {

    @Test
    fun freshInstall_doesNotShowAndRecordsCurrentVersion() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 130,
            lastSeenVersionCode = -1,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = false
        )
        assertFalse(decision.shouldShow)
        assertTrue(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun upgradeFromOlderAppWithoutRecord_showsAndDefersRecording() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 130,
            lastSeenVersionCode = -1,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = true
        )
        assertTrue(decision.shouldShow)
        assertFalse(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun sameVersionReopen_doesNotShowOrRewrite() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 130,
            lastSeenVersionCode = 130,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = false
        )
        assertFalse(decision.shouldShow)
        assertFalse(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun nextVersionUpdate_showsAgainAndDefersRecording() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 131,
            lastSeenVersionCode = 130,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = false
        )
        assertTrue(decision.shouldShow)
        assertFalse(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun autoShowDisabledOnUpdate_doesNotShowButRecordsCurrentVersion() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 131,
            lastSeenVersionCode = 130,
            autoShowEnabled = false,
            isUpgradeFromOlderApp = false
        )
        assertFalse(decision.shouldShow)
        assertTrue(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun reEnabledInSettings_doesNotShowCurrentVersionButShowsNextVersion() {
        // User opted out before updating to 131, so 131 was recorded silently.
        val silentDecision = evaluateWhatsNew(
            currentVersionCode = 131,
            lastSeenVersionCode = 130,
            autoShowEnabled = false,
            isUpgradeFromOlderApp = false
        )
        assertFalse(silentDecision.shouldShow)
        assertTrue(silentDecision.shouldRecordCurrentVersionNow)

        // User re-enables the toggle on version 131 (lastSeen remains 131): same version must not pop up.
        val reopenAfterReEnable = evaluateWhatsNew(
            currentVersionCode = 131,
            lastSeenVersionCode = 131,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = false
        )
        assertFalse(reopenAfterReEnable.shouldShow)
        assertFalse(reopenAfterReEnable.shouldRecordCurrentVersionNow)

        // Next update to version 132 must show again.
        val nextUpdateDecision = evaluateWhatsNew(
            currentVersionCode = 132,
            lastSeenVersionCode = 131,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = false
        )
        assertTrue(nextUpdateDecision.shouldShow)
        assertFalse(nextUpdateDecision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun upgradeFromOlderAppWithAutoShowDisabled_doesNotShowButRecordsCurrentVersion() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 130,
            lastSeenVersionCode = -1,
            autoShowEnabled = false,
            isUpgradeFromOlderApp = true
        )
        assertFalse(decision.shouldShow)
        assertTrue(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun downgradeOrOlderVersionCode_doesNotShow() {
        val decision = evaluateWhatsNew(
            currentVersionCode = 129,
            lastSeenVersionCode = 130,
            autoShowEnabled = true,
            isUpgradeFromOlderApp = false
        )
        assertFalse(decision.shouldShow)
        assertFalse(decision.shouldRecordCurrentVersionNow)
    }

    @Test
    fun releasesList_isOrderedAndPopulated() {
        assertTrue(WhatsNew.releases.isNotEmpty())
        assertEquals("1.1.15", WhatsNew.releases.first().versionName)
        assertEquals(130, WhatsNew.releases.first().versionCode)
        for (entry in WhatsNew.releases) {
            assertTrue(entry.itemsRes.isNotEmpty())
        }
        for (i in 1 until WhatsNew.releases.size) {
            assertTrue(WhatsNew.releases[i - 1].versionCode > WhatsNew.releases[i].versionCode)
        }
    }
}
