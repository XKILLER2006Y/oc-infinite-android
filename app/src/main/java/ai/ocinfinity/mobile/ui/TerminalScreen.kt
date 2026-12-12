package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.UiState

/**
 * A real shell on the phone. The engine owns the PTY; this screen is the glass
 * and the keyboard. Text is rendered line-first rather than as a full terminal
 * emulator, which keeps command output readable and honest about what it is.
 */
@Composable
fun TerminalScreen(vm: AppViewModel) {
    val ui = vm.ui
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    var input by remember { mutableStateOf("") }

    LaunchedEffect(ui.terminalText) {
        if (ui.terminalText.isNotEmpty()) {
            // Wait one frame so maxValue reflects the new text.
            withFrameNanos { }
            scroll.scrollTo(scroll.maxValue)
        }
    }
    LaunchedEffect(ui.terminalOpen) {
        if (ui.terminalOpen) withFrameNanos { runCatching { focus.requestFocus() } }
    }

    fun submit() {
        val line = input
        input = ""
        vm.terminalSend(line + "\r")
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 2.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.closeTerminal() }) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "Close terminal")
            }
            Column(Modifier.weight(1f)) {
                Text("Terminal", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = when {
                        ui.terminalError != null -> ui.terminalError
                        ui.terminalConnected -> "shell · ${ui.workdir.ifBlank { "app workspace" }}"
                        else -> "connecting"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ui.terminalError != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                )
            }
            TextButton(onClick = { vm.terminalClear() }) { Text("Clear") }
            TextButton(onClick = { vm.terminalInterrupt() }) { Text("Ctrl-C") }
        }

        Hairline()

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = ui.terminalText.ifEmpty {
                    if (ui.terminalConnected) "Type a command and press send." else "Opening a shell…"
                },
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(scroll),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }

        Hairline()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = { input = it },
                modifier = Modifier
                    .weight(1f)
                    .focusRequester(focus),
                placeholder = { Text("command", fontSize = 13.sp) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 13.sp,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { submit() }),
                shape = RoundedCornerShape(14.dp),
            )
            TextButton(onClick = { vm.terminalSend("\t") }) { Text("Tab") }
            TextButton(onClick = { submit() }, enabled = ui.terminalConnected) { Text("Send") }
        }
    }
}
