package com.karuhundeveloper.androidvps.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.karuhundeveloper.androidvps.core.Project
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.core.SvcStatus
import com.karuhundeveloper.androidvps.core.TunnelRoute
import com.karuhundeveloper.androidvps.ui.LogText
import com.karuhundeveloper.androidvps.ui.Panel
import com.karuhundeveloper.androidvps.ui.ScreenTitle
import com.karuhundeveloper.androidvps.ui.SectionHeader
import com.karuhundeveloper.androidvps.ui.StatusDot
import com.karuhundeveloper.androidvps.ui.StatusPill
import com.karuhundeveloper.androidvps.ui.statusLabel
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Danger
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.Surface
import com.karuhundeveloper.androidvps.ui.theme.SurfaceRaised
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary
import kotlinx.coroutines.delay

@Composable
fun TunnelScreen(state: ServerState, controller: ServerController) {
    var token by rememberSaveable { mutableStateOf(controller.token()) }
    var reveal by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.tokenRevision) {
        token = controller.token()
    }
    var apiToken by rememberSaveable { mutableStateOf("") }
    var revealApi by rememberSaveable { mutableStateOf(false) }
    var editingApi by rememberSaveable { mutableStateOf(false) }
    var showAddRoute by remember { mutableStateOf(false) }
    var confirmDisconnect by remember { mutableStateOf(false) }

    val tunnel by controller.tunnels.state.collectAsStateWithLifecycle()
    val projects by controller.projects.state.collectAsStateWithLifecycle()
    val service = state.services.firstOrNull { it.id == "tunnel" }
    val context = LocalContext.current

    // Tunnel status is a snapshot from the last API call. Keep it fresh while this screen
    // is open so a connector that just registered flips from down to healthy on its own.
    LaunchedEffect(tunnel.apiTokenSet) {
        if (!tunnel.apiTokenSet) return@LaunchedEffect
        while (true) {
            delay(15_000)
            controller.tunnels.refreshStatus()
        }
    }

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
            Text("Connector token", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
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
                colors = fieldColors(),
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
                StatusDot(service?.status ?: SvcStatus.STOPPED, 10.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Connector", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Text(
                        when {
                            !state.tokenSet -> "No connector token saved"
                            service == null -> "Not started"
                            else -> service.message ?: statusLabel(service.status)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
                StatusPill(service?.status ?: SvcStatus.STOPPED)
            }
            if (state.tokenSet) {
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = {
                        if (state.tunnelRunning) {
                            controller.stopTunnel()
                        } else {
                            controller.startTunnel()
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
                ) {
                    Text(if (state.tunnelRunning) "Stop tunnel" else "Start tunnel")
                }
            }
        }

        SectionHeader("Background & protocol")
        Panel {
            TunnelToggleRow(
                title = "Auto-start tunnel",
                detail = "Start and keep the connector running in the background whenever a token is saved, without needing the terminal.",
                checked = state.tunnelAutoStart,
                description = "Auto-start tunnel",
                onCheckedChange = { controller.setTunnelAutoStart(it) },
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Line.copy(alpha = 0.6f))
            Spacer(Modifier.height(12.dp))
            TunnelToggleRow(
                title = "Start on device boot",
                detail = "Restore desired server and tunnel services automatically after the device restarts.",
                checked = state.autoStartOnBoot,
                description = "Start on device boot",
                onCheckedChange = { controller.setAutoStartOnBoot(it) },
            )
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = Line.copy(alpha = 0.6f))
            Spacer(Modifier.height(12.dp))
            Text("Protocol", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(4.dp))
            Text(
                "Use HTTP/2 if your network blocks outbound UDP/QUIC.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
            )
            Spacer(Modifier.height(10.dp))
            val protocols = listOf(
                "auto" to "Auto",
                "quic" to "QUIC",
                "http2" to "HTTP/2",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(SurfaceRaised)
                    .border(1.dp, Line, RoundedCornerShape(10.dp))
                    .padding(4.dp),
            ) {
                protocols.forEach { (value, label) ->
                    val selected = state.tunnelProtocol == value
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (selected) Accent else Color.Transparent)
                            .selectable(selected = selected, role = Role.Tab) {
                                controller.setTunnelProtocol(value)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (selected) AccentInk else TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        SectionHeader("Public routes")

        if (!tunnel.apiTokenSet || editingApi) {
            Panel {
                Text("Cloudflare API token", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Only needed to edit hostnames from this app. The connector token above just runs the tunnel.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )

                Spacer(Modifier.height(12.dp))
                Text(
                    "Dashboard → My Profile → API Tokens → Create Token → Create Custom Token.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Accent.copy(alpha = 0.06f))
                        .border(1.dp, Accent.copy(alpha = 0.25f), RoundedCornerShape(12.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Create two policies",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                    Text(
                        "In the Policies section, choose Start with an Account policy, then Start with a Zone policy. The permission list depends on the policy type.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                    Text("Account policy", style = MaterialTheme.typography.labelMedium, color = Accent)
                    PermissionRow("Cloudflare One / Zero Trust", "Cloudflare Tunnel", "Edit")
                    PermissionRow("Account & Billing", "Account Settings", "Read")
                    Spacer(Modifier.height(2.dp))
                    Text("Zone policy", style = MaterialTheme.typography.labelMedium, color = Accent)
                    PermissionRow("DNS & Zones", "DNS", "Edit")
                    PermissionRow("DNS & Zones", "Zone", "Read")
                    Text(
                        "If you only see DNS Firewall, DNS Settings, and DNS Views, you are in the Account policy. Go back and choose Start with a Zone policy — plain DNS and Zone only appear there.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    "Set the Account policy to your account and the Zone policy to your domain, then paste the token below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = apiToken,
                    onValueChange = { apiToken = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    placeholder = { Text("Cloudflare API token", color = TextSecondary) },
                    visualTransformation = if (revealApi) VisualTransformation.None else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    shape = RoundedCornerShape(12.dp),
                    colors = fieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { revealApi = !revealApi }) {
                        Text(if (revealApi) "Hide" else "Show", color = TextSecondary)
                    }
                    TextButton(onClick = { openUrl(context, "https://dash.cloudflare.com/profile/api-tokens") }) {
                        Text("Open API tokens", color = TextSecondary)
                    }
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = {
                            controller.tunnels.saveApiToken(apiToken)
                            apiToken = ""
                            editingApi = false
                        },
                        enabled = apiToken.trim().isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
                    ) {
                        Text("Save & connect")
                    }
                }
                if (editingApi) {
                    TextButton(onClick = { editingApi = false }) {
                        Text("Cancel", color = TextSecondary)
                    }
                }
                tunnel.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Danger)
                }
            }
        } else {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(if (tunnel.loaded) SvcStatus.RUNNING else SvcStatus.ERROR, 10.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (tunnel.loaded) tunnel.accountName.ifBlank { "Cloudflare" } else "Not connected",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            if (tunnel.loaded) {
                                "API token saved. ${tunnel.tunnels.size} tunnel(s), ${tunnel.zones.size} zone(s)."
                            } else {
                                "Not connected."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (tunnel.loaded) TextSecondary else Danger,
                        )
                    }
                    TextButton(onClick = { editingApi = true }) { Text("Replace", color = TextSecondary) }
                }
                if (tunnel.busy != null) {
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent,
                        trackColor = TextSecondary.copy(alpha = 0.15f),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(tunnel.busy ?: "", style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                tunnel.error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Danger)
                }
                Spacer(Modifier.height(8.dp))
                Row {
                    TextButton(onClick = { controller.tunnels.refresh() }) {
                        Text("Refresh", color = Accent)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { confirmDisconnect = true }) {
                        Text("Disconnect", color = TextSecondary)
                    }
                }
            }

            if (tunnel.loaded && tunnel.tunnels.size > 1) {
                Panel {
                    Text("Choose a tunnel", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "The app only edits the selected tunnel. Other tunnels stay untouched.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(8.dp))
                    for (item in tunnel.tunnels) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { controller.tunnels.selectTunnel(item.id) }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = item.id == tunnel.tunnelId,
                                onClick = { controller.tunnels.selectTunnel(item.id) },
                                colors = RadioButtonDefaults.colors(selectedColor = Accent, unselectedColor = TextSecondary),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                                Text(
                                    "${item.id.take(8)} · ${item.status}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = TextSecondary,
                                )
                            }
                        }
                    }
                }
            }

            if (tunnel.tunnelId != null) {
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                tunnel.tunnelName.ifBlank { tunnel.tunnelId.orEmpty() },
                                style = MaterialTheme.typography.titleMedium,
                                color = TextPrimary,
                            )
                            Text(
                                "Tunnel ${tunnel.tunnelId.orEmpty().take(8)} · Cloudflare pushes route changes automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = TextSecondary,
                            )
                        }
                        TextButton(onClick = { showAddRoute = true }) { Text("Add", color = Accent) }
                    }

                    TextButton(
                        onClick = { controller.tunnels.useForConnector() },
                        enabled = tunnel.busy == null,
                    ) {
                        Text("Use this tunnel for the connector", color = Accent)
                    }
                    Text(
                        "Switches the running connector to this tunnel. The current connector token is replaced.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )

                    if (tunnel.routes.isEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "No routes yet. Add app.example.com → 8080 to publish a project.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    } else {
                        Spacer(Modifier.height(8.dp))
                        for (route in tunnel.routes) {
                            RouteRow(
                                route = route,
                                project = projects.firstOrNull { it.port == route.port },
                                test = tunnel.tests[route.hostname],
                                onTest = { controller.tunnels.test(route) },
                                onRemove = { controller.tunnels.removeRoute(route.hostname) },
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { controller.tunnels.applyRoutes() },
                        enabled = tunnel.busy == null && tunnel.routes.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
                    ) {
                        Text("Apply routes")
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Apply rewrites the tunnel ingress and creates or updates the DNS CNAMEs. The connector token above is not changed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                    )
                }
            } else if (tunnel.loaded && tunnel.tunnels.isEmpty()) {
                Panel {
                    Text("No tunnels in this account", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Create a tunnel in Zero Trust → Networks → Tunnels, connect it, then tap Refresh.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }
            }
        }

        if (tunnel.log.isNotEmpty()) {
            SectionHeader("Route log")
            Panel {
                LogText(tunnel.log.takeLast(20), maxLines = 20)
            }
        }
    }

    if (showAddRoute) {
        AddRouteDialog(
            controller = controller,
            defaultPort = controller.projects.state.value.firstOrNull { it.enabled && it.urlPort != null }?.port
                ?: 8080,
            onDismiss = { showAddRoute = false },
        )
    }

    if (confirmDisconnect) {
        AlertDialog(
            onDismissRequest = { confirmDisconnect = false },
            title = { Text("Disconnect Cloudflare?") },
            text = {
                Text(
                    "The connector token stays saved. The app stops managing routes; the current tunnel configuration remains in Cloudflare.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDisconnect = false
                    controller.tunnels.disconnect()
                }) {
                    Text("Disconnect", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDisconnect = false }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun TunnelToggleRow(
    title: String,
    detail: String,
    checked: Boolean,
    description: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
            Spacer(Modifier.height(2.dp))
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.semantics { contentDescription = description },
            colors = SwitchDefaults.colors(
                checkedThumbColor = AccentInk,
                checkedTrackColor = Accent,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = SurfaceRaised,
            ),
        )
    }
}

@Composable
private fun RouteRow(
    route: TunnelRoute,
    project: Project?,
    test: String?,
    onTest: () -> Unit,
    onRemove: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(route.hostname, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Text(
                    "→ 127.0.0.1:${route.port}" + (project?.let { " · ${it.name}" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
            }
            TextButton(onClick = onTest) { Text("Test", color = TextSecondary) }
            TextButton(onClick = onRemove) { Text("Remove", color = Danger) }
        }
        test?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = if (it.contains("HTTP 2") || it.contains("HTTP 3")) TextSecondary else Danger,
            )
        }
        Spacer(Modifier.height(6.dp))
        androidx.compose.material3.HorizontalDivider(color = Line.copy(alpha = 0.6f))
    }
}

