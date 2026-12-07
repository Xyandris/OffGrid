package com.example.offgrid

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.emoji2.emojipicker.EmojiPickerView
import kotlin.math.roundToInt

/** Panel pełnego katalogu emoji, tworzony dopiero przy pierwszym otwarciu. */
internal class ChatEmojiPicker(
    private val activity: AppCompatActivity,
    private val input: EditText,
    private val button: ImageButton,
    private val panel: FrameLayout
) {
    private var picker: EmojiPickerView? = null
    private val backCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = hide()
    }

    init {
        activity.onBackPressedDispatcher.addCallback(activity, backCallback)
        ViewCompat.setAccessibilityPaneTitle(panel, activity.getString(R.string.chat_emoji_picker_title))
        button.setOnClickListener {
            if (panel.visibility == View.VISIBLE) {
                hide()
                input.requestFocus()
                WindowCompat.getInsetsController(activity.window, input)
                    .show(WindowInsetsCompat.Type.ime())
            } else {
                show()
            }
        }
        input.setOnClickListener { hide() }
        panel.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            if (panel.visibility == View.VISIBLE) updateSize()
        }
    }

    fun setEnabled(enabled: Boolean) {
        button.isEnabled = enabled
        button.alpha = if (enabled) 1f else 0.4f
        if (!enabled) hide()
    }

    private fun show() {
        if (!input.isEnabled || activity.isFinishing) return
        if (picker == null) {
            picker = EmojiPickerView(activity).also { view ->
                view.setOnEmojiPickedListener { insertEmoji(it.emoji) }
                panel.addView(view, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                ))
            }
        }
        input.requestFocus()
        WindowCompat.getInsetsController(activity.window, input)
            .hide(WindowInsetsCompat.Type.ime())
        updateSize()
        panel.visibility = View.VISIBLE
        backCallback.isEnabled = true
        button.setImageResource(R.drawable.ic_keyboard)
        button.contentDescription = activity.getString(R.string.chat_show_keyboard)
        button.isSelected = true
    }

    private fun hide() {
        val wasVisible = panel.visibility == View.VISIBLE
        panel.visibility = View.GONE
        backCallback.isEnabled = false
        button.setImageResource(R.drawable.ic_emoji)
        button.contentDescription = activity.getString(R.string.chat_show_emoji)
        button.isSelected = false
        if (wasVisible && input.isEnabled) input.requestFocus()
    }

    private fun updateSize() {
        val parent = panel.parent as? LinearLayout ?: return
        if (parent.height == 0) return
        val systemBottom = ViewCompat.getRootWindowInsets(parent)
            ?.getInsets(WindowInsetsCompat.Type.systemBars())?.bottom ?: 0
        var occupied = 0
        for (index in 0 until parent.childCount) {
            val child = parent.getChildAt(index)
            val params = child.layoutParams as? LinearLayout.LayoutParams ?: continue
            if (child == panel || child.visibility == View.GONE || params.weight > 0f) continue
            occupied += child.measuredHeight + params.topMargin + params.bottomMargin
        }
        val available = (parent.height - parent.paddingTop - systemBottom - occupied).coerceAtLeast(0)
        val height = minOf(dp(320), available)
        if (panel.layoutParams.height != height) {
            panel.layoutParams = panel.layoutParams.apply { this.height = height }
        }
        val columns = (parent.width / dp(48).coerceAtLeast(1)).coerceIn(6, 18)
        picker?.let { if (it.emojiGridColumns != columns) it.emojiGridColumns = columns }
    }

    /** Wstawia całą sekwencję Unicode przy kursorze albo zastępuje zaznaczony tekst. */
    private fun insertEmoji(emoji: String) {
        if (!input.isEnabled) return
        val text = input.text
        val first = input.selectionStart.takeIf { it >= 0 } ?: text.length
        val last = input.selectionEnd.takeIf { it >= 0 } ?: text.length
        val start = minOf(first, last).coerceIn(0, text.length)
        val end = maxOf(first, last).coerceIn(start, text.length)
        // Nie pozwalamy, aby LengthFilter obciął flagę, wariant skóry lub sekwencję ZWJ.
        if (text.length - (end - start) + emoji.length > ChatRepository.MAX_MESSAGE_LENGTH) {
            Toast.makeText(activity, R.string.chat_emoji_message_too_long, Toast.LENGTH_SHORT).show()
            return
        }
        text.replace(start, end, emoji)
        input.setSelection((start + emoji.length).coerceAtMost(input.length()))
    }

    private fun dp(value: Int): Int = (value * panel.resources.displayMetrics.density).roundToInt()
}
