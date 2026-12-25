package com.devkorea1m.weatherwake

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.devkorea1m.weatherwake.data.db.AppDatabase
import com.devkorea1m.weatherwake.util.AlarmScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 켜져 있는 모든 알람을 AlarmManager 에 다시 등록한다.
 *
 * AlarmManager 예약은 기기를 다시 켜면 사라지고, 시간이나 시간대를 바꾸면
 * 예전 기준 시각에 남는다. 그래서 아래 경우마다 다시 등록한다.
 *  - 재부팅 (BOOT_COMPLETED, 일부 제조사의 QUICKBOOT_POWERON)
 *  - 앱 업데이트 (MY_PACKAGE_REPLACED)
 *  - 시간·시간대 변경 (TIME_SET, TIMEZONE_CHANGED)
 *  - Android 12 에서 정확한 알람 권한을 허용했을 때. 권한이 없는 동안에는 알람 등록이
 *    거부되므로, 허용한 직후 다시 등록하지 않으면 켜 둔 알람이 울리지 않는다.
 *
 * 이전에는 날씨 연동 알람만 복원해서, 날씨 연동을 끈 일반 알람은 재부팅 뒤 울리지 않았다.
 * 날씨 연동 알람의 "90분 전 날씨 체크" Worker 는 AlarmScheduler.schedule 안에서 함께 예약된다.
 */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in RESTORE_ACTIONS) return

        val appContext = context.applicationContext
        // 코루틴이 끝나기 전에 프로세스가 정리되지 않도록 goAsync 로 수신을 붙잡아 둔다.
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = AppDatabase.getInstance(appContext).alarmDao()
                for (alarm in dao.getEnabledAlarms()) {
                    // 앞당김 상태는 초기화하고 원래 시각으로 다시 건다.
                    // 날씨 연동 알람은 schedule() 이 90분 전 체크를 다시 예약하고,
                    // 이미 90분 안이면 Worker 가 바로 돌아 날씨를 다시 판단한다.
                    val restored = if (alarm.isMoved) {
                        dao.setMoved(alarm.id, false, "")
                        alarm.copy(isMoved = false, movedReason = "")
                    } else {
                        alarm
                    }
                    AlarmScheduler.schedule(appContext, restored, 0)
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private val RESTORE_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON",
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,      // "android.intent.action.TIME_SET"
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED
        )
    }
}
