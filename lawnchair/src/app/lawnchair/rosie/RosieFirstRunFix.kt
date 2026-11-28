package app.lawnchair.rosie

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
import com.android.launcher3.util.ApiWrapper
import com.patrykmichalik.opto.core.setBlocking

/**
 * Rosie Home Stage 2.2 (D8) — first-run hotseat DB reset.
 *
 * Android Auto Backup restores launcher.db on uninstall + reinstall
 * (Stage 2.1 R6), while the DataStore prefs start fresh — so a "fresh
 * install" was never fresh, and the restored DB's hotseat rows sat under
 * the fixed chrome buttons. The backup scheme now excludes launcher.db
 * (res/xml/backupscheme.xml), which fixes future installs; this one-time
 * reset fixes installs that already carry a restored DB: on the first
 * run of the rebuilt dock, every favorite in the hotseat container
 * (-101) and the hotseat-prediction container (-103) is deleted from
 * the DB. The dock itself no longer reads those rows at all — Phone is
 * fixed chrome resolved at runtime (D7) — so the delete only removes
 * invisible rows; the workspace itself is untouched.
 *
 * Runs on the model executor (LawnchairModelDelegate.workspaceLoadComplete
 * is @WorkerThread, as ModelDbController.delete requires). The flag is
 * set even when zero rows are deleted, so the reset runs exactly once.
 *
 * Stage 2.3 also prompts once for the default-Home role here (see
 * [promptHomeRoleIfNeeded]): Android clears the HOME role on uninstall,
 * and the 2.2 test was partly run with Rosie not the default.
 */
object RosieFirstRunFix {

    private const val TAG = "RosieDock"

    fun applyIfNeeded(context: Context) {
        val prefs = PreferenceManager2.getInstance(context)
        if (prefs.rosieDockDbResetDone.firstCached()) return
        val container = LauncherSettings.Favorites.CONTAINER
        val selection = "$container IN (" +
            "${LauncherSettings.Favorites.CONTAINER_HOTSEAT}, " +
            "${LauncherSettings.Favorites.CONTAINER_HOTSEAT_PREDICTION})"
        val deleted = try {
            LauncherAppState.getInstance(context).model.modelDbController
                .delete(selection, null)
        } catch (e: Exception) {
            Log.w(TAG, "First-run hotseat DB reset failed", e)
            0
        }
        Log.i(TAG, "First-run hotseat DB reset: deleted $deleted hotseat favorites")
        prefs.rosieDockDbResetDone.setBlocking(true)
        promptHomeRoleIfNeeded(context)
    }

    /**
     * Rosie Home Stage 2.3: prompt once (per install) to set Rosie as
     * the default Home app. Android clears the HOME role on uninstall, so
     * a fresh install never silently sits non-default — in 2.2 the device
     * test was partly conducted with Rosie not the default (Home press
     * landed on the stock launcher, 2.2 analysis I5). Uses the launcher's
     * own RoleManager flow (ApiWrapper.assignDefaultHomeRole), which
     * no-ops when Rosie already holds the role and falls back to a toast
     * if the consent screen cannot be shown. Posted to the main thread:
     * applyIfNeeded runs on the model executor.
     */
    private fun promptHomeRoleIfNeeded(context: Context) {
        val prefs = PreferenceManager2.getInstance(context)
        if (prefs.rosieHomeRolePrompted.firstCached()) return
        prefs.rosieHomeRolePrompted.setBlocking(true)
        Handler(Looper.getMainLooper()).post {
            try {
                ApiWrapper.INSTANCE.get(context).assignDefaultHomeRole(context)
                Log.i(TAG, "Home role prompt requested")
            } catch (e: Exception) {
                Log.w(TAG, "Home role prompt failed", e)
            }
        }
    }
}
