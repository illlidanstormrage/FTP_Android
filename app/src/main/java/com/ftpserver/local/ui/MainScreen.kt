package com.ftpserver.local.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ftpserver.local.data.AppPrefs
import com.ftpserver.local.data.ServerLog
import com.ftpserver.local.data.ServerSettings
import com.ftpserver.local.data.ServerState
import com.ftpserver.local.data.ServerStatus
import com.ftpserver.local.util.Format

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

@Composable
fun MainScreen(
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenKeepAwake: () -> Unit,
) {
    val context = LocalContext.current
    val settings by AppPrefs.settings.collectAsStateWithLifecycle()
    val status by ServerStatus.state.collectAsStateWithLifecycle()
    val logs by ServerLog.lines.collectAsStateWithLifecycle()

    var allFiles by remember { mutableStateOf(hasAllFilesAccess(context)) }
    var notifications by remember { mutableStateOf(hasNotificationPermission(context)) }
    var pickerOpen by remember { mutableStateOf(false) }
    var logOpen by remember { mutableStateOf(false) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        allFiles = hasAllFilesAccess(context)
        notifications = hasNotificationPermission(context)
    }

    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val copy: (String) -> Unit = { value ->
        clipboard.setPrimaryClip(ClipData.newPlainText("FTP Server", value))
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "FTP Server",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Spacer(Modifier.weight(1f))
                StatusPill(running = status.running, starting = status.starting)
            }
            Spacer(Modifier.height(16.dp))

            StatusCard(
                status = status,
                settings = settings,
                allFiles = allFiles,
                onStart = onStart,
                onStop = onStop,
                onOpenStorageSettings = onOpenStorageSettings,
                onCopy = copy,
            )

            if (!allFiles || !notifications || status.error != null) {
                Spacer(Modifier.height(12.dp))
                PermissionCard(
                    allFiles = allFiles,
                    notifications = notifications,
                    error = status.error,
                    onOpenStorageSettings = onOpenStorageSettings,
                    onRequestNotification = onRequestNotification,
                    onDismissError = { ServerStatus.clearError() },
                )
            }

            Spacer(Modifier.height(14.dp))
            ConnectionCard(status = status, settings = settings, onCopy = copy)

            Spacer(Modifier.height(14.dp))
            SettingsCard(
                settings = settings,
                running = status.running,
                onPickRoot = { pickerOpen = true },
                onOpenBattery = onOpenBatterySettings,
                onOpenKeepAwake = onOpenKeepAwake,
            )

            Spacer(Modifier.height(14.dp))
            SectionCard("运行日志", subtitle = "最新 ${logs.size} 条记录") {
                if (logs.isEmpty()) {
                    Text(
                        "暂无日志",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    logs.takeLast(3).forEach { line ->
                        Text(
                            line,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    TextButton(onClick = { logOpen = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                        Text("查看全部")
                    }
                }
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (pickerOpen) {
        DirectoryPickerDialog(
            startPath = settings.rootPath,
            onDismiss = { pickerOpen = false },
            onConfirm = { path ->
                AppPrefs.setRoot(path)
                pickerOpen = false
            },
        )
    }

    if (logOpen) {
        LogDialog(
            lines = logs,
            onClear = { ServerLog.clear() },
            onDismiss = { logOpen = false },
        )
    }
}

@Composable
private fun StatusCard(
    status: ServerState,
    settings: ServerSettings,
    allFiles: Boolean,
    onStart: () -> Unit,
    onStop: () -> Unit,
    onOpenStorageSettings: () -> Unit,
    onCopy: (String) -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (status.running) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = when {
                    status.running -> "服务运行中"
                    status.starting -> "正在启动服务"
                    else -> "服务已停止"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (status.running) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (status.running) {
                    "在同一网络下的电脑、电视或手机上访问下面的地址"
                } else {
                    "启动后同一 Wi-Fi 下的设备即可互传文件"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (status.running) {
                Spacer(Modifier.height(14.dp))
                if (status.addresses.isEmpty()) {
                    Text(
                        "未检测到局域网地址，请先连接 Wi-Fi 或开启热点",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    status.addresses.forEach { address ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                address.name,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.width(64.dp),
                            )
                            Text(
                                "${address.address}:${status.port}",
                                style = MaterialTheme.typography.bodyLarge,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f),
                            )
                            CopyButton("ftp://${address.address}:${status.port}", onCopy)
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Stat("连接", "${status.sessions}/8")
                    Stat("下载", Format.bytes(status.downloaded))
                    Stat("上传", Format.bytes(status.uploaded))
                    Stat("时长", Format.duration(System.currentTimeMillis() - status.startedAt))
                }
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = {
                    if (status.running) {
                        onStop()
                    } else if (!allFiles) {
                        onOpenStorageSettings()
                    } else {
                        onStart()
                    }
                },
                enabled = !status.starting,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = if (status.running) {
                    ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(
                    text = when {
                        status.starting -> "正在启动…"
                        status.running -> "停止服务"
                        else -> "启动服务"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style = MaterialTheme.typography.titleSmall,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun PermissionCard(
    allFiles: Boolean,
    notifications: Boolean,
    error: String?,
    onOpenStorageSettings: () -> Unit,
    onRequestNotification: () -> Unit,
    onDismissError: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    null,
                    modifier = Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "需要处理以下问题",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
            if (error != null) {
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(top = 6.dp),
                )
                TextButton(onClick = onDismissError) { Text("知道了") }
            }
            if (!allFiles) {
                Text(
                    "未授予“所有文件访问”权限，服务无法读取手机存储",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(top = 6.dp),
                )
                TextButton(onClick = onOpenStorageSettings) { Text("去授权") }
            }
            if (!notifications) {
                Text(
                    "未授予通知权限，服务状态不会显示在通知栏",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(top = 6.dp),
                )
                TextButton(onClick = onRequestNotification) { Text("去授权") }
            }
        }
    }
}

@Composable
private fun ConnectionCard(
    status: ServerState,
    settings: ServerSettings,
    onCopy: (String) -> Unit,
) {
    val address = status.addresses.firstOrNull()?.address
    val display = if (address != null) "$address:${status.port}" else "服务未运行"
    SectionCard("连接信息", subtitle = "在同一网络下用任意 FTP 客户端连接") {
        InfoRow("地址", display, mono = true, trailing = { CopyButton(display, onCopy) })
        InfoRow("用户名", settings.username, trailing = { CopyButton(settings.username, onCopy) })
        PasswordRow(settings.password, onCopy)
        InfoRow("匿名", if (settings.anonymous) "允许" else "禁止")
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text(
            text = "Windows 资源管理器地址栏输入：ftp://" +
                (address?.let { "$it:${status.port}" } ?: "手机IP:端口"),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsCard(
    settings: ServerSettings,
    running: Boolean,
    onPickRoot: () -> Unit,
    onOpenBattery: () -> Unit,
    onOpenKeepAwake: () -> Unit,
) {
    SectionCard(
        title = "设置",
        subtitle = if (running) "服务运行中，修改后需重启服务生效" else null,
    ) {
        PortField(settings.port) { AppPrefs.setPort(it) }
        Spacer(Modifier.height(10.dp))

        var username by remember { mutableStateOf(settings.username) }
        LaunchedEffect(settings.username) {
            if (username != settings.username) username = settings.username
        }
        OutlinedTextField(
            value = username,
            onValueChange = {
                username = it.take(32)
                if (username.isNotBlank()) AppPrefs.setUsername(username)
            },
            label = { Text("用户名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(10.dp))
        var password by remember { mutableStateOf(settings.password) }
        var visible by remember { mutableStateOf(false) }
        LaunchedEffect(settings.password) {
            if (password != settings.password) password = settings.password
        }
        OutlinedTextField(
            value = password,
            onValueChange = {
                password = it.take(64)
                AppPrefs.setPassword(password)
            },
            label = { Text("密码") },
            singleLine = true,
            visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
                Row {
                    IconButton(onClick = { visible = !visible }) {
                        Icon(
                            if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = "显示密码",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    IconButton(onClick = { AppPrefs.resetPassword() }) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = "随机密码",
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(6.dp))
        SwitchRow(
            title = "允许匿名访问",
            subtitle = "使用 anonymous 账号免密码登录",
            checked = settings.anonymous,
            onCheckedChange = { AppPrefs.setAnonymous(it) },
        )
        SwitchRow(
            title = "只读模式",
            subtitle = "禁止上传、删除和重命名",
            checked = settings.readOnly,
            onCheckedChange = { AppPrefs.setReadOnly(it) },
        )

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        ClickRow(
            title = "根目录",
            value = settings.rootPath,
            subtitle = "点按更换对外共享的文件夹",
            onClick = onPickRoot,
        )
        SwitchRow(
            title = "开机自启",
            subtitle = "开机后自动启动 FTP 服务",
            checked = settings.autoStart,
            onCheckedChange = { AppPrefs.setAutoStart(it) },
        )
        SwitchRow(
            title = "保持屏幕常亮",
            subtitle = "部分机型熄屏后会断开 Wi-Fi，开启后屏幕调暗但不关闭",
            checked = settings.keepScreenOn,
            onCheckedChange = { AppPrefs.setKeepScreenOn(it) },
        )
        ClickRow(
            title = "熄屏保活",
            value = "进入",
            subtitle = "屏幕变黑但不锁屏，Wi-Fi 不断，适合投屏看片时防止卡顿",
            onClick = onOpenKeepAwake,
        )
        ClickRow(
            title = "电池优化",
            value = "去设置",
            subtitle = "关闭系统限制以保证锁屏后服务不被冻结",
            onClick = onOpenBattery,
        )
    }
}
