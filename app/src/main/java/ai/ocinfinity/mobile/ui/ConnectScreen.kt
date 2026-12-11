package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.EngineManager
import ai.ocinfinity.mobile.EngineStatus
import ai.ocinfinity.mobile.ServerConfig
import ai.ocinfinity.mobile.UiState

@Composable
fun ConnectScreen(vm: AppViewModel) {
    val ui = vm.ui
    var address by remember { mutableStateOf(ui.config?.baseUrl ?: "127.0.0.1:4096") }
    var token by remember { mutableStateOf(ui.config?.token ?: "") }
    var showToken by remember { mutableStateOf(false) }
    var pairing by remember { mutableStateOf(false) }
    var pairingLink by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 22.dp, vertical = 28.dp),
    ) {
        Spacer(Modifier.height(28.dp))
        BrandMark()
        Spacer(Modifier.height(18.dp))
        Text(
            text = "OpenCode Infinite",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
        )
        Text(
            text = "Your agent, on your phone. Start the engine here and the whole thing runs offline, or point it at a machine you already use.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        Spacer(Modifier.height(22.dp))
        LocalEngineCard(vm, ui, engineStarter(vm))
        Spacer(Modifier.height(22.dp))
        SectionLabel("or connect to another machine")
        Spacer(Modifier.height(10.dp))

        if (!pairing) {
            OutlinedTextField(
                value = address,
                onValueChange = {
                    address = it
                    vm.clearConnectError()
                },
                label = { Text("Server address") },
                placeholder = { Text("192.168.1.20:4096") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = token,
                onValueChange = {
                    token = it
                    vm.clearConnectError()
                },
                label = { Text("Access token (optional)") },
                placeholder = { Text("password from `opencode service get password`") },
                singleLine = true,
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                trailingIcon = {
                    Text(
                        text = if (showToken) "hide" else "show",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .clickable { showToken = !showToken }
                            .padding(8.dp),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            )
        } else {
            OutlinedTextField(
                value = pairingLink,
                onValueChange = {
                    pairingLink = it
                    vm.clearConnectError()
                },
                label = { Text("Pairing link or code") },
                placeholder = { Text("http://192.168.1.20:4096/auth/connect/CODE") },
                minLines = 2,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "On the desktop run `opencode pair` or open Settings → Pair device, then paste the link it shows. Codes expire in 5 minutes.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp),
                fontSize = 12.sp,
            )
        }

        ui.connectError?.let { error ->
            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = RoundedCornerShape(14.dp),
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp),
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        Button(
            onClick = {
                if (pairing) {
                    vm.pair(pairingLink)
                } else {
                    vm.connect(
                        ServerConfig(
                            id = address.ifBlank { "server" },
                            label = address.ifBlank { "server" },
                            baseUrl = address,
                            token = token.trim(),
                        ),
                    )
                }
            },
            enabled = !ui.connecting,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp),
            shape = RoundedCornerShape(16.dp),
        ) {
            if (ui.connecting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
                Spacer(Modifier.width(10.dp))
            }
            Text(
                text = if (pairing) "Pair and connect" else "Connect",
                fontWeight = FontWeight.SemiBold,
            )
        }

        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton(onClick = {
                pairing = !pairing
                vm.clearConnectError()
            }) {
                Text(if (pairing) "Use address and token" else "Pair with a code")
            }
            TextButton(onClick = { vm.openHelp() }) {
                Text("How to connect")
            }
        }

        if (ui.servers.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            SectionLabel("saved servers")
            Spacer(Modifier.height(8.dp))
            ui.servers.forEach { server ->
                SavedServerRow(server, ui, onPick = { vm.switchServer(server.id) }, onDelete = { vm.deleteServer(server.id) })
                Spacer(Modifier.height(8.dp))
            }
        }

        Spacer(Modifier.height(24.dp))
        Text(
            text = "Nothing leaves your devices. The app talks to the OpenCode server you point it at, with the token you give it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
        )
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LocalEngineCard(vm: AppViewModel, ui: UiState, onStart: () -> Unit) {
    val engine = ui.engine
    val tone = when (engine.status) {
        EngineStatus.Running -> MaterialTheme.colorScheme.primary
        EngineStatus.Starting -> MaterialTheme.colorScheme.secondary
        EngineStatus.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(9.dp).background(tone, CircleShape))
                Spacer(Modifier.width(9.dp))
                Text(
                    text = "Engine on this phone",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    text = when (engine.status) {
                        EngineStatus.Running -> "running"
                        EngineStatus.Starting -> "starting"
                        EngineStatus.NotInstalled -> "needs Termux"
                        EngineStatus.Error -> "error"
                        else -> "stopped"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = tone,
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Runs the OpenCode Infinite server on 127.0.0.1:${EngineManager.PORT}. No laptop, no cable.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(12.dp))
            when (engine.status) {
                EngineStatus.Running -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.connectLocal() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("Connect") }
                        OutlinedButton(
                            onClick = { vm.openEngineSheet() },
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("Manage") }
                    }
                }

                EngineStatus.Starting -> LoadingRow("starting the engine")

                EngineStatus.NotInstalled -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { vm.installTermux() },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("Get Termux") }
                        OutlinedButton(
                            onClick = { vm.openEngineSheet() },
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("Details") }
                    }
                }

                else -> {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onStart,
                            shape = RoundedCornerShape(14.dp),
                            enabled = !engine.busy,
                            modifier = Modifier.weight(1f),
                        ) { Text(if (engine.busy) "Starting…" else "Start engine") }
                        OutlinedButton(
                            onClick = { vm.openEngineSheet() },
                            shape = RoundedCornerShape(14.dp),
                        ) { Text("Details") }
                    }
                }
            }
            engine.detail?.let {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                )
            }
        }
    }
}

@Composable
private fun BrandMark() {
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary
    Box(
        modifier = Modifier
            .size(64.dp)
            .background(
                Brush.linearGradient(listOf(primary.copy(alpha = 0.22f), secondary.copy(alpha = 0.12f))),
                RoundedCornerShape(20.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "∞",
            fontSize = 34.sp,
            fontWeight = FontWeight.Bold,
            color = primary,
            fontFamily = FontFamily.Monospace,
        )
    }
}

@Composable
private fun SavedServerRow(
    server: ServerConfig,
    ui: UiState,
    onPick: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = ui.config?.id == server.id
    Surface(
        color = if (active) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f) else MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(active = true, color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = server.label.ifBlank { server.baseUrl },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = server.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onDelete, colors = ButtonDefaults.textButtonColors(
                contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            )) {
                Text("remove", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}
