package ai.ocinfinity.mobile.ui

sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String, val depth: Int = 0) : MdBlock
    data class Ordered(val number: String, val text: String, val depth: Int = 0) : MdBlock
    data class Quote(val text: String) : MdBlock
    data object Rule : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
    data class Table(
        val header: List<String>,
        val align: List<Column>,
        val rows: List<List<String>>,
    ) : MdBlock {
        enum class Column { Start, Center, End }
    }
}

/**
 * Splits model output into renderable blocks. Kept pure (no Compose, no Android)
 * so it can be unit-tested against the shapes models actually emit.
 *
 * The parser is forgiving on purpose: a response arrives token by token, so an
 * unterminated fence is still code, a half-written table still renders its
 * header, and stray pipes never throw.
 */
object MarkdownParser {
    private val ordered = Regex("^(\\d{1,3})[.)]\\s+")
    private val rule = Regex("^([-*_])\\1{2,}$")
    private val separator = Regex("^\\|?\\s*:?-{1,}:?\\s*(\\|\\s*:?-{1,}:?\\s*)*\\|?$")

    fun parse(raw: String): List<MdBlock> {
        val lines = raw.replace("\r\n", "\n").split("\n")
        val out = ArrayList<MdBlock>()
        val paragraph = StringBuilder()
        var i = 0

        fun flush() {
            if (paragraph.isNotBlank()) {
                out.add(MdBlock.Paragraph(paragraph.toString().trim()))
                paragraph.setLength(0)
            }
        }

        while (i < lines.size) {
            val line = lines[i]
            val trimmed = line.trimStart()
            val depth = ((line.length - trimmed.length) / 2).coerceIn(0, 3)
            when {
                isFence(trimmed) -> {
                    flush()
                    val marker = trimmed.take(3)
                    val lang = trimmed.drop(3).trim().substringBefore(' ').lowercase()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trimStart().startsWith(marker)) {
                        code.append(lines[i]).append('\n')
                        i++
                    }
                    out.add(MdBlock.Code(lang, code.toString().trimEnd('\n')))
                    i++
                }

                isTableHeader(lines, i) -> {
                    flush()
                    val header = cells(lines[i])
                    val align = cells(lines[i + 1]).map { spec ->
                        when {
                            spec.startsWith(":") && spec.endsWith(":") -> MdBlock.Table.Column.Center
                            spec.endsWith(":") -> MdBlock.Table.Column.End
                            else -> MdBlock.Table.Column.Start
                        }
                    }
                    val rows = ArrayList<List<String>>()
                    i += 2
                    while (i < lines.size && lines[i].trimStart().startsWith("|")) {
                        if (!isSeparator(lines[i])) rows.add(cells(lines[i]))
                        i++
                    }
                    out.add(MdBlock.Table(header, align, rows))
                }

                trimmed.startsWith(">") -> {
                    flush()
                    val quote = StringBuilder()
                    while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                        val body = lines[i].trimStart().removePrefix(">").removePrefix(" ").trimEnd()
                        if (quote.isNotEmpty()) quote.append('\n')
                        quote.append(body)
                        i++
                    }
                    out.add(MdBlock.Quote(quote.toString().trim()))
                }

                rule.matches(trimmed) -> {
                    flush()
                    out.add(MdBlock.Rule)
                    i++
                }

                trimmed.startsWith("#") -> {
                    flush()
                    val level = trimmed.takeWhile { it == '#' }.length.coerceAtMost(6)
                    val text = trimmed.drop(level).trim()
                    if (text.isNotEmpty()) out.add(MdBlock.Heading(level, text))
                    i++
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    flush()
                    out.add(MdBlock.Bullet(trimmed.drop(2).trim(), depth))
                    i++
                }

                ordered.containsMatchIn(trimmed) -> {
                    flush()
                    val match = ordered.find(trimmed)!!
                    out.add(MdBlock.Ordered(match.groupValues[1], trimmed.drop(match.value.length).trim(), depth))
                    i++
                }

                trimmed.isEmpty() -> {
                    flush()
                    i++
                }

                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append('\n')
                    paragraph.append(line)
                    i++
                }
            }
        }
        flush()
        return out
    }

    private fun isFence(trimmed: String) = trimmed.startsWith("```") || trimmed.startsWith("~~~")

    private fun isSeparator(line: String) = separator.matches(line.trim())

    /** A table needs a pipe row and a `---|---` row directly under it. */
    private fun isTableHeader(lines: List<String>, index: Int): Boolean {
        if (index + 1 >= lines.size) return false
        val header = lines[index].trim()
        if (!header.startsWith("|") || '|' !in header.drop(1)) return false
        val next = lines[index + 1].trim()
        return isSeparator(next) && '|' in next
    }

    private fun cells(line: String): List<String> =
        line.trim().removePrefix("|").removeSuffix("|").split('|').map { it.trim() }
}
