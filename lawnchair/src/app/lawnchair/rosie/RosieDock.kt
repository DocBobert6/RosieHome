package app.lawnchair.rosie

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.android.launcher3.R

/**
 * Rosie Home Stage 2 — the Rosie dock material, revised in Stage 2.1 and
 * rebuilt in Stage 2.2.
 *
 * A single middle-ground material (Rosie light / Dark Rosie dark): frosted
 * legible centre, gentle rim-only refraction, one soft mostly-static
 * specular. The dock is a fixed curved bar — a full capsule, radius half
 * the bar height — and the Dock Pocket uses the exact same material and
 * height so it reads as a second dock floating above the first.
 *
 * Stage 2.2 (D6): the dock is no longer Lawnchair's Hotseat. [RosieDockView]
 * is Rosie's own ViewGroup in the DragLayer and the Hotseat survives only
 * as a zero-size detached shim for Launcher.getHotseat() callers. The bar
 * measures itself — icon + 2× [BAR_VERTICAL_PADDING_DP] — and never reads
 * DeviceProfile.hotseatBarSizePx, which is what made Stage 2/2.1 a slab.
 *
 * Real backdrop blur (Haze in Compose, RenderEffect/AGSL on Views) is the
 * Rosie-material stage's work; until it lands, the fill is deliberately
 * near-opaque (the plan's Tier 3 fallback) so the bar reads as a solid
 * frosted bar instead of a grey wash over the wallpaper.
 */
object RosieDock {

    /**
     * Fallback corner radius, used only before a bar has been measured.
     * Once laid out, every Rosie bar is a capsule: radius = half its height.
     */
    const val CORNER_RADIUS_DP = 28f

    /** Horizontal inset of the dock bar from the screen edges. */
    const val INSET_HORIZONTAL_DP = 16

    /**
     * Vertical padding inside the dock bar, each side. Stage 2.2: the bar
     * height is the app icon + 2× this padding — about 1.2× the icon on
     * Robert's phone (56 dp icon + 12 dp = ~1.21×) — matching the lab mock's
     * tight bar. This constant is the single source of truth: [RosieDockView]
     * measures from it, and DeviceProfile reserves exactly this height for
     * the workspace's bottom padding via hotseatBarSizePx.
     */
    const val BAR_VERTICAL_PADDING_DP = 6f

    /** Vertical inset of the dock bar around the icon band (Stage 2/2.1). */
    const val INSET_VERTICAL_DP = 4

    /** Gap between the Dock Pocket's bottom edge and the dock bar's top. */
    const val POCKET_GAP_DP = 8

    /** Rim (stroke) width. */
    const val RIM_WIDTH_DP = 1.5f

    /** How many pocket apps are shown at once; the strip scrolls past that. */
    const val POCKET_VISIBLE_COUNT = 4

    /** Open/close animation length, ms. Restrained spring motion. */
    const val POCKET_ANIM_DURATION_MS = 250L

    /** Glyph size for the All Apps / Pocket slots, dp. */
    const val SLOT_GLYPH_DP = 32f

    /** Label size under the All Apps / Pocket slots, sp. */
    const val SLOT_LABEL_SP = 11f

    /** Handset glyph size inside the Phone pill, dp. */
    const val PHONE_GLYPH_DP = 28f

    /** Label size inside the Phone pill, sp. */
    const val PHONE_LABEL_SP = 14f

    /** Inset of the Phone pill from the dock bar's top/bottom edge, dp. */
    const val PHONE_PILL_INSET_DP = 4f

    /** Gap between the handset glyph and the "Phone" label, dp. */
    const val PHONE_PILL_GAP_DP = 8f

    /** Horizontal padding inside the Phone pill, each side, dp. */
    const val PHONE_PILL_SIDE_PADDING_DP = 18f

