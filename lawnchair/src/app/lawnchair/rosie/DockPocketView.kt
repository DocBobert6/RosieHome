package app.lawnchair.rosie

import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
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
 * Rosie Home Stage 2 — the Dock Pocket.
 *
 * The second dock that expands left from the right dock button, curved
 * perfectly over the main dock: same Rosie material, same height, four apps
 * shown and horizontally scrollable for more. Tap the pocket button again
 * (or anywhere else) to close it.
 *
 * Contents are an ordered list of apps in [DockPocketStore]. Drag an app
 * from the drawer onto the pocket (or onto the pocket button while it is
 * closed) to add it. Long-press an icon to drag it to a new spot;
 * long-press empty space in the pocket to show the remove badges.
 */
class DockPocketView @JvmOverloads constructor(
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
    private val emptyView = TextView(context).apply {
        text = context.getString(R.string.rosie_dock_pocket_empty)
        gravity = Gravity.CENTER
        setTextColor(Color.WHITE)
        textSize = 13f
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

    init {
        background = RosieDock.backgroundDrawable(context)
        addView(
            recyclerView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
        addView(
            emptyView,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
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

    /** Width of one app cell; set by the parent dock when it lays out. */
    fun setCellWidth(px: Int) {
        adapter.cellWidthPx = px
    }

    /** Re-reads the store and re-renders. Uninstalled apps drop out. */
    fun refresh() {
        DockPocketStore.seedIfNeeded(context)
        val components = DockPocketStore.getComponents(context)
        val items = components.mapNotNull { DockPocketStore.resolveAppInfo(context, it) }
        val pairs = items.mapNotNull { info -> info.componentName?.let { it to info } }
        val resolved = pairs.map { it.first }
        val resolvedItems = pairs.map { it.second }
        if (resolved.size != components.size) {
            DockPocketStore.setComponents(context, resolved)
        }
        adapter.submit(resolved, resolvedItems)
        emptyView.visibility = if (resolvedItems.isEmpty()) VISIBLE else GONE
        recyclerView.visibility = if (resolvedItems.isEmpty()) GONE else VISIBLE
    }

    fun open() {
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

    fun close() {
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
        val component = dragObject.dragInfo?.targetComponent ?: return false
        return !DockPocketStore.getComponents(context).contains(component)
    }

    override fun onDragEnter(dragObject: DropTarget.DragObject) {
        background = RosieDock.backgroundDrawable(context, highlighted = true)
    }

    override fun onDragOver(dragObject: DropTarget.DragObject) = Unit

    override fun onDragExit(dragObject: DropTarget.DragObject) {
        background = RosieDock.backgroundDrawable(context)
    }

    override fun onDrop(dragObject: DropTarget.DragObject, options: DragOptions) {
        val component = dragObject.dragInfo?.targetComponent ?: return
        background = RosieDock.backgroundDrawable(context)
        if (DockPocketStore.addComponent(context, component)) refresh()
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
}
