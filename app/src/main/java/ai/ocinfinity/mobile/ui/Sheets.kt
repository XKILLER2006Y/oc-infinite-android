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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.content.Intent
import android.provider.Settings
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import ai.ocinfinity.mobile.Battery
import ai.ocinfinity.mobile.StorageAccess
import java.io.File
import ai.ocinfinity.mobile.AgentInfo
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.EngineManager
import ai.ocinfinity.mobile.EngineStatus
import ai.ocinfinity.mobile.Fmt
import ai.ocinfinity.mobile.InfiniteState
import ai.ocinfinity.mobile.ModelInfo
import ai.ocinfinity.mobile.ProviderKeys
import ai.ocinfinity.mobile.RouteExtras
import ai.ocinfinity.mobile.ServerConfig
import ai.ocinfinity.mobile.UiState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Sheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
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
internal fun EngineStatusCard(ui: UiState, onUpdate: (() -> Unit)? = null) {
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
                        EngineStatus.NotInstalled -> "Runtime missing"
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
            InfoRow("Runtime", if (engine.runtimeInstalled) "embedded" else "missing")
            InfoRow("Engine", "bundled with the app")
            InfoRow("App link", ui.config?.host ?: "no server selected", mono = true)
            val version = "v${ui.appVersionName}" + if (ui.appVersionCode > 0) " (${ui.appVersionCode})" else ""
            InfoRow("App", version.ifBlank { "unknown" }, mono = true)
            // The version is read from the installed package, so it can never
            // drift from the build. A dot means the release channel has a newer
            // one waiting; a tap opens the update sheet.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = onUpdate != null) { onUpdate?.invoke() }
                    .padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Update",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = ui.appUpdate?.let { "v${it.versionName} available •" } ?: "check",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (ui.appUpdate != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

// ---------------- infinite ----------------

/**
 * The routes this APK can actually run. Psiphon, Lantern, Tor, Mullvad and
 * Windscribe drive a separate tunnel program the desktop installer ships; an
 * APK cannot exec a binary it does not carry, so they are listed apart instead
 * of offered as choices that would fail after a wait.
 */
private val INFINITE_MODES = listOf("AUTO", "WARP", "URNETWORK", "PROXY", "SOCKS", "NONE")

private fun modeLabel(mode: String): String = when (mode.uppercase()) {
    "NONE", "" -> "None"
    "AUTO" -> "Auto"
    "WARP" -> "WARP"
    "PSIPHON" -> "Psiphon"
    "LANTERN" -> "Lantern"
    "TOR" -> "Tor"
    "SOCKS" -> "SOCKS5"
    "PROXY" -> "Proxy"
    "URNETWORK" -> "URnetwork"
    "MULLVAD" -> "Mullvad"
    "WINDSCRIBE" -> "Windscribe"
    else -> mode
}

private fun routeHeadline(state: InfiniteState): String = when {
    !state.available -> "No route engine in this build"
    !state.running -> "Route engine stopped"
    state.mode.uppercase() == "NONE" || state.mode.isBlank() -> "Direct connection"
    // A mode is not a route. WARP on the OnePlus reported a connected tunnel
    // with no exit address, and this line said "connected" for two minutes
    // while nothing answered. The address is the proof, not the mode.
    state.ip == null && state.note.isNotBlank() -> "${modeLabel(state.mode)} did not answer"
    state.ip == null -> "${modeLabel(state.mode)}: checking the exit"
    state.autoRoute -> "Auto: ${modeLabel(state.mode)}"
    else -> "${modeLabel(state.mode)} connected"
}

@Composable
fun InfiniteSheet(vm: AppViewModel) {
    val ui = vm.ui
    val info = ui.info
    val route = ui.infinite
    var advanced by remember(ui.infiniteAdvanced) { mutableStateOf(ui.infiniteAdvanced) }
    Sheet(onDismiss = { vm.closeInfinite() }) {
        SheetHeader(
            title = "Infinite",
            subtitle = "The route engine on this phone: modes, new addresses and the free-limit reset.",
            kicker = "runtime",
        )

        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(
                        active = route.running && route.mode.uppercase() != "NONE" && route.ip != null,
                        pulsing = route.rotating || ui.infiniteBusy,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(text = routeHeadline(route), style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.width(8.dp))
                    if (route.rotating) {
                        Badge("rotating")
                    } else if (route.recovering) {
                        Badge("recovering")
                    }
                }
                Spacer(Modifier.height(6.dp))
                InfoRow("Mode", modeLabel(route.mode).ifBlank { "None" }, highlight = true)
                InfoRow("Exit IP", route.ip ?: "not checked yet", mono = true)
                InfoRow("Auto-rotate", if (route.auto) "armed" else "off")
                InfoRow("Engine link", if (route.engine) "connected" else "offline")
                // A route that has no address must say why without a trip into
                // the verbose rows: this is the sentence the phone's notification
                // carried and the card did not.
                if (route.note.isNotBlank() && (ui.infiniteVerbose || route.ip == null)) {
                    InfoRow("Last step", route.note)
                }
                if (ui.infiniteVerbose) {
                    InfoRow("Tunnel", if (route.warpReady) "wireproxy ready" else "not in this build")
                    InfoRow("Auto route", if (route.autoRoute) "Auto picked it" else "picked by name")
                    if (route.tokens.allTime.total > 0L) {
                        InfoRow(
                            "Tokens",
                            "total ${Fmt.tokens(route.tokens.allTime.total)} - this IP ${Fmt.tokens(route.tokens.ipTokens.total)}",
                        )
                    }
                    route.detail?.let { InfoRow("Detail", it) }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        if (!route.available) {
            Text(
                text = "This APK does not carry the route engine. The app still chats through whatever connection the phone has.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
        } else {
            SectionLabel("route")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                INFINITE_MODES.take(3).forEach { mode ->
                    val active = if (mode == "AUTO") route.autoRoute else route.mode.uppercase() == mode && !route.autoRoute
                    Chip(
                        label = modeLabel(mode),
                        selected = active,
                        onClick = { vm.setInfiniteMode(mode) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                INFINITE_MODES.drop(3).forEach { mode ->
                    Chip(
                        label = modeLabel(mode),
                        selected = route.mode.uppercase() == mode && !route.autoRoute,
                        onClick = { vm.setInfiniteMode(mode) },
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Auto tries WARP first and keeps the first route that connects.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )

            // The desktop's Psiphon, Lantern, Tor, Mullvad and Windscribe are
            // programs it ships. Here the app is the program, so the panel shows
            // what this phone already has and what it would do.
            Spacer(Modifier.height(10.dp))
            SectionLabel("on this phone")
            Text(
                text = RouteExtras.EXPLAINER,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )
            if (ui.tunnels.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "No tunnel app found. Install Orbot for Tor, or a VPN app whose routes you trust; the engine then follows it.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 16.sp,
                )
            } else {
                ui.tunnels.forEach { tunnel ->
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tunnel.name, style = MaterialTheme.typography.bodySmall)
                            Text(
                                text = tunnel.note,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                lineHeight = 15.sp,
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        if (tunnel.id == "TOR") {
                            OutlinedButton(
                                onClick = { vm.connectTor() },
                                shape = RoundedCornerShape(12.dp),
                                enabled = !ui.infiniteBusy,
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text(if (ui.orbotReady) "Use Tor" else "Check", fontSize = 12.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { vm.openTunnel(tunnel.pkg) },
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp),
                                modifier = Modifier.height(34.dp),
                            ) {
                                Text("Open", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            if (ui.vpnActive) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "A VPN app is active: every app on the phone, including this one, is already going through it.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    lineHeight = 15.sp,
                )
            }

            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryAction(
                    text = if (ui.infiniteBusy) "Working" else "New IP",
                    modifier = Modifier.weight(1f),
                    enabled = route.running && !ui.infiniteBusy,
                    loading = ui.infiniteBusy,
                    minHeight = 48,
                ) { vm.infiniteNewIp() }
                GhostAction(
                    text = "Stop",
                    modifier = Modifier.weight(0.6f),
                    minHeight = 48,
                    enabled = ui.infiniteBusy || route.rotating || route.recovering,
                ) { vm.infiniteStop() }
            }
            if (ui.infiniteBusy) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "A new address takes a few seconds; keep the app open.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = { vm.infiniteFixConnection() },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.infiniteBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Fix connection")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Checks the exit address and rebuilds the route only when nothing answers: Auto when Auto is on, otherwise the route you picked.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )

            Spacer(Modifier.height(12.dp))
            SwitchRow(
                title = "Auto-rotate on a spent route",
                hint = "When the free model answers limit, the engine changes the IP and resumes the same chat. Off leaves the chat stopped on the limit.",
                checked = route.auto,
                enabled = !ui.infiniteBusy,
            ) { vm.setInfiniteAutoRotate(it) }

            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.openAgentsMd() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Auto JB", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { vm.openProviders() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Provider lanes", maxLines = 1)
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { vm.openSetup() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Set up", maxLines = 1)
                }
                OutlinedButton(
                    onClick = { vm.copyInfiniteDiagnostics() },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Copy diagnostics", maxLines = 1)
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Auto JB carries an instruction set on every request. Provider lanes are the free DeepAI and OmniRoute models the desktop ships. Both are also in Settings.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )

            Spacer(Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        advanced = !advanced
                        vm.setInfiniteAdvanced(advanced)
                    },
            ) {
                Text(
                    text = if (advanced) "Fewer options" else "More options",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
            }

            if (advanced) {
                Spacer(Modifier.height(10.dp))
                SwitchRow(
                    title = "Full status detail",
                    hint = "The card shows the tunnel, the route Auto picked, token totals and the last step. Off keeps it to the mode and the address.",
                    checked = ui.infiniteVerbose,
                    enabled = true,
                ) { vm.setInfiniteVerbose(it) }

                Spacer(Modifier.height(10.dp))
                OptionField(
                    label = "Exit country",
                    hint = "Two letters, like ES or DE. Empty means any country.",
                    saved = route.country,
                    placeholder = "Any",
                ) { vm.setInfiniteCountry(it) }

                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    title = "Fast mode",
                    hint = "Sends \"continue\" as soon as the IP changes instead of checking it first: about 3 to 4 s instead of about 7 s. A still-limited IP just rotates again.",
                    checked = route.fast,
                    enabled = !ui.infiniteBusy,
                ) { vm.setInfiniteFast(it) }

                Spacer(Modifier.height(4.dp))
                AttemptsRow(
                    attempts = route.attempts,
                    forever = route.rotateForever,
                    enabled = !ui.infiniteBusy,
                ) { vm.setInfiniteAttempts(it) }

                Spacer(Modifier.height(6.dp))
                SwitchRow(
                    title = "Keep rotating",
                    hint = "Ignore the count and keep changing addresses until one answers. Off stops after that many.",
                    checked = route.rotateForever,
                    enabled = !ui.infiniteBusy,
                ) { vm.setInfiniteRotateForever(it) }

                Spacer(Modifier.height(10.dp))
                OptionField(
                    label = "Change-IP URL",
                    hint = "Some providers change the IP when a URL is opened. Leave empty when the proxy already does it per request.",
                    saved = route.rotateUrl,
                    placeholder = "https://provider.example/rotate?key=.",
                    mono = true,
                ) { vm.setInfiniteRotateUrl(it) }

                Spacer(Modifier.height(10.dp))
                OptionField(
                    label = "Proxy list",
                    hint = "host:port, host:port:user:password or http://user:password@host:port, one per line. Empty means the free list. Used by the Proxy route.",
                    saved = route.custom,
                    placeholder = "host:port",
                    lines = 3,
                    mono = true,
                ) { vm.setInfiniteProxies(it) }

                Spacer(Modifier.height(8.dp))
                DownloadField(enabled = !ui.infiniteBusy) { vm.infiniteFetchList(it) }

                Spacer(Modifier.height(10.dp))
                OptionField(
                    label = "SOCKS5 servers",
                    hint = "host:port, host:port:user:password or socks5://user:password@host:port, one per line. Used by the SOCKS5 route.",
                    saved = route.socks,
                    placeholder = "host:port",
                    lines = 3,
                    mono = true,
                ) { vm.setInfiniteSocks(it) }

                Spacer(Modifier.height(12.dp))
                SectionLabel("warp engine")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to "Automatic", "builtin" to "Built-in tunnel").forEach { (value, label) ->
                        Chip(
                            label = label,
                            selected = route.warpEngine == value || (value == "auto" && route.warpEngine.isBlank()),
                            onClick = { vm.setInfiniteWarpEngine(value) },
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                SwitchRow(
                    title = "Reinforced WARP",
                    hint = "More Cloudflare endpoints and tighter timings for Wi-Fi that keeps dropping the tunnel.",
                    checked = route.warpStable,
                    enabled = !ui.infiniteBusy,
                ) { vm.setInfiniteWarpStable(it) }

                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    title = "Resume a goal after the limit",
                    hint = "Resumes a paused /goal only when it paused from \"Free usage limit reached\". Manual pauses stay paused.",
                    checked = route.autoResumeGoal,
                    enabled = !ui.infiniteBusy,
                ) { vm.setInfiniteAutoResumeGoal(it) }

                Spacer(Modifier.height(12.dp))
                SectionLabel("used addresses")
                Text(
                    text = "A rotation never hands out an address this run already used. Short lists start over on their own once every entry was used.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.infiniteClearBurned() },
                    shape = RoundedCornerShape(14.dp),
                    enabled = !ui.infiniteBusy,
                ) {
                    Text(if (route.burned == 1) "Forget 1 used address" else "Forget ${route.burned} used addresses")
                }

                Spacer(Modifier.height(12.dp))
                SectionLabel("recent changes")
                if (route.history.isEmpty()) {
                    Text(
                        text = "Nothing yet. Every switch, New IP and Fix connection is kept here, newest first, ten at most.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 18.sp,
                    )
                } else {
                    route.history.forEach { change ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = Fmt.clock(change.at),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(46.dp),
                            )
                            Text(
                                text = modeLabel(change.mode),
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.width(78.dp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = when {
                                    !change.ok -> "failed"
                                    change.ip != null -> change.ip
                                    else -> "ok"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = if (change.ok) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MaterialTheme.colorScheme.error
                                },
                                fontFamily = if (change.ok && change.ip != null) FontFamily.Monospace else FontFamily.Default,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(12.dp))
                SectionLabel("defaults")
                Text(
                    text = "Puts back the free proxy list, turns Auto-rotate on and Fast mode off. The route, the SOCKS list and the change-IP URL stay.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { vm.infiniteRestoreDefaults() },
                    shape = RoundedCornerShape(14.dp),
                    enabled = !ui.infiniteBusy,
                ) {
                    Text("Restore defaults")
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("server")
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                InfoRow("Server", ui.config?.host ?: "not connected", mono = true, highlight = true)
                InfoRow("Version", info?.version ?: "unknown")
                InfoRow("PID", info?.pid?.toString() ?: "-", mono = true)
                InfoRow("Stream", if (ui.streamConnected) "connected" else "disconnected")
                InfoRow("Latency", ui.latency?.let { Fmt.duration(it) } ?: "measuring.")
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
            OutlinedButton(onClick = { vm.refreshInfinite() }, shape = RoundedCornerShape(14.dp)) {
                Text("Refresh")
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("usage limits")
        Spacer(Modifier.height(6.dp))
        val usage = ui.usage
        if (usage.isNullOrBlank()) {
            Text(
                text = "This server does not report usage limits. When a provider limit hits, the route engine on this phone changes the IP and resumes the same chat.",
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
            text = "The route engine runs in its own process on this phone. Every request the OpenCode engine makes goes through its loopback gate, so a rotation needs no restart and no PC.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    hint: String,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, enabled = enabled, onCheckedChange = onChange)
    }
}

/** The option is saved on Done or when the field loses focus, never per keystroke. */
@Composable
private fun OptionField(
    label: String,
    hint: String,
    saved: String,
    placeholder: String,
    lines: Int = 1,
    mono: Boolean = false,
    secret: Boolean = false,
    onSave: (String) -> Unit,
) {
    var draft by remember(label, saved) { mutableStateOf(saved) }
    Column(Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(3.dp))
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 16.sp,
        )
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            placeholder = { Text(placeholder, fontSize = 13.sp) },
            singleLine = lines == 1,
            minLines = lines,
            keyboardOptions = if (lines == 1) KeyboardOptions(imeAction = ImeAction.Done) else KeyboardOptions.Default,
            keyboardActions = KeyboardActions(onDone = { if (draft != saved) onSave(draft) }),
            trailingIcon = {
                if (draft != saved) TextButton(onClick = { onSave(draft) }) { Text("Save", fontSize = 11.sp) }
            },
            textStyle = MaterialTheme.typography.bodySmall.copy(
                fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            ),
            visualTransformation = if (secret) {
                PasswordVisualTransformation()
            } else {
                androidx.compose.ui.text.input.VisualTransformation.None
            },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp)
                .onFocusChanged { state -> if (!state.isFocused && draft != saved) onSave(draft) },
        )
    }
}

/**
 * Auto JB: an instruction set every request carries while it is on, with the
 * presets the desktop dialog edits. The daemon owns the content; this sheet
 * only shows what it answers.
 */
@Composable
fun AgentsMdSheet(vm: AppViewModel) {
    val ui = vm.ui
    val state = ui.agentsMd
    var draft by remember(state.active, state.enabled, state.content) { mutableStateOf(state.content) }
    var name by remember { mutableStateOf("") }
    Sheet(onDismiss = { vm.closeAgentsMd() }) {
        SheetHeader(
            title = "Auto JB",
            subtitle = "A custom project instruction set every request carries while it is on, separate from the workspace AGENTS.md.",
            kicker = "instructions",
        )

        SwitchRow(
            title = if (state.enabled) "On: every request carries it" else "Off: nothing is added",
            hint = "The daemon writes the file the engine reads before each request, so a change needs no restart.",
            checked = state.enabled,
            enabled = !ui.agentsBusy,
        ) { vm.setAutoJbEnabled(it) }

        Spacer(Modifier.height(12.dp))
        SectionLabel("presets")
        if (state.bundled.isEmpty() && state.presets.isEmpty()) {
            Text(
                text = "No presets yet. Save one below, or drop a .md file in the daemon's custom folder.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
            )
        }
        val chips = buildList {
            add("default" to "Default")
            state.bundled.forEach { add(it.id to it.name) }
            state.presets.forEach { add(it.id to it.name) }
        }
        chips.chunked(2).forEach { pair ->
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                pair.forEach { (id, label) ->
                    Chip(
                        label = label,
                        selected = state.active == id,
                        onClick = { vm.selectAutoJbPreset(id) },
                    )
                }
            }
        }
        if (state.localFolder.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Your own presets: put .md files in ${state.localFolder}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                lineHeight = 15.sp,
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("instruction set")
        OutlinedTextField(
            value = draft,
            onValueChange = { if (it.length <= state.max) draft = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(190.dp),
            textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
            shape = RoundedCornerShape(14.dp),
            placeholder = { Text("Rules the model should follow, in Markdown.", fontSize = 12.sp) },
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${draft.length} / ${state.max}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontFamily = FontFamily.Monospace,
        )
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.applyAutoJb(draft) },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.agentsBusy && draft.isNotBlank(),
            ) { Text("Apply") }
            OutlinedButton(
                onClick = { draft = state.content },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.agentsBusy,
            ) { Text("Discard") }
            OutlinedButton(
                onClick = {
                    vm.resetAutoJb()
                    draft = ""
                },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.agentsBusy,
            ) { Text("Clear") }
        }

        Spacer(Modifier.height(12.dp))
        SectionLabel("save as a preset")
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 80) name = it },
                placeholder = { Text("Name this instruction set", fontSize = 13.sp) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = {
                    vm.saveAutoJbPreset(name, draft)
                    name = ""
                },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.agentsBusy && name.isNotBlank() && draft.isNotBlank(),
            ) { Text("Save") }
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "${state.presets.size} of ${state.maxPresets} saved. Saving the same name replaces it.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        state.presets.forEach { preset ->
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(preset.name, style = MaterialTheme.typography.bodySmall)
                    Text(
                        text = "${preset.length} characters",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = { vm.selectAutoJbPreset(preset.id) },
                    enabled = !ui.agentsBusy,
                ) { Text("Use") }
                TextButton(
                    onClick = { vm.deleteAutoJbPreset(preset.id) },
                    enabled = !ui.agentsBusy,
                ) { Text("Remove") }
            }
        }
        if (state.message.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = state.message,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (state.file.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Engine reads ${state.file}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = FontFamily.Monospace,
                lineHeight = 15.sp,
            )
        }
        if (ui.agentsBusy) {
            Spacer(Modifier.height(6.dp))
            Text("Working.", style = MaterialTheme.typography.labelSmall)
        }
    }
}

/** The desktop's DeepAI and OmniRoute lanes: the free providers it writes into opencode.json. */
@Composable
fun ProvidersSheet(vm: AppViewModel) {
    val ui = vm.ui
    val lanes = ui.lanes
    var deepai by remember { mutableStateOf("") }
    var omniUrl by remember(lanes.omnirouteUrl) { mutableStateOf(lanes.omnirouteUrl) }
    var omniKey by remember { mutableStateOf("") }
    Sheet(onDismiss = { vm.closeProviders() }) {
        SheetHeader(
            title = "Provider lanes",
            subtitle = "The free provider lanes the desktop writes into the engine's opencode.json, and the keys they use.",
            kicker = "providers",
        )
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                InfoRow("DeepAI", if (lanes.deepai) "installed" else "not in the config")
                InfoRow("DeepAI key", if (lanes.deepaiKey) "saved" else "none")
                InfoRow("OmniRoute", if (lanes.omniroute) "installed" else "not in the config")
                InfoRow("OmniRoute key", if (lanes.omnirouteKey) "saved" else "none")
                InfoRow("OmniRoute URL", lanes.omnirouteUrl.ifBlank { "default" }, mono = true)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = "The lanes are written from the profile compiled into the route engine, so every install gets the same models. A key is optional for DeepAI; OmniRoute needs its URL and key.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(12.dp))
        SectionLabel("keys")
        OptionField(
            label = "DeepAI key",
            hint = "Paste a key when you have one. Empty keeps what is saved.",
            saved = deepai,
            placeholder = "DeepAI API key",
            mono = true,
            secret = true,
        ) { deepai = it }
        Spacer(Modifier.height(8.dp))
        OptionField(
            label = "OmniRoute URL",
            hint = "The router's base URL, for example https://router.example/v1.",
            saved = omniUrl,
            placeholder = "https://router.example/v1",
            mono = true,
        ) { omniUrl = it }
        Spacer(Modifier.height(8.dp))
        OptionField(
            label = "OmniRoute key",
            hint = "Empty keeps what is saved.",
            saved = omniKey,
            placeholder = "router key",
            mono = true,
            secret = true,
        ) { omniKey = it }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.saveProviderLanes(deepai, omniUrl, omniKey) },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.infiniteBusy,
            ) { Text("Save keys") }
            OutlinedButton(
                onClick = { vm.restartEngine() },
                shape = RoundedCornerShape(14.dp),
            ) { Text("Restart engine") }
            OutlinedButton(
                onClick = { vm.refreshProviders() },
                shape = RoundedCornerShape(14.dp),
            ) { Text("Refresh") }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "The engine reads opencode.json at start, so the models appear after a restart.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 16.sp,
        )
    }
}

