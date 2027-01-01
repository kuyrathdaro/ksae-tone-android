package com.plengchords.app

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.core.view.WindowCompat
import com.plengchords.app.ui.theme.PlengChordsTheme
import com.plengchords.app.ui.theme.TunerTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SongViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PlengChordsTheme {
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri -> uri?.let(viewModel::open) }
                var tab by rememberSaveable { mutableStateOf(Tab.Song) }
                BackHandler(enabled = tab != Tab.Song) { tab = Tab.Song }
                val isTuner = tab == Tab.Tuner
                SystemBarIcons(isLight = isTuner || isSystemInDarkTheme())
                TunerTheme(isTuner) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        bottomBar = {
                            TabBar(tab) {
                                // The tuner would hear the song instead of the guitar.
                                if (it == Tab.Tuner) viewModel.pause()
                                tab = it
                            }
                        },
                    ) { innerPadding ->
                        val modifier = Modifier.padding(innerPadding)
                        when (tab) {
                            Tab.Song -> SongScreen(
                                state = viewModel.state,
                                isPlaying = viewModel.isPlaying,
                                position = { viewModel.positionSeconds },
                                onChooseSong = { picker.launch(arrayOf("audio/*")) },
                                onTogglePlay = viewModel::togglePlay,
                                onSeek = viewModel::seekTo,
                                modifier = modifier,
                            )

                            Tab.Tuner -> TunerScreen(
                                canAskAgain = {
                                    shouldShowRequestPermissionRationale(
                                        Manifest.permission.RECORD_AUDIO
                                    )
                                },
                                modifier = modifier,
                            )
                        }
                    }
                }
            }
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
