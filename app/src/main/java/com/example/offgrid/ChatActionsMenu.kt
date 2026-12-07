package com.example.offgrid

import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.PopupWindow
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import kotlin.math.roundToInt

/** Menu zakotwiczone przy hamburgerze po lewej stronie pola wiadomości. */
internal class ChatActionsMenu(private val anchor: ImageButton, private val onShare: () -> Unit) {
    private var popup: PopupWindow? = null

    init {
        anchor.setOnClickListener {
            if (popup?.isShowing == true) dismiss() else show()
        }
    }

    fun setEnabled(enabled: Boolean) {
        anchor.isEnabled = enabled
        anchor.alpha = if (enabled) 1f else 0.4f
        if (!enabled) dismiss()
    }

    fun dismiss() {
        popup?.dismiss()
    }

    private fun show() {
        if (!anchor.isEnabled || !anchor.isAttachedToWindow) return
        val context = anchor.context
        val density = context.resources.displayMetrics.density
        val content = LayoutInflater.from(context).inflate(R.layout.popup_chat_actions, null)
        ViewCompat.setAccessibilityPaneTitle(content, context.getString(R.string.chat_actions_open))
        val maxWidth = (context.resources.displayMetrics.widthPixels - 32 * density).roundToInt()
        content.measure(View.MeasureSpec.makeMeasureSpec(maxWidth, View.MeasureSpec.AT_MOST),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val window = PopupWindow(content, content.measuredWidth, ViewGroup.LayoutParams.WRAP_CONTENT, true)
        window.setBackgroundDrawable(ContextCompat.getDrawable(context, R.drawable.bg_field))
        window.elevation = 8 * density
        window.isOutsideTouchable = true
        window.inputMethodMode = PopupWindow.INPUT_METHOD_NOT_NEEDED
        window.animationStyle = R.style.Animation_OffGrid_Popup
        window.setOnDismissListener {
            popup = null
            anchor.isSelected = false
            anchor.contentDescription = context.getString(R.string.chat_actions_open)
        }
        content.findViewById<View>(R.id.share_location).setOnClickListener {
            window.dismiss()
            onShare()
        }
        popup = window
        anchor.isSelected = true
        anchor.contentDescription = context.getString(R.string.chat_actions_close)
        window.showAsDropDown(anchor, 0, -anchor.height - content.measuredHeight, Gravity.START)
    }
}
