package com.ksaetone.app

import android.Manifest
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import com.ksaetone.app.audio.initGuitarSamples
import com.ksaetone.app.chords.AnalysisMode
import com.ksaetone.app.chords.OtaModelManager
import com.ksaetone.app.chords.effectiveApiBaseUrl
import com.ksaetone.app.chords.hasBundledChordModel
import com.ksaetone.app.tuner.SettingsPage
import com.ksaetone.app.tuner.TuningPage
import com.ksaetone.app.ui.theme.KsaeToneTheme

class MainActivity : ComponentActivity() {
    private val viewModel: SongViewModel by viewModels()

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(wrapLanguageContext(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        initGuitarSamples(applicationContext)
        // White icons in the system bars, as the app is always dark.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        setContent {
            KsaeToneTheme {
                val settings = rememberGuitarSettings()
                val apiBaseUrl = effectiveApiBaseUrl(settings.customApiUrl)
                val otaManager = androidx.compose.runtime.remember {
                    OtaModelManager(applicationContext)
                }
                val hasBundledModel = androidx.compose.runtime.remember {
                    hasBundledChordModel(applicationContext)
                }
                var otaModelVersion by rememberSaveable {
                    mutableStateOf(otaManager.installedVersion())
                }
                val picker = rememberLauncherForActivityResult(
                    ActivityResultContracts.OpenDocument()
                ) { uri ->
                    uri?.let {
                        viewModel.open(it, settings.analysisMode, apiBaseUrl, settings.clientId)
                    }
                }
                val onAnalysisModeChange = { mode: AnalysisMode ->
                    settings.analysisMode = mode
                    viewModel.reanalyzeIfLoaded(mode, apiBaseUrl, settings.clientId)
                }
                val savedTabs = rememberSaveableStateHolder()
                var tab by rememberSaveable { mutableStateOf(Tab.Song) }
                var isInSettings by rememberSaveable { mutableStateOf(false) }
                var isChoosingTuning by rememberSaveable { mutableStateOf(false) }
                BackHandler(enabled = tab != Tab.Song) { tab = Tab.Song }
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
                            tuning = settings.tuning,
                            onTuningChange = { settings.tuning = it },
                            onDone = { isChoosingTuning = false },
                            modifier = modifier,
                        )
                    } else if (isInSettings) {
                        BackHandler { isInSettings = false }
                        SettingsPage(
                            tuning = settings.tuning,
                            a4 = settings.a4,
                            hasChime = settings.hasChime,
                            language = currentAppLanguage(this@MainActivity),
                            analysisMode = settings.analysisMode,
                            allowCustomApiUrl = BuildConfig.ALLOW_CUSTOM_API_URL,
                            customApiUrl = settings.customApiUrl,
                            defaultApiUrl = BuildConfig.API_BASE_URL,
                            apiBaseUrl = apiBaseUrl,
                            hasBundledModel = hasBundledModel,
                            otaModelVersion = otaModelVersion,
                            onTuningClick = { isChoosingTuning = true },
                            onA4Change = { settings.a4 = it },
                            onChimeChange = { settings.hasChime = it },
                            onLanguageChange = { applyAppLanguage(this@MainActivity, it) },
                            onAnalysisModeChange = onAnalysisModeChange,
                            onCustomApiUrlChange = { settings.customApiUrl = it.trim() },
                            onModelInstalled = { version ->
                                otaModelVersion = version
                                viewModel.reloadDetector()
                            },
                            onBack = { isInSettings = false },
                            modifier = modifier,
                        )
                    } else {
                        // Each tab is as the user left it when they come back.
                        savedTabs.SaveableStateProvider(tab) {
                            TabContent(
                                tab,
                                settings,
                                apiBaseUrl = apiBaseUrl,
                                appLanguage = currentAppLanguage(this@MainActivity),
                                onAnalysisModeChange = onAnalysisModeChange,
                                onChooseSong = { picker.launch(arrayOf("audio/*", "video/*")) },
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

    @Composable
    private fun TabContent(
        tab: Tab,
        settings: GuitarSettings,
        apiBaseUrl: String,
        appLanguage: AppLanguage,
        onAnalysisModeChange: (AnalysisMode) -> Unit,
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
                speed = viewModel.speed,
                capo = viewModel.capo,
                loop = viewModel.loop,
                recentSongs = viewModel.recentSongs,
                currentUri = viewModel.currentUri,
                spelling = settings.spelling,
                analysisMode = settings.analysisMode,
                position = { viewModel.positionSeconds },
                onChooseSong = onChooseSong,
                onTogglePlay = viewModel::togglePlay,
                onSeek = viewModel::seekTo,
                onSpeedChange = viewModel::setSpeed,
                onCapoChange = viewModel::setCapo,
                onToggleLoop = viewModel::toggleLoop,
                onClearLoop = viewModel::clearLoop,
                onOpenRecent = {
                    viewModel.openRecent(it, settings.analysisMode, apiBaseUrl, settings.clientId)
                },
                onRemoveRecent = viewModel::removeRecent,
                onAnalysisModeChange = onAnalysisModeChange,
                onSettingsClick = onSettingsClick,
                modifier = modifier,
            )

            Tab.Tools -> ToolsScreen(
                settings = settings,
                canAskAgain = canAskAgain,
                // The song would drown out the chord, or be heard instead of the guitar.
                onSound = viewModel::pause,
                onSettingsClick = onSettingsClick,
                modifier = modifier,
                apiBaseUrl = apiBaseUrl,
                appLanguage = appLanguage,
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

    override fun onStop() {
        super.onStop()
        // Rotating the phone also stops the activity, and should not interrupt the song.
        if (!isChangingConfigurations) viewModel.pause()
    }
}

private enum class Tab(@param:StringRes val label: Int, @param:DrawableRes val icon: Int) {
    Song(R.string.tab_song, R.drawable.ic_song),
    Tuner(R.string.tab_tuner, R.drawable.ic_tuner),
    Tools(R.string.tab_tools, R.drawable.ic_tools),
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
