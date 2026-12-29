package com.devkorea1m.weatherwake

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationManagerCompat
import com.devkorea1m.weatherwake.util.AlarmScheduler
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * 지금 울리고 있는 알람. [AlarmService] 가 울리기 시작할 때 넣고 멈출 때 비운다.
 *
 * 끄기 버튼은 알람 알림과, 그 알림이 띄우는 [AlarmRingActivity] 에 있다. 알림을 거부하면 둘 다
 * 뜨지 않아 소리를 멈출 방법이 없었다. 울리는 중에 알림을 밀어 지워도 마찬가지다. 그럴 때는 앱을 열면 바로 알람 화면을 보여 준다.
 * 서비스와 화면이 같은 프로세스라 메모리에만 둔다. 프로세스가 죽으면 소리도 함께 멈춘다.
 */
data class RingingAlarm(
    val alarmId: Int,
    val isMoved: Boolean,
    val movedReason: String,
    val startedAtMs: Long = System.currentTimeMillis()
) {

    fun screenIntent(context: Context): Intent =
        Intent(context, AlarmRingActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
            putExtra(AlarmScheduler.EXTRA_IS_MOVED, isMoved)
            putExtra(AlarmScheduler.EXTRA_MOVED_REASON, movedReason)
            putExtra(AlarmRingActivity.EXTRA_STARTED_AT, startedAtMs)
        }

    companion object {
        private val state = MutableStateFlow<RingingAlarm?>(null)

        /** 울리기 시작하거나 멈출 때마다 바뀐다. */
        val changes: StateFlow<RingingAlarm?> = state

        var current: RingingAlarm?
            get() = state.value
            set(value) { state.value = value }

        /** 알람 알림이 보이는지. 앱 알림 전체를 껐거나 알람 채널만 껐으면 false. */
        fun notificationVisible(context: Context): Boolean =
            NotificationManagerCompat.from(context).areNotificationsEnabled() &&
                context.getSystemService(NotificationManager::class.java)
                    .getNotificationChannel(WeatherWakeApp.CHANNEL_ALARM)
                    ?.importance != NotificationManager.IMPORTANCE_NONE

        /** 알람 알림이 지금 떠 있는지. 안드로이드 14 부터는 울리는 중에도 밀어서 지울 수 있다. */
        fun notificationShown(context: Context): Boolean = notificationVisible(context) &&
            context.getSystemService(NotificationManager::class.java)
                .activeNotifications.any { it.id == AlarmService.NOTIFICATION_ID }

        /**
         * 앱 화면이 보일 때 알람 화면을 대신 열어야 하는지.
         * 알림이 보이면 시스템이 알람 화면을 띄우므로, 두 번 뜨지 않게 열지 않는다.
         */
        fun shouldOpenScreen(ringing: Boolean, notificationVisible: Boolean, onRingScreen: Boolean): Boolean =
            ringing && !notificationVisible && !onRingScreen
    }
}

/** 알림이 없는 채 알람이 울리는 동안 앱의 어느 화면이든 보이면 알람 화면을 연다. */
class RingScreenOpener : Application.ActivityLifecycleCallbacks {

    override fun onActivityResumed(activity: Activity) {
        val ringing = RingingAlarm.current ?: return
        if (!RingingAlarm.shouldOpenScreen(
                ringing = true,
                notificationVisible = RingingAlarm.notificationShown(activity),
                onRingScreen = activity is AlarmRingActivity
            )
        ) return
        activity.startActivity(ringing.screenIntent(activity))
        // 스플래시를 남겨 두면 2초 뒤 메인 화면이 알람 화면을 덮는다.
        if (activity is SplashActivity) activity.finish()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
