package com.yachiqo.spotgo.presentation.driver

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import com.yachiqo.spotgo.R
import com.yachiqo.spotgo.data.repository.RemoteBillingRepository
import com.yachiqo.spotgo.data.repository.RemotePaymentMethod
import com.yachiqo.spotgo.data.repository.RemotePaymentMethodsResult
import com.yachiqo.spotgo.data.repository.RemotePaymentResult
import com.yachiqo.spotgo.data.repository.RemoteSubscription
import com.yachiqo.spotgo.data.repository.RemoteSubscriptionPlan
import com.yachiqo.spotgo.data.repository.isoDateLabel
import com.yachiqo.spotgo.data.repository.money
import com.yachiqo.spotgo.presentation.common.FigmaIcon
import com.yachiqo.spotgo.presentation.driver.components.*
import com.yachiqo.spotgo.ui.theme.SpotGoAccent
import com.yachiqo.spotgo.ui.theme.SpotGoSuccess
import com.yachiqo.spotgo.ui.theme.SpotGoTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlansScreen(
    onBack: () -> Unit,
    onOpenPayments: () -> Unit,
    onNotice: (String) -> Unit,
) {
    var plans by remember { mutableStateOf<List<RemoteSubscriptionPlan>?>(null) }
    var subscriptions by remember { mutableStateOf<List<RemoteSubscription>?>(null) }
    var methods by remember { mutableStateOf<List<RemotePaymentMethod>?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var busyPlanCode by remember { mutableStateOf("") }
    var pendingPlan by remember { mutableStateOf<RemoteSubscriptionPlan?>(null) }
    var selectedTokenId by remember { mutableStateOf("") }
    var showPaymentMethodUnavailable by remember { mutableStateOf(false) }
    var showCancelConfirmation by remember { mutableStateOf(false) }
    var checkingPaymentMethods by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val resources = LocalResources.current

    LaunchedEffect(Unit) {
        loading = true
        val planRequest = async(Dispatchers.IO) { RemoteBillingRepository.loadPlans() }
        val subscriptionRequest = async(Dispatchers.IO) { RemoteBillingRepository.loadSubscriptions() }
        val methodRequest = async(Dispatchers.IO) { RemoteBillingRepository.loadPaymentMethods() }
        plans = planRequest.await()
        subscriptions = subscriptionRequest.await()
        methods = (methodRequest.await() as? RemotePaymentMethodsResult.Success)?.methods
        loading = false
    }

    val failure = !loading && (plans == null || subscriptions == null || methods == null)
    val activeSubscription = subscriptions.orEmpty().firstOrNull { it.status == "ACTIVE" }
    val successMessage = stringResource(R.string.plans_payment_approved)
    val errorMessage = stringResource(R.string.plans_backend_error)
    val paymentStatusPrefix = stringResource(R.string.plans_payment_status_prefix)
    val cancelledMessage = stringResource(R.string.plans_cancelled)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(title = { Text(stringResource(R.string.plans_title)) },
            windowInsets = WindowInsets(0), navigationIcon = {
                IconButton(onClick = onBack) { FigmaIcon(R.drawable.ic_back, stringResource(R.string.zone_back)) }
            })

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp).padding(top = 6.dp, bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(stringResource(R.string.plans_heading), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.plans_subtitle), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            when {
                loading -> DriverPanel {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp))
                        Text(stringResource(R.string.plans_loading), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                failure -> DriverPanel {
                    Text(errorMessage, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error)
                }
                else -> {
                    DriverPanel(outlined = true) {
                        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(stringResource(R.string.plans_current_label), style = MaterialTheme.typography.labelLarge)
                            Text(activeSubscription?.let {
                                stringResource(planDisplayNameResource(it.planCode))
                            } ?: stringResource(R.string.plans_no_active),
                                style = MaterialTheme.typography.titleMedium, color = SpotGoAccent)
                            activeSubscription?.endAt?.let {
                                Text(stringResource(R.string.plans_end_date, isoDateLabel(it)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    if (plans.orEmpty().isEmpty()) {
                        Text(stringResource(R.string.plans_catalog_empty), style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    plans.orEmpty().forEach { plan ->
                        val isCurrent = activeSubscription?.planCode == plan.code
                        val planName = stringResource(planDisplayNameResource(plan.code))
                        PlanCard(
                            name = planName,
                            price = plan.price.toDoubleOrNull()?.let(::money)
                                ?: stringResource(R.string.plans_price_unavailable),
                            period = stringResource(R.string.plans_billing_period, plan.billingPeriodMonths),
                            discount = stringResource(R.string.plans_discount, plan.discountPercent),
                            current = isCurrent,
                            processing = busy && busyPlanCode == plan.code,
                            enabled = !busy && !checkingPaymentMethods && activeSubscription == null,
                            buttonLabel = when {
                                isCurrent -> stringResource(R.string.plans_current_button)
                                activeSubscription != null -> stringResource(R.string.plans_cancel_first)
                                else -> stringResource(R.string.plans_subscribe)
                            },
                            onClick = {
                                if (!busy && !checkingPaymentMethods) {
                                    checkingPaymentMethods = true
                                    busyPlanCode = plan.code
                                    scope.launch {
                                        val refreshedMethods = withContext(Dispatchers.IO) {
                                            RemoteBillingRepository.loadPaymentMethods()
                                        }
                                        checkingPaymentMethods = false
                                        busyPlanCode = ""
                                        when (refreshedMethods) {
                                            is RemotePaymentMethodsResult.Success -> {
                                                methods = refreshedMethods.methods
                                                if (refreshedMethods.methods.isEmpty()) {
                                                    showPaymentMethodUnavailable = true
                                                } else {
                                                    selectedTokenId = refreshedMethods.methods
                                                        .firstOrNull { it.isDefault }?.tokenId
                                                        ?: refreshedMethods.methods.first().tokenId
                                                    pendingPlan = plan
                                                }
                                            }
                                            RemotePaymentMethodsResult.Failure -> onNotice(errorMessage)
                                        }
                                    }
                                }
                            },
                        )
                    }

                    if (activeSubscription != null) {
                        DriverOutlineButton(
                            label = stringResource(R.string.plans_cancel_subscription),
                            enabled = !busy,
                            onClick = { showCancelConfirmation = true },
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    if (methods.orEmpty().isEmpty() && plans.orEmpty().isNotEmpty()) {
                        Text(stringResource(R.string.plans_tokenization_notice),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (busy || checkingPaymentMethods) CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
    }

    pendingPlan?.let { plan ->
        val selectedMethod = methods.orEmpty().firstOrNull { it.tokenId == selectedTokenId }
        AlertDialog(
            onDismissRequest = { if (!busy) pendingPlan = null },
            title = { Text(stringResource(R.string.plans_confirm_subscription_title)) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        stringResource(
                            R.string.plans_confirm_subscription_summary,
                            stringResource(planDisplayNameResource(plan.code)),
                            plan.price.toDoubleOrNull()?.let(::money)
                                ?: stringResource(R.string.plans_price_unavailable),
                            stringResource(R.string.plans_billing_period, plan.billingPeriodMonths),
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(stringResource(R.string.plans_confirm_card_label),
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    methods.orEmpty().forEach { method ->
                        Row(
                            modifier = Modifier.fillMaxWidth().clickable { selectedTokenId = method.tokenId },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = method.tokenId == selectedTokenId,
                                onClick = { selectedTokenId = method.tokenId },
                            )
                            Text(
                                method.label,
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !busy && selectedMethod != null,
                    onClick = {
                        val method = selectedMethod ?: return@TextButton
                        busy = true
                        busyPlanCode = plan.code
                        scope.launch {
                            val initialPayment = withContext(Dispatchers.IO) {
                                RemoteBillingRepository.paySubscription(plan.code, method.tokenId)
                            }
                            val payment = RemoteBillingRepository.awaitPaymentResolution(initialPayment)
                            busy = false
                            busyPlanCode = ""
                            pendingPlan = null
                            when (payment) {
                                is RemotePaymentResult.Success -> {
                                    if (payment.status == "APPROVED") {
                                        subscriptions = withContext(Dispatchers.IO) {
                                            RemoteBillingRepository.loadSubscriptions()
                                        }
                                        onNotice(successMessage)
                                    } else {
                                        onNotice("$paymentStatusPrefix ${resources.getString(com.yachiqo.spotgo.presentation.paymentStatusResource(payment.status))}")
                                    }
                                }
                                RemotePaymentResult.Failure -> onNotice(errorMessage)
                            }
                        }
                    },
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp))
                    else Text(stringResource(R.string.plans_confirm_subscription))
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { pendingPlan = null }) {
                    Text(stringResource(R.string.plans_cancel))
                }
            },
        )
    }

    if (showPaymentMethodUnavailable) {
        AlertDialog(
            onDismissRequest = { showPaymentMethodUnavailable = false },
            title = { Text(stringResource(R.string.plans_payment_method_required_title)) },
            text = { Text(stringResource(R.string.plans_payment_method_required_message)) },
            confirmButton = {
                TextButton(onClick = {
                    showPaymentMethodUnavailable = false
                    onOpenPayments()
                }) {
                    Text(stringResource(R.string.plans_go_to_payments))
                }
            },
            dismissButton = {
                TextButton(onClick = { showPaymentMethodUnavailable = false }) {
                    Text(stringResource(R.string.plans_cancel))
                }
            },
        )
    }

    if (showCancelConfirmation) {
        val subscription = activeSubscription
        val endDate = subscription?.endAt?.takeIf(String::isNotBlank)?.let(::isoDateLabel)
        AlertDialog(
            onDismissRequest = { if (!busy) showCancelConfirmation = false },
            title = {
                Text(stringResource(
                    R.string.plans_cancel_confirmation_title,
                    subscription?.let { stringResource(planDisplayNameResource(it.planCode)) }.orEmpty(),
                ))
            },
            text = {
                Text(
                    if (endDate != null) stringResource(R.string.plans_cancel_confirmation_message, endDate)
                    else stringResource(R.string.plans_cancel_confirmation_message_no_date),
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        if (subscription != null && !busy) scope.launch {
                            busy = true
                            val cancelled = withContext(Dispatchers.IO) {
                                RemoteBillingRepository.cancelSubscription(subscription.subscriptionId)
                            }
                            if (cancelled) {
                                subscriptions = withContext(Dispatchers.IO) {
                                    RemoteBillingRepository.loadSubscriptions()
                                }
                            }
                            busy = false
                            showCancelConfirmation = false
                            onNotice(if (cancelled) cancelledMessage else errorMessage)
                        }
                    },
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(18.dp))
                    else Text(stringResource(R.string.plans_confirm_cancellation))
                }
            },
            dismissButton = {
                TextButton(enabled = !busy, onClick = { showCancelConfirmation = false }) {
                    Text(stringResource(R.string.plans_keep_plan))
                }
            },
        )
    }
}

@Composable
private fun PlanCard(
    name: String,
    price: String,
    period: String,
    discount: String,
    current: Boolean,
    processing: Boolean,
    enabled: Boolean,
    buttonLabel: String,
    onClick: () -> Unit,
) {
    DriverPanel(outlined = true) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (current) StatusBadge(stringResource(R.string.plans_badge_current))
            }
            Text(price, style = MaterialTheme.typography.headlineSmall.copy(fontSize = 26.sp), color = SpotGoAccent)
            Text(period, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(discount, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DriverPrimaryButton(
                label = if (processing) stringResource(R.string.plans_processing) else buttonLabel,
                onClick = onClick,
                enabled = enabled,
            )
        }
    }
}

@Preview(widthDp = 412, heightDp = 915)
@Composable
private fun PlansPreview() {
    SpotGoTheme { PlansScreen({}, {}, {}) }
}
