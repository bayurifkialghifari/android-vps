package com.karuhundeveloper.androidvps.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.KeyboardHide
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.karuhundeveloper.androidvps.core.Project
import com.karuhundeveloper.androidvps.core.Rootfs
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.core.TerminalSession
import com.karuhundeveloper.androidvps.ui.KeyCap
import com.karuhundeveloper.androidvps.ui.TerminalText
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.Surface
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

private val TerminalBackground = Color(0xFF07080A)

@Composable
fun TerminalScreen(controller: ServerController) {
    TerminalPane(
        controller = controller,
        session = controller.terminal,
        title = "Terminal",
        subtitle = "Debian · bash",
    )
}

/**
 * A shell that starts in the project folder with the project's runtime environment, so
 * `npm install`, `python3 -m venv`, and interactive token prompts run against the same
 * files and tools as the supervised process.
 */
@Composable
fun ProjectTerminalScreen(
    controller: ServerController,
    project: Project,
    onClose: () -> Unit,
) {
    val session = remember(project.id, project.name) { controller.projectTerminal(project) }
    fun close() {
        session.close()
        controller.closeProjectTerminal(project.id)
        onClose()
    }
    BackHandler { close() }
    TerminalPane(
        controller = controller,
        session = session,
        title = project.name,
        subtitle = "Project terminal · ${project.path}",
        onClose = { close() },
    )
}

@Composable
private fun TerminalPane(
    controller: ServerController,
    session: TerminalSession,
    title: String,
    subtitle: String,
    onClose: (() -> Unit)? = null,
) {
    val state by controller.state.collectAsStateWithLifecycle()
    val lines by session.lines.collectAsStateWithLifecycle()
    val running by session.running.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var input by rememberSaveable { mutableStateOf("") }
    var fontSize by remember { mutableStateOf(controller.settings.terminalFontSize) }
    var followOutput by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val bringIntoView = remember { BringIntoViewRequester() }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.phase is Rootfs.Phase.Ready) {
        if (state.phase is Rootfs.Phase.Ready) session.ensureStarted()
    }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) {
                val info = listState.layoutInfo
                if (info.visibleItemsInfo.isNotEmpty()) {
                    val last = info.visibleItemsInfo.lastOrNull()?.index ?: -1
                    followOutput = last >= info.totalItemsCount - 3
                }
            }
        }
    }
    LaunchedEffect(lines.size) {
        if (followOutput && lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    fun focusInput() {
        focusRequester.requestFocus()
        keyboard?.show()
    }

    fun key(raw: String) {
        session.sendRaw(raw)
        focusInput()
    }

    fun send() {
        session.sendLine(input)
        input = ""
        focusInput()
    }

    fun changeFont(delta: Int) {
        fontSize = (fontSize + delta).coerceIn(9, 22)
        controller.settings.terminalFontSize = fontSize
    }

    fun copyTranscript() {
        val text = session.transcript()
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("AndroidVPS terminal", text))
        Toast.makeText(context, "Transcript copied", Toast.LENGTH_SHORT).show()
    }

    fun pasteClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        input += clip.getItemAt(0).coerceToText(context).toString()
        focusInput()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Text(
                    if (running) "$subtitle · ${fontSize}sp" else "Shell is not running",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (running) Accent else TextSecondary,
                )
            }
            IconButton(onClick = { copyTranscript() }) {
                Icon(Icons.Outlined.ContentCopy, contentDescription = "Copy transcript", tint = TextSecondary)
            }
            IconButton(onClick = { keyboard?.hide() }) {
                Icon(Icons.Outlined.KeyboardHide, contentDescription = "Hide keyboard", tint = TextSecondary)
            }
            IconButton(onClick = { session.restart() }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Restart shell", tint = TextSecondary)
            }
            if (onClose != null) {
                IconButton(onClick = onClose) {
                    Icon(Icons.Outlined.Close, contentDescription = "Close terminal", tint = TextSecondary)
                }
            }
        }

        SelectionContainer(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(TerminalBackground)
                .padding(12.dp),
        ) {
            LazyColumn(state = listState) {
                itemsIndexed(lines) { _, line ->
                    TerminalText(line, fontSize = fontSize.sp)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KeyCap("Ctrl C") { key("\u0003") }
            KeyCap("Ctrl D") { key("\u0004") }
            KeyCap("Ctrl Z") { key("\u001a") }
            KeyCap("Ctrl L") { key("\u000c") }
            KeyCap("Tab") { key("\t") }
            KeyCap("Esc") { key("\u001b") }
            KeyCap("←") { key("\u001b[D") }
            KeyCap("↑") { key("\u001b[A") }
            KeyCap("↓") { key("\u001b[B") }
            KeyCap("→") { key("\u001b[C") }
            KeyCap("Home") { key("\u001b[H") }
            KeyCap("End") { key("\u001b[F") }
            KeyCap("PgUp") { key("\u001b[5~") }
            KeyCap("PgDn") { key("\u001b[6~") }
            KeyCap("Paste") { pasteClipboard() }
            KeyCap("A-") { changeFont(-1) }
            KeyCap("A+") { changeFont(1) }
            KeyCap("Clear") { session.clear() }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focusRequester)
                    .bringIntoViewRequester(bringIntoView)
                    .onFocusChanged {
                        if (it.isFocused) {
                            scope.launch { bringIntoView.bringIntoView() }
                        }
                    },
                placeholder = { Text("Type a command", color = TextSecondary) },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = FontFamily.Monospace,
                    color = TextPrimary,
                ),
                keyboardOptions = KeyboardOptions(
                    imeAction = ImeAction.Send,
                    keyboardType = KeyboardType.Ascii,
                    capitalization = KeyboardCapitalization.None,
                ),
                keyboardActions = KeyboardActions(onSend = { send() }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Accent,
                    unfocusedBorderColor = Line,
                    focusedContainerColor = Surface,
                    unfocusedContainerColor = Surface,
                    cursorColor = Accent,
                ),
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(
                onClick = { send() },
                modifier = Modifier.size(48.dp),
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Accent,
                    contentColor = AccentInk,
                ),
            ) {
                Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send", modifier = Modifier.size(20.dp))
            }
        }
    }
}
