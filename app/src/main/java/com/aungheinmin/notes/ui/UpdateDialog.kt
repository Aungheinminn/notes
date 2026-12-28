package com.aungheinmin.notes.ui

import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aungheinmin.notes.R
import com.aungheinmin.notes.data.UpdateState
import com.aungheinmin.notes.data.Updater

/**
 * Asks before updating while [asking], and carries the update through Android's own screens. Kept in composition the
 * whole time, since the answers from those screens can come back after the app was restarted.
 */
@Composable
fun UpdateDialog(updater: Updater, asking: Boolean, onClose: () -> Unit) {
    val context = LocalContext.current
    val update by updater.available.collectAsStateWithLifecycle()
    val state by updater.state.collectAsStateWithLifecycle()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (updater.canInstall) updater.install()
    }

    LaunchedEffect(state) {
        when (val now = state) {
            is UpdateState.Confirm -> {
                context.startActivity(now.intent)
                updater.stateShown()
                onClose()
            }
            UpdateState.Failed -> {
                Toast.makeText(context, R.string.update_failed, Toast.LENGTH_LONG).show()
                updater.stateShown()
                onClose()
            }
            else -> Unit
        }
    }

    val version = update?.version
    if (!asking || version == null) return
    val busy = state != UpdateState.Idle
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.update_title, version)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.update_message))
                when (val now = state) {
                    is UpdateState.Downloading -> {
                        LinearProgressIndicator(progress = { now.percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Text(stringResource(R.string.update_downloading, now.percent), style = MaterialTheme.typography.bodySmall)
                    }
                    UpdateState.Installing -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(stringResource(R.string.update_installing), style = MaterialTheme.typography.bodySmall)
                    }
                    else -> if (!updater.canInstall) Text(stringResource(R.string.update_permission))
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (updater.canInstall) {
                        updater.install()
                    } else {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${context.packageName}".toUri()))
                    }
                },
                enabled = !busy,
            ) { Text(stringResource(R.string.update_now)) }
        },
        dismissButton = { TextButton(onClick = onClose, enabled = !busy) { Text(stringResource(R.string.update_later)) } },
    )
}
