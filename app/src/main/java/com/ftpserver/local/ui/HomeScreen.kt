package com.ftpserver.local.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ftpserver.local.data.AppSettings
import com.ftpserver.local.data.ServerState
import com.ftpserver.local.data.ShareProfile
import com.ftpserver.local.data.ShareState
import com.ftpserver.local.data.ShareStore
import com.ftpserver.local.util.Format

@Composable
fun HomeScreen(
    profiles: List<ShareProfile>,
    states: Map<String, ShareState>,
    status: ServerState,
    logs: List<String>,
    settings: AppSettings,
    allFiles: Boolean,
    notifications: Boolean,
    onToggleAll: () -> Unit,
    onToggleProfile: (ShareProfile, Boolean) -> Unit,
    onAddProfile: () -> Unit,
    onEditProfile: (ShareProfile) -> Unit,
    onCopy: (String) -> Unit,
    onAutoStartChange: (Boolean) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onOpenStorageSettings: () -> Unit,
    onRequestNotification: () -> Unit,
    onOpenBatterySettings: () -> Unit,
    onOpenKeepAwake: () -> Unit,
    onClearError: () -> Unit,
    onOpenLog: () -> Unit,
) {
    val runningCount = profiles.count { states[it.id]?.running == true }
    val address = status.addresses.firstOrNull()?.address ?: "0.0.0.0"

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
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
            }

            item {
                MasterCard(
                    status = status,
                    runningCount = runningCount,
                    totalCount = profiles.size,
                    onToggleAll = onToggleAll,
                )
            }

            if (!allFiles || !notifications || status.error != null) {
                item {
                    PermissionCard(
                        allFiles = allFiles,
                        notifications = notifications,
                        error = status.error,
                        onOpenStorageSettings = onOpenStorageSettings,
                        onRequestNotification = onRequestNotification,
                        onDismissError = onClearError,
                    )
                }
            }

            if (profiles.isEmpty()) {
                item { EmptyProfileCard(onAddProfile) }
            } else {
                items(profiles, key = { it.id }) { profile ->
                    ProfileCard(
                        profile = profile,
                        state = states[profile.id],
                        address = address,
                        onToggle = { onToggleProfile(profile, it) },
                        onClick = { onEditProfile(profile) },
                        onCopy = onCopy,
                    )
                }
            }

            item {
                AddProfileButton(
                    count = profiles.size,
                    enabled = profiles.size < ShareStore.MAX_PROFILES,
                    onClick = onAddProfile,
                )
            }

            item {
                SettingsCard(
                    settings = settings,
                    onAutoStartChange = onAutoStartChange,
                    onKeepScreenOnChange = onKeepScreenOnChange,
                    onOpenBattery = onOpenBatterySettings,
                    onOpenKeepAwake = onOpenKeepAwake,
                )
            }

            item {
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
                        TextButton(onClick = onOpenLog, contentPadding = PaddingValues(0.dp)) {
                            Text("查看全部")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MasterCard(
    status: ServerState,
    runningCount: Int,
    totalCount: Int,
    onToggleAll: () -> Unit,
) {
    val running = status.running
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (running) {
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
                    running -> "服务运行中"
                    status.starting -> "正在启动服务"
                    else -> "服务已停止"
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = if (running) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    running -> "$runningCount 个共享在线 · 共 ${totalCount} 个配置"
                    status.starting -> "正在逐个打开端口"
                    else -> "启动后同一 Wi-Fi 下的设备即可互传文件"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (running) {
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Stat("连接", "${status.sessions}")
                    Stat("下载", Format.bytes(status.downloaded))
                    Stat("上传", Format.bytes(status.uploaded))
                    Stat("时长", Format.duration(System.currentTimeMillis() - status.startedAt))
                }
            }

            Spacer(Modifier.height(18.dp))
            Button(
                onClick = onToggleAll,
                enabled = !status.starting,
                modifier = Modifier.fillMaxWidth().height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = if (running) {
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
                        running -> "停止全部"
                        else -> "启动全部"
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
private fun ProfileCard(
    profile: ShareProfile,
    state: ShareState?,
    address: String,
    onToggle: (Boolean) -> Unit,
    onClick: () -> Unit,
    onCopy: (String) -> Unit,
) {
    val running = state?.running == true
    val error = state?.error
    val container = when {
        error != null -> MaterialTheme.colorScheme.errorContainer
        running -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    val content = when {
        error != null -> MaterialTheme.colorScheme.onErrorContainer
        running -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val muted = content.copy(alpha = 0.7f)
    val url = "ftp://$address:${profile.port}"

    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = container),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            profile.port.toString(),
                            style = MaterialTheme.typography.titleMedium,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = content,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            profile.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = content,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        buildString {
                            append(permissionsLabel(profile.permissions))
                            if (running) append(" · ${state?.sessions ?: 0}/${profile.maxConnections} 连接")
                            if (!profile.enabled) append(" · 不随服务启动")
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                }
                Switch(
                    checked = running || state?.starting == true,
                    onCheckedChange = onToggle,
                )
            }

            if (running) {
                Spacer(Modifier.height(6.dp))
                InfoRow(
                    "地址",
                    url,
                    mono = true,
                    labelColor = muted,
                    valueColor = content,
                    trailing = { CopyButton(url, onCopy) },
                )
                InfoRow(
                    "账号",
                    profile.username,
                    labelColor = muted,
                    valueColor = content,
                    trailing = { CopyButton(profile.username, onCopy) },
                )
                PasswordRow(
                    profile.password,
                    onCopy,
                    labelColor = muted,
                    valueColor = content,
                    iconColor = muted,
                )
            } else {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Folder,
                        null,
                        modifier = Modifier.size(14.dp),
                        tint = muted,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        profile.rootPath.ifBlank { "未设置根目录" },
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (error != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
    }
}

@Composable
private fun EmptyProfileCard(onAddProfile: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(Modifier.padding(20.dp)) {
            Text("还没有共享", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "每个共享对应一个独立端口、账号和目录，添加后单独开关",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onAddProfile) { Text("添加共享") }
        }
    }
}

@Composable
private fun AddProfileButton(count: Int, enabled: Boolean, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(52.dp),
        shape = RoundedCornerShape(16.dp),
    ) {
        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(if (enabled) "添加共享 · $count/${ShareStore.MAX_PROFILES}" else "已达上限 ${ShareStore.MAX_PROFILES} 个")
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
                    "未授予「所有文件访问」权限，服务无法读取手机存储",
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
private fun SettingsCard(
    settings: AppSettings,
    onAutoStartChange: (Boolean) -> Unit,
    onKeepScreenOnChange: (Boolean) -> Unit,
    onOpenBattery: () -> Unit,
    onOpenKeepAwake: () -> Unit,
) {
    SectionCard("设置", subtitle = "对本机所有共享生效") {
        SwitchRow(
            title = "开机自启",
            subtitle = "开机后自动启动所有启用的共享",
            checked = settings.autoStart,
            onCheckedChange = onAutoStartChange,
        )
        SwitchRow(
            title = "保持屏幕常亮",
            subtitle = "部分机型熄屏后会断开 Wi-Fi，开启后屏幕调暗但不关闭",
            checked = settings.keepScreenOn,
            onCheckedChange = onKeepScreenOnChange,
        )
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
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
