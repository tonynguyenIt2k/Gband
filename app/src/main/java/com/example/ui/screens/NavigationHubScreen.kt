package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.DirectionsWalk
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.BluetoothConnected
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BleConnectionState
import com.example.model.TravelMode
import com.example.ui.BandNavUiState
import com.example.ui.components.MiBandPillPreviewCard

@Composable
fun NavigationHubScreen(
    uiState: BandNavUiState,
    onDestinationChange: (String) -> Unit,
    onSelectTravelMode: (TravelMode) -> Unit,
    onStartGoogleMaps: (String?) -> Unit,
    onSaveDestination: () -> Unit,
    onRemoveSavedPlace: (String) -> Unit,
    onSendTestToBand: () -> Unit,
    onOpenDevicesTab: () -> Unit,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Column(
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // Header with live Mi Band 11 status pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.hub_title),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.hub_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    BandConnectionPill(
                        connectionState = uiState.connectionState,
                        onClick = onOpenDevicesTab
                    )
                }

                // Live Mi Band 11 AMOLED Preview Card
                MiBandPillPreviewCard(
                    navigationStep = uiState.currentNavigation,
                    connectionState = uiState.connectionState,
                    stripDiacritics = uiState.preferences.stripDiacritics
                )

                // Quick Google Maps Destination Card
                QuickMapsLaunchCard(
                    destination = uiState.destinationInput,
                    selectedMode = uiState.selectedTravelMode,
                    savedPlaces = uiState.preferences.savedPlaces,
                    onDestinationChange = onDestinationChange,
                    onSelectTravelMode = onSelectTravelMode,
                    onStartGoogleMaps = onStartGoogleMaps,
                    onSaveDestination = onSaveDestination,
                    onRemoveSavedPlace = onRemoveSavedPlace,
                    onSendTestToBand = onSendTestToBand
                )

                // System Readiness Checklist Card
                SystemReadinessCard(
                    uiState = uiState,
                    onRequestBlePermissions = onRequestBlePermissions,
                    onRequestEnableBluetooth = onRequestEnableBluetooth,
                    onOpenNotificationAccess = onOpenNotificationAccess,
                    onRequestPostNotificationPermission = onRequestPostNotificationPermission
                )
            }
        }
    }
}

