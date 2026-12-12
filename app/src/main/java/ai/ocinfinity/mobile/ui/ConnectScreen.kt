package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.Api
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.EngineManager
import ai.ocinfinity.mobile.EngineStatus
import ai.ocinfinity.mobile.PairingOffer
import ai.ocinfinity.mobile.ServerConfig
import ai.ocinfinity.mobile.UiState

@Composable
fun ConnectScreen(vm: AppViewModel) {
    val ui = vm.ui
    var mode by remember { mutableStateOf(0) }
    var address by remember { mutableStateOf(ui.config?.baseUrl ?: "127.0.0.1:4096") }
    var token by remember { mutableStateOf(ui.config?.token ?: "") }
    var pairingLink by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ServerConfig?>(null) }
    val context = LocalContext.current
    val version = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
    }

    OcBackdrop {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 22.dp),
        ) {
            Spacer(Modifier.height(22.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                BrandTile(size = 44)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "OPENCODE INFINITE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        letterSpacing = 1.6.sp,
                    )
                    Text(
                        text = "mobile",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Chip(label = if (version.isBlank()) "mobile" else "v$version")
            }

            Spacer(Modifier.height(40.dp))

            Text(
                text = "Your agent.",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "On your phone.",
                style = MaterialTheme.typography.displayMedium,
                color = MaterialTheme.colorScheme.primary,
            )

            Spacer(Modifier.height(14.dp))

            Text(
                text = "The full engine runs here. Start it once and the phone is self-contained — no laptop, no cable, no relay.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 24.sp,
                modifier = Modifier.widthIn(max = 460.dp),
            )

            Spacer(Modifier.height(30.dp))

            EngineCard(vm, ui, onStart = engineStarter(vm))

            Spacer(Modifier.height(34.dp))

            SectionLabel("or reach another machine", trailing = "optional")
            Spacer(Modifier.height(12.dp))

            Segmented(
                options = listOf("Address", "Pairing code"),
                selected = mode,
                onSelect = {
                    mode = it
                    vm.clearConnectError()
                },
            )

            Spacer(Modifier.height(14.dp))

            if (mode == 0) {
                Field(
                    value = address,
                    onValue = {
                        address = it
                        vm.clearConnectError()
                    },
                    label = "Server address",
                    hint = "192.168.1.20:4096",
                    keyboard = KeyboardType.Uri,
                )
                if (address.isNotBlank() && Api.cleartextRisk(address)) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "This address is not encrypted (http). Use it only on a network you trust.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        lineHeight = 18.sp,
                    )
                }
                Spacer(Modifier.height(10.dp))
                Field(
                    value = token,
                    onValue = {
                        token = it
                        vm.clearConnectError()
                    },
                    label = "Access token",
                    hint = "optional on trusted networks",
                    keyboard = KeyboardType.Password,
                    secret = !showToken,
                    trailing = {
                        Box(
                            modifier = Modifier
                                .heightIn(min = 44.dp)
                                .widthIn(min = 44.dp)
                                .clickable { showToken = !showToken },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (showToken) "HIDE" else "SHOW",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                )
            } else {
                Field(
                    value = pairingLink,
                    onValue = {
                        pairingLink = it
                        vm.clearConnectError()
                    },
                    label = "Pairing link",
                    hint = "http://192.168.1.20:4096/auth/connect/CODE",
                    keyboard = KeyboardType.Uri,
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Run `opencode pair` on the server, then paste the link. Codes expire in five minutes.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
            }

            ui.connectError?.let { error ->
                Spacer(Modifier.height(12.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = error,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        lineHeight = 18.sp,
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            PrimaryAction(
                text = if (mode == 0) "Connect to server" else "Pair and connect",
                modifier = Modifier.fillMaxWidth(),
                loading = ui.connecting,
                enabled = !ui.connecting,
                onClick = {
                    if (mode == 0) {
                        val base = Api.normalizeBaseUrl(address).ifBlank { "server" }
                        vm.connect(
                            ServerConfig(
                                id = base,
                                label = base.removePrefix("http://").removePrefix("https://"),
                                baseUrl = base,
                                token = token.trim(),
                            ),
                        )
                    } else {
                        vm.pair(pairingLink)
                    }
                },
            )

            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                FooterLink("How to connect") { vm.openHelp() }
                FooterLink("Engine details") { vm.openEngineSheet() }
                FooterLink("Appearance") { vm.openSettings() }
            }

            if (ui.servers.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                SectionLabel("saved", trailing = "${ui.servers.size}")
                Spacer(Modifier.height(4.dp))
                ui.servers.forEach { server ->
                    SavedServerRow(
                        server = server,
                        active = ui.config?.id == server.id,
                        onPick = { vm.switchServer(server.id) },
                        onDelete = { deleteTarget = server },
                    )
                    Spacer(Modifier.height(8.dp))
                }
            }

            deleteTarget?.let { target ->
                AlertDialog(
                    onDismissRequest = { deleteTarget = null },
                    title = { Text("Remove this server?") },
                    text = {
                        Text(
                            "“${target.label.ifBlank { target.host }}” and its paired token are removed from this phone. " +
                                "You will need a new pairing code to reconnect.",
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                deleteTarget = null
                                vm.deleteServer(target.id)
                            },
                        ) { Text("Remove") }
                    },
                    dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } },
                )
            }

            Spacer(Modifier.height(24.dp))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )

            Spacer(Modifier.height(18.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .background(MaterialTheme.colorScheme.secondary, RoundedCornerShape(50)),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    // Scope the claim to the mode that makes it true.
                    text = if (ui.config == null || Api.isLoopback(ui.config.baseUrl)) {
                        "On-device mode keeps the work on this phone."
                    } else {
                        "Prompts and output go to ${ui.config?.host}."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(34.dp))
        }
    }
}

