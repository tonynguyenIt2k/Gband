package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ble.WatchAppsState
import com.example.ble.XiaomiVelaProto
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.XiaomiOrange

@Composable
fun WatchAppsManagerCard(
    watchAppsState: WatchAppsState,
    hasValidKey: Boolean,
    isBusyInstalling: Boolean,
    onRefreshApps: () -> Unit,
    onDeleteApp: (XiaomiVelaProto.RpkInstalledApp) -> Unit,
    onNeedAuthKey: () -> Unit,
    modifier: Modifier = Modifier
) {
    var pendingDeleteApp by remember { mutableStateOf<XiaomiVelaProto.RpkInstalledApp?>(null) }

    val appsList: List<XiaomiVelaProto.RpkInstalledApp> = when (watchAppsState) {
        is WatchAppsState.Loaded -> watchAppsState.apps
        is WatchAppsState.Loading -> watchAppsState.cachedApps
        is WatchAppsState.Error -> watchAppsState.cachedApps
        WatchAppsState.Idle -> emptyList()
    }
    val isLoading = watchAppsState is WatchAppsState.Loading
    val deletingPkgId = (watchAppsState as? WatchAppsState.Loading)?.deletingPackageId

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("watch_apps_manager_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(CompanionBlue.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = CompanionBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Quản lý ứng dụng trên đồng hồ",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val subtitle = when (watchAppsState) {
                            WatchAppsState.Idle -> "Xem & xoá ứng dụng (.rpk) đã cài trên Mi Band 11"
                            is WatchAppsState.Loading -> watchAppsState.label
                            is WatchAppsState.Loaded -> watchAppsState.statusMessage ?: "${watchAppsState.apps.size} ứng dụng trên đồng hồ"
                            is WatchAppsState.Error -> "Nhấn Làm mới để đọc lại từ đồng hồ"
                        }
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = when (watchAppsState) {
                                is WatchAppsState.Loaded -> BadgeGreen
                                is WatchAppsState.Error -> XiaomiOrange
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = {
                        if (!hasValidKey) onNeedAuthKey() else onRefreshApps()
                    },
                    enabled = !isLoading && !isBusyInstalling,
                    modifier = Modifier.testTag("watch_apps_refresh_button")
                ) {
                    if (isLoading && deletingPkgId == null) {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            color = CompanionBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Làm mới danh sách ứng dụng trên đồng hồ",
                            tint = CompanionBlue,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            if (watchAppsState is WatchAppsState.Error) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = XiaomiOrange.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, XiaomiOrange.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = watchAppsState.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            when {
                watchAppsState is WatchAppsState.Idle -> {
                    FilledTonalButton(
                        onClick = {
                            if (!hasValidKey) onNeedAuthKey() else onRefreshApps()
                        },
                        enabled = !isBusyInstalling,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("watch_apps_load_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "Xem ứng dụng đang cài trên đồng hồ",
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                watchAppsState is WatchAppsState.Loaded && appsList.isEmpty() -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Widgets,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(26.dp)
                            )
                            Text(
                                text = "Chưa có ứng dụng bên thứ 3 nào (0 app)",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Bạn có thể nhấn \"Cài lên đồng hồ\" ở trên để cài BandNav 11.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                appsList.isNotEmpty() -> {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            appsList.forEachIndexed { index, app ->
                                val isBandNav = app.packageId.contains("bandnav", ignoreCase = true)
                                val isDeletingThis = deletingPkgId != null &&
                                    deletingPkgId.equals(app.packageId, ignoreCase = true)

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(38.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isBandNav) CompanionBlue else MaterialTheme.colorScheme.surfaceContainerHighest
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = if (isBandNav) Icons.Rounded.Navigation else Icons.Rounded.Widgets,
                                            contentDescription = null,
                                            tint = if (isBandNav) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = app.name.ifBlank { app.packageId },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = app.packageId,
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                fontFamily = JetBrainsMonoFamily,
                                                fontSize = 11.sp
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (app.shaHex.isNotBlank()) {
                                            Text(
                                                text = "SHA: ${app.shaHex.take(12)}…",
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontFamily = JetBrainsMonoFamily,
                                                    fontSize = 10.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f),
                                                maxLines = 1
                                            )
                                        }
                                    }

                                    IconButton(
                                        onClick = { pendingDeleteApp = app },
                                        enabled = !isLoading && !isBusyInstalling,
                                        modifier = Modifier.testTag("watch_app_delete_${app.packageId}")
                                    ) {
                                        if (isDeletingThis) {
                                            CircularProgressIndicator(
                                                strokeWidth = 2.5.dp,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = "Xoá ứng dụng ${app.name}",
                                                tint = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        }
                                    }
                                }

                                if (index < appsList.lastIndex) {
                                    HorizontalDivider(
                                        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f),
                                        modifier = Modifier.padding(horizontal = 12.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                isLoading -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(
                            strokeWidth = 2.5.dp,
                            color = CompanionBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = (watchAppsState as WatchAppsState.Loading).label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    val appToConfirm = pendingDeleteApp
    if (appToConfirm != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteApp = null },
            title = {
                Text(
                    text = "Xoá ứng dụng khỏi đồng hồ?",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Ứng dụng \"${appToConfirm.name}\" sẽ bị gỡ khỏi Mi Band 11 qua Bluetooth SPP."
                    )
                    Text(
                        text = appToConfirm.packageId,
                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingDeleteApp = null
                        onDeleteApp(appToConfirm)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_delete_watch_app_button")
                ) {
                    Text("Xoá ứng dụng", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteApp = null }) {
                    Text("Huỷ")
                }
            }
        )
    }
}
