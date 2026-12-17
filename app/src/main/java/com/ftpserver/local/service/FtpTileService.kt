package com.ftpserver.local.service

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Environment
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.ftpserver.local.MainActivity
import com.ftpserver.local.R
import com.ftpserver.local.data.ServerStatus

class FtpTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refreshTile()
    }

    override fun onClick() {
        super.onClick()
        if (ServerStatus.state.value.running) {
            FtpService.stop(this)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            openApp()
            return
        } else {
            FtpService.start(this)
        }
        refreshTile()
        Thread {
            Thread.sleep(700)
            runOnMainThread { refreshTile() }
        }.start()
    }

    private fun openApp() {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }

    private fun runOnMainThread(block: () -> Unit) {
        android.os.Handler(mainLooper).post(block)
    }

    private fun refreshTile() {
        val tile = qsTile ?: return
        val running = ServerStatus.states.value.count { it.value.running }
        tile.state = if (running > 0) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = if (running > 0) {
            getString(R.string.tile_on_count, running)
        } else {
            getString(R.string.tile_off)
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_stat_ftp)
        tile.updateTile()
    }
}
