package com.devkorea1m.weatherwake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.devkorea1m.weatherwake.data.db.AppDatabase
import com.devkorea1m.weatherwake.util.AlarmScheduler
import com.devkorea1m.weatherwake.util.ArmedAlarm
import com.devkorea1m.weatherwake.util.ArmedAlarms
import com.devkorea1m.weatherwake.util.DateTimeUtils
import com.devkorea1m.weatherwake.util.LocationHelper
import com.devkorea1m.weatherwake.util.RingRecord
import com.devkorea1m.weatherwake.worker.WeatherCheckLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * AlarmManager 브로드캐스트 수신 → AlarmService 시작.
 *
 * 표준 Android 경로만 사용한다:
 *   ① PARTIAL_WAKE_LOCK 으로 CPU 유지 (서비스 FG 전환 동안)
 *   ② startForegroundService(AlarmService) — ALARM_MANAGER_ALARM_CLOCK temp-allow-list 덕분에 백그라운드에서도 허용
 *   ③ AlarmService 의 notification fullScreenIntent 가 AlarmRingActivity 를 잠금화면 위에 띄움
 *
 * Receiver 에서 직접 startActivity 는 호출하지 않는다 — Android 15 BAL 로 "invisible launch" 되면
 * 시스템이 fullScreenIntent 까지 "Activity already pending" 으로 스킵한다.
 *
 * setAlarmClock 은 1회성이므로 이 Receiver 가 발동되면 다음 발동(다음 반복 요일)을 자동 재예약한다.
 * 재예약은 울린 알람의 원래 시각([RingRecord]) 뒤에서 찾는다. 비 감지로 앞당겨 울린 날에도
 * "오늘 원래 시각" 에 두 번째 알람이 울리지 않는다.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alarmId     = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val isMoved     = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_MOVED, false)
        val movedReason = intent.getStringExtra(AlarmScheduler.EXTRA_MOVED_REASON) ?: ""
        val soundUri    = intent.getStringExtra(AlarmScheduler.EXTRA_SOUND_URI) ?: ""
        val repeatDays  = intent.getIntExtra(AlarmScheduler.EXTRA_REPEAT_DAYS, -1)
        val isSnooze    = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_SNOOZE, false)
        val now         = System.currentTimeMillis()
        val ring        = RingRecord(now, intent.getLongExtra(AlarmScheduler.EXTRA_ORIGINAL_MS, now))

        @Suppress("DEPRECATION")
        val pm = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "WeatherWake:AlarmReceiver")
        wl.acquire(10_000L)

        try {
            ContextCompat.startForegroundService(
                context,
                Intent(context, AlarmService::class.java).apply {
                    putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
                    putExtra(AlarmScheduler.EXTRA_MOVED_REASON, movedReason)
                    putExtra(AlarmScheduler.EXTRA_IS_MOVED, isMoved)
                    putExtra(AlarmScheduler.EXTRA_SOUND_URI, soundUri)
                    putExtra(AlarmScheduler.EXTRA_REPEAT_DAYS, repeatDays)
                }
            )
        } catch (e: Exception) {
            // 이번에 못 울려도 아래에서 다음 알람은 걸려야 한다.
            Log.e(TAG, "alarm service not started", e)
        }

        if (alarmId < 0) return
        // "5분 더" 로 다시 울린 것이면 다음 발동은 처음 울렸을 때 이미 걸었다.
        val armed = ArmedAlarms.get(context, alarmId, isSnooze)
        ArmedAlarms.remove(context, alarmId, isSnooze)
        if (isSnooze) return
        ArmedAlarms.saveRing(context, alarmId, ring)

        if (repeatDays != 0 && !ArmedAlarms.isUnlocked(context)) {
            // 다시 켜진 뒤 비밀번호를 풀기 전이라 DB 를 못 연다. 적어 둔 내용으로 다음 발동을 건다.
            armed?.let {
                val nextMs = DateTimeUtils.nextAlarmTimeMs(it.alarm, fromMs = ring.searchFromMs(now))
                AlarmScheduler.arm(context, ArmedAlarm(it.alarm, nextMs, nextMs))
            }
            return
        }

        // 반복 알람이면 다음 발동을 자동 재예약.
        // 1회성(repeatDays == 0)은 AlarmService.dismissAlarm 에서 isEnabled=false 로 처리.
        if (repeatDays != 0) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val dao = AppDatabase.getInstance(context).alarmDao()
                    val alarm = dao.getAlarmById(alarmId)
                    if (alarm != null && alarm.isEnabled) {
                        // 날씨를 확인하지 못한 채 울렸으면 표시해 둔다 (메인 화면의 절전 예외 안내 근거).
                        // 지역을 안 정해서 못 한 경우는 절전과 상관없으므로 뺀다.
                        if (alarm.weatherTrigger && LocationHelper.getSavedLocation(context) != null &&
                            WeatherCheckLog.forRing(context, alarm.id) == null) {
                            WeatherCheckLog.markMissed(context)
                        }

                        // 앞당김 상태 초기화 후 다음 발동을 원래 시각으로 재예약.
                        // 날씨 Worker 가 다음 날 90분 전에 다시 판단해서 필요 시 또 앞당김.
                        dao.setMoved(alarm.id, false, "")

                        AlarmScheduler.schedule(
                            context = context,
                            alarm = alarm.copy(isMoved = false, movedReason = ""),
                            advanceMinutes = 0,
                            movedReason = "",
                            fromMs = ring.searchFromMs(now)
                        )
                    }
                } catch (e: Exception) {
                    // 여기서 앱이 죽으면 울리던 알람까지 멈춘다.
                    Log.e(TAG, "next alarm not scheduled", e)
                } finally {
                    pending.finish()
                }
            }
        }
    }

    private companion object {
        const val TAG = "AlarmReceiver"
    }
}
