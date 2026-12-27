package com.devkorea1m.weatherwake.util

import com.devkorea1m.weatherwake.data.model.AlarmEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

object DateTimeUtils {

    /**
     * 다음 알람 울릴 시각을 밀리초로 계산한다.
     *
     * @param advanceMinutes 알람을 앞당길 분 (0이면 원래 시각). 요일과 격주·격일은 원래 날짜로 따진다.
     * @param fromMs         "이 시각 이후"의 첫 발동을 찾는다. 기본은 현재 시각.
     *                       알람 발동 후 재예약할 때 "오늘 원래 시각"이 이미 소비됐다고
     *                       표시하기 위해 (오늘 원래 시각 + 1분) 등을 넘긴다.
     * @return 다음 알람 트리거 시각 (epoch ms)
     */
    fun nextAlarmTimeMs(
        alarm: AlarmEntity,
        advanceMinutes: Int = 0,
        fromMs: Long = System.currentTimeMillis()
    ): Long {
        val zone = ZoneId.systemDefault()
        val firstDay = Instant.ofEpochMilli(fromMs).atZone(zone).toLocalDate()
        val time = LocalTime.of(alarm.hour, alarm.minute)
        // 격주는 길어야 2주 뒤에 돌아온다. 하루는 앞당김이 자정을 넘는 경우의 여유다.
        return (0L..15L).firstNotNullOf { offset ->
            val day = firstDay.plusDays(offset)
            val ringMs = day.atTime(time).atZone(zone).toInstant().toEpochMilli() - advanceMinutes * 60_000L
            ringMs.takeIf { it > fromMs && ringsOn(alarm, day) }
        }
    }

    /** [day] 가 이 알람이 울리는 날인지. 한 번만 울리는 알람(repeatDays 0)은 아무 날이나 된다. */
    fun ringsOn(alarm: AlarmEntity, day: LocalDate): Boolean {
        if (alarm.repeatDays == 0) return true
        if (alarm.repeatMode == AlarmEntity.EVERY_OTHER_DAY) {
            return Math.floorMod(day.toEpochDay() - alarm.repeatAnchor, 2L) == 0L
        }
        val dayBit = day.dayOfWeek.value % 7   // 일=0 … 토=6
        if (alarm.repeatDays and (1 shl dayBit) == 0) return false
        return alarm.repeatMode != AlarmEntity.BIWEEKLY ||
            Math.floorMod(weekOf(day.toEpochDay()) - weekOf(alarm.repeatAnchor), 2L) == 0L
    }

    /** 월요일에 시작하는 주의 번호. 1970-01-01 은 목요일이라 사흘을 더한다. */
    private fun weekOf(epochDay: Long): Long = Math.floorDiv(epochDay + 3, 7L)

    /**
     * 격주·격일 알람을 시작할 수 있는 두 가지 첫날. 빠른 날이 먼저다.
     * 고른 날짜를 그대로 [AlarmEntity.repeatAnchor] 로 저장하면 그날부터 울린다.
     */
    fun firstDayChoices(alarm: AlarmEntity, fromMs: Long = System.currentTimeMillis()): List<LocalDate> {
        val zone = ZoneId.systemDefault()
        val today = Instant.ofEpochMilli(fromMs).atZone(zone).toLocalDate().toEpochDay()
        val shift = if (alarm.repeatMode == AlarmEntity.BIWEEKLY) 7 else 1
        return listOf(today, today + shift)
            .map { nextAlarmTimeMs(alarm.copy(repeatAnchor = it), fromMs = fromMs) }
            .sorted()
            .map { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
    }
}
