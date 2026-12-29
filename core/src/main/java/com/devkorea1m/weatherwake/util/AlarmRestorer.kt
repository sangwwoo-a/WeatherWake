package com.devkorea1m.weatherwake.util

import android.content.Context
import android.util.Log
import com.devkorea1m.weatherwake.data.db.AppDatabase
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.worker.CheckRecord
import com.devkorea1m.weatherwake.worker.WeatherCheckLog
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 켜져 있는 알람 하나를 다시 거는 방법. */
sealed interface RestorePlan {
    /** 한 번짜리 알람이 이미 울렸다. 다시 걸면 내일 또 울린다. */
    data object AlreadyRang : RestorePlan

    /**
     * [fromMs] 뒤의 첫 울림을 [advanceMin] 분 앞당겨 건다.
     * 0 이면 원래 시각에 걸고 날씨 확인도 다시 예약한다.
     */
    data class Schedule(val fromMs: Long, val advanceMin: Int) : RestorePlan

    companion object {
        fun of(alarm: AlarmEntity, lastRing: RingRecord?, check: CheckRecord?, nowMs: Long): RestorePlan {
            if (alarm.repeatDays == 0 && lastRing != null) return AlreadyRang
            val fromMs = lastRing?.searchFromMs(nowMs) ?: nowMs
            // 이미 비·눈으로 앞당겨 둔 알람은 그대로 둔다. 원래 시각으로 되돌리면 인터넷이 없을 때
            // 다시 앞당기지 못한다. 시간대가 바뀌어 다른 알람이 됐거나 그 시각이 지났으면 되돌린다.
            val moved = check?.movedTime()?.takeIf {
                alarm.isMoved && it.ringMs > nowMs &&
                    it.originalMs == DateTimeUtils.nextAlarmTimeMs(alarm, fromMs = fromMs)
            }
            return Schedule(fromMs, moved?.advanceMin ?: 0)
        }
    }
}

/** 켜져 있는 알람을 AlarmManager 에 다시 건다. 재부팅, 앱 업데이트, 시간 변경, 강제 종료 뒤에 쓴다. */
object AlarmRestorer {

    private const val TAG = "AlarmRestorer"

    /** 막 울리려는 알람을 다시 걸어 지우지 않도록 두는 여유. */
    private const val JUST_DUE_MS = 60_000L

    private val lock = Mutex()

    /**
     * @param ringingId   지금 울리는 알람. 없으면 null
     * @param afterBoot   휴대폰이 막 켜졌는지. 꺼진 사이 시각이 지난 알람을 늦게라도 울린다
     * @param onlyMissing 걸려 있지 않은 알람만 다시 건다
     */
    suspend fun restore(
        context: Context,
        ringingId: Int?,
        afterBoot: Boolean = false,
        onlyMissing: Boolean = false
    ) = lock.withLock {
        val now = System.currentTimeMillis()
        val dao = AppDatabase.getInstance(context).alarmDao()

        // 목록에 없거나 꺼 둔 알람이 적힌 채 남아 있으면 지운다. 지운 알람이 울리면 안 된다.
        // 적힌 것을 먼저 읽고 DB 를 나중에 본다. 반대로 하면 그 사이 새로 만든 알람을 지울 수 있다.
        ArmedAlarms.all(context).map { it.alarm.id }.distinct()
            .filter { dao.getAlarmById(it)?.isEnabled != true }
            .forEach { AlarmScheduler.cancel(context, it) }

        val enabled = dao.getEnabledAlarms()
        val snoozed = ArmedAlarms.all(context).filter { it.snooze }
            .mapNotNull { if (afterBoot) it.afterBoot(now) else it.takeIf { it.ringMs > now } }
        if (!onlyMissing) snoozed.forEach { AlarmScheduler.arm(context, it) }

        for (alarm in enabled) {
            // 하나가 잘못돼도 나머지 알람은 걸려야 한다.
            runCatching {
                if (onlyMissing && isArmed(context, alarm.id, now)) return@runCatching
                if (afterBoot) {
                    val late = ArmedAlarms.get(context, alarm.id, snooze = false)?.afterBoot(now)
                    if (late != null && late.isLateRing(now)) {
                        AlarmScheduler.arm(context, late)   // 울리고 나면 다음 울림이 걸린다
                        return@runCatching
                    }
                }
                val plan = RestorePlan.of(
                    alarm, ArmedAlarms.lastRing(context, alarm.id), WeatherCheckLog.get(context, alarm.id), now
                )
                when (plan) {
                    RestorePlan.AlreadyRang ->
                        if (alarm.id != ringingId && snoozed.none { it.alarm.id == alarm.id }) {
                            dao.setEnabled(alarm.id, false)
                        }
                    is RestorePlan.Schedule -> if (plan.advanceMin > 0) {
                        AlarmScheduler.schedule(
                            context, alarm, plan.advanceMin, alarm.movedReason, plan.fromMs, scheduleWeatherCheck = false
                        )
                    } else {
                        if (alarm.isMoved) dao.setMoved(alarm.id, false, "")
                        AlarmScheduler.schedule(
                            context, alarm.copy(isMoved = false, movedReason = ""), fromMs = plan.fromMs
                        )
                    }
                }
            }.onFailure { Log.e(TAG, "restore failed: id=${alarm.id}", it) }
        }
    }

    private fun isArmed(context: Context, alarmId: Int, nowMs: Long): Boolean {
        val armed = ArmedAlarms.get(context, alarmId, snooze = false) ?: return false
        return armed.ringMs > nowMs - JUST_DUE_MS && AlarmScheduler.hasPendingAlarm(context, alarmId)
    }
}
