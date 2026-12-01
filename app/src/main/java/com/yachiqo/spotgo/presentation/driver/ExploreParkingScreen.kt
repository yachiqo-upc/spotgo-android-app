package com.yachiqo.spotgo.presentation.driver

import android.location.Location
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SearchBar
import androidx.compose.material3.SearchBarDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yachiqo.spotgo.R
import com.yachiqo.spotgo.data.model.ParkingZone
import com.yachiqo.spotgo.data.repository.ParkingCatalogResult
import com.yachiqo.spotgo.data.repository.ParkingFacilityListing
import com.yachiqo.spotgo.data.repository.RemoteParkingRepository
import com.yachiqo.spotgo.data.repository.money
import com.yachiqo.spotgo.data.repository.moneyWhole
import com.yachiqo.spotgo.presentation.common.FigmaIcon
import com.yachiqo.spotgo.presentation.driver.components.DriverMapBackground
import com.yachiqo.spotgo.presentation.driver.components.DriverPage
import com.yachiqo.spotgo.presentation.driver.components.DriverPanel
import com.yachiqo.spotgo.presentation.driver.components.FavoriteButton
import com.yachiqo.spotgo.presentation.driver.components.MapLibreMapView
import com.yachiqo.spotgo.presentation.driver.components.ParkingMapPoint
import com.yachiqo.spotgo.presentation.driver.components.StatusBadge
import com.yachiqo.spotgo.ui.theme.SpotGoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.maplibre.android.geometry.LatLng

