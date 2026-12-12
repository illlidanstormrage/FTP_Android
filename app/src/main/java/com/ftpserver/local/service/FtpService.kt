package com.ftpserver.local.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.ftpserver.core.FtpConfig
import com.ftpserver.core.FtpLogLevel
import com.ftpserver.core.FtpServer
import com.ftpserver.core.FtpServerListener
import com.ftpserver.local.MainActivity
import com.ftpserver.local.R
import com.ftpserver.local.data.AppPrefs
import com.ftpserver.local.data.ServerLog
import com.ftpserver.local.data.ServerSettings
import com.ftpserver.local.data.ServerStatus
import com.ftpserver.local.util.NetworkUtils
import com.ftpserver.local.util.Format
import java.io.File
import java.util.Locale

class FtpService : Service(), FtpServerListener {

    companion object {
        private const val ACTION_START = "com.ftpserver.local.action.START"
        private const val ACTION_STOP = "com.ftpserver.local.action.STOP"
        private const val CHANNEL_ID = "ftp_service"
        private const val NOTIFICATION_ID = 2121
        private const val MAX_CONNECTIONS = 16

        fun start(context: Context) {
            val intent = Intent(context, FtpService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FtpService::class.java))
        }
    }

    private var server: FtpServer? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null
    private var lastTickAt = 0L
    private var lastUploaded = 0L
    private var lastDownloaded = 0L
    private var tickCount = 0
    private var lastNotificationText = ""
    private var fadingOut = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopServer()
            stopSelf()
            return START_NOT_STICKY
        }
        if (server == null) startServer()
        return if (server != null) START_STICKY else START_NOT_STICKY
    }

    override fun onDestroy() {
        stopServer()
        super.onDestroy()
    }

    private fun startServer() {
        val settings = AppPrefs.current()
        val root = File(settings.rootPath.ifBlank { AppPrefs.defaultRoot() })

        if (!checkStorageAccess(root)) {
            fail(getString(R.string.error_storage_permission))
            return
        }
        if (!root.exists() && !root.mkdirs()) {
            fail(getString(R.string.error_root_missing))
            return
        }
        if (!root.isDirectory) {
            fail(getString(R.string.error_root_not_dir))
            return
        }

        val config = FtpConfig(
            rootDir = root,
            port = settings.port,
            username = settings.username,
            password = settings.password,
            allowAnonymous = settings.anonymous,
            readOnly = settings.readOnly,
            maxConnections = MAX_CONNECTIONS,
        )

        val instance = FtpServer(config, this)
        try {
            instance.start()
        } catch (e: Exception) {
            instance.stop()
            fail(getString(R.string.error_start_failed, settings.port, e.message ?: e.javaClass.simpleName))
            return
        }

        server = instance
        goForeground(buildNotification(settings, instance.stats().activeSessions))
        acquireLocks(settings)
        ServerStatus.started(settings.port, root.absolutePath, NetworkUtils.localAddresses())
        ServerLog.add(getString(R.string.log_started, settings.port, root.absolutePath))
        startTicker()
    }

    private fun stopServer() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        val instance = server
        server = null
        if (instance != null) {
            instance.stop()
            ServerLog.add(getString(R.string.log_stopped))
        }
        releaseLocks()
        ServerStatus.stopped()
        if (!fadingOut) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
    }

    private fun fail(message: String) {
        ServerStatus.failed(message)
        ServerLog.add(message)
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ftp)
            .setContentTitle(getString(R.string.notif_failed_title))
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setOngoing(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openAppIntent())
            .build()
        goForeground(notification)
        fadingOut = true
        handler.postDelayed({
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }, 2500)
    }

    private fun checkStorageAccess(root: File): Boolean {
        val externalRoot = Environment.getExternalStorageDirectory().absolutePath
        val underExternal = root.absolutePath.startsWith(externalRoot)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (underExternal && !Environment.isExternalStorageManager()) return false
        }
        if (Build.VERSION.SDK_INT in 23..29 && underExternal) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                return false
            }
        }
        return true
    }

    private fun acquireLocks(settings: ServerSettings) {
        try {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            val flags = if (settings.keepScreenOn) {
                PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE
            } else {
                PowerManager.PARTIAL_WAKE_LOCK
            }
            wakeLock = power.newWakeLock(flags, "ftpserver:server").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            ServerLog.add("WakeLock unavailable: ${e.message}")
        }
        try {
            val wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            wifiLock = wifi.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "ftpserver:wifi").apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Exception) {
            ServerLog.add("WifiLock unavailable: ${e.message}")
        }
    }

    private fun releaseLocks() {
        runCatching { wakeLock?.takeIf { it.isHeld }?.release() }
        wakeLock = null
        runCatching { wifiLock?.takeIf { it.isHeld }?.release() }
        wifiLock = null
    }

    private fun startTicker() {
        val instance = server ?: return
        lastTickAt = System.currentTimeMillis()
        lastUploaded = instance.stats().totalUploaded
        lastDownloaded = instance.stats().totalDownloaded
        tickCount = 0
        val runnable = object : Runnable {
            override fun run() {
                val current = server ?: return
                val stats = current.stats()
                val now = System.currentTimeMillis()
                val elapsed = (now - lastTickAt).coerceAtLeast(1)
                val upRate = (stats.totalUploaded - lastUploaded) * 1000 / elapsed
                val downRate = (stats.totalDownloaded - lastDownloaded) * 1000 / elapsed
                lastTickAt = now
                lastUploaded = stats.totalUploaded
                lastDownloaded = stats.totalDownloaded
                tickCount += 1

                val addresses = if (tickCount % 5 == 0) NetworkUtils.localAddresses() else null
                ServerStatus.update { state ->
                    state.copy(
                        sessions = stats.activeSessions,
                        uploaded = stats.totalUploaded,
                        downloaded = stats.totalDownloaded,
                        uploadRate = upRate,
                        downloadRate = downRate,
                        addresses = addresses ?: state.addresses,
                    )
                }
                val settings = AppPrefs.current()
                pushNotification(settings, stats.activeSessions)
                handler.postDelayed(this, 1000)
            }
        }
        ticker = runnable
        handler.post(runnable)
    }

    override fun onSessionCountChanged(count: Int) {
        ServerStatus.update { it.copy(sessions = count) }
        if (server != null) pushNotification(AppPrefs.current(), count)
    }

    override fun onLog(level: FtpLogLevel, message: String) {
        ServerLog.add(message)
    }

    private fun pushNotification(settings: ServerSettings, sessions: Int) {
        val text = buildNotificationBody(sessions)
        if (text == lastNotificationText) return
        lastNotificationText = text
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { manager.notify(NOTIFICATION_ID, buildNotification(settings, sessions)) }
    }

    private fun buildNotificationBody(sessions: Int): String {
        val state = ServerStatus.state.value
        val address = state.addresses.firstOrNull()?.address ?: "0.0.0.0"
        return "$address:${state.port} · $sessions/${MAX_CONNECTIONS}"
    }

    private fun buildNotification(settings: ServerSettings, sessions: Int): Notification {
        val state = ServerStatus.state.value
        val address = state.addresses.firstOrNull()?.address ?: "0.0.0.0"
        val title = getString(R.string.notif_title, address, settings.port)
        val body = if (sessions == 0) {
            getString(R.string.notif_body_idle)
        } else {
            getString(
                R.string.notif_body_active,
                sessions,
                Format.bytes(state.downloadRate) + "/s",
                Format.bytes(state.uploadRate) + "/s",
            )
        }
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ftp)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent())
            .addAction(0, getString(R.string.action_stop), stopActionIntent())
            .build()
    }

    private fun openAppIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun stopActionIntent(): PendingIntent {
        val intent = Intent(this, FtpService::class.java).setAction(ACTION_STOP)
        return PendingIntent.getService(
            this,
            1,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun goForeground(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
        }
        manager.createNotificationChannel(channel)
    }
}
