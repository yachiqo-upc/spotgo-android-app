package com.yachiqo.spotgo.presentation.driver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import com.yachiqo.spotgo.data.remote.ApiResult
import com.yachiqo.spotgo.data.remote.SpotGoApi
import com.yachiqo.spotgo.presentation.driver.components.DriverMapBackground
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.yachiqo.spotgo.R
import com.yachiqo.spotgo.data.model.ParkingSpot
import com.yachiqo.spotgo.data.model.ParkingZone
import com.yachiqo.spotgo.data.repository.RemoteParkingRepository
import com.yachiqo.spotgo.data.repository.formatClock
import com.yachiqo.spotgo.presentation.driver.components.DriverPrimaryButton
import com.yachiqo.spotgo.presentation.driver.components.DriverAvailable

internal data class SpotPlacement(val id: String, val code: String, val x: Float, val y: Float, val width: Float, val height: Float)

internal fun loadSpotPlacements(zoneId: String): List<SpotPlacement> {
    val response = SpotGoApi.getCached("/api/v1/floor-plans/published-spots?zoneId=$zoneId") as? ApiResult.Success
        ?: return emptyList()
    val elements = runCatching { JSONArray(response.body) }.getOrNull() ?: return emptyList()
    return (0 until elements.length()).mapNotNull { index ->
        val row = elements.optJSONObject(index) ?: return@mapNotNull null
        val x = row.optDouble("x").toFloat()
        val y = row.optDouble("y").toFloat()
        val width = row.optDouble("width").toFloat()
        val height = row.optDouble("height").toFloat()
        if (x !in 0f..1f || y !in 0f..1f || width !in 0.001f..1f || height !in 0.001f..1f)
            return@mapNotNull null
        SpotPlacement(row.optString("spot_id"), row.optString("code"), x, y, width, height)
    }
}

internal suspend fun loadReservationTimeline(
    spotId: String, zoneId: String, date: LocalDate, reservationId: String? = null,
): List<Boolean>? = withContext(Dispatchers.IO) {
    val path = "/api/v1/parking-spots/$spotId/timeline?zoneId=$zoneId&date=$date" +
        (reservationId?.let { "&reservationId=$it" } ?: "")
    val result = SpotGoApi.get(path) as? ApiResult.Success ?: return@withContext null
    runCatching { JSONArray(result.body).let { data -> List(48) { data.getBoolean(it) } } }.getOrNull()
}

@Composable
internal fun ReservationFloorPlan(
    floors: List<ParkingZone>, floorId: String, spots: List<ParkingSpot>,
    placements: List<SpotPlacement>, status: Map<String, RemoteParkingRepository.SpotAvailability>?,
    loading: Boolean, confirmed: ParkingSpot?, onFloor: (String) -> Unit,
    onConfirmSpot: (ParkingSpot) -> Unit,
) {
    var previewId by remember(floorId, confirmed?.spot_id) { mutableStateOf(confirmed?.spot_id) }
    val preview = spots.firstOrNull { it.spot_id == previewId }
    fun stateFor(spot: ParkingSpot): Int = when {
        spot.operational_status !in setOf("ACTIVE", "OPERATIONAL") -> R.string.booking_spot_unavailable
        status?.get(spot.spot_id)?.bookable == false -> R.string.booking_spot_occupied
        else -> R.string.driver_available
    }
    val tile: @Composable (ParkingSpot, Modifier) -> Unit = { spot, modifier ->
        val state = stateFor(spot)
        val color = when (state) {
            R.string.driver_available -> DriverAvailable
            R.string.booking_spot_occupied -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.outline
        }
        BookingTile(spot.code, stringResource(state), color, spot == preview, modifier = modifier) {
            previewId = spot.spot_id
        }
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        floors.forEach { floor ->
            FilterChip(floor.zone_id == floorId, { onFloor(floor.zone_id) }, { Text(floor.name) })
        }
    }
    if (loading) CircularProgressIndicator()
    val spotsById = spots.associateBy { it.spot_id }
    val spotsByCode = spots.associateBy { it.code }
    val positioned = placements.mapNotNull { placement ->
        (spotsById[placement.id] ?: spotsByCode[placement.code])?.let { placement to it }
    }
    if (positioned.isNotEmpty()) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().aspectRatio(1.5f)
                .clip(RoundedCornerShape(16.dp)).background(DriverMapBackground)
        ) {
            positioned.forEach { (placement, spot) ->
                tile(spot, Modifier.offset(maxWidth * placement.x, maxHeight * placement.y)
                    .size(maxWidth * placement.width, maxHeight * placement.height))
            }
        }
    }
    val unplaced = spots.filter { spot -> positioned.none { it.second.spot_id == spot.spot_id } }
    if (unplaced.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            unplaced.sortedBy { it.code }.forEach { tile(it, Modifier) }
        }
    }
    if (spots.isEmpty() && !loading) Text(stringResource(R.string.reserve_spot_none))
    if (preview != null) {
        Text("${preview.code} · ${spotSubtitle(preview)}", style = MaterialTheme.typography.titleMedium)
        Text(stringResource(stateFor(preview)), style = MaterialTheme.typography.bodySmall)
        if (confirmed != preview) {
            DriverPrimaryButton(
                label = stringResource(R.string.booking_confirm_spot),
                enabled = preview.operational_status in setOf("ACTIVE", "OPERATIONAL"),
                onClick = { onConfirmSpot(preview) },
            )
        }
    }
}