    /**
     * The Rosie dock bar height for an app icon of [iconSizePx]: icon +
     * 2× [BAR_VERTICAL_PADDING_DP]. Used by [RosieDockView], [RosiePocketView]
     * and DeviceProfile alike, so the bar, the pocket and the workspace's
     * bottom reservation always agree.
     */
    fun barHeightPx(context: Context, iconSizePx: Int): Int = iconSizePx + 2 * dpToPx(context, BAR_VERTICAL_PADDING_DP).toInt()

    fun isNightMode(context: Context): Boolean = context.resources.configuration.uiMode and
        Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Sense 4+ blue accent. */
    fun accentColor(context: Context): Int = ContextCompat.getColor(context, R.color.rosie_accent_blue)

    private fun dpToPx(context: Context, dp: Float): Float = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        dp,
        context.resources.displayMetrics,
    )

    /**
     * The frosted dock background: near-opaque fill, thin light rim.
     * [cornerRadiusPx] is the capsule radius — half the bar's height — and
     * is supplied by the parent once the bar is measured; before that the
     * fallback radius is used. [highlighted] swaps the rim for the blue
     * accent (used while a drag hovers the Dock Pocket).
     */
    @JvmOverloads
    fun backgroundDrawable(
        context: Context,
        highlighted: Boolean = false,
        cornerRadiusPx: Float = Float.NaN,
    ): GradientDrawable {
        val night = isNightMode(context)
        val fillRes = if (night) R.color.rosie_dock_fill_dark else R.color.rosie_dock_fill_light
        val rimRes = if (night) R.color.rosie_dock_rim_dark else R.color.rosie_dock_rim_light
        val drawable = GradientDrawable()
        drawable.setColor(ContextCompat.getColor(context, fillRes))
        val rimColor = if (highlighted) {
            accentColor(context)
        } else {
            ContextCompat.getColor(context, rimRes)
        }
        drawable.setStroke(dpToPx(context, RIM_WIDTH_DP).toInt(), rimColor)
        drawable.cornerRadius = if (cornerRadiusPx.isNaN()) {
            dpToPx(context, CORNER_RADIUS_DP)
        } else {
            cornerRadiusPx
        }
        return drawable
    }

    /**
     * The frosted circular disc behind a fixed dock chrome button (All Apps
     * / Dock Pocket), so the button is a complete icon even if a model icon
     * sits underneath it. Same Rosie material as the dock bar.
     */
    fun chromeDiscDrawable(context: Context): GradientDrawable {
        val night = isNightMode(context)
        val fillRes = if (night) R.color.rosie_dock_fill_dark else R.color.rosie_dock_fill_light
        val rimRes = if (night) R.color.rosie_dock_rim_dark else R.color.rosie_dock_rim_light
        return GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(ContextCompat.getColor(context, fillRes))
            setStroke(dpToPx(context, RIM_WIDTH_DP).toInt(), ContextCompat.getColor(context, rimRes))
        }
    }

    fun horizontalInsetPx(context: Context): Int = dpToPx(context, INSET_HORIZONTAL_DP.toFloat()).toInt()

    fun verticalInsetPx(context: Context): Int = dpToPx(context, INSET_VERTICAL_DP.toFloat()).toInt()

    fun pocketGapPx(context: Context): Int = dpToPx(context, POCKET_GAP_DP.toFloat()).toInt()

    fun cornerRadiusPx(context: Context): Float = dpToPx(context, CORNER_RADIUS_DP)

    /**
     * The Phone pill inside the dock bar (Stage 2.2, D7): the plan's
     * phone-slot treatment — translucent white fill, thin white border,
     * full capsule. The same treatment in light and dark mode; the bar
     * underneath is near-opaque in both, so the pill reads as a lighter
     * capsule inside it. The caller sets the corner radius once the pill
     * is measured (pill height / 2).
     */
    fun phonePillDrawable(context: Context): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            // Plan artifact: background rgba(255,255,255,.16), border
            // 1px rgba(255,255,255,.35).
            setColor(Color.argb(0x29, 0xFF, 0xFF, 0xFF))
            setStroke(
                dpToPx(context, 1f).toInt().coerceAtLeast(1),
                Color.argb(0x59, 0xFF, 0xFF, 0xFF),
            )
        }
    }
}
