package com.devkorea1m.weatherwake.setup

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationManagerCompat
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.util.LocationHelper
import com.devkorea1m.weatherwake.worker.WeatherCheckLog

/** 기기의 현재 권한·설정 상태를 읽고, 안내를 언제 물었는지 기억한다. */
class SetupStatus(private val context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("setup_guide", Context.MODE_PRIVATE)

    fun notificationsOn(): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun exactAlarmAllowed(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    /**
     * 백그라운드 날씨 확인이 쓸 수 있는 위치가 있는지.
     *
     * 앱은 "항상 허용" 위치 권한을 요청하지 않으므로, 새벽에 도는 확인은 현재 위치를 새로 읽지
     * 못한다고 보고 기기에 저장된 위치가 있는지만 본다.
     */
    fun hasSavedLocation(): Boolean = LocationHelper.getSavedLocation(context) != null

    fun state(alarms: List<AlarmEntity>): SetupState {
        val enabled = alarms.filter { it.isEnabled }
        return SetupState(
            hasEnabledAlarm   = enabled.isNotEmpty(),
            hasWeatherAlarm   = enabled.any { it.weatherTrigger },
            notificationsOn   = notificationsOn(),
            exactAlarmAllowed = exactAlarmAllowed(),
            hasSavedLocation  = hasSavedLocation(),
            fullScreenAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent(),
            batteryExempt     = context.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(context.packageName) ?: true,
            missedLastCheck   = WeatherCheckLog.missedLastCheck(context)
        )
    }

    fun nextNotice(alarms: List<AlarmEntity>): SetupNotice? =
        SetupNotice.pick(state(alarms), System.currentTimeMillis()) {
            prefs.getLong(KEY_SNOOZED_PREFIX + it.name, 0L)
        }

    fun snooze(notice: SetupNotice) {
        prefs.edit()
            .putLong(KEY_SNOOZED_PREFIX + notice.name, System.currentTimeMillis() + SetupNotice.SNOOZE_MS)
            .apply()
    }

    /** 알람을 저장한 뒤 대화상자로 물은 적이 있는지. 한 번 거절한 것은 다시 창으로 묻지 않는다. */
    fun wasAsked(notice: SetupNotice): Boolean = prefs.getBoolean(KEY_ASKED_PREFIX + notice.name, false)

    fun markAsked(notice: SetupNotice) {
        prefs.edit().putBoolean(KEY_ASKED_PREFIX + notice.name, true).apply()
    }

    private companion object {
        const val KEY_SNOOZED_PREFIX = "snoozed_until_"
        const val KEY_ASKED_PREFIX = "asked_"
    }
}
