package io.github.richizo.gander.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupStatusTest {
    private fun status(
        selectedApps: Int = 2,
        hasAccess: Boolean = true,
        batteryUnrestricted: Boolean = true,
        confirmedByUser: Boolean = false,
        hasHiddenAutostart: Boolean = false,
    ) = SetupStatus(selectedApps, hasAccess, batteryUnrestricted, confirmedByUser, hasHiddenAutostart)

    @Test
    fun everythingDetectedIsReady() {
        assertTrue(status().ready)
    }

    @Test
    fun noSelectedAppIsNotReady() {
        assertFalse(status(selectedApps = 0).appsDone)
        assertFalse(status(selectedApps = 0).ready)
    }

    @Test
    fun missingNotificationAccessIsNotReady() {
        assertFalse(status(hasAccess = false).ready)
    }

    @Test
    fun restrictedBatteryNeedsAttention() {
        assertFalse(status(batteryUnrestricted = false).backgroundDone)
    }

    @Test
    fun userCanConfirmBatteryTheSystemDoesNotReport() {
        assertTrue(status(batteryUnrestricted = false, confirmedByUser = true).backgroundDone)
    }

    @Test
    fun hiddenAutostartOnlyCountsWithUserConfirmation() {
        assertFalse(status(hasHiddenAutostart = true).backgroundDone)
        assertTrue(status(hasHiddenAutostart = true, confirmedByUser = true).backgroundDone)
    }

    @Test
    fun confirmationDoesNotHideABatteryRestriction() {
        val detail = status(batteryUnrestricted = false, confirmedByUser = true).backgroundDetail
        assertTrue(detail.contains("restrição"))
    }

    @Test
    fun hiddenAutostartIsMentionedWhileBatteryIsRestricted() {
        val detail = status(batteryUnrestricted = false, hasHiddenAutostart = true).backgroundDetail
        assertTrue(detail.contains("início automático em segundo plano"))
    }

    @Test
    fun countsFinishedSteps() {
        assertEquals(1, status(selectedApps = 0, batteryUnrestricted = false).doneCount)
    }
}
