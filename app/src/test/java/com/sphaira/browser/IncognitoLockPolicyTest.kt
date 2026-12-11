package com.sphaira.browser

import com.sphaira.browser.data.IncognitoLockPolicy
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IncognitoLockPolicyTest {

    @Test
    fun locksOnAppBackgroundWhenIncognitoTabsExistAndFeatureEnabled() {
        var enabled = true
        val policy = IncognitoLockPolicy { enabled }

        assertFalse(policy.isLocked)
        policy.onAppBackgrounded(hasIncognitoTabs = false)
        assertFalse(policy.isLocked)

        policy.onAppBackgrounded(hasIncognitoTabs = true)
        assertTrue(policy.isLocked)
        assertTrue(policy.shouldShowLockOverlay(isViewingIncognito = true, hasIncognitoTabs = true))
        assertFalse(policy.shouldShowLockOverlay(isViewingIncognito = false, hasIncognitoTabs = true))

        policy.onUnlockSucceeded()
        assertFalse(policy.isLocked)
        assertFalse(policy.shouldShowLockOverlay(isViewingIncognito = true, hasIncognitoTabs = true))

        policy.onAppBackgrounded(hasIncognitoTabs = true)
        assertTrue(policy.isLocked)
        policy.onAllIncognitoTabsClosed()
        assertFalse(policy.isLocked)

        enabled = false
        policy.onAppBackgrounded(hasIncognitoTabs = true)
        assertFalse(policy.isLocked)
    }

    @Test
    fun saltedSha256PinVerificationWorks() {
        val salt = IncognitoLockPolicy.generateSaltHex()
        val hash = IncognitoLockPolicy.hashPin("4829", salt)
        assertTrue(IncognitoLockPolicy.verifyPin("4829", salt, hash))
        assertFalse(IncognitoLockPolicy.verifyPin("0000", salt, hash))
        assertFalse(IncognitoLockPolicy.verifyPin("", salt, hash))
    }
}
