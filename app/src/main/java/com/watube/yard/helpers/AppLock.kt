package com.watube.yard.helpers

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.core.content.getSystemService
import com.watube.yard.constants.PreferenceKeys
import com.watube.yard.ui.activities.AppLockActivity
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher

// region Privacy
/**
 * Optional app lock: once the app has been in the background for the chosen delay, the
 * [AppLockActivity] covers it until the user unlocks with a biometric or the device credential
 * (PIN, pattern, password). Nothing about the user is stored: the system checks the user, and
 * the app only opens once the Keystore confirms it through [AppLockKey].
 */
object AppLock {
    const val AUTHENTICATORS = BIOMETRIC_STRONG or DEVICE_CREDENTIAL

    /**
     * Visible screens of the app, the lock screen included. One shown in picture-in-picture
     * does not count: the user left the app, whose other screens are asked for again.
     */
    private val visibleScreens = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private var wentBackgroundAt = 0L
    private var unlockedOnce = false
    private var skipNextCheck = false

    var isLocked = false
        private set

    private val isEnabled: Boolean
        get() = PreferenceHelper.getBoolean(PreferenceKeys.APP_LOCK, false)

    private val delayMs: Long
        get() = PreferenceHelper.getString(PreferenceKeys.APP_LOCK_DELAY, "0")
            .toLongOrNull()
            ?.let(TimeUnit.SECONDS::toMillis)
            ?: 0L

    /**
     * The phone has a screen lock (PIN, pattern, password), which the prompt can always fall
     * back to. Deliberately not BiometricManager.canAuthenticate: it also fails while the
     * biometrics are temporarily locked out after repeated attempts, and a lockout must never
     * be read as "nothing to ask for".
     */
    fun canLock(context: Context): Boolean =
        context.getSystemService<KeyguardManager>()?.isDeviceSecure == true

    /** Turning the lock on from the settings must not lock the screen the user is on. */
    fun onEnabled() {
        unlockedOnce = true
        isLocked = false
    }

    /**
     * Opens the app only if [cipher], returned by the biometric prompt, really works: a success
     * reported without the Keystore having seen the user leaves the app locked.
     */
    fun unlock(cipher: Cipher?): Boolean {
        if (cipher == null || !AppLockKey.isUnlocked(cipher)) return false
        unlockedOnce = true
        isLocked = false
        return true
    }

    /** Called by every screen of the app when it becomes visible. */
    fun onStart(activity: Activity) {
        if (activity.isInPictureInPictureMode) return
        val firstVisible = visibleScreens.isEmpty()
        visibleScreens += activity
        when {
            // a rotation stops and restarts the screen: the app never left the foreground
            skipNextCheck -> skipNextCheck = false
            firstVisible && isEnabled -> {
                val away = SystemClock.elapsedRealtime() - wentBackgroundAt
                if (!unlockedOnce || away >= delayMs) isLocked = true
            }
        }
        // turned off meanwhile, or the screen lock of the phone removed: nothing left to ask for
        if (!isEnabled || !canLock(activity)) isLocked = false
        // any screen of the app that shows up while locked brings the lock screen back on top
        // (a relaunch from the launcher can show the main screen first)
        if (isLocked) {
            activity.startActivity(
                Intent(activity, AppLockActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NO_ANIMATION or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            )
        }
    }

    fun onStop(activity: Activity) {
        if (!visibleScreens.remove(activity)) return
        if (activity.isChangingConfigurations) {
            skipNextCheck = true
        } else if (visibleScreens.isEmpty()) {
            wentBackgroundAt = SystemClock.elapsedRealtime()
        }
    }

    /** [isStarted]: whether the screen is shown again, rather than closed, on leaving the mode. */
    fun onPictureInPictureChanged(activity: Activity, isInPictureInPicture: Boolean, isStarted: Boolean) {
        when {
            isInPictureInPicture -> onStop(activity)
            isStarted -> onStart(activity)
        }
    }

    /**
     * The lock screen counts as a visible screen, without checking the lock itself. Restored
     * first after Android killed the app in the background, it must stay: nobody has unlocked
     * this process yet, and closing it would show the screen below unchecked.
     */
    fun onLockScreenStarted(activity: Activity) {
        visibleScreens += activity
        if (!unlockedOnce && isEnabled && canLock(activity)) isLocked = true
    }

    fun onLockScreenStopped(activity: Activity) = onStop(activity)
}
// endregion
