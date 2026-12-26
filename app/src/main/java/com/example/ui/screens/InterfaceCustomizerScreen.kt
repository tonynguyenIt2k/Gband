package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Watch
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.model.BandDisplayMode
import com.example.model.BleConnectionState
import com.example.model.BrightnessOption
import com.example.model.FontScaleOption
import com.example.model.HeaderInfoOption
import com.example.model.MapQualityZoom
import com.example.model.MapThemeStyle
import com.example.model.SpeedDisplayOption
import com.example.model.VibrationDistanceOption
import com.example.model.WristOrientation
import com.example.ui.BandNavUiState
import com.example.ui.components.MiBandMapPillCanvas
import com.example.ui.theme.BadgeAmber
import com.example.ui.theme.BadgeBlue
import com.example.ui.theme.BadgeCyan
import com.example.ui.theme.BadgeOrange
import com.example.ui.theme.BadgePurple
import com.example.ui.theme.BadgeRed
import com.example.ui.theme.BadgeRose

private enum class CustomizerSheetType {
    MAP_ZOOM,
    FONT_SCALE,
    HEADER_INFO,
    SPEED_CAMERA,
    BRIGHTNESS,
    VIBRATION,
    WRIST
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InterfaceCustomizerScreen(
    uiState: BandNavUiState,
    onBack: () -> Unit,
    onSelectDisplayMode: (BandDisplayMode) -> Unit,
    onSelectMapThemeStyle: (MapThemeStyle) -> Unit,
    onSelectMapQualityZoom: (MapQualityZoom) -> Unit,
    onSelectFontScale: (FontScaleOption) -> Unit,
    onSelectHeaderInfo: (HeaderInfoOption) -> Unit,
    onSelectSpeedDisplay: (SpeedDisplayOption) -> Unit,
    onSelectBrightness: (BrightnessOption) -> Unit,
    onSelectVibrationDistance: (VibrationDistanceOption) -> Unit,
    onSelectWristOrientation: (WristOrientation) -> Unit,
    onResetDefaults: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeSheet by remember { mutableStateOf<CustomizerSheetType?>(null) }
    val config = uiState.preferences.interfaceConfig
    val deviceName = when (val conn = uiState.connectionState) {
        is BleConnectionState.Connected -> conn.deviceName
        is BleConnectionState.CompanionBridge -> conn.deviceName
        is BleConnectionState.Connecting -> conn.deviceName
        BleConnectionState.Disconnected -> uiState.preferences.lastDeviceName
            ?: uiState.preferences.watchDeviceType.displayNameVi
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 108.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top Bar: Circular Back Button + Centered "Tùy chỉnh giao diện" + Band Subtitle (matches Screenshot 2)
            Box(modifier = Modifier.fillMaxWidth()) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 2.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.align(Alignment.CenterStart)
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("customizer_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.customizer_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = deviceName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            // Segmented Pill Switcher: "Chữ" | "Bản đồ" (matches Screenshot 2)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    BandDisplayMode.entries.forEach { mode ->
                        val selected = config.displayMode == mode
                        Surface(
                            onClick = { onSelectDisplayMode(mode) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("segment_mode_${mode.name.lowercase()}"),
                            shape = RoundedCornerShape(50),
                            color = if (selected) MaterialTheme.colorScheme.surface else Color.Transparent,
                            shadowElevation = if (selected) 2.dp else 0.dp
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = mode.labelVi,
                                    style = MaterialTheme.typography.titleSmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onSurface
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // Main Split Workspace: Left Live Mi Band 11 Pill Preview + Right 7 Option Cards (matches Screenshot 2)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: Live Interactive Watch Map/Text Display (Mi Band 11 or Honor Choice Watch 2 Pro)
                Box(
                    modifier = Modifier
                        .weight(0.45f)
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    MiBandMapPillCanvas(
                        config = config,
                        navigationStep = uiState.currentNavigation,
                        stripDiacritics = uiState.preferences.stripDiacritics,
                        watchDeviceType = uiState.preferences.watchDeviceType,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Right: 7 Rounded Pill Option Cards with Vibrant Circular Icons
                Column(
                    modifier = Modifier.weight(0.55f),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    val mapShortTheme = if (config.mapThemeStyle == MapThemeStyle.DARK) "Tối" else "Sáng"
                    CustomizerOptionCard(
                        badgeColor = BadgeBlue,
                        icon = Icons.Rounded.Map,
                        title = stringResource(R.string.customizer_opt_map),
                        subtitle = "$mapShortTheme · ${config.mapQualityZoom.labelVi}",
                        testTag = "opt_map_zoom",
                        onClick = { activeSheet = CustomizerSheetType.MAP_ZOOM }
                    )
                    CustomizerOptionCard(
                        badgeColor = BadgeOrange,
                        badgeText = "AA",
                        title = stringResource(R.string.customizer_opt_size),
                        subtitle = config.fontScale.labelVi,
                        testTag = "opt_font_scale",
                        onClick = { activeSheet = CustomizerSheetType.FONT_SCALE }
                    )
                    CustomizerOptionCard(
                        badgeColor = BadgeCyan,
                        icon = Icons.Rounded.Schedule,
                        title = stringResource(R.string.customizer_opt_info),
                        subtitle = config.headerInfo.labelVi,
                        testTag = "opt_header_info",
                        onClick = { activeSheet = CustomizerSheetType.HEADER_INFO }
                    )
                    CustomizerOptionCard(
                        badgeColor = BadgeRed,
                        icon = Icons.Rounded.Speed,
                        title = stringResource(R.string.customizer_opt_speed),
                        subtitle = config.speedDisplay.labelVi,
                        testTag = "opt_speed_camera",
                        onClick = { activeSheet = CustomizerSheetType.SPEED_CAMERA }
                    )
                    CustomizerOptionCard(
                        badgeColor = BadgeAmber,
                        icon = Icons.Rounded.WbSunny,
                        title = stringResource(R.string.customizer_opt_brightness),
                        subtitle = config.brightness.labelVi,
                        testTag = "opt_brightness",
                        onClick = { activeSheet = CustomizerSheetType.BRIGHTNESS }
                    )
                    CustomizerOptionCard(
                        badgeColor = BadgeRose,
                        icon = Icons.Rounded.GraphicEq,
                        title = stringResource(R.string.customizer_opt_vibration),
                        subtitle = config.vibrationDistance.labelVi,
                        testTag = "opt_vibration",
                        onClick = { activeSheet = CustomizerSheetType.VIBRATION }
                    )
                    CustomizerOptionCard(
                        badgeColor = BadgePurple,
                        icon = Icons.Rounded.Watch,
                        title = stringResource(R.string.customizer_opt_wrist),
                        subtitle = config.wristOrientation.labelVi,
                        testTag = "opt_wrist",
                        onClick = { activeSheet = CustomizerSheetType.WRIST }
                    )
                }
            }

            // Bottom Full-Width "Khôi phục mặc định" Pill Button (matches Screenshot 2)
            Surface(
                onClick = onResetDefaults,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("reset_defaults_button"),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = stringResource(R.string.customizer_reset_defaults),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    // Bottom Sheet Selector for each of the 7 options
    activeSheet?.let { sheetType ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { activeSheet = null },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            when (sheetType) {
                CustomizerSheetType.MAP_ZOOM -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, bottom = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.customizer_opt_map),
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Màu nền bản đồ trên ${uiState.preferences.watchDeviceType.displayNameVi}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MapThemeStyle.entries.forEach { style ->
                            val isSelected = config.mapThemeStyle == style
                            Surface(
                                onClick = { onSelectMapThemeStyle(style) },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("map_theme_${style.name.lowercase()}"),
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                )
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = style.labelVi,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = "Độ sắc nét & thu phóng",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    MapQualityZoom.entries.forEach { zoomOpt ->
                        val isSelected = zoomOpt == config.mapQualityZoom
                        Surface(
                            onClick = {
                                onSelectMapQualityZoom(zoomOpt)
                                activeSheet = null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(16.dp),
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = zoomOpt.labelVi,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (isSelected) {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }
                CustomizerSheetType.FONT_SCALE -> OptionPickerSheet(
                    title = stringResource(R.string.customizer_opt_size),
                    options = FontScaleOption.entries.map { it to it.labelVi },
                    selected = config.fontScale,
                    onSelect = {
                        onSelectFontScale(it)
                        activeSheet = null
                    }
                )
                CustomizerSheetType.HEADER_INFO -> OptionPickerSheet(
                    title = stringResource(R.string.customizer_opt_info),
                    options = HeaderInfoOption.entries.map { it to it.labelVi },
                    selected = config.headerInfo,
                    onSelect = {
                        onSelectHeaderInfo(it)
                        activeSheet = null
                    }
                )
                CustomizerSheetType.SPEED_CAMERA -> OptionPickerSheet(
                    title = stringResource(R.string.customizer_opt_speed),
                    options = SpeedDisplayOption.entries.map { it to it.labelVi },
                    selected = config.speedDisplay,
                    onSelect = {
                        onSelectSpeedDisplay(it)
                        activeSheet = null
                    }
                )
                CustomizerSheetType.BRIGHTNESS -> OptionPickerSheet(
                    title = stringResource(R.string.customizer_opt_brightness),
                    options = BrightnessOption.entries.map { it to it.labelVi },
                    selected = config.brightness,
                    onSelect = {
                        onSelectBrightness(it)
                        activeSheet = null
                    }
                )
                CustomizerSheetType.VIBRATION -> OptionPickerSheet(
                    title = stringResource(R.string.customizer_opt_vibration),
                    options = VibrationDistanceOption.entries.map { it to it.labelVi },
                    selected = config.vibrationDistance,
                    onSelect = {
                        onSelectVibrationDistance(it)
                        activeSheet = null
                    }
                )
                CustomizerSheetType.WRIST -> OptionPickerSheet(
                    title = stringResource(R.string.customizer_opt_wrist),
                    options = WristOrientation.entries.map { it to it.labelVi },
                    selected = config.wristOrientation,
                    onSelect = {
                        onSelectWristOrientation(it)
                        activeSheet = null
                    }
                )
            }
        }
    }
}

@Composable
private fun CustomizerOptionCard(
    badgeColor: Color,
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    badgeText: String? = null
) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 1.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(badgeColor),
                contentAlignment = Alignment.Center
            ) {
                if (badgeText != null) {
                    Text(
                        text = badgeText,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp
                    )
                } else if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun <T> OptionPickerSheet(
    title: String,
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, bottom = 30.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        options.forEach { (value, label) ->
            val isSelected = value == selected
            Surface(
                onClick = { onSelect(value) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(16.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = if (isSelected) 1.5.dp else 1.dp,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Rounded.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}
