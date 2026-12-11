package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AgentInfo
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.EngineManager
import ai.ocinfinity.mobile.EngineStatus
import ai.ocinfinity.mobile.Fmt
import ai.ocinfinity.mobile.ModelInfo
import ai.ocinfinity.mobile.ServerConfig
import ai.ocinfinity.mobile.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        dragHandle = { BottomSheetDefaults.DragHandle(color = MaterialTheme.colorScheme.outline) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 30.dp),
            content = content,
        )
    }
}

// ---------------- engine ----------------

@Composable
fun EngineSheet(vm: AppViewModel) {
    val ui = vm.ui
    val engine = ui.engine
    val clipboard = LocalClipboardManager.current
    var showScript by remember { mutableStateOf(false) }

    Sheet(onDismiss = { vm.closeEngineSheet() }) {
        SheetHeader(
            title = "Engine on this phone",
            subtitle = "OpenCode Infinite runs here, not on a laptop.",
            kicker = "on device",
        )

        val startEngine = engineStarter(vm)
        EngineStatusCard(ui)

        Spacer(Modifier.height(16.dp))

        when (engine.status) {
            EngineStatus.NotInstalled -> {
                Button(
                    onClick = { vm.installTermux() },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Get Termux") }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Termux ships the Linux runtime the engine needs. Install it from F-Droid (the Play Store build is discontinued), then come back and press start.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            EngineStatus.Running -> {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { vm.connectLocal() },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Use local engine") }
                    OutlinedButton(
                        onClick = { vm.stopEngine() },
                        shape = RoundedCornerShape(14.dp),
                    ) { Text("Stop") }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "The engine answers on 127.0.0.1:${EngineManager.PORT}. Stop it when you want to save battery; sessions stay on disk.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            EngineStatus.Starting -> {
                LoadingRow("starting the engine")
                Text(
                    text = "First start installs Node in Termux and downloads the engine bundle. Give it a minute.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            else -> {
                Button(
                    onClick = startEngine,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    enabled = !engine.busy,
                ) { Text(if (engine.busy) "Starting…" else "Start engine") }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { vm.openTermux() }, shape = RoundedCornerShape(14.dp)) {
                        Text("Open Termux")
                    }
                    OutlinedButton(onClick = { vm.probeEngine() }, shape = RoundedCornerShape(14.dp)) {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Check again")
                    }
                }
                engine.detail?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("how it works")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "The app sends a background command to Termux. Termux installs Node, downloads the engine bundle once, and runs `opencode serve` on loopback. The interface you are using is a native client of that local server, so nothing leaves the phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )

        Spacer(Modifier.height(14.dp))
        SectionLabel("model provider")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "The engine needs one provider login before it can answer. Run this once in Termux after the first start:",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = {
                clipboard.setText(AnnotatedString("cd ~/.oc-infinite/app && node ./opencode.mjs auth login"))
                vm.toast("Auth command copied — paste it in Termux")
            },
            shape = RoundedCornerShape(14.dp),
        ) { Text("Copy auth command") }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { showScript = !showScript }, shape = RoundedCornerShape(14.dp)) {
                Text(if (showScript) "Hide script" else "Show script")
            }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(vm.copyEngineScript()))
                    vm.toast("Bootstrap script copied")
                },
                shape = RoundedCornerShape(14.dp),
            ) { Text("Copy script") }
        }

        if (showScript) {
            Spacer(Modifier.height(10.dp))
            CodeBlock(code = vm.copyEngineScript(), lang = "bash")
        }

        Spacer(Modifier.height(16.dp))
        Text(
            text = "Termux needs `allow-external-apps=true` in ~/.termux/termux.properties for the start button to work. Run `termux-setup-storage` once as well, and exclude Termux from battery optimization so Android does not kill the engine.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun EngineStatusCard(ui: UiState) {
    val engine = ui.engine
    val tone = when (engine.status) {
        EngineStatus.Running -> MaterialTheme.colorScheme.primary
        EngineStatus.Starting -> MaterialTheme.colorScheme.secondary
        EngineStatus.NotInstalled -> MaterialTheme.colorScheme.onSurfaceVariant
        EngineStatus.Error -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.outline
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(18.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .background(tone, CircleShape),
                )
                Spacer(Modifier.width(9.dp))
                Text(
                    text = when (engine.status) {
                        EngineStatus.Running -> "Running"
                        EngineStatus.Starting -> "Starting"
                        EngineStatus.Stopped -> "Stopped"
                        EngineStatus.NotInstalled -> "Termux missing"
                        EngineStatus.Error -> "Error"
                        else -> "Checking"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.weight(1f))
                if (engine.version != null) {
                    Text(
                        text = "v${engine.version}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            InfoRow("Address", "127.0.0.1:${EngineManager.PORT}", mono = true)
            if (engine.pid != null) InfoRow("PID", engine.pid.toString(), mono = true)
            InfoRow("Termux", if (engine.termuxInstalled) "installed" else "not installed")
            InfoRow("Bundle", EngineManager.BUNDLE_URL.substringAfterLast('/'), mono = true)
            InfoRow("App link", ui.config?.host ?: "no server selected", mono = true)
        }
    }
}

// ---------------- infinite ----------------

@Composable
fun InfiniteSheet(vm: AppViewModel) {
    val ui = vm.ui
    val info = ui.info
    Sheet(onDismiss = { vm.closeInfinite() }) {
        SheetHeader(
            title = "Infinite",
            subtitle = "The engine's connection state, straight from the server.",
            kicker = "runtime",
        )

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                InfoRow("Server", ui.config?.host ?: "not connected", mono = true, highlight = true)
                InfoRow("Version", info?.version ?: "unknown")
                InfoRow("PID", info?.pid?.toString() ?: "—", mono = true)
                InfoRow("Stream", if (ui.streamConnected) "connected" else "disconnected")
                InfoRow("Latency", ui.latency?.let { Fmt.duration(it) } ?: "measuring…")
                info?.urls?.takeIf { it.isNotEmpty() }?.let { urls ->
                    InfoRow("URLs", urls.joinToString("\n"), mono = true)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.reconnect() }, shape = RoundedCornerShape(14.dp)) {
                Text("Reconnect")
            }
            OutlinedButton(onClick = { vm.openEngineSheet() }, shape = RoundedCornerShape(14.dp)) {
                Text("Engine")
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("usage limits")
        Spacer(Modifier.height(6.dp))
        val usage = ui.usage
        if (usage.isNullOrBlank()) {
            Text(
                text = "This server does not report usage limits. When a provider limit hits, the Infinite engine rotates the route and resumes the same session; the app keeps streaming through it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
        } else {
            CodeBlock(code = usage, lang = "json")
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("engine notes")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Rotation, tunnels and Auto live in the engine that runs on this phone or on your server. The app surfaces state and keeps the stream alive; it never proxies your prompts.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}

// ---------------- settings ----------------

@Composable
fun SettingsSheet(vm: AppViewModel) {
    val ui = vm.ui
    Sheet(onDismiss = { vm.closeSettings() }) {
        SheetHeader(
            title = "Settings",
            subtitle = "Look, server and diagnostics.",
            kicker = "preferences",
        )

        SectionLabel("appearance")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("System", "Light", "Dark").forEachIndexed { index, label ->
                ChoiceChip(
                    label = label,
                    selected = ui.themeMode == index,
                    onClick = { vm.setThemeMode(index) },
                )
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionLabel("accent")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Accents.forEachIndexed { index, accent ->
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(accent.primary, CircleShape)
                        .clickable { vm.setAccent(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    if (ui.accent == index) {
                        Icon(
                            Icons.Filled.Check,
                            contentDescription = null,
                            tint = Color(0xFF0A0F00),
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Material You", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Follow the wallpaper palette",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = ui.dynamic, onCheckedChange = { vm.setDynamic(it) })
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("workspace")
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = ui.workdir,
            onValueChange = { vm.setWorkdir(it) },
            placeholder = { Text("Engine default (Termux home)", fontSize = 13.sp) },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            "Absolute path where new sessions run, for example /data/data/com.termux/files/home/projects/app. Blank keeps the engine's own directory.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )

        Spacer(Modifier.height(18.dp))
        SectionLabel("server")
        Spacer(Modifier.height(8.dp))
        InfoRow("Connected", ui.config?.host ?: "none", mono = true)
        InfoRow("Version", ui.info?.version ?: "—")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(onClick = { vm.openServersSheet() }, shape = RoundedCornerShape(14.dp)) {
                Text("Manage servers")
            }
            OutlinedButton(onClick = { vm.openEngineSheet() }, shape = RoundedCornerShape(14.dp)) {
                Text("Engine")
            }
            TextButton(onClick = { vm.signOut() }) { Text("Disconnect") }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("diagnostics")
        Spacer(Modifier.height(8.dp))
        InfoRow("Event stream", if (ui.streamConnected) "connected" else "offline")
        InfoRow("Latency", ui.latency?.let { Fmt.duration(it) } ?: "measure", mono = false)
        OutlinedButton(
            onClick = { vm.measureLatency() },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.padding(top = 6.dp),
        ) { Text("Measure latency") }

        Spacer(Modifier.height(20.dp))
        SectionLabel("about")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "OC Infinite Mobile 1.0.0 — a native Android surface for OpenCode Infinite. Built for phones; the agent runs on your own device or your own server.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun ChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.clickable { onClick() },
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
        )
    }
}

// ---------------- model / agent ----------------

@Composable
fun ModelSheet(vm: AppViewModel) {
    val ui = vm.ui
    var query by remember { mutableStateOf("") }
    Sheet(onDismiss = { vm.closeSheets() }) {
        SheetHeader(
            title = "Model",
            subtitle = "${ui.models.size} available on this server",
            kicker = "model",
        )
        OutlinedSearch(query = query, onQuery = { query = it }, placeholder = "Filter models")

        val filtered = ui.models.filter {
            query.isBlank() || it.label.contains(query, true) || it.providerID.contains(query, true)
        }
        val grouped = filtered.groupBy { it.providerID }
        grouped.forEach { (provider, models) ->
            Spacer(Modifier.height(12.dp))
            SectionLabel(ui.providers.firstOrNull { it.id == provider }?.name ?: provider, trailing = "${models.size}")
            Spacer(Modifier.height(6.dp))
            models.forEach { model ->
                ModelRow(
                    model = model,
                    selected = ui.session?.modelID == model.id && ui.session?.providerID == model.providerID,
                    onClick = { vm.selectModel(model) },
                )
            }
        }
        if (ui.models.isEmpty()) {
            LoadingRow("loading models")
        }
    }
}

@Composable
private fun ModelRow(model: ModelInfo, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(model.label, style = MaterialTheme.typography.bodyMedium)
                model.family?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
fun AgentSheet(vm: AppViewModel) {
    val ui = vm.ui
    Sheet(onDismiss = { vm.closeSheets() }) {
        SheetHeader(
            title = "Agent",
            subtitle = "Which role handles this session",
            kicker = "agent",
        )
        if (ui.agents.isEmpty()) LoadingRow("loading agents")
        ui.agents.forEach { agent ->
            AgentRow(
                agent = agent,
                selected = ui.session?.agentID == agent.id,
                onClick = { vm.selectAgent(agent) },
            )
        }
    }
}

@Composable
private fun AgentRow(agent: AgentInfo, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.4f) else Color.Transparent,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(agent.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                agent.description?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (selected) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

// ---------------- servers ----------------

@Composable
fun ServersSheet(vm: AppViewModel) {
    val ui = vm.ui
    Sheet(onDismiss = { vm.closeSheets() }) {
        SheetHeader(
            title = "Servers",
            subtitle = "Local engine or a machine you can reach",
            kicker = "network",
        )
        ui.servers.forEach { server ->
            ServerRow(
                server = server,
                active = server.id == ui.config?.id,
                onPick = {
                    vm.closeSheets()
                    vm.switchServer(server.id)
                },
                onDelete = { vm.deleteServer(server.id) },
            )
            Spacer(Modifier.height(8.dp))
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = {
                vm.closeSheets()
                vm.signOut()
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add another server") }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "The engine on this phone is 127.0.0.1:${EngineManager.PORT}. A server on your network looks like 192.168.1.20:4096 with its access token.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ServerRow(
    server: ServerConfig,
    active: Boolean,
    onPick: () -> Unit,
    onDelete: () -> Unit,
) {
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
            StatusDot(active = true, tone = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(server.label.ifBlank { server.host }, style = MaterialTheme.typography.bodyMedium)
                Text(
                    server.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontFamily = FontFamily.Monospace,
                )
            }
            TextButton(onClick = onDelete) {
                Text("remove", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

// ---------------- help ----------------

@Composable
fun HelpSheet(vm: AppViewModel) {
    val clipboard = LocalClipboardManager.current
    Sheet(onDismiss = { vm.closeSheets() }) {
        SheetHeader(
            title = "How to connect",
            subtitle = "Two ways, both without a laptop in the loop.",
            kicker = "guide",
        )

        SectionLabel("on this phone")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Install Termux from F-Droid, then press Engine → Start. The app installs Node, fetches the engine bundle once and runs it on 127.0.0.1:${EngineManager.PORT}. After that the phone is self-contained.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )

        Spacer(Modifier.height(16.dp))
        SectionLabel("on a server you already run")
        Spacer(Modifier.height(6.dp))
        CodeBlock(
            code = "opencode serve --hostname 0.0.0.0 --port 4096\nopencode service get password",
            lang = "bash",
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Enter the phone-reachable address (192.168.x.x:4096) and that password. Pairing is faster: run `opencode pair`, then paste the link here.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )

        Spacer(Modifier.height(16.dp))
        SectionLabel("troubleshooting")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "• Connection refused: the engine is not running, or it bound to 127.0.0.1 only.\n• 401: wrong password, or the server has one set.\n• Termux does nothing: add allow-external-apps=true to ~/.termux/termux.properties and restart Termux.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = {
                clipboard.setText(
                    AnnotatedString("opencode serve --hostname 0.0.0.0 --port 4096\nopencode service get password"),
                )
                vm.toast("Commands copied")
            },
            shape = RoundedCornerShape(14.dp),
        ) { Text("Copy commands") }
    }
}

@Composable
private fun OutlinedSearch(query: String, onQuery: (String) -> Unit, placeholder: String) {
    androidx.compose.material3.OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        placeholder = { Text(placeholder, fontSize = 13.sp) },
        singleLine = true,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
    )
}
