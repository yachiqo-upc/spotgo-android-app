package com.yachiqo.spotgo.presentation.driver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yachiqo.spotgo.R
import com.yachiqo.spotgo.data.model.ParkingSpot
import com.yachiqo.spotgo.data.model.ParkingZone
import com.yachiqo.spotgo.data.repository.FavoriteRepository
import com.yachiqo.spotgo.data.repository.ParkingRepository
import com.yachiqo.spotgo.data.repository.RemoteParkingRepository
import com.yachiqo.spotgo.data.repository.RemoteVehicleRepository
import com.yachiqo.spotgo.data.repository.VehicleListResult
import com.yachiqo.spotgo.data.repository.RemoteBillingRepository
import com.yachiqo.spotgo.data.repository.RemotePaymentMethodsResult
import com.yachiqo.spotgo.data.repository.RemotePaymentMethod
import com.yachiqo.spotgo.data.repository.RemotePaymentResult
import com.yachiqo.spotgo.data.repository.RemoteReservationRepository
import com.yachiqo.spotgo.data.repository.RemoteReservationResult
import com.yachiqo.spotgo.data.repository.RemoteSubscription
import com.yachiqo.spotgo.data.repository.RemoteOutstandingBalance
import com.yachiqo.spotgo.data.repository.PaymentRepository
import com.yachiqo.spotgo.data.repository.PeruClock
import com.yachiqo.spotgo.data.repository.ReservationError
import com.yachiqo.spotgo.data.repository.ReservationResult
import com.yachiqo.spotgo.data.repository.START_TIME_OPTIONS
import com.yachiqo.spotgo.data.repository.VehicleRepository
import com.yachiqo.spotgo.data.repository.availableStartOptions
import com.yachiqo.spotgo.data.repository.formatClock
import com.yachiqo.spotgo.data.repository.money
import com.yachiqo.spotgo.data.remote.SpotGoApi
import com.yachiqo.spotgo.data.repository.parseClock
import com.yachiqo.spotgo.presentation.common.FigmaIcon
import com.yachiqo.spotgo.presentation.common.StateBottomSheet
import com.yachiqo.spotgo.presentation.driver.components.*
import com.yachiqo.spotgo.ui.theme.SpotGoTheme
import com.yachiqo.spotgo.ui.theme.SpotGoWarning
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import java.time.ZoneId

/** Sheets of the zone-details reserve flow (mockup 04 + wireflow driver-02). */
private enum class ZoneSheet {
    VEHICLE, DATE, REVIEW,
    NO_VEHICLE, ZONE_FULL, VEHICLE_BUSY, SPOT_TAKEN, OUTSTANDING_BALANCE, PAST_TIME,
    PAYMENT_METHOD_LOADING, PAYMENT_METHOD_SELECTION, PAYMENT_METHOD_UNAVAILABLE, PAYMENT_ERROR,
}

private data class LoadedZoneDriverData(
    val vehicles: VehicleListResult,
    val paymentMethods: RemotePaymentMethodsResult,
    val subscriptions: List<RemoteSubscription>?,
    val balances: List<RemoteOutstandingBalance>?,
)

