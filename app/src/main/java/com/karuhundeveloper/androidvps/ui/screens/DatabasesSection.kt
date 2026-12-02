package com.karuhundeveloper.androidvps.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.karuhundeveloper.androidvps.core.DatabaseCredentials
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.core.SvcStatus
import com.karuhundeveloper.androidvps.ui.Divider
import com.karuhundeveloper.androidvps.ui.Panel
import com.karuhundeveloper.androidvps.ui.SectionHeader
import com.karuhundeveloper.androidvps.ui.StatusPill
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Danger
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.Success
import com.karuhundeveloper.androidvps.ui.theme.SurfaceRaised
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary
import kotlinx.coroutines.launch

@Composable
fun DatabasesSection(state: ServerState, controller: ServerController) {
    val databases by controller.databases.state.collectAsStateWithLifecycle()
    val mariadb = state.services.firstOrNull { it.id == "mariadb" }
    var showDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        controller.databases.refresh()
    }

    SectionHeader("Databases")
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("MariaDB", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    when {
                        !databases.installed -> "Install MariaDB from Services → Runtimes."
                        mariadb?.status == SvcStatus.RUNNING ->
                            "Listening on 127.0.0.1:3306. Databases are not exposed by the tunnel."
                        else -> "Installed but not running. Start it in Services → Processes."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }
            StatusPill(mariadb?.status ?: SvcStatus.STOPPED)
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { showDialog = true },
            enabled = databases.installed && mariadb?.status == SvcStatus.RUNNING,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
        ) {
            Text("Manage databases")
        }
    }

    if (showDialog) {
        DatabaseDialog(controller) { showDialog = false }
    }
}

@Composable
private fun DatabaseDialog(controller: ServerController, onDismiss: () -> Unit) {
    val databases by controller.databases.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var password by remember { mutableStateOf(controller.databases.generatePassword()) }
    var dropTarget by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        controller.databases.refresh()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("MariaDB databases") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    "Reachable from this phone at 127.0.0.1:3306. Port 3306 stays off the tunnel.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )

                databases.error?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Danger)
                }
                databases.message?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Success)
                }
                if (databases.busy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent,
                        trackColor = TextSecondary.copy(alpha = 0.15f),
                    )
                }

                DbField("Database name", name, { name = it.filter { c -> c.isLetterOrDigit() || c == '_' }.take(32) }, "app_db")
                DbField(
                    "User",
                    user,
                    { user = it.filter { c -> c.isLetterOrDigit() || c == '_' }.take(32) },
                    "app_user (blank = derive from name)",
                )
                DbField("Password", password, { password = it.take(64) }, "At least 8 characters")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { password = controller.databases.generatePassword() }) {
                        Text("New password", color = Accent)
                    }
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = { copyText(context, "mysql://${user.ifBlank { "user" }}:$password@127.0.0.1:3306/${name.ifBlank { "db" }}") },
                    ) {
                        Text("Copy URL", color = TextSecondary)
                    }
                }
                Button(
                    onClick = {
                        val dbName = name.trim()
                        val dbUser = user.trim().ifBlank {
                            dbName.lowercase().replace(Regex("[^a-z0-9_]"), "_").take(24) + "_user"
                        }
                        scope.launch {
                            val failure = controller.databases.create(dbName, dbUser, password)
                            if (failure == null) {
                                name = ""
                                user = ""
                                password = controller.databases.generatePassword()
                            }
                        }
                    },
                    enabled = !databases.busy && name.isNotBlank() && password.length >= 8,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Accent, contentColor = AccentInk),
                ) {
                    Text("Create database")
                }

                Spacer(Modifier.height(4.dp))
                Divider()
                Spacer(Modifier.height(4.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Databases",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { scope.launch { controller.databases.refresh() } },
                        enabled = !databases.busy,
                    ) {
                        Text("Refresh", color = Accent)
                    }
                }

                if (databases.databases.isEmpty()) {
                    Text(
                        if (databases.busy) "Loading…" else "No application databases yet.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                } else {
                    databases.databases.forEach { dbName ->
                        val credentials = databases.credentials.firstOrNull { it.name == dbName }
                        DatabaseRow(
                            name = dbName,
                            credentials = credentials,
                            busy = databases.busy,
                            onCopy = { copyText(context, it) },
                            onDrop = { dropTarget = dbName },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = Accent)
            }
        },
        containerColor = SurfaceRaised,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
    )

    dropTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { dropTarget = null },
            title = { Text("Drop $target?") },
            text = {
                Text(
                    "The database and its app user are removed. This cannot be undone. " +
                        "Files inside the database are deleted.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    dropTarget = null
                    scope.launch { controller.databases.drop(target) }
                }) {
                    Text("Drop", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { dropTarget = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceRaised,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
        )
    }
}

@Composable
private fun DatabaseRow(
    name: String,
    credentials: DatabaseCredentials?,
    busy: Boolean,
    onCopy: (String) -> Unit,
    onDrop: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                name,
                style = MaterialTheme.typography.titleMedium,
                color = TextPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = onDrop, enabled = !busy) {
                Text("Drop", color = Danger)
            }
        }
        if (credentials != null) {
            Text(
                credentials.url,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = TextSecondary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "user ${credentials.user} · host ${credentials.host}:${credentials.port}",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onCopy(credentials.url) }) {
                    Text("Copy", color = Accent)
                }
            }
        } else {
            Text(
                "Created outside the app; credentials are not stored.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        Spacer(Modifier.height(6.dp))
        Divider()
    }
}

@Composable
private fun DbField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        label = { Text(label, color = TextSecondary) },
        placeholder = { Text(placeholder, color = TextSecondary) },
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            unfocusedBorderColor = Line,
            focusedContainerColor = SurfaceRaised,
            unfocusedContainerColor = SurfaceRaised,
            cursorColor = Accent,
        ),
    )
}

private fun copyText(context: Context, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard.setPrimaryClip(ClipData.newPlainText("AndroidVPS", text))
}