@Composable
internal fun ReservationTimeline(
    spotCode: String, available: List<Boolean>?, loading: Boolean, start: Int?, end: Int?,
    onRange: (Int?, Int?) -> Unit, step: Int = 30,
) {
    Text(stringResource(R.string.booking_times_for_spot, spotCode), style = MaterialTheme.typography.titleMedium)
    if (loading) {
        CircularProgressIndicator()
        return
    }
    if (available == null) {
        Text(stringResource(R.string.zone_availability_check_error), color = MaterialTheme.colorScheme.error)
        return
    }
    val scroll = rememberScrollState()
    val cellWidth = 72.dp
    val pixelWidth = with(LocalDensity.current) { cellWidth.roundToPx() }
    LaunchedEffect(available) {
        val first = available.indexOfFirst { it }
        if (first > 0) scroll.scrollTo(first * pixelWidth)
    }
    Text(stringResource(if (start != null && end == null) R.string.booking_choose_end else R.string.booking_choose_start))
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll)) {
        for (index in 0..available.size) {
            val minute = index * step
            val open = available.getOrElse(index) { false }
            val canEnd = start != null && minute > start && minute - start <= 240 &&
                available.subList(start / step, index).all { it }
            val choosingEnd = start != null && end == null
            val selected = minute == start || minute == end || (start != null && end != null && minute in start..end)
            BookingTile(
                text = formatClock(minute % 1440),
                state = stringResource(if (open || canEnd) R.string.driver_available else R.string.booking_spot_unavailable),
                color = if (open || canEnd) DriverAvailable else MaterialTheme.colorScheme.outline,
                selected = selected,
                enabled = if (choosingEnd) canEnd || minute == start else open,
                modifier = Modifier.width(cellWidth),
            ) {
                if (choosingEnd && canEnd) onRange(start, minute)
                else if (choosingEnd) onRange(null, null)
                else onRange(minute, null)
            }
        }
    }
    if (start != null && end != null) Text("${formatClock(start)} – ${formatClock(end % 1440)}")
    if (available.none { it }) Text(stringResource(R.string.booking_no_times))
}

@Composable
private fun BookingTile(
    text: String,
    state: String,
    color: Color,
    selected: Boolean,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val border = if (selected) MaterialTheme.colorScheme.primary else color
    Surface(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (selected) 2.dp else 1.dp, border),
        color = border.copy(alpha = .14f),
        modifier = modifier.widthIn(min = 40.dp).heightIn(min = 40.dp)
            .semantics { contentDescription = "$text, $state" },
    ) {
        Box(Modifier.padding(1.dp), contentAlignment = Alignment.Center) {
            Text(text, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
