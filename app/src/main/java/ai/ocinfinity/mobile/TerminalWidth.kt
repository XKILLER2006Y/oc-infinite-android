package ai.ocinfinity.mobile

/**
 * Cell width of a code point, the way a terminal counts columns: combining
 * marks take none, East Asian wide characters take two.
 *
 * Java has no `wcwidth`, so this is the usual interval list, kept to the ranges
 * that actually show up in shells and TUIs.
 */
object TerminalWidth {
    const val ZERO = 0
    const val NARROW = 1
    const val WIDE = 2

    fun of(codePoint: Int): Int {
        if (codePoint <= 0) return ZERO
        val type = Character.getType(codePoint)
        if (type == Character.NON_SPACING_MARK.toInt() ||
            type == Character.ENCLOSING_MARK.toInt() ||
            type == Character.COMBINING_SPACING_MARK.toInt()
        ) {
            return ZERO
        }
        return if (isWide(codePoint)) WIDE else NARROW
    }

    private fun isWide(cp: Int): Boolean = when {
        cp < 0x1100 -> false
        cp <= 0x115F -> true
        cp == 0x2329 || cp == 0x232A -> true
        cp in 0x2E80..0xA4CF && cp != 0x303F -> true
        cp in 0xAC00..0xD7A3 -> true
        cp in 0xF900..0xFAFF -> true
        cp in 0xFE10..0xFE19 -> true
        cp in 0xFE30..0xFE6F -> true
        cp in 0xFF00..0xFF60 -> true
        cp in 0xFFE0..0xFFE6 -> true
        cp in 0x1F300..0x1F64F -> true
        cp in 0x1F680..0x1F6FF -> true
        cp in 0x1F900..0x1F9FF -> true
        cp in 0x1FA70..0x1FAFF -> true
        cp in 0x20000..0x3FFFD -> true
        else -> false
    }
}
