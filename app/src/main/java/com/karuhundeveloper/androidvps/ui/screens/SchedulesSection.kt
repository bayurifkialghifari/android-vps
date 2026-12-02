package com.karuhundeveloper.androidvps.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.karuhundeveloper.androidvps.core.ScheduledJob
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.ui.Divider
import com.karuhundeveloper.androidvps.ui.LogText
import com.karuhundeveloper.androidvps.ui.Panel
import com.karuhundeveloper.androidvps.ui.StatusPill
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Danger
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.SurfaceRaised
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Cron jobs, shown as a Services tab because they are part of the running stack.
 */
@Composable
fun SchedulesSection(state: ServerState, controller: ServerController) {
    val jobs by controller.schedules.jobs.collectAsStateWithLifecycle()
    val busy by controller.schedules.busy.collectAsStateWithLifecycle()
    val message by controller.schedules.message.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var showJobDialog by remember { mutableStateOf(false) }
    var logJob by remember { mutableStateOf<ScheduledJob?>(null) }
    var logLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var deleteJob by remember { mutableStateOf<ScheduledJob?>(null) }

    LaunchedEffect(logJob) {
        logLines = logJob?.let { job ->
            withContext(Dispatchers.IO) { controller.schedules.readLog(job.id) }
        } ?: emptyList()
    }

    val cron = state.services.firstOrNull { it.id == "cron" }

    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Panel {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Scheduled jobs", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(
                            "Cron runs shell commands inside Debian while the server is up. Each job keeps its own output log.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                    }
                    if (cron != null) {
                        StatusPill(cron.status)
                    }
                }

                if (jobs.isEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "No jobs yet. Add one for nightly backups, queue work, or cache cleanup.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary,
                    )
                }

                jobs.forEachIndexed { index, job ->
                    if (index == 0) {
                        Spacer(Modifier.height(12.dp))
                    } else {
                        Spacer(Modifier.height(10.dp))
                        Divider()
                        Spacer(Modifier.height(10.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(job.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                            Text(
                                "${job.schedule} · ${job.workdir}",
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = TextSecondary,
                            )
                            Text(
                                job.command,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = TextSecondary,
                                maxLines = 2,
                            )
                        }
                        Switch(
                            checked = job.enabled,
                            onCheckedChange = { controller.schedules.setEnabled(job.id, it) },
                            modifier = Modifier.semantics {
                                contentDescription = "Enable ${job.name}"
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = AccentInk,
                                checkedTrackColor = Accent,
                                uncheckedThumbColor = TextSecondary,
                                uncheckedTrackColor = SurfaceRaised,
                            ),
                        )
                    }
                    Row {
                        TextButton(
                            onClick = { scope.launch { controller.schedules.runNow(job.id) } },
                            enabled = busy == null,
                        ) {
                            Text(
                                if (busy == job.id) "Running…" else "Run now",
                                color = if (busy == null) Accent else TextSecondary,
                            )
                        }
                        TextButton(onClick = { logJob = job }) {
                            Text("Log", color = TextSecondary)
                        }
                        TextButton(onClick = { deleteJob = job }) {
                            Text("Delete", color = Danger)
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                TextButton(onClick = { showJobDialog = true }, enabled = busy == null) {
                    Text(if (busy == "cron") "Installing cron…" else "Add job", color = Accent)
                }
                if (busy != null) {
                    Spacer(Modifier.height(8.dp))
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth(),
                        color = Accent,
                        trackColor = TextSecondary.copy(alpha = 0.15f),
                    )
                }
                message?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
                if (jobs.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Cron rereads /etc/cron.d within a minute. Logs live in /root/.avps/logs/jobs.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }
            }
        }
    }

    if (showJobDialog) {
        JobDialog(controller = controller, onDismiss = { showJobDialog = false })
    }

    logJob?.let { job ->
        AlertDialog(
            onDismissRequest = { logJob = null },
            title = { Text(job.name) },
            text = {
                Column {
                    Text(
                        job.schedule,
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                        color = TextSecondary,
                    )
                    Spacer(Modifier.height(10.dp))
                    Divider()
                    Spacer(Modifier.height(10.dp))
                    LogText(logLines, maxLines = 60)
                }
            },
            confirmButton = {
                TextButton(onClick = { logJob = null }) {
                    Text("Close", color = Accent)
                }
            },
            containerColor = SurfaceRaised,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
        )
    }

    deleteJob?.let { job ->
        AlertDialog(
            onDismissRequest = { deleteJob = null },
            title = { Text("Delete ${job.name}?") },
            text = { Text("The schedule and its log are removed. Files the command created are kept.") },
            confirmButton = {
                TextButton(onClick = {
                    controller.schedules.remove(job.id)
                    deleteJob = null
                }) {
                    Text("Delete", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteJob = null }) {
                    Text("Cancel", color = TextSecondary)
                }
            },
            containerColor = SurfaceRaised,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobDialog(controller: ServerController, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    var schedule by remember { mutableStateOf("0 3 * * *") }
    var command by remember { mutableStateOf("") }
    var workdir by remember { mutableStateOf("/root") }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val presets = listOf(
        "* * * * *" to "Every minute",
        "*/5 * * * *" to "Every 5 min",
        "0 * * * *" to "Hourly",
        "0 3 * * *" to "Daily 03:00",
        "0 3 * * 1" to "Weekly",
        "0 3 1 * *" to "Monthly",
    )

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text("New scheduled job") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                JobLabel("Name")
                JobField(
                    value = name,
                    onValueChange = { name = it.take(48) },
                    placeholder = "nightly-backup",
                )

                JobLabel("Schedule")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    presets.forEach { (expression, label) ->
                        OutlinedButton(
                            onClick = { schedule = expression; error = null },
                            shape = RoundedCornerShape(8.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (schedule == expression) Accent else TextSecondary,
                            )
                        }
                    }
                }
                JobField(
                    value = schedule,
                    onValueChange = { schedule = it.take(64); error = null },
                    placeholder = "0 3 * * *",
                    monospace = true,
                )
                Text(
                    "Five fields: minute hour day month weekday. Asterisk means every.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )

                JobLabel("Command")
                JobField(
                    value = command,
                    onValueChange = { command = it.take(1000); error = null },
                    placeholder = "tar -czf /root/backup.tgz /root/projects",
                    monospace = true,
                    minLines = 2,
                )

                JobLabel("Working directory")
                JobField(
                    value = workdir,
                    onValueChange = { workdir = it.take(200); error = null },
                    placeholder = "/root",
                    monospace = true,
                )

                error?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !saving && name.isNotBlank() && schedule.isNotBlank() && command.isNotBlank(),
                onClick = {
                    saving = true
                    error = null
                    scope.launch {
                        val failure = controller.schedules.add(name, schedule, command, workdir)
                        saving = false
                        if (failure == null) onDismiss() else error = failure
                    }
                },
            ) {
                Text(if (saving) "Saving…" else "Create", color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) {
                Text("Cancel", color = TextSecondary)
            }
        },
        containerColor = SurfaceRaised,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
    )
}

@Composable
private fun JobLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
}

@Composable
private fun JobField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    monospace: Boolean = false,
    minLines: Int = 1,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = minLines == 1,
        minLines = minLines,
        maxLines = if (minLines == 1) 1 else 5,
        placeholder = { Text(placeholder, color = TextSecondary) },
        textStyle = MaterialTheme.typography.bodyMedium.let {
            if (monospace) it.copy(fontFamily = FontFamily.Monospace) else it
        },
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
