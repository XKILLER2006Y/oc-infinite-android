package ai.ocinfinity.mobile.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.ImageUtil
import ai.ocinfinity.mobile.R
import ai.ocinfinity.mobile.UiState
import ai.ocinfinity.mobile.orEmpty
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@Composable
fun ChatScreen(vm: AppViewModel) {
    val ui = vm.ui
    val listState = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var attachments by remember { mutableStateOf<List<JSONObject>>(emptyList()) }
    var confirmDelete by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scope.launch {
                val file = withContext(Dispatchers.IO) { ImageUtil.toPromptFile(context, uri) }
                if (file == null) {
                    vm.toast("Could not read that image")
                } else {
                    attachments = attachments + file
                }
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

    LaunchedEffect(ui.messages.size, ui.messages.lastOrNull()?.parts?.size) {
        if (ui.messages.isNotEmpty()) {
            listState.animateScrollToItem(ui.messages.lastIndex)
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
            onRefresh = { vm.refreshChat() },
            onDelete = { confirmDelete = true },
        )

        ui.chatError?.let { error ->
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp),
                )
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            if (ui.messages.isEmpty() && !ui.chatLoading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyState(
                        title = "Fresh session",
                        body = "Ask for a change, a review, or a build. The agent runs on your server, not on this phone.",
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (ui.chatLoading) {
                        item { LoadingRow("loading conversation") }
                    }
                    items(ui.messages, key = { it.id }) { message ->
                        MessageItem(message)
                    }
                    if (ui.busy) {
                        item { TypingRow() }
                    }
                }
            }
        }

        ui.permissions.firstOrNull()?.let { permission ->
            PermissionBanner(
                action = permission.action,
                resources = permission.resources,
                message = permission.message,
                onAllowOnce = { vm.replyPermission(permission, "once") },
                onAllowAlways = { vm.replyPermission(permission, "always") },
                onReject = { vm.replyPermission(permission, "reject") },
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
                vm.send(input.trim(), attachments)
                input = ""
                attachments = emptyList()
            },
            onStop = { vm.stop() },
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
                StatusDot(
                    active = ui.busy,
                    color = if (ui.busy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = when {
                        ui.busy -> "working"
                        ui.session?.projectName?.isNotBlank() == true -> ui.session.projectName
                        else -> "idle"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 10.sp,
                )
            }
        }
        Pill(
            text = (ui.session?.modelID ?: "model").substringAfter('/').take(18),
            onClick = onModel,
        )
        IconButton(onClick = onInfinite) {
            Text(
                text = "∞",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 19.sp,
                color = MaterialTheme.colorScheme.primary,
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
                DropdownMenuItem(text = { Text("Refresh") }, onClick = {
                    menu = false
                    onRefresh()
                })
                DropdownMenuItem(text = { Text("Delete session", color = MaterialTheme.colorScheme.error) }, onClick = {
                    menu = false
                    onDelete()
                })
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
        Box(
            modifier = Modifier
                .size(6.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "agent is working",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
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
    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (attachments.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(bottom = 6.dp),
                ) {
                    attachments.forEachIndexed { index, file ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.clickable { onRemoveAttachment(index) },
                        ) {
                            Text(
                                text = "🖼 ${file.orEmpty("name").take(14)} ×",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainer,
                shape = RoundedCornerShape(24.dp),
                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(horizontal = 6.dp, vertical = 6.dp)) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = onInput,
                        placeholder = { Text("Message the agent…", fontSize = 14.sp) },
                        maxLines = 6,
                        minLines = 1,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = onAttach) {
                            Icon(
                                painter = painterResource(R.drawable.ic_attach),
                                contentDescription = "Attach image",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(onClick = onMic) {
                            Icon(
                                painter = painterResource(R.drawable.ic_mic),
                                contentDescription = "Voice input",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Pill(
                            text = (ui.session?.agentID ?: "agent").take(14),
                            tone = MaterialTheme.colorScheme.secondary,
                            onClick = onAgent,
                        )
                        Spacer(Modifier.width(6.dp))
                        Pill(
                            text = (ui.session?.modelID ?: "model").substringAfter('/').take(16),
                            onClick = onModel,
                        )
                        Spacer(Modifier.weight(1f))
                        if (ui.busy || ui.sending) {
                            Surface(
                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clickable { onStop() },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_stop),
                                        contentDescription = "Stop",
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        } else {
                            Surface(
                                color = if (input.isBlank() && attachments.isEmpty()) {
                                    MaterialTheme.colorScheme.surfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clickable(enabled = input.isNotBlank() || attachments.isNotEmpty()) { onSend() },
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_send),
                                        contentDescription = "Send",
                                        tint = if (input.isBlank() && attachments.isEmpty()) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onPrimary
                                        },
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
