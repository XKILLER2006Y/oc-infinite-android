package ai.ocinfinity.mobile.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.TerminalCell
import ai.ocinfinity.mobile.TerminalInput
import ai.ocinfinity.mobile.TerminalModel
import ai.ocinfinity.mobile.TerminalRuns

/**
 * A real terminal on the phone: the engine owns the PTY, this paints the screen
 * model and turns taps and keys into bytes.
 */
@Composable
fun TerminalScreen(vm: AppViewModel) {
    val ui = vm.ui
    val model = vm.terminalModel
    val scheme = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val focus = remember { FocusRequester() }
    val measurer = rememberTextMeasurer()
    val style = remember(ui.terminalFont) {
        TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = ui.terminalFont.sp,
            lineHeight = (ui.terminalFont * 1.25f).sp,
            color = Color.Unspecified,
        )
    }
    val cell = remember(measurer, style) {
        val layout = measurer.measure(AnnotatedString("M"), style)
        IntSize(layout.size.width.coerceAtLeast(1), layout.size.height.coerceAtLeast(1))
    }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    var input by remember {
        mutableStateOf(
            TextFieldValue(
                TerminalInput.SENTINEL,
                TextRange(TerminalInput.SENTINEL.length),
            ),
        )
    }
    var scroll by remember { mutableStateOf(0) }
    var seenHistory by remember { mutableStateOf(model.historySize) }

    // New output must not drag the view while the user is reading the past, so
    // the offset grows with history; when the user is live it stays at zero.
    LaunchedEffect(model.historySize) {
        val history = model.historySize
        if (scroll > 0 && history > seenHistory) {
            scroll = (scroll + (history - seenHistory)).coerceAtMost(history)
        }
        if (scroll > history) scroll = history
        seenHistory = history
    }

    LaunchedEffect(ui.terminalOpen, ui.terminalConnected) {
        if (ui.terminalOpen) withFrameNanos { runCatching { focus.requestFocus() } }
    }

    fun encode(text: String): String {
        val out = StringBuilder(text.length + 4)
        for (char in text) {
            when {
                char == '\n' -> out.append('\r')
                ctrl && char.lowercaseChar() in 'a'..'z' ->
                    out.append((char.lowercaseChar() - 'a' + 1).toChar())
                ctrl && char == ' ' -> out.append('\u0000')
                alt -> out.append('\u001b').append(char)
                else -> out.append(char)
            }
        }
        return out.toString()
    }

    fun type(text: String) {
        if (text.isEmpty()) return
        vm.terminalSend(encode(text))
        scroll = 0
        ctrl = false
        alt = false
    }

    fun hardware(event: KeyEvent): String? {
        if (event.isCtrlPressed) {
            val code = event.key.keyCode
            if (code in Key.A.keyCode..Key.Z.keyCode) {
                return ((code - Key.A.keyCode + 1).toInt()).toChar().toString()
            }
            if (event.key == Key.Spacebar) return "\u0000"
        }
        val app = model.applicationCursor
        return when (event.key) {
            Key.Enter -> "\r"
            Key.Escape -> "\u001b"
            Key.Tab -> "\t"
            Key.Backspace -> "\u007f"
            Key.Delete -> "\u001b[3~"
            Key.Insert -> "\u001b[2~"
            Key.DirectionUp -> if (app) "\u001bOA" else "\u001b[A"
            Key.DirectionDown -> if (app) "\u001bOB" else "\u001b[B"
            Key.DirectionRight -> if (app) "\u001bOC" else "\u001b[C"
            Key.DirectionLeft -> if (app) "\u001bOD" else "\u001b[D"
            Key.MoveHome -> "\u001b[H"
            Key.MoveEnd -> "\u001b[F"
            Key.PageUp -> "\u001b[5~"
            Key.PageDown -> "\u001b[6~"
            else -> null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) {
                    false
                } else {
                    val bytes = hardware(event)
                    if (bytes == null) {
                        false
                    } else {
                        vm.terminalSend(bytes)
                        scroll = 0
                        true
                    }
                }
            },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(scheme.surfaceContainer)
                .padding(start = 4.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { vm.closeTerminal() }) {
                Icon(
                    Icons.Filled.ArrowBack,
                    contentDescription = "Close terminal",
                    tint = scheme.onSurfaceVariant,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = model.title ?: "Terminal",
                    style = MaterialTheme.typography.titleMedium,
                    color = scheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .background(
                                when {
                                    ui.terminalError != null -> scheme.error
                                    ui.terminalConnected -> scheme.primary
                                    else -> scheme.onSurfaceVariant
                                },
                                RoundedCornerShape(50),
                            ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            ui.terminalError != null -> ui.terminalError
                            ui.terminalConnected -> ui.workdir.ifBlank { "app workspace" }
                            else -> "connecting"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (ui.terminalError != null) scheme.error else scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Hairline()

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(scheme.surface),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
                    .pointerInput(Unit) {
                        detectTapGestures { runCatching { focus.requestFocus() } }
                    }
                    .pointerInput(model.historySize, cell.height) {
                        var acc = 0f
                        detectVerticalDragGestures(
                            onDragStart = { acc = 0f },
                            onDragEnd = { acc = 0f },
                        ) { change, dragAmount ->
                            change.consume()
                            acc += dragAmount
                            val step = cell.height.coerceAtLeast(1)
                            val lines = (acc / step).toInt()
                            if (lines != 0) {
                                acc -= lines * step
                                scroll = (scroll + lines).coerceIn(0, model.historySize)
                                runCatching { focus.requestFocus() }
                            }
                        }
                    },
            ) {
                val cols = (constraints.maxWidth / cell.width).coerceIn(20, 200)
                val rows = (constraints.maxHeight / cell.height).coerceIn(6, 120)
                LaunchedEffect(cols, rows) { vm.terminalResize(cols, rows) }

                if (!ui.terminalConnected) {
                    Text(
                        text = "Opening a shell…",
                        style = style,
                        color = scheme.onSurfaceVariant,
                    )
                } else {
                    val screen = remember(
                        ui.terminalRevision,
                        model.historySize,
                        scroll,
                        scheme.onSurface,
                        scheme.surface,
                    ) {
                        buildView(model, scroll, scheme.onSurface, scheme.surface)
                    }
                    Text(
                        text = screen,
                        modifier = Modifier.fillMaxSize(),
                        style = style.copy(color = scheme.onSurface),
                        softWrap = false,
                        overflow = TextOverflow.Clip,
                        maxLines = model.rows,
                    )
                    if (model.cursorVisible && scroll == 0) {
                        val motion = rememberMotionEnabled()
                        val cursorAlpha = if (motion) {
                            val blink = rememberInfiniteTransition(label = "cursor")
                            blink.animateFloat(
                                initialValue = 1f,
                                targetValue = 0.25f,
                                animationSpec = infiniteRepeatable(tween(620), RepeatMode.Reverse),
                                label = "cursorAlpha",
                            ).value
                        } else {
                            0.75f
                        }
                        val density = LocalDensity.current
                        Box(
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        model.cursorCol * cell.width,
                                        model.cursorRow * cell.height,
                                    )
                                }
                                .size(
                                    with(density) { cell.width.toDp() },
                                    with(density) { cell.height.toDp() },
                                )
                                .alpha(cursorAlpha)
                                .background(
                                    scheme.primary.copy(alpha = 0.18f),
                                    RoundedCornerShape(2.dp),
                                )
                                .border(
                                    1.dp,
                                    scheme.primary.copy(alpha = 0.6f),
                                    RoundedCornerShape(2.dp),
                                ),
                        )
                    }
                    if (scroll > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(6.dp)
                                .clip(RoundedCornerShape(50))
                                .background(scheme.primary.copy(alpha = 0.16f))
                                .border(1.dp, scheme.primary.copy(alpha = 0.5f), RoundedCornerShape(50))
                                .clickable { scroll = 0 }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "↓ ${scroll}",
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                color = scheme.primary,
                            )
                        }
                    }
                }
            }
        }

        Hairline()

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            KeyCap("esc") { vm.terminalSend("\u001b") }
            KeyCap("tab") { vm.terminalSend("\t") }
            KeyCap("ctrl", active = ctrl) { ctrl = !ctrl }
            KeyCap("alt", active = alt) { alt = !alt }
            KeyCap("A−") { vm.setTerminalFont(ui.terminalFont - 1) }
            KeyCap("A+") { vm.setTerminalFont(ui.terminalFont + 1) }
            KeyCap("⌃C") { vm.terminalSend("\u0003") }
            KeyCap("↑") {
                vm.terminalSend(if (model.applicationCursor) "\u001bOA" else "\u001b[A")
            }
            KeyCap("↓") {
                vm.terminalSend(if (model.applicationCursor) "\u001bOB" else "\u001b[B")
            }
            KeyCap("←") {
                vm.terminalSend(if (model.applicationCursor) "\u001bOD" else "\u001b[D")
            }
            KeyCap("→") {
                vm.terminalSend(if (model.applicationCursor) "\u001bOC" else "\u001b[C")
            }
            KeyCap("copy") {
                val text = model.transcriptText()
                if (text.isNotEmpty()) clipboard.setText(AnnotatedString(text))
            }
            KeyCap("paste") {
                val text = clipboard.getText()?.text.orEmpty()
                if (text.isNotEmpty()) {
                    if (model.bracketedPaste) {
                        vm.terminalSend("\u001b[200~$text\u001b[201~")
                    } else {
                        vm.terminalSend(text.replace("\r\n", "\n").replace('\n', '\r'))
                    }
                }
            }
            KeyCap("clear") { vm.terminalClear() }
        }

        BasicTextField(
            value = input,
            onValueChange = { next ->
                val edit = TerminalInput.diff(input.text, next.text)
                input = TextFieldValue(edit.value, TextRange(edit.value.length))
                edit.send?.let { type(it) }
            },
            modifier = Modifier
                .size(1.dp)
                .alpha(0.01f)
                .focusRequester(focus),
            textStyle = TextStyle(color = Color.Transparent, fontSize = 2.sp),
            cursorBrush = SolidColor(Color.Transparent),
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                imeAction = ImeAction.Send,
            ),
            keyboardActions = KeyboardActions(onSend = { vm.terminalSend("\r") }),
        )
    }
}

