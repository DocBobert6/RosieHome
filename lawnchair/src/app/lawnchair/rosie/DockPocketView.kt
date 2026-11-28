package app.lawnchair.rosie

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.android.launcher3.DropTarget
import com.android.launcher3.Launcher
import com.android.launcher3.R
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.model.data.AppInfo
import com.android.launcher3.touch.ItemClickHandler
import com.android.launcher3.views.ActivityContext

/**
 * Rosie Home Stage 2 — the Dock Pocket, revised in Stage 2.1 and 2.2.
 *
 * The second dock that floats above the main dock (D1): same Rosie material
 * and height, curved perfectly, four apps shown and horizontally scrollable
 * for more. Tapping the pocket button again (or anywhere else) closes it.
 *
 * Stage 2.1 fixes: the pocket is opaque so the hotseat cannot show through
 * it, it owns its area (taps inside it never reach the dock), the hotseat
 * icon band hides while it is open, the empty state is a centred icon +
 * text, the store is ordered and refresh() never wipes the seed on a
 * transient resolve failure, and drops resolve the app even when the drag
 * carries no target component.
 *
 * Stage 2.2 (D6/D10): this view is now the BASE for [RosiePocketView],
 * the pocket's new home as a sibling of [RosieDockView] in the DragLayer
 * (the old Hotseat parent is gone; the Hotseat survives only as a detached
 * shim that never displays this view). The pocket is EMPTY by default —
 * there is no seed any more — and the empty state sits on its own dark
 * scrim chip so the white text reads on the near-white light fill.
 * Drop attempts are logged (accept/reject + reason) on tag RosieDockPocket.
 *
 * Contents are an ordered list of apps in [DockPocketStore]. Drag an app
 * from the drawer onto the pocket (or onto the pocket button while it is
 * closed) to add it. Long-press an icon to drag it to a new spot;
 * long-press empty space in the pocket to show the remove badges.
 */
