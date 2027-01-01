package com.example.questlist

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
fun SettingsDialog(onClose: () -> Unit) {
    val context = LocalContext.current
    var sound by remember { mutableStateOf(Prefs.sound(context)) }
    var popup by remember { mutableStateOf(Prefs.popup(context)) }
    var confirm by remember { mutableStateOf<String?>(null) }

    fun choose(value: String?) {
        sound = value
        Prefs.setSound(context, value)
        Celebrate.playSound(context) // preview
    }

    val phoneSound = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            @Suppress("DEPRECATION")
            val uri = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            choose(uri?.toString() ?: "")
        }
    }
    val ownFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            choose(uri.toString())
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Settings") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Completion sound", fontWeight = FontWeight.Bold)
                Text(
                    when (sound) {
                        null -> "Phone default"
                        "" -> "Silent"
                        else -> "Custom"
                    }
                )
                TextButton(onClick = {
                    phoneSound.launch(
                        Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
                            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
                            .putExtra(
                                RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                                Settings.System.DEFAULT_NOTIFICATION_URI
                            )
                    )
                }) { Text("Choose a phone sound") }
                TextButton(onClick = { ownFile.launch(arrayOf("audio/*")) }) { Text("Use my own audio file") }
                TextButton(onClick = { choose(null) }) { Text("Use default") }
                TextButton(onClick = { choose("") }) { Text("Silent") }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Pop-up for widget ticks", Modifier.weight(1f))
                    Switch(checked = popup, onCheckedChange = {
                        popup = it
                        Prefs.setPopup(context, it)
                    })
                }

                Spacer(Modifier.height(16.dp))
                Text("Reset", fontWeight = FontWeight.Bold)
                TextButton(onClick = { confirm = "progress" }) { Text("Reset XP and ticks") }
                TextButton(onClick = { confirm = "all" }) { Text("Erase all goals and XP") }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } }
    )

    confirm?.let { what ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(if (what == "all") "Erase everything?" else "Reset progress?") },
            text = {
                Text(
                    if (what == "all") "All goals and XP will be deleted. This can't be undone."
                    else "XP goes to 0 and every goal is unticked. Your goals are kept. This can't be undone."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (what == "all") Repo.eraseAll(context) else Repo.resetProgress(context)
                    confirm = null
                }) { Text("Yes") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}
