package com.devkorea1m.weatherwake

import android.app.Activity
import android.graphics.drawable.GradientDrawable
import android.view.ContextThemeWrapper
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import com.devkorea1m.weatherwake.databinding.ItemPaperStyleBinding

/** 화면 색상을 고르는 창. 누르면 바로 바뀐다. */
fun Activity.showPaperStylePicker() {
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    var dialog: AlertDialog? = null
    val current = PaperStyle.saved(this)
    for (style in PaperStyle.entries) {
        val b = ItemPaperStyleBinding.inflate(layoutInflater, list, true)
        val sample = ContextThemeWrapper(style.contextOf(this), R.style.Theme_WeatherWake)
        // 그림마다 제 바탕을 깔아야 어두운 색에서도 연필 그림이 보인다.
        b.ivSample.background = GradientDrawable().apply {
            setColor(sample.getColor(R.color.paper))
            cornerRadius = 12 * resources.displayMetrics.density
        }
        b.ivSample.setImageDrawable(ContextCompat.getDrawable(sample, R.drawable.weather_rain))
        b.tvStyleName.setText(
            when (style) {
                PaperStyle.COLOR  -> R.string.paper_style_color
                PaperStyle.PENCIL -> R.string.paper_style_pencil
                PaperStyle.DARK   -> R.string.paper_style_dark
            }
        )
        b.tvStyleName.typeface = ResourcesCompat.getFont(sample, R.font.text_bold)
        b.root.isSelected = style == current
        b.root.setOnClickListener {
            dialog?.dismiss()   // 화면을 다시 만들기 전에 닫는다
            if (style != current) {
                style.save(this)
                style.applyTo(this)
            }
        }
    }
    dialog = showPaperDialog(
        title = getString(R.string.menu_paper_style),
        content = list,
        buttons = listOf(DialogButton(R.string.action_cancel)),
    )
}
