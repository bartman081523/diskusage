package com.google.android.diskusage.utils

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AlertDialog
import androidx.lifecycle.Lifecycle
import com.google.android.diskusage.BuildConfig
import com.google.android.diskusage.R
import com.google.android.diskusage.ui.PermissionRequestActivity
import timber.log.Timber
import java.lang.ref.WeakReference

/**
 * Checks for a newer GitHub release once per app process and, only when one is
 * found, shows a small non-blocking dialog on the currently resumed activity.
 *
 * Tapping *Update* opens the latest release page in the browser; *Later*
 * dismisses the dialog. No network failure ever blocks or delays startup.
 */
object UpdatePrompt {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var checkStarted = false
    private var shown = false
    @Volatile
    private var pending: UpdateChecker.ReleaseInfo? = null
    private var currentActivity: WeakReference<Activity>? = null
    private val showRunnable = Runnable { showIfPossible() }

    /** Called from [android.app.Application.ActivityLifecycleCallbacks]. */
    @JvmStatic
    fun onActivityResumed(activity: Activity) {
        // Do not stack the update dialog on top of the mandatory storage /
        // optional Usage-access prompt; wait until the main screen is up.
        if (activity is PermissionRequestActivity) return
        currentActivity = WeakReference(activity)
        if (!checkStarted) {
            checkStarted = true
            val currentVersion = BuildConfig.VERSION_NAME
            Thread({
                val update = UpdateChecker.checkForUpdate(currentVersion)
                if (update != null) {
                    pending = update
                    mainHandler.post(showRunnable)
                }
            }, "diskusage-update-check").start()
        }
        // Give the screen's own startup dialogs (volume chooser, permission
        // prompt) a moment to settle before stacking the update dialog on top.
        mainHandler.removeCallbacks(showRunnable)
        mainHandler.postDelayed(showRunnable, 350)
    }

    /** Called from [android.app.Application.ActivityLifecycleCallbacks]. */
    @JvmStatic
    fun onActivityPaused(activity: Activity) {
        if (currentActivity?.get() === activity) {
            currentActivity = null
        }
    }

    private fun showIfPossible() {
        if (shown) return
        val update = pending ?: return
        val activity = currentActivity?.get() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        if (activity is androidx.lifecycle.LifecycleOwner &&
            !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        ) return
        shown = true
        try {
            AlertDialog.Builder(activity)
                .setTitle(R.string.dialog_update_title)
                .setMessage(activity.getString(R.string.dialog_update_desc, update.versionName))
                .setPositiveButton(R.string.button_update) { _, _ -> openReleasePage(activity) }
                .setNegativeButton(R.string.button_later, null)
                .show()
        } catch (t: Throwable) {
            shown = false
            Timber.w(t, "Could not show update dialog")
        }
    }

    private fun openReleasePage(activity: Activity) {
        try {
            activity.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(UpdateChecker.RELEASES_PAGE_URL))
            )
        } catch (t: Throwable) {
            Timber.w(t, "Could not open release page")
        }
    }
}
