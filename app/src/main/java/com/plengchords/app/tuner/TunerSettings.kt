package com.plengchords.app.tuner

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.plengchords.app.R

/** Covers the tunings in common use, such as 432 and 442 Hz. */
private val A4_RANGE = 430..450

/** A button that opens the settings of the tuner. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsButton(a4: Int, onA4Change: (Int) -> Unit, modifier: Modifier = Modifier) {
    var isOpen by rememberSaveable { mutableStateOf(false) }
    IconButton(onClick = { isOpen = true }, modifier) {
        Icon(painterResource(R.drawable.ic_settings), stringResource(R.string.tuner_settings))
    }
    if (isOpen) {
        ModalBottomSheet(
            onDismissRequest = { isOpen = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            ) {
                Text(
                    stringResource(R.string.tuner_settings),
                    Modifier.padding(bottom = 16.dp).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                ReferencePitch(a4, onA4Change)
            }
        }
    }
}

@Composable
private fun ReferencePitch(a4: Int, onA4Change: (Int) -> Unit) {
    Text(
        stringResource(R.string.tuner_reference_title),
        style = MaterialTheme.typography.titleMedium,
    )
    Text(
        stringResource(R.string.tuner_reference_help),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Row(
        Modifier.fillMaxWidth().padding(top = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.tuner_reference, a4),
            Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.titleLarge,
        )
        PitchStep("\u2212", R.string.tuner_reference_lower, a4 - 1, onA4Change)
        PitchStep("+", R.string.tuner_reference_raise, a4 + 1, onA4Change)
    }
}

@Composable
private fun PitchStep(
    sign: String,
    @StringRes label: Int,
    newA4: Int,
    onA4Change: (Int) -> Unit,
) {
    val description = stringResource(label)
    FilledTonalIconButton(
        onClick = { onA4Change(newA4) },
        Modifier.padding(start = 8.dp),
        enabled = newA4 in A4_RANGE,
    ) {
        Text(
            sign,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.clearAndSetSemantics { contentDescription = description },
        )
    }
}
