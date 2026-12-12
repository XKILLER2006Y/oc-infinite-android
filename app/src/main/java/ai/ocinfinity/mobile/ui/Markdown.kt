package ai.ocinfinity.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private const val CODE_PREVIEW_LINES = 20
private const val CODE_COLLAPSE_AFTER = 26

/**
 * Inline spans for one paragraph: bold, italic, code, strikethrough, markdown
 * links, angle links and bare URLs. Every link is a real [LinkAnnotation] so
 * Compose handles the tap, the ripple and accessibility, instead of a coloured
 * string that does nothing.
 */
@Composable
fun inlineMarkdown(text: String): AnnotatedString {
    val codeBackground = MaterialTheme.colorScheme.surfaceContainerHigh
    val linkColor = MaterialTheme.colorScheme.primary
    val strong = MaterialTheme.colorScheme.onSurface
    val linkStyles = remember(linkColor) {
        TextLinkStyles(
            style = SpanStyle(
                color = linkColor,
                fontWeight = FontWeight.Medium,
                textDecoration = TextDecoration.Underline,
            ),
        )
    }
    return remember(text, codeBackground, linkColor, strong, linkStyles) {
        buildAnnotatedString {
            var i = 0
            while (i < text.length) {
                if (text.startsWith("**", i)) {
                    val end = text.indexOf("**", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = strong)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                        continue
                    }
                }
                if (text.startsWith("~~", i)) {
                    val end = text.indexOf("~~", i + 2)
                    if (end > i + 2) {
                        withStyle(SpanStyle(textDecoration = TextDecoration.LineThrough)) {
                            append(text.substring(i + 2, end))
                        }
                        i = end + 2
                        continue
                    }
                }
                if (text[i] == '`') {
                    val end = text.indexOf('`', i + 1)
                    if (end > i + 1) {
                        withStyle(
                            SpanStyle(
                                fontFamily = FontFamily.Monospace,
                                background = codeBackground,
                                fontSize = 13.sp,
                            ),
                        ) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                        continue
                    }
                }
                if (text[i] == '*') {
                    val end = text.indexOf('*', i + 1)
                    if (end > i + 1) {
                        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                            append(text.substring(i + 1, end))
                        }
                        i = end + 1
                        continue
                    }
                }
                if (text[i] == '[') {
                    val close = text.indexOf(']', i + 1)
                    val open = if (close > i) close + 1 else -1
                    if (open in text.indices && text[open] == '(') {
                        val urlEnd = text.indexOf(')', open)
                        if (urlEnd > open + 1) {
                            val label = text.substring(i + 1, close)
                            val url = text.substring(open + 1, urlEnd).trim()
                            if (url.isNotEmpty()) {
                                withLink(LinkAnnotation.Url(url, linkStyles)) {
                                    withStyle(SpanStyle(fontWeight = FontWeight.Medium)) { append(label) }
                                }
                                i = urlEnd + 1
                                continue
                            }
                        }
                    }
                }
                if (text.startsWith("<http", i)) {
                    val end = text.indexOf('>', i + 1)
                    if (end > i + 1) {
                        val url = text.substring(i + 1, end)
                        withLink(LinkAnnotation.Url(url, linkStyles)) { append(url) }
                        i = end + 1
                        continue
                    }
                }
                if (text.startsWith("http://", i) || text.startsWith("https://", i) || text.startsWith("www.", i)) {
                    var end = i
                    while (end < text.length && !text[end].isWhitespace() && text[end] !in "<>\"'`") end++
                    while (end > i) {
                        val tail = text[end - 1]
                        when {
                            tail in ".,;:!?" -> end--
                            // Keep ')' only when the URL opened it, e.g. a wiki link.
                            tail == ')' && text.substring(i, end).count { it == '(' } == 0 -> end--
                            else -> break
                        }
                    }
                    var url = text.substring(i, end)
                    if (url.startsWith("www.")) url = "https://$url"
                    if (end > i) {
                        withLink(LinkAnnotation.Url(url, linkStyles)) { append(text.substring(i, end)) }
                        i = end
                        continue
                    }
                }
                append(text[i])
                i++
            }
        }
    }
}

