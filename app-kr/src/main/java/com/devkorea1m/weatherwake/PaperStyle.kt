package com.devkorea1m.weatherwake

import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.content.edit
import com.devkorea1m.weatherwake.util.ArmedAlarms

/**
 * 사용자가 고르는 화면 색상.
 *
 * 색과 그림을 같은 이름으로 다른 자원 폴더에 넣어 두어, 화면 코드는 어느 색상인지 몰라도 된다.
 * 폴더 이름은 빌려 쓴 것이다. 기기의 어두운 모드와는 상관없다.
 * - 연필: `-night`
 * - 어두운 색: `-appliance` (휴대폰에는 없는 기기 종류라 저절로 켜질 일이 없다)
 */
enum class PaperStyle(private val nightMode: Int, private val uiType: Int) {
    COLOR(AppCompatDelegate.MODE_NIGHT_NO, Configuration.UI_MODE_TYPE_NORMAL),
    PENCIL(AppCompatDelegate.MODE_NIGHT_YES, Configuration.UI_MODE_TYPE_NORMAL),
    DARK(AppCompatDelegate.MODE_NIGHT_NO, Configuration.UI_MODE_TYPE_APPLIANCE);

    /** 앱이 켜질 때 부른다. 화면마다 쓸 자원은 [PaperActivity] 가 맞춘다. */
    fun apply() = AppCompatDelegate.setDefaultNightMode(nightMode)

    /** [activity] 를 이 색상으로 다시 그린다. */
    fun applyTo(activity: Activity) {
        val nightChanges = AppCompatDelegate.getDefaultNightMode() != nightMode
        applySplash(activity)
        apply()
        if (!nightChanges) activity.recreate()   // 바뀌면 AppCompat 이 다시 그린다
    }

    /** 안드로이드 12 이상이 앱보다 먼저 띄우는 아이콘 화면의 바탕을 맞춘다. 다음에 켤 때부터 보인다. */
    fun applySplash(activity: Activity) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            activity.splashScreen.setSplashScreenTheme(
                if (this == DARK) R.style.Theme_WeatherWake_Splash_Dark else R.style.Theme_WeatherWake_Splash
            )
        }
    }

    private val uiMode =
        uiType or if (nightMode == AppCompatDelegate.MODE_NIGHT_YES) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO

    /**
     * 화면에 덧씌울 설정. [PaperActivity] 가 쓴다.
     * 연필(`-night`)도 여기서 함께 정한다. AppCompat 에만 맡기면 다른 화면에 다녀온 뒤 새로 꺼내는 그림이 주황으로 나온다.
     */
    fun screenConfig() = Configuration().also { it.uiMode = uiMode }

    fun save(context: Context) = prefs(context).edit { putString(KEY, name) }

    /** 지금 색상과 상관없이 이 색상의 자원을 꺼내 쓰는 Context. 고르는 창의 견본에 쓴다. */
    fun contextOf(context: Context): Context {
        val config = Configuration(context.resources.configuration)
        config.uiMode = uiMode
        return context.createConfigurationContext(config)
    }

    companion object {
        private const val KEY = "style"
        private fun prefs(context: Context) = context.getSharedPreferences("paper_style", Context.MODE_PRIVATE)

        /** 재부팅 뒤 비밀번호를 풀기 전에는 저장소를 열 수 없어 기본 색상을 쓴다. */
        fun saved(context: Context): PaperStyle =
            if (ArmedAlarms.isUnlocked(context)) fromName(prefs(context).getString(KEY, null)) else COLOR

        /** 저장한 적이 없거나 모르는 값이면 기본 색상 */
        fun fromName(name: String?): PaperStyle = entries.firstOrNull { it.name == name } ?: COLOR
    }
}

/** 앱의 모든 화면. 고른 [PaperStyle] 의 자원으로 그린다. */
abstract class PaperActivity : AppCompatActivity() {
    override fun attachBaseContext(newBase: Context) {
        applyOverrideConfiguration(PaperStyle.saved(newBase).screenConfig())
        super.attachBaseContext(newBase)
    }
}