@Composable
private fun EngineCard(vm: AppViewModel, ui: UiState, onStart: () -> Unit) {
    val engine = ui.engine
    val tone = when (engine.status) {
        EngineStatus.Running -> MaterialTheme.colorScheme.primary
        EngineStatus.Starting -> MaterialTheme.colorScheme.secondary
        EngineStatus.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val state = when (engine.status) {
        EngineStatus.Running -> "Running"
        EngineStatus.Starting -> "Starting"
        EngineStatus.NotInstalled -> "Engine missing"
        EngineStatus.Error -> "Error"
        EngineStatus.Stopped -> "Stopped"
        EngineStatus.Unknown -> "Checking"
    }

    val stateTone = when (engine.status) {
        EngineStatus.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurface
    }
    val borderTone = when (engine.status) {
        EngineStatus.Running -> MaterialTheme.colorScheme.primary.copy(alpha = 0.32f)
        EngineStatus.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.40f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(1.dp, borderTone),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconTile(glyph = "›_", size = 34)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "ENGINE ON DEVICE",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        letterSpacing = 1.2.sp,
                    )
                    Text(
                        text = state,
                        style = MaterialTheme.typography.titleLarge,
                        color = stateTone,
                    )
                }
                StatusDot(
                    active = engine.status == EngineStatus.Running,
                    tone = tone,
                    // A healthy engine is steady. Only the in-between state moves.
                    pulsing = engine.status == EngineStatus.Starting,
                )
            }

            Spacer(Modifier.height(12.dp))

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(9.dp),
            ) {
                Text(
                    text = "127.0.0.1:${EngineManager.PORT}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }

            Spacer(Modifier.height(18.dp))

            when (engine.status) {
                EngineStatus.Running -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryAction(
                        text = "Connect",
                        modifier = Modifier.weight(1f),
                        minHeight = 50,
                        onClick = { vm.connectLocal() },
                    )
                    GhostAction(text = "Manage", minHeight = 50, onClick = { vm.openEngineSheet() })
                }

                EngineStatus.Starting -> LoadingRow("warming up the runtime")

                EngineStatus.NotInstalled -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Embedded runtime missing — install the release build.",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                    GhostAction(text = "Details", minHeight = 50, onClick = { vm.openEngineSheet() })
                }

                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryAction(
                        text = if (engine.busy) "Starting…" else "Start engine",
                        modifier = Modifier.weight(1f),
                        minHeight = 50,
                        enabled = !engine.busy,
                        loading = engine.busy,
                        onClick = onStart,
                    )
                    GhostAction(text = "Details", minHeight = 50, onClick = { vm.openEngineSheet() })
                }
            }

            engine.detail?.let {
                Spacer(Modifier.height(10.dp))
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (engine.status == EngineStatus.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

@Composable
fun PairingDialog(offer: PairingOffer, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pair with this server?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = offer.host,
                    style = MaterialTheme.typography.bodyMedium,
                    fontFamily = FontFamily.Monospace,
                )
                Text(
                    text = "A link opened the app. Pairing gives that machine your prompts, files and permission decisions. If you did not start pairing on it, cancel.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                if (offer.cleartext) {
                    Text(
                        text = "This address is http, not https. Anyone on the network can read or change the traffic, including the pairing code.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        lineHeight = 18.sp,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Pair") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FooterLink(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 12.dp),
    )
}

@Composable
private fun Field(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    hint: String,
    keyboard: KeyboardType,
    secret: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        placeholder = { Text(hint, fontSize = 13.sp) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(keyboardType = keyboard),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = trailing,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f),
            unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            cursorColor = MaterialTheme.colorScheme.primary,
            focusedLabelColor = MaterialTheme.colorScheme.primary,
            unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
        ),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SavedServerRow(
    server: ServerConfig,
    active: Boolean,
    onPick: () -> Unit,
    onDelete: () -> Unit,
) {
    val tone = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(
            1.dp,
            if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else MaterialTheme.colorScheme.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onPick() },
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StatusDot(active = true, tone = tone)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = server.label.ifBlank { server.host },
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = server.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (active) {
                Badge(text = "active", tone = tone)
            } else {
                Box(
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .widthIn(min = 44.dp)
                        .clickable { onDelete() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "remove",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.outline,
                    )
                }
            }
        }
    }
}
