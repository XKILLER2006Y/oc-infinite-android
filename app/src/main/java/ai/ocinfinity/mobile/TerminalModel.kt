package ai.ocinfinity.mobile

/**
 * A terminal screen, not a transcript.
 *
 * A PTY emits the same byte stream a desktop terminal receives: cursor moves,
 * erases, scroll regions, colours, the alternate screen. Folding that into text
 * loses the picture and breaks every full-screen program, so this keeps a cell
 * grid and interprets the stream the way xterm does for the subset that shells,
 * editors and TUIs actually use.
 *
 * Pure Kotlin on purpose: the emulator is unit-tested on the JVM and the Compose
 * layer only paints the grid.
 */
class TerminalModel(cols: Int = 80, rows: Int = 24) {

    var cols: Int = cols.coerceIn(MIN_COLS, MAX_COLS)
        private set

    var rows: Int = rows.coerceIn(MIN_ROWS, MAX_ROWS)
        private set

    private var buffer: Array<TerminalCell> = blankGrid(this.cols, this.rows)
    private var normalBuffer: Array<TerminalCell>? = null

    var cursorRow: Int = 0
        private set

    var cursorCol: Int = 0
        private set

    var cursorVisible: Boolean = true
        private set

    var bracketedPaste: Boolean = false
        private set

    /** DECCKM: arrow keys should be sent as `ESC O A` instead of `ESC [ A`. */
    var applicationCursor: Boolean = false
        private set

    var title: String? = null
        private set

    /** Bumped whenever the grid changed, so Compose knows to repaint. */
    var revision: Long = 0L
        private set

    private var scrollTop = 0
    private var scrollBottom = rows - 1

    private var fg = -1
    private var bg = -1
    private var flags = 0

    private var autowrap = true
    private var originMode = false
    private var insertMode = false
    private var wrapPending = false
    private var lastPrinted = 0x20
    private var g0Graphics = false
    private var g1Graphics = false
    private var g1Selected = false

    private var savedRow = 0
    private var savedCol = 0
    private var savedFg = -1
    private var savedBg = -1
    private var savedFlags = 0

    private val responses = StringBuilder()

    /**
     * Rows pushed off the top of the full screen, oldest first. Only full-screen
     * scrolling fills this: a scroll region inside a `vim` pane must not leak
     * into the shell's history.
     */
    private val history = ArrayDeque<Array<TerminalCell>>()

    val historySize: Int get() = history.size

    private var state = State.GROUND
    private val csi = StringBuilder()
    private val osc = StringBuilder()
    private var stringEsc = false
    private var charsetTarget = '('

    private enum class State { GROUND, ESCAPE, CSI, OSC, STRING, CHARSET }

    fun cell(row: Int, col: Int): TerminalCell = buffer[row * cols + col]

    /** One scrollback row, width captured when it left the screen. */
    fun historyRow(row: Int): Array<TerminalCell> = history[row]

    /** Cursor position reports, DA and window size answers the app must write back. */
    fun takeResponses(): String {
        if (responses.isEmpty()) return ""
        val text = responses.toString()
        responses.setLength(0)
        return text
    }

    fun rowText(row: Int): String {
        if (row !in 0 until rows) return ""
        val out = StringBuilder(cols)
        for (col in 0 until cols) {
            val cell = buffer[row * cols + col]
            if (cell.continuation) continue
            out.append(cell.text.ifEmpty { " " })
        }
        return out.toString().trimEnd()
    }

    fun bufferText(): String {
        val out = StringBuilder((cols + 1) * rows)
        for (row in 0 until rows) {
            if (row > 0) out.append('\n')
            out.append(rowText(row))
        }
        return out.toString().trimEnd()
    }

    /**
     * Everything the session printed: scrollback, then the live screen, with
     * trailing blank rows dropped. This is what Copy hands to the clipboard, so
     * a build log copied after the fact is still whole.
     */
    fun transcriptText(): String {
        val lines = ArrayList<String>(history.size + rows)
        for (row in 0 until history.size) {
            val cells = history[row]
            val out = StringBuilder(cells.size)
            for (cell in cells) {
                if (cell.continuation) continue
                out.append(cell.text.ifEmpty { " " })
            }
            lines.add(out.toString().trimEnd())
        }
        for (row in 0 until rows) lines.add(rowText(row))
        while (lines.isNotEmpty() && lines.last().isEmpty()) lines.removeAt(lines.lastIndex)
        return lines.joinToString("\n")
    }

