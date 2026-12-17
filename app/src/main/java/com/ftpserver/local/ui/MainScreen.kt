package com.ftpserver.local.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ftpserver.local.data.AppSettingsStore
import com.ftpserver.local.data.ServerLog
import com.ftpserver.local.data.ServerStatus
import com.ftpserver.local.data.ShareProfile
import com.ftpserver.local.data.ShareStore
import com.ftpserver.local.service.FtpService

fun hasAllFilesAccess(context: Context): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        return Environment.isExternalStorageManager()
    }
    return ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
        PackageManager.PERMISSION_GRANTED
}

fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED
}

private sealed interface Screen {
    data object Home : Screen
    data class Edit(val profile: ShareProfile, val isNew: Boolean) : Screen
}

@Composable
fun MainScreen(
    onOpenStorageSettings: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenKeepAwake: () -> Unit,
) {
    val context = LocalContext.current
    val profiles by ShareStore.profiles.collectAsStateWithLifecycle()
    val states by ServerStatus.states.collectAsStateWithLifecycle()
    val status by ServerStatus.state.collectAsStateWithLifecycle()
    val logs by ServerLog.lines.collectAsStateWithLifecycle()
    val settings by AppSettingsStore.settings.collectAsStateWithLifecycle()

    var allFiles by remember { mutableStateOf(hasAllFilesAccess(context)) }
    var notifications by remember { mutableStateOf(hasNotificationPermission(context)) }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    var logOpen by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allFiles = hasAllFilesAccess(context)
        notifications = hasNotificationPermission(context)
    }

    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val copy: (String) -> Unit = { value ->
        clipboard.setPrimaryClip(ClipData.newPlainText("FTP Server", value))
    }

    val startAll = {
        if (!allFiles) {
            onOpenStorageSettings()
        } else {
            ServerStatus.beginStart()
            FtpService.start(context)
        }
    }

    val toggleProfile: (ShareProfile, Boolean) -> Unit = { profile, enable ->
        if (enable) {
            if (!allFiles) onOpenStorageSettings() else FtpService.startProfile(context, profile.id)
        } else {
            FtpService.stopProfile(context, profile.id)
        }
    }

    val submitProfile: (ShareProfile, Boolean) -> String? = { candidate, isNew ->
        val issue = if (isNew) ShareStore.add(candidate) else ShareStore.update(candidate)
        if (issue == null) {
            if (ServerStatus.stateOf(candidate.id)?.running == true) {
                FtpService.restartProfile(context, candidate.id)
            }
            screen = Screen.Home
        }
        issue?.message
    }

    val deleteProfile: (ShareProfile) -> Unit = { profile ->
        if (ServerStatus.stateOf(profile.id)?.running == true) {
            FtpService.stopProfile(context, profile.id)
        }
        ShareStore.remove(profile.id)
        screen = Screen.Home
    }

    when (val current = screen) {
        is Screen.Home -> HomeScreen(
            profiles = profiles,
            states = states,
            status = status,
            logs = logs,
            settings = settings,
            allFiles = allFiles,
            notifications = notifications,
            onToggleAll = { if (status.running) FtpService.stop(context) else startAll() },
            onToggleProfile = toggleProfile,
            onAddProfile = {
                screen = Screen.Edit(
                    ShareProfile.create(profiles, ShareStore.defaultRoot()),
                    isNew = true,
                )
            },
            onEditProfile = { screen = Screen.Edit(it, isNew = false) },
            onCopy = copy,
            onAutoStartChange = AppSettingsStore::setAutoStart,
            onKeepScreenOnChange = AppSettingsStore::setKeepScreenOn,
            onOpenStorageSettings = onOpenStorageSettings,
            onRequestNotification = onRequestNotification,
            onOpenBatterySettings = onOpenBatterySettings,
            onOpenKeepAwake = onOpenKeepAwake,
            onClearError = { ServerStatus.clearError() },
            onOpenLog = { logOpen = true },
        )

        is Screen.Edit -> {
            BackHandler { screen = Screen.Home }
            ProfileEditScreen(
                initial = current.profile,
                isNew = current.isNew,
                running = ServerStatus.stateOf(current.profile.id)?.running == true,
                onBack = { screen = Screen.Home },
                onSubmit = { submitProfile(it, current.isNew) },
                onDelete = if (current.isNew) {
                    null
                } else {
                    ({ deleteProfile(current.profile) })
                },
            )
        }
    }

    if (logOpen) {
        LogDialog(
            lines = logs,
            onClear = { ServerLog.clear() },
            onDismiss = { logOpen = false },
        )
    }
}
