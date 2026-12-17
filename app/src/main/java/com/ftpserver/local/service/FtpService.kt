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
import com.ftpserver.core.FtpLogLevel
import com.ftpserver.core.FtpServerManager
import com.ftpserver.core.FtpServerManagerListener
import com.ftpserver.core.StartResult
import com.ftpserver.local.MainActivity
import com.ftpserver.local.R
import com.ftpserver.local.data.AppSettingsStore
import com.ftpserver.local.data.ServerLog
import com.ftpserver.local.data.ServerStatus
import com.ftpserver.local.data.ShareConfig
import com.ftpserver.local.data.ShareProfile
import com.ftpserver.local.data.ShareStore
import com.ftpserver.local.util.Format
import com.ftpserver.local.util.NetworkUtils
import java.io.File

class FtpService : Service(), FtpServerManagerListener {

    companion object {
        private const val ACTION_START = "com.ftpserver.local.action.START"
        private const val ACTION_STOP = "com.ftpserver.local.action.STOP"
        private const val ACTION_START_PROFILE = "com.ftpserver.local.action.START_PROFILE"
        private const val ACTION_STOP_PROFILE = "com.ftpserver.local.action.STOP_PROFILE"
        private const val ACTION_RESTART_PROFILE = "com.ftpserver.local.action.RESTART_PROFILE"
        private const val EXTRA_ID = "profile_id"
        private const val CHANNEL_ID = "ftp_service"
        private const val NOTIFICATION_ID = 2121

        fun start(context: Context) {
            launch(context, ACTION_START, null)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FtpService::class.java))
        }

        fun startProfile(context: Context, id: String) {
            launch(context, ACTION_START_PROFILE, id)
        }

        fun stopProfile(context: Context, id: String) {
            launch(context, ACTION_STOP_PROFILE, id, foreground = false)
        }

        fun restartProfile(context: Context, id: String) {
            launch(context, ACTION_RESTART_PROFILE, id)
        }

        private fun launch(context: Context, action: String, id: String?, foreground: Boolean = true) {
            val intent = Intent(context, FtpService::class.java).setAction(action)
            if (id != null) intent.putExtra(EXTRA_ID, id)
            if (foreground) {
                ContextCompat.startForegroundService(context, intent)
            } else {
                runCatching { context.startService(intent) }
            }
        }
    }

    private val manager = FtpServerManager(this)
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var ticker: Runnable? = null
    private var lastTickAt = 0L
    private val lastBytes = HashMap<String, LongArray>()
    private var tickCount = 0
    private var lastNotificationKey = ""
    private var fadingOut = false
    private var failStop: Runnable? = null
    private var starting = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel()
        ServerStatus.sync(ShareStore.current())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopAll()
                return START_NOT_STICKY
            }

            ACTION_START_PROFILE -> {
                intent.getStringExtra(EXTRA_ID)?.let { startProfile(it) }
                return stickiness()
            }

            ACTION_STOP_PROFILE -> {
                intent.getStringExtra(EXTRA_ID)?.let { stopProfile(it) }
                return stickiness()
            }

            ACTION_RESTART_PROFILE -> {
                intent.getStringExtra(EXTRA_ID)?.let { restartProfile(it) }
                return stickiness()
            }

            else -> {
                startEnabled()
                return stickiness()
            }
        }
    }

    override fun onDestroy() {
        stopAll(notify = false)
        super.onDestroy()
    }

    private fun stickiness(): Int =
        if (manager.runningCount() > 0) START_STICKY else START_NOT_STICKY

    private fun startEnabled() {
        if (starting) return
        starting = true
        try {
            val profiles = ShareStore.enabled()
            ServerStatus.beginStart()
            if (profiles.isEmpty()) {
                val message = getString(R.string.error_no_profiles)
                ServerStatus.failGlobal(message)
                notifyFailed(message)
                return
            }
            profiles.forEach { profile ->
                if (!manager.isRunning(profile.id)) launch(profile)
            }
            settle()
        } finally {
            starting = false
        }
    }

    private fun startProfile(id: String) {
        val profile = ShareStore.find(id) ?: return
        if (manager.isRunning(id)) return
        ServerStatus.beginStart()
        launch(profile)
        settle()
    }

    private fun stopProfile(id: String) {
        val port = ShareStore.find(id)?.port ?: ServerStatus.stateOf(id)?.port
        val wasRunning = manager.isRunning(id)
        manager.stop(id)
        ServerStatus.stopped(id)
        if (wasRunning && port != null) {
            ServerLog.addPort(port, getString(R.string.log_stopped_profile, port))
        }
        afterStop()
    }

    private fun restartProfile(id: String) {
        val profile = ShareStore.find(id) ?: return
        val wasRunning = manager.isRunning(id)
        if (wasRunning) {
            manager.stop(id)
            ServerStatus.stopped(id)
            ServerLog.addPort(profile.port, getString(R.string.log_stopped_profile, profile.port))
        }
        if (!wasRunning && !profile.enabled) return
        ServerStatus.beginStart()
        launch(profile)
        settle()
    }

    private fun stopAll(notify: Boolean = true) {
        val ports = manager.ports().values.toList()
        manager.stopAll()
        ShareStore.current().forEach { ServerStatus.stopped(it.id) }
        if (notify && ports.isNotEmpty()) ServerLog.add(getString(R.string.log_stopped))
        releaseLocks()
        stopTicker()
        if (!fadingOut) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        }
        stopSelf()
    }

    private fun launch(profile: ShareProfile): StartResult {
        val root = ShareConfig.rootOf(profile)
        ServerStatus.markStarting(profile.id)
        val problem = validateRoot(root)
        if (problem != null) {
            ServerStatus.failed(profile.id, problem)
            ServerLog.addPort(profile.port, problem)
            return StartResult.Failure(profile.id, problem)
        }
        val result = manager.start(profile.id, ShareConfig.toFtpConfig(profile, root))
        when (result) {
            is StartResult.Success -> {
                ServerStatus.started(profile.id)
                ServerLog.addPort(profile.port, getString(R.string.log_started, profile.port, root.absolutePath))
            }

            is StartResult.Failure -> {
                val message = getString(R.string.error_start_failed, profile.port, result.message)
                ServerStatus.failed(profile.id, message)
                ServerLog.addPort(profile.port, message)
            }
        }
        return result
    }

    private fun settle() {
        if (manager.runningCount() == 0) {
            val errors = ShareStore.enabled()
                .mapNotNull { ServerStatus.stateOf(it.id)?.error }
                .distinct()
            val summary = if (errors.isEmpty()) {
                getString(R.string.error_all_failed)
            } else {
                errors.joinToString("\n")
            }
            ServerStatus.failGlobal(summary)
            notifyFailed(summary)
            return
        }
        updateAddresses()
        acquireLocks()
        startTicker()
        cancelFailStop()
        goForeground(buildNotification(content()))
        pushNotification(force = true)
    }

    private fun cancelFailStop() {
        failStop?.let { handler.removeCallbacks(it) }
        failStop = null
        fadingOut = false
    }

    private fun afterStop() {
        if (manager.runningCount() == 0) {
            releaseLocks()
            stopTicker()
            if (!fadingOut) {
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            }
            stopSelf()
            return
        }
        updateAddresses()
        pushNotification(force = true)
    }

    private fun validateRoot(root: File): String? {
        if (!checkStorageAccess(root)) return getString(R.string.error_storage_permission)
        if (!root.exists() && !root.mkdirs()) return getString(R.string.error_root_missing)
        if (!root.isDirectory) return getString(R.string.error_root_not_dir)
        return null
    }

    private fun notifyFailed(message: String) {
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
        releaseLocks()
        stopTicker()
        cancelFailStop()
        fadingOut = true
        val pending = Runnable {
            failStop = null
            if (manager.runningCount() > 0) {
                fadingOut = false
                goForeground(buildNotification(content()))
                return@Runnable
            }
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
        failStop = pending
        handler.postDelayed(pending, 2500)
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

    private fun acquireLocks() {
        if (wakeLock != null) return
        try {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            val flags = if (AppSettingsStore.current().keepScreenOn) {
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
        if (ticker != null) return
        lastTickAt = System.currentTimeMillis()
        lastBytes.clear()
        tickCount = 0
        val runnable = object : Runnable {
            override fun run() {
                tick()
                if (ticker != null) handler.postDelayed(this, 1000)
            }
        }
        ticker = runnable
        handler.post(runnable)
    }

    private fun stopTicker() {
        ticker?.let { handler.removeCallbacks(it) }
        ticker = null
        lastBytes.clear()
    }

    private fun tick() {
        val now = System.currentTimeMillis()
        val elapsed = (now - lastTickAt).coerceAtLeast(1)
        lastTickAt = now
        val snapshot = manager.snapshot()
        if (snapshot.isEmpty()) {
            stopTicker()
            return
        }
        snapshot.forEach { item ->
            val previous = lastBytes[item.id]
            val uploadRate = if (previous == null) 0L else {
                ((item.stats.totalUploaded - previous[0]).coerceAtLeast(0) * 1000 / elapsed)
            }
            val downloadRate = if (previous == null) 0L else {
                ((item.stats.totalDownloaded - previous[1]).coerceAtLeast(0) * 1000 / elapsed)
            }
            lastBytes[item.id] = longArrayOf(item.stats.totalUploaded, item.stats.totalDownloaded)
            ServerStatus.update(item.id) {
                it.copy(
                    running = true,
                    starting = false,
                    sessions = item.stats.activeSessions,
                    uploaded = item.stats.totalUploaded,
                    downloaded = item.stats.totalDownloaded,
                    uploadRate = uploadRate,
                    downloadRate = downloadRate,
                )
            }
        }
        tickCount += 1
        if (tickCount % 5 == 0) updateAddresses()
        pushNotification()
    }

    private fun updateAddresses() {
        ServerStatus.updateAddresses(NetworkUtils.localAddresses())
    }

    override fun onSessionsChanged(id: String, count: Int) {
        ServerStatus.update(id) { it.copy(sessions = count) }
        pushNotification()
    }

    override fun onLog(id: String, level: FtpLogLevel, message: String) {
        val port = ShareStore.find(id)?.port ?: ServerStatus.stateOf(id)?.port
        if (port == null) ServerLog.add(message) else ServerLog.addPort(port, message)
    }

    private fun pushNotification(force: Boolean = false) {
        if (manager.runningCount() == 0) return
        val content = content()
        val key = content.title + "\n" + content.body
        if (!force && key == lastNotificationKey) return
        lastNotificationKey = key
        val notifications = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        runCatching { notifications.notify(NOTIFICATION_ID, buildNotification(content)) }
    }

    private data class NotificationContent(val title: String, val body: String)

    private fun runningPorts(): List<Int> = manager.ports().values.sorted()

    private fun capacity(): Int =
        ShareStore.current().filter { manager.isRunning(it.id) }.sumOf { it.maxConnections }

    private fun content(): NotificationContent {
        val state = ServerStatus.state.value
        val address = state.addresses.firstOrNull()?.address ?: "0.0.0.0"
        val ports = runningPorts()
        val title = when {
            ports.size <= 1 -> getString(R.string.notif_title, address, ports.firstOrNull() ?: state.port)
            else -> getString(R.string.notif_title_multi, ports.size)
        }
        val total = capacity()
        val body = when {
            ports.size > 1 -> getString(
                R.string.notif_body_ports,
                ports.joinToString("、"),
                state.sessions,
                total,
            )

            state.sessions == 0 -> getString(R.string.notif_body_idle)
            else -> getString(
                R.string.notif_body_active,
                state.sessions,
                Format.bytes(state.downloadRate) + "/s",
                Format.bytes(state.uploadRate) + "/s",
            )
        }
        return NotificationContent(title, body)
    }

    private fun buildNotification(content: NotificationContent): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_ftp)
            .setContentTitle(content.title)
            .setContentText(content.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(content.body))
            .setOngoing(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openAppIntent())
            .addAction(0, getString(R.string.action_stop), stopActionIntent())
            .build()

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
        val notifications = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (notifications.getNotificationChannel(CHANNEL_ID) != null) return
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
        notifications.createNotificationChannel(channel)
    }
}
