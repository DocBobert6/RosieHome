package app.lawnchair.rosie

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Process
import android.telecom.TelecomManager
import android.util.AttributeSet
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.View.MeasureSpec
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.android.launcher3.AbstractFloatingView
import com.android.launcher3.DropTarget
import com.android.launcher3.Insettable
import com.android.launcher3.Launcher
import com.android.launcher3.LauncherState
import com.android.launcher3.R
import com.android.launcher3.Utilities
import com.android.launcher3.dragndrop.DragController
import com.android.launcher3.dragndrop.DragOptions
import com.android.launcher3.statemanager.StateManager
import com.android.launcher3.views.ActivityContext

/**
 * Rosie Home Stage 2.2 — Rosie's own dock (D6 rebuild).
 *
 * Lawnchair's Hotseat is gone from the launcher layout; this ViewGroup is
 * its replacement, a direct child of the DragLayer above the navigation
 * bar. It measures itself — bar height is the app icon + 2×
 * [RosieDock.BAR_VERTICAL_PADDING_DP] (about 1.2× the icon, as in the lab
 * mock) — and never reads DeviceProfile.hotseatBarSizePx. That is the
 * whole point of the rebuild: Stage 2 and 2.1 both patched the Hotseat's
 * height formula and both shipped a 2.1× slab, because the formula hid a
 * QSB-separation term and a bottom-space term. There is no formula here
 * to misread.
 *
 * The three slots are fixed chrome, owned by the dock — never model
 * items, never predictions, never DB ranks (the mock's lesson from §6.2):
 * All Apps left, Phone centre in its own inner pill, Dock Pocket right
 * (D5). The layout follows the lab mock and the plan artifact: the outer
 * slots are a glyph over a label, the Phone pill is a lighter capsule
 * holding a white handset + "Phone" on one line.
 *
 * The dock also owns the wiring the Hotseat used to own: it finds the
 * [RosiePocketView] sibling, wires the pocket button, re-registers the
 * pocket + button as drop targets on EVERY drag start (2.2-3 — the
 * one-time re-registration at open time was R4), closes the pocket the
 * moment the launcher leaves the home state (so the workspace shrink
 * never fights an overview/drawer transition), and lifts the page
 * indicator above the dock (2.2-7).
 *
 * Real backdrop blur is NOT in this stage (plan Tier 3 near-opaque fill);
 * the material stage layers the frost on this geometry afterwards.
 */
