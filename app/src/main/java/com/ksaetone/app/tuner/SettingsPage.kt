package com.ksaetone.app.tuner

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ksaetone.app.AppLanguage
import com.ksaetone.app.R
import com.ksaetone.app.ui.theme.KsaeToneTheme

/** Covers the tunings in common use, such as 432 and 442 Hz. */
private val A4_RANGE = 430..450

/** The gear that opens the settings. Every tab has one at the top. */
@Composable
fun SettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick, modifier) {
        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.settings))
    }
}

@Composable
fun SettingsPage(
    tuning: Tuning,
    a4: Int,
    hasChime: Boolean,
    language: AppLanguage,
    onTuningClick: () -> Unit,
    onA4Change: (Int) -> Unit,
    onChimeChange: (Boolean) -> Unit,
    onLanguageChange: (AppLanguage) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var isCalibrating by rememberSaveable { mutableStateOf(false) }
    var isChoosingLanguage by rememberSaveable { mutableStateOf(false) }
    TunerPage(stringResource(R.string.settings), onBack, modifier) {
        Text(
            stringResource(R.string.settings_general),
            Modifier
                .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 8.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider()
        ValueRow(
            stringResource(R.string.settings_language),
            stringResource(language.label),
            onClick = { isChoosingLanguage = true },
        )
        HorizontalDivider()
        ValueRow(
            stringResource(R.string.tuner_tuning),
            stringResource(R.string.tuner_tuning_value, stringResource(tuning.label)),
            onTuningClick,
        )
        HorizontalDivider()
        ValueRow(
            stringResource(R.string.tuner_calibrate),
            stringResource(R.string.tuner_calibrate_value, a4),
            onClick = { isCalibrating = true },
        )
        HorizontalDivider()
        SettingsRow(
            stringResource(R.string.tuner_chime),
            Modifier.toggleable(hasChime, role = Role.Switch, onValueChange = onChimeChange),
        ) {
            Switch(checked = hasChime, onCheckedChange = null)
        }
        HorizontalDivider()
    }
    if (isCalibrating) CalibrateDialog(a4, onA4Change, onDone = { isCalibrating = false })
    if (isChoosingLanguage) {
        LanguageDialog(
            selected = language,
            onSelect = { choice ->
                isChoosingLanguage = false
                onLanguageChange(choice)
            },
            onDismiss = { isChoosingLanguage = false },
        )
    }
}

/** A row that shows its [value] and opens something to change it. */
@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    SettingsRow(label, Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Text(
            value,
            Modifier.weight(1f),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyMedium,
        )
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun SettingsRow(
    label: String,
    modifier: Modifier,
    end: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        end()
    }
}

@Composable
private fun CalibrateDialog(a4: Int, onA4Change: (Int) -> Unit, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        confirmButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.tuner_done)) }
        },
        title = { Text(stringResource(R.string.tuner_calibrate)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.tuner_calibrate_help))
                Row(
                    Modifier.fillMaxWidth().padding(top = 20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PitchStep("\u2212", R.string.tuner_reference_lower, a4 - 1, onA4Change)
                    Text(
                        stringResource(R.string.tuner_reference, a4),
                        Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    PitchStep("+", R.string.tuner_reference_raise, a4 + 1, onA4Change)
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}

@Composable
private fun PitchStep(
    sign: String,
    @StringRes label: Int,
    newA4: Int,
    onA4Change: (Int) -> Unit,
) {
    val description = stringResource(label)
    FilledTonalIconButton(onClick = { onA4Change(newA4) }, enabled = newA4 in A4_RANGE) {
        Text(
            sign,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}

@Composable
private fun LanguageDialog(
    selected: AppLanguage,
    onSelect: (AppLanguage) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.tuner_done)) }
        },
        title = { Text(stringResource(R.string.settings_language)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (choice in AppLanguage.entries) {
                    val isSelected = choice == selected
                    Surface(
                        selected = isSelected,
                        onClick = { onSelect(choice) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (isSelected) colors.primaryContainer else colors.surfaceVariant,
                        contentColor = colors.onSurface,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                    ) {
                        Box(
                            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            contentAlignment = Alignment.CenterStart,
                        ) {
                            Text(
                                stringResource(choice.label),
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                    }
                }
            }
        },
        containerColor = colors.surfaceContainer,
    )
}

@Preview(showBackground = true)
@Composable
private fun SettingsPagePreview() {
    KsaeToneTheme {
        Surface {
            SettingsPage(
                tuning = Tuning.Standard,
                a4 = STANDARD_A4,
                hasChime = true,
                language = AppLanguage.System,
                onTuningClick = {},
                onA4Change = {},
                onChimeChange = {},
                onLanguageChange = {},
                onBack = {},
            )
        }
    }
}
