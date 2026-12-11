package ai.ocinfinity.mobile.ui

sealed interface MdBlock {
    data class Paragraph(val text: String) : MdBlock
    data class Heading(val level: Int, val text: String) : MdBlock
    data class Bullet(val text: String) : MdBlock
    data class Code(val lang: String, val code: String) : MdBlock
}

/**
 * Splits model output into renderable blocks. Kept pure (no Compose, no Android)
 * so it can be unit-tested against the shapes models actually emit.
 */
object MarkdownParser {
    private val numbered = Regex("^\\d+\\.\\s+")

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
            val trimmed = lines[i].trimStart()
            when {
                trimmed.startsWith("```") -> {
                    flush()
                    val lang = trimmed.removePrefix("```").trim()
                    val code = StringBuilder()
                    i++
                    while (i < lines.size && !lines[i].trimStart().startsWith("```")) {
                        code.append(lines[i]).append('\n')
                        i++
                    }
                    out.add(MdBlock.Code(lang, code.toString().trimEnd('\n')))
                    i++
                }

                trimmed.startsWith("#") -> {
                    flush()
                    val level = trimmed.takeWhile { it == '#' }.length
                    val text = trimmed.drop(level).trim()
                    if (text.isNotEmpty()) out.add(MdBlock.Heading(level, text))
                    i++
                }

                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    flush()
                    out.add(MdBlock.Bullet(trimmed.drop(2).trim()))
                    i++
                }

                numbered.containsMatchIn(trimmed) -> {
                    flush()
                    out.add(MdBlock.Bullet(numbered.replace(trimmed, "").trim()))
                    i++
                }

                trimmed.isEmpty() -> {
                    flush()
                    i++
                }

                else -> {
                    if (paragraph.isNotEmpty()) paragraph.append('\n')
                    paragraph.append(lines[i])
                    i++
                }
            }
        }
        flush()
        return out
    }
}
