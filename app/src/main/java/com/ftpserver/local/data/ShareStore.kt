package com.ftpserver.local.data

import android.content.Context
import android.content.SharedPreferences
import android.os.Environment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object ShareStore {

    const val MAX_PROFILES = 8

    const val FILE = "ftp_settings"

    private const val KEY_PROFILES = "profiles_v2"
    private const val KEY_SCHEMA = "schema_version"
    private const val SCHEMA = 2

    private const val LEGACY_PORT = "port"
    private const val LEGACY_USER = "username"
    private const val LEGACY_PASS = "password"
    private const val LEGACY_ANON = "anonymous"
    private const val LEGACY_READONLY = "read_only"
    private const val LEGACY_ROOT = "root_path"

    private lateinit var prefs: SharedPreferences
    private val _profiles = MutableStateFlow<List<ShareProfile>>(emptyList())
    val profiles: StateFlow<List<ShareProfile>> = _profiles.asStateFlow()

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        val stored = ShareCodec.decode(prefs.getString(KEY_PROFILES, null))
        val next = stored ?: listOf(bootstrap())
        _profiles.value = next
        persist(next)
        ServerStatus.sync(next)
    }

    fun defaultRoot(): String = Environment.getExternalStorageDirectory().absolutePath

    fun current(): List<ShareProfile> = _profiles.value

    fun firstOrNull(): ShareProfile? = _profiles.value.firstOrNull()

    fun enabled(): List<ShareProfile> = _profiles.value.filter { it.enabled }

    fun find(id: String): ShareProfile? = _profiles.value.firstOrNull { it.id == id }

    fun add(profile: ShareProfile): ShareIssue? {
        val current = _profiles.value
        if (current.size >= MAX_PROFILES) return ShareIssue.LimitReached
        profile.issue(current)?.let { return it }
        commit(current + profile)
        return null
    }

    fun update(profile: ShareProfile): ShareIssue? {
        val current = _profiles.value
        if (current.none { it.id == profile.id }) return ShareIssue.NotFound
        profile.issue(current)?.let { return it }
        commit(current.map { if (it.id == profile.id) profile else it })
        return null
    }

    fun remove(id: String) {
        val current = _profiles.value
        if (current.none { it.id == id }) return
        commit(current.filterNot { it.id == id })
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val current = _profiles.value
        if (current.none { it.id == id }) return
        commit(current.map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    fun replaceAll(next: List<ShareProfile>) {
        commit(next)
    }

    private fun commit(next: List<ShareProfile>) {
        _profiles.value = next
        persist(next)
        ServerStatus.sync(next)
    }

    private fun persist(list: List<ShareProfile>) {
        prefs.edit()
            .putString(KEY_PROFILES, ShareCodec.encode(list))
            .putInt(KEY_SCHEMA, SCHEMA)
            .apply()
    }

    private fun bootstrap(): ShareProfile {
        val legacy = readLegacy()
        return if (legacy == null) {
            ShareProfile.create(emptyList(), defaultRoot())
        } else {
            ShareMigration.fromLegacy(legacy, defaultRoot())
        }
    }

    private fun readLegacy(): LegacySettings? {
        if (!prefs.contains(LEGACY_PORT) && !prefs.contains(LEGACY_PASS)) return null
        return LegacySettings(
            port = prefs.getInt(LEGACY_PORT, ShareProfile.DEFAULT_PORT),
            username = prefs.getString(LEGACY_USER, "ftp").orEmpty().ifBlank { "ftp" },
            password = prefs.getString(LEGACY_PASS, "").orEmpty(),
            anonymous = prefs.getBoolean(LEGACY_ANON, false),
            readOnly = prefs.getBoolean(LEGACY_READONLY, false),
            rootPath = prefs.getString(LEGACY_ROOT, "").orEmpty(),
        )
    }
}
