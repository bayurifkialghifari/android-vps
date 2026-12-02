package com.karuhundeveloper.androidvps.ui.screens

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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.core.SvcStatus
import com.karuhundeveloper.androidvps.ui.LogText
import com.karuhundeveloper.androidvps.ui.Panel
import com.karuhundeveloper.androidvps.ui.ScreenTitle
import com.karuhundeveloper.androidvps.ui.SectionHeader
import com.karuhundeveloper.androidvps.ui.StatusDot
import com.karuhundeveloper.androidvps.ui.StatusPill
import com.karuhundeveloper.androidvps.ui.statusLabel
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.Surface
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary

@Composable
fun TunnelScreen(state: ServerState, controller: ServerController) {
    var token by rememberSaveable { mutableStateOf(controller.token()) }
    var reveal by rememberSaveable { mutableStateOf(false) }
    val tunnel = state.services.firstOrNull { it.id == "tunnel" }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ScreenTitle(
            "Cloudflare Tunnel",
            "Publish this phone without opening a port on your router.",
        )

        Panel {
            Text("Tunnel token", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Cloudflare Zero Trust → Networks → Tunnels → your tunnel → Install connector. Copy the token after --token.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("eyJhIjoi…", color = TextSecondary) },
                visualTransformation = if (reveal) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Line,
                    focusedContainerColor = Surface,
                    unfocusedContainerColor = Surface,
                    cursorColor = Accent,
                ),
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { reveal = !reveal }) {
                    Text(if (reveal) "Hide" else "Show", color = TextSecondary)
                }
                Spacer(Modifier.weight(1f))
                Button(
                    onClick = { controller.setToken(token) },
                    enabled = token.trim() != controller.token(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
                ) {
                    Text("Save token")
                }
            }
        }

        Panel {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(tunnel?.status ?: SvcStatus.STOPPED, 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Connector", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        when {
                            !state.tokenSet -> "No token saved"
                            tunnel == null -> "Not started"
                            else -> tunnel.message ?: statusLabel(tunnel.status)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                StatusPill(tunnel?.status ?: SvcStatus.STOPPED)
            }
            if (state.tokenSet) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (tunnel?.status == SvcStatus.RUNNING || tunnel?.status == SvcStatus.STARTING) {
                            controller.stopService("tunnel")
                        } else if (state.running) {
                            controller.startService("tunnel")
                        } else {
                            controller.startAll()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
                ) {
                    Text(
                        if (tunnel?.status == SvcStatus.RUNNING || tunnel?.status == SvcStatus.STARTING) {
                            "Stop tunnel"
                        } else {
                            "Start tunnel"
                        }
                    )
                }
            }
        }

        Panel {
            Text("Routing", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "Token mode joins an existing tunnel. In the Cloudflare dashboard add a public hostname that points to http://localhost:8080. For PHP and the Node demo, add another hostname pointing to port 3000.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
            )
        }

        if (tunnel != null && tunnel.logs.isNotEmpty()) {
            SectionHeader("Tunnel log")
            Panel {
                LogText(tunnel.logs.takeLast(20), maxLines = 20)
            }
        }
    }
}
