@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.bookshelf.videoplayer.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bookshelf.videoplayer.MainActivity
import com.bookshelf.videoplayer.data.AppSettings
import com.bookshelf.videoplayer.data.LeaveMode
import com.bookshelf.videoplayer.data.PrivateVault
import com.bookshelf.videoplayer.data.ResumeStore

@Composable
fun SettingsScreen(activity: MainActivity, vm: MainViewModel) {
    val notifPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    var confirmClear by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton(onClick = { vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") } },
                title = { Text("Settings", fontWeight = FontWeight.SemiBold) },
            )
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState())) {
            Section("Playback")
            SwitchRow("Resume where you left off", "Videos start from where you stopped", AppSettings.resumePlayback) { AppSettings.resumePlayback = it }
            SwitchRow("Play the next video", "When a video ends, play the next one in the folder", AppSettings.autoPlayNext) { AppSettings.autoPlayNext = it }
            SwitchRow("Hardware decoding", "Uses the phone's video chip: smoother and saves battery. Turn off if a video shows a green or broken picture.", AppSettings.hardwareDecoding) { AppSettings.hardwareDecoding = it }
            SwitchRow("Volume boost", "Swipe up past full volume to go up to 200%", AppSettings.volumeBoost) { AppSettings.volumeBoost = it }
            SwitchRow("Remember brightness", "Use the last player brightness next time instead of the phone's", AppSettings.rememberBrightness) { AppSettings.rememberBrightness = it }

            Text("Double tap to jump", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            var jump by remember { mutableStateOf(AppSettings.doubleTapSeconds) }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15, 30).forEach { s ->
                    FilterChip(selected = jump == s, onClick = { jump = s; AppSettings.doubleTapSeconds = s }, label = { Text("$s s") })
                }
            }

            Text("When you leave the player", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            var leave by remember { mutableStateOf(AppSettings.leaveMode) }
            listOf(
                LeaveMode.PIP to "Keep watching in a small window",
                LeaveMode.BACKGROUND to "Keep playing the sound only",
                LeaveMode.PAUSE to "Pause",
            ).forEach { (mode, label) ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        leave = mode
                        AppSettings.leaveMode = mode
                        if (mode == LeaveMode.BACKGROUND && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = leave == mode, onClick = null, modifier = Modifier.padding(8.dp))
                    Text(label)
                }
            }

            Text("Subtitle size", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 16.dp, top = 12.dp))
            var scale by remember { mutableFloatStateOf(AppSettings.subtitleScale.toFloat()) }
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = scale,
                    onValueChange = { scale = it },
                    onValueChangeFinished = { AppSettings.subtitleScale = scale.toInt() },
                    valueRange = 50f..250f,
                    steps = 7,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text("${scale.toInt()}%")
            }
            Text(
                "Applies from the next video you open.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            HorizontalDivider(Modifier.padding(top = 16.dp))
            Section("Library")
            SwitchRow("Show hidden files and folders", "Include videos whose name or folder starts with a dot", AppSettings.showHidden) {
                AppSettings.showHidden = it
                vm.load()
            }
            Row(Modifier.fillMaxWidth().clickable { confirmClear = true }.padding(16.dp)) {
                Column {
                    Text("Clear watch history", style = MaterialTheme.typography.bodyLarge)
                    Text("Forget resume positions and Continue watching", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (PrivateVault.hasPin && activity.canUseFingerprint) {
                HorizontalDivider()
                Section("Private folder")
                SwitchRow("Unlock with fingerprint", "Your PIN always works too", PrivateVault.fingerprintEnabled) { PrivateVault.fingerprintEnabled = it }
            }

            HorizontalDivider()
            Section("About")
            Text(
                "Cine Player ${versionName(activity)}\nPlayback by libVLC 3.7.8 (VideoLAN, LGPL 2.1). Everything stays on your phone.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear watch history?") },
            text = { Text("All resume positions are forgotten. Your videos are not touched.") },
            confirmButton = { TextButton(onClick = { ResumeStore.clearHistory(); confirmClear = false; vm.message = "Watch history cleared" }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancel") } },
        )
    }
}

private fun versionName(activity: MainActivity): String =
    runCatching { activity.packageManager.getPackageInfo(activity.packageName, 0).versionName }.getOrNull() ?: ""

@Composable
private fun Section(title: String) {
    Text(
        title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun SwitchRow(title: String, body: String, initial: Boolean, onChange: (Boolean) -> Unit) {
    var on by remember { mutableStateOf(initial) }
    Row(
        Modifier.fillMaxWidth().clickable { on = !on; onChange(on) }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = on, onCheckedChange = { on = it; onChange(it) })
    }
}