@Composable
private fun KeyCap(label: String, active: Boolean = false, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .heightIn(min = 38.dp)
            .clip(shape)
            .background(
                if (active) scheme.primary.copy(alpha = 0.14f) else scheme.surfaceContainerHigh,
            )
            .border(
                1.dp,
                if (active) scheme.primary.copy(alpha = 0.5f) else scheme.outlineVariant,
                shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, letterSpacing = 0.5.sp),
            color = if (active) scheme.primary else scheme.onSurface,
        )
    }
}

private fun buildView(
    model: TerminalModel,
    offset: Int,
    defaultFg: Color,
    defaultBg: Color,
): AnnotatedString = buildAnnotatedString {
    val history = model.historySize
    val start = (history - offset).coerceAtLeast(0)
    val end = (start + model.rows).coerceAtMost(history + model.rows)
    for (line in start until end) {
        if (line > start) append('\n')
        val runs = if (line < history) {
            TerminalRuns.historyRow(model, line)
        } else {
            TerminalRuns.row(model, line - history)
        }
        for (run in runs) {
            withStyle(spanFor(run, defaultFg, defaultBg)) { append(run.text) }
        }
    }
}

private fun spanFor(run: TerminalRuns.Run, defaultFg: Color, defaultBg: Color): SpanStyle {
    var fg = colorOf(run.fg, defaultFg)
    var bg = colorOf(run.bg, defaultBg)
    if (run.flags and TerminalCell.REVERSE != 0) {
        val swap = fg
        fg = bg
        bg = swap
    }
    if (run.flags and TerminalCell.HIDDEN != 0) fg = bg
    if (run.flags and TerminalCell.DIM != 0) fg = fg.copy(alpha = 0.62f)
    return SpanStyle(
        color = fg,
        background = bg,
        fontWeight = if (run.flags and TerminalCell.BOLD != 0) FontWeight.Bold else null,
        fontStyle = if (run.flags and TerminalCell.ITALIC != 0) FontStyle.Italic else null,
        textDecoration = when {
            run.flags and TerminalCell.UNDERLINE != 0 && run.flags and TerminalCell.STRIKE != 0 ->
                TextDecoration.combine(listOf(TextDecoration.Underline, TextDecoration.LineThrough))
            run.flags and TerminalCell.UNDERLINE != 0 -> TextDecoration.Underline
            run.flags and TerminalCell.STRIKE != 0 -> TextDecoration.LineThrough
            else -> null
        },
    )
}

