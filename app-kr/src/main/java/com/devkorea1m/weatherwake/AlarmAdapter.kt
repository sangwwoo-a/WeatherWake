package com.devkorea1m.weatherwake

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.core.content.res.ResourcesCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.databinding.ItemAlarmBinding
import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.CheckRecord
import com.devkorea1m.weatherwake.worker.MovedTime
import com.devkorea1m.weatherwake.worker.WeatherCheckLog

class AlarmAdapter(
    private val onToggle: (AlarmEntity) -> Unit,
    private val onWeatherToggle: (AlarmEntity) -> Unit,
    private val onEdit: (AlarmEntity) -> Unit,
    private val onDelete: (AlarmEntity) -> Unit,
    // 선택 모드 상태가 바뀔 때마다 호출 (활성 여부, 선택된 수)
    private val onSelectionChanged: (isActive: Boolean, count: Int) -> Unit
) : ListAdapter<AlarmEntity, AlarmAdapter.ViewHolder>(DIFF) {

    // ── 선택 상태 ─────────────────────────────────────────────
    private val selectedIds = mutableSetOf<Int>()
    var isSelectionMode = false
        private set

    /** 현재 선택된 알람 ID 목록 */
    fun getSelectedIds(): Set<Int> = selectedIds.toSet()

    /** 선택 모드 해제 및 선택 초기화 */
    fun clearSelection() {
        selectedIds.clear()
        isSelectionMode = false
        notifyDataSetChanged()
        onSelectionChanged(false, 0)
    }

    /** 날씨 확인 결과는 알람 DB 밖에 있어 목록 비교로는 바뀐 걸 알 수 없다. 화면에 돌아올 때 다시 그린다. */
    fun refreshCheckResults() = notifyDataSetChanged()

    /** 화면이 켜진 채 [alarmId] 의 확인이 끝났을 때 그 카드만 다시 그린다. */
    fun refreshCheckResult(alarmId: Int) {
        val index = currentList.indexOfFirst { it.id == alarmId }
        if (index >= 0) notifyItemChanged(index)
    }

    // ── ViewHolder ────────────────────────────────────────────
    inner class ViewHolder(private val b: ItemAlarmBinding) : RecyclerView.ViewHolder(b.root) {

        fun bind(alarm: AlarmEntity) {
            val context = b.root.context
            val label = alarm.label.ifEmpty { context.getString(R.string.label_default_alarm_label) }
            val timeMs = ClockText.at(alarm.hour, alarm.minute)
            b.tvAmPm.text = ClockText.amPm(context, timeMs)
            b.tvTime.text = ClockText.time(timeMs)
            b.tvLabel.text = labelAndDays(context, label, alarm.repeatDays)

            // 날씨 연동 + 민감도 요약
            b.tvSensitivitySummary.visibility = if (alarm.weatherTrigger) View.VISIBLE else View.GONE
            b.tvSensitivitySummary.text = buildSensitivitySummary(context, alarm)

            showWeatherCheck(b, alarm)

            // ── 선택 모드 UI ──────────────────────────────────
            val isSelected = alarm.id in selectedIds
            b.checkSelect.visibility = if (isSelectionMode) View.VISIBLE else View.GONE
            b.checkSelect.isChecked  = isSelected

            // 꺼진 알람은 날씨 줄을 접은 작은 카드로, 삭제 버튼을 스위치 옆에 둔다.
            // 고르는 중에는 삭제와 스위치를 숨겨 잘못 누르지 않게 한다.
            fun shown(visible: Boolean) = if (visible && !isSelectionMode) View.VISIBLE else View.GONE
            b.btnDelete.visibility     = shown(alarm.isEnabled)
            b.btnDeleteOff.visibility  = shown(!alarm.isEnabled)
            b.switchEnabled.visibility = shown(true)
            b.switchWeather.visibility = shown(true)
            b.rowWeather.visibility    = if (alarm.isEnabled) View.VISIBLE else View.GONE
            applyCardStyle(b, alarm.isEnabled, isSelected)

            // 화면 읽기: 어느 알람의 스위치와 삭제인지 말해 준다.
            val time = ClockText.full(context, timeMs)
            b.switchEnabled.contentDescription = "$label, $time"
            b.switchWeather.contentDescription = "$label, ${context.getString(R.string.label_weather_link)}"
            val deleteText = "$label, ${context.getString(R.string.action_delete)}"
            b.btnDelete.contentDescription    = deleteText
            b.btnDeleteOff.contentDescription = deleteText

            // ── 스위치 ────────────────────────────────────────
            // 반드시 listener null → isChecked → listener 재등록 순서로 처리해야
            // RecyclerView ViewHolder 재활용 시 이전 리스너가 잘못 트리거되지 않음
            b.switchEnabled.setOnCheckedChangeListener(null)
            b.switchEnabled.isChecked = alarm.isEnabled
            b.switchEnabled.setOnCheckedChangeListener { _, _ ->
                onToggle(alarm)
            }

            b.switchWeather.setOnCheckedChangeListener(null)
            b.switchWeather.isChecked = alarm.weatherTrigger
            b.switchWeather.setOnCheckedChangeListener { _, _ ->
                onWeatherToggle(alarm)
            }

            // ── 클릭 ──────────────────────────────────────────
            b.root.setOnClickListener {
                if (isSelectionMode) {
                    toggleSelection(alarm.id)
                } else {
                    onEdit(alarm)
                }
            }

            // ── 길게 누르기: 선택 모드 진입 ──────────────────
            b.root.setOnLongClickListener {
                if (!isSelectionMode) {
                    isSelectionMode = true
                }
                toggleSelection(alarm.id)
                true
            }

            b.btnDelete.setOnClickListener { onDelete(alarm) }
            b.btnDeleteOff.setOnClickListener { onDelete(alarm) }
        }
    }

    /** 앞당김 선과 마지막 확인 결과. 앞당긴 시각을 확실히 알 때만 선을 그린다. */
    private fun showWeatherCheck(b: ItemAlarmBinding, alarm: AlarmEntity) {
        val context = b.root.context
        val check = lastCheck(context, alarm)
        // 한 번만 울리는 알람은 끄면 꺼진 채 isMoved 가 남으므로 켜진 것만 본다.
        val isMoved = alarm.isEnabled && alarm.isMoved && alarm.movedReason.isNotEmpty()
        val moved = if (isMoved) check?.movedTime() else null

        b.rowMoved.visibility = if (moved == null) View.GONE else View.VISIBLE
        if (moved != null) {
            b.tvMovedRing.text     = ClockText.time(moved.ringMs)
            b.tvMovedOriginal.text = ClockText.time(moved.originalMs)
            b.rowMoved.contentDescription = movedDescription(context, moved)
        }

        b.tvMoved.visibility = if (isMoved) View.VISIBLE else View.GONE
        b.tvMoved.text = when {
            !isMoved      -> null
            moved == null -> movedReasonCardText(context, alarm.movedReason)
            else -> context.getString(
                if (alarm.movedReason == "SNOW") R.string.moved_by_snow else R.string.moved_by_rain,
                advanceLabel(context, moved.advanceMin)
            )
        }

        // 맑은 날에도 확인했다는 걸 보여 준다.
        b.tvLastCheck.visibility = if (check == null) View.GONE else View.VISIBLE
        b.tvLastCheck.text = check?.let { lastCheckText(context, it) }
    }

    /** 켜진 알람은 테두리가 진하고, 꺼진 알람은 바탕이 비치고 글자가 작고 옅다. */
    private fun applyCardStyle(b: ItemAlarmBinding, isEnabled: Boolean, isSelected: Boolean) {
        val context = b.root.context
        fun color(id: Int) = ContextCompat.getColor(context, id)

        b.cardFrame.setBackgroundResource(
            when {
                isSelected -> R.drawable.bg_card_selected
                isEnabled  -> R.drawable.bg_card
                else       -> R.drawable.bg_card_off
            }
        )

        val text = color(if (isEnabled) R.color.ink else R.color.ink_sub)
        b.tvAmPm.setTextColor(text)
        b.tvTime.setTextColor(text)
        b.tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (isEnabled) 48f else 34f)
        b.tvTime.typeface = ResourcesCompat.getFont(
            context, if (isEnabled) R.font.text_heavy else R.font.text_bold
        )
    }

    private fun toggleSelection(alarmId: Int) {
        if (alarmId in selectedIds) selectedIds.remove(alarmId)
        else selectedIds.add(alarmId)

        // 선택이 하나도 없으면 선택 모드 해제
        if (selectedIds.isEmpty()) {
            isSelectionMode = false
        }

        notifyDataSetChanged()
        onSelectionChanged(isSelectionMode, selectedIds.size)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = ViewHolder(
        ItemAlarmBinding.inflate(LayoutInflater.from(parent.context), parent, false)
    )

    override fun onBindViewHolder(holder: ViewHolder, position: Int) = holder.bind(getItem(position))

    companion object {
        val DIFF = object : DiffUtil.ItemCallback<AlarmEntity>() {
            override fun areItemsTheSame(a: AlarmEntity, b: AlarmEntity) = a.id == b.id
            override fun areContentsTheSame(a: AlarmEntity, b: AlarmEntity) = a == b
        }

        private fun dayLabels(context: Context) = listOf(
            context.getString(R.string.day_sun),
            context.getString(R.string.day_mon),
            context.getString(R.string.day_tue),
            context.getString(R.string.day_wed),
            context.getString(R.string.day_thu),
            context.getString(R.string.day_fri),
            context.getString(R.string.day_sat)
        )

        /**
         * 알람 카드용 문구 생성.
         * 신규 데이터(RAIN/SNOW 코드)는 공급자별 완성형 문장을 그대로 반환.
         * 레거시 데이터(원문 저장)는 _format 폴백으로 감싸 조사 어색함을 최소화.
         */
        private fun movedReasonCardText(context: Context, code: String): String = when (code) {
            "RAIN" -> context.getString(R.string.moved_reason_card_rain)
            "SNOW" -> context.getString(R.string.moved_reason_card_snow)
            else -> context.getString(R.string.moved_reason_format, code)
        }

        /** 카드에 보여 줄 확인 결과. 없거나 지났으면 null. */
        private fun lastCheck(context: Context, alarm: AlarmEntity): CheckRecord? {
            if (!alarm.isEnabled || !alarm.weatherTrigger) return null
            // 기록은 알람 화면도 읽으므로 울린 뒤에 지우지 않고 여기서 거른다.
            return WeatherCheckLog.get(context, alarm.id)?.takeIf { it.isBeforeRing(System.currentTimeMillis()) }
        }

        /** "오전 5:30 날씨 확인 · 비·눈 예보 없음". 앞당긴 결과는 바로 위에 있으므로 시각만 쓴다. */
        private fun lastCheckText(context: Context, record: CheckRecord): String {
            val isSnow = record.weather == WeatherConditionType.SNOW
            val time = ClockText.full(context, record.checkedAtMs)
            val result = when (record.outcome) {
                CheckOutcome.ADVANCED -> return context.getString(R.string.last_checked_at, time)
                CheckOutcome.CLEAR -> context.getString(R.string.last_check_clear)
                else -> context.getString(
                    if (isSnow) R.string.last_check_not_advanced_snow else R.string.last_check_not_advanced_rain
                )
            }
            return context.getString(R.string.last_check_format, time, result)
        }

        /** 앞당김 선을 화면 읽기가 한 문장으로 읽게 한다. */
        fun movedDescription(context: Context, moved: MovedTime): String = context.getString(
            R.string.desc_moved,
            ClockText.full(context, moved.originalMs),
            advanceLabel(context, moved.advanceMin),
            ClockText.full(context, moved.ringMs)
        )

        /** "출근 · 주중". 이름만 굵게. */
        private fun labelAndDays(context: Context, label: String, repeatDays: Int): CharSequence =
            SpannableStringBuilder(label).apply {
                setSpan(StyleSpan(Typeface.BOLD), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(
                    ForegroundColorSpan(ContextCompat.getColor(context, R.color.ink)),
                    0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
                )
                append(" · ")
                append(formatRepeatDays(context, repeatDays))
            }

        /** 민감도 레벨 → 짧은 레이블 */
        private fun sensitivityLabel(context: Context, level: Int) = when (level) {
            0 -> context.getString(R.string.sensitivity_very)
            1 -> context.getString(R.string.sensitivity_sensitive)
            2 -> context.getString(R.string.sensitivity_normal)
            3 -> context.getString(R.string.sensitivity_low)
            else -> context.getString(R.string.sensitivity_normal)
        }

        /** 앞당김 분 → 짧은 표시 */
        fun advanceLabel(context: Context, min: Int) = when (min) {
            0  -> context.getString(R.string.advance_none)
            60 -> context.getString(R.string.advance_one_hour)
            else -> context.getString(R.string.advance_minutes_format, min)
        }

        /** "비 보통 30분 · 눈 보통 1시간" */
        fun buildSensitivitySummary(context: Context, alarm: AlarmEntity): String = context.getString(
            R.string.sensitivity_summary,
            sensitivityLabel(context, alarm.rainSensitivity), advanceLabel(context, alarm.rainAdvanceMin),
            sensitivityLabel(context, alarm.snowSensitivity), advanceLabel(context, alarm.snowAdvanceMin)
        )

        fun formatRepeatDays(context: Context, mask: Int): String = when {
            mask == 0 -> context.getString(R.string.label_one_time_alarm)
            mask == 0b1111111 -> context.getString(R.string.repeat_every_day)
            mask == 0b0111110 -> context.getString(R.string.repeat_weekdays)  // 월~금 = bit 1~5
            mask == 0b1000001 -> context.getString(R.string.repeat_weekends)  // 일+토 = bit 0, 6
            else -> {
                val labels = dayLabels(context)
                (0..6).filter { (mask and (1 shl it)) != 0 }.joinToString(" ") { labels[it] }
            }
        }
    }
}