    fun reset() {
        buffer = blankGrid(cols, rows)
        normalBuffer = null
        history.clear()
        cursorRow = 0
        cursorCol = 0
        cursorVisible = true
        bracketedPaste = false
        applicationCursor = false
        title = null
        scrollTop = 0
        scrollBottom = rows - 1
        fg = -1
        bg = -1
        flags = 0
        autowrap = true
        originMode = false
        insertMode = false
        wrapPending = false
        g0Graphics = false
        g1Graphics = false
        g1Selected = false
        savedRow = 0
        savedCol = 0
        savedFg = -1
        savedBg = -1
        savedFlags = 0
        responses.setLength(0)
        state = State.GROUND
        csi.setLength(0)
        osc.setLength(0)
        stringEsc = false
        revision++
    }

    fun resize(newCols: Int, newRows: Int) {
        val c = newCols.coerceIn(MIN_COLS, MAX_COLS)
        val r = newRows.coerceIn(MIN_ROWS, MAX_ROWS)
        if (c == cols && r == rows) return
        // Shrinking keeps the cursor on screen the way xterm does: rows go from
        // the bottom when there is room, and from the top (into scrollback) only
        // as many as the cursor needs. The alt screen has no scrollback, so it
        // always trims from the bottom.
        if (normalBuffer == null && r < rows) {
            val overflow = (cursorRow - (r - 1)).coerceAtLeast(0)
            if (overflow > 0) {
                for (row in 0 until overflow) pushHistory(row)
                val shifted = blankGrid(cols, rows)
                for (row in overflow until rows) {
                    for (col in 0 until cols) {
                        shifted[(row - overflow) * cols + col] = buffer[row * cols + col]
                    }
                }
                buffer = shifted
                cursorRow -= overflow
                savedRow = (savedRow - overflow).coerceAtLeast(0)
            }
        }
        buffer = resized(buffer, cols, rows, c, r)
        normalBuffer = normalBuffer?.let { resized(it, cols, rows, c, r) }
        cols = c
        rows = r
        cursorRow = cursorRow.coerceIn(0, r - 1)
        cursorCol = cursorCol.coerceIn(0, c - 1)
        scrollTop = 0
        scrollBottom = r - 1
        wrapPending = false
        revision++
    }

    /** Feeds one decoded chunk; sequences may be split across chunks. */
    fun feed(chunk: String) {
        if (chunk.isEmpty()) return
        var index = 0
        while (index < chunk.length) {
            val cp = chunk.codePointAt(index)
            index += Character.charCount(cp)
            when (state) {
                State.GROUND -> when {
                    cp == 0x1B -> state = State.ESCAPE
                    cp < 0x20 -> control(cp)
                    cp == 0x7F -> Unit
                    else -> print(cp)
                }
                State.ESCAPE -> {
                    if (cp != 0x1B) escape(cp.toChar())
                }
                State.CSI -> csiChar(cp)
                State.OSC -> oscChar(cp)
                State.STRING -> stringChar(cp)
                State.CHARSET -> {
                    selectCharset(cp.toChar())
                    state = State.GROUND
                }
            }
        }
        revision++
    }

    // ---- parsing ----

    private fun control(cp: Int) {
        when (cp) {
            0x08 -> {
                if (cursorCol > 0) cursorCol--
                wrapPending = false
            }
            0x09 -> tab(1)
            0x0A, 0x0B, 0x0C -> lineFeed()
            0x0D -> {
                cursorCol = 0
                wrapPending = false
            }
            0x0E -> g1Selected = true
            0x0F -> g1Selected = false
            0x18, 0x1A -> {
                state = State.GROUND
                csi.setLength(0)
                osc.setLength(0)
            }
        }
    }

