package com.yachiqo.spotgo.presentation.login

import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yachiqo.spotgo.R
import com.yachiqo.spotgo.locale.AppLocale

@Composable
internal fun LanguagePicker(onClose: () -> Unit) {
    val activity = LocalActivity.current
    val language = AppLocale.currentLanguageTag(LocalContext.current)
    val colors = MaterialTheme.colorScheme
    val optionShape = RoundedCornerShape(16.dp)
    AlertDialog(
        onDismissRequest = onClose,
        title = {
            Text(stringResource(R.string.profile_language), style = MaterialTheme.typography.titleLarge)
        },
        text = {
            Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                for ((tag, label) in listOf(
                    AppLocale.ENGLISH_US to R.string.profile_language_english_us,
                    AppLocale.SPANISH_LATAM to R.string.profile_language_spanish_latam,
                )) {
                    val selected = language == tag
                    Surface(
                        modifier = Modifier.fillMaxWidth().clip(optionShape),
                        shape = optionShape,
                        color = if (selected) colors.primary.copy(alpha = 0.12f) else colors.surfaceContainer,
                        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
                    ) {
                        Row(
                            Modifier.fillMaxWidth()
                                .selectable(selected, role = Role.RadioButton) {
                                    onClose()
                                    if (!selected) activity?.let { AppLocale.select(it, tag) }
                                }
                                .heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = selected, onClick = null)
                            Text(
                                stringResource(label),
                                style = MaterialTheme.typography.bodyLarge,
                                color = if (selected) colors.onSurface else colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.state_action_close)) }
        },
    )
}
