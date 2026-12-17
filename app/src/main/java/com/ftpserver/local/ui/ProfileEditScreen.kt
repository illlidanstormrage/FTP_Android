package com.ftpserver.local.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.ftpserver.local.data.ShareProfile

@Composable
fun ProfileEditScreen(
    initial: ShareProfile,
    isNew: Boolean,
    running: Boolean,
    onBack: () -> Unit,
    onSubmit: (ShareProfile) -> String?,
    onDelete: (() -> Unit)?,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var portText by remember(initial.id) { mutableStateOf(initial.port.toString()) }
    var rootPath by remember(initial.id) { mutableStateOf(initial.rootPath) }
    var username by remember(initial.id) { mutableStateOf(initial.username) }
    var password by remember(initial.id) { mutableStateOf(initial.password) }
    var anonymous by remember(initial.id) { mutableStateOf(initial.anonymous) }
    var permissions by remember(initial.id) { mutableStateOf(initial.permissions) }
    var maxConnections by remember(initial.id) { mutableStateOf(initial.maxConnections.toString()) }
    var passwordVisible by remember { mutableStateOf(false) }
    var pickerOpen by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val port = portText.toIntOrNull() ?: 0
    val portValid = port in ShareProfile.MIN_PORT..ShareProfile.MAX_PORT
    val connections = maxConnections.toIntOrNull() ?: 0
    val connectionsValid = connections in ShareProfile.MIN_CONNECTIONS..ShareProfile.MAX_CONNECTIONS

    val candidate = initial.copy(
        name = name.trim(),
        port = port,
        rootPath = rootPath,
        username = username.trim(),
        password = password,
        anonymous = anonymous,
        permissions = permissions,
        maxConnections = connections,
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .systemBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = if (isNew) "新建共享" else "编辑共享",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { error = onSubmit(candidate) }) { Text("保存") }
        }

        if (error != null) {
            Text(
                error!!,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Spacer(Modifier.height(2.dp))

            SectionCard("基本", subtitle = "每个共享是一个独立端口，互不影响") {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(24) },
                    label = { Text("名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                NumberField(
                    label = "端口",
                    value = portText,
                    supporting = if (portValid) {
                        "1024 - 65535，非 root 无法使用 21"
                    } else {
                        "端口需在 1024 - 65535 之间"
                    },
                    isError = !portValid,
                    onValueChange = { portText = it },
                )
                Spacer(Modifier.height(4.dp))
                ClickRow(
                    title = "根目录",
                    value = rootPath.ifBlank { "未选择" },
                    subtitle = "点按更换这个端口对外共享的文件夹",
                    onClick = { pickerOpen = true },
                )
            }

            SectionCard("账号") {
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it.take(32) },
                    label = { Text("用户名") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it.take(64) },
                    label = { Text("密码") },
                    singleLine = true,
                    visualTransformation = if (passwordVisible) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        Row {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "显示密码",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            IconButton(onClick = { password = ShareProfile.randomPassword() }) {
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
                    subtitle = "使用 anonymous 账号免密码登录，权限同样是上面这套",
                    checked = anonymous,
                    onCheckedChange = { anonymous = it },
                )
            }

            SectionCard("权限", subtitle = "顶部三个预设可一键套用，下面可以再单独调整") {
                PermissionPresets(permissions) { permissions = it }
                Spacer(Modifier.height(4.dp))
                GroupLabel("读取")
                SwitchRow(
                    title = "浏览目录",
                    subtitle = "关闭后不返回目录内容，已知路径仍可访问",
                    checked = permissions.list,
                    onCheckedChange = { permissions = permissions.copy(list = it) },
                )
                SwitchRow(
                    title = "下载文件",
                    checked = permissions.download,
                    onCheckedChange = { permissions = permissions.copy(download = it) },
                )
                GroupLabel("上传")
                SwitchRow(
                    title = "允许上传",
                    subtitle = "包含新建文件与续传",
                    checked = permissions.upload,
                    onCheckedChange = { on ->
                        permissions = permissions.copy(
                            upload = on,
                            overwrite = if (on) permissions.overwrite else false,
                        )
                    },
                )
                SwitchRow(
                    title = "覆盖同名文件",
                    subtitle = "关闭时上传同名文件返回 553，客户端提示更准确",
                    checked = permissions.overwrite && permissions.upload,
                    enabled = permissions.upload,
                    onCheckedChange = { permissions = permissions.copy(overwrite = it) },
                )
                GroupLabel("结构与删除")
                SwitchRow(
                    title = "删除文件",
                    checked = permissions.deleteFile,
                    onCheckedChange = { permissions = permissions.copy(deleteFile = it) },
                )
                SwitchRow(
                    title = "新建目录",
                    checked = permissions.createDir,
                    onCheckedChange = { permissions = permissions.copy(createDir = it) },
                )
                SwitchRow(
                    title = "删除目录",
                    checked = permissions.deleteDir,
                    onCheckedChange = { permissions = permissions.copy(deleteDir = it) },
                )
                SwitchRow(
                    title = "改名或移动",
                    subtitle = "允许改名等同于允许把文件挪到其他子目录",
                    checked = permissions.rename,
                    onCheckedChange = { permissions = permissions.copy(rename = it) },
                )
                SwitchRow(
                    title = "修改时间",
                    subtitle = "允许客户端改写文件的修改时间",
                    checked = permissions.setTime,
                    onCheckedChange = { permissions = permissions.copy(setTime = it) },
                )
            }

            SectionCard("连接", subtitle = "单个共享的并发上限，多个共享各自独立计算") {
                NumberField(
                    label = "最大连接数",
                    value = maxConnections,
                    supporting = if (connectionsValid) {
                        "${ShareProfile.MIN_CONNECTIONS} - ${ShareProfile.MAX_CONNECTIONS}"
                    } else {
                        "连接数需在 ${ShareProfile.MIN_CONNECTIONS} - ${ShareProfile.MAX_CONNECTIONS} 之间"
                    },
                    isError = !connectionsValid,
                    onValueChange = { maxConnections = it },
                )
            }

            if (onDelete != null) {
                TextButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("删除这个共享", color = MaterialTheme.colorScheme.error)
                }
            }

            Text(
                text = when {
                    running -> "保存后该共享会自动重启，正在传输的文件会中断"
                    isNew -> "保存后不会自动启动，回到主界面可单独打开"
                    else -> "这个共享当前未运行，保存后立即生效"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(24.dp))
        }
    }

    if (pickerOpen) {
        DirectoryPickerDialog(
            startPath = rootPath,
            onDismiss = { pickerOpen = false },
            onConfirm = { path ->
                rootPath = path
                pickerOpen = false
            },
        )
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除共享") },
            text = {
                Text("端口 ${initial.port} 的配置会被删除，正在连接的用户会断开。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmDelete = false
                        onDelete()
                    },
                ) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun GroupLabel(text: String) {
    Spacer(Modifier.height(6.dp))
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(bottom = 2.dp),
    )
}

@Composable
private fun NumberField(
    label: String,
    value: String,
    supporting: String,
    isError: Boolean,
    onValueChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { raw -> onValueChange(raw.filter { it.isDigit() }.take(5)) },
        label = { Text(label) },
        singleLine = true,
        isError = isError,
        supportingText = { Text(supporting) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}
