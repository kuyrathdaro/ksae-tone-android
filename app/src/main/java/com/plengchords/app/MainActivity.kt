package com.plengchords.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import com.plengchords.app.ui.theme.PlengChordsTheme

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
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    SongScreen(
                        state = viewModel.state,
                        isPlaying = viewModel.isPlaying,
                        position = { viewModel.positionSeconds },
                        onChooseSong = { picker.launch(arrayOf("audio/*")) },
                        onTogglePlay = viewModel::togglePlay,
                        onSeek = viewModel::seekTo,
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // Rotating the phone also stops the activity, and should not interrupt the song.
        if (!isChangingConfigurations) viewModel.pause()
    }
}