@Composable
fun Markdown(text: String, modifier: Modifier = Modifier, streaming: Boolean = false) {
    val blocks = remember(text) { MarkdownParser.parse(text) }
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(7.dp)) {
        blocks.forEachIndexed { index, block ->
            val last = index == blocks.lastIndex
            when (block) {
                is MdBlock.Code -> CodeBlock(block.code, block.lang)
                is MdBlock.Heading -> Text(
                    text = inlineMarkdown(block.text),
                    style = if (block.level <= 2) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 4.dp),
                )

                is MdBlock.Bullet -> Row(modifier = Modifier.fillMaxWidth()) {
                    if (block.depth > 0) Spacer(Modifier.width((block.depth * 14).dp))
                    Text(
                        text = "—",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 22.sp,
                    )
                }

                is MdBlock.Ordered -> Row(modifier = Modifier.fillMaxWidth()) {
                    if (block.depth > 0) Spacer(Modifier.width((block.depth * 14).dp))
                    Text(
                        text = "${block.number}.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 1.dp).width(26.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 22.sp,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }

                is MdBlock.Quote -> Row(
                    modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                ) {
                    Box(
                        Modifier
                            .width(2.dp)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)),
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 22.sp,
                        modifier = Modifier.weight(1f, fill = false).padding(vertical = 1.dp),
                    )
                }

                MdBlock.Rule -> Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .height(1.dp)
                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                )

                is MdBlock.Table -> TableBlock(block)

                is MdBlock.Paragraph -> Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = inlineMarkdown(block.text),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        lineHeight = 22.sp,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (streaming && last) {
                        Text(
                            text = "▌",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TableBlock(table: MdBlock.Table) {
    val columns = maxOf(table.header.size, table.rows.maxOfOrNull { it.size } ?: 0)
    val widths = remember(table) {
        List(columns) { column ->
            val header = table.header.getOrNull(column)?.length ?: 0
            val body = table.rows.maxOfOrNull { it.getOrNull(column)?.length ?: 0 } ?: 0
            (maxOf(header, body).coerceIn(4, 26) * 7 + 18).dp
        }
    }
    val total = widths.fold(0.dp) { acc, width -> acc + width }
    val align = remember(table) {
        List(columns) { column ->
            when (table.align.getOrNull(column)) {
                MdBlock.Table.Column.Center -> TextAlign.Center
                MdBlock.Table.Column.End -> TextAlign.End
                else -> TextAlign.Start
            }
        }
    }
    fun cell(row: List<String>, column: Int) = row.getOrNull(column).orEmpty()

    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            Row(Modifier.width(total)) {
                for (column in 0 until columns) {
                    Text(
                        text = cell(table.header, column).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = align[column],
                        modifier = Modifier.width(widths[column]).padding(horizontal = 10.dp, vertical = 9.dp),
                    )
                }
            }
            Box(
                Modifier
                    .width(total)
                    .height(1.dp)
                    .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
            )
            table.rows.forEachIndexed { index, row ->
                Row(Modifier.width(total)) {
                    for (column in 0 until columns) {
                        Text(
                            text = cell(row, column),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = align[column],
                            modifier = Modifier.width(widths[column]).padding(horizontal = 10.dp, vertical = 8.dp),
                        )
                    }
                }
                if (index < table.rows.lastIndex) {
                    Box(
                        Modifier
                            .width(total)
                            .height(1.dp)
                            .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.25f)),
                    )
                }
            }
        }
    }
}

@Composable
fun CodeBlock(code: String, lang: String) {
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var expanded by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1400)
            copied = false
        }
    }
    val lines = code.lines()
    val collapsible = lines.size > CODE_COLLAPSE_AFTER
    val shown = if (collapsible && !expanded) {
        lines.take(CODE_PREVIEW_LINES).joinToString("\n")
    } else {
        code
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 8.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = lang.ifEmpty { "code" }.lowercase(),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .widthIn(min = 44.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (copied) "COPIED" else "COPY",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (copied) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
        Text(
            text = shown,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = if (collapsible) 6.dp else 14.dp),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (collapsible) {
            Text(
                text = if (expanded) "Collapse" else "Show all ${lines.size} lines",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
fun MonoBlock(text: String, tint: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        color = tint,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    )
}
