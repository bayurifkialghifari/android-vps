package com.karuhundeveloper.androidvps.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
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
import com.karuhundeveloper.androidvps.core.Project
import com.karuhundeveloper.androidvps.core.ProjectHealth
import com.karuhundeveloper.androidvps.core.ProjectMode
import com.karuhundeveloper.androidvps.core.ProjectRuntime
import com.karuhundeveloper.androidvps.core.ProjectStorage
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.ServerState
import com.karuhundeveloper.androidvps.core.SvcStatus
import com.karuhundeveloper.androidvps.ui.Divider
import com.karuhundeveloper.androidvps.ui.EmptyHint
import com.karuhundeveloper.androidvps.ui.LogText
import com.karuhundeveloper.androidvps.ui.Panel
import com.karuhundeveloper.androidvps.ui.ScreenTitle
import com.karuhundeveloper.androidvps.ui.StatusDot
import com.karuhundeveloper.androidvps.ui.StatusPill
import com.karuhundeveloper.androidvps.ui.bytes
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.Danger
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.Surface
import com.karuhundeveloper.androidvps.ui.theme.SurfaceRaised
import com.karuhundeveloper.androidvps.ui.theme.Success
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary

@Composable
fun ProjectsScreen(
    state: ServerState,
    controller: ServerController,
    onTerminal: (Project) -> Unit,
) {
    val projects by controller.projects.state.collectAsStateWithLifecycle()
    val busy by controller.projects.busy.collectAsStateWithLifecycle()
    val operationLog by controller.projects.log.collectAsStateWithLifecycle()
    val diskUsage by controller.projects.diskUsage.collectAsStateWithLifecycle()
    val health by controller.health.state.collectAsStateWithLifecycle()
    var showCreate by remember { mutableStateOf(false) }
    var editTarget by remember { mutableStateOf<Project?>(null) }
    var removeTarget by remember { mutableStateOf<Project?>(null) }
    var expanded by remember { mutableStateOf<String?>(null) }
    var fileLogs by remember { mutableStateOf<Map<String, List<String>>>(emptyMap()) }

    LaunchedEffect(projects) {
        controller.projects.refreshDiskUsage()
    }

    LaunchedEffect(expanded, projects) {
        val id = expanded ?: return@LaunchedEffect
        val project = projects.firstOrNull { it.id == id } ?: return@LaunchedEffect
        if (!project.hasProcess) {
            fileLogs = fileLogs + (id to controller.projects.readLogs(project))
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(horizontal = 20.dp, vertical = 16.dp)) {
            val totalDisk = projects.sumOf { diskUsage[it.slug] ?: 0L }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScreenTitle(
                    "Projects",
                    if (totalDisk > 0) {
                        "Sites, apps and workers · ${bytes(totalDisk)} on disk."
                    } else {
                        "Sites, apps and workers with their own port and runtime."
                    },
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = { showCreate = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New", color = Accent)
                }
            }
        }

        if (!controller.rootfs.installed) {
            Column(Modifier.padding(horizontal = 20.dp)) {
                Panel { EmptyHint("Install Debian from Home before creating projects.") }
            }
            return@Column
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (projects.isEmpty()) {
                item {
                    Panel {
                        Text("No projects yet", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Create a PHP site, a Node app, a static page or a queue worker. Each project gets its own port and generated server config.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(onClick = { showCreate = true }) {
                            Text("Create the first project", color = Accent)
                        }
                    }
                }
            }

            items(projects, key = { it.id }) { project ->
                ProjectCard(
                    project = project,
                    state = state,
                    controller = controller,
                    health = health[project.id],
                    diskBytes = diskUsage[project.slug],
                    expanded = expanded == project.id,
                    logs = if (project.hasProcess) {
                        state.services.firstOrNull { it.id == project.serviceId }?.logs.orEmpty()
                    } else {
                        fileLogs[project.id].orEmpty()
                    },
                    onToggleLogs = { expanded = if (expanded == project.id) null else project.id },
                    onTerminal = { onTerminal(project) },
                    onEdit = { editTarget = project },
                    onRemove = { removeTarget = project },
                )
            }

            if (operationLog.isNotEmpty()) {
                item {
                    Panel {
                        Text(
                            if (busy != null) "Working…" else "Last project operation",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        if (busy != null) {
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = Accent,
                                trackColor = TextSecondary.copy(alpha = 0.15f),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        LogText(operationLog.takeLast(14), maxLines = 14)
                    }
                }
            }
        }
    }

    if (showCreate) {
        ProjectDialog(
            state = state,
            controller = controller,
            project = null,
            onDismiss = { showCreate = false },
        )
    }

    editTarget?.let { project ->
        ProjectDialog(
            state = state,
            controller = controller,
            project = project,
            onDismiss = { editTarget = null },
        )
    }

    removeTarget?.let { project ->
        AlertDialog(
            onDismissRequest = { removeTarget = null },
            title = { Text("Remove ${project.name}?") },
            text = {
                Text(
                    "Its process is stopped first, then the project entry and generated server " +
                        "config are removed. Files in ${project.path} are kept.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removeTarget = null
                    controller.projects.remove(project.id)
                }) {
                    Text("Remove", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { removeTarget = null }) {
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
private fun ProjectCard(
    project: Project,
    state: ServerState,
    controller: ServerController,
    health: ProjectHealth?,
    diskBytes: Long?,
    expanded: Boolean,
    logs: List<String>,
    onToggleLogs: () -> Unit,
    onTerminal: () -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
) {
    val status = projectStatus(project, state)
    val context = LocalContext.current
    val running = project.enabled && (status == SvcStatus.RUNNING || status == SvcStatus.STARTING)

    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusDot(status, 10.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(project.name, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                Text(
                    buildString {
                        append(project.runtime.label)
                        if (project.version.isNotBlank()) append(" ${project.version}")
                        append(" · ${project.mode.label}")
                        if (project.urlPort != null) append(" · :${project.port}")
                        if (project.storage == ProjectStorage.SHARED) append(" · shared")
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary,
                )
            }
            StatusPill(status)
        }

        Spacer(Modifier.height(10.dp))
        Text(
            project.path,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
            color = TextSecondary,
            maxLines = 1,
        )
        if (project.storage == ProjectStorage.SHARED) {
            Text(
                controller.projects.hostPath(project),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = Accent.copy(alpha = 0.8f),
                maxLines = 1,
            )
            if (project.runtime == ProjectRuntime.NODE || project.runtime == ProjectRuntime.PYTHON) {
                Text(
                    "Dependencies (node_modules/.venv) are kept in app storage",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                )
            }
        }
        if (!project.isSite && project.command.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                project.command,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = TextSecondary,
                maxLines = 2,
            )
        }
        if (project.isSite && project.webRoot != ".") {
            Spacer(Modifier.height(4.dp))
            Text(
                "web root: ${project.webRoot}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }
        if (diskBytes != null) {
            Spacer(Modifier.height(4.dp))
            Text(
                "${bytes(diskBytes)} on disk",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary,
            )
        }

        if (project.urlPort != null && status == SvcStatus.RUNNING) {
            val host = state.localIp ?: "127.0.0.1"
            TextButton(onClick = { openUrl(context, "http://$host:${project.port}") }) {
                Icon(Icons.Outlined.OpenInNew, contentDescription = null, tint = Accent, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("http://$host:${project.port}", color = Accent)
            }
            health?.let { probe ->
                val color = when (probe.up) {
                    true -> Success
                    false -> Danger
                    null -> TextSecondary
                }
                Text(
                    when {
                        probe.up == true -> "Healthy · HTTP ${probe.code} · ${probe.latencyMs} ms"
                        probe.up == false -> "No response on port ${project.port}"
                        else -> "Checking…"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                )
            }
        }

        Spacer(Modifier.height(6.dp))
        Divider()
        Spacer(Modifier.height(6.dp))

        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            TextButton(onClick = {
                if (running) controller.projects.stop(project.id) else controller.projects.start(project.id)
            }) {
                Text(
                    when {
                        running -> "Stop"
                        status == SvcStatus.ERROR -> "Retry"
                        else -> "Start"
                    },
                    color = if (running) Danger else Accent,
                )
            }
            if (project.enabled) {
                TextButton(onClick = { controller.projects.restart(project.id) }) {
                    Text("Restart", color = TextSecondary)
                }
            }
            TextButton(onClick = onToggleLogs) {
                Text(if (expanded) "Hide logs" else "Logs", color = TextSecondary)
            }
            TextButton(onClick = onTerminal) {
                Text("Terminal", color = TextSecondary)
            }
            TextButton(onClick = onEdit) {
                Text("Edit", color = Accent)
            }
            TextButton(onClick = onRemove) {
                Text("Remove", color = Danger)
            }
        }

        if (expanded) {
            Spacer(Modifier.height(8.dp))
            Divider()
            Spacer(Modifier.height(10.dp))
            LogText(logs.takeLast(60), maxLines = 60)
            if (project.isWorker) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Worker output: /root/.avps/logs/${project.slug}.log",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = TextSecondary,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProjectDialog(
    state: ServerState,
    controller: ServerController,
    project: Project?,
    onDismiss: () -> Unit,
) {
    val isEdit = project != null
    val context = LocalContext.current
    var name by remember { mutableStateOf(project?.name.orEmpty()) }
    var storage by remember { mutableStateOf(project?.storage ?: ProjectStorage.INTERNAL) }
    var sharedReady by remember { mutableStateOf(controller.projects.sharedStorageReady()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        sharedReady = controller.projects.sharedStorageReady()
    }
    var runtime by remember { mutableStateOf(project?.runtime ?: ProjectRuntime.PHP) }
    val versions = remember(runtime, project?.id, controller.projects.state.value) {
        val installed = controller.projects.runtimeVersions(runtime)
        if (project != null && runtime == project.runtime &&
            project.version.isNotBlank() && installed.none { it == project.version }
        ) {
            installed + project.version
        } else {
            installed
        }
    }
    var version by remember(runtime, versions) {
        mutableStateOf(
            project?.version?.takeIf { runtime == project.runtime && it.isNotBlank() }
                ?: controller.projects.defaultVersion(runtime).ifBlank { versions.firstOrNull().orEmpty() },
        )
    }
    var mode by remember(runtime) { mutableStateOf(project?.mode ?: defaultMode(runtime)) }
    var port by remember {
        mutableStateOf(
            project?.port?.takeIf { it > 0 }?.toString()
                ?: controller.projects.nextPort().toString(),
        )
    }
    var webRoot by remember(runtime) {
        mutableStateOf(project?.webRoot ?: if (runtime == ProjectRuntime.PHP) "public" else ".")
    }
    var command by remember(runtime) { mutableStateOf(project?.command.orEmpty()) }
    var gitUrl by remember { mutableStateOf(project?.gitUrl.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    val modes = modesFor(runtime)
    val needsVersion = runtime != ProjectRuntime.STATIC && runtime != ProjectRuntime.WORKER
    val canSave = name.isNotBlank() && (!needsVersion || versions.isNotEmpty()) &&
        (isEdit || storage != ProjectStorage.SHARED || sharedReady)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (isEdit) "Edit project" else "New project") },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FieldLabel("Name")
                ProjectField(
                    value = name,
                    onValueChange = { name = it.take(48) },
                    placeholder = "my-laravel-app",
                )

                FieldLabel("Runtime")
                if (isEdit) {
                    Text(
                        "${runtime.label} · ${project?.path.orEmpty()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    Text(
                        "Runtime and folder cannot change. Create a new project for a different runtime.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                } else {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProjectRuntime.entries.forEach { item ->
                            ChoiceChip(
                                label = item.label,
                                selected = runtime == item,
                                onClick = {
                                    runtime = item
                                    mode = defaultMode(item)
                                    version = controller.projects.defaultVersion(item)
                                    webRoot = if (item == ProjectRuntime.PHP) "public" else "."
                                    command = ""
                                    error = null
                                },
                            )
                        }
                    }
                }

                if (isEdit) {
                    FieldLabel("Location")
                    Text(
                        "${project?.storage?.label.orEmpty()} · ${project?.path.orEmpty()}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                    )
                    project?.let {
                        Text(
                            controller.projects.hostPath(it),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                            color = TextSecondary,
                        )
                    }
                } else {
                    FieldLabel("Location")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ProjectStorage.entries.forEach { item ->
                            ChoiceChip(
                                label = item.label,
                                selected = storage == item,
                                onClick = {
                                    storage = item
                                    error = null
                                    if (item == ProjectStorage.SHARED && !sharedReady &&
                                        controller.projects.sharedStorageSupported()
                                    ) {
                                        openAllFilesAccess(context)
                                    }
                                },
                            )
                        }
                    }
                    Text(
                        if (storage == ProjectStorage.SHARED) {
                            "Files live in ${controller.projects.sharedProjectRoot()}/<folder>. " +
                                "Visible to file managers, ADB, and Git clients on the phone."
                        } else {
                            "Files live inside Debian at /root/projects/<folder>."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                    if (storage == ProjectStorage.SHARED &&
                        (runtime == ProjectRuntime.NODE || runtime == ProjectRuntime.PYTHON)
                    ) {
                        Text(
                            "node_modules and .venv are kept in app storage so symlinks work; " +
                                "the rest of the project stays visible on shared storage.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                    if (storage == ProjectStorage.SHARED && !sharedReady) {
                        Text(
                            if (controller.projects.sharedStorageSupported()) {
                                "Allow all-files access so Debian can read and write the shared folder."
                            } else {
                                "Shared project storage needs Android 11 or newer."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Danger,
                        )
                        if (controller.projects.sharedStorageSupported()) {
                            TextButton(onClick = { openAllFilesAccess(context) }) {
                                Text("Allow all-files access", color = Accent)
                            }
                        }
                    }
                }

                if (needsVersion) {
                    FieldLabel("Version")
                    if (versions.isEmpty()) {
                        Text(
                            "No ${runtime.label} version installed. Add one in Services → Runtimes.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Danger,
                        )
                    } else {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            versions.forEach { item ->
                                ChoiceChip(
                                    label = if (item.isBlank()) "System" else item,
                                    selected = version == item,
                                    onClick = {
                                        version = item
                                        error = null
                                    },
                                )
                            }
                        }
                    }
                    if (runtime == ProjectRuntime.PHP && mode == ProjectMode.SITE) {
                        Text(
                            "Site mode uses the default PHP-FPM version; change it in Runtimes.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                        )
                    }
                }

                if (modes.size > 1) {
                    FieldLabel("Process mode")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.forEach { item ->
                            ChoiceChip(
                                label = item.label,
                                selected = mode == item,
                                enabled = item != ProjectMode.PM2 || controller.projects.pm2Available(version),
                                onClick = {
                                    mode = item
                                    error = null
                                },
                            )
                        }
                    }
                    if (mode == ProjectMode.PM2 && !controller.projects.pm2Available(version)) {
                        Text(
                            "PM2 is installed with a Node version from Runtimes. Use Direct for now.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Danger,
                        )
                    }
                }

                if (mode != ProjectMode.SUPERVISOR) {
                    FieldLabel("Port")
                    ProjectField(
                        value = port,
                        onValueChange = { port = it.filter { c -> c.isDigit() }.take(5) },
                        placeholder = "8081",
                        keyboardType = KeyboardType.Number,
                    )
                    Text(
                        "Ports 1024–65535. 8080, 3000, 2222, 3306 and 5432 are reserved. " +
                            "Changing it restarts the project.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }

                if (mode == ProjectMode.SITE) {
                    FieldLabel("Web root")
                    ProjectField(
                        value = webRoot,
                        onValueChange = { webRoot = it },
                        placeholder = if (runtime == ProjectRuntime.PHP) "public" else ".",
                    )
                    Text(
                        if (runtime == ProjectRuntime.PHP) {
                            "Use public for Laravel. The PHP socket is shared with the default PHP version."
                        } else {
                            "Use . for the project root, or a subfolder such as dist."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                } else {
                    FieldLabel("Start command")
                    ProjectField(
                        value = command,
                        onValueChange = { command = it },
                        placeholder = defaultCommand(runtime, mode),
                    )
                    Text(
                        when (runtime) {
                            ProjectRuntime.WORKER ->
                                "Required. Runs under supervisor with restart, process-group stop and log files."
                            ProjectRuntime.PHP ->
                                "Use \$PHP_BIN for the selected PHP version, for example " +
                                    "\"\$PHP_BIN\" artisan serve --host=0.0.0.0 --port={port}."
                            else ->
                                "Supports {port}, {host} and {webroot}. Examples: " +
                                    "npm run dev, pnpm run dev, node server.js, php artisan serve --port={port}."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }

                if (!isEdit) {
                    FieldLabel("Git URL (optional)")
                    ProjectField(
                        value = gitUrl,
                        onValueChange = { gitUrl = it },
                        placeholder = "https://github.com/user/repo.git",
                    )
                    Text(
                        "When set, the app clones into the selected project folder instead of writing a starter app.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                    )
                }

                error?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Danger)
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave && controller.projects.busy.value == null,
                onClick = {
                    val failure = if (project == null) {
                        controller.projects.create(
                            name = name,
                            runtime = runtime,
                            version = version,
                            mode = mode,
                            port = port.toIntOrNull() ?: 0,
                            webRoot = webRoot,
                            command = command,
                            gitUrl = gitUrl,
                            storage = storage,
                        )
                    } else {
                        controller.projects.update(
                            id = project.id,
                            name = name,
                            version = version,
                            mode = mode,
                            port = port.toIntOrNull() ?: 0,
                            webRoot = webRoot,
                            command = command,
                        )
                    }
                    if (failure == null) onDismiss() else error = failure
                },
            ) {
                Text(if (isEdit) "Save" else "Create", color = Accent)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary)
            }
        },
        containerColor = SurfaceRaised,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
    )
}

@Composable
private fun FieldLabel(text: String) {
    Text(text.uppercase(), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
}

@Composable
private fun ProjectField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        singleLine = true,
        placeholder = { Text(placeholder, color = TextSecondary.copy(alpha = 0.7f)) },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Accent,
            unfocusedBorderColor = Line,
            focusedContainerColor = Surface,
            unfocusedContainerColor = Surface,
            cursorColor = Accent,
        ),
    )
}

@Composable
private fun ChoiceChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Text(
        label,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Accent else Surface)
            .border(1.dp, if (selected) Accent else Line, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        style = MaterialTheme.typography.labelSmall,
        color = when {
            !enabled -> TextSecondary.copy(alpha = 0.45f)
            selected -> com.karuhundeveloper.androidvps.ui.theme.AccentInk
            else -> TextPrimary
        },
    )
}

private fun projectStatus(project: Project, state: ServerState): SvcStatus {
    if (!project.enabled) return SvcStatus.STOPPED
    return when (project.mode) {
        ProjectMode.SITE -> state.services.firstOrNull { it.id == state.webServer }?.status ?: SvcStatus.STOPPED
        ProjectMode.SUPERVISOR -> state.services.firstOrNull { it.id == "supervisord" }?.status ?: SvcStatus.STOPPED
        else -> state.services.firstOrNull { it.id == project.serviceId }?.status ?: SvcStatus.STOPPED
    }
}

private fun modesFor(runtime: ProjectRuntime): List<ProjectMode> = when (runtime) {
    ProjectRuntime.PHP -> listOf(ProjectMode.SITE, ProjectMode.DIRECT)
    ProjectRuntime.STATIC -> listOf(ProjectMode.SITE)
    ProjectRuntime.NODE -> listOf(ProjectMode.DIRECT, ProjectMode.PM2)
    ProjectRuntime.PYTHON, ProjectRuntime.GO -> listOf(ProjectMode.DIRECT)
    ProjectRuntime.WORKER -> listOf(ProjectMode.SUPERVISOR)
}

private fun defaultMode(runtime: ProjectRuntime): ProjectMode = when (runtime) {
    ProjectRuntime.PHP, ProjectRuntime.STATIC -> ProjectMode.SITE
    ProjectRuntime.NODE, ProjectRuntime.PYTHON, ProjectRuntime.GO -> ProjectMode.DIRECT
    ProjectRuntime.WORKER -> ProjectMode.SUPERVISOR
}

private fun defaultCommand(runtime: ProjectRuntime, mode: ProjectMode): String = when (runtime) {
    ProjectRuntime.NODE -> "node server.js"
    ProjectRuntime.PYTHON -> "python3 app.py"
    ProjectRuntime.GO -> "go run ."
    ProjectRuntime.PHP ->
        if (mode == ProjectMode.DIRECT) "\"\$PHP_BIN\" -S 0.0.0.0:{port} -t {webroot}" else ""
    ProjectRuntime.WORKER, ProjectRuntime.STATIC -> ""
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

private fun openAllFilesAccess(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
