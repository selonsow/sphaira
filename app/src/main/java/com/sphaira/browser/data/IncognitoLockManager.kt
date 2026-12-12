package com.sphaira.browser.data

import android.app.Activity
import android.os.Build
import android.view.WindowManager
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.sphaira.browser.R
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure state machine + biometric/PIN helper for locking Incognito tabs when leaving Sphaira,
 * and applying FLAG_SECURE / Recents screenshot masking to prevent Recent Apps leaks.
 */
class IncognitoLockPolicy(private val isLockEnabled: () -> Boolean) {
    var isLocked: Boolean = false
        private set

    fun onAppBackgrounded(hasIncognitoTabs: Boolean) {
        if (hasIncognitoTabs && isLockEnabled()) {
            isLocked = true
        }
    }

    fun onAllIncognitoTabsClosed() {
        isLocked = false
    }

    fun onUnlockSucceeded() {
        isLocked = false
    }

    fun shouldShowLockOverlay(isViewingIncognito: Boolean, hasIncognitoTabs: Boolean): Boolean {
        return isViewingIncognito && hasIncognitoTabs && isLockEnabled() && isLocked
    }

    companion object {
        fun generateSaltHex(): String {
            val bytes = ByteArray(16)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        fun hashPin(pin: String, saltHex: String): String {
            val md = MessageDigest.getInstance("SHA-256")
            val digest = md.digest("$saltHex:$pin".toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        fun verifyPin(pin: String, saltHex: String, expectedHash: String): Boolean {
            if (pin.isBlank() || expectedHash.isBlank()) return false
            val computed = hashPin(pin, saltHex)
            return MessageDigest.isEqual(computed.toByteArray(), expectedHash.toByteArray())
        }
    }
}

class IncognitoLockManager(private val prefs: PrefsManager) {
    val policy = IncognitoLockPolicy { prefs.lockIncognitoOnLeave }

    fun applyWindowPrivacy(activity: Activity, protectScreen: Boolean) {
        val shouldSecure = protectScreen && prefs.secureIncognitoWindow
        if (shouldSecure) {
            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.setRecentsScreenshotEnabled(!shouldSecure)
        }
    }

    fun canUseSystemBiometricOrDeviceCredential(activity: Activity): Boolean {
        val manager = BiometricManager.from(activity)
        val authenticators =
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        return manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticate(
        activity: FragmentActivity,
        onSuccess: () -> Unit,
        onFallbackPinNeeded: () -> Unit,
        onError: (String) -> Unit,
    ) {
        if (!canUseSystemBiometricOrDeviceCredential(activity)) {
            if (prefs.incognitoPinHash.isNotBlank()) {
                onFallbackPinNeeded()
            } else {
                // Device has no screen lock and no custom PIN set; unlock gracefully
                policy.onUnlockSucceeded()
                onSuccess()
            }
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    policy.onUnlockSucceeded()
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            },
        )

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(activity.getString(R.string.biometric_prompt_title))
            .setSubtitle(activity.getString(R.string.biometric_prompt_subtitle))
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
            )
            .build()

        prompt.authenticate(promptInfo)
    }

    fun setCustomPin(pin: String) {
        val salt = IncognitoLockPolicy.generateSaltHex()
        prefs.incognitoPinSalt = salt
        prefs.incognitoPinHash = IncognitoLockPolicy.hashPin(pin, salt)
    }

    fun verifyCustomPin(pin: String): Boolean {
        val ok = IncognitoLockPolicy.verifyPin(pin, prefs.incognitoPinSalt, prefs.incognitoPinHash)
        if (ok) policy.onUnlockSucceeded()
        return ok
    }
}