    private fun escape(ch: Char) {
        when (ch) {
            '[' -> {
                csi.setLength(0)
                state = State.CSI
            }
            ']' -> {
                osc.setLength(0)
                stringEsc = false
                state = State.OSC
            }
            'P', '_', '^', 'X' -> {
                stringEsc = false
                state = State.STRING
            }
            '(', ')', '*', '+' -> {
                charsetTarget = ch
                state = State.CHARSET
            }
            '7' -> {
                saveCursor()
                state = State.GROUND
            }
            '8' -> {
                restoreCursor()
                state = State.GROUND
            }
            'D' -> {
                lineFeed()
                state = State.GROUND
            }
            'E' -> {
                cursorCol = 0
                lineFeed()
                state = State.GROUND
            }
            'M' -> {
                reverseIndex()
                state = State.GROUND
            }
            'c' -> {
                reset()
                state = State.GROUND
            }
            else -> state = State.GROUND
        }
    }

    private fun csiChar(cp: Int) {
        if (cp == 0x1B) {
            csi.setLength(0)
            state = State.ESCAPE
            return
        }
        if (cp < 0x20) {
            control(cp)
            return
        }
        val ch = cp.toChar()
        if (ch.code in 0x40..0x7E) {
            state = State.GROUND
            handleCsi(ch)
            return
        }
        if (csi.length < 64) csi.append(ch)
    }

    private fun oscChar(cp: Int) {
        if (cp == 0x07) {
            commitOsc()
            state = State.GROUND
            return
        }
        if (stringEsc) {
            if (cp == '\\'.code) {
                commitOsc()
                state = State.GROUND
                return
            }
            osc.append('\u001B')
            stringEsc = false
        }
        if (cp == 0x1B) {
            stringEsc = true
            return
        }
        if (osc.length < 512) osc.appendCodePoint(cp)
    }

    private fun stringChar(cp: Int) {
        if (cp == 0x07) {
            state = State.GROUND
            return
        }
        if (stringEsc) {
            if (cp == '\\'.code) state = State.GROUND
            stringEsc = false
            return
        }
        if (cp == 0x1B) stringEsc = true
    }

    private fun commitOsc() {
        val text = osc.toString()
        val sep = text.indexOf(';')
        if (sep <= 0) return
        val code = text.substring(0, sep)
        if (code == "0" || code == "2") {
            title = text.substring(sep + 1).trim().take(120).ifEmpty { null }
        }
    }

    private fun selectCharset(ch: Char) {
        val graphics = ch == '0'
        when (charsetTarget) {
            '(' -> g0Graphics = graphics
            ')' -> g1Graphics = graphics
            else -> Unit
        }
    }

    private fun handleCsi(final: Char) {
        val raw = csi.toString()
        val marker = raw.firstOrNull()?.takeIf { it in "?><=!" } ?: ' '
        val body = if (marker == ' ') raw else raw.substring(1)
        val params = parseParams(body)

        fun arg(index: Int, default: Int): Int {
            val value = params.getOrNull(index) ?: 0
            return if (value == 0) default else value
        }

        fun rawArg(index: Int): Int = params.getOrNull(index) ?: 0

        when (final) {
            'A' -> cursorRow -= arg(0, 1)
            'B' -> cursorRow += arg(0, 1)
            'C' -> cursorCol += arg(0, 1)
            'D' -> cursorCol -= arg(0, 1)
            'E' -> {
                cursorRow += arg(0, 1)
                cursorCol = 0
            }
            'F' -> {
                cursorRow -= arg(0, 1)
                cursorCol = 0
            }
            'G' -> setCursor(cursorRow, arg(0, 1) - 1)
            'd' -> setCursor(arg(0, 1) - 1, cursorCol)
            'e' -> cursorRow += arg(0, 1)
            'a' -> cursorCol += arg(0, 1)
            '`' -> setCursor(cursorRow, arg(0, 1) - 1)
            'H', 'f' -> {
                val row = arg(0, 1) - 1
                setCursor(if (originMode) scrollTop + row else row, arg(1, 1) - 1)
            }
            'J' -> eraseDisplay(rawArg(0))
            'K' -> when (rawArg(0)) {
                1 -> eraseLine(cursorRow, 0, cursorCol)
                2 -> eraseLine(cursorRow, 0, cols - 1)
                else -> eraseLine(cursorRow, cursorCol, cols - 1)
            }
            'L' -> insertLines(arg(0, 1))
            'M' -> deleteLines(arg(0, 1))
            'P' -> deleteCells(arg(0, 1))
            '@' -> insertCells(arg(0, 1))
            'X' -> eraseChars(arg(0, 1))
            'S' -> scrollUp(scrollTop, scrollBottom, arg(0, 1))
            'T' -> scrollDown(scrollTop, scrollBottom, arg(0, 1))
            'Z' -> tab(-arg(0, 1))
            'I' -> tab(arg(0, 1))
            'b' -> repeatLast(arg(0, 1))
            'm' -> sgr(params)
            'r' -> {
                val top = arg(0, 1) - 1
                val bottom = arg(1, rows) - 1
                if (top in 0 until rows && bottom in 0 until rows && top < bottom) {
                    scrollTop = top
                    scrollBottom = bottom
                    setCursor(if (originMode) top else 0, 0)
                }
            }
            'h', 'l' -> setModes(marker, params, final == 'h')
            'n' -> report(marker, params)
            'c' -> responses.append("\u001B[?1;2c")
            't' -> if (rawArg(0) == 18) responses.append("\u001B[8;$rows;${cols}t")
            's' -> saveCursor()
            'u' -> restoreCursor()
            else -> Unit
        }
        cursorRow = cursorRow.coerceIn(0, rows - 1)
        cursorCol = cursorCol.coerceIn(0, cols - 1)
    }

