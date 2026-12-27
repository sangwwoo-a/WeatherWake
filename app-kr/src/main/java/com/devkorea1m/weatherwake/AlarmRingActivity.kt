package com.devkorea1m.weatherwake

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import android.graphics.Color
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.devkorea1m.weatherwake.databinding.ActivityAlarmRingBinding
import com.devkorea1m.weatherwake.util.AlarmScheduler
import com.devkorea1m.weatherwake.worker.CheckOutcome
import com.devkorea1m.weatherwake.worker.WeatherCheckLog
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 알람이 울릴 때 보이는 화면.
 *
 * AlarmService 알림의 fullScreenIntent 가 이 Activity 를 띄운다. setShowWhenLocked /
 * setTurnScreenOn 덕분에 화면이 꺼진 잠금 상태에서도 화면을 켜고 잠금 화면 위에 나타나며,
 * 잠금을 풀지 않고 끄기·5분 더를 누를 수 있다. (예전 SYSTEM_ALERT_WINDOW 오버레이 방식은
 * Android 15 / Galaxy S25 대응 때 걷어냈다.)
 * 전체 화면 알림 권한이 없으면 시스템이 알림으로만 보여 주고, 사용자가 알림을 탭하면 열린다.
 * 알림 자체를 거부했으면 울리는 동안 앱을 열 때 [RingScreenOpener] 가 연다.
 *
 * 흐름:
 *  - 끄기 버튼 → AlarmService로 ACTION_DISMISS 전송 → AlarmService가 소리·진동 정지 후
 *    ACTION_FINISH_RING 브로드캐스트 → 이 Activity가 finish()
 *  - 5분 더 버튼 → AlarmService로 ACTION_SNOOZE 전송 → 동일한 흐름으로 finish()
 *  - 알림 "끄기"/"5분 더" 버튼 → AlarmActionReceiver → AlarmService → ACTION_FINISH_RING → finish()
 */
class AlarmRingActivity : AppCompatActivity() {

    private lateinit var b: ActivityAlarmRingBinding
    private var alarmId = -1
    private var isDismissing = false   // 끄기(dismiss)인지 스누즈인지 구분

    /** AlarmService가 완전히 종료됐을 때 받아서 화면을 닫는 수신기 */
    private val finishReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (isDismissing) {
                // 알람 끄기 → 앱 첫 화면(MainActivity)으로 이동
                startActivity(
                    Intent(this@AlarmRingActivity, MainActivity::class.java).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    }
                )
            }
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        // 잠금 화면 위에 Activity 표시 (API 27+)
        setShowWhenLocked(true)
        setTurnScreenOn(true)

        // 구형 API 대비 window flag도 추가
        @Suppress("DEPRECATION")
        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        // 앱 테마는 항상 어두운 색(Material3.Dark)이라, 기기가 라이트 모드여도 시스템 바 아이콘을
        // 밝게 두고 바 배경은 투명하게 한다. (auto 를 쓰면 라이트 모드에서 어두운 아이콘이 어두운 배경 위에 나온다.)
        enableEdgeToEdge(
            statusBarStyle     = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )

        super.onCreate(savedInstanceState)
        b = ActivityAlarmRingBinding.inflate(layoutInflater)
        setContentView(b.root)

        // Edge-to-edge insets 처리
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { view, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, -1)
        val isMoved     = intent.getBooleanExtra(AlarmScheduler.EXTRA_IS_MOVED, false)
        val movedReason = intent.getStringExtra(AlarmScheduler.EXTRA_MOVED_REASON) ?: ""

        // 현재 시각 표시
        b.tvCurrentTime.text = SimpleDateFormat("HH:mm", Locale.KOREA).format(Date())

        // 앞당김 이유 표시
        if (isMoved && movedReason.isNotEmpty()) {
            b.tvReason.text = movedReasonRingText(movedReason)
            b.tvReason.visibility = android.view.View.VISIBLE
        } else if (runCatching { WeatherCheckLog.forRing(this, alarmId) }.getOrNull()?.outcome
                == CheckOutcome.CLEAR) {
            // 맑은 날에도 앱이 날씨를 보고 있었다는 걸 알 수 있게 한다.
            b.tvReason.text = getString(R.string.message_woke_on_time_clear)
            b.tvReason.visibility = android.view.View.VISIBLE
        } else {
            b.tvReason.visibility = android.view.View.GONE
        }

        b.btnDismiss.setOnClickListener {
            isDismissing = true
            sendActionToService(AlarmService.ACTION_DISMISS)
        }
        b.btnSnooze.setOnClickListener { sendActionToService(AlarmService.ACTION_SNOOZE) }

        // ACTION_FINISH_RING 수신기를 onCreate에서 등록하고 onDestroy에서 해제한다.
        // onResume/onPause 쌍을 사용하면 dismiss 버튼 클릭 직후 잠깐 onPause가 호출될 때
        // 수신기가 해제되어 브로드캐스트를 놓치는 버그가 발생할 수 있다.
        val filter = IntentFilter(AlarmService.ACTION_FINISH_RING)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(finishReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(finishReceiver, filter)
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(finishReceiver) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // 동일 인스턴스로 새 알람이 들어오면 alarmId 갱신
        alarmId = intent.getIntExtra(AlarmScheduler.EXTRA_ALARM_ID, alarmId)
    }

    // ─────────────────────────────────────────────────────────

    /**
     * 끄기 / 스누즈 액션을 AlarmService로 전달.
     * AlarmService가 소리·진동 정지 → ACTION_FINISH_RING 브로드캐스트 → finish() 순서로 처리.
     */
    /**
     * 알람 발동 화면용 문구 생성.
     * 신규 데이터(RAIN/SNOW 코드)는 공급자별 완성형 문장을 반환.
     * 레거시 데이터(원문 저장)는 _format 폴백으로 감싸 조사 어색함을 최소화.
     */
    private fun movedReasonRingText(code: String): String = when (code) {
        "RAIN" -> getString(R.string.message_woke_earlier_rain)
        "SNOW" -> getString(R.string.message_woke_earlier_snow)
        else -> getString(R.string.message_woke_earlier, code)
    }

    private fun sendActionToService(action: String) {
        val intent = Intent(this, AlarmService::class.java).apply {
            this.action = action
            putExtra(AlarmService.EXTRA_ALARM_ID_ACTION, alarmId)
        }
        // startService() 사용: dismiss/snooze 액션은 foreground 승격 불필요
        // startForegroundService()를 쓰면 서비스가 종료된 상태에서 재시작될 때
        // startForeground()를 호출하지 않아 ForegroundServiceDidNotStartInTimeException 발생
        startService(intent)
    }
}
