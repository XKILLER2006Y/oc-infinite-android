package ai.ocinfinity.mobile

/**
 * Groups a row of cells into runs of one style, so the UI can build one
 * annotated string per screen instead of one composable per cell.
 */
object TerminalRuns {
    data class Run(val text: String, val fg: Int, val bg: Int, val flags: Int)

    fun rows(model: TerminalModel): List<List<Run>> {
        val out = ArrayList<List<Run>>(model.rows)
        for (row in 0 until model.rows) out.add(row(model, row))
        return out
    }

    fun row(model: TerminalModel, row: Int): List<Run> {
        val cells = ArrayList<TerminalCell>(model.cols)
        for (col in 0 until model.cols) cells.add(model.cell(row, col))
        return runs(cells)
    }

    /** A scrollback row keeps the width it had when it left the screen. */
    fun historyRow(model: TerminalModel, row: Int): List<Run> = runs(model.historyRow(row).asList())

    fun runs(cells: List<TerminalCell>): List<Run> {
        val runs = ArrayList<Run>(8)
        var fg = Int.MIN_VALUE
        var bg = Int.MIN_VALUE
        var flags = Int.MIN_VALUE
        var start = true
        val text = StringBuilder(cells.size)
        for (cell in cells) {
            if (cell.continuation) continue
            if (start || cell.fg != fg || cell.bg != bg || cell.flags != flags) {
                if (!start) runs.add(Run(text.toString(), fg, bg, flags))
                text.setLength(0)
                fg = cell.fg
                bg = cell.bg
                flags = cell.flags
                start = false
            }
            text.append(cell.text.ifEmpty { " " })
        }
        if (!start) runs.add(Run(text.toString(), fg, bg, flags))
        return runs
    }
}
