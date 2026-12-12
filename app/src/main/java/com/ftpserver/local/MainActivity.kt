package com.ftpserver.local

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.ftpserver.local.data.ServerStatus
import com.ftpserver.local.service.FtpService
import com.ftpserver.local.ui.FtpServerTheme
import com.ftpserver.local.ui.MainScreen
import com.ftpserver.local.ui.hasAllFilesAccess

class MainActivity : ComponentActivity() {

    private val notificationLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val legacyStorageLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            FtpServerTheme {
                MainScreen(
                    onStart = ::startServer,
                    onStop = { FtpService.stop(this) },
                    onOpenStorageSettings = ::openStorageSettings,
                    onRequestNotification = ::requestNotificationPermission,
                    onOpenBatterySettings = ::openBatterySettings,
                    onOpenKeepAwake = ::openKeepAwake,
                )
            }
        }
    }

    private fun startServer() {
        if (!hasAllFilesAccess(this)) {
            openStorageSettings()
            return
        }
        ServerStatus.update { it.copy(starting = true, error = null) }
        FtpService.start(this)
    }

    private fun openStorageSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:$packageName"),
            )
            try {
                startActivity(intent)
            } catch (e: Exception) {
                try {
                    startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                } catch (second: Exception) {
                    openAppDetails()
                }
            }
        } else {
            legacyStorageLauncher.launch(
                arrayOf(
                    Manifest.permission.READ_EXTERNAL_STORAGE,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                ),
            )
        }
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openKeepAwake() {
        if (!ServerStatus.state.value.running && !ServerStatus.state.value.starting) {
            startServer()
        }
        startActivity(Intent(this, KeepAwakeActivity::class.java))
    }

    private fun openBatterySettings() {        try {
            startActivity(
                Intent(
                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    Uri.parse("package:$packageName"),
                ),
            )
        } catch (e: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (second: Exception) {
                openAppDetails()
            }
        }
    }

    private fun openAppDetails() {
        runCatching {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:$packageName"),
                ),
            )
        }
    }
}
