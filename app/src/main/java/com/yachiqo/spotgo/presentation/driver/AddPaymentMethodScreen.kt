package com.yachiqo.spotgo.presentation.driver

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.yachiqo.spotgo.R
import com.yachiqo.spotgo.data.repository.CardForm
import com.yachiqo.spotgo.data.repository.CardFormError
import com.yachiqo.spotgo.data.repository.CardFormInput
import com.yachiqo.spotgo.data.repository.RemoteBillingRepository
import com.yachiqo.spotgo.data.repository.RemotePaymentMethodMutationResult
import com.yachiqo.spotgo.presentation.common.FigmaIcon
import com.yachiqo.spotgo.presentation.driver.components.DriverOutlineButton
import com.yachiqo.spotgo.presentation.driver.components.DriverPrimaryButton
import com.yachiqo.spotgo.presentation.driver.components.StatusBadge
import com.yachiqo.spotgo.presentation.login.loginFieldColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun AddPaymentMethodScreen(
    onBack: () -> Unit,
    onSaved: () -> Unit,
    onNotice: (String) -> Unit,
) {
    // Keep simulated card input out of saved instance state.
    var form by remember { mutableStateOf(CardFormInput("", "", "", "")) }
    var cardNumber by remember { mutableStateOf(TextFieldValue("")) }
    var expiry by remember { mutableStateOf(TextFieldValue("")) }
    var error by remember { mutableStateOf<CardFormError?>(null) }
    var saving by remember { mutableStateOf(false) }
    BackHandler(enabled = saving) {}
    val addedMessage = stringResource(R.string.payments_method_added)
    val failedMessage = stringResource(R.string.payments_method_save_failed)
    val focus = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val shape = RoundedCornerShape(16.dp)
    fun edit(input: CardFormInput) {
        form = input
        error = null
    }

    Column(
        Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState()),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, enabled = !saving) {
                FigmaIcon(R.drawable.ic_back, stringResource(R.string.payments_back_to_methods))
            }
            Text(stringResource(R.string.payments_add_method), style = MaterialTheme.typography.titleLarge)
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            StatusBadge(stringResource(R.string.payments_test_mode), positive = false)
            Text(
                stringResource(R.string.payments_simulated_method_help),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = form.holder,
                onValueChange = { edit(form.with(holder = it)) },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.payments_card_holder)) },
                isError = error == CardFormError.HOLDER_REQUIRED,
                supportingText = if (error == CardFormError.HOLDER_REQUIRED) {
                    { Text(stringResource(R.string.payments_card_holder_required)) }
                } else null,
                singleLine = true,
                shape = shape,
                colors = loginFieldColors(),
            )
            OutlinedTextField(
                value = cardNumber,
                onValueChange = {
                    cardNumber = CardFormFormat.capNumber(it)
                    edit(form.with(number = cardNumber.text))
                },
                modifier = Modifier.fillMaxWidth(),
                visualTransformation = CardNumberVisualTransformation,
                label = { Text(stringResource(R.string.payments_card_number)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                isError = error == CardFormError.NUMBER_INVALID || error == CardFormError.BRAND_UNSUPPORTED,
                supportingText = when (error) {
                    CardFormError.NUMBER_INVALID -> {
                        { Text(stringResource(R.string.payments_card_number_invalid)) }
                    }
                    CardFormError.BRAND_UNSUPPORTED -> {
                        { Text(stringResource(R.string.payments_card_brand_unsupported)) }
                    }
                    else -> null
                },
                singleLine = true,
                shape = shape,
                colors = loginFieldColors(),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = expiry,
                    onValueChange = {
                        expiry = CardFormFormat.capExpiration(it)
                        edit(form.with(expiration = expiry.text))
                    },
                    modifier = Modifier.weight(1f),
                    visualTransformation = CardExpirationVisualTransformation,
                    label = { Text(stringResource(R.string.payments_card_expiry)) },
                    placeholder = { Text(stringResource(R.string.payments_card_expiry_hint)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    isError = error == CardFormError.EXPIRY_INVALID,
                    supportingText = if (error == CardFormError.EXPIRY_INVALID) {
                        { Text(stringResource(R.string.payments_card_expiry_invalid)) }
                    } else null,
                    singleLine = true,
                    shape = shape,
                    colors = loginFieldColors(),
                )
                OutlinedTextField(
                    value = form.cvv,
                    onValueChange = { edit(form.with(cvv = it.filter(Char::isDigit).take(4))) },
                    modifier = Modifier.weight(1f),
                    visualTransformation = PasswordVisualTransformation(),
                    label = { Text(stringResource(R.string.payments_card_cvv)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    isError = error == CardFormError.CVV_INVALID,
                    supportingText = if (error == CardFormError.CVV_INVALID) {
                        { Text(stringResource(R.string.payments_card_cvv_invalid)) }
                    } else null,
                    singleLine = true,
                    shape = shape,
                    colors = loginFieldColors(),
                )
            }
            DriverPrimaryButton(
                label = stringResource(if (saving) R.string.payments_method_saving else R.string.payments_add_method_confirm),
                enabled = !saving,
                onClick = {
                    focus.clearFocus()
                    error = CardForm.validate(form)
                    if (error != null) return@DriverPrimaryButton
                    val reference = CardForm.providerTokenRef(form)
                    if (reference == null) {
                        error = CardFormError.BRAND_UNSUPPORTED
                        return@DriverPrimaryButton
                    }
                    saving = true
                    scope.launch {
                        val result = try {
                            withContext(Dispatchers.IO) { RemoteBillingRepository.addPaymentToken(reference) }
                        } finally {
                            saving = false
                        }
                        if (result is RemotePaymentMethodMutationResult.Success) {
                            onNotice(addedMessage)
                            onSaved()
                        } else onNotice(failedMessage)
                    }
                },
            )
            DriverOutlineButton(stringResource(R.string.payments_cancel), onBack, enabled = !saving)
        }
    }
}
