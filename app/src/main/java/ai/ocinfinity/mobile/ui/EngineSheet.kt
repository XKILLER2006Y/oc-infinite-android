package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.EngineManager
import ai.ocinfinity.mobile.EngineStatus

@Composable
fun EngineSheet(vm: AppViewModel) {
    val ui = vm.ui
    val engine = ui.engine

    Sheet(onDismiss = { vm.closeEngineSheet() }) {
        SheetHeader(
            title = "Engine on this phone",
            subtitle = "Node ships inside the app; nothing to install.",
            kicker = "on device",
        )

        val startEngine = engineStarter(vm)
        EngineStatusCard(ui, onUpdate = { vm.openAppUpdate() })

        Spacer(Modifier.height(16.dp))

        when (engine.status) {
            EngineStatus.NotInstalled -> {
                Text(
                    text = "This build was assembled without the embedded Node runtime. Install the release APK from the repository releases.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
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
                        onClick = { vm.restartEngine() },
                        shape = RoundedCornerShape(14.dp),
                        enabled = !engine.busy,
                    ) { Text("Restart") }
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
                    text = "The first start unpacks the engine into the app. Node is already inside the APK.",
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
                if (engine.status == EngineStatus.Error) {
                    val log = vm.engineLogTail()
                    if (log.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        SectionLabel("engine log")
                        Spacer(Modifier.height(6.dp))
                        CodeBlock(code = log, lang = "log")
                    }
                }
            }
        }

        if (ui.tools.isNotEmpty()) {
            Spacer(Modifier.height(18.dp))
            SectionLabel("toolchain")
            Spacer(Modifier.height(6.dp))
            ui.tools.forEach { (name, ready) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(name, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    Text(
                        if (ready) "ready" else "missing",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (ready) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        SectionLabel("how it works")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "The engine is the OpenCode Infinite CLI. Node, bash, ripgrep and git are packaged as native libraries inside this APK, so the server starts as a child of the app and answers only on loopback. The interface you are using is a native client of that local server, so nothing leaves the phone.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )

        Spacer(Modifier.height(14.dp))
        SectionLabel("model providers")
        Spacer(Modifier.height(6.dp))
        Text(
            text = "Add at least one provider key in Settings → Model providers. The engine reads the keys when it starts, so restart it after a change.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(16.dp))
        Text(
            text = "The engine runs as a foreground service, so Android keeps it alive while you switch apps. Its log stays inside app storage; the sheet shows the tail when something fails.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            fontSize = 11.sp,
        )
    }
}