    private fun parseParams(body: String): List<Int> {
        if (body.isBlank()) return emptyList()
        val out = ArrayList<Int>(4)
        var value = 0
        var any = false
        for (ch in body) {
            when (ch) {
                in '0'..'9' -> {
                    value = value * 10 + (ch - '0')
                    any = true
                }
                ';', ':' -> {
                    out.add(if (any) value else 0)
                    value = 0
                    any = false
                }
            }
        }
        out.add(if (any) value else 0)
        return out
    }

    private fun setModes(marker: Char, params: List<Int>, on: Boolean) {
        for (mode in params) {
            if (marker == '?') {
                when (mode) {
                    1 -> applicationCursor = on
                    6 -> originMode = on
                    7 -> autowrap = on
                    25 -> cursorVisible = on
                    47, 1047 -> if (on) enterAlt(false) else exitAlt(false)
                    1049 -> if (on) enterAlt(true) else exitAlt(true)
                    2004 -> bracketedPaste = on
                }
            } else if (mode == 4) {
                insertMode = on
            }
        }
    }

    private fun report(marker: Char, params: List<Int>) {
        when (params.firstOrNull()) {
            5 -> responses.append("\u001B[0n")
            6 -> {
                val row = cursorRow + 1
                val col = cursorCol + 1
                if (marker == '?') {
                    responses.append("\u001B[?$row;${col}R")
                } else {
                    responses.append("\u001B[$row;${col}R")
                }
            }
        }
    }

    private fun sgr(params: List<Int>) {
        if (params.isEmpty()) {
            resetAttributes()
            return
        }
        var index = 0
        while (index < params.size) {
            when (val code = params[index]) {
                0 -> resetAttributes()
                1 -> flags = flags or TerminalCell.BOLD
                2 -> flags = flags or TerminalCell.DIM
                3 -> flags = flags or TerminalCell.ITALIC
                4 -> flags = flags or TerminalCell.UNDERLINE
                7 -> flags = flags or TerminalCell.REVERSE
                8 -> flags = flags or TerminalCell.HIDDEN
                9 -> flags = flags or TerminalCell.STRIKE
                22 -> flags = flags and (TerminalCell.BOLD or TerminalCell.DIM).inv()
                23 -> flags = flags and TerminalCell.ITALIC.inv()
                24 -> flags = flags and TerminalCell.UNDERLINE.inv()
                27 -> flags = flags and TerminalCell.REVERSE.inv()
                28 -> flags = flags and TerminalCell.HIDDEN.inv()
                29 -> flags = flags and TerminalCell.STRIKE.inv()
                in 30..37 -> fg = code - 30
                39 -> fg = -1
                in 40..47 -> bg = code - 40
                49 -> bg = -1
                in 90..97 -> fg = code - 90 + 8
                in 100..107 -> bg = code - 100 + 8
                38, 48 -> {
                    val toForeground = code == 38
                    if (index + 2 < params.size && params[index + 1] == 5) {
                        assignColor(toForeground, params[index + 2].coerceIn(0, 255))
                        index += 2
                    } else if (index + 4 < params.size && params[index + 1] == 2) {
                        val red = params[index + 2].coerceIn(0, 255)
                        val green = params[index + 3].coerceIn(0, 255)
                        val blue = params[index + 4].coerceIn(0, 255)
                        assignColor(
                            toForeground,
                            TRUE_COLOR or (red shl 16) or (green shl 8) or blue,
                        )
                        index += 4
                    }
                }
            }
            index++
        }
    }