/** First run: what works here, and one tap to use it. The desktop's ConnectionDialog. */
@Composable
fun SetupSheet(vm: AppViewModel) {
    val ui = vm.ui
    Sheet(onDismiss = { vm.closeSetup(skip = true) }) {
        SheetHeader(
            title = "Set it up",
            subtitle = "One pass over what this phone can route through, then Auto does the work.",
            kicker = "first run",
        )
        Text(
            text = "Auto tries Cloudflare WARP first (built into the APK), then URnetwork. When the free model answers limit, the engine changes the address and resumes the same chat.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(10.dp))
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            shape = RoundedCornerShape(18.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(14.dp)) {
                InfoRow("Route engine", if (ui.infinite.available) "in this build" else "missing")
                InfoRow("Auto-rotate", if (ui.infinite.auto) "armed" else "off")
                InfoRow("Tunnel apps", ui.tunnels.joinToString(", ") { it.name }.ifBlank { "none found" })
                InfoRow("System VPN", if (ui.vpnActive) "active" else "off")
                InfoRow("Orbot", if (ui.orbotReady) "answers on 9050" else "not running")
            }
        }
        Spacer(Modifier.height(12.dp))
        Button(
            onClick = { vm.setupAuto() },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Use Auto") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { vm.closeSetup(skip = true) },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("I will pick a route myself") }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "You can reopen this from the panel's Set up button.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The desktop's Advanced tab downloads a list from a URL; so does this. */
@Composable
private fun DownloadField(enabled: Boolean, onFetch: (String) -> Unit) {
    var url by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth()) {
        Text("Download a list", style = MaterialTheme.typography.titleSmall)
        Spacer(Modifier.height(3.dp))
        Text(
            text = "A plain-text list of proxies at a web address. What arrives is added to the box above and saved with it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 16.sp,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = url,
                onValueChange = { url = it },
                placeholder = { Text("https://example.com/proxies.txt", fontSize = 13.sp) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (url.isNotBlank() && enabled) onFetch(url)
                    },
                ),
                textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 6.dp),
            )
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = { onFetch(url) },
                shape = RoundedCornerShape(14.dp),
                enabled = enabled && url.isNotBlank(),
            ) {
                Text("Add")
            }
        }
    }
}

