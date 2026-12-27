package com.devkorea1m.weatherwake.sound

/**
 * 고를 수 있는 소리 하나.
 *
 * @param uri  알람에 저장하는 주소. 빈 글자는 "기본 알람음" 이고, 휴대폰에 설정된 알람음을 따라간다.
 * @param name 화면에 보이는 이름
 */
data class AlarmSound(val uri: String, val name: String) {

    /** 같은 소리인지. 주소 뒤에 붙는 제목 정보(?title=…)는 안드로이드 버전에 따라 달라져서 빼고 본다. */
    fun isSameAs(otherUri: String): Boolean = uri.substringBefore('?') == otherUri.substringBefore('?')
}

/** 휴대폰에 들어 있는 소리 */
data class PhoneSounds(val alarms: List<AlarmSound>, val ringtones: List<AlarmSound>) {
    fun find(uri: String): AlarmSound? = (alarms + ringtones).firstOrNull { it.isSameAs(uri) }
}