    private fun resetAttributes() {
        fg = -1
        bg = -1
        flags = 0
    }

    private fun assignColor(toForeground: Boolean, value: Int) {
        if (toForeground) fg = value else bg = value
    }

    // ---- drawing ----

    private fun print(cp: Int) {
        val width = TerminalWidth.of(cp)
        if (width == TerminalWidth.ZERO) {
            combine(cp)
            return
        }
        if (wrapPending) {
            cursorCol = 0
            lineFeed()
            wrapPending = false
        }
        if (width == TerminalWidth.WIDE && cursorCol == cols - 1) {
            if (autowrap) {
                cursorCol = 0
                lineFeed()
            }
        }
        if (insertMode) insertCells(width)
        lastPrinted = cp
        val text = characterFor(cp)
        val at = cursorRow * cols + cursorCol
        buffer[at] = TerminalCell(text, fg, bg, flags)
        if (width == TerminalWidth.WIDE) {
            if (cursorCol + 1 < cols) {
                buffer[at + 1] = TerminalCell(" ", fg, bg, flags, continuation = true)
            }
            cursorCol += 2
        } else {
            cursorCol += 1
        }
        if (cursorCol >= cols) {
            cursorCol = cols - 1
            wrapPending = autowrap
        }
    }

    private fun characterFor(cp: Int): String {
        if (cp >= 0x80) return String(Character.toChars(cp))
        val graphics = if (g1Selected) g1Graphics else g0Graphics
        if (graphics) {
            val mapped = DEC_GRAPHICS[cp]
            if (mapped != null) return mapped.toString()
        }
        return String(Character.toChars(cp))
    }

    private fun combine(cp: Int) {
        var col = cursorCol - 1
        while (col >= 0 && buffer[cursorRow * cols + col].continuation) col--
        if (col < 0) return
        val cell = buffer[cursorRow * cols + col]
        if (cell.text.length >= 8) return
        cell.text += String(Character.toChars(cp))
    }

    private fun repeatLast(times: Int) {
        // REP repeats the last printed character; rare, but cheap to honour.
        val cp = lastPrinted
        repeat(times.coerceIn(0, cols * rows)) { print(cp) }
    }

    private fun tab(direction: Int) {
        if (direction == 0) return
        if (direction > 0) {
            repeat(direction.coerceAtMost(cols)) {
                cursorCol = ((cursorCol / 8) + 1) * 8
                if (cursorCol >= cols) cursorCol = cols - 1
            }
        } else {
            repeat((-direction).coerceAtMost(cols)) {
                cursorCol = ((cursorCol - 1).coerceAtLeast(0) / 8) * 8
            }
        }
        wrapPending = false
    }

    private fun lineFeed() {
        wrapPending = false
        if (cursorRow == scrollBottom) {
            scrollUp(scrollTop, scrollBottom, 1)
        } else if (cursorRow < rows - 1) {
            cursorRow++
        }
    }

    private fun reverseIndex() {
        wrapPending = false
        if (cursorRow == scrollTop) {
            scrollDown(scrollTop, scrollBottom, 1)
        } else if (cursorRow > 0) {
            cursorRow--
        }
    }