open class DockPocketView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : FrameLayout(context, attrs, defStyle),
    DropTarget {

    private val recyclerView = RecyclerView(context).apply {
        layoutManager = LinearLayoutManager(context, LinearLayoutManager.HORIZONTAL, false)
        overScrollMode = OVER_SCROLL_NEVER
        isHorizontalScrollBarEnabled = false
        isLongClickable = true
    }
    private val emptyView = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        isClickable = true
        // Stage 2.2: the empty state sits on its own dark scrim chip, so
        // the white icon + text read on the near-white light fill (white
        // on near-white was unreadable in Stage 2.1, R3). The chip is
        // wrap-content and centred; the pocket fill shows around it.
        background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.argb(0x66, 0x00, 0x00, 0x00))
            cornerRadius = dpToPx(16f)
        }
        val chipPaddingH = dpToPx(16f).toInt()
        val chipPaddingV = dpToPx(8f).toInt()
        setPadding(chipPaddingH, chipPaddingV, chipPaddingH, chipPaddingV)
        addView(
            ImageView(context).apply {
                setImageResource(R.drawable.ic_rosie_pocket)
                setColorFilter(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(
                    dpToPx(32f).toInt(),
                    dpToPx(32f).toInt(),
                ).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                    bottomMargin = dpToPx(4f).toInt()
                }
            },
        )
        addView(
            TextView(context).apply {
                text = context.getString(R.string.rosie_dock_pocket_empty)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                textSize = 14f
                // Stage 2.3-5: explicit WRAP_CONTENT params + single line.
                // In 2.2 this TextView had no layout params and the
                // pocket rendered only the first word ("Drag") although
                // the compiled string was the full text — the view was
                // measured narrow and the text wrapped/clipped. A single
                // line with wrap-content params measures the whole string
                // on one line by construction, so it cannot wrap away.
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply { gravity = Gravity.CENTER_HORIZONTAL }
                maxLines = 1
            },
        )
    }
    private val adapter = PocketAdapter()
    private val touchHelper = ItemTouchHelper(PocketTouchCallback())

    /** Whether the pocket is currently open. */
    var isOpen: Boolean = false
        private set

    private var editMode: Boolean = false
        set(value) {
            field = value
            adapter.editMode = value
            adapter.notifyDataSetChanged()
        }

    /** Last measured height, for the capsule background radius. */
    private var barHeightPx: Int = 0

    /** Whether the drag-highlight rim is currently shown. */
    private var highlighted: Boolean = false

    init {
        // The pocket owns its area: taps on its empty space are consumed
        // here and never fall through to the hotseat icons underneath.
        isClickable = true
        isFocusable = true
        refreshBackground()
        addView(
            recyclerView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        addView(
            emptyView,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
        recyclerView.adapter = adapter
        touchHelper.attachToRecyclerView(recyclerView)
        recyclerView.setOnLongClickListener {
            editMode = !editMode
            true
        }
        recyclerView.setOnClickListener {
            if (editMode) editMode = false
        }
        visibility = GONE
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h != barHeightPx) {
            barHeightPx = h
            refreshBackground()
        }
    }

    /** The capsule background: radius is half the bar height. */
    private fun refreshBackground() {
        val radius = if (barHeightPx > 0) barHeightPx / 2f else Float.NaN
        background = RosieDock.backgroundDrawable(context, highlighted, radius)
    }

    /** Width of one app cell; set by the parent dock when it lays out. */
    fun setCellWidth(px: Int) {
        adapter.cellWidthPx = px
    }

    /**
     * Re-reads the store and re-renders. Non-destructive: an app that fails
     * to resolve is kept in the store and simply not shown, unless its
     * package is proven uninstalled — a transient failure must never wipe
     * the seed or the user's list.
     */
    fun refresh() {
        // Stage 2.2 (D10): no seed — the pocket is empty by default and
        // holds only apps the user drags in.
        val components = DockPocketStore.getComponents(context)
        val items = components.mapNotNull { DockPocketStore.resolveAppInfo(context, it) }
        val pairs = items.mapNotNull { info -> info.componentName?.let { it to info } }
        val resolved = pairs.map { it.first }
        val resolvedItems = pairs.map { it.second }
        val unresolved = components - resolved.toSet()
        if (unresolved.isNotEmpty()) {
            val gone = unresolved.filter { DockPocketStore.isProvenUninstalled(context, it) }
            if (gone.isNotEmpty()) {
                Log.i(TAG, "Refresh: pruning proven-uninstalled pocket apps: $gone")
                DockPocketStore.setComponents(context, components - gone.toSet())
            } else {
                Log.w(TAG, "Refresh: ${unresolved.size} pocket apps did not resolve; keeping them")
            }
        }
        adapter.submit(resolved, resolvedItems)
        emptyView.visibility = if (resolvedItems.isEmpty()) VISIBLE else GONE
        recyclerView.visibility = if (resolvedItems.isEmpty()) GONE else VISIBLE
    }

    open fun open() {
        if (isOpen) return
        isOpen = true
        refresh()
        visibility = VISIBLE
        translationX = width.toFloat()
        alpha = 0f
        animate()
            .translationX(0f)
            .alpha(1f)
            .setDuration(RosieDock.POCKET_ANIM_DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    open fun close() {
        if (!isOpen) return
        isOpen = false
        editMode = false
        animate()
            .translationX(width.toFloat())
            .alpha(0f)
            .setDuration(RosieDock.POCKET_ANIM_DURATION_MS)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                visibility = GONE
                translationX = 0f
                alpha = 1f
            }
            .start()
    }

    fun toggle() {
        if (isOpen) close() else open()
    }

    // ---- DropTarget: drag an app from the drawer onto the open pocket ----

    override fun isDropEnabled(): Boolean = isOpen

    override fun acceptDrop(dragObject: DropTarget.DragObject): Boolean {
        // Any drop we can resolve is accepted here; a duplicate is reported
        // visibly in onDrop instead of failing silently. Every attempt is
        // logged (2.2-3) so a missed drop can be told apart from a
        // rejected one in logcat.
        val component = DockPocketStore.resolveDropComponent(context, dragObject.dragInfo)
        return if (component != null) {
            Log.i(TAG, "Drop: accepting $component")
            true
        } else {
            Log.w(TAG, "Drop: rejecting — no component resolves from ${dragObject.dragInfo}")
            false
        }
    }

    override fun onDragEnter(dragObject: DropTarget.DragObject) {
        Log.i(TAG, "Drop: drag entered pocket (${dragObject.dragInfo})")
        highlighted = true
        refreshBackground()
    }

    override fun onDragOver(dragObject: DropTarget.DragObject) = Unit

    override fun onDragExit(dragObject: DropTarget.DragObject) {
        highlighted = false
        refreshBackground()
    }

    override fun onDrop(dragObject: DropTarget.DragObject, options: DragOptions) {
        highlighted = false
        refreshBackground()
        val component = DockPocketStore.resolveDropComponent(context, dragObject.dragInfo)
        if (component == null) {
            Log.w(TAG, "Drop: cannot add — no component resolves from ${dragObject.dragInfo}")
            Toast.makeText(
                context,
                R.string.rosie_dock_pocket_cannot_add,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        if (!DockPocketStore.addComponent(context, component)) {
            Log.i(TAG, "Drop: $component already in the pocket")
            Toast.makeText(
                context,
                R.string.rosie_dock_pocket_already_added,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        Log.i(TAG, "Drop: added $component to the pocket")
        refresh()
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

    // ---- Reorder: long-press an icon to drag it to a new spot ----

    private inner class PocketTouchCallback : ItemTouchHelper.Callback() {
        override fun getMovementFlags(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
        ): Int = makeMovementFlags(
            ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT,
            0,
        )

        override fun onMove(
            recyclerView: RecyclerView,
            viewHolder: RecyclerView.ViewHolder,
            target: RecyclerView.ViewHolder,
        ): Boolean {
            adapter.moveItem(
                viewHolder.bindingAdapterPosition,
                target.bindingAdapterPosition,
            )
            return true
        }

        override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun isLongPressDragEnabled(): Boolean = true

        override fun isItemViewSwipeEnabled(): Boolean = false

        override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, viewHolder)
            DockPocketStore.setComponents(context, adapter.components)
        }
    }

    private inner class PocketAdapter : RecyclerView.Adapter<PocketViewHolder>() {
        var components: List<ComponentName> = emptyList()
            private set
        private var items: List<AppInfo> = emptyList()
        var editMode: Boolean = false
        var cellWidthPx: Int = 0

        fun submit(components: List<ComponentName>, items: List<AppInfo>) {
            this.components = components
            this.items = items
            notifyDataSetChanged()
        }

        fun moveItem(from: Int, to: Int) {
            if (from !in items.indices || to !in items.indices || from == to) return
            components = components.toMutableList().apply { add(to, removeAt(from)) }
            items = items.toMutableList().apply { add(to, removeAt(from)) }
            notifyItemMoved(from, to)
        }

        override fun getItemCount(): Int = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PocketViewHolder {
            val root = FrameLayout(context).apply {
                layoutParams = RecyclerView.LayoutParams(
                    cellWidthPx,
                    ViewGroup.LayoutParams.MATCH_PARENT,
                )
            }
            val iconSize = iconSizePx()
            val icon = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(iconSize, iconSize, Gravity.CENTER)
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            root.addView(icon)
            val badgeSize = dpToPx(24f).toInt()
            val badgeBg = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(0xCC, 0x00, 0x00, 0x00))
            }
            val remove = ImageView(context).apply {
                layoutParams = FrameLayout.LayoutParams(
                    badgeSize,
                    badgeSize,
                    Gravity.TOP or Gravity.END,
                ).apply { setMargins(0, dpToPx(4f).toInt(), dpToPx(4f).toInt(), 0) }
                setImageResource(R.drawable.ic_close)
                setColorFilter(Color.WHITE)
                background = badgeBg
                contentDescription =
                    context.getString(R.string.rosie_dock_pocket_remove)
                visibility = GONE
            }
            root.addView(remove)
            return PocketViewHolder(root, icon, remove)
        }

        override fun onBindViewHolder(holder: PocketViewHolder, position: Int) {
            val info = items[position]
            holder.icon.setImageDrawable(info.bitmap.newIcon(context))
            holder.icon.tag = info
            holder.icon.contentDescription = info.title
            holder.icon.setOnClickListener(ItemClickHandler.INSTANCE)
            holder.remove.visibility = if (editMode) VISIBLE else GONE
            holder.remove.setOnClickListener {
                val pos = holder.bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION && pos < components.size) {
                    DockPocketStore.removeComponent(context, components[pos])
                    refresh()
                }
            }
        }
    }

    private class PocketViewHolder(
        val root: FrameLayout,
        val icon: ImageView,
        val remove: ImageView,
    ) : RecyclerView.ViewHolder(root)

    private fun iconSizePx(): Int {
        val activityContext = context as? ActivityContext
        val size = activityContext?.deviceProfile?.iconSizePx ?: 0
        return if (size > 0) size else dpToPx(56f).toInt()
    }

    private fun dpToPx(dp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        dp,
        context.resources.displayMetrics,
    )

    companion object {
        private const val TAG = "RosieDockPocket"
    }
}