/** Driver Explore: tenant facilities are map markers; each facility shows its backend zones. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExploreParkingScreen(
    onOpenZone: (String) -> Unit,
    onUnavailableAction: () -> Unit,
) {
    val timeFormat = remember { DateTimeFormatter.ofPattern("h:mm a", Locale.getDefault()) }
    val initialCatalog = remember { RemoteParkingRepository.cachedCatalog() }
    var facilities by remember { mutableStateOf(initialCatalog?.facilities.orEmpty()) }
    var selectedTenantId by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var userPosition by remember { mutableStateOf<LatLng?>(null) }
    val context = LocalContext.current
    val connectivity = remember(context) {
        context.getSystemService(ConnectivityManager::class.java)
    }
    val networkStatus = remember(connectivity) { connectivity?.validatedConnection() }
    val online = networkStatus?.collectAsState(initial = null)?.value
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var favoriteRequest by remember { mutableStateOf(false) }
    var lastUpdated by remember {
        mutableStateOf(initialCatalog?.loadedAt?.atZone(java.time.ZoneId.systemDefault())?.format(timeFormat) ?: "—")
    }
    var wasOffline by remember { mutableStateOf(false) }
    val favoriteUpdateError = stringResource(R.string.explore_favorite_update_error)
    val backendLoadError = stringResource(R.string.explore_backend_error)
    val scope = rememberCoroutineScope()

    LaunchedEffect(refreshKey, online) {
        if (online == false) {
            wasOffline = true
            loading = false
            return@LaunchedEffect
        }
        if (online == null && networkStatus != null) return@LaunchedEffect
        loading = true
        error = null
        val forceRefresh = refreshKey > 0 || wasOffline
        wasOffline = false
        when (val result = withContext(Dispatchers.IO) { RemoteParkingRepository.loadFacilities(forceRefresh) }) {
            is ParkingCatalogResult.Success -> {
                facilities = result.facilities
                lastUpdated = RemoteParkingRepository.cachedCatalog()?.loadedAt
                    ?.atZone(java.time.ZoneId.systemDefault())?.format(timeFormat) ?: "—"
                if (facilities.none { it.tenantId == selectedTenantId }) {
                    selectedTenantId = ""
                }
            }
            is ParkingCatalogResult.Failure -> error = backendLoadError
        }
        loading = false
    }

    val orderedFacilities = remember(facilities, userPosition) {
        val position = userPosition
        if (position == null) facilities else {
            val distance = FloatArray(1)
            facilities.sortedBy { facility ->
                Location.distanceBetween(
                    position.latitude, position.longitude, facility.latitude, facility.longitude, distance,
                )
                distance[0]
            }
        }
    }
    val visibleFacilities = orderedFacilities.filter { facility ->
        val matchesQuery = query.isBlank() || facility.name.contains(query, ignoreCase = true) ||
            facility.address.contains(query, ignoreCase = true) ||
            facility.zones.any { it.name.contains(query, ignoreCase = true) }
        val matchesFilter = when (filterIndex) {
            0 -> true
            1 -> facility.availableSpots > 0
            2 -> facility.hasCoveredSpots
            3 -> facility.hasEvCharging
            4 -> facility.isFavorite
            else -> true
        }
        matchesQuery && matchesFilter
    }
    val selectedFacility = visibleFacilities.firstOrNull { it.tenantId == selectedTenantId }
        ?: visibleFacilities.firstOrNull()

    DriverPage(
        stringResource(R.string.explore_title),
        stringResource(R.string.explore_subtitle),
        prominentTitle = true,
        contentTopPadding = 10.dp,
    ) {
        SearchBar(
            inputField = {
                SearchBarDefaults.InputField(
                    query = query,
                    onQueryChange = { query = it },
                    onSearch = {},
                    expanded = false,
                    onExpandedChange = {},
                    placeholder = { Text(stringResource(R.string.explore_search)) },
                    leadingIcon = { FigmaIcon(R.drawable.ic_explore) },
                )
            },
            expanded = false,
            onExpandedChange = {},
            modifier = Modifier.fillMaxWidth(),
            windowInsets = WindowInsets(0),
            colors = SearchBarDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        ) {}

        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(40.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(
                R.string.explore_all,
                R.string.explore_spaces_available,
                R.string.explore_covered_parking,
                R.string.explore_electric_charging,
                R.string.explore_saved,
            )
                .forEachIndexed { index, label ->
                    FilterChip(
                        selected = index == filterIndex,
                        onClick = { filterIndex = index },
                        label = { Text(stringResource(label), style = MaterialTheme.typography.bodyMedium) },
                    )
                }
        }

        ExploreMap(
            facilities = visibleFacilities,
            selected = selectedFacility,
            lastUpdated = lastUpdated,
            onRefresh = { refreshKey++ },
            onSelectTenant = { selectedTenantId = it },
            onUserPosition = { userPosition = it },
        )

        val statusMessage = if (online == false) stringResource(R.string.explore_offline) else error
        if (statusMessage != null) {
            DriverPanel(outlined = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(statusMessage, style = MaterialTheme.typography.bodyMedium)
                    if (online != false) {
                        Button(onClick = { refreshKey++ }, enabled = !loading) {
                            Text(stringResource(R.string.explore_refresh))
                        }
                    }
                }
            }
        }
        when {
            loading && facilities.isEmpty() -> DriverPanel(outlined = true) {
                Text(stringResource(R.string.explore_loading_parking), Modifier.padding(16.dp))
            }
            visibleFacilities.isEmpty() && statusMessage == null -> DriverPanel(outlined = true) {
                Text(
                    stringResource(if (filterIndex == 4) R.string.explore_no_saved else R.string.explore_no_match),
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            else -> {
                selectedFacility?.let { facility ->
                    FacilityCard(
                        facility = facility,
                        favoriteRequest = favoriteRequest,
                        favoriteEnabled = online != false && !favoriteRequest,
                        onToggleFavorite = {
                            if (!favoriteRequest) scope.launch {
                                favoriteRequest = true
                                val changed = withContext(Dispatchers.IO) {
                                    RemoteParkingRepository.toggleFavorite(facility)
                                }
                                favoriteRequest = false
                                if (changed) refreshKey++ else error = favoriteUpdateError
                            }
                        },
                        onOpenZone = onOpenZone,
                    )
                }
            }
        }
    }
}

private fun ConnectivityManager.validatedConnection() = callbackFlow {
    val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
            trySend(capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED))
        }

        override fun onLost(network: Network) {
            trySend(false)
        }
    }
    trySend(getNetworkCapabilities(activeNetwork)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true)
    registerDefaultNetworkCallback(callback)
    awaitClose { unregisterNetworkCallback(callback) }
}

@Composable
private fun ExploreMap(
    facilities: List<ParkingFacilityListing>,
    selected: ParkingFacilityListing?,
    lastUpdated: String,
    onRefresh: () -> Unit,
    onSelectTenant: (String) -> Unit,
    onUserPosition: (LatLng?) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = DriverMapBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        MapLibreMapView(
            points = facilities.map { facility ->
                ParkingMapPoint(
                    id = facility.tenantId,
                    title = facility.name,
                    snippet = stringResource(R.string.explore_map_snippet, moneyWhole(facility.hourlyPrice), facility.zones.size),
                    latitude = facility.latitude,
                    longitude = facility.longitude,
                )
            },
            selectedPointId = selected?.tenantId,
            onSelectPoint = onSelectTenant,
            fitParkingPoints = true,
            modifier = Modifier.fillMaxWidth().height(236.dp).clip(RoundedCornerShape(24.dp)),
            showCameraControls = true,
            onUserPosition = onUserPosition,
        ) {
            LastUpdatedBar(lastUpdated, onRefresh, Modifier.align(Alignment.TopCenter))
        }
    }
}

@Composable
private fun LastUpdatedBar(lastUpdated: String, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        ) {
            Text(
                stringResource(R.string.explore_map_updated, lastUpdated),
                Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        androidx.compose.material3.TextButton(onClick = onRefresh) {
            Text(stringResource(R.string.explore_refresh))
        }
    }
}

@Composable
private fun FacilityCard(
    facility: ParkingFacilityListing,
    favoriteRequest: Boolean,
    favoriteEnabled: Boolean,
    onToggleFavorite: () -> Unit,
    onOpenZone: (String) -> Unit,
) {
    Surface(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(facility.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        facility.address,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                FavoriteButton(facility.isFavorite, onClick = onToggleFavorite, enabled = favoriteEnabled)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(money(facility.hourlyPrice), color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp))
                    Text(stringResource(R.string.driver_per_hour), style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                StatusBadge(
                    if (facility.availableSpots > 0) stringResource(R.string.explore_spots, facility.availableSpots)
                    else stringResource(R.string.explore_no_spots),
                    positive = facility.availableSpots > 0,
                )
            }
            Text(stringResource(R.string.explore_zones_and_spaces), style = MaterialTheme.typography.titleSmall)
            facility.zones.forEach { zone ->
                ZoneCard(zone, facility.availabilityByZone[zone.zone_id] ?: 0, onOpenZone)
            }
            if (favoriteRequest) {
                Text(stringResource(R.string.explore_saving_favorite), style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun ZoneCard(zone: ParkingZone, available: Int, onOpenZone: (String) -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(zone.name, style = MaterialTheme.typography.titleSmall)
                    Text(zone.location, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(money(zone.hourly_price), color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.titleSmall)
            }
            // The badge labels are much longer in Spanish ("No hay espacios
            // disponibles" · "Techado" · "Vehículo eléctrico"): a plain Row gives
            // every later badge only the space left over, which squeezes the pill
            // until its text wraps character by character. Wrapping keeps each
            // badge at its natural width and moves the overflow to a new line.
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                StatusBadge(
                    if (available > 0) stringResource(R.string.explore_spots, available)
                    else stringResource(R.string.explore_no_spots),
                    positive = available > 0,
                )
                if (zone.amenities.contains("COVERED")) StatusBadge(stringResource(R.string.driver_covered))
                if (zone.amenities.contains("EV")) StatusBadge(stringResource(R.string.driver_ev))
            }
            Button(
                onClick = { onOpenZone(zone.zone_id) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                shape = RoundedCornerShape(14.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 7.dp),
            ) {
                Text(stringResource(R.string.explore_view_parking))
            }
        }
    }
}

@Preview(widthDp = 412, heightDp = 915)
@Composable
private fun ExploreParkingPreview() {
    SpotGoTheme { ExploreParkingScreen({}, {}) }
}
