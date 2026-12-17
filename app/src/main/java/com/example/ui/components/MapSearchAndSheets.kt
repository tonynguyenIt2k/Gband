package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BatteryChargingFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DirectionsBike
import androidx.compose.material.icons.rounded.DirectionsCar
import androidx.compose.material.icons.rounded.DirectionsWalk
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.TwoWheeler
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.map.ActiveMapRoute
import com.example.map.InAppRoutingEngine
import com.example.map.MapLayerStyle
import com.example.map.NavTargetOutput
import com.example.map.PlaceSearchResult
import com.example.map.RouteManeuverStep
import com.example.model.TravelMode
import com.example.ui.screens.mapManeuverVector
import com.example.ui.theme.BadgeGreen
import com.example.ui.theme.CompanionBlue
import com.example.ui.theme.SpaceGroteskFamily

/**
 * Full-screen white Search Destination overlay matching G Navigation (04:07):
 * Elevated rounded search bar + circular close, Saved Places, Recent Places + "Xoá tất cả",
 * live Photon search results, and bottom blue "Chọn trên bản đồ" action.
 */
@Composable
fun FullScreenSearchOverlay(
    query: String,
    isSearching: Boolean,
    results: List<PlaceSearchResult>,
    savedPlaces: List<PlaceSearchResult>,
    recentPlaces: List<PlaceSearchResult>,
    voiceSearchAvailable: Boolean,
    onQueryChange: (String) -> Unit,
    onSearchSubmit: () -> Unit,
    onVoiceSearchTap: () -> Unit,
    onSelectPlace: (PlaceSearchResult) -> Unit,
    onRemoveSavedPlace: (PlaceSearchResult) -> Unit,
    onRemoveRecentPlace: (PlaceSearchResult) -> Unit,
    onClearAllRecent: () -> Unit,
    onPickOnMap: () -> Unit,
    onClose: () -> Unit
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        try {
            focusRequester.requestFocus()
        } catch (_: Exception) {
            // Safe fallback if window focus isn't ready yet
        }
    }

    Surface(
        color = Color.White,
        modifier = Modifier
            .fillMaxSize()
            .testTag("map_fullscreen_search_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top search bar row: elevated pill input + circular light-gray close button
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.White,
                    shadowElevation = 6.dp,
                    border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                    modifier = Modifier.weight(1f)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = {
                            Text(
                                text = "Chọn điểm đến",
                                color = Color(0xFF64748B),
                                fontSize = 15.5.sp
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Tìm địa điểm",
                                tint = Color(0xFF475569),
                                modifier = Modifier.size(21.dp)
                            )
                        },
                        trailingIcon = {
                            when {
                                isSearching -> {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = CompanionBlue
                                    )
                                }
                                query.isNotEmpty() -> {
                                    IconButton(onClick = { onQueryChange("") }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Xóa từ khóa",
                                            tint = Color(0xFF64748B),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                voiceSearchAvailable -> {
                                    IconButton(
                                        onClick = onVoiceSearchTap,
                                        modifier = Modifier.testTag("search_voice_input_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Tìm bằng giọng nói",
                                            tint = CompanionBlue,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color(0xFF0F172A),
                            unfocusedTextColor = Color(0xFF0F172A),
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            cursorColor = CompanionBlue
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .focusRequester(focusRequester)
                            .testTag("map_destination_input")
                    )
                }

                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("search_overlay_close_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFEEF1F5)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Đóng tìm kiếm",
                            tint = Color(0xFF1E293B),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
            }

            // Content body: Live Search Results OR Saved + Recent Places
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (query.trim().length >= 2) {
                    if (results.isEmpty() && !isSearching) {
                        item {
                            Text(
                                text = "Không tìm thấy địa điểm phù hợp với \"$query\"",
                                color = Color(0xFF64748B),
                                fontSize = 14.5.sp,
                                modifier = Modifier.padding(vertical = 18.dp)
                            )
                        }
                    } else {
                        items(results) { place ->
                            SearchPlaceRow(
                                place = place,
                                icon = Icons.Rounded.LocationOn,
                                iconTint = CompanionBlue,
                                iconBg = CompanionBlue.copy(alpha = 0.12f),
                                onClick = { onSelectPlace(place) },
                                onRemove = null
                            )
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                        }
                    }
                } else {
                    // Section 1: Địa điểm đã lưu
                    item {
                        Text(
                            text = "Địa điểm đã lưu",
                            color = Color(0xFF64748B),
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                        )
                    }
                    if (savedPlaces.isEmpty()) {
                        item {
                            Text(
                                text = "Chưa có địa điểm đã lưu",
                                color = Color(0xFF64748B),
                                fontSize = 15.sp,
                                modifier = Modifier.padding(top = 2.dp, bottom = 18.dp)
                            )
                        }
                    } else {
                        items(savedPlaces) { saved ->
                            val isHome = saved.shortName.startsWith("Nhà • ")
                            SearchPlaceRow(
                                place = saved,
                                icon = if (isHome) Icons.Rounded.Home else Icons.Rounded.Star,
                                iconTint = if (isHome) CompanionBlue else Color(0xFFF59E0B),
                                iconBg = if (isHome) CompanionBlue.copy(alpha = 0.12f) else Color(0xFFFEF3C7),
                                onClick = { onSelectPlace(saved) },
                                onRemove = { onRemoveSavedPlace(saved) }
                            )
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                        }
                        item { Spacer(modifier = Modifier.height(10.dp)) }
                    }

                    // Section 2: Gần đây + Xoá tất cả
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Gần đây",
                                color = Color(0xFF64748B),
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (recentPlaces.isNotEmpty()) {
                                TextButton(
                                    onClick = onClearAllRecent,
                                    modifier = Modifier.testTag("search_clear_recent_button")
                                ) {
                                    Text(
                                        text = "Xoá tất cả",
                                        color = CompanionBlue,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }

                    if (recentPlaces.isEmpty()) {
                        item {
                            Text(
                                text = "Chưa có địa điểm tìm kiếm gần đây",
                                color = Color(0xFF94A3B8),
                                fontSize = 14.5.sp,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    } else {
                        items(recentPlaces) { recent ->
                            SearchPlaceRow(
                                place = recent,
                                icon = Icons.Rounded.History,
                                iconTint = Color(0xFF334155),
                                iconBg = Color(0xFFF1F3F6),
                                onClick = { onSelectPlace(recent) },
                                onRemove = { onRemoveRecentPlace(recent) }
                            )
                            HorizontalDivider(color = Color(0xFFF1F5F9))
                        }
                    }
                }
            }

            // Bottom centered blue "Chọn trên bản đồ" action (matching Screenshot 04:07)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                TextButton(
                    onClick = onPickOnMap,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("search_pick_on_map_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocationOn,
                        contentDescription = null,
                        tint = CompanionBlue,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Chọn trên bản đồ",
                        color = CompanionBlue,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun SearchPlaceRow(
    place: PlaceSearchResult,
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(20.dp)
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = place.shortName,
                color = Color(0xFF0F172A),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = place.addressDetail,
                color = Color(0xFF64748B),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onRemove != null) {
            IconButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Rounded.DeleteOutline,
                    contentDescription = "Xóa địa điểm",
                    tint = Color(0xFF94A3B8),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

/**
 * Idle bottom dock with "Tìm địa điểm" pill (tap opens FullScreenSearchOverlay)
 * + quick POI chips (Trạm xăng | Trạm sạc | Đổi pin).
 */
@Composable
fun IdleExploreBottomSheet(
    query: String,
    errorText: String?,
    onOpenSearch: () -> Unit,
    onQuickPoiTap: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = Color.White,
        shadowElevation = 16.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!errorText.isNullOrBlank()) {
                Text(
                    text = errorText,
                    color = Color(0xFFDC2626),
                    fontSize = 12.5.sp
                )
            }

            Surface(
                onClick = onOpenSearch,
                shape = RoundedCornerShape(50),
                color = Color(0xFFF6F7F9),
                border = BorderStroke(1.dp, Color(0xFFE5E7EB)),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("map_open_search_pill")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Tìm địa điểm",
                        tint = Color(0xFF475569),
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = query.ifBlank { "Tìm địa điểm" },
                        color = if (query.isBlank()) Color(0xFF64748B) else Color(0xFF0F172A),
                        fontSize = 15.5.sp,
                        fontWeight = if (query.isBlank()) FontWeight.Normal else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                QuickPoiChip(
                    icon = Icons.Rounded.LocalGasStation,
                    label = "Trạm xăng",
                    onClick = { onQuickPoiTap("Trạm xăng") },
                    tag = "poi_gas_station"
                )
                QuickPoiChip(
                    icon = Icons.Rounded.Bolt,
                    label = "Trạm sạc",
                    onClick = { onQuickPoiTap("Trạm sạc VinFast") },
                    tag = "poi_ev_charger"
                )
                QuickPoiChip(
                    icon = Icons.Rounded.BatteryChargingFull,
                    label = "Đổi pin",
                    onClick = { onQuickPoiTap("Trạm đổi pin") },
                    tag = "poi_battery_swap"
                )
            }
        }
    }
}

@Composable
private fun QuickPoiChip(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tag: String
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = Color.Transparent,
        modifier = Modifier
            .height(48.dp)
            .testTag(tag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color(0xFF1E293B),
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = label,
                color = Color(0xFF0F172A),
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/**
 * Route Preview bottom sheet matching Screenshot 04:08:
 * Title + address + Star / Home / Collapse chevron / Close buttons,
 * Mode row with ETAs, selectable Route Cards ("Nhanh nhất"), viaRoad + ETA,
 * "Điện thoại | Đồng hồ" toggle, and "Hủy tuyến" + blue "Bắt đầu" CTA.
 */
@Composable
fun RoutePreviewBottomSheet(
    place: PlaceSearchResult,
    isPlaceSaved: Boolean,
    routes: List<ActiveMapRoute>,
    selectedRouteIndex: Int,
    selectedMode: TravelMode,
    modeDurationsSec: Map<TravelMode, Int>,
    etaClockText: String,
    targetOutput: NavTargetOutput,
    isCalculating: Boolean,
    errorText: String?,
    onToggleSavePlace: () -> Unit,
    onSaveHomePlace: () -> Unit,
    onSelectMode: (TravelMode) -> Unit,
    onSelectRoute: (Int) -> Unit,
    onSelectTargetOutput: (NavTargetOutput) -> Unit,
    onStart: () -> Unit,
    onClose: () -> Unit
) {
    val activeRoute = routes.getOrNull(selectedRouteIndex) ?: routes.firstOrNull()
    var collapsed by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = Color.White,
        shadowElevation = 18.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Destination header + Star / Home / Collapse / Close actions (Screenshot 04:08)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = place.shortName,
                        color = Color(0xFF0F172A),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = place.addressDetail,
                        color = Color(0xFF64748B),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onToggleSavePlace,
                    modifier = Modifier.testTag("route_preview_save_star")
                ) {
                    Icon(
                        imageVector = if (isPlaceSaved) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = if (isPlaceSaved) "Bỏ lưu địa điểm" else "Lưu địa điểm",
                        tint = if (isPlaceSaved) Color(0xFFF59E0B) else Color(0xFF475569),
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onSaveHomePlace,
                    modifier = Modifier.testTag("route_preview_save_home")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "Lưu làm địa chỉ Nhà",
                        tint = Color(0xFF475569),
                        modifier = Modifier.size(21.dp)
                    )
                }
                IconButton(
                    onClick = { collapsed = !collapsed },
                    modifier = Modifier.testTag("route_preview_collapse_toggle")
                ) {
                    Icon(
                        imageVector = if (collapsed) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                        contentDescription = if (collapsed) "Mở rộng chi tiết" else "Thu gọn chi tiết",
                        tint = Color(0xFF475569),
                        modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("route_preview_close_button")
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF1F5F9)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Đóng",
                            tint = Color(0xFF334155),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = !collapsed,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Transport Mode Row (Ô tô | Xe máy | Xe đạp | Đi bộ)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val modes = listOf(
                            TravelMode.DRIVING to Icons.Rounded.DirectionsCar,
                            TravelMode.MOTORCYCLE to Icons.Rounded.TwoWheeler,
                            TravelMode.BICYCLING to Icons.Rounded.DirectionsBike,
                            TravelMode.WALKING to Icons.Rounded.DirectionsWalk
                        )
                        modes.forEach { (mode, icon) ->
                            val selected = selectedMode == mode
                            val durSec = modeDurationsSec[mode]
                            val label = if (durSec != null) InAppRoutingEngine.formatDurationVi(durSec) else mode.labelVi
                            Surface(
                                onClick = { onSelectMode(mode) },
                                shape = RoundedCornerShape(50),
                                color = if (selected) CompanionBlue.copy(alpha = 0.14f) else Color.Transparent,
                                modifier = Modifier
                                    .height(44.dp)
                                    .testTag("preview_mode_${mode.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = mode.labelVi,
                                        tint = if (selected) CompanionBlue else Color(0xFF64748B),
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Text(
                                        text = label,
                                        color = if (selected) CompanionBlue else Color(0xFF475569),
                                        fontSize = 13.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // Selectable Alternative Route Cards
                    if (isCalculating) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.5.dp,
                                color = CompanionBlue
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Đang tìm các tuyến đường tối ưu…",
                                color = Color(0xFF475569),
                                fontSize = 13.5.sp
                            )
                        }
                    } else if (!errorText.isNullOrBlank()) {
                        Text(
                            text = errorText,
                            color = Color(0xFFDC2626),
                            fontSize = 13.sp
                        )
                    } else if (routes.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            routes.forEachIndexed { idx, route ->
                                val isSelected = idx == selectedRouteIndex
                                Surface(
                                    onClick = { onSelectRoute(idx) },
                                    shape = RoundedCornerShape(16.dp),
                                    color = if (isSelected) CompanionBlue.copy(alpha = 0.08f) else Color(0xFFF1F5F9),
                                    border = if (isSelected) BorderStroke(1.5.dp, CompanionBlue) else null,
                                    modifier = Modifier.testTag("route_option_card_$idx")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = InAppRoutingEngine.formatDurationVi(route.totalDurationSeconds),
                                            color = if (isSelected) CompanionBlue else Color(0xFF0F172A),
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Text(
                                                text = InAppRoutingEngine.formatDistanceVi(route.totalDistanceMeters),
                                                color = Color(0xFF64748B),
                                                fontSize = 12.5.sp
                                            )
                                            if (route.isFastest) {
                                                Text(
                                                    text = "Nhanh nhất",
                                                    color = BadgeGreen,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (activeRoute != null) {
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                if (activeRoute.viaRoad.isNotBlank()) {
                                    Text(
                                        text = "qua ${activeRoute.viaRoad}",
                                        color = Color(0xFF475569),
                                        fontSize = 13.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (etaClockText.isNotBlank()) {
                                    Text(
                                        text = "Dự kiến đến lúc $etaClockText",
                                        color = Color(0xFF475569),
                                        fontSize = 13.5.sp
                                    )
                                }
                            }
                        }
                    }

                    // Segmented "Điện thoại | Đồng hồ" Output Toggle
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color(0xFFF1F5F9),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            NavTargetOutput.entries.forEach { target ->
                                val selected = targetOutput == target
                                Surface(
                                    onClick = { onSelectTargetOutput(target) },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) Color.White else Color.Transparent,
                                    shadowElevation = if (selected) 2.dp else 0.dp,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .testTag("nav_target_${target.name.lowercase()}")
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = target.labelVi,
                                            color = if (selected) Color(0xFF0F172A) else Color(0xFF475569),
                                            fontSize = 14.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Bottom Action Row: Hủy tuyến | Bắt đầu (always visible even when collapsed)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onClose,
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(1.dp, Color(0xFFE2E8F0)),
                    modifier = Modifier
                        .weight(0.9f)
                        .height(50.dp)
                        .testTag("route_preview_cancel_button")
                ) {
                    Text(
                        text = "Hủy tuyến",
                        color = Color(0xFF0F172A),
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                Button(
                    onClick = onStart,
                    enabled = activeRoute != null && !isCalculating,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(containerColor = CompanionBlue),
                    modifier = Modifier
                        .weight(1.2f)
                        .height(50.dp)
                        .testTag("route_preview_start_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Navigation,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Bắt đầu",
                        color = Color.White,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

/**
 * Expandable Active Navigation Bottom Sheet matching Screenshots 04:11:27 & 04:11:32:
 * - Crisp White surface in Light/Satellite mode, dark surface in Dark mode.
 * - Collapsed: "^" chevron + ETA | Duration | Distance + circular "×" button.
 * - Expanded: "⌄" chevron + ETA | Duration | Distance + destination pin +
 *   "Tìm kiếm trên tuyến đường" + "Tuỳ chỉnh hiển thị" + full-width red "Dừng chỉ dẫn" pill.
 */
@Composable
fun ActiveNavigationExpandableSheet(
    destinationName: String,
    etaClock: String,
    durationText: String,
    distanceText: String,
    darkTheme: Boolean,
    expanded: Boolean,
    mapLayerStyle: MapLayerStyle,
    voiceMuted: Boolean,
    is3dPerspective: Boolean,
    onToggleExpanded: () -> Unit,
    onSearchAlongRoute: () -> Unit,
    onSelectMapLayer: (MapLayerStyle) -> Unit,
    onToggleVoiceMute: () -> Unit,
    onToggle3dPerspective: () -> Unit,
    onStop: () -> Unit
) {
    var showDisplayCustomizer by remember { mutableStateOf(false) }

    val surfaceBg = if (darkTheme) Color(0xFF0B0D11) else Color.White
    val primaryText = if (darkTheme) Color.White else Color(0xFF0F172A)
    val secondaryText = if (darkTheme) Color(0xFF94A3B8) else Color(0xFF64748B)
    val dividerColor = if (darkTheme) Color(0xFF1F242D) else Color(0xFFF1F5F9)
    val closeCircleBg = if (darkTheme) Color(0xFF1E222B) else Color(0xFFEEF1F5)

    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = surfaceBg,
        shadowElevation = 18.dp,
        border = if (darkTheme) BorderStroke(1.dp, Color(0xFF1F222A)) else null,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 14.dp)
        ) {
            // Top centered expand/collapse chevron handle (48.dp touch target)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clickable(onClick = onToggleExpanded)
                    .testTag("active_nav_sheet_toggle"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (expanded) Icons.Rounded.KeyboardArrowDown else Icons.Rounded.KeyboardArrowUp,
                    contentDescription = if (expanded) "Thu gọn bảng chỉ dẫn" else "Mở rộng tùy chọn dẫn đường",
                    tint = secondaryText,
                    modifier = Modifier.size(26.dp)
                )
            }

            // Metrics Row: Giờ đến | Thời gian | Quãng đường (+ circular close when collapsed)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = if (expanded) 14.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                ActiveEtaMetric(
                    value = etaClock,
                    label = "Giờ đến",
                    primaryColor = primaryText,
                    secondaryColor = secondaryText
                )
                ActiveEtaMetric(
                    value = durationText,
                    label = "Thời gian",
                    primaryColor = primaryText,
                    secondaryColor = secondaryText
                )
                ActiveEtaMetric(
                    value = distanceText,
                    label = "Quãng đường",
                    primaryColor = primaryText,
                    secondaryColor = secondaryText
                )
                if (!expanded) {
                    IconButton(
                        onClick = onStop,
                        modifier = Modifier.testTag("map_stop_and_close_button")
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(CircleShape)
                                .background(closeCircleBg),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dừng chỉ dẫn",
                                tint = primaryText,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                }
            }

            // Expanded section matching Screenshot 04:11:27
            AnimatedVisibility(
                visible = expanded,
                enter = expandVertically(),
                exit = shrinkVertically()
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    HorizontalDivider(color = dividerColor)

                    // Destination Pin Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LocationOn,
                            contentDescription = null,
                            tint = secondaryText,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = destinationName,
                            color = primaryText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    HorizontalDivider(color = dividerColor)

                    // "Tìm kiếm trên tuyến đường"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clickable(onClick = onSearchAlongRoute)
                            .testTag("nav_search_along_route"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = secondaryText,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Tìm kiếm trên tuyến đường",
                            color = primaryText,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    HorizontalDivider(color = dividerColor)

                    // "Tuỳ chỉnh hiển thị"
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .clickable { showDisplayCustomizer = !showDisplayCustomizer }
                            .testTag("nav_customize_display"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Tune,
                            contentDescription = null,
                            tint = secondaryText,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "Tuỳ chỉnh hiển thị",
                            color = primaryText,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (showDisplayCustomizer) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = secondaryText,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(visible = showDisplayCustomizer) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                MapLayerStyle.entries.forEach { style ->
                                    val active = mapLayerStyle == style
                                    Surface(
                                        onClick = { onSelectMapLayer(style) },
                                        shape = RoundedCornerShape(50),
                                        color = if (active) CompanionBlue else closeCircleBg,
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(40.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = when (style) {
                                                    MapLayerStyle.LIGHT -> "Sáng"
                                                    MapLayerStyle.DARK -> "Tối"
                                                    MapLayerStyle.SATELLITE -> "Vệ tinh"
                                                },
                                                color = if (active) Color.White else primaryText,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Surface(
                                    onClick = onToggleVoiceMute,
                                    shape = RoundedCornerShape(50),
                                    color = if (!voiceMuted) CompanionBlue.copy(alpha = 0.14f) else closeCircleBg,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(40.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxSize(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center
                                    ) {
                                        Icon(
                                            imageVector = if (voiceMuted) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = null,
                                            tint = if (!voiceMuted) CompanionBlue else secondaryText,
                                            modifier = Modifier.size(17.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = if (voiceMuted) "Đang tắt tiếng" else "Giọng nói bật",
                                            color = if (!voiceMuted) CompanionBlue else primaryText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                                Surface(
                                    onClick = onToggle3dPerspective,
                                    shape = RoundedCornerShape(50),
                                    color = if (is3dPerspective) CompanionBlue.copy(alpha = 0.14f) else closeCircleBg,
                                    modifier = Modifier
                                        .weight(0.75f)
                                        .height(40.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = if (is3dPerspective) "Góc nhìn 3D" else "Góc nhìn 2D",
                                            color = if (is3dPerspective) CompanionBlue else primaryText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    // Full-width Brick-Red "Dừng chỉ dẫn" CTA (Screenshot 04:11:27)
                    Button(
                        onClick = onStop,
                        shape = RoundedCornerShape(50),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFC04037),
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("map_stop_navigation_red_button")
                    ) {
                        Text(
                            text = "Dừng chỉ dẫn",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ActiveEtaMetric(
    value: String,
    label: String,
    primaryColor: Color,
    secondaryColor: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            color = primaryColor,
            fontFamily = SpaceGroteskFamily,
            fontSize = 23.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = label,
            color = secondaryColor,
            fontSize = 12.5.sp
        )
    }
}

/**
 * Stacked floating Turn-by-Turn Steps Overlay matching Screenshot 04:11:32:
 * Tapping the top maneuver banner expands all upcoming steps as individual rounded cards
 * with a centered circular "^" dismiss button below.
 */
@Composable
fun ExpandedManeuverStepsOverlay(
    steps: List<RouteManeuverStep>,
    currentStepIndex: Int,
    distanceToNextTurnMeters: Int,
    darkTheme: Boolean,
    onCollapse: () -> Unit,
    modifier: Modifier = Modifier
) {
    val upcoming = remember(steps, currentStepIndex) {
        steps.drop(currentStepIndex.coerceAtLeast(0))
    }
    val cardBg = if (darkTheme) Color(0xFF0C0E14) else Color.White
    val primaryText = if (darkTheme) Color.White else Color(0xFF0F172A)
    val secondaryText = if (darkTheme) Color(0xFFCBD5E1) else Color(0xFF334155)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("expanded_maneuver_steps_overlay"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            itemsIndexed(upcoming) { relIdx, step ->
                val distMeters = if (relIdx == 0) distanceToNextTurnMeters else step.distanceMeters
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = cardBg,
                    shadowElevation = 8.dp,
                    border = if (darkTheme) BorderStroke(1.dp, Color(0xFF20242E)) else null,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Icon(
                            imageVector = mapManeuverVector(step.maneuver),
                            contentDescription = step.maneuver.vietnameseLabel,
                            tint = primaryText,
                            modifier = Modifier.size(34.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = InAppRoutingEngine.formatDistanceVi(distMeters),
                                color = primaryText,
                                fontFamily = SpaceGroteskFamily,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = step.instructionVi,
                                color = secondaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Normal,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Centered circular "^" collapse button (matching Screenshot 04:11:32)
        IconButton(
            onClick = onCollapse,
            modifier = Modifier
                .size(52.dp)
                .testTag("collapse_maneuver_steps_button")
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .shadow(8.dp, CircleShape)
                    .clip(CircleShape)
                    .background(if (darkTheme) Color(0xFF1F232C) else Color(0xFFF3F4F9)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Thu gọn danh sách bước rẽ",
                    tint = primaryText,
                    modifier = Modifier.size(26.dp)
                )
            }
        }
    }
}
