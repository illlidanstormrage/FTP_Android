package com.ftpserver.local.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppSettings(
    val autoStart: Boolean = false,
    val keepScreenOn: Boolean = false,
)

object AppSettingsStore {

    private const val KEY_AUTOSTART = "auto_start"
    private const val KEY_KEEP_SCREEN = "keep_screen_on"

    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(ShareStore.FILE, Context.MODE_PRIVATE)
        _settings.value = AppSettings(
            autoStart = prefs.getBoolean(KEY_AUTOSTART, false),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN, false),
        )
    }

    fun current(): AppSettings = _settings.value

    fun setAutoStart(value: Boolean) = commit(_settings.value.copy(autoStart = value))

    fun setKeepScreenOn(value: Boolean) = commit(_settings.value.copy(keepScreenOn = value))

    private fun commit(next: AppSettings) {
        prefs.edit()
            .putBoolean(KEY_AUTOSTART, next.autoStart)
            .putBoolean(KEY_KEEP_SCREEN, next.keepScreenOn)
            .apply()
        _settings.value = next
    }
}
