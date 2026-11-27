package app.lawnchair.rosie

import android.content.Context
import android.util.Log
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.LauncherSettings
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
    }
}
