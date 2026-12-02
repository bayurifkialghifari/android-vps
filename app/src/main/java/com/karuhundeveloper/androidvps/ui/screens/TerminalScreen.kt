package com.karuhundeveloper.androidvps.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.karuhundeveloper.androidvps.core.Rootfs
import com.karuhundeveloper.androidvps.core.ServerController
import com.karuhundeveloper.androidvps.ui.KeyCap
import com.karuhundeveloper.androidvps.ui.TerminalText
import com.karuhundeveloper.androidvps.ui.theme.Accent
import com.karuhundeveloper.androidvps.ui.theme.AccentInk
import com.karuhundeveloper.androidvps.ui.theme.Line
import com.karuhundeveloper.androidvps.ui.theme.Surface
import com.karuhundeveloper.androidvps.ui.theme.TextPrimary
import com.karuhundeveloper.androidvps.ui.theme.TextSecondary
import kotlinx.coroutines.launch

private val TerminalBackground = Color(0xFF07080A)

@Composable
fun TerminalScreen(controller: ServerController) {
    val state by controller.state.collectAsStateWithLifecycle()
    val lines by controller.terminal.lines.collectAsStateWithLifecycle()
    val running by controller.terminal.running.collectAsStateWithLifecycle()
    var input by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()
    val bringIntoView = remember { BringIntoViewRequester() }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(state.phase is Rootfs.Phase.Ready) {
        if (state.phase is Rootfs.Phase.Ready) controller.terminal.ensureStarted()
    }
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.scrollToItem(lines.lastIndex)
    }

    fun send() {
        controller.terminal.sendLine(input)
        input = ""
        focusRequester.requestFocus()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("Terminal", style = MaterialTheme.typography.headlineSmall, color = TextPrimary)
                Text(
                    if (running) "Debian · bash" else "Shell is not running",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (running) Accent else TextSecondary,
                )
            }
            IconButton(onClick = { controller.terminal.restart() }) {
                Icon(Icons.Outlined.Refresh, contentDescription = "Restart shell", tint = TextSecondary)
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(TerminalBackground)
                .padding(12.dp),
        ) {
            itemsIndexed(lines) { _, line ->
                TerminalText(line)
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KeyCap("Ctrl C") { controller.terminal.sendRaw("\u0003") }
            KeyCap("Tab") { controller.terminal.sendRaw("\t") }
            KeyCap("Esc") { controller.terminal.sendRaw("\u001b") }
            KeyCap("↑") { controller.terminal.sendRaw("\u001b[A") }
            KeyCap("↓") { controller.terminal.sendRaw("\u001b[B") }
            KeyCap("←") { controller.terminal.sendRaw("\u001b[D") }
            KeyCap("→") { controller.terminal.sendRaw("\u001b[C") }
            KeyCap("Clear") { controller.terminal.clear() }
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
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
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