    private fun setCursor(row: Int, col: Int) {
        cursorRow = row.coerceIn(0, rows - 1)
        cursorCol = col.coerceIn(0, cols - 1)
        wrapPending = false
    }

    private fun eraseDisplay(mode: Int) {
        when (mode) {
            0 -> {
                eraseLine(cursorRow, cursorCol, cols - 1)
                for (row in cursorRow + 1 until rows) blankRow(row)
            }
            1 -> {
                for (row in 0 until cursorRow) blankRow(row)
                eraseLine(cursorRow, 0, cursorCol)
            }
            2 -> for (row in 0 until rows) blankRow(row)
            3 -> history.clear()
            else -> for (row in 0 until rows) blankRow(row)
        }
    }

    private fun eraseLine(row: Int, from: Int, to: Int) {
        val start = from.coerceIn(0, cols - 1)
        val end = to.coerceIn(0, cols - 1)
        if (start > end) return
        for (col in start..end) buffer[row * cols + col] = blankCell()
    }

    private fun eraseChars(count: Int) {
        val end = (cursorCol + count).coerceAtMost(cols)
        for (col in cursorCol until end) buffer[cursorRow * cols + col] = blankCell()
    }

    private fun scrollUp(top: Int, bottom: Int, count: Int) {
        val height = bottom - top + 1
        if (height <= 0) return
        val shift = count.coerceIn(0, height)
        if (shift == 0) return
        // Only the normal screen owns scrollback. A full-screen app on the
        // alternate screen scrolls constantly; those rows belong to the app,
        // not to the shell's history.
        if (top == 0 && bottom == rows - 1 && normalBuffer == null) {
            for (row in 0 until shift) pushHistory(row)
        }
        for (row in top..bottom) {
            val source = row + shift
            if (source <= bottom) copyRow(source, row) else blankRow(row)
        }
    }

    private fun pushHistory(row: Int) {
        history.addLast(Array(cols) { col -> buffer[row * cols + col] })
        // Rows are the unit the user sees, cells are the unit memory follows.
        // A 500-column grid at the row cap would hold half a million objects,
        // so the cap tightens as the grid widens.
        val limit = HISTORY_LIMIT
            .coerceAtMost(MAX_HISTORY_CELLS / cols.coerceAtLeast(1))
            .coerceAtLeast(MIN_HISTORY_ROWS)
        while (history.size > limit) history.removeFirst()
    }

    private fun scrollDown(top: Int, bottom: Int, count: Int) {
        val height = bottom - top + 1
        if (height <= 0) return
        val shift = count.coerceIn(0, height)
        if (shift == 0) return
        for (row in bottom downTo top) {
            val source = row - shift
            if (source >= top) copyRow(source, row) else blankRow(row)
        }
    }

