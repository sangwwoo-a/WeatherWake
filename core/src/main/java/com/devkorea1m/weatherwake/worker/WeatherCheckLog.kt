package com.devkorea1m.weatherwake.worker

import android.content.Context
import com.devkorea1m.weatherwake.data.model.WeatherConditionType

/**
 * 알람 하나를 두고 마지막으로 날씨를 확인한 결과.
 *
 * @param alarmMs      확인 대상 알람의 원래 시각 (앞당기기 전)
 * @param checkedAtMs  확인한 시각
 * @param advanceMin   앞당긴 분. 앞당기지 않았으면 0
 */
data class CheckRecord(
    val alarmMs: Long,
    val checkedAtMs: Long,
    val outcome: CheckOutcome,
    val weather: WeatherConditionType,
    val advanceMin: Int
) {
    fun encode(): String =
        listOf(alarmMs, checkedAtMs, outcome.name, weather.name, advanceMin).joinToString("|")

    companion object {
        /** 형식이 다르거나 모르는 값이면 null — 기록이 깨져도 알람 동작에는 영향이 없어야 한다. */
        fun decode(raw: String?): CheckRecord? {
            val parts = raw?.split("|") ?: return null
            if (parts.size != 5) return null
            return CheckRecord(
                alarmMs     = parts[0].toLongOrNull() ?: return null,
                checkedAtMs = parts[1].toLongOrNull() ?: return null,
                outcome     = CheckOutcome.entries.find { it.name == parts[2] } ?: return null,
                weather     = WeatherConditionType.entries.find { it.name == parts[3] } ?: return null,
                advanceMin  = parts[4].toIntOrNull() ?: return null
            )
        }
    }
}

/**
 * 알람별 마지막 날씨 확인 결과 저장소. 기기 안 SharedPreferences 에만 남는다.
 *
 * 화면 표시용 기록이라 Room 스키마(알람 자체)와 섞지 않는다.
 */
object WeatherCheckLog {

    private const val PREFS = "weather_check_log"
    private const val KEY_RECORD_PREFIX = "record_"
    private const val KEY_MISSED = "missed_last_check"

    fun save(context: Context, alarmId: Int, record: CheckRecord) {
        prefs(context).edit()
            .putString(KEY_RECORD_PREFIX + alarmId, record.encode())
            .putBoolean(KEY_MISSED, false)
            .apply()
    }

    fun get(context: Context, alarmId: Int): CheckRecord? =
        CheckRecord.decode(prefs(context).getString(KEY_RECORD_PREFIX + alarmId, null))

    /** 지금 울리는 알람을 두고 한 확인 결과. 없으면 null. */
    fun forRing(context: Context, alarmId: Int, nowMs: Long = System.currentTimeMillis()): CheckRecord? =
        get(context, alarmId)?.takeIf { WeatherCheckRules.belongsToRing(it.alarmMs, nowMs) }

    fun remove(context: Context, alarmId: Int) {
        prefs(context).edit().remove(KEY_RECORD_PREFIX + alarmId).apply()
    }

    /** 날씨 연동 알람이 확인 결과 없이 울렸다. 절전 예외를 안내할 근거로 쓴다. */
    fun markMissed(context: Context) {
        prefs(context).edit().putBoolean(KEY_MISSED, true).apply()
    }

    fun missedLastCheck(context: Context): Boolean = prefs(context).getBoolean(KEY_MISSED, false)

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
