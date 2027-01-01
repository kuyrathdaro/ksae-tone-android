package com.ksaetone.app

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.ksaetone.app.chords.ChordKind
import com.ksaetone.app.chords.GuitarChord
import com.ksaetone.app.chords.shapes
import com.ksaetone.app.tuner.SettingsButton
import com.ksaetone.app.ui.theme.TunerTheme

private enum class Tool(
    @param:StringRes val label: Int,
    @param:StringRes val description: Int,
    @param:DrawableRes val icon: Int,
) {
    ChordLibrary(R.string.chords_library, R.string.chords_library_help, R.drawable.ic_chords),
    CheckMe(R.string.chords_check, R.string.chords_check_help, R.drawable.ic_microphone),
}

/**
 * A menu of tools, and the one that the user opened.
 *
 * [onSound] is called before a tool plays or listens, and [canAskAgain] tells, after the user
 * refused the microphone, whether Android would show its question once more.
 */
@Composable
fun ToolsScreen(
    settings: GuitarSettings,
    canAskAgain: () -> Boolean,
    onSound: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var tool by rememberSaveable { mutableStateOf<Tool?>(null) }
    // Both tools show the same chord, so that one can look it up and then check it.
    var root by rememberSaveable { mutableIntStateOf(0) }
    var kind by rememberSaveable { mutableStateOf(ChordKind.Major) }
    val chord = GuitarChord(root, kind)
    val changeChord = { new: GuitarChord ->
        root = new.root
        kind = new.kind
    }
    val close = { tool = null }

    BackHandler(enabled = tool != null, onBack = close)
    when (tool) {
        null -> ToolMenu({ tool = it }, onSettingsClick, modifier)

        Tool.ChordLibrary ->
            ChordLibraryScreen(settings, chord, changeChord, onSound, onBack = close, modifier)

        Tool.CheckMe -> ChordCheckScreen(
            settings, chord, changeChord, canAskAgain, onSound, onBack = close, modifier,
        )
    }
}

@Composable
private fun ToolMenu(
    onOpen: (Tool) -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(
            Modifier.padding(start = 16.dp, top = 8.dp, end = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                stringResource(R.string.tab_tools),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
            )
            SettingsButton(onSettingsClick)
        }
        for (tool in Tool.entries) {
            ToolRow(tool) { onOpen(tool) }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        }
    }
}

@Composable
private fun ToolRow(tool: Tool, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 88.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(56.dp).background(colors.surfaceVariant, MaterialTheme.shapes.large),
            contentAlignment = Alignment.Center,
        ) {
            Icon(painterResource(tool.icon), contentDescription = null, Modifier.size(28.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(stringResource(tool.label), style = MaterialTheme.typography.titleLarge)
            Text(
                stringResource(tool.description),
                color = colors.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            Modifier.size(20.dp),
            tint = colors.onSurfaceVariant,
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ToolMenuPreview() {
    TunerTheme { Surface { ToolMenu(onOpen = {}, onSettingsClick = {}) } }
}
