package ai.ocinfinity.mobile.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.Fmt
import ai.ocinfinity.mobile.SessionInfo
import ai.ocinfinity.mobile.UiState

@Composable
fun SessionsScreen(vm: AppViewModel) {
    val ui = vm.ui
    var renameTarget by remember { mutableStateOf<SessionInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<SessionInfo?>(null) }

    OcBackdrop {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(bottom = 132.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item { SessionsHeader(vm, ui) }
                item { SearchBar(ui, onSearch = vm::setSearch) }

                ui.sessionsError?.let { error ->
                    item {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 4.dp),
                        ) {
                            Text(
                                text = error,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            )
                        }
                    }
                }

                if (ui.sessionsLoading && ui.sessions.isEmpty()) {
                    items(5) { index ->
                        Shimmer(
                            modifier = Modifier.padding(horizontal = 20.dp),
                            height = 88 - (index % 2) * 10,
                        )
                    }
                }

                if (!ui.sessionsLoading && ui.sessions.isEmpty()) {
                    item {
                        EmptyState(
                            title = if (ui.search.isBlank()) "Nothing running yet" else "No matches",
                            body = if (ui.search.isBlank()) {
                                "Start a session and the agent picks up your project where you left it."
                            } else {
                                "No session carries that name. Try a shorter query."
                            },
                            action = {
                                if (ui.search.isBlank()) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        PrimaryAction(
                                            text = "Start a session",
                                            modifier = Modifier.widthIn(min = 220.dp),
                                            minHeight = 50,
                                            onClick = { vm.newSession() },
                                        )
                                        GhostAction(
                                            text = "Open terminal",
                                            modifier = Modifier.widthIn(min = 220.dp),
                                            minHeight = 48,
                                            onClick = { vm.openTerminal() },
                                        )
                                    }
                                }
                            },
                        )
                    }
                }

                val groups = ui.sessions.groupBy { dayBucket(it.updated) }
                groups.forEach { (label, sessions) ->
                    item(key = "label-$label") {
                        SectionLabel(
                            text = label,
                            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp),
                            trailing = "${sessions.size}",
                        )
                    }
                    items(sessions, key = { it.id }) { session ->
                        SessionCard(
                            session = session,
                            onOpen = { vm.openSession(session) },
                            onRename = { renameTarget = session },
                            onDelete = { deleteTarget = session },
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                }

                if (ui.sessions.isNotEmpty()) {
                    item {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            Text(
                                text = "${ui.sessions.size} sessions · ${Fmt.money(ui.sessions.sumOf { it.cost }).ifBlank { "no spend" }}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.outline,
                            )
                        }
                    }
                }
            }

            if (ui.sessions.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(140.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                            ),
                        ),
                )

                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 22.dp),
                ) {
                    PrimaryAction(
                        text = "New session",
                        modifier = Modifier.widthIn(min = 200.dp),
                        onClick = { vm.newSession() },
                    )
                }
            }
        }
    }

    renameTarget?.let { session ->
        RenameDialog(
            session = session,
            onDismiss = { renameTarget = null },
            onConfirm = { title ->
                vm.renameSession(session, title)
                renameTarget = null
            },
        )
    }

    deleteTarget?.let { session ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete session?") },
            text = { Text("“${session.title}” and its messages are removed from the server. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteSession(session)
                    deleteTarget = null
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Keep") }
            },
        )
    }
}

@Composable
private fun SessionsHeader(vm: AppViewModel, ui: UiState) {
    Column(modifier = Modifier.padding(start = 20.dp, end = 14.dp, top = 20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BrandTile(size = 42)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SESSIONS",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    letterSpacing = 1.6.sp,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(
                        active = ui.streamConnected,
                        tone = MaterialTheme.colorScheme.secondary,
                        pulsing = ui.streamConnected,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = ui.config?.host ?: "not connected",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            IconButton(
                onClick = { vm.openInfinite() },
                modifier = Modifier.semantics { contentDescription = "Open Infinite" },
            ) {
                Text(
                    text = "∞",
                    fontSize = 21.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            IconButton(
                onClick = { vm.openTerminal() },
                modifier = Modifier.semantics { contentDescription = "Terminal" },
            ) {
                Text(
                    text = ">_",
                    fontSize = 13.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { vm.refreshSessions() }) {
                Icon(
                    Icons.Filled.Refresh,
                    contentDescription = "Refresh",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
            IconButton(onClick = { vm.openSettings() }) {
                Icon(
                    Icons.Filled.Settings,
                    contentDescription = "Settings",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(19.dp),
                )
            }
        }

        Spacer(Modifier.height(22.dp))

        Text(
            text = "Work",
            style = MaterialTheme.typography.displaySmall,
            color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
            text = "Pick up where your agent stopped.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )

        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun SearchBar(ui: UiState, onSearch: (String) -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
    ) {
        Row(
            modifier = Modifier
                .heightIn(min = 48.dp)
                .padding(start = 14.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(17.dp),
            )
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = ui.search,
                onValueChange = onSearch,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f),
                decorationBox = { inner ->
                    Box {
                        if (ui.search.isEmpty()) {
                            Text(
                                text = "Search sessions",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        inner()
                    }
                },
            )
            if (ui.search.isNotEmpty()) {
                IconButton(onClick = { onSearch("") }, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Clear search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionCard(
    session: SessionInfo,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.75f),
        label = "card-press",
    )

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onOpen,
            ),
    ) {
        Row(
            modifier = Modifier.padding(start = 14.dp, end = 2.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ProjectAvatar(
                name = session.projectName.ifBlank { session.title },
                seed = session.projectName.ifBlank { session.id },
                size = 36,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (session.busy) {
                        StatusDot(active = true, pulsing = true)
                        Spacer(Modifier.width(6.dp))
                    }
                    val meta = buildList {
                        if (session.projectName.isNotBlank()) add(session.projectName)
                        session.modelID?.let { add(it.substringAfter('/')) }
                        Fmt.relative(session.updated).takeIf { it.isNotBlank() }?.let { add(it) }
                    }
                    Text(
                        text = if (session.busy) "working" else meta.joinToString("  ·  "),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (session.busy) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
            }

            Fmt.money(session.cost).takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.outline,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }

            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Session actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                androidx.compose.material3.DropdownMenu(
                    expanded = menu,
                    onDismissRequest = { menu = false },
                ) {
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Rename") },
                        onClick = {
                            menu = false
                            onRename()
                        },
                    )
                    androidx.compose.material3.DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Filled.Delete,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        onClick = {
                            menu = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun RenameDialog(session: SessionInfo, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var title by remember { mutableStateOf(session.title) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename session") },
        text = {
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                singleLine = true,
                label = { Text("Title") },
                shape = RoundedCornerShape(14.dp),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(title.trim().ifBlank { session.title }) }) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

internal fun dayBucket(epochMs: Long): String {
    if (epochMs <= 0L) return "earlier"
    val day = 24 * 60 * 60 * 1000L
    val age = System.currentTimeMillis() - epochMs
    return when {
        age < day -> "today"
        age < 2 * day -> "yesterday"
        age < 7 * day -> "this week"
        else -> "earlier"
    }
}
