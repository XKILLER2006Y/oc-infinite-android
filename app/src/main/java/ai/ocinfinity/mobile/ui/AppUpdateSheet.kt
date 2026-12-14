package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppUpdater
import ai.ocinfinity.mobile.AppViewModel

/**
 * The app channel, shaped by ZappCode's update discipline: the release is
 * announced once, the size and the notes are on screen before anything is
 * fetched, **Later** silences exactly that release, and nothing installs until
 * Android's own installer asks. The SHA-256 is the gate: a download that does
 * not match is discarded, never offered.
 */
@Composable
fun AppUpdateSheet(vm: AppViewModel) {
    val ui = vm.ui
    val release = ui.appUpdate
    val installed = "v${ui.appVersionName}" + if (ui.appVersionCode > 0) " (${ui.appVersionCode})" else ""

    Sheet(onDismiss = { vm.closeAppUpdate() }) {
        SheetHeader(
            title = "This app",
            subtitle = "Updates come from this project's releases and are verified before they run.",
            kicker = "app channel",
        )

        InfoRow("Installed", installed.ifBlank { "unknown" }, mono = true)
        InfoRow("Channel", "app-v* releases", mono = true)
        if (ui.appDismissed.isNotEmpty()) {
            // A dismissal is a one-way door in the code, so the door has to be
            // visible and openable from here.
            InfoRow("Silenced", AppUpdater.silencedLine(ui.appDismissed), mono = true)
        }
        ui.appUpdateStatus?.let { InfoRow("Status", it) }

        if (release == null) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { vm.checkAppUpdate(manual = true) },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(14.dp),
                    enabled = !ui.appUpdateBusy,
                ) { Text(if (ui.appUpdateBusy) "Checking…" else "Check for updates") }
                OutlinedButton(
                    onClick = { vm.closeAppUpdate() },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Close") }
            }
            if (ui.appUpdateBusy) {
                Spacer(Modifier.height(12.dp))
                LoadingRow("asking the release channel")
            }
            Spacer(Modifier.height(16.dp))
            Text(
                text = "The engine inside the app updates on its own channel (Engine sheet). This one moves the APK.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Sheet
        }

        Spacer(Modifier.height(6.dp))
        Hairline()
        Spacer(Modifier.height(6.dp))
        InfoRow("New version", "v${release.versionName}", highlight = true)
        if (release.size > 0) {
            InfoRow("Download", "%.1f MB".format(release.size / 1_048_576.0))
        }
        if (release.published.isNotBlank()) {
            InfoRow("Published", release.published.take(10))
        }
        InfoRow(
            "SHA-256",
            if (release.sha256.isBlank()) "not published - cannot verify" else "${release.sha256.take(16)}…",
            mono = true,
            highlight = release.sha256.isBlank(),
        )
        // One APK per ABI; this row says which one was picked for this phone, so a
        // wrong-ABI download is visible before the installer refuses it.
        InfoRow("Build", AppUpdater.abiOf(release.asset), mono = true)

        if (release.notes.isNotBlank()) {
            Spacer(Modifier.height(10.dp))
            SectionLabel("what changed")
            Spacer(Modifier.height(6.dp))
            Column(modifier = Modifier.fillMaxWidth()) {
                CodeBlock(code = release.notes.trim().take(1200), lang = "release")
            }
        }

        if (ui.appUpdateBusy && ui.appUpdateProgress >= 0) {
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
                progress = { ui.appUpdateProgress / 100f },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "${ui.appUpdateProgress}% - " +
                    AppUpdater.progressLine(ui.appUpdateBytes, ui.appUpdateTotal, ui.appUpdateRate),
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = { vm.downloadAppUpdate() },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.appUpdateBusy && release.sha256.isNotBlank(),
            ) {
                Text(
                    when {
                        ui.appUpdateBusy && ui.appUpdateProgress >= 0 -> "Downloading ${ui.appUpdateProgress}%"
                        ui.appUpdateBusy -> "Downloading…"
                        ui.appUpdatePart -> "Continue download"
                        else -> "Download and verify"
                    },
                )
            }
            if (ui.appUpdateBusy) {
                // A 98 MB transfer on a slow relay takes minutes. Leaving the
                // phone with no way out of it is how the app got killed by hand.
                OutlinedButton(
                    onClick = { vm.cancelAppUpdate() },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Stop") }
            } else {
                OutlinedButton(
                    onClick = { vm.dismissAppUpdate() },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Later") }
            }
        }

        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = { vm.checkAppUpdate(manual = true) },
                shape = RoundedCornerShape(14.dp),
                enabled = !ui.appUpdateBusy,
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(6.dp))
                Text("Check again")
            }
            if (ui.appDismissed.isNotEmpty() && !ui.appUpdateBusy) {
                OutlinedButton(
                    onClick = { vm.clearDismissedAppUpdates() },
                    shape = RoundedCornerShape(14.dp),
                ) { Text("Announce them again") }
            }
        }

        Spacer(Modifier.height(14.dp))
        Text(
            text = "Nothing installs until Android's installer asks. The APK replaces the old one in place, so sessions, settings and the engine stay exactly where they are. **Later** means this release is never announced again.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 18.sp,
        )
    }
}