private fun colorOf(index: Int, default: Color): Color = when {
    index < 0 -> default
    index >= TerminalModel.TRUE_COLOR -> Color(0xFF000000L or (index.toLong() and 0xFFFFFFL))
    index < 16 -> ANSI[index]
    index < 232 -> {
        val value = index - 16
        val red = CUBE[(value / 36) % 6]
        val green = CUBE[(value / 6) % 6]
        val blue = CUBE[value % 6]
        Color(
            0xFF000000L or (red.toLong() shl 16) or (green.toLong() shl 8) or blue.toLong(),
        )
    }
    else -> {
        val level = (8 + (index - 232) * 10).toLong()
        Color(0xFF000000L or (level shl 16) or (level shl 8) or level)
    }
}

private val CUBE = intArrayOf(0, 95, 135, 175, 215, 255)

private val ANSI: List<Color> = listOf(
    Color(0xFF11161A),
    Color(0xFFE06C75),
    Color(0xFF98C379),
    Color(0xFFE5C07B),
    Color(0xFF61AFEF),
    Color(0xFFC678DD),
    Color(0xFF56B6C2),
    Color(0xFFD7DAE0),
    Color(0xFF5C6370),
    Color(0xFFFF7B86),
    Color(0xFFB6E890),
    Color(0xFFFFD68A),
    Color(0xFF8CC4FF),
    Color(0xFFD9A0F0),
    Color(0xFF7FD6E0),
    Color(0xFFFFFFFF),
)
