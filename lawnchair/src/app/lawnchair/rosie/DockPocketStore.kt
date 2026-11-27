package app.lawnchair.rosie

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import android.provider.AlarmClock
import android.provider.MediaStore
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.icons.cache.CacheLookupFlag.DEFAULT_LOOKUP_FLAG
import com.android.launcher3.model.data.AppInfo
import com.patrykmichalik.opto.core.setBlocking

/**
 * Rosie Home Stage 2 — Dock Pocket storage.
 *
 * The pocket holds an ordered list of app components, kept in a Lawnchair
 * DataStore string set so it survives restarts. The Rosie icons themselves
 * are never changed; the pocket is a user-chosen list of apps, like a folder.
 */
object DockPocketStore {

    private fun prefs(context: Context) = PreferenceManager2.getInstance(context)

    /** Ordered pocket contents, skipping anything that no longer resolves. */
    fun getComponents(context: Context): List<ComponentName> =
        prefs(context).dockPocketApps.firstCached()
            .mapNotNull { ComponentName.unflattenFromString(it) }

    fun setComponents(context: Context, components: List<ComponentName>) {
        prefs(context).dockPocketApps.setBlocking(
            components.map { it.flattenToString() }.toSet()
        )
    }

    /** Adds an app; returns false when it is already in the pocket. */
    fun addComponent(context: Context, component: ComponentName): Boolean {
        val current = getComponents(context)
        if (current.contains(component)) return false
        setComponents(context, current + component)
        return true
    }

    fun removeComponent(context: Context, component: ComponentName) {
        setComponents(context, getComponents(context) - component)
    }

    fun moveComponent(context: Context, from: Int, to: Int) {
        val list = getComponents(context).toMutableList()
        if (from !in list.indices || to !in list.indices || from == to) return
        val item = list.removeAt(from)
        list.add(to, item)
        setComponents(context, list)
    }

    /**
     * Seeds the pocket once, on first use, with the system apps people reach
     * for most — Messages, Mail, Camera, Clock — but only the ones that are
     * actually installed. Never overwrites the user's own list.
     */
    fun seedIfNeeded(context: Context) {
        val prefs = prefs(context)
        if (prefs.dockPocketSeeded.firstCached()) return
        prefs.dockPocketSeeded.setBlocking(true)
        val seeded = listOfNotNull(
            resolveIntentActivity(
                context,
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
            ),
            resolveIntentActivity(
                context,
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL),
            ),
            resolveIntentActivity(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE)),
            resolveIntentActivity(context, Intent(AlarmClock.ACTION_SHOW_ALARMS)),
        )
        if (seeded.isNotEmpty()) setComponents(context, seeded)
    }

    private fun resolveIntentActivity(context: Context, intent: Intent): ComponentName? =
        try {
            context.packageManager.queryIntentActivities(intent, 0)
                .firstOrNull()?.activityInfo
                ?.let { ComponentName(it.packageName, it.name) }
        } catch (_: Exception) {
            null
        }

    /** Resolves a stored component to a launchable [AppInfo], or null. */
    fun resolveAppInfo(context: Context, component: ComponentName): AppInfo? =
        try {
            val user = Process.myUserHandle()
            val launcherApps = context.getSystemService(LauncherApps::class.java)
                ?: return null
            val activity = launcherApps.getActivityList(component.packageName, user)
                .firstOrNull { it.componentName == component } ?: return null
            val info = AppInfo(context, activity, user)
            LauncherAppState.getInstance(context).iconCache
                .getTitleAndIcon(info, activity, DEFAULT_LOOKUP_FLAG)
            info
        } catch (_: Exception) {
            null
        }
}
