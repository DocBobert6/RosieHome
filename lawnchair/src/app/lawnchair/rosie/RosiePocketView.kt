package app.lawnchair.rosie

import android.content.Context
import android.graphics.Rect
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import android.view.View.MeasureSpec
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import com.android.launcher3.CellLayout
import com.android.launcher3.Insettable
import com.android.launcher3.Launcher
import com.android.launcher3.views.ActivityContext

/**
 * Rosie Home Stage 2.2 — the Dock Pocket as a sibling of the Rosie dock
 * (D6 rebuild).
 *
 * A direct child of the DragLayer, above the dock: same material and
 * height as the dock, four apps shown, horizontally scrollable for more.
 * It owns its rect — opaque fill, consumes its own touches (inherited
 * from [DockPocketView]) — and it is the drop target for its rect,
 * registered as one on attach and re-registered last on EVERY drag start
 * by [RosieDockView] (2.2-3). Drops that reach it but cannot be resolved
 * are rejected with a toast, never silently routed to the Workspace.
 *
 * D9: while the pocket is open the workspace SHRINKS — scaled about its
 * top edge just enough that the bottom row slides up clear of the
 * pocket, so the pocket never covers a workspace icon. The scale is
 * restored the moment the pocket closes, instantly (not animated) when
 * the close is caused by a launcher state change, so it never fights
 * an overview/drawer transition's own workspace animation.
 *
 * D10: the pocket is EMPTY by default — no seed apps. The store is still
 * ordered ([DockPocketStore]) with LauncherApps-based resolve, and
 * drag-to-add + tap-to-launch work as before.
 */
class RosiePocketView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : DockPocketView(context, attrs, defStyle),
    Insettable {

    /** Bottom system inset (navigation bar), from [setInsets]. */
    private var insetsBottom: Int = 0

    init {
        // The pocket starts closed (GONE) — DockPocketView's init does
        // that, and the layout XML says so too.
    }

    // ---- Sizing: same height as the dock, four cells wide ----

    private fun dockIconSizePx(): Int {
        val activityContext = context as? ActivityContext
        val size = activityContext?.deviceProfile?.iconSizePx ?: 0
        return if (size > 0) size else dpToPx(56f).toInt()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val barHeight = RosieDock.barHeightPx(context, dockIconSizePx())
        val width = pocketCellWidthPx() * RosieDock.POCKET_VISIBLE_COUNT
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(barHeight, MeasureSpec.EXACTLY),
        )
    }

    /**
     * Width of one workspace cell, hence the pocket's width (4 cells).
     * (1) The workspace's own cell width, once it has been measured —
     * the DragLayer measures the workspace before this pocket, so it is
     * normally available. (2) The DeviceProfile cell width. (3) A fifth
     * of the screen width.
     */
    private fun pocketCellWidthPx(): Int {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        }
        val workspace = launcher?.workspace
        val currentPage = try {
            workspace?.getPageAt(workspace.currentPage) as? CellLayout
        } catch (_: Exception) {
            null
        }
        val fromWorkspace = currentPage?.cellWidth ?: 0
        if (fromWorkspace > 0) return fromWorkspace
        val dp = (context as? ActivityContext)?.deviceProfile
        if (dp != null) {
            val cols = dp.inv.numColumns.coerceAtLeast(1)
            val cellLayoutWidth = dp.cellLayoutWidth -
                dp.cellLayoutPaddingPx.left - dp.cellLayoutPaddingPx.right
            val fromProfile = cellLayoutWidth / cols
            if (fromProfile > 0) {
                Log.i(TAG, "Pocket cell width from DeviceProfile: $fromProfile")
                return fromProfile
            }
        }
        val fallback = (
            context.resources.displayMetrics.widthPixels -
                2 * RosieDock.horizontalInsetPx(context)
            ) / 5
        Log.w(TAG, "Pocket cell width fell back to screenWidth/5: $fallback")
        return fallback.coerceAtLeast(1)
    }

    // ---- Insets: sit above the dock (nav bar + dock height + gap) ----

    override fun setInsets(insets: Rect) {
        insetsBottom = insets.bottom
        updateBottomMargin()
    }

    private fun updateBottomMargin() {
        val margin = insetsBottom +
            RosieDock.barHeightPx(context, dockIconSizePx()) +
            RosieDock.pocketGapPx(context)
        val lp = layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.bottomMargin != margin) {
            lp.bottomMargin = margin
            layoutParams = lp
        }
    }

    // ---- Drop-target registration ----

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        } ?: return
        launcher.dragController.addDropTarget(this)
        updateBottomMargin()
    }

    override fun onDetachedFromWindow() {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        }
        launcher?.dragController?.removeDropTarget(this)
        super.onDetachedFromWindow()
    }

    // ---- Open/close + the D9 workspace shrink ----

    override fun open() {
        if (isOpen) return
        super.open()
        setWorkspaceShrunk(shrunk = true, animate = true)
    }

    override fun close() {
        close(animate = true)
    }

    /**
     * Closes the pocket. [animate] is false when the close is caused by
     * a launcher state change (overview/drawer/edit): the pocket still
     * slides out, but the workspace scale is restored instantly so it
     * cannot fight the transition's own workspace animation.
     */
    fun close(animate: Boolean) {
        if (!isOpen) {
            if (!animate) setWorkspaceShrunk(shrunk = false, animate = false)
            return
        }
        super.close()
        setWorkspaceShrunk(shrunk = false, animate = animate)
    }

    private fun setWorkspaceShrunk(shrunk: Boolean, animate: Boolean) {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        } ?: return
        val workspace = launcher.workspace
        val target = if (shrunk) shrinkScale() else 1f
        // Scale about the top edge: the top row stays put, the bottom row
        // slides up clear of the pocket.
        workspace.pivotY = 0f
        workspace.pivotX = workspace.width / 2f
        workspace.animate().cancel()
        if (animate) {
            workspace.animate()
                .scaleY(target)
                .setDuration(RosieDock.POCKET_ANIM_DURATION_MS)
                .setInterpolator(DecelerateInterpolator())
                .start()
        } else {
            workspace.scaleY = target
        }
        Log.i(
            TAG,
            "Workspace ${if (shrunk) "shrunk" else "restored"} " +
                "(scaleY=$target, animate=$animate)",
        )
    }

    /**
     * The scale that lifts the workspace's bottom row clear of the
     * pocket: the bottom row ends at the dock's top edge, and the pocket
     * covers one bar height + gap above it. Scaling about the top edge
     * moves the bottom row up by (1 - scale) × contentBottom.
     */
    private fun shrinkScale(): Float {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        } ?: return DEFAULT_SHRINK_SCALE
        val workspace = launcher.workspace
        val barHeight = RosieDock.barHeightPx(context, dockIconSizePx())
        val shift = (barHeight + RosieDock.pocketGapPx(context)).toFloat()
        val contentBottom = (workspace.height - insetsBottom - barHeight).toFloat()
        if (contentBottom <= 0f) return DEFAULT_SHRINK_SCALE
        val scale = (contentBottom - shift) / contentBottom
        return scale.coerceIn(0.80f, 0.98f)
    }

    private fun dpToPx(dp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        dp,
        context.resources.displayMetrics,
    )

    companion object {
        private const val TAG = "RosieDockPocket"

        /** Fallback shrink when the workspace has not been measured yet. */
        private const val DEFAULT_SHRINK_SCALE = 0.9f
    }
}
