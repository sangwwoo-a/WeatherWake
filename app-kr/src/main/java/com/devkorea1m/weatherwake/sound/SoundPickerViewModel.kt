package com.devkorea1m.weatherwake.sound

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** 고른 소리를 화면 회전과 프로세스 종료 뒤에도 기억하고, 휴대폰의 소리 목록을 읽는다. */
class SoundPickerViewModel(app: Application, private val state: SavedStateHandle) : AndroidViewModel(app) {

    val phoneSounds: LiveData<PhoneSounds> get() = _phoneSounds
    private val _phoneSounds = MutableLiveData<PhoneSounds>()

    init {
        viewModelScope.launch(Dispatchers.IO) { _phoneSounds.postValue(SoundLibrary.load(app)) }
    }

    val selectedUri: String get() = state[KEY_URI] ?: ""
    val selectedName: String get() = state[KEY_NAME] ?: ""

    fun select(sound: AlarmSound) {
        state[KEY_URI] = sound.uri
        state[KEY_NAME] = sound.name
    }

    /** 처음 열 때만 알람에 저장된 소리로 시작한다. 빈 주소도 "기본 알람음" 을 고른 것이라 덮어쓰지 않는다. */
    fun startWith(saved: AlarmSound) {
        if (!state.contains(KEY_URI)) select(saved)
    }

    companion object {
        private const val KEY_URI  = "selected_uri"
        private const val KEY_NAME = "selected_name"
    }
}
