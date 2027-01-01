package com.ksaetone.app

import android.Manifest
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import com.ksaetone.app.tuner.SettingsPage
import com.ksaetone.app.tuner.TuningPage
import com.ksaetone.app.ui.theme.KsaeToneTheme
import com.ksaetone.app.ui.theme.TunerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SongViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            KsaeToneTheme {
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let(viewModel::open) }
                val settings = rememberGuitarSettings()
                val savedTabs = rememberSaveableStateHolder()
                var tab by rememberSaveable { mutableStateOf(Tab.Song) }
                var isInSettings by rememberSaveable { mutableStateOf(false) }
                var isChoosingTuning by rememberSaveable { mutableStateOf(false) }
                BackHandler(enabled = tab != Tab.Song) { tab = Tab.Song }
                val isDark = tab != Tab.Song
                SystemBarIcons(isLight = isDark || isSystemInDarkTheme())
                TunerTheme(isDark) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = {
                            TabBar(tab) {
                                // The tuner would hear the song instead of the guitar.
                                if (it == Tab.Tuner) viewModel.pause()
                                tab = it
                                isInSettings = false
                                isChoosingTuning = false
                            }
                        },
                    ) { innerPadding ->
                        val modifier = Modifier.padding(innerPadding)
                        if (isChoosingTuning) {
                            BackHandler { isChoosingTuning = false }
                            TuningPage(
                                type = settings.type,
                                onTypeChange = { settings.type = it },
                                onDone = { isChoosingTuning = false },
                                modifier = modifier,
                            )
                        } else if (isInSettings) {
                            BackHandler { isInSettings = false }
                            SettingsPage(
                                a4 = settings.a4,
                                hasChime = settings.hasChime,
                                onTuningClick = { isChoosingTuning = true },
                                onA4Change = { settings.a4 = it },
                                onChimeChange = { settings.hasChime = it },
                                onBack = { isInSettings = false },
                                modifier = modifier,
                            )
                        } else {
                            // Each tab is as the user left it when they come back.
                            savedTabs.SaveableStateProvider(tab) {
                                TabContent(
                                    tab,
                                    settings,
                                    onChooseSong = { picker.launch(arrayOf("audio/*")) },
                                    onTuningClick = { isChoosingTuning = true },
                                    onSettingsClick = { isInSettings = true },
                                    modifier,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun TabContent(
        tab: Tab,
        settings: GuitarSettings,
        onChooseSong: () -> Unit,
        onTuningClick: () -> Unit,
        onSettingsClick: () -> Unit,
        modifier: Modifier = Modifier,
    ) {
        val canAskAgain = {
            shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)
        }
        when (tab) {
            Tab.Song -> SongScreen(
                state = viewModel.state,
                isPlaying = viewModel.isPlaying,
                position = { viewModel.positionSeconds },
                onChooseSong = onChooseSong,
                onTogglePlay = viewModel::togglePlay,
                onSeek = viewModel::seekTo,
                onSettingsClick = onSettingsClick,
                modifier = modifier,
            )

            Tab.Chords -> ChordsScreen(
                settings = settings,
                canAskAgain = canAskAgain,
                // The song would drown out the chord, or be heard instead of the guitar.
                onSound = viewModel::pause,
                onSettingsClick = onSettingsClick,
                modifier = modifier,
            )

            Tab.Tuner -> TunerScreen(
                settings = settings,
                canAskAgain = canAskAgain,
                onTuningClick = onTuningClick,
                onSettingsClick = onSettingsClick,
                modifier = modifier,
            )
        }
    }

    @Composable
    private fun SystemBarIcons(isLight: Boolean) = SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isLight
            isAppearanceLightNavigationBars = !isLight
        }
    }

    override fun onStop() {
        super.onStop()
        // Rotating the phone also stops the activity, and should not interrupt the song.
        if (!isChangingConfigurations) viewModel.pause()
    }
}

private enum class Tab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    Song(R.string.tab_song, R.drawable.ic_song),
    Chords(R.string.tab_chords, R.drawable.ic_chords),
    Tuner(R.string.tab_tuner, R.drawable.ic_tuner),
}

@Composable
private fun TabBar(selected: Tab, onSelect: (Tab) -> Unit) {
    NavigationBar {
        for (tab in Tab.entries) {
            NavigationBarItem(
                selected = tab == selected,
                onClick = { onSelect(tab) },
                icon = { Icon(painterResource(tab.icon), contentDescription = null) },
                label = { Text(stringResource(tab.label)) },
            )
        }
    }
}
