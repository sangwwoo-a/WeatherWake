package com.devkorea1m.weatherwake

import android.content.Context
import android.text.format.DateFormat
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.util.DateTimeUtils
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 반복을 글자로. 알람 카드와 저장 안내 창이 같은 말을 쓴다. */
object RepeatText {

    /** "주중", "월 수 금", "격주 토", "격일", "1회성 알람" */
    fun pattern(context: Context, alarm: AlarmEntity): String = when {
        alarm.repeatDays == 0 -> context.getString(R.string.label_one_time_alarm)
        alarm.repeatMode == AlarmEntity.EVERY_OTHER_DAY -> context.getString(R.string.repeat_every_other_day)
        alarm.repeatMode == AlarmEntity.BIWEEKLY ->
            context.getString(R.string.repeat_biweekly_days, days(context, alarm.repeatDays))
        else -> days(context, alarm.repeatDays)
    }

    /** 카드에 쓰는 글. 격주·격일은 이번에 울리는지 헷갈리므로 켜져 있으면 다음 날짜를 붙인다. */
    fun onCard(context: Context, alarm: AlarmEntity): String {
        val pattern = pattern(context, alarm)
        if (!needsFirstDay(alarm) || !alarm.isEnabled) return pattern
        val next = Instant.ofEpochMilli(DateTimeUtils.nextAlarmTimeMs(alarm)).atZone(ZoneId.systemDefault()).toLocalDate()
        return pattern + " · " + context.getString(R.string.repeat_next, date(context, next))
    }

    fun needsFirstDay(alarm: AlarmEntity) = alarm.repeatDays != 0 && alarm.repeatMode != AlarmEntity.WEEKLY

    /** "1월 2일 (토)" / "Sat, Jan 2" */
    fun date(context: Context, day: LocalDate): String {
        val locale = context.resources.configuration.locales[0]
        return day.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EMMMd"), locale))
    }

    private fun days(context: Context, mask: Int): String = when (mask) {
        0b1111111 -> context.getString(R.string.repeat_every_day)
        0b0111110 -> context.getString(R.string.repeat_weekdays)
        0b1000001 -> context.getString(R.string.repeat_weekends)
        else -> DAY_NAMES.filterIndexed { i, _ -> mask and (1 shl i) != 0 }.joinToString(" ") { context.getString(it) }
    }

    /** 일=0 … 토=6 */
    private val DAY_NAMES = listOf(
        R.string.day_sun, R.string.day_mon, R.string.day_tue, R.string.day_wed,
        R.string.day_thu, R.string.day_fri, R.string.day_sat
    )
}