@Composable
private fun BandConnectionPill(
    connectionState: BleConnectionState,
    onClick: () -> Unit
) {
    val isConnected = connectionState is BleConnectionState.Connected
    val isConnecting = connectionState is BleConnectionState.Connecting

    Surface(
        onClick = onClick,
        modifier = Modifier
            .height(48.dp)
            .testTag("band_status_pill"),
        shape = RoundedCornerShape(50),
        color = when {
            isConnected -> MaterialTheme.colorScheme.primaryContainer
            isConnecting -> MaterialTheme.colorScheme.tertiaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isConnected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (isConnected) Icons.Rounded.BluetoothConnected else Icons.Rounded.Watch,
                contentDescription = null,
                tint = if (isConnected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = when (connectionState) {
                    is BleConnectionState.Connected -> connectionState.deviceName.take(14)
                    is BleConnectionState.Connecting -> stringResource(R.string.status_connecting)
                    BleConnectionState.Disconnected -> stringResource(R.string.status_disconnected)
                },
                style = MaterialTheme.typography.labelMedium,
                color = if (isConnected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickMapsLaunchCard(
    destination: String,
    selectedMode: TravelMode,
    savedPlaces: List<String>,
    onDestinationChange: (String) -> Unit,
    onSelectTravelMode: (TravelMode) -> Unit,
    onStartGoogleMaps: (String?) -> Unit,
    onSaveDestination: () -> Unit,
    onRemoveSavedPlace: (String) -> Unit,
    onSendTestToBand: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Map,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.hub_quick_nav_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = destination,
                    onValueChange = onDestinationChange,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("destination_input"),
                    placeholder = {
                        Text(
                            text = stringResource(R.string.hub_destination_placeholder),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Place,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { onStartGoogleMaps(null) }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outline
                    )
                )

                IconButton(
                    onClick = onSaveDestination,
                    enabled = destination.isNotBlank(),
                    modifier = Modifier.testTag("save_place_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkAdd,
                        contentDescription = stringResource(R.string.hub_save_place_button),
                        tint = if (destination.isNotBlank()) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        }
                    )
                }
            }

            // Travel mode chips (Xe máy, Ô tô, Đi bộ, Xe đạp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TravelMode.entries.forEach { mode ->
                    val selected = mode == selectedMode
                    FilterChip(
                        selected = selected,
                        onClick = { onSelectTravelMode(mode) },
                        modifier = Modifier.testTag("travel_mode_${mode.name.lowercase()}"),
                        label = { Text(mode.labelVi) },
                        leadingIcon = {
                            Icon(
                                imageVector = travelModeIcon(mode),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    )
                }
            }

            // Action Buttons: Launch Google Maps + Test Push to Mi Band
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onStartGoogleMaps(null) },
                    modifier = Modifier
                        .weight(1.15f)
                        .height(50.dp)
                        .testTag("launch_maps_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Map,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.hub_start_maps_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FilledTonalButton(
                    onClick = onSendTestToBand,
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                        .testTag("test_push_band_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.hub_test_push_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Saved quick places
            if (savedPlaces.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text(
                    text = stringResource(R.string.hub_saved_places_title),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    savedPlaces.forEach { place ->
                        Surface(
                            onClick = { onStartGoogleMaps(place) },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 12.dp, end = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Place,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = place,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                IconButton(
                                    onClick = { onRemoveSavedPlace(place) }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = stringResource(R.string.cd_delete_place),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemReadinessCard(
    uiState: BandNavUiState,
    onRequestBlePermissions: () -> Unit,
    onRequestEnableBluetooth: () -> Unit,
    onOpenNotificationAccess: () -> Unit,
    onRequestPostNotificationPermission: () -> Unit
) {
    val readiness = uiState.readiness
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.hub_readiness_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            ReadinessRow(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.check_notification_access),
                isOk = readiness.notificationListenerGranted,
                okLabel = if (uiState.listenerBound) "Đang lắng nghe" else stringResource(R.string.status_ready),
                actionLabel = stringResource(R.string.action_open_settings),
                testTag = "grant_notification_listener_button",
                onAction = onOpenNotificationAccess
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            ReadinessRow(
                icon = Icons.Rounded.Bluetooth,
                title = stringResource(R.string.check_bluetooth_permission),
                isOk = readiness.bluetoothPermissionsGranted && readiness.bluetoothEnabled,
                okLabel = stringResource(R.string.status_ready),
                actionLabel = if (!readiness.bluetoothPermissionsGranted) {
                    stringResource(R.string.action_grant)
                } else {
                    stringResource(R.string.action_turn_on_bt)
                },
                testTag = "grant_bluetooth_button",
                onAction = {
                    if (!readiness.bluetoothPermissionsGranted) {
                        onRequestBlePermissions()
                    } else {
                        onRequestEnableBluetooth()
                    }
                }
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            ReadinessRow(
                icon = Icons.Rounded.NotificationsActive,
                title = stringResource(R.string.check_post_notification),
                isOk = readiness.postNotificationGranted,
                okLabel = stringResource(R.string.status_ready),
                actionLabel = stringResource(R.string.action_grant),
                testTag = "grant_post_notif_button",
                onAction = onRequestPostNotificationPermission
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

            ReadinessRow(
                icon = Icons.Rounded.Map,
                title = stringResource(R.string.check_google_maps_app),
                isOk = readiness.googleMapsInstalled,
                okLabel = "Đã cài đặt",
                actionLabel = null,
                testTag = "maps_installed_status",
                onAction = {}
            )
        }
    }
}

@Composable
private fun ReadinessRow(
    icon: ImageVector,
    title: String,
    isOk: Boolean,
    okLabel: String,
    actionLabel: String?,
    testTag: String,
    onAction: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isOk) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                contentDescription = null,
                tint = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(20.dp)
            )
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isOk) okLabel else stringResource(R.string.status_permission_needed),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                )
            }
        }
        if (!isOk && actionLabel != null) {
            TextButton(
                onClick = onAction,
                modifier = Modifier.testTag(testTag)
            ) {
                Text(actionLabel)
            }
        } else {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

private fun travelModeIcon(mode: TravelMode): ImageVector = when (mode) {
    TravelMode.MOTORCYCLE -> Icons.Rounded.TwoWheeler
    TravelMode.DRIVING -> Icons.Rounded.DirectionsCar
    TravelMode.WALKING -> Icons.AutoMirrored.Rounded.DirectionsWalk
    TravelMode.BICYCLING -> Icons.AutoMirrored.Rounded.DirectionsBike
}