    private fun insertLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val top = cursorRow
        val bottom = scrollBottom
        val shift = count.coerceIn(0, bottom - top + 1)
        if (shift == 0) return
        for (row in bottom downTo top + shift) copyRow(row - shift, row)
        for (row in top until top + shift) blankRow(row)
    }

    private fun deleteLines(count: Int) {
        if (cursorRow !in scrollTop..scrollBottom) return
        val top = cursorRow
        val bottom = scrollBottom
        val shift = count.coerceIn(0, bottom - top + 1)
        if (shift == 0) return
        for (row in top..bottom - shift) copyRow(row + shift, row)
        for (row in bottom - shift + 1..bottom) blankRow(row)
    }

    private fun insertCells(count: Int) {
        val shift = count.coerceIn(0, cols - cursorCol)
        if (shift == 0) return
        val base = cursorRow * cols
        for (col in cols - 1 downTo cursorCol + shift) {
            buffer[base + col] = buffer[base + col - shift]
        }
        for (col in cursorCol until cursorCol + shift) buffer[base + col] = blankCell()
    }

    private fun deleteCells(count: Int) {
        val shift = count.coerceIn(0, cols - cursorCol)
        if (shift == 0) return
        val base = cursorRow * cols
        for (col in cursorCol until cols - shift) {
            buffer[base + col] = buffer[base + col + shift]
        }
        for (col in cols - shift until cols) buffer[base + col] = blankCell()
    }

    private fun blankRow(row: Int) {
        val base = row * cols
        for (col in 0 until cols) buffer[base + col] = blankCell()
    }

    private fun copyRow(source: Int, target: Int) {
        if (source == target) return
        System.arraycopy(buffer, source * cols, buffer, target * cols, cols)
    }

    private fun blankCell(): TerminalCell = TerminalCell(" ", -1, bg, 0)

    private fun saveCursor() {
        savedRow = cursorRow
        savedCol = cursorCol
        savedFg = fg
        savedBg = bg
        savedFlags = flags
    }

    private fun restoreCursor() {
        cursorRow = savedRow.coerceIn(0, rows - 1)
        cursorCol = savedCol.coerceIn(0, cols - 1)
        fg = savedFg
        bg = savedBg
        flags = savedFlags
        wrapPending = false
    }

    private fun enterAlt(save: Boolean) {
        if (normalBuffer != null) return
        if (save) saveCursor()
        normalBuffer = buffer
        buffer = blankGrid(cols, rows)
        wrapPending = false
        cursorVisible = true
    }

    private fun exitAlt(restore: Boolean) {
        val normal = normalBuffer ?: return
        buffer = normal
        normalBuffer = null
        if (restore) {
            restoreCursor()
        } else {
            cursorRow = cursorRow.coerceIn(0, rows - 1)
            cursorCol = cursorCol.coerceIn(0, cols - 1)
        }
        wrapPending = false
    }

    companion object {
        const val MIN_COLS = 2
        const val MAX_COLS = 500
        const val MIN_ROWS = 1
        const val MAX_ROWS = 300
        const val TRUE_COLOR = 0x1000000

        /** Long enough for a build log, small enough to stay cheap on a phone. */
        const val HISTORY_LIMIT = 2_000
        const val MAX_HISTORY_CELLS = 400_000
        const val MIN_HISTORY_ROWS = 200

        const val MIN_FONT_SP = 9
        const val MAX_FONT_SP = 20

        /** Keeps terminal text readable at any zoom a tap or gesture can reach. */
        fun clampFont(sp: Int): Int = sp.coerceIn(MIN_FONT_SP, MAX_FONT_SP)

        private fun blankGrid(cols: Int, rows: Int): Array<TerminalCell> =
            Array(cols * rows) { TerminalCell() }

        private fun resized(
            old: Array<TerminalCell>,
            oldCols: Int,
            oldRows: Int,
            cols: Int,
            rows: Int,
        ): Array<TerminalCell> {
            val next = blankGrid(cols, rows)
            for (row in 0 until minOf(oldRows, rows)) {
                for (col in 0 until minOf(oldCols, cols)) {
                    next[row * cols + col] = old[row * oldCols + col]
                }
            }
            return next
        }

        /** DEC Special Graphics, the line-drawing set selected by `ESC ( 0`. */
        private val DEC_GRAPHICS = mapOf(
            '`'.code to '◆',
            'a'.code to '▒',
            'f'.code to '°',
            'g'.code to '±',
            'j'.code to '┘',
            'k'.code to '┐',
            'l'.code to '┌',
            'm'.code to '└',
            'n'.code to '┼',
            'o'.code to '⎺',
            'p'.code to '⎻',
            'q'.code to '─',
            'r'.code to '⎼',
            's'.code to '⎽',
            't'.code to '├',
            'u'.code to '┤',
            'v'.code to '┴',
            'w'.code to '┬',
            'x'.code to '│',
            'y'.code to '≤',
            'z'.code to '≥',
            '{'.code to 'π',
            '|'.code to '≠',
            '}'.code to '£',
            '~'.code to '·',
        )
    }
}

/** One character cell. `continuation` marks the right half of a wide glyph. */
class TerminalCell(
    var text: String = " ",
    var fg: Int = -1,
    var bg: Int = -1,
    var flags: Int = 0,
    var continuation: Boolean = false,
) {
    companion object {
        const val BOLD = 1
        const val DIM = 2
        const val ITALIC = 4
        const val UNDERLINE = 8
        const val REVERSE = 16
        const val STRIKE = 32
        const val HIDDEN = 64
    }
}
