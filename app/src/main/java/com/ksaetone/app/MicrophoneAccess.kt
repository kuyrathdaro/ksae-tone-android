package com.ksaetone.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.io.IOException

enum class MicrophoneAccess { Unknown, Granted, Needed, Blocked, Failed }

/** Whether the app can listen, and what the user can do about it if not. */
class MicrophoneState {
    var access by mutableStateOf(MicrophoneAccess.Unknown)
        internal set

    /** Counts the times that the user asked to try again. */
    internal var attempt by mutableIntStateOf(0)
}

/**
 * Runs [listen] whenever the app is in front and may use the microphone. [listen] should throw
 * [IOException] when the microphone does not work.
 */
@Composable
fun rememberMicrophone(listen: suspend () -> Unit): MicrophoneState {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val state = remember { MicrophoneState() }
    val newestListen by rememberUpdatedState(listen)
    LaunchedEffect(lifecycle, state.attempt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            // Checked on every return, because the user may come back from the settings.
            if (isMicrophoneAllowed(context)) {
                state.access = MicrophoneAccess.Granted
                try {
                    newestListen()
                } catch (e: IOException) {
                    Log.w("Microphone", "Could not listen", e)
                    state.access = MicrophoneAccess.Failed
                }
            } else if (state.access != MicrophoneAccess.Blocked) {
                state.access = MicrophoneAccess.Needed
            }
        }
    }
    return state
}

private fun isMicrophoneAllowed(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
        PackageManager.PERMISSION_GRANTED

/**
 * Says why the app cannot listen, with a button that helps. [reason] tells what the microphone is
 * for. [canAskAgain] tells, after a refusal, whether Android would show its question once more.
 */
@Composable
fun MicrophoneNotice(
    state: MicrophoneState,
    @StringRes reason: Int,
    canAskAgain: () -> Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        state.access = when {
            granted -> MicrophoneAccess.Granted
            // Android no longer shows its question once the user has refused for good.
            canAskAgain() -> MicrophoneAccess.Needed
            else -> MicrophoneAccess.Blocked
        }
    }
    when (state.access) {
        MicrophoneAccess.Unknown, MicrophoneAccess.Granted -> Unit

        MicrophoneAccess.Needed -> Notice(
            text = reason,
            button = R.string.microphone_allow,
            onClick = { permission.launch(Manifest.permission.RECORD_AUDIO) },
            modifier = modifier,
        )

        MicrophoneAccess.Blocked -> Notice(
            text = R.string.microphone_blocked,
            button = R.string.microphone_open_settings,
            onClick = {
                val app = Uri.fromParts("package", context.packageName, null)
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, app))
            },
            modifier = modifier,
        )

        MicrophoneAccess.Failed -> Notice(
            text = R.string.microphone_failed,
            button = R.string.microphone_try_again,
            onClick = { state.attempt++ },
            modifier = modifier,
        )
    }
}

@Composable
private fun Notice(
    @StringRes text: Int,
    @StringRes button: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            stringResource(text),
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onClick) { Text(stringResource(button)) }
    }
}