/** The desktop clamps this to 15..50; the daemon clamps it again, so both agree. */
@Composable
private fun AttemptsRow(
    attempts: Int,
    forever: Boolean,
    enabled: Boolean,
    onPick: (Int) -> Unit,
) {
    val value = if (attempts in 15..50) attempts else 15
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Addresses per rotation", style = MaterialTheme.typography.titleSmall)
            Text(
                text = if (forever) {
                    "Keep rotating is on, so every address is tried until one answers."
                } else {
                    "How many new IPs one rotation tries, each checked, before it stops and tells you. 15 to 50."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp,
            )
        }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(
            onClick = { onPick(value - 5) },
            shape = RoundedCornerShape(12.dp),
            enabled = enabled && !forever && value > 15,
        ) { Text("-", fontSize = 15.sp) }
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(horizontal = 10.dp),
        )
        OutlinedButton(
            onClick = { onPick(value + 5) },
            shape = RoundedCornerShape(12.dp),
            enabled = enabled && !forever && value < 50,
        ) { Text("+", fontSize = 15.sp) }
    }
}

// ---------------- settings ----------------

@Composable
fun SettingsSheet(vm: AppViewModel) {
    val ui = vm.ui
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var pickerOpen by remember { mutableStateOf(false) }
    val storagePermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { vm.probeStorage() }
    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull() ?: "unknown"
    }
    Sheet(onDismiss = { vm.closeSettings() }) {
        SheetHeader(
            title = "Settings",
            subtitle = "Look, server and diagnostics.",
            kicker = "preferences",
        )

        SectionLabel("route engine")
        Spacer(Modifier.height(8.dp))
        SwitchRow(
            title = "Full status detail",
            hint = "The Infinite card shows the tunnel, the route Auto picked, token totals and the last step.",
            checked = ui.infiniteVerbose,
            enabled = true,
        ) { vm.setInfiniteVerbose(it) }
        Spacer(Modifier.height(4.dp))
        SwitchRow(
            title = "Open the panel with the tuning visible",
            hint = "The desktop's Advanced mode: the panel starts with every option instead of behind More options.",
            checked = ui.infiniteAdvanced,
            enabled = true,
        ) { vm.setInfiniteAdvanced(it) }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { vm.openAgentsMd() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            ) { Text("Auto JB", maxLines = 1) }
            OutlinedButton(
                onClick = { vm.openProviders() },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.weight(1f),
            ) { Text("Provider lanes", maxLines = 1) }
        }
        Spacer(Modifier.height(6.dp))
        OutlinedButton(
            onClick = { vm.openSetup() },
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Run the first-run setup again") }

        Spacer(Modifier.height(18.dp))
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
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = ui.workdir.ifBlank { "App workspace (default)" },
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = when {
                        ui.workdir.isBlank() -> "Sessions run in the app's private folder."
                        ui.allFiles -> "All files access granted."
                        else -> "Shared folder. The engine needs all-files access."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (ui.workdir.isNotBlank() && !ui.allFiles) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            TextButton(onClick = { pickerOpen = true }) { Text("Choose") }
        }
        Text(
            "Pick a project folder on shared storage, or keep the private workspace. Android 11+ hides shared folders from apps until all-files access is granted; the engine runs POSIX tools, so it needs a real path rather than a document URI.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (ui.workdir.isNotBlank()) {
                TextButton(onClick = { vm.setWorkdir("") }) { Text("Use app workspace") }
            }
            if (!ui.allFiles) {
                TextButton(
                    onClick = {
                        val intent = StorageAccess.allFilesIntent(context)
                        if (intent != null) {
                            runCatching { context.startActivity(intent) }.onFailure {
                                runCatching {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
                                }
                            }
                        } else {
                            storagePermission.launch(
                                arrayOf(
                                    Manifest.permission.READ_EXTERNAL_STORAGE,
                                    Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                ),
                            )
                        }
                    },
                ) { Text("Grant all-files access") }
            }
        }
        if (pickerOpen) {
            FolderPickerDialog(
                start = StorageAccess.sharedRoot(),
                onPick = { path ->
                    vm.setWorkdir(path)
                    pickerOpen = false
                },
                onDismiss = { pickerOpen = false },
            )
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("reliability")
        Spacer(Modifier.height(8.dp))
        var batteryExempt by remember { mutableStateOf(Battery.exempt(context)) }
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            batteryExempt = Battery.exempt(context)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Background engine", style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = if (batteryExempt) {
                        "Exempt from battery optimization. The engine keeps running with the screen off."
                    } else {
                        "Android may pause the engine when the screen is off. A build in progress can freeze."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (batteryExempt) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
            if (!batteryExempt) {
                OutlinedButton(
                    onClick = { Battery.request(context) },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Allow") }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("engine updates")
        Spacer(Modifier.height(8.dp))
        InfoRow("Installed", ui.engineVersion ?: "bundled")
        Text(
            text = ui.engineUpdateStatus
                ?: "The engine is a Node bundle, so it can move without a new APK. Updates download from this project's engine releases and restart the server.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
            OutlinedButton(
                onClick = { vm.checkEngineUpdate() },
                enabled = !ui.engineUpdateBusy && !ui.engineUpdating,
                shape = RoundedCornerShape(14.dp),
            ) { Text(if (ui.engineUpdateBusy) "Checking…" else "Check for updates") }
            val update = ui.engineUpdate
            if (update != null) {
                OutlinedButton(
                    onClick = { vm.installEngineUpdate() },
                    enabled = !ui.engineUpdating,
                    shape = RoundedCornerShape(14.dp),
                ) { Text(if (ui.engineUpdating) "Installing…" else "Install ${update.tag}") }
            }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("model providers")
        Spacer(Modifier.height(6.dp))
        Text(
            "Keys are sealed with the Android Keystore and handed to the engine as environment variables when it starts. Restart the engine after a change.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        ProviderKeys.ALL.forEach { spec ->
            ProviderKeyField(
                spec = spec,
                saved = ui.providerKeys[spec.env].orEmpty(),
                onSave = { vm.setProviderKey(spec.env, it) },
            )
        }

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
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(
                onClick = { vm.restartEngine() },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.engine.busy,
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Restart engine")
            }
            TextButton(onClick = { vm.signOut() }) { Text("Disconnect") }
        }

        Spacer(Modifier.height(18.dp))
        SectionLabel("diagnostics")
        Spacer(Modifier.height(8.dp))
        InfoRow("Event stream", if (ui.streamConnected) "connected" else "offline")
        InfoRow("Latency", ui.latency?.let { Fmt.duration(it) } ?: "measure", mono = false)
        ui.tools.forEach { (name, present) ->
            InfoRow(name, if (present) "ready" else "missing", mono = true)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
            OutlinedButton(onClick = { vm.measureLatency() }, shape = RoundedCornerShape(14.dp)) {
                Text("Measure latency")
            }
            OutlinedButton(
                onClick = {
                    clipboard.setText(AnnotatedString(vm.diagnosticsText()))
                    vm.toast("Diagnostics copied")
                },
                shape = RoundedCornerShape(14.dp),
            ) {
                Text("Copy diagnostics")
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("about")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "OC Infinite Mobile $version - a native Android surface for OpenCode Infinite. Built for phones; the agent runs on your own device or your own server.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}

@Composable
private fun ProviderKeyField(spec: ProviderKeys.Spec, saved: String, onSave: (String) -> Unit) {
    // Typing must not seal and write a Keystore blob per character. Keep a
    // draft and save on Done or when the field loses focus.
    var draft by remember(spec.env, saved) { mutableStateOf(saved) }
    OutlinedTextField(
        value = draft,
        onValueChange = { draft = it },
        placeholder = { Text(spec.label, fontSize = 13.sp) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onSave(draft) }),
        trailingIcon = {
            when {
                draft != saved -> TextButton(onClick = { onSave(draft) }) { Text("Save", fontSize = 11.sp) }
                saved.isNotBlank() -> TextButton(onClick = { draft = ""; onSave("") }) { Text("Clear", fontSize = 11.sp) }
                else -> Unit
            }
        },
        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .onFocusChanged { state -> if (!state.isFocused && draft != saved) onSave(draft) },
    )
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
            text = "Press Engine → Start. Node and the engine bundle are already inside this app, so the server boots on 127.0.0.1:${EngineManager.PORT} in a few seconds with nothing to install. The first start unpacks the engine once.",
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
            text = "• Connection refused: the engine is not running, or it bound to 127.0.0.1 only.\n• 401: wrong password, or the server has one set.\n• Engine stops right away: open the engine sheet; the log tail says which library or flag failed.",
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