@Composable
private fun AddRouteDialog(
    controller: ServerController,
    defaultPort: Int,
    onDismiss: () -> Unit,
) {
    var hostname by rememberSaveable { mutableStateOf("") }
    var port by rememberSaveable { mutableStateOf(defaultPort.toString()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add public route") },
        text = {
            Column {
                Text(
                    "The hostname must be in a Cloudflare zone this token can manage.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = hostname,
                    onValueChange = { hostname = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Hostname") },
                    placeholder = { Text("app.example.com") },
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    label = { Text("Local port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(10.dp),
                    colors = fieldColors(),
                )
                error?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Danger)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val number = port.toIntOrNull()
                if (number == null) {
                    error = "Port must be a number."
                    return@TextButton
                }
                val message = controller.tunnels.addRoute(hostname, number)
                if (message == null) onDismiss() else error = message
            }) {
                Text("Add", color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        },
    )
}

@Composable
private fun PermissionRow(category: String, group: String, level: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(
            Modifier
                .weight(1f)
                .padding(start = 4.dp),
        ) {
            Text(group, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            Text(category, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Text(level, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Accent,
    unfocusedBorderColor = Line,
    focusedContainerColor = Surface,
    unfocusedContainerColor = Surface,
    cursorColor = Accent,
)

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
