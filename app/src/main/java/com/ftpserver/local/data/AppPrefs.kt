package com.ftpserver.local.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.random.Random

data class ServerSettings(
    val port: Int = 2121,
    val username: String = "ftp",
    val password: String = "",
    val anonymous: Boolean = false,
    val readOnly: Boolean = false,
    val rootPath: String = "",
    val autoStart: Boolean = false,
    val keepScreenOn: Boolean = false,
)

object AppPrefs {

    private const val FILE = "ftp_settings"
    private const val KEY_PORT = "port"
    private const val KEY_USER = "username"
    private const val KEY_PASS = "password"
    private const val KEY_ANON = "anonymous"
    private const val KEY_READONLY = "read_only"
    private const val KEY_ROOT = "root_path"
    private const val KEY_AUTOSTART = "auto_start"
    private const val KEY_KEEP_SCREEN = "keep_screen_on"

    private lateinit var prefs: SharedPreferences
    private val _settings = MutableStateFlow(ServerSettings())
    val settings: StateFlow<ServerSettings> = _settings.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        _settings.value = load()
    }

    fun defaultRoot(): String = Environment.getExternalStorageDirectory().absolutePath

    fun update(transform: (ServerSettings) -> ServerSettings) {
        val next = transform(_settings.value)
        prefs.edit()
            .putInt(KEY_PORT, next.port)
            .putString(KEY_USER, next.username)
            .putString(KEY_PASS, next.password)
            .putBoolean(KEY_ANON, next.anonymous)
            .putBoolean(KEY_READONLY, next.readOnly)
            .putString(KEY_ROOT, next.rootPath)
            .putBoolean(KEY_AUTOSTART, next.autoStart)
            .putBoolean(KEY_KEEP_SCREEN, next.keepScreenOn)
            .apply()
        _settings.value = next
    }

    fun current(): ServerSettings = _settings.value

    private fun load(): ServerSettings {
        if (!prefs.contains(KEY_PASS)) {
            prefs.edit().putString(KEY_PASS, randomPassword()).apply()
        }
        return ServerSettings(
            port = prefs.getInt(KEY_PORT, 2121),
            username = prefs.getString(KEY_USER, "ftp").orEmpty().ifBlank { "ftp" },
            password = prefs.getString(KEY_PASS, "").orEmpty(),
            anonymous = prefs.getBoolean(KEY_ANON, false),
            readOnly = prefs.getBoolean(KEY_READONLY, false),
            rootPath = prefs.getString(KEY_ROOT, null) ?: defaultRoot(),
            autoStart = prefs.getBoolean(KEY_AUTOSTART, false),
            keepScreenOn = prefs.getBoolean(KEY_KEEP_SCREEN, false),
        )
    }

    private fun randomPassword(): String {
        val alphabet = "abcdefghijkmnpqrstuvwxyz23456789"
        return (1..6).map { alphabet[Random.nextInt(alphabet.length)] }.joinToString("")
    }

    fun resetPassword() {
        update { it.copy(password = randomPassword()) }
    }

    fun setPort(port: Int) = update { it.copy(port = port) }
    fun setUsername(name: String) = update { it.copy(username = name) }
    fun setPassword(value: String) = update { it.copy(password = value) }
    fun setAnonymous(value: Boolean) = update { it.copy(anonymous = value) }
    fun setReadOnly(value: Boolean) = update { it.copy(readOnly = value) }
    fun setRoot(path: String) = update { it.copy(rootPath = path) }
    fun setAutoStart(value: Boolean) = update { it.copy(autoStart = value) }
    fun setKeepScreenOn(value: Boolean) = update { it.copy(keepScreenOn = value) }

    fun toggleBoolean(key: String, value: Boolean) {
        update { current -> when (key) {
            KEY_ANON -> current.copy(anonymous = value)
            KEY_READONLY -> current.copy(readOnly = value)
            KEY_AUTOSTART -> current.copy(autoStart = value)
            else -> current
        } }
    }

    fun mutate(transform: (ServerSettings) -> ServerSettings) {
        _settings.update { transform(it) }
    }
}
