package com.devkorea1m.weatherwake

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.devkorea1m.weatherwake.data.model.AlarmEntity
import com.devkorea1m.weatherwake.data.model.WeatherConditionType
import com.devkorea1m.weatherwake.data.repository.AppResult
import com.devkorea1m.weatherwake.domain.Region
import com.devkorea1m.weatherwake.domain.WeatherSource
import com.devkorea1m.weatherwake.databinding.ActivityMainBinding
import com.devkorea1m.weatherwake.review.InAppReviewPrompt
import com.devkorea1m.weatherwake.setup.SetupNotice
import com.devkorea1m.weatherwake.setup.SetupStatus
import com.devkorea1m.weatherwake.util.LocationHelper
import com.devkorea1m.weatherwake.viewmodel.AlarmViewModel
import com.devkorea1m.weatherwake.worker.WeatherCheckLog
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : PaperActivity() {

    private lateinit var b: ActivityMainBinding
    private val viewModel: AlarmViewModel by viewModels()
    private val reviewPrompt by lazy { InAppReviewPrompt(this) }

    /** 이번 화면 세션에서 이미 리뷰를 물었는지 — onResume 마다 다시 묻지 않도록. */
    private var reviewRequestedThisSession = false

    private val setupStatus by lazy { SetupStatus(this) }

    /** 알람 저장 직후의 설정 안내가 도는 중인지. 도는 동안에는 리뷰도 안내 카드도 띄우지 않는다. */
    private var setupRunning = false

    /** 방금 저장한 알람이 날씨 연동인지 — 위치를 물을 필요가 있는지 판단한다. */
    private var savedAlarmIsWeatherLinked = false

    /** 정확한 알람 권한 설정 화면에 다녀오는 중인지. */
    private var waitingForExactAlarmSettings = false

    private var currentAlarms: List<AlarmEntity> = emptyList()

    /** 알람 추가·편집 화면. 저장하고 돌아오면 그 알람에 필요한 설정만 이어서 묻는다. */
    private val alarmEditor =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                startSetupAfterSave(
                    result.data?.getBooleanExtra(AlarmSettingActivity.EXTRA_SAVED_WEATHER_LINKED, false) ?: false
                )
            }
        }

    private val adapter = AlarmAdapter(
        onToggle        = { viewModel.toggleEnabled(it) },
        onWeatherToggle = { viewModel.toggleWeather(it) },
        onEdit          = { alarmEditor.launch(Intent(this, AlarmSettingActivity::class.java).apply {
            putExtra("alarm_id", it.id)
        })},
        onDelete = { alarm ->
            confirmDelete(getString(R.string.message_delete_alarm_confirm, alarm.label)) { viewModel.deleteAlarm(alarm) }
        },
        onSelectionChanged = { isActive, count -> updateSelectionBar(isActive, count) }
    )

    // 알림 권한 요청 런처 (Android 13+)
    private val notifPermLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {
            // 허용/거부 무관하게 다음 단계(정확한 알람 권한)로 진행
            askExactAlarmIfNeeded()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enablePaperEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)

        reviewPrompt.recordAppOpen()
        // Edge-to-edge insets 처리
        ViewCompat.setOnApplyWindowInsetsListener(b.root) { view, insets ->
            val systemBars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            view.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        setSupportActionBar(b.toolbar)
        b.toolbar.overflowIcon = ContextCompat.getDrawable(this, R.drawable.ic_more)

        b.rvAlarms.adapter = adapter
        viewModel.alarms.observe(this) {
            currentAlarms = it
            adapter.submitList(it)
            refreshSetupNotice()
        }
        // 90분 안에 울릴 알람은 저장하자마자 날씨를 확인한다. 이 화면을 보는 중에 끝난 결과도
        // 카드에 바로 보여 준다. 화면을 떠나 있던 동안의 결과는 onResume 에서 다시 그린다.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                WeatherCheckLog.savedAlarmIds(this@MainActivity).collect(adapter::refreshCheckResult)
            }
        }
        // 이 화면을 보는 중에 알람이 울리면 지난 확인 결과를 카드에서 바로 뺀다.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                RingingAlarm.changes.collect { adapter.refreshCheckResults() }
            }
        }

        b.fabAdd.setOnClickListener {
            alarmEditor.launch(Intent(this, AlarmSettingActivity::class.java))
        }

        b.btnLocation.setOnClickListener {
            startActivity(Intent(this, LocationSettingActivity::class.java))
        }

        // 날씨 새로고침 — 알람은 원래 시각 90분 전 자동 체크지만,
        // 사용자가 수시로 현재 날씨를 확인하고 싶을 수 있어 수동 새로고침 제공.
        b.btnRefreshWeather.setOnClickListener {
            if (!b.btnRefreshWeather.isEnabled) return@setOnClickListener
            // 연타 방지: 2초간 비활성 + 아이콘 회전 피드백
            b.btnRefreshWeather.isEnabled = false
            b.btnRefreshWeather.animate()
                .rotationBy(360f)
                .setDuration(700)
                .withEndAction { b.btnRefreshWeather.rotation = 0f }
                .start()
            b.btnRefreshWeather.postDelayed({ b.btnRefreshWeather.isEnabled = true }, 2000)
            refreshWeatherCard()
        }

        // 날씨 데이터 출처 — 초기 placeholder (로케일 기본값). 실제 attribution 은
        // refreshWeatherCard() 가 공급자 호출 후 snapshot.sources 로 다시 주입.
        // 여기서 Region 으로 추측하는 이유: 첫 프레임에 "OpenWeatherMap 제공" 같은
        // 텍스트가 빈 공간 없이 보이도록 하기 위함 (한 프레임이라도 공란 방지).
        setupWeatherAttributionByRegion(Region.KR)

        // DevKorea1m 브랜드 워터마크 — "Built by DevKorea[1m]" 형태, "1m"은 YouTube Red, 탭 시 홈페이지
        setupBrandWatermark()

        // 선택된 알람 일괄 삭제
        b.btnDeleteSelected.setOnClickListener {
            val ids = adapter.getSelectedIds()
            if (ids.isEmpty()) return@setOnClickListener
            confirmDelete(getString(R.string.message_delete_alarms_confirm, ids.size)) {
                viewModel.deleteAlarmsByIds(ids)
                adapter.clearSelection()
            }
        }
        // 첫 실행에서는 아무 권한도 묻지 않는다. 알람을 저장할 때 그 알람에 필요한 것만 묻고
        // (startSetupAfterSave), 나머지는 안내 카드로 하나씩 보여 준다 (refreshSetupNotice).
    }

    override fun onResume() {
        super.onResume()
        // 정확한 알람 권한 설정 화면에서 돌아온 경우 다음 단계로
        if (waitingForExactAlarmSettings) {
            waitingForExactAlarmSettings = false
            askLocationIfNeeded()
        }
        refreshWeatherCard()
        refreshSetupNotice()
        // 화면을 떠나 있는 동안 날씨 확인이 돌았을 수 있으니 카드의 확인 결과를 다시 그린다.
        adapter.refreshCheckResults()
        maybeRequestReview()
    }

    /**
     * 리뷰 요청 — 조건(비·눈 때문에 알람이 일찍 울렸거나 며칠 이상 알람으로 일어났고 · 쿨다운
     * 경과)이 맞을 때만 묻는다. 판단과 기록은 [InAppReviewPrompt] 안에 있다.
     */
    private fun maybeRequestReview() {
        if (reviewRequestedThisSession || setupRunning) return
        if (!reviewPrompt.isDue()) return
        lifecycleScope.launch {
            // 화면이 먼저 그려지고 날씨 카드가 채워질 틈을 준다. 그 사이에 사용자가
            // 다른 화면으로 넘어가면 묻지 않는다.
            delay(REVIEW_PROMPT_DELAY_MS)
            if (isFinishing || isDestroyed || setupRunning) return@launch
            reviewRequestedThisSession = true
            reviewPrompt.requestIfDue(this@MainActivity)
        }
    }

    // ─── 뒤로가기: 선택 모드 해제 ────────────────────────
    override fun onBackPressed() {
        if (adapter.isSelectionMode) {
            adapter.clearSelection()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    // ─── 툴바 오버플로 메뉴 (개인정보처리방침 / 이용약관) ────
    // Play Console 정책상 법적 문서는 앱 내에서 접근 가능해야 함.
    // 메인 화면이 이미 빡빡해서 3점 메뉴로만 노출.
    override fun onCreateOptionsMenu(menu: android.view.Menu?): Boolean {
        menuInflater.inflate(R.menu.menu_main, menu)
        // 시험용 메뉴는 debug 빌드에만 있다 (src/debug, src/release 의 DebugMenu).
        menu?.let { DebugMenu.addTo(it, this) { b.btnRefreshWeather.performClick() } }
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean = when (item.itemId) {
        R.id.menu_paper_style -> {
            showPaperStylePicker(); true
        }
        R.id.menu_privacy_policy -> {
            openUrl(getString(R.string.url_privacy_policy)); true
        }
        R.id.menu_terms_of_service -> {
            openUrl(getString(R.string.url_terms_of_service)); true
        }
        else -> super.onOptionsItemSelected(item)
    }

    private fun confirmDelete(question: String, onDelete: () -> Unit) {
        showPaperDialog(
            title = question,
            sideBySide = true,
            buttons = listOf(
                DialogButton(R.string.action_cancel),
                DialogButton(R.string.action_delete_confirm, primary = true, onClick = onDelete),
            ),
        )
    }

    // ─── 선택 모드 UI 업데이트 ───────────────────────────
    private fun updateSelectionBar(isActive: Boolean, count: Int) {
        if (isActive) {
            b.selectionBar.visibility = android.view.View.VISIBLE
            b.fabAdd.isVisible = false
            b.tvSelectionCount.text = getString(R.string.label_alarm_count_selected, count)
        } else {
            b.selectionBar.visibility = android.view.View.GONE
            b.fabAdd.isVisible = true
        }
    }

    // ─── 알람 저장 직후의 설정 안내 ───────────────────────
    // 순서: ① 알림 → ② 정확한 알람 (Android 12 에서 꺼 둔 경우만) → ③ 날씨를 볼 지역
    //
    // 셋 다 방금 저장한 알람이 제대로 울리고 앞당겨지는 데 꼭 필요한 것이다. 이미 되어 있으면
    // 건너뛰므로, 대부분의 기기에서는 처음 한 번 알림과 지역만 묻는다.
    // 전체 화면 알림과 절전 예외는 여기서 묻지 않고 안내 카드로만 보여 준다.

    private fun startSetupAfterSave(weatherLinked: Boolean) {
        setupRunning = true
        savedAlarmIsWeatherLinked = weatherLinked
        refreshSetupNotice()
        askNotificationsIfNeeded()
    }

    private fun askNotificationsIfNeeded() {
        // 시스템 권한 창을 바로 띄우지 않고 용도와 광고 비사용 약속을 먼저 설명한다.
        // 맥락 없이 시스템 창이 뜨면 거부부터 누르는 경향이 강하다는 테스터 피드백 반영.
        if (canRequestNotificationPermission() && !setupStatus.wasAsked(SetupNotice.NOTIFICATION)) {
            showNotificationRationaleThenRequest()
        } else {
            askExactAlarmIfNeeded()
        }
    }

    private fun canRequestNotificationPermission() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED

    /** 알림 권한 사전 안내 → 확인 시 시스템 권한 창. "나중에" 를 누르면 다음 단계로 넘어간다. */
    private fun showNotificationRationaleThenRequest() {
        setupStatus.markAsked(SetupNotice.NOTIFICATION)
        showPaperDialog(
            title = getString(R.string.message_notif_rationale_title),
            message = getString(R.string.message_notif_rationale_body),
            cancelable = false,   // 외부 탭으로 닫히지 않음 — 사용자가 명시적 선택
            buttons = listOf(
                DialogButton(R.string.action_notif_rationale_proceed, primary = true) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        // TIRAMISU 미만에선 권한 요청 불필요. 정상 경로상 도달하지 않지만 방어.
                        askExactAlarmIfNeeded()
                    }
                },
                DialogButton(R.string.action_notif_rationale_later) { askExactAlarmIfNeeded() },
            ),
        )
    }

    private fun askExactAlarmIfNeeded() {
        // 이 권한이 없으면 알람 등록이 거부돼 아예 울리지 않는다. 그래서 저장할 때마다 확인한다.
        // Android 13+ 는 USE_EXACT_ALARM 으로 자동 허용이라 이 창이 뜨지 않는다.
        if (setupStatus.exactAlarmAllowed()) {
            askLocationIfNeeded()
            return
        }
        showPaperDialog(
            title = getString(R.string.message_exact_alarm_permission_title),
            message = getString(R.string.message_exact_alarm_permission_body),
            cancelable = false,
            buttons = listOf(
                DialogButton(R.string.action_open_settings, primary = true) {
                    // 허용하면 시스템이 BootReceiver 를 깨워 켜 둔 알람을 모두 다시 등록한다.
                    waitingForExactAlarmSettings = openExactAlarmSettings()
                    if (!waitingForExactAlarmSettings) askLocationIfNeeded()
                },
                DialogButton(R.string.action_allow_later) { askLocationIfNeeded() },
            ),
        )
    }

    private fun askLocationIfNeeded() {
        if (savedAlarmIsWeatherLinked && !setupStatus.hasSavedLocation() &&
            !setupStatus.wasAsked(SetupNotice.LOCATION)) {
            showLocationChoice()
        } else {
            finishSetup()
        }
    }

    /** 날씨를 볼 지역 정하기. 위치 권한은 "현재 위치 사용" 을 고른 뒤에만 묻는다. */
    private fun showLocationChoice() {
        setupStatus.markAsked(SetupNotice.LOCATION)
        showPaperDialog(
            title = getString(R.string.setup_location_dialog_title),
            message = getString(R.string.setup_location_dialog_body),
            cancelable = false,
            buttons = listOf(
                DialogButton(R.string.action_use_current_location, primary = true) {
                    finishSetup()
                    startActivity(Intent(this, LocationSettingActivity::class.java)
                        .putExtra(LocationSettingActivity.EXTRA_DETECT_NOW, true))
                },
                DialogButton(R.string.action_choose_city) {
                    finishSetup()
                    startActivity(Intent(this, LocationSettingActivity::class.java))
                },
                DialogButton(R.string.action_allow_later) { finishSetup() },
            ),
        )
    }

    private fun finishSetup() {
        setupRunning = false
        refreshSetupNotice()
    }

    // ─── 설정 안내 카드 ──────────────────────────────────

    /** 켜 둔 알람에 영향을 주는 설정이 빠져 있으면 가장 중요한 것 하나만 보여 준다. */
    private fun refreshSetupNotice() {
        val notice = if (setupRunning) null else setupStatus.nextNotice(currentAlarms)
        if (notice == null) {
            b.cardSetup.visibility = View.GONE
            return
        }
        b.tvSetupMessage.setText(
            when (notice) {
                SetupNotice.NOTIFICATION -> R.string.setup_notice_notification
                SetupNotice.EXACT_ALARM  -> R.string.setup_notice_exact_alarm
                SetupNotice.LOCATION     -> R.string.setup_notice_location
                SetupNotice.FULL_SCREEN  -> R.string.setup_notice_full_screen
                SetupNotice.BATTERY      -> R.string.setup_notice_battery
            }
        )
        b.btnSetupAction.setText(
            if (notice == SetupNotice.LOCATION) R.string.action_set_location else R.string.action_open_settings
        )
        b.btnSetupAction.setOnClickListener { openSetup(notice) }
        b.btnSetupLater.setOnClickListener {
            setupStatus.snooze(notice)
            refreshSetupNotice()
        }
        b.cardSetup.visibility = View.VISIBLE
    }

    private fun openSetup(notice: SetupNotice) {
        val packageUri = Uri.parse("package:$packageName")
        when (notice) {
            SetupNotice.NOTIFICATION -> openSettings(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            )
            SetupNotice.EXACT_ALARM -> openExactAlarmSettings()
            SetupNotice.LOCATION -> showLocationChoice()
            SetupNotice.FULL_SCREEN ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    openSettings(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri))
                }
            SetupNotice.BATTERY -> {
                @SuppressLint("BatteryLife")
                val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri)
                openSettings(intent)
            }
        }
    }

    private fun openExactAlarmSettings(): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && openSettings(
            Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName"))
        )

    /** 일부 제조사 기기에는 특정 설정 화면이 없다. 없으면 앱이 죽지 않게 false 만 돌려준다. */
    private fun openSettings(intent: Intent): Boolean = try {
        startActivity(intent)
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    // ─── 권한 헬퍼 ───────────────────────────────────────

    private fun weatherPicture(type: WeatherConditionType) = when (type) {
        WeatherConditionType.RAIN  -> R.drawable.weather_rain
        WeatherConditionType.SNOW  -> R.drawable.weather_snow
        WeatherConditionType.CLEAR -> R.drawable.weather_sun
    }

    /**
     * "비가 오고 있어요 ☔ · 안전우선 반영" → 덧붙은 말은 가운데 점 없이 아랫줄에 작게 쓴다.
     * 문장 끝의 그림문자는 옆의 그림과 겹치므로 뺀다.
     */
    private fun weatherSentence(description: String): CharSequence {
        val text = description.replace(PICTOGRAPH, "")
        val sentence = text.substringBefore(" · ")
        val note = text.substringAfter(" · ", "")
        if (note.isEmpty()) return sentence
        return SpannableStringBuilder("$sentence\n$note").apply {
            val start = sentence.length + 1
            setSpan(RelativeSizeSpan(0.82f), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(
                ForegroundColorSpan(ContextCompat.getColor(this@MainActivity, R.color.ink_sub)),
                start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }
    }

    /** 날씨 칸의 기온과 그림. 모르면 둘 다 null 로 불러 지난 날씨가 남지 않게 한다. */
    private fun showWeather(tempCelsius: Double?, type: WeatherConditionType?) {
        b.tvWeatherTemp.text = tempCelsius?.let { "%.1f°".format(it) }
        b.tvWeatherTemp.visibility = if (tempCelsius == null) View.GONE else View.VISIBLE
        b.ivWeather.setImageResource(type?.let(::weatherPicture) ?: R.drawable.weather_unknown)
    }

    private fun hasLocationPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    // ─── 날씨 카드 ────────────────────────────────────────

    private fun refreshWeatherCard() {
        lifecycleScope.launch {
            runCatching {
                val latLon = if (LocationHelper.isUseGps(this@MainActivity) && hasLocationPermission()) {
                    LocationHelper.getCurrentLocation(this@MainActivity)
                        ?: LocationHelper.getSavedLocation(this@MainActivity)
                } else {
                    LocationHelper.getSavedLocation(this@MainActivity)
                }

                if (latLon == null) {
                    b.tvWeatherStatus.text = getString(R.string.message_location_set_to)
                    b.tvWeatherCity.text   = getString(R.string.label_location_not_set)
                    showWeather(null, null)
                    return@runCatching
                }

                b.tvWeatherCity.text   = latLon.label
                b.tvWeatherStatus.text = getString(R.string.message_checking_weather)
                // 로딩 중엔 Region 추측 기반 placeholder. 응답 후 실제 sources 로 교체.
                setupWeatherAttributionByRegion(Region.fromCoordinates(latLon.lat, latLon.lon))

                when (val result = com.devkorea1m.weatherwake.runtime.WeatherWakeRuntime
                    .weatherProvider.getCurrentWeather(lat = latLon.lat, lon = latLon.lon)) {
                    is AppResult.Success -> {
                        val weather = result.data
                        b.tvWeatherStatus.text = weatherSentence(weather.description)
                        showWeather(weather.tempCelsius, weather.conditionType)
                        // 수동 선택 시 사용자가 고른 라벨 유지, GPS 자동감지일 때만 OWM 반환값 사용
                        // OWM은 좌표 인근의 임의 dong 단위를 반환할 수 있어 사용자 의도와 어긋날 수 있음
                        b.tvWeatherCity.text   = if (LocationHelper.isUseGps(this@MainActivity)) {
                            weather.cityName
                        } else {
                            latLon.label
                        }
                        // 정직한 attribution: Region 이 아니라 **실제로 값을 준 공급자** 기준.
                        // 예) Monterrey(US 박스 안) 에서 NWS 404 → OWM 단독 → sources={OWM}
                        //     → "OpenWeatherMap 제공" 으로 정확히 표시.
                        setupWeatherAttributionBySources(weather.sources)
                    }
                    is AppResult.NetworkError -> {
                        b.tvWeatherStatus.text = getString(R.string.message_weather_server_error, result.code)
                        showWeather(null, null)
                    }
                    is AppResult.Error -> {
                        b.tvWeatherStatus.text = result.message
                        showWeather(null, null)
                    }
                }
            }.onFailure { e ->
                // 어떤 예외도 앱을 죽이지 않도록 방어
                e.printStackTrace()
                runCatching {
                    b.tvWeatherStatus.text = getString(R.string.message_error_occurred)
                    showWeather(null, null)
                }
            }
        }
    }

    /**
     * 상단 날씨 카드 하단의 출처 표시.
     *
     * **이 함수군은 UI 의 attribution 을 다루는 유일한 경로**이며, 두 형태로 제공:
     *  - [setupWeatherAttributionByRegion]: 공급자 호출 **전** placeholder (로딩 중 공백 방지)
     *  - [setupWeatherAttributionBySources]: 공급자 호출 **후** 진실 (snapshot.sources 기반)
     *
     * 사용자에게 보이는 최종 attribution 은 항상 후자여야 한다. 전자는 잠깐의
     * 로딩 프레임에서만 유효하며, 응답이 오면 즉시 덮어써진다.
     */
    private fun setupWeatherAttributionByRegion(region: Region) {
        // Region 은 "시도할" 공급자 집합을 표현. 최선의 추측이므로 "실제" 와
        // 다를 수 있음을 의식하고 placeholder 로만 사용.
        val guessedSources = when (region) {
            Region.KR    -> setOf(WeatherSource.KMA, WeatherSource.OWM)
            Region.US    -> setOf(WeatherSource.NWS, WeatherSource.OWM)
            Region.OTHER -> setOf(WeatherSource.OWM)
        }
        renderAttribution(guessedSources)
    }

    /**
     * **정직한** attribution — [WeatherSnapshot.sources] 기반.
     *
     * 예) Monterrey(US 박스 안이지만 멕시코 도시):
     *   - Region 라우팅은 US 로 NWS 를 시도하지만
     *   - NWS 가 404 → CrossValidatingWeatherProvider 가 OWM 폴백
     *   - snapshot.sources == {OWM} → UI 는 "OpenWeatherMap 제공" 정확히 표시
     *
     * sources 가 비어있으면 (Worker 시뮬레이션 등 비정상 경로) OWM 로 폴백 —
     * "모름" 을 표시하기보다 가장 범용적인 공급자 라벨이 안전.
     */
    private fun setupWeatherAttributionBySources(sources: Set<WeatherSource>) {
        val effective = sources.ifEmpty { setOf(WeatherSource.OWM) }
        renderAttribution(effective)
    }

    /**
     * [sources] 집합 → 문자열 + ClickableSpan 으로 구성한 후 TextView 주입.
     *
     * 문자열 선택 기준:
     *  - {KMA, OWM}  → "기상청 국가기후데이터센터 + OpenWeatherMap 교차 검증 중"
     *  - {NWS, OWM}  → "NWS + OpenWeatherMap 교차 검증 중"
     *  - {OWM}       → "OpenWeatherMap 제공"
     *  - {KMA}       → "기상청 국가기후데이터센터" (OWM 실패 상황 — 드물지만 있을 수 있음)
     *  - {NWS}       → "NWS"
     *  - {}          → 호출부에서 이미 OWM 으로 폴백했으니 여기 도달 시엔 {OWM}
     *
     * ClickableSpan 은 각 공급자명에 적용 — 약관(공공데이터포털·OWM·NWS)상 출처
     * 링크 요구를 만족. 밑줄·파란색은 제거해 본문과 톤 통일.
     */
    private fun renderAttribution(sources: Set<WeatherSource>) {
        val full = getString(
            when {
                sources.containsAll(listOf(WeatherSource.KMA, WeatherSource.OWM)) -> R.string.weather_attribution_kr
                sources.containsAll(listOf(WeatherSource.NWS, WeatherSource.OWM)) -> R.string.weather_attribution_us
                sources == setOf(WeatherSource.OWM) -> R.string.weather_attribution_global
                sources == setOf(WeatherSource.KMA) -> R.string.weather_attribution_kma
                sources == setOf(WeatherSource.NWS) -> R.string.weather_attribution_nws
                else -> R.string.weather_attribution_global   // 방어 폴백
            }
        )

        val sb = SpannableStringBuilder(full)

        // 기본 ClickableSpan 은 시스템 링크색(파란색) + 밑줄을 강제로 덧씌워 주변 텍스트와
        // 시각적 불일치가 생긴다. 여기선 공급자 표기 자체가 문장의 일부로 읽히길 원하므로
        // updateDrawState 로 링크 스타일을 제거.
        fun linkSpan(url: String) = object : ClickableSpan() {
            override fun onClick(widget: View) { openUrl(url) }
            override fun updateDrawState(ds: android.text.TextPaint) {
                ds.isUnderlineText = false
            }
        }

        // 실제 sources 에 포함된 공급자만 링크 span 적용 — 약관 의무 이행.
        val spans: List<Pair<String, String>> = buildList {
            if (WeatherSource.KMA in sources) add(getString(R.string.weather_attribution_kma) to "https://data.kma.go.kr")
            if (WeatherSource.NWS in sources) add(getString(R.string.weather_attribution_nws) to "https://www.weather.gov")
            if (WeatherSource.OWM in sources) add(getString(R.string.weather_attribution_owm) to "https://openweathermap.org")
        }
        spans.forEach { (name, url) ->
            val start = full.indexOf(name)
            if (start >= 0) {
                sb.setSpan(linkSpan(url), start, start + name.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }

        b.tvWeatherAttribution.text = sb
        // ClickableSpan 이 탭을 받으려면 LinkMovementMethod 가 필수
        b.tvWeatherAttribution.movementMethod = LinkMovementMethod.getInstance()
    }

    /** URL 열기 — 크래시 방지 (브라우저 없는 기기 대응) */
    private fun openUrl(url: String) {
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    /**
     * DevKorea1m 브랜드 워터마크 설정.
     * "Built by" + 4px spacer + "DevKorea"(onSurface) + "1m"(YouTube Red)
     * - "1m" 색상은 #FF0000 (브랜드 가이드). 연필 모양에서만 검정
     * - 탭 시 브랜드 홈페이지 열기, 실패 시 앱 크래시 방지
     * - contentDescription으로 TalkBack 대응
     */
    private fun setupBrandWatermark() {
        val builtBy = getString(R.string.brand_built_by)
        val prefix  = getString(R.string.brand_name_prefix)   // "DevKorea"
        val accent  = getString(R.string.brand_name_accent)   // "1m"

        val builtByColor = ContextCompat.getColor(this, R.color.ink_sub)
        val baseColor    = ContextCompat.getColor(this, R.color.ink)
        val accentColor  = ContextCompat.getColor(this, R.color.brand_accent)

        val sb = SpannableStringBuilder()
        // "Built by " (Medium weight, 회색)
        val builtByStart = sb.length
        sb.append(builtBy)
        sb.append(" ")
        sb.setSpan(ForegroundColorSpan(builtByColor), builtByStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        // "DevKorea" (SemiBold, onSurface)
        val prefixStart = sb.length
        sb.append(prefix)
        sb.setSpan(ForegroundColorSpan(baseColor), prefixStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(StyleSpan(Typeface.BOLD), prefixStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        // "1m" (YouTube Red 고정)
        val accentStart = sb.length
        sb.append(accent)
        sb.setSpan(ForegroundColorSpan(accentColor), accentStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        sb.setSpan(StyleSpan(Typeface.BOLD), accentStart, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)

        b.tvBrandWatermark.text = sb

        b.tvBrandWatermark.setOnClickListener {
            runCatching {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.brand_url))))
            }
        }
    }

    private companion object {
        /** 메인 화면과 날씨 카드가 그려질 시간. */
        const val REVIEW_PROMPT_DELAY_MS = 2500L

        val PICTOGRAPH = Regex(" ?[\\x{2600}-\\x{27BF}\\x{1F300}-\\x{1FAFF}]\\x{FE0F}?")
    }
}
