package com.karuhundeveloper.androidvps.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.karuhundeveloper.androidvps.BuildConfig
import com.karuhundeveloper.androidvps.core.Rootfs
import com.karuhundeveloper.androidvps.core.RuntimeKind
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.ui.Panel
import com.karuhundeveloper.androidvps.ui.ScreenTitle
import com.karuhundeveloper.androidvps.ui.SectionHeader
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Danger
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.SurfaceRaised
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary

private const val PHANTOM_COMMAND =
    "adb shell device_config put activity_manager max_phantom_processes 2147483647"

@Composable
fun SettingsScreen(state: ServerState, controller: ServerController) {
    val context = LocalContext.current
    val power = context.getSystemService(PowerManager::class.java)
    var ignoring by remember {
        mutableStateOf(power.isIgnoringBatteryOptimizations(context.packageName))
    }
    var confirmReset by remember { mutableStateOf(false) }
    val runtimes by controller.runtimes.state.collectAsStateWithLifecycle()
    val sshInstalled = runtimes.any { it.kind == RuntimeKind.SSH }
    val caddyInstalled = runtimes.any { it.kind == RuntimeKind.CADDY }
    var portText by remember(state.sshPort) { mutableStateOf(state.sshPort.toString()) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        ignoring = power.isIgnoringBatteryOptimizations(context.packageName)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ScreenTitle("Settings", "Keep the server alive and manage its storage.")

        SectionHeader("Device")
        Panel {
            Text("Battery optimization", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                if (ignoring) {
                    "Exempt. Android will not freeze the server when the screen is off."
                } else {
                    "Not exempt. Some phones stop background processes after a while."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}"),
                            )
                        )
                    }
                },
                enabled = !ignoring,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
            ) {
                Text(if (ignoring) "Already exempt" else "Request exemption")
            }
        }

        Panel {
            Text("Phantom process killer", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Android 12+ may kill child processes with signal 9 when more than 32 are running. If services die without a log, raise the limit once from a computer with ADB:",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(SurfaceRaised)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    PHANTOM_COMMAND,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = TextPrimary,
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { copy(context, PHANTOM_COMMAND) }) {
                    Text("Copy", color = Accent)
                }
            }
        }

        SectionHeader("Server")
        Panel {
            Row {
                Column(Modifier.weight(1f)) {
                    Text("Local address", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        state.localIp?.let { "http://$it:8080" } ?: "Not connected to Wi-Fi",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            TextButton(
                onClick = {
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "AndroidVPS diagnostics")
                        putExtra(Intent.EXTRA_TEXT, controller.exportLogs())
                    }
                    runCatching {
                        context.startActivity(Intent.createChooser(intent, "Export logs"))
                    }
                },
            ) {
                Text("Export logs", color = Accent)
            }
        }

        SectionHeader("Remote access")
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SSH server", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        when {
                            !sshInstalled -> "Install OpenSSH from Services → Runtimes first."
                            state.sshEnabled -> "Listening on port ${state.sshPort}. Key auth is enabled."
                            else -> "Installed but stopped."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                Switch(
                    checked = state.sshEnabled,
                    onCheckedChange = { controller.setSshEnabled(it) },
                    enabled = sshInstalled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = AccentInk,
                        checkedTrackColor = Accent,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = SurfaceRaised,
                    ),
                )
            }
            if (sshInstalled) {
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = portText,
                    onValueChange = { raw -> portText = raw.filter { it.isDigit() }.take(5) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Port", color = TextSecondary) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Accent,
                        unfocusedBorderColor = Line,
                        focusedContainerColor = SurfaceRaised,
                        unfocusedContainerColor = SurfaceRaised,
                        cursorColor = Accent,
                    ),
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Password sign-in", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(
                            if (state.sshPasswordAuth) {
                                "Allowed. Set a root password in the terminal with passwd."
                            } else {
                                "Disabled. Use a key in ~/.ssh/authorized_keys."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                    Switch(
                        checked = state.sshPasswordAuth,
                        onCheckedChange = { controller.setSshPasswordAuth(it) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = AccentInk,
                            checkedTrackColor = Accent,
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = SurfaceRaised,
                        ),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Allowed range: 1024–65535. Put your public key in ~/.ssh/authorized_keys.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                    TextButton(
                        onClick = { portText.toIntOrNull()?.let(controller::setSshPort) },
                        enabled = (portText.toIntOrNull() ?: 0) in 1024..65535 &&
                            portText.toIntOrNull() != state.sshPort,
                    ) {
                        Text("Apply", color = Accent)
                    }
                }
            }
        }

        SectionHeader("Web server")
        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("nginx", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        "Installed with the stack. Listens on port 8080.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                RadioButton(
                    selected = state.webServer == "nginx",
                    onClick = { controller.setWebServer("nginx") },
                    colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextSecondary),
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Caddy", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        if (caddyInstalled) {
                            "Installed. Uses /etc/caddy/Caddyfile and port 8080."
                        } else {
                            "Install Caddy from Services → Runtimes to use it."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                RadioButton(
                    selected = state.webServer == "caddy",
                    onClick = { controller.setWebServer("caddy") },
                    enabled = caddyInstalled,
                    colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextSecondary),
                )
            }
        }

        Panel {
            Text("Debian root filesystem", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                when {
                    state.installing -> "Working…"
                    state.phase is Rootfs.Phase.Ready -> "Installed in app storage. Removing it deletes every file inside Debian."
                    else -> "Not installed."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { confirmReset = true },
                enabled = state.phase is Rootfs.Phase.Ready && !state.installing,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = SurfaceRaised,
                    contentColor = Danger,
                ),
            ) {
                Text("Remove Debian")
            }
        }

        SectionHeader("About")
        Panel {
            Text("AndroidVPS ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Debian runs under proot. proot and its loader are bundled from Homedroid (GPL-2.0-or-later). cloudflared is bundled from Cloudflare (Apache-2.0). The app itself is GPL-3.0.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Remove Debian?") },
            text = { Text("Every file, database and site inside Debian will be deleted. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmReset = false
                    controller.reset()
                }) {
                    Text("Remove", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceRaised,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
        )
    }
}

private fun copy(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("AndroidVPS", text))
}
