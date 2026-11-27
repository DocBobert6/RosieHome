package app.lawnchair.rosie

import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.android.launcher3.R

/**
 * Rosie Home Stage 2 — the Rosie dock material.
 *
 * A single middle-ground material (Rosie light / Dark Rosie dark): frosted
 * legible centre, gentle rim-only refraction, one soft mostly-static
 * specular. The dock is a fixed curved bar; the Dock Pocket uses the exact
 * same material and height so it reads as a second dock over the first.
 */
object RosieDock {

    /** Corner radius of the curved dock bar. */
    const val CORNER_RADIUS_DP = 28f

    /** Horizontal inset of the dock bar from the screen edges. */
    const val INSET_HORIZONTAL_DP = 16

    /** Vertical inset of the dock bar. */
    const val INSET_VERTICAL_DP = 4

    /** Rim (stroke) width. */
    const val RIM_WIDTH_DP = 1.5f

    /** How many pocket apps are shown at once; the strip scrolls past that. */
    const val POCKET_VISIBLE_COUNT = 4

    /** Open/close animation length, ms. Restrained spring motion. */
    const val POCKET_ANIM_DURATION_MS = 250L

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
     * The frosted dock background: translucent fill, thin light rim, large
     * corner radius. [highlighted] swaps the rim for the blue accent (used
     * while a drag hovers the Dock Pocket).
     */
    @JvmOverloads
    fun backgroundDrawable(context: Context, highlighted: Boolean = false): Drawable {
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
        drawable.cornerRadius = dpToPx(context, CORNER_RADIUS_DP)
        return drawable
    }

    fun horizontalInsetPx(context: Context): Int = dpToPx(context, INSET_HORIZONTAL_DP.toFloat()).toInt()

    fun verticalInsetPx(context: Context): Int = dpToPx(context, INSET_VERTICAL_DP.toFloat()).toInt()

    fun cornerRadiusPx(context: Context): Float = dpToPx(context, CORNER_RADIUS_DP)
}
