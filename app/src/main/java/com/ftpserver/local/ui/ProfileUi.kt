package com.ftpserver.local.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import com.ftpserver.core.FtpPermissions

val permissionPresets: List<Pair<String, FtpPermissions>> = listOf(
    "只读" to FtpPermissions.ReadOnlyAccess,
    "投递区" to FtpPermissions.UploadAccess,
    "完全控制" to FtpPermissions.FullAccess,
)

fun permissionsLabel(permissions: FtpPermissions): String =
    permissionPresets.firstOrNull { it.second == permissions }?.first ?: "自定义"

@Composable
fun PermissionPresets(
    value: FtpPermissions,
    onSelect: (FtpPermissions) -> Unit,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        permissionPresets.forEach { (label, preset) ->
            FilterChip(
                selected = value == preset,
                onClick = { onSelect(preset) },
                label = { Text(label) },
            )
        }
    }
}
