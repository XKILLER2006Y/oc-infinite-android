package ai.ocinfinity.mobile.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.ImageUtil
import ai.ocinfinity.mobile.R
import ai.ocinfinity.mobile.UiState
import ai.ocinfinity.mobile.orEmpty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun ChatScreen(vm: AppViewModel) {
    val ui = vm.ui
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var input by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }

    // A failed send hands its text and attachments back instead of losing them.
    LaunchedEffect(ui.draft) {
        val draft = ui.draft ?: return@LaunchedEffect
        input = if (input.isBlank()) draft.text else input + "\n" + draft.text
        attachments = attachments + draft.files
        vm.consumeDraft()
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val file = withContext(Dispatchers.IO) { ImageUtil.toPromptFile(context, uri) }
                if (file == null) vm.toast("Could not read that image") else attachments = attachments + file
            }
        }
    }

    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!spoken.isNullOrBlank()) {
                input = if (input.isBlank()) spoken else "$input $spoken"
            }
        }
    }

    // Follow the tail only while the reader is at it. Reading canScrollForward
    // inside the effect is wrong: new content itself makes the list scrollable,
    // so the first streamed token would stop the follow for good.
    var following by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling) following = !listState.canScrollForward
        }
    }

    // Headers are items too; follow and jump targets must include them.
    val headerCount = (if (ui.chatLoading) 1 else 0) + (if (ui.loadingOlder) 1 else 0)
    val tailLength = ui.messages.lastOrNull()?.copyText?.length ?: 0
    val bottomIndex = headerCount + ui.messages.size + ui.pending.size + (if (ui.busy) 1 else 0)

    var anchorIndex by remember { mutableStateOf(0) }
    var anchorOffset by remember { mutableStateOf(0) }

    LaunchedEffect(ui.messages.size, tailLength, ui.pending.size, ui.busy, headerCount) {
        if (ui.messages.isNotEmpty() && following) {
            listState.scrollToItem(bottomIndex)
        }
    }

    // At the top of a long transcript, pull the previous page. The anchor is
    // captured before the request so the list does not jump when history is
    // prepended.
    LaunchedEffect(listState.canScrollBackward, ui.hasOlder, ui.loadingOlder, ui.messages.size) {
        if (ui.hasOlder && !ui.loadingOlder && ui.messages.isNotEmpty() && !listState.canScrollBackward) {
            anchorIndex = listState.firstVisibleItemIndex
            anchorOffset = listState.firstVisibleItemScrollOffset
            vm.loadOlder()
        }
    }

    LaunchedEffect(ui.prependGeneration) {
        if (ui.prependGeneration > 0 && ui.prepended > 0) {
            runCatching { listState.scrollToItem(anchorIndex + ui.prepended, anchorOffset) }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .imePadding(),
    ) {
        ChatTopBar(
            ui = ui,
            onBack = { vm.closeSession() },
            onModel = { vm.openModelSheet() },
            onAgent = { vm.openAgentSheet() },
            onInfinite = { vm.openInfinite() },
            onTerminal = { vm.openTerminal() },
            onRefresh = { vm.refreshChat() },
            onDelete = { confirmDelete = true },
        )

        Hairline()

        ui.chatError?.let { error ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = error,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = "RETRY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier
                        .clickable { vm.refreshChat() }
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (ui.messages.isEmpty() && ui.pending.isEmpty() && !ui.chatLoading) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    EmptyState(
                        glyph = ">_",
                        title = "Fresh session",
                        body = "Ask for a change, a review, or a build. The agent runs on your device; this screen only drives it.",
                    )
                    Column(
                        modifier = Modifier.padding(horizontal = 30.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Starter("Summarize this project") { input = "Summarize this project" }
                        Starter("What changed today?") { input = "What changed today?" }
                        Starter("Run the tests and report failures") { input = "Run the tests and report failures" }
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (ui.chatLoading) item { LoadingRow("loading conversation") }
                    if (ui.loadingOlder) item(key = "older-loading") { LoadingRow("loading older messages") }
                    items(ui.messages, key = { it.id }) { message ->
                        MessageItem(
                            message = message,
                            streaming = ui.busy,
                        )
                    }
                    items(ui.pending, key = { it.id }) { pending ->
                        PendingItem(pending.text, pending.attachments)
                    }
                    if (ui.busy) item { TypingRow() }
                    item { Spacer(Modifier.height(2.dp)) }
                }
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = !following && ui.messages.isNotEmpty(),
                enter = fadeIn() + scaleIn(initialScale = 0.9f),
                exit = fadeOut() + scaleOut(targetScale = 0.9f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                        .clickable {
                            following = true
                            scope.launch { listState.animateScrollToItem(bottomIndex) }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("↓", color = MaterialTheme.colorScheme.primary, fontSize = 16.sp)
                }
            }
        }

        ui.permissions.firstOrNull()?.let { permission ->
            PermissionCard(
                permission = permission,
                onReply = { decision ->
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    vm.replyPermission(permission, decision)
                },
                busy = ui.permissionBusy == permission.id,
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        Composer(
            ui = ui,
            input = input,
            onInput = { input = it },
            attachments = attachments,
            onRemoveAttachment = { index -> attachments = attachments.filterIndexed { i, _ -> i != index } },
            onAttach = { imagePicker.launch("image/*") },
            onMic = {
                val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak your prompt")
                }
                runCatching { voiceLauncher.launch(intent) }
                    .onFailure { vm.toast("No voice input available on this device") }
            },
            onSend = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.send(input.trim(), attachments)
                input = ""
                attachments = emptyList()
            },
            onStop = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                vm.stop()
            },
            onModel = { vm.openModelSheet() },
            onAgent = { vm.openAgentSheet() },
        )
    }

    if (confirmDelete) {
        val session = ui.session
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete session?") },
            text = { Text("“${session?.title ?: "This session"}” is removed from the server.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    session?.let {
                        vm.deleteSession(it)
                        vm.closeSession()
                    }
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ChatTopBar(
    ui: UiState,
    onBack: () -> Unit,
    onModel: () -> Unit,
    onAgent: () -> Unit,
    onInfinite: () -> Unit,
    onTerminal: () -> Unit,
    onRefresh: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.Filled.ArrowBack, contentDescription = "Back")
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = ui.session?.title ?: "Session",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(active = ui.busy, pulsing = ui.busy)
                Spacer(Modifier.width(7.dp))
                Text(
                    text = when {
                        ui.busy -> "working"
                        ui.session?.projectName?.isNotBlank() == true -> ui.session.projectName
                        else -> "idle"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = onInfinite) {
            Text(
                text = "∞",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        IconButton(
            onClick = onTerminal,
            modifier = Modifier.semantics { contentDescription = "Terminal" },
        ) {
            Text(
                text = ">_",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = "More")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("Switch model") }, onClick = {
                    menu = false
                    onModel()
                })
                DropdownMenuItem(text = { Text("Switch agent") }, onClick = {
                    menu = false
                    onAgent()
                })
                DropdownMenuItem(text = { Text("Terminal") }, onClick = {
                    menu = false
                    onTerminal()
                })
                DropdownMenuItem(text = { Text("Refresh") }, onClick = {
                    menu = false
                    onRefresh()
                })
                DropdownMenuItem(
                    text = { Text("Delete session", color = MaterialTheme.colorScheme.error) },
                    onClick = {
                        menu = false
                        onDelete()
                    },
                )
            }
        }
    }
}

@Composable
private fun TypingRow() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusDot(active = true, pulsing = true)
        Spacer(Modifier.width(9.dp))
        Text(
            text = "agent is working",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PendingItem(text: String, attachments: Int) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Column(
            modifier = Modifier
                .widthIn(max = 340.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.End,
        ) {
            if (text.isNotBlank()) {
                Text(text = text, style = MaterialTheme.typography.bodyMedium)
            }
            Text(
                text = if (attachments > 0) {
                    "sending · $attachments attachment${if (attachments == 1) "" else "s"}"
                } else {
                    "sending"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun Composer(
    ui: UiState,
    input: String,
    onInput: (String) -> Unit,
    attachments: List<JSONObject>,
    onRemoveAttachment: (Int) -> Unit,
    onAttach: () -> Unit,
    onMic: () -> Unit,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onModel: () -> Unit,
    onAgent: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (attachments.isNotEmpty()) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                attachments.forEachIndexed { index, file ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(9.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(9.dp))
                            .clickable { onRemoveAttachment(index) }
                            .padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = file.orEmpty("name").take(16),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 10.sp,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("×", color = MaterialTheme.colorScheme.error, fontSize = 11.sp)
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(24.dp))
                .padding(horizontal = 8.dp, vertical = 8.dp),
        ) {
            OutlinedTextField(
                value = input,
                onValueChange = onInput,
                placeholder = { Text("Message the agent…", fontSize = 15.sp) },
                maxLines = 7,
                minLines = 1,
                shape = RoundedCornerShape(18.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(
                    onSend = {
                        if (input.isNotBlank() || attachments.isNotEmpty()) onSend()
                    },
                ),
                colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    disabledBorderColor = Color.Transparent,
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    cursorColor = MaterialTheme.colorScheme.primary,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onAttach) {
                    Icon(
                        painter = painterResource(R.drawable.ic_attach),
                        contentDescription = "Attach image",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                IconButton(onClick = onMic) {
                    Icon(
                        painter = painterResource(R.drawable.ic_mic),
                        contentDescription = "Voice input",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Chip(
                    label = (ui.session?.agentID ?: "agent").take(12),
                    modifier = Modifier.widthIn(max = 96.dp),
                    tone = MaterialTheme.colorScheme.secondary,
                    onClick = onAgent,
                )
                Spacer(Modifier.width(6.dp))
                Chip(
                    label = (ui.session?.modelID ?: "model").substringAfter('/').take(14),
                    modifier = Modifier.widthIn(max = 116.dp),
                    onClick = onModel,
                )
                Spacer(Modifier.weight(1f))
                SendButton(
                    busy = ui.busy || ui.sending,
                    enabled = input.isNotBlank() || attachments.isNotEmpty(),
                    onSend = onSend,
                    onStop = onStop,
                )
            }
        }
    }
}

@Composable
private fun SendButton(busy: Boolean, enabled: Boolean, onSend: () -> Unit, onStop: () -> Unit) {
    val active = busy || enabled
    val fill = when {
        busy -> Brush.horizontalGradient(
            listOf(
                MaterialTheme.colorScheme.error.copy(alpha = 0.2f),
                MaterialTheme.colorScheme.error.copy(alpha = 0.12f),
            ),
        )
        enabled -> Brush.horizontalGradient(
            listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.secondary),
        )
        else -> Brush.horizontalGradient(
            listOf(
                MaterialTheme.colorScheme.surfaceContainerHigh,
                MaterialTheme.colorScheme.surfaceContainerHigh,
            ),
        )
    }
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(fill)
            .clickable(enabled = active) { if (busy) onStop() else onSend() },
        contentAlignment = Alignment.Center,
    ) {
        if (busy) {
            Icon(
                painter = painterResource(R.drawable.ic_stop),
                contentDescription = "Stop",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(15.dp),
            )
        } else {
            Icon(
                painter = painterResource(R.drawable.ic_send),
                contentDescription = "Send",
                tint = if (enabled) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
private fun Starter(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = "\u2192",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
