package app.lawnchair.smartspace

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import com.android.launcher3.InvariantDeviceProfile
import com.android.launcher3.R

class SmartspaceViewContainer @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    private val previewMode: Boolean = false,
) : FrameLayout(context, attrs) {

    private val smartspaceView: View

    init {
        val inflater = LayoutInflater.from(context)
        smartspaceView = inflater.inflate(R.layout.smartspace_enhanced, this, false) as BcSmartspaceView
        smartspaceView.previewMode = previewMode
        val dp = InvariantDeviceProfile.INSTANCE.get(context).getDeviceProfile(context)
        val leftPadding = dp.widgetPadding.left
        val rightPadding = dp.widgetPadding.right
        smartspaceView.setPadding(leftPadding, top, rightPadding, bottom)
        addView(smartspaceView)
    }
}
