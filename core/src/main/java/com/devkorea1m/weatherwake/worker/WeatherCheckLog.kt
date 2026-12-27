package com.devkorea1m.weatherwake.worker

import android.content.Context
import android.content.SharedPreferences
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** 앞당겨 울리는 알람의 울리는 시각과 원래 시각. */
data class MovedTime(val ringMs: Long, val originalMs: Long, val advanceMin: Int)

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
    /** 이 결과대로 알람이 울리기 전인지. 울린 뒤에는 지난 결과라 카드에 보여 주지 않는다. */
    fun isBeforeRing(nowMs: Long): Boolean = nowMs in checkedAtMs until alarmMs - advanceMin * 60_000L

    /** 앞당긴 기록이면 울리는 시각과 원래 시각. 앞당기지 않았으면 null. */
    fun movedTime(): MovedTime? =
        if (outcome == CheckOutcome.ADVANCED && advanceMin > 0) {
            MovedTime(alarmMs - advanceMin * 60_000L, alarmMs, advanceMin)
        } else null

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

    /**
     * 확인 결과가 새로 저장될 때마다 그 알람의 ID 를 내보낸다.
     *
     * 맑은 날의 결과는 알람 DB 를 바꾸지 않아 목록 LiveData 로는 알 수 없다. 화면이 켜진 채
     * 확인이 끝나도 카드에 바로 보이게 하려고 쓴다. 지워진 기록은 내보내지 않는다.
     */
    fun savedAlarmIds(context: Context): Flow<Int> = callbackFlow {
        val prefs = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            val alarmId = alarmIdOf(key)
            if (alarmId != null && p.contains(key)) trySend(alarmId)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        awaitClose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    /** 저장소 키 → 알람 ID. 확인 기록이 아닌 키면 null. */
    internal fun alarmIdOf(key: String?): Int? =
        key?.takeIf { it.startsWith(KEY_RECORD_PREFIX) }?.removePrefix(KEY_RECORD_PREFIX)?.toIntOrNull()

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
