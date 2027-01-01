package com.ksaetone.app.tuner

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ksaetone.app.R
import com.ksaetone.app.ui.theme.KsaeToneTheme

/** Shows the instrument with its tuning, and opens the page to choose them. */
@Composable
fun TuningButton(tuning: Tuning, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(MaterialTheme.shapes.small)
            .clickable(
                onClickLabel = stringResource(R.string.tuner_select_tuning),
                role = Role.Button,
                onClick = onClick,
            )
            .padding(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.tuner_guitar),
                Modifier.weight(1f, fill = false),
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium,
            )
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                Modifier.size(20.dp),
            )
        }
        Text(
            stringResource(tuning.label),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Chooses the headstock and the tuning. Choosing a tuning, or [onDone], leaves the page. */
@Composable
fun TuningPage(
    type: GuitarType,
    onTypeChange: (GuitarType) -> Unit,
    tuning: Tuning,
    onTuningChange: (Tuning) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TunerPage(stringResource(R.string.tuner_select_tuning), onBack = onDone, modifier) {
        Row(
            Modifier.selectableGroup().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (choice in GuitarType.entries) {
                HeadstockChoice(choice, choice == type, onClick = { onTypeChange(choice) })
            }
        }
        Column(Modifier.selectableGroup()) {
            for (choice in Tuning.entries) {
                TuningChoice(choice, choice == tuning) {
                    onTuningChange(choice)
                    onDone()
                }
            }
        }
    }
}

@Composable
private fun HeadstockChoice(type: GuitarType, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(
            Modifier.size(80.dp),
            shape = CircleShape,
            color = colors.surfaceVariant,
            border = if (isSelected) BorderStroke(3.dp, colors.primary) else null,
        ) {
            Box(contentAlignment = Alignment.BottomCenter) {
                HeadstockThumbnail(type, Modifier.width(66.dp).height(68.dp))
            }
        }
        Text(
            stringResource(type.label),
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.labelLarge,
        )
        Text(
            stringResource(type.pegs),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun TuningChoice(tuning: Tuning, isSelected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        Modifier
            .fillMaxWidth()
            .selectable(isSelected, role = Role.RadioButton, onClick = onClick)
            .padding(start = 16.dp, top = 12.dp, end = 16.dp),
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // On narrow screens the notes go below the name.
            FlowRow(
                Modifier.weight(1f),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(tuning.label),
                    Modifier.padding(end = 12.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    for (string in GuitarString.entries) {
                        Note("${tuning.letter(string)}${tuning.octave(string)}")
                    }
                }
            }
            Canvas(Modifier.size(24.dp)) {
                if (isSelected) {
                    drawCircle(colors.primary)
                    drawCheck(center, size.width / 2, colors.onPrimary)
                }
            }
        }
        Box(
            Modifier
                .padding(top = 12.dp)
                .fillMaxWidth()
                .height(2.dp)
                .background(if (isSelected) colors.primary else colors.outlineVariant)
        )
    }
}

@Composable
private fun Note(name: String) {
    Text(
        name,
        Modifier
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.shapes.extraSmall,
            )
            .padding(horizontal = 5.dp, vertical = 3.dp),
        style = MaterialTheme.typography.labelMedium,
    )
}

/** A page over the tuner, with its [title] and a way back at the top. */
@Composable
internal fun TunerPage(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(
            Modifier.padding(start = 4.dp, top = 8.dp, end = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) {
                Icon(painterResource(R.drawable.ic_back), stringResource(R.string.back))
            }
            Text(
                title,
                Modifier.padding(start = 4.dp).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
        }
        content()
    }
}

@Preview(showBackground = true)
@Composable
private fun TuningPagePreview() {
    KsaeToneTheme {
        Surface {
            TuningPage(
                GuitarType.Acoustic,
                onTypeChange = {},
                tuning = Tuning.Standard,
                onTuningChange = {},
                onDone = {},
            )
        }
    }
}
