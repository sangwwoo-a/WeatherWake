package com.devkorea1m.weatherwake.util

import android.content.Context
import android.os.UserManager
import com.devkorea1m.weatherwake.data.model.AlarmEntity

/**
 * AlarmManager 에 걸어 둔 울림 한 번.
 *
 * @param alarm      울릴 알람. 저장했다 꺼내면 울리는 데 필요한 값(시각, 반복, 소리)만 남는다
 * @param ringMs     울리는 시각
 * @param originalMs 앞당기기 전의 원래 시각. 앞당기지 않았으면 [ringMs] 와 같다
 * @param reason     앞당긴 이유 ("RAIN", "SNOW"). 없으면 빈 문자열
 * @param snooze     "5분 더" 로 다시 울리는 것인지
 */
data class ArmedAlarm(
    val alarm: AlarmEntity,
    val ringMs: Long,
    val originalMs: Long,
    val reason: String = "",
    val snooze: Boolean = false
) {
    val isMoved: Boolean get() = !snooze && ringMs < originalMs

    /**
     * 휴대폰이 다시 켜진 지금 걸 내용. 꺼져 있던 사이 시각이 막 지났으면 늦게라도 바로 울리고,
     * [LATE_LIMIT_MS] 보다 오래 지났으면 null. 울린 알람은 적어 둔 것을 지우므로 여기 오지 않는다.
     */
    fun afterBoot(nowMs: Long): ArmedAlarm? = when {
        ringMs > nowMs -> this
        nowMs - ringMs <= LATE_LIMIT_MS -> copy(ringMs = nowMs + LATE_RING_DELAY_MS)
        else -> null
    }

    /** 재부팅으로 늦어 [afterBoot] 가 방금 걸어 둔 것인지. */
    fun isLateRing(nowMs: Long): Boolean = ringMs in nowMs..nowMs + LATE_RING_DELAY_MS

    fun encode(): String = with(alarm) {
        // 소리 주소에는 어떤 글자든 올 수 있어 맨 뒤에 둔다.
        listOf(ringMs, originalMs, reason, snooze, id, hour, minute, repeatDays, repeatMode, repeatAnchor, soundUri)
            .joinToString("|")
    }

    companion object {
        /** 재부팅에 걸리는 시간을 넉넉히 잡은 값. 더 오래 꺼져 있었으면 지난 알람은 울리지 않는다. */
        private const val LATE_LIMIT_MS = 10 * 60_000L
        private const val LATE_RING_DELAY_MS = 5_000L

        /** 형식이 다르면 null */
        fun decode(raw: String?): ArmedAlarm? = runCatching {
            val p = raw!!.split("|", limit = 11)
            ArmedAlarm(
                alarm = AlarmEntity(
                    id = p[4].toInt(), hour = p[5].toInt(), minute = p[6].toInt(), repeatDays = p[7].toInt(),
                    repeatMode = p[8].toInt(), repeatAnchor = p[9].toLong(), soundUri = p[10]
                ),
                ringMs = p[0].toLong(), originalMs = p[1].toLong(), reason = p[2], snooze = p[3].toBooleanStrict()
            )
        }.getOrNull()
    }
}

/** 알람이 마지막으로 울린 기록. 앞당겨 울렸으면 [originalMs] 는 아직 오지 않은 때일 수 있다. */
data class RingRecord(val rungAtMs: Long, val originalMs: Long) {

    /**
     * 다음 울림을 찾기 시작할 때. 6:30 에 앞당겨 울렸으면 오늘 7:00 은 이미 쓴 것이라 그 뒤부터 찾는다.
     * 시계를 울리기 전으로 되돌렸으면 기록을 무시한다. 안 울리는 것보다 한 번 더 울리는 편이 낫다.
     */
    fun searchFromMs(nowMs: Long): Long = if (nowMs in rungAtMs until originalMs) originalMs else nowMs
}

/**
 * 걸어 둔 알람과 울린 기록.
 *
 * 휴대폰이 밤에 스스로 다시 켜지면 비밀번호를 풀기 전까지 앱의 보통 저장소(알람 DB)를 열 수 없다.
 * 그동안에도 알람을 다시 걸 수 있도록 잠금 전에도 열리는 저장소에 둔다.
 */
object ArmedAlarms {

    private const val PREFS = "armed_alarms"
    private const val NEXT = "next_"
    private const val SNOOZE = "snooze_"
    private const val RANG = "rang_"

    /** 켜진 뒤 비밀번호를 한 번이라도 풀었는지. false 면 알람 DB 와 보통 설정을 열 수 없다. */
    fun isUnlocked(context: Context): Boolean =
        context.getSystemService(UserManager::class.java).isUserUnlocked

    // 곧바로 꺼져도 남도록 commit 을 쓴다.
    fun save(context: Context, armed: ArmedAlarm) {
        prefs(context).edit().putString(key(armed.alarm.id, armed.snooze), armed.encode()).commit()
    }

    fun get(context: Context, alarmId: Int, snooze: Boolean): ArmedAlarm? =
        ArmedAlarm.decode(prefs(context).getString(key(alarmId, snooze), null))

    fun all(context: Context): List<ArmedAlarm> =
        prefs(context).all.filterKeys { !it.startsWith(RANG) }.values.mapNotNull { ArmedAlarm.decode(it as? String) }

    fun remove(context: Context, alarmId: Int, snooze: Boolean) {
        prefs(context).edit().remove(key(alarmId, snooze)).commit()
    }

    fun saveRing(context: Context, alarmId: Int, ring: RingRecord) {
        prefs(context).edit().putString(RANG + alarmId, "${ring.rungAtMs}|${ring.originalMs}").commit()
    }

    fun lastRing(context: Context, alarmId: Int): RingRecord? = runCatching {
        val (rung, original) = prefs(context).getString(RANG + alarmId, null)!!.split("|").map { it.toLong() }
        RingRecord(rung, original)
    }.getOrNull()

    /** 이 알람의 다음 울림을 찾기 시작할 때. 오늘 이미 앞당겨 울렸으면 오늘 원래 시각은 건너뛴다. */
    fun searchFromMs(context: Context, alarmId: Int, nowMs: Long = System.currentTimeMillis()): Long =
        lastRing(context, alarmId)?.searchFromMs(nowMs) ?: nowMs

    /** 사용자가 알람을 끄거나 고치거나 지웠다. 이 알람의 기록을 모두 지운다. */
    fun forget(context: Context, alarmId: Int) {
        prefs(context).edit()
            .remove(NEXT + alarmId).remove(SNOOZE + alarmId).remove(RANG + alarmId)
            .commit()
    }

    private fun key(alarmId: Int, snooze: Boolean) = (if (snooze) SNOOZE else NEXT) + alarmId

    private fun prefs(context: Context) = context.createDeviceProtectedStorageContext()
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