class RosieDockView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyle: Int = 0,
) : FrameLayout(context, attrs, defStyle),
    Insettable {

    private val allAppsSlot: LinearLayout
    private val pocketSlot: LinearLayout
    private val pocketButton: DockPocketButton
    private val phonePill: LinearLayout
    private val phonePillDrawable: GradientDrawable

    /** Bottom system inset (navigation bar), from [setInsets]. */
    private var insetsBottom: Int = 0

    /** Last bottom margin applied to the page indicator, to avoid loops. */
    private var lastIndicatorMargin: Int = -1

    private var pocketView: RosiePocketView? = null
    private var dragListener: DragController.DragListener? = null
    private var stateListener: StateManager.StateListener<LauncherState>? = null

    /** The dialer activity resolved at runtime (D7); null until resolved. */
    private var phoneComponent: ComponentName? = null
    private var phoneResolved: Boolean = false

    init {
        // Taps on the bar itself (not on a slot) reach onTouchEvent, so an
        // open pocket can be dismissed by tapping the dock.
        isClickable = true

        allAppsSlot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_apps)
                    // R10: the drawable's own tint was black (#000000) in
                    // the #8 APK although the source claimed white. The
                    // tint is fixed in the drawable, and the white filter
                    // here makes the glyph white regardless of it.
                    setColorFilter(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(
                        dpToPx(RosieDock.SLOT_GLYPH_DP).toInt(),
                        dpToPx(RosieDock.SLOT_GLYPH_DP).toInt(),
                    ).apply { gravity = Gravity.CENTER_HORIZONTAL }
                    scaleType = ImageView.ScaleType.FIT_CENTER
                },
            )
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.rosie_dock_all_apps_label)
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, RosieDock.SLOT_LABEL_SP)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        topMargin = dpToPx(2f).toInt()
                    }
                },
            )
            contentDescription = context.getString(R.string.rosie_dock_all_apps_label)
            setOnClickListener { openAllApps() }
        }
        // Stage 2.3-1: explicit WRAP_CONTENT params. FrameLayout's default
        // params are MATCH_PARENT, so all three slots measured full-width
        // in 2.2 and the horizontal Phone pill laid its children from the
        // bar's left edge — on top of All Apps — with the pill background
        // spanning the whole bar. WRAP_CONTENT makes each slot measure to
        // its content, so onLayout can centre it for real.
        addView(
            allAppsSlot,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        phonePillDrawable = RosieDock.phonePillDrawable(context)
        phonePill = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = phonePillDrawable
            addView(
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_phone)
                    setColorFilter(Color.WHITE)
                    layoutParams = LinearLayout.LayoutParams(
                        dpToPx(RosieDock.PHONE_GLYPH_DP).toInt(),
                        dpToPx(RosieDock.PHONE_GLYPH_DP).toInt(),
                    )
                    scaleType = ImageView.ScaleType.FIT_CENTER
                },
            )
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.rosie_dock_phone_label)
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, RosieDock.PHONE_LABEL_SP)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        marginStart = dpToPx(RosieDock.PHONE_PILL_GAP_DP).toInt()
                    }
                },
            )
            val sidePadding = dpToPx(RosieDock.PHONE_PILL_SIDE_PADDING_DP).toInt()
            setPadding(sidePadding, 0, sidePadding, 0)
            contentDescription = context.getString(R.string.rosie_dock_phone_label)
            setOnClickListener { launchPhone() }
        }
        // Stage 2.3-1: see allAppsSlot — the pill must measure to its
        // content (handset + "Phone" + padding) so pillLeft centres it.
        addView(
            phonePill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )

        pocketButton = DockPocketButton(context).apply {
            // The lab mock has no discs: the slot is glyph + label straight
            // on the bar. The button keeps its drop-target behaviour.
            setDiscVisible(false)
            layoutParams = LinearLayout.LayoutParams(
                dpToPx(RosieDock.SLOT_GLYPH_DP).toInt(),
                dpToPx(RosieDock.SLOT_GLYPH_DP).toInt(),
            ).apply { gravity = Gravity.CENTER_HORIZONTAL }
        }
        pocketSlot = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            addView(pocketButton)
            addView(
                TextView(context).apply {
                    text = context.getString(R.string.rosie_dock_pocket_short_label)
                    gravity = Gravity.CENTER
                    setTextColor(Color.WHITE)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, RosieDock.SLOT_LABEL_SP)
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        topMargin = dpToPx(2f).toInt()
                    }
                },
            )
            contentDescription = context.getString(R.string.rosie_dock_pocket_label)
        }
        // Stage 2.3-1: see allAppsSlot.
        addView(
            pocketSlot,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ),
        )
        pocketButton.setOnClickListener { togglePocket() }
    }

    // ---- Sizing: the bar is the icon + 2× padding, measured by itself ----

    private fun iconSizePx(): Int {
        val activityContext = context as? ActivityContext
        val size = activityContext?.deviceProfile?.iconSizePx ?: 0
        return if (size > 0) size else dpToPx(56f).toInt()
    }

    private fun barHeightPx(): Int = RosieDock.barHeightPx(context, iconSizePx())

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val barHeight = barHeightPx()
        // The Phone pill is the bar minus a small inset top and bottom, so
        // it reads as an inner pill (lab mock).
        val pillHeight = barHeight -
            2 * dpToPx(RosieDock.PHONE_PILL_INSET_DP).toInt()
        if (phonePill.layoutParams.height != pillHeight) {
            phonePill.layoutParams.height = pillHeight
        }
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(barHeight, MeasureSpec.EXACTLY),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (h > 0) {
            // Full capsule: radius is half the bar height.
            background = RosieDock.backgroundDrawable(context, false, h / 2f)
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val width = r - l
        val height = b - t
        val isRtl = Utilities.isRtl(resources)
        val third = width / 3
        // All Apps on the start side, Pocket on the end side, Phone centre.
        val allAppsCenterX = if (isRtl) width - third / 2 else third / 2
        val pocketCenterX = if (isRtl) third / 2 else width - third / 2
        layoutCentered(allAppsSlot, allAppsCenterX, height)
        layoutCentered(pocketSlot, pocketCenterX, height)
        val pillWidth = phonePill.measuredWidth
        val pillHeight = phonePill.measuredHeight
        val pillLeft = (width - pillWidth) / 2
        val pillTop = (height - pillHeight) / 2
        phonePill.layout(pillLeft, pillTop, pillLeft + pillWidth, pillTop + pillHeight)
        phonePillDrawable.cornerRadius = pillHeight / 2f
    }

    private fun layoutCentered(child: View, centerX: Int, height: Int) {
        val childWidth = child.measuredWidth
        val childHeight = child.measuredHeight
        val left = centerX - childWidth / 2
        val top = (height - childHeight) / 2
        child.layout(left, top, left + childWidth, top + childHeight)
    }

    // ---- Insets: sit above the navigation bar; lift the indicator ----

    override fun setInsets(insets: Rect) {
        insetsBottom = insets.bottom
        val lp = layoutParams as? FrameLayout.LayoutParams
        if (lp != null && lp.bottomMargin != insets.bottom) {
            lp.bottomMargin = insets.bottom
            layoutParams = lp
        }
        updatePageIndicatorMargin()
    }

    /**
     * Page indicator re-hosted above the dock (2.2-7): its bottom margin
     * is nav bar + dock height + gap, so the dots sit just above the bar
     * as in the lab mock (7 dots when Stage 3 lands; 3 now). Assigned
     * absolutely, so an inset change can never double-count it.
     */
    private fun updatePageIndicatorMargin() {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        } ?: return
        val indicator = launcher.dragLayer.findViewById<View>(R.id.page_indicator)
            ?: return
        val margin = insetsBottom + barHeightPx() + RosieDock.pocketGapPx(context)
        if (margin == lastIndicatorMargin) return
        val lp = indicator.layoutParams as? FrameLayout.LayoutParams ?: return
        if (lp.bottomMargin != margin) {
            lp.bottomMargin = margin
            indicator.layoutParams = lp
        }
        lastIndicatorMargin = margin
        Log.i(TAG, "Page indicator lifted above the dock (bottomMargin=$margin)")
    }

    // ---- Wiring: pocket, drop targets, state ----

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        } ?: return
        pocketView = (parent as? ViewGroup)?.findViewById(R.id.rosie_pocket)
            as? RosiePocketView
        pocketView?.let { pocket ->
            pocketButton.setPocketController(
                object : DockPocketButton.PocketController {
                    override fun togglePocket() {
                        togglePocket()
                    }

                    override fun openPocket() {
                        openPocket()
                    }

                    override fun addToPocket(component: ComponentName) {
                        DockPocketStore.addComponent(context, component)
                        pocket.refresh()
                        openPocket()
                    }

                    override fun isPocketOpen(): Boolean = pocket.isOpen
                },
            )
        }
        // The pocket registers itself; the button is ours.
        launcher.dragController.addDropTarget(pocketButton)
        // 2.2-3: re-register the pocket + button last on EVERY drag start.
        // findDropTarget checks in reverse add order, and any later
        // registration (drawer, folder, another target) silently unseats a
        // one-time registration — that was R4.
        dragListener = object : DragController.DragListener {
            override fun onDragStart(
                dragObject: DropTarget.DragObject,
                options: DragOptions,
            ) {
                val dc = launcher.dragController
                pocketView?.let { pocket ->
                    dc.removeDropTarget(pocket)
                    dc.addDropTarget(pocket)
                }
                dc.removeDropTarget(pocketButton)
                dc.addDropTarget(pocketButton)
                Log.i(
                    TAG,
                    "Drag start: re-registered pocket (open=${pocketView?.isOpen}) " +
                        "and pocket button as drop targets",
                )
            }

            override fun onDragEnd() = Unit
        }.also { launcher.dragController.addDragListener(it) }
        // Close the pocket the moment the launcher leaves the home state,
        // so the workspace shrink never fights an overview/drawer/edit
        // transition's own workspace animation. The scale is restored
        // instantly, not animated, for the same reason.
        // Stage 2.3-2: a drag leaves NORMAL for SPRING_LOADED — the
        // pocket must stay OPEN for the whole drag. In 2.2 this listener
        // closed it at drag start, and DockPocketView.isDropEnabled()
        // returns isOpen, so the closed pocket was not a drop target at
        // all and every drop fell through to the workspace. Close only
        // when leaving home for overview / drawer / edit.
        stateListener = object : StateManager.StateListener<LauncherState> {
            override fun onStateTransitionStart(toState: LauncherState) {
                if (toState != LauncherState.NORMAL &&
                    toState != LauncherState.SPRING_LOADED
                ) {
                    closePocket(animate = false)
                }
            }
        }.also { launcher.stateManager.addStateListener(it) }
        resolvePhone()
        updatePageIndicatorMargin()
    }

    override fun onDetachedFromWindow() {
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        }
        if (launcher != null) {
            launcher.dragController.removeDropTarget(pocketButton)
            dragListener?.let { launcher.dragController.removeDragListener(it) }
            stateListener?.let { launcher.stateManager.removeStateListener(it) }
        }
        dragListener = null
        stateListener = null
        pocketView = null
        super.onDetachedFromWindow()
    }

    // ---- Slots ----

    /** Opens the app drawer; the pocket closes first. */
    private fun openAllApps() {
        closePocket(animate = false)
        val launcher = try {
            Launcher.getLauncher(context)
        } catch (_: Exception) {
            null
        } ?: return
        AbstractFloatingView.closeAllOpenViews(launcher)
        launcher.stateManager.goToState(LauncherState.ALL_APPS, true)
    }

    fun openPocket() {
        pocketView?.open()
    }

    fun closePocket(animate: Boolean = true) {
        pocketView?.close(animate)
    }

    fun togglePocket() {
        pocketView?.let { if (it.isOpen) closePocket() else openPocket() }
    }

    /**
     * Taps on the bar itself (not on a slot — those reach the slots)
     * dismiss an open pocket, the Stage 2 behaviour. When the pocket is
     * closed the touch is not consumed, so swipes starting on the bar
     * still reach the workspace / drag layer.
     */
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (pocketView?.isOpen == true) {
            if (event.action == MotionEvent.ACTION_DOWN) {
                closePocket()
            }
            return true
        }
        return false
    }

    // ---- Phone (D7): fixed chrome, resolved at runtime via LauncherApps ----

    /**
     * Resolves the dialer once, at runtime, via LauncherApps — never a
     * model item, never a prediction, never a DB rank. The default dialer
     * package first (no query needed); the dial intent second. Logged
     * either way; a missing dialer leaves the pill visible and tapping
     * it opens the dial intent instead.
     */
    private fun resolvePhone() {
        if (phoneResolved) return
        phoneResolved = true
        val user = Process.myUserHandle()
        var pkg: String? = try {
            context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } catch (_: Exception) {
            null
        }
        if (pkg == null) {
            pkg = try {
                context.packageManager.queryIntentActivities(
                    Intent(Intent.ACTION_DIAL),
                    0,
                ).firstOrNull()?.activityInfo?.packageName
            } catch (_: Exception) {
                null
            }
        }
        val launcherApps = context.getSystemService(LauncherApps::class.java)
        val component = if (pkg != null && launcherApps != null) {
            try {
                launcherApps.getActivityList(pkg, user).firstOrNull()?.componentName
            } catch (_: Exception) {
                null
            }
        } else {
            null
        }
        phoneComponent = component
        if (component != null) {
            Log.i(TAG, "Phone resolved to $component")
        } else {
            Log.w(TAG, "Phone: no dialer activity resolved; pill opens the dial intent")
        }
    }

    private fun launchPhone() {
        val component = phoneComponent
        if (component != null) {
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setComponent(component)
                .addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED,
                )
            try {
                context.startActivity(intent)
                return
            } catch (e: Exception) {
                Log.w(TAG, "Phone: launch of $component failed, trying dial intent", e)
            }
        }
        launchDialIntent()
    }

    private fun launchDialIntent() {
        try {
            context.startActivity(
                Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        } catch (e: Exception) {
            Log.w(TAG, "Phone: dial intent failed", e)
        }
    }

    private fun dpToPx(dp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        dp,
        context.resources.displayMetrics,
    )

    companion object {
        private const val TAG = "RosieDock"
    }
}
