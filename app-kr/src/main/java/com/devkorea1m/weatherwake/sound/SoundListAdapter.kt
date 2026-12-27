package com.devkorea1m.weatherwake.sound

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.res.ResourcesCompat
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.devkorea1m.weatherwake.PaperLine
import com.devkorea1m.weatherwake.R
import com.devkorea1m.weatherwake.databinding.ItemSoundBinding

/** 알람음 목록. 무엇을 보일지는 [soundRows] 가 정하고 여기서는 그리기만 한다. */
class SoundListAdapter(private val onTap: (AlarmSound) -> Unit) :
    ListAdapter<SoundRow, RecyclerView.ViewHolder>(Diff) {

    private class HeaderHolder(val text: TextView) : RecyclerView.ViewHolder(text)
    private class ItemHolder(val b: ItemSoundBinding) : RecyclerView.ViewHolder(b.root)

    override fun getItemViewType(position: Int) = if (getItem(position) is SoundRow.Header) TYPE_HEADER else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(inflater.inflate(R.layout.item_sound_header, parent, false) as TextView)
        } else {
            ItemHolder(ItemSoundBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is SoundRow.Header -> (holder as HeaderHolder).text.setText(row.title)
            is SoundRow.Item -> bindItem((holder as ItemHolder).b, row)
        }
    }

    private fun bindItem(b: ItemSoundBinding, row: SoundRow.Item) {
        val context = b.root.context
        b.root.background = CardPieceDrawable(context, row.isFirst, row.isLast)
        b.root.isSelected = row.isSelected
        b.root.setOnClickListener { onTap(row.sound) }
        b.tvSoundName.text = row.sound.name
        b.tvSoundName.typeface = ResourcesCompat.getFont(
            context, if (row.isSelected) R.font.text_heavy else R.font.text_regular
        )
        b.tvSoundDescription.isVisible = row.sound.uri.isEmpty()
        b.ivPlaying.isVisible = row.isPlaying
    }

    private object Diff : DiffUtil.ItemCallback<SoundRow>() {
        override fun areItemsTheSame(old: SoundRow, new: SoundRow) = when {
            old is SoundRow.Header && new is SoundRow.Header -> old.title == new.title
            old is SoundRow.Item && new is SoundRow.Item -> old.sound.uri == new.sound.uri
            else -> false
        }
        override fun areContentsTheSame(old: SoundRow, new: SoundRow) = old == new
    }

    private companion object {
        const val TYPE_HEADER = 0
        const val TYPE_ITEM = 1
    }
}

/** 여러 줄이 이어져 둥근 카드 한 장으로 보이게, 줄마다 카드의 자기 몫만 그린다. */
private class CardPieceDrawable(
    context: Context,
    private val isFirst: Boolean,
    private val isLast: Boolean,
) : Drawable() {
    private val density = context.resources.displayMetrics.density
    private val radius = 14 * density
    private val stroke = 1.5f * density
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = context.getColor(R.color.card) }
    private val line = PaperLine(context, R.color.line_soft, 1.5f)

    override fun draw(canvas: Canvas) {
        val half = stroke / 2
        val left = bounds.left + half
        val right = bounds.right - half
        // 첫 줄이 아니면 위쪽을, 마지막 줄이 아니면 아래쪽을 칸 밖까지 늘려 모서리와 가로선이 안 보이게 한다.
        val top = bounds.top + if (isFirst) half else -2 * radius
        val bottom = bounds.bottom + if (isLast) -half else 2 * radius
        canvas.save()
        canvas.clipRect(bounds)
        canvas.drawRoundRect(left, top, right, bottom, radius, radius, fill)
        line.drawRoundRect(canvas, left, top, right, bottom, radius)
        if (!isLast) line.draw(canvas, left, bounds.bottom - half, right, bounds.bottom - half)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(filter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
