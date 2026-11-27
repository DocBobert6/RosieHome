package app.lawnchair.rosie

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.util.AttributeSet
import android.util.Log
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.dragndrop.DragOptions

/**
 * Rosie Home Stage 2 — the right Rosie dock button, revised in Stage 2.1.
 *
 * Tapping it opens the Dock Pocket. It is also a drop target: dragging an
 * app from the drawer onto it opens the pocket and adds the app, so the
 * pocket never has to be open first.
 *
 * Stage 2.1: the button draws on its own frosted circular disc (F5), so it
 * is a complete icon even if a model icon sits underneath it, and drops
 * resolve the app even when the drag carries no target component (F6).
 */
class DockPocketButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : AppCompatImageView(context, attrs, defStyle),
    DropTarget {

    /** Wired by the parent dock. */
    interface PocketController {
        fun togglePocket()
        fun openPocket()
        fun addToPocket(component: ComponentName)
        fun isPocketOpen(): Boolean
    }

    private var controller: PocketController? = null

    init {
        setImageResource(R.drawable.ic_rosie_pocket)
        setColorFilter(Color.WHITE)
        background = RosieDock.chromeDiscDrawable(context)
        contentDescription = context.getString(R.string.rosie_dock_pocket_label)
        scaleType = ScaleType.FIT_CENTER
    }

    /**
     * Whether the frosted disc shows behind the glyph (Stage 2.1). The
     * Stage 2.2 dock follows the lab mock — the slot is glyph + label
     * straight on the bar, no disc — so [RosieDockView] turns it off.
     * The button keeps its drop-target behaviour either way.
     */
    fun setDiscVisible(visible: Boolean) {
        background = if (visible) RosieDock.chromeDiscDrawable(context) else null
    }

    fun setPocketController(controller: PocketController) {
        this.controller = controller
    }

    /** Blue when the pocket is open, white when it is closed. */
    fun setPocketOpen(open: Boolean) {
        setColorFilter(if (open) RosieDock.accentColor(context) else Color.WHITE)
    }

    // ---- DropTarget: drag an app onto the closed pocket button ----

    override fun isDropEnabled(): Boolean = true

    override fun acceptDrop(dragObject: DropTarget.DragObject): Boolean {
        // Any drop we can resolve is accepted here; a duplicate is reported
        // visibly in onDrop instead of failing silently.
        return DockPocketStore.resolveDropComponent(context, dragObject.dragInfo) != null
    }

    override fun onDragEnter(dragObject: DropTarget.DragObject) {
        controller?.openPocket()
    }

    override fun onDragOver(dragObject: DropTarget.DragObject) = Unit

    override fun onDragExit(dragObject: DropTarget.DragObject) = Unit

    override fun onDrop(dragObject: DropTarget.DragObject, options: DragOptions) {
        val component = DockPocketStore.resolveDropComponent(context, dragObject.dragInfo)
        if (component == null) {
            Log.w(TAG, "Drop on pocket button: cannot add — no component resolves")
            Toast.makeText(
                context,
                R.string.rosie_dock_pocket_cannot_add,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        if (DockPocketStore.getComponents(context).contains(component)) {
            Log.i(TAG, "Drop on pocket button: $component already in the pocket")
            Toast.makeText(
                context,
                R.string.rosie_dock_pocket_already_added,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        Log.i(TAG, "Drop on pocket button: adding $component")
        controller?.addToPocket(component)
    }

    override fun prepareAccessibilityDrop() = Unit

    override fun getHitRectRelativeToDragLayer(outRect: Rect) {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        }
        if (launcher != null) {
            launcher.dragLayer.getDescendantRectRelativeToSelf(this, outRect)
        } else {
            getHitRect(outRect)
        }
    }

    companion object {
        private const val TAG = "RosieDockPocket"
    }
}