/**
 * Mockup 04 — Zone details and reserve (US04 / US18): live availability of
 * the zone, vehicle selection from the registered vehicles, date / start
 * time / duration with the estimated total, then the spot selector,
 * review & pay and the simulated payment confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZoneDetailsScreen(
    zoneId: String,
    onBack: () -> Unit,
    onPaid: (String?) -> Unit,
    onMyVehicles: () -> Unit,
    onOpenBalance: () -> Unit,
    onOpenPayments: () -> Unit,
    onUnavailableAction: () -> Unit,
) {
    val resources = LocalResources.current
    val backendMode = SpotGoApi.is_configured()
    var catalogLoading by remember(zoneId, backendMode) {
        mutableStateOf(backendMode && RemoteParkingRepository.facilityForZone(zoneId) == null)
    }
    var catalogFailed by remember(zoneId) { mutableStateOf(false) }
    LaunchedEffect(backendMode, zoneId) {
        if (backendMode && RemoteParkingRepository.facilityForZone(zoneId) == null) {
            catalogLoading = true
            catalogFailed = withContext(Dispatchers.IO) {
                RemoteParkingRepository.loadFacilities()
            } !is com.yachiqo.spotgo.data.repository.ParkingCatalogResult.Success
            catalogLoading = false
        }
    }
    val remoteFacility = RemoteParkingRepository.facilityForZone(zoneId)
    val remoteZone = remoteFacility?.zones?.firstOrNull { it.zone_id == zoneId }
    if (backendMode && (catalogLoading || remoteZone == null)) {
        Column(Modifier.fillMaxSize()) {
            TopAppBar(title = { Text(stringResource(R.string.zone_title)) }, windowInsets = WindowInsets(0),
                navigationIcon = {
                    IconButton(onClick = onBack) { FigmaIcon(R.drawable.ic_back, stringResource(R.string.zone_back)) }
                })
            DriverPanel(outlined = true) {
                Text(
                    stringResource(if (catalogLoading) R.string.zone_catalog_loading
                        else if (catalogFailed) R.string.zone_backend_catalog_error else R.string.zone_not_found),
                    Modifier.padding(18.dp), style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        return
    }
    val initialZone = remoteZone ?: ParkingRepository.zone_by_id(zoneId) ?: ParkingRepository.zones().first()
    val floors = remoteFacility?.zones.orEmpty().ifEmpty { listOf(initialZone) }
        .sortedBy { floor -> floor.name.filterNot(Char::isWhitespace).lowercase(java.util.Locale.ROOT) }
    var floorId by rememberSaveable(zoneId) { mutableStateOf(zoneId) }
    var selectedSpot by remember { mutableStateOf<ParkingSpot?>(null) }
    val zone = floors.firstOrNull { it.zone_id == selectedSpot?.zone_id } ?: initialZone
    val availableCount = if (backendMode) {
        remoteFacility?.availabilityByZone?.get(zone.zone_id) ?: 0
    } else ParkingRepository.available_count(zone.zone_id)
    var remoteVehicles by remember(zoneId) { mutableStateOf(emptyList<com.yachiqo.spotgo.data.model.Vehicle>()) }
    var remotePaymentMethods by remember(zoneId) { mutableStateOf(emptyList<RemotePaymentMethod>()) }
    var remotePlanDiscount by remember(zoneId) { mutableStateOf(0) }
    var remoteHasOpenBalance by remember(zoneId) { mutableStateOf(false) }
    var remoteDriverDataFailed by remember(zoneId) { mutableStateOf(false) }
    var floorStatus by remember { mutableStateOf<Map<String, RemoteParkingRepository.SpotAvailability>?>(null) }
    var placements by remember { mutableStateOf(emptyList<SpotPlacement>()) }
    var timeline by remember { mutableStateOf<List<Boolean>?>(null) }
    var loadingHours by remember { mutableStateOf(false) }
    var rangeStart by remember { mutableStateOf<Int?>(null) }
    var rangeEnd by remember { mutableStateOf<Int?>(null) }
    var loadingSpots by remember { mutableStateOf(false) }
    var loadingDriverData by remember(backendMode, zoneId) { mutableStateOf(backendMode) }
    var selectedTokenId by rememberSaveable { mutableStateOf("") }
    var paymentError by remember { mutableStateOf("") }
    LaunchedEffect(backendMode, zoneId) {
        if (backendMode) {
            val loaded = withContext(Dispatchers.IO) {
                val vehicles = async { RemoteVehicleRepository.loadVehicles() }
                val paymentMethods = async { RemoteBillingRepository.loadPaymentMethods() }
                val subscriptions = async { RemoteBillingRepository.loadSubscriptions() }
                val balances = async { RemoteBillingRepository.loadBalances() }
                LoadedZoneDriverData(vehicles.await(), paymentMethods.await(), subscriptions.await(), balances.await())
            }
            val vehicleResult = loaded.vehicles
            val tokenResult = loaded.paymentMethods
            val subscriptions = loaded.subscriptions
            val balances = loaded.balances
            remoteDriverDataFailed = vehicleResult !is VehicleListResult.Success ||
                tokenResult !is RemotePaymentMethodsResult.Success || subscriptions == null || balances == null
            remoteVehicles = (vehicleResult as? VehicleListResult.Success)?.vehicles.orEmpty()
            remotePaymentMethods = (tokenResult as? RemotePaymentMethodsResult.Success)?.methods.orEmpty()
            remoteHasOpenBalance = balances.orEmpty().any { it.status == "OPEN" }
            val activePlan = subscriptions.orEmpty().firstOrNull { it.status == "ACTIVE" }
            remotePlanDiscount = activePlan?.plan?.get("discount_percent")?.toString()?.toIntOrNull() ?: 0
            selectedTokenId = remotePaymentMethods.firstOrNull { it.isDefault }?.tokenId
                ?: remotePaymentMethods.firstOrNull()?.tokenId.orEmpty()
            loadingDriverData = false
        }
    }
    val vehicles = if (backendMode) remoteVehicles else remember { VehicleRepository.vehicles_for_current_profile() }
    var vehicleId by rememberSaveable { mutableStateOf(if (backendMode) "" else VehicleRepository.default_vehicle()?.vehicle_id ?: "") }
    LaunchedEffect(remoteVehicles) {
        if (backendMode && vehicleId.isBlank()) vehicleId = remoteVehicles.firstOrNull()?.vehicle_id.orEmpty()
    }
    // User request — no reservations in the past (Peru time): when today has
    // no slot left the form starts on "Tomorrow" with a valid start time.
    val todayLabel = stringResource(R.string.zone_today)
    val tomorrowLabel = stringResource(R.string.zone_tomorrow)
    val nextHalfHour = ((PeruClock.minutesOfDay() / 30) + 1) * 30
    var dateOption by rememberSaveable {
        val noToday = if (backendMode) nextHalfHour >= 24 * 60 else availableStartOptions(todayLabel).isEmpty()
        mutableStateOf(if (noToday) tomorrowLabel else todayLabel)
    }
    LaunchedEffect(todayLabel, tomorrowLabel) {
        dateOption = when (dateOption) {
            "Today", "Hoy" -> todayLabel
            "Tomorrow", "Mañana" -> tomorrowLabel
            else -> dateOption
        }
    }
    val startTime = formatClock(rangeStart ?: 0)
    val timeConfirmed = rangeStart != null && rangeEnd != null
    val durationMinutes = if (timeConfirmed) requireNotNull(rangeEnd) - requireNotNull(rangeStart) else 0
    val bookingDate = PeruClock.today().plusDays(if (dateOption == tomorrowLabel) 1 else 0)
    val step = if (backendMode) 30 else 60
    var sheet by remember { mutableStateOf<ZoneSheet?>(null) }
    LaunchedEffect(floorId, backendMode) {
        floorStatus = null
        placements = emptyList()
        if (!backendMode) return@LaunchedEffect
        loadingSpots = true
        val now = java.time.Instant.now()
        val availability = async(Dispatchers.IO) {
            RemoteParkingRepository.spotAvailability(floorId, now.toString(), now.plusSeconds(60).toString())
        }
        placements = withContext(Dispatchers.IO) { loadSpotPlacements(floorId) }
        floorStatus = availability.await()?.associateBy { it.spot.spot_id }
        loadingSpots = false
    }
    LaunchedEffect(selectedSpot, bookingDate) {
        timeline = null
        val spot = selectedSpot ?: return@LaunchedEffect
        loadingHours = true
        timeline = if (backendMode) loadReservationTimeline(spot.spot_id, spot.zone_id, bookingDate)
        else List(24) { hour -> formatClock(hour * 60) in availableStartOptions(dateOption) }
        loadingHours = false
    }
    var paying by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val vehicle = vehicles.firstOrNull { it.vehicle_id == vehicleId }
    val vehicleOptions = vehicles.map { it to stringResource(R.string.vehicles_row_title, it.make, it.model, it.plate) }
    val vehicleLabel = vehicleOptions.firstOrNull { it.first.vehicle_id == vehicleId }?.second
        ?: stringResource(R.string.reserve_no_vehicle_field)
    val openUntil = zone.open_until.ifBlank { stringResource(R.string.zone_hours_unavailable) }
    val grossTotal = zone.hourly_price * durationMinutes / 60.0
    // US20 — the plan discount (Free 0% · Plus 10/15%) applies to the quote.
    val planDiscount = if (backendMode) remotePlanDiscount else PaymentRepository.subscription_discount_percent()
    val total = if (backendMode) grossTotal * (100 - planDiscount.coerceIn(0, 100)) / 100.0
        else ParkingRepository.quoted_amount(grossTotal)
    val totalLabel = if (backendMode) "≈ ${money(total)}" else money(total)
    val startMinutes = parseClock(startTime)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.zone_title)) },
            windowInsets = WindowInsets(0), navigationIcon = {
                IconButton(onClick = onBack) { FigmaIcon(R.drawable.ic_back, stringResource(R.string.zone_back)) }
            })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)
            .padding(top = 14.dp, bottom = 18.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            ZoneMap(initialZone, onUnavailableAction, backendMode)
            Row(Modifier.fillMaxWidth().heightIn(min = 42.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(zone.name, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                if (availableCount > 0) StatusBadge(stringResource(R.string.driver_available))
                else StatusBadge(stringResource(R.string.explore_no_spots), positive = false)
            }
            Text(if (backendMode) zone.location else stringResource(R.string.zone_address_format, zone.location),
                style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(Modifier.fillMaxWidth().heightIn(min = 78.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ZoneStat(if (availableCount > 0) availableCount.toString() else "0",
                    stringResource(R.string.zone_available_spots),
                    if (availableCount > 0) DriverAvailable else SpotGoWarning, Modifier.weight(1f))
                ZoneStat(money(zone.hourly_price), stringResource(R.string.driver_per_hour),
                    MaterialTheme.colorScheme.primary, Modifier.weight(1f))
                ZoneStat(openUntil, stringResource(R.string.zone_open_until),
                    MaterialTheme.colorScheme.onSurface, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).height(40.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf(R.string.driver_covered to "COVERED", R.string.driver_ev to "EV",
                    R.string.zone_accessible to "ACCESSIBLE").forEach { (label, token) ->
                    if (zone.amenities.contains(token)) {
                        FilterChip(false, {}, { Text(stringResource(label)) })
                    }
                }
            }
            DriverSectionTitle(stringResource(R.string.zone_reserve_title))

            PickerField(
                label = stringResource(R.string.zone_vehicle),
                value = vehicleLabel,
                onClick = { sheet = ZoneSheet.VEHICLE },
            )
            PickerField(stringResource(R.string.zone_date), dateOption, onClick = { sheet = ZoneSheet.DATE })
            ReservationFloorPlan(
                floors = floors,
                floorId = floorId,
                spots = if (backendMode) RemoteParkingRepository.spotsForZone(floorId)
                    else ParkingRepository.available_spots(floorId),
                placements = placements,
                status = floorStatus,
                loading = loadingSpots,
                confirmed = selectedSpot,
                onFloor = { nextFloor ->
                    if (nextFloor != floorId) {
                        floorId = nextFloor
                        selectedSpot = null
                        rangeStart = null
                        rangeEnd = null
                    }
                },
                onConfirmSpot = {
                    selectedSpot = it
                    timeline = null
                    loadingHours = true
                    rangeStart = null
                    rangeEnd = null
                },
            )
            selectedSpot?.let { spot ->
                ReservationTimeline(spot.code, timeline, loadingHours, rangeStart, rangeEnd, { start, end ->
                    rangeStart = start
                    rangeEnd = end
                }, step)
            }

            if (planDiscount > 0) {
                Row(Modifier.fillMaxWidth().heightIn(min = 34.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.zone_plan_discount, planDiscount), Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("-${money(grossTotal - total)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 38.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.zone_total), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(totalLabel, style = MaterialTheme.typography.titleLarge)
            }

            if (availableCount == 0) {
                Text(
                    stringResource(R.string.reserve_zone_full_message),
                    style = MaterialTheme.typography.bodyMedium,
                    color = SpotGoWarning,
                )
            }

            DriverPrimaryButton(
                label = stringResource(R.string.zone_continue),
                enabled = !loadingDriverData && selectedSpot != null && timeConfirmed,
                onClick = {
                    when {
                        remoteDriverDataFailed -> {
                            paymentError = resources.getString(R.string.zone_backend_data_error)
                            sheet = ZoneSheet.PAYMENT_ERROR
                        }
                        vehicles.isEmpty() -> sheet = ZoneSheet.NO_VEHICLE
                        backendMode && remoteHasOpenBalance -> sheet = ZoneSheet.OUTSTANDING_BALANCE
                        !backendMode && availableCount == 0 -> sheet = ZoneSheet.ZONE_FULL
                        backendMode && remotePaymentMethods.isEmpty() -> sheet = ZoneSheet.PAYMENT_METHOD_UNAVAILABLE
                        !backendMode && PaymentRepository.has_open_balance() -> sheet = ZoneSheet.OUTSTANDING_BALANCE
                        PeruClock.isPast(ParkingRepository.resolve_start(dateOption, startTime)) ->
                            sheet = ZoneSheet.PAST_TIME
                        else -> sheet = ZoneSheet.REVIEW
                    }
                },
            )
            if (remoteDriverDataFailed) {
                Text(stringResource(R.string.zone_backend_data_error), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error)
            }
        }
    }

    when (sheet) {
        ZoneSheet.VEHICLE -> VehicleSheet(
            vehicleLabels = vehicleOptions.map { it.second },
            selectedLabel = vehicleLabel,
            onSelect = { label ->
                vehicleId = vehicleOptions.firstOrNull { it.second == label }?.first?.vehicle_id ?: vehicleId
            },
            onAddVehicle = { sheet = null; onMyVehicles() },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.DATE -> OptionsSheet(
            title = stringResource(R.string.zone_date),
            options = listOf(todayLabel, tomorrowLabel),
            selected = dateOption,
            onSelect = { label ->
                if (dateOption != label) {
                    dateOption = label
                    timeline = null
                    loadingHours = selectedSpot != null
                    rangeStart = null
                    rangeEnd = null
                }
                sheet = null
            },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.REVIEW -> ReviewPaySheet(
            spotCode = selectedSpot?.code ?: "",
            vehicleLabel = vehicleLabel,
            dateLabel = dateOption,
            startLabel = formatClock(startMinutes),
            endLabel = formatClock((startMinutes + durationMinutes) % 1440),
            zoneName = zone.name,
            amountLabel = totalLabel,
            paymentMethodLabel = if (backendMode)
                remotePaymentMethods.firstOrNull { it.tokenId == selectedTokenId }?.label ?: stringResource(R.string.payments_no_method)
            else null,
            paying = paying,
            onPay = {
                val spot = selectedSpot
                if (spot != null) {
                    paying = true
                    scope.launch {
                        if (backendMode) {
                            val start = ParkingRepository.resolve_start(dateOption, startTime)
                                .atZone(ZoneId.of("America/Lima")).toInstant()
                            val end = start.plusSeconds(durationMinutes * 60L)
                            val created = withContext(Dispatchers.IO) {
                                RemoteReservationRepository.createReservation(
                                    spot.spot_id, vehicle?.vehicle_id.orEmpty(), start.toString(), end.toString(),
                                )
                            }
                            when (created) {
                                is RemoteReservationResult.Success -> {
                                    withContext(Dispatchers.IO) {
                                        RemoteBillingRepository.payReservation(created.reservation.reservation_id, selectedTokenId)
                                    }
                                    paying = false
                                    // The details screen can complete, reconcile, or retry the remote payment.
                                    onPaid(created.reservation.reservation_id)
                                }
                                RemoteReservationResult.Failure -> {
                                    paying = false
                                    paymentError = resources.getString(R.string.zone_create_reservation_error)
                                    sheet = ZoneSheet.PAYMENT_ERROR
                                }
                            }
                        } else when (val result = ParkingRepository.create_reservation(
                            zone = zone, spot = spot, vehicle = vehicle,
                            date_label = dateOption, start_label = startTime, duration_hours = durationMinutes / 60,
                        )) {
                            is ReservationResult.Failure -> {
                                paying = false
                                sheet = when (result.error) {
                                    ReservationError.VEHICLE_REQUIRED -> ZoneSheet.NO_VEHICLE
                                    ReservationError.VEHICLE_BUSY -> ZoneSheet.VEHICLE_BUSY
                                    ReservationError.SPOT_TAKEN -> ZoneSheet.SPOT_TAKEN
                                    ReservationError.OUTSTANDING_BALANCE -> ZoneSheet.OUTSTANDING_BALANCE
                                    // The selected slot is already in the past (Peru time).
                                    ReservationError.PAST_TIME -> ZoneSheet.PAST_TIME
                                }
                            }
                            is ReservationResult.Success -> {
                                delay(1500) // simulated digital payment approval
                                ParkingRepository.approve_payment(result.reservation.reservation_id)
                                paying = false
                                onPaid(null)
                            }
                        }
                    }
                }
            },
            onChangePaymentMethod = {
                if (backendMode) {
                    sheet = ZoneSheet.PAYMENT_METHOD_LOADING
                    scope.launch {
                        when (val result = withContext(Dispatchers.IO) {
                            RemoteBillingRepository.loadPaymentMethods()
                        }) {
                            is RemotePaymentMethodsResult.Success -> {
                                val methods = result.methods
                                remotePaymentMethods = methods
                                selectedTokenId = methods.firstOrNull { it.tokenId == selectedTokenId }?.tokenId
                                    ?: methods.firstOrNull { it.isDefault }?.tokenId
                                    ?: methods.firstOrNull()?.tokenId.orEmpty()
                                sheet = if (methods.isEmpty()) {
                                    ZoneSheet.PAYMENT_METHOD_UNAVAILABLE
                                } else {
                                    ZoneSheet.PAYMENT_METHOD_SELECTION
                                }
                            }
                            RemotePaymentMethodsResult.Failure -> {
                                paymentError = resources.getString(R.string.zone_backend_data_error)
                                sheet = ZoneSheet.PAYMENT_ERROR
                            }
                        }
                    }
                } else onUnavailableAction()
            },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.PAYMENT_METHOD_LOADING -> PaymentMethodsLoadingSheet(
            onDismissRequest = { sheet = ZoneSheet.REVIEW },
        )

        ZoneSheet.PAYMENT_METHOD_SELECTION -> PaymentMethodSheet(
            methods = remotePaymentMethods,
            selectedTokenId = selectedTokenId,
            onContinue = { tokenId ->
                selectedTokenId = tokenId
                sheet = ZoneSheet.REVIEW
            },
            onDismissRequest = { sheet = ZoneSheet.REVIEW },
        )

        ZoneSheet.PAYMENT_METHOD_UNAVAILABLE -> StateBottomSheet(
            title = stringResource(R.string.zone_payment_method_unavailable_title),
            message = stringResource(R.string.zone_payment_method_unavailable_message),
            primaryText = stringResource(R.string.zone_go_to_payments),
            onPrimary = { sheet = null; onOpenPayments() },
            secondaryText = stringResource(R.string.state_action_close),
            onSecondary = { sheet = ZoneSheet.REVIEW },
            onDismissRequest = { sheet = ZoneSheet.REVIEW },
        )

        ZoneSheet.PAYMENT_ERROR -> StateBottomSheet(
            title = stringResource(R.string.zone_payment_failed_title),
            message = paymentError,
            primaryText = stringResource(R.string.zone_payment_failed_close),
            onPrimary = { sheet = null },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.NO_VEHICLE -> StateBottomSheet(
            title = stringResource(R.string.reserve_no_vehicle_title),
            message = stringResource(R.string.reserve_no_vehicle_message),
            primaryText = stringResource(R.string.reserve_no_vehicle_action),
            onPrimary = { sheet = null; onMyVehicles() },
            secondaryText = stringResource(R.string.state_action_close),
            onSecondary = { sheet = null },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.ZONE_FULL -> StateBottomSheet(
            title = stringResource(R.string.reserve_spot_none),
            message = stringResource(R.string.reserve_zone_full_message),
            primaryText = stringResource(R.string.state_action_close),
            onPrimary = { sheet = null },
            secondaryText = stringResource(R.string.zone_title),
            onSecondary = { sheet = null; onBack() },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.VEHICLE_BUSY -> StateBottomSheet(
            title = stringResource(R.string.reserve_vehicle_busy_title),
            message = stringResource(R.string.reserve_vehicle_busy_message),
            primaryText = stringResource(R.string.state_action_review_form),
            onPrimary = { sheet = null },
            secondaryText = stringResource(R.string.state_action_close),
            onSecondary = { sheet = null },
            onDismissRequest = { sheet = null },
        )

        ZoneSheet.SPOT_TAKEN -> StateBottomSheet(
            title = stringResource(R.string.reserve_spot_taken_title),
            message = stringResource(R.string.reserve_spot_taken_message),
            primaryText = stringResource(R.string.state_action_review_form),
            onPrimary = { sheet = null; selectedSpot = null },
            secondaryText = stringResource(R.string.state_action_close),
            onSecondary = { sheet = null },
            onDismissRequest = { sheet = null },
        )

        // US19 scenario 6 — the outstanding balance blocks the reservation.
        ZoneSheet.OUTSTANDING_BALANCE -> StateBottomSheet(
            title = stringResource(R.string.reserve_balance_blocked_title),
            message = stringResource(R.string.reserve_balance_blocked_message),
            primaryText = stringResource(R.string.reserve_balance_blocked_action),
            onPrimary = { sheet = null; onOpenBalance() },
            secondaryText = stringResource(R.string.state_action_close),
            onSecondary = { sheet = null },
            onDismissRequest = { sheet = null },
        )

        // User request — the chosen date / time is already in the past (Peru).
        ZoneSheet.PAST_TIME -> StateBottomSheet(
            title = stringResource(R.string.reserve_past_time_title),
            message = stringResource(R.string.reserve_past_time_message),
            primaryText = stringResource(R.string.reserve_past_time_action),
            onPrimary = { sheet = ZoneSheet.DATE },
            secondaryText = stringResource(R.string.state_action_close),
            onSecondary = { sheet = null },
            onDismissRequest = { sheet = null },
        )

        null -> Unit
    }
}

/** Read-only field that opens an options bottom sheet on tap (mockup 04). */
@Composable
internal fun PickerField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(modifier) {
        OutlinedTextField(
            value = value, onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label) },
            trailingIcon = { Text(stringResource(R.string.zone_dropdown), color = MaterialTheme.colorScheme.onSurfaceVariant) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer),
        )
        Box(Modifier.matchParentSize().clickable(onClick = onClick))
    }
}

