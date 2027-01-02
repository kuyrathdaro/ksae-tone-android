package com.ksaetone.app

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ksaetone.app.chords.ApiQuota
import com.ksaetone.app.chords.RemoteAnalysisException
import com.ksaetone.app.chords.RemoteError
import com.ksaetone.app.chords.SongRequestClient
import com.ksaetone.app.chords.SongWish
import com.ksaetone.app.chords.hasInternetConnection
import com.ksaetone.app.chords.normalizeBaseUrl
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Displays daily server quotas, public song requests, and a form to submit new requests. */
@Composable
fun SongRequestsScreen(
    apiBaseUrl: String,
    clientId: String,
    appLanguage: AppLanguage,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { SongRequestClient() }
    val normalizedUrl = remember(apiBaseUrl) { normalizeBaseUrl(apiBaseUrl) }

    var refreshTick by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var errorRes by remember { mutableStateOf<Int?>(null) }
    var quota by remember { mutableStateOf<ApiQuota?>(null) }
    var wishes by remember { mutableStateOf<List<SongWish>>(emptyList()) }
    var showSubmitDialog by rememberSaveable { mutableStateOf(false) }
    var submitErrorRes by remember { mutableStateOf<Int?>(null) }
    var isSubmitting by remember { mutableStateOf(false) }

    LaunchedEffect(normalizedUrl, refreshTick) {
        if (normalizedUrl == null) {
            errorRes = R.string.error_server_not_configured
            isLoading = false
            return@LaunchedEffect
        }
        if (!hasInternetConnection(context)) {
            errorRes = R.string.error_offline
            isLoading = false
            return@LaunchedEffect
        }
        isLoading = true
        errorRes = null
        try {
            val loadedQuota = runCatching { client.fetchQuota(normalizedUrl, clientId) }.getOrNull()
            val loadedWishes = client.fetchPublicWishes(normalizedUrl)
            quota = loadedQuota
            wishes = loadedWishes
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            errorRes = R.string.error_server_unavailable
        } finally {
            isLoading = false
        }
    }

    Column(modifier.fillMaxSize()) {
        PageHeader(stringResource(R.string.requests_title), onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            quota?.let { QuotaCard(it) }

            if (isLoading) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        submitErrorRes = null
                        showSubmitDialog = true
                    },
                    enabled = normalizedUrl != null && !isSubmitting,
                ) {
                    Text(stringResource(R.string.requests_submit_button))
                }
                Spacer(Modifier.weight(1f))
                OutlinedButton(
                    onClick = { refreshTick++ },
                    enabled = !isLoading,
                ) {
                    Text(stringResource(R.string.requests_refresh))
                }
            }

            val currentError = errorRes
            if (currentError != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        stringResource(currentError),
                        Modifier.padding(12.dp),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            if (wishes.isEmpty() && !isLoading && currentError == null) {
                Text(
                    stringResource(R.string.requests_empty),
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(wishes, key = { it.id }) { wish ->
                        WishRow(wish)
                    }
                    item { Spacer(Modifier.height(8.dp)) }
                }
            }
        }
    }

    if (showSubmitDialog && normalizedUrl != null) {
        SubmitWishDialog(
            isSubmitting = isSubmitting,
            errorRes = submitErrorRes,
            onSubmit = { title, artist, sourceUrl, notes ->
                if (title.isBlank()) return@SubmitWishDialog
                isSubmitting = true
                submitErrorRes = null
                scope.launch {
                    try {
                        val lang = if (appLanguage == AppLanguage.English) "en" else "km"
                        val (created, updatedWishQuota) = client.submitWish(
                            baseUrl = normalizedUrl,
                            clientId = clientId,
                            songTitle = title,
                            artist = artist,
                            sourceUrl = sourceUrl,
                            notes = notes,
                            language = lang,
                            requesterName = "",
                        )
                        wishes = listOf(created) + wishes.filterNot { it.id == created.id }
                        if (updatedWishQuota != null) {
                            quota = quota?.copy(wish = updatedWishQuota)
                        }
                        showSubmitDialog = false
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: RemoteAnalysisException) {
                        submitErrorRes = if (e.error == RemoteError.QuotaExceeded) {
                            R.string.requests_error_limit
                        } else {
                            R.string.error_server_unavailable
                        }
                    } catch (_: Exception) {
                        submitErrorRes = R.string.error_server_unavailable
                    } finally {
                        isSubmitting = false
                    }
                }
            },
            onDismiss = { if (!isSubmitting) showSubmitDialog = false },
        )
    }
}

@Composable
private fun QuotaCard(quota: ApiQuota) {
    val colors = MaterialTheme.colorScheme
    val text = if (quota.unlimited) {
        stringResource(R.string.requests_quota_unlimited)
    } else {
        stringResource(
            R.string.requests_quota_summary,
            quota.analyze.remaining,
            quota.analyze.limit,
            quota.wish.remaining,
            quota.wish.limit,
        )
    }
    Surface(
        color = colors.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text,
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurface,
        )
    }
}

@Composable
private fun WishRow(wish: SongWish) {
    val colors = MaterialTheme.colorScheme
    val statusRes = when (wish.status.lowercase()) {
        "approved" -> R.string.requests_status_approved
        "done", "completed" -> R.string.requests_status_done
        "rejected" -> R.string.requests_status_rejected
        else -> R.string.requests_status_pending
    }
    val statusHighlighted = wish.status.lowercase() in setOf("approved", "done", "completed")
    Surface(
        color = colors.surfaceVariant,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    wish.songTitle,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Surface(
                    shape = CircleShape,
                    color = if (statusHighlighted) colors.primaryContainer else colors.surface,
                    border = if (wish.status.lowercase() == "rejected") {
                        BorderStroke(1.dp, colors.outlineVariant)
                    } else {
                        null
                    },
                ) {
                    Text(
                        stringResource(statusRes),
                        Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                    )
                }
            }
            if (wish.artist.isNotBlank()) {
                Text(
                    wish.artist,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (wish.moderatorNote.isNotBlank()) {
                Text(
                    wish.moderatorNote,
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun SubmitWishDialog(
    isSubmitting: Boolean,
    errorRes: Int?,
    onSubmit: (title: String, artist: String, sourceUrl: String, notes: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by rememberSaveable { mutableStateOf("") }
    var artist by rememberSaveable { mutableStateOf("") }
    var sourceUrl by rememberSaveable { mutableStateOf("") }
    var notes by rememberSaveable { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(
                enabled = !isSubmitting && title.isNotBlank(),
                onClick = { onSubmit(title, artist, sourceUrl, notes) },
            ) {
                Text(stringResource(R.string.requests_send))
            }
        },
        dismissButton = {
            TextButton(enabled = !isSubmitting, onClick = onDismiss) {
                Text(stringResource(R.string.tuner_done))
            }
        },
        title = { Text(stringResource(R.string.requests_submit_button)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.requests_field_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text(stringResource(R.string.requests_field_artist)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = sourceUrl,
                    onValueChange = { sourceUrl = it },
                    label = { Text(stringResource(R.string.requests_field_link)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text(stringResource(R.string.requests_field_notes)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (errorRes != null) {
                    Text(
                        stringResource(errorRes),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
    )
}
