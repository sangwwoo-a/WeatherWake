package com.devkorea1m.weatherwake

import android.content.Context
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.core.view.isVisible
import com.devkorea1m.weatherwake.databinding.DialogPaperBinding
import com.google.android.material.button.MaterialButton
import kotlin.math.min

/**
 * 안내창 버튼.
 *
 * @param primary   검은 버튼. 아니면 주황 테두리 버튼
 * @param keepsOpen 눌러도 창을 닫지 않는다
 */
class DialogButton(
    @StringRes val text: Int,
    val primary: Boolean = false,
    val keepsOpen: Boolean = false,
    val onClick: () -> Unit = {},
)

/**
 * 종이 모양 안내창을 띄운다. 앱의 모든 안내창은 이것을 쓴다.
 *
 * @param content    [message] 대신 보여 줄 내용
 * @param sideBySide 버튼을 옆으로 나란히 둔다. 글자가 짧은 두 버튼에만 쓴다.
 */
fun Context.showPaperDialog(
    title: CharSequence,
    message: CharSequence? = null,
    content: android.view.View? = null,
    cancelable: Boolean = true,
    sideBySide: Boolean = false,
    buttons: List<DialogButton>,
): AlertDialog {
    val b = DialogPaperBinding.inflate(LayoutInflater.from(this))
    b.tvDialogTitle.text = title
    b.tvDialogMessage.text = message
    b.dialogBody.isVisible = message != null || content != null
    if (content != null) {
        b.dialogContent.removeAllViews()
        b.dialogContent.addView(content)
    }

    val dialog = AlertDialog.Builder(this).setView(b.root).setCancelable(cancelable).create()

    val density = resources.displayMetrics.density
    b.dialogButtons.orientation = if (sideBySide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
    buttons.forEachIndexed { i, button ->
        val style = if (button.primary) R.layout.button_primary else R.layout.button_outlined
        val view = LayoutInflater.from(this).inflate(style, b.dialogButtons, false) as MaterialButton
        view.setText(button.text)
        view.setOnClickListener {
            if (!button.keepsOpen) dialog.dismiss()
            button.onClick()
        }
        val gap = if (i == 0) 0 else (10 * density).toInt()
        b.dialogButtons.addView(view, if (sideBySide) {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { marginStart = gap }
        } else {
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = gap }
        })
    }

    dialog.window?.setBackgroundDrawableResource(R.drawable.bg_dialog)
    dialog.show()
    // 기본 너비는 글자 길이에 따라 들쭉날쭉하다. 휴대폰에서는 화면 너비, 넓은 화면에서는 460dp 로 맞춘다.
    dialog.window?.setLayout(
        min(resources.displayMetrics.widthPixels, (460 * density).toInt()),
        WindowManager.LayoutParams.WRAP_CONTENT,
    )
    return dialog
}
