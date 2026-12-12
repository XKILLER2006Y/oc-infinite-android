package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.StorageAccess
import java.io.File

/**
 * A plain directory browser. Scoped storage hides shared folders until the app
 * holds all-files access, so the dialog says so instead of showing an empty list.
 */
@Composable
fun FolderPickerDialog(start: File, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    var current by remember(start) { mutableStateOf(start) }
    val entries = remember(current) { StorageAccess.directories(current) }
    val usable = remember(current) { StorageAccess.usable(current) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Choose workspace", fontWeight = FontWeight.SemiBold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = current.absolutePath,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Hairline()
                LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                    val parent = current.parentFile
                    if (parent != null) {
                        item(key = "..") {
                            FolderRow("..", onClick = { current = parent })
                        }
                    }
                    val list = entries
                    if (list == null) {
                        item(key = "hidden") {
                            Text(
                                text = "This folder is hidden. Grant all-files access, then try again.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 10.dp),
                            )
                        }
                    } else {
                        items(list, key = { it.absolutePath }) { dir ->
                            FolderRow(dir.name, onClick = { current = dir })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = usable,
                onClick = { onPick(current.absolutePath) },
            ) { Text(if (usable) "Use this folder" else "Not writable") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun FolderRow(name: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 11.dp, horizontal = 2.dp),
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
