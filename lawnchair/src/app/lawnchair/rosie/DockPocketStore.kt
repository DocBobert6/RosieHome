package app.lawnchair.rosie

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.os.Process
import android.provider.AlarmClock
import android.provider.MediaStore
import android.util.Log
import app.lawnchair.preferences2.PreferenceManager2
import app.lawnchair.preferences2.firstCached
import com.android.launcher3.LauncherAppState
import com.android.launcher3.icons.cache.CacheLookupFlag
import com.android.launcher3.model.data.AppInfo
import com.patrykmichalik.opto.core.setBlocking

/**
 * Rosie Home Stage 2 — Dock Pocket storage, revised in Stage 2.1.
 *
 * The pocket holds an ordered list of app components, kept in a Lawnchair
 * DataStore string so it survives restarts. Stage 2 stored it as a string
 * SET, which has no order — reorder persistence was broken by construction.
 * Stage 2.1 stores one ordered delimited string instead, migrating the old
 * set once on first read. The Rosie icons themselves are never changed; the
 * pocket is a user-chosen list of apps, like a folder.
 */
object DockPocketStore {

    private const val TAG = "RosieDockPocket"

    /** Delimiter between flattened components in the ordered store. */
    private const val SEPARATOR = "|"

    private fun prefs(context: Context) = PreferenceManager2.getInstance(context)

    /** Ordered pocket contents, skipping anything that no longer resolves. */
    fun getComponents(context: Context): List<ComponentName> {
        val ordered = prefs(context).dockPocketAppsOrdered.firstCached()
        if (ordered.isNotBlank()) {
            return ordered.split(SEPARATOR)
                .mapNotNull { ComponentName.unflattenFromString(it) }
        }
        // One-time migration from the Stage 2 unordered set store. The order
        // is lost (a set has none), but the apps themselves survive.
        val legacy = prefs(context).dockPocketApps.firstCached()
        if (legacy.isEmpty()) return emptyList()
        val migrated = legacy.mapNotNull { ComponentName.unflattenFromString(it) }
        if (migrated.isNotEmpty()) {
            Log.i(TAG, "Migrating ${migrated.size} pocket apps from the Stage 2 set store")
            setComponents(context, migrated)
        }
        return migrated
    }

    fun setComponents(context: Context, components: List<ComponentName>) {
        val prefs = prefs(context)
        prefs.dockPocketAppsOrdered.setBlocking(
            components.joinToString(SEPARATOR) { it.flattenToString() },
        )
        // The legacy set store is dead once the ordered store is written.
        if (prefs.dockPocketApps.firstCached().isNotEmpty()) {
            prefs.dockPocketApps.setBlocking(emptySet())
        }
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
     * actually installed. Never overwrites the user's own list. The seeded
     * flag is only set once at least one app resolves, so a transient
     * failure retries on the next open instead of leaving the pocket empty
     * forever.
     */
    fun seedIfNeeded(context: Context) {
        val prefs = prefs(context)
        if (prefs.dockPocketSeeded.firstCached()) return
        val seeded = listOfNotNull(
            resolveIntentActivity(
                context,
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING),
                "Messages",
            ),
            resolveIntentActivity(
                context,
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_EMAIL),
                "Mail",
            ),
            resolveIntentActivity(context, Intent(MediaStore.ACTION_IMAGE_CAPTURE), "Camera"),
            resolveIntentActivity(context, Intent(AlarmClock.ACTION_SHOW_ALARMS), "Clock"),
        )
        if (seeded.isEmpty()) {
            Log.w(TAG, "Seed resolved no apps; will retry on the next open")
            return
        }
        Log.i(TAG, "Seeding pocket with ${seeded.size} apps: $seeded")
        setComponents(context, seeded)
        prefs.dockPocketSeeded.setBlocking(true)
    }

    private fun resolveIntentActivity(context: Context, intent: Intent, label: String): ComponentName? = try {
        context.packageManager.queryIntentActivities(intent, 0)
            .firstOrNull()?.activityInfo
            ?.let { ComponentName(it.packageName, it.name) }
            .also { if (it == null) Log.w(TAG, "Seed: no activity found for $label") }
    } catch (e: Exception) {
        Log.w(TAG, "Seed: failed to resolve $label", e)
        null
    }

    /**
     * Resolves a stored component to a launchable [AppInfo], or null.
     *
     * The exact component is tried first; if the stored component is an
     * alias that LauncherApps does not list (e.g. a seed resolved through a
     * different intent than the launcher activity), the package's sole
     * launcher activity is used instead. A null here means "could not
     * resolve right now", NOT "uninstalled" — callers must not delete the
     * entry on this alone (see [isProvenUninstalled]).
     */
    fun resolveAppInfo(context: Context, component: ComponentName): AppInfo? = try {
        val user = Process.myUserHandle()
        val launcherApps = context.getSystemService(LauncherApps::class.java)
            ?: return null
        val activities = launcherApps.getActivityList(component.packageName, user)
        val activity = activities.firstOrNull { it.componentName == component }
            ?: activities.singleOrNull()?.also {
                Log.i(TAG, "Resolve: $component not listed; using sole activity ${it.componentName}")
            }
        if (activity == null) {
            Log.w(TAG, "Resolve: $component did not resolve (${activities.size} activities)")
            return null
        }
        val info = AppInfo(context, activity, user)
        LauncherAppState.getInstance(context).iconCache
            .getTitleAndIcon(info, activity, CacheLookupFlag.DEFAULT_LOOKUP_FLAG)
        info
    } catch (e: Exception) {
        Log.w(TAG, "Resolve: failed for $component", e)
        null
    }

    /**
     * True only when the package is proven gone (or has no launcher activity
     * any more). A transient resolve failure must never count as this.
     */
    fun isProvenUninstalled(context: Context, component: ComponentName): Boolean {
        return try {
            context.packageManager.getLaunchIntentForPackage(component.packageName) == null
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Resolves the component for a dragged item, for Dock Pocket drops.
     * [ItemInfo.targetComponent] is tried first; drawer drags carry the
     * component on the [AppInfo] itself, and deep links / promise icons may
     * carry only an intent — so the intent's component, then the intent's
     * package's launcher activity, are tried before giving up. Returns null
     * only when no app can be determined at all.
     */
    fun resolveDropComponent(context: Context, dragInfo: com.android.launcher3.model.data.ItemInfo?): ComponentName? {
        val target = dragInfo?.targetComponent
        if (target != null) return target
        if (dragInfo is AppInfo) {
            dragInfo.componentName?.let { return it }
        }
        val intent = dragInfo?.intent
        intent?.component?.let { return it }
        val packageName = intent?.`package` ?: return null
        return try {
            context.packageManager.getLaunchIntentForPackage(packageName)?.component?.also {
                Log.i(TAG, "Drop: resolved $packageName to launcher activity $it")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Drop: failed to resolve package $packageName", e)
            null
        }
    }
}