@Composable
private fun ZoneMap(zone: ParkingZone, onUnavailableAction: () -> Unit, backendMode: Boolean) {
    val context = LocalContext.current
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = DriverMapBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))) {
            val scale = maxWidth / 376.dp
            Box(Modifier.fillMaxWidth().height(206.dp * scale)) {
                if (backendMode) {
                    zone.coordinates.toMapPoint(zone.zone_id, zone.name)?.let { point ->
                        MapLibreMapView(
                            points = listOf(point),
                            selectedPointId = point.id,
                            useDeviceLocation = false,
                            onSelectPoint = {},
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else ParkingMapBase()
                Surface(Modifier.offset(152.dp * scale, 68.dp * scale).size(155.dp, 36.dp),
                    color = DriverAvailable, shape = RoundedCornerShape(12.dp)) {
                    Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.explore_parking_marker), style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimary)
                        Text(zone.name.removeSuffix(" Parking"), style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary, maxLines = 1)
                    }
                }
                // Heart saves the parking: it appears on the Saved chip.
                if (!backendMode) {
                    FavoriteButton(FavoriteRepository.is_saved(zone.zone_id),
                        onClick = { FavoriteRepository.toggle(zone.zone_id) },
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 14.dp))
                }
                Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 13.dp, vertical = 16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(14.dp)) {
                    Row(Modifier.padding(start = 10.dp).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (backendMode) zone.location else stringResource(R.string.zone_map_distance, zone.distance_km.toString()),
                            Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                        )
                        TextButton(onClick = { context.openParkingNavigation(zone, onUnavailableAction) },
                            contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Text(stringResource(R.string.zone_directions), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

private fun String.toMapPoint(id: String, title: String): ParkingMapPoint? {
    val parts = split(",")
    if (parts.size != 2) return null
    val longitude = parts[0].trim().toDoubleOrNull() ?: return null
    val latitude = parts[1].trim().toDoubleOrNull() ?: return null
    if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return null
    return ParkingMapPoint(id, title, "", latitude, longitude)
}

@Composable
private fun ZoneStat(value: String, label: String, color: Color, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium.copy(fontSize = 18.sp), color = color, maxLines = 1)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Preview(widthDp = 412, heightDp = 915)
@Composable
private fun ZoneDetailsPreview() {
    SpotGoTheme {
        ZoneDetailsScreen(zoneId = "zne-seed-0003", onBack = {}, onPaid = {}, onMyVehicles = {},
            onOpenBalance = {}, onOpenPayments = {}, onUnavailableAction = {})
    }
}
