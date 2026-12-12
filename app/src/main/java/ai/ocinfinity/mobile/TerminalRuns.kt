package ai.ocinfinity.mobile

/**
 * Groups the grid into runs of one style, so the UI can build one annotated
 * string per screen instead of one composable per cell.
 */
object TerminalRuns {
    data class Run(val text: String, val fg: Int, val bg: Int, val flags: Int)

    fun rows(model: TerminalModel): List<List<Run>> {
        val out = ArrayList<List<Run>>(model.rows)
        for (row in 0 until model.rows) {
            val runs = ArrayList<Run>(8)
            var fg = Int.MIN_VALUE
            var bg = Int.MIN_VALUE
            var flags = Int.MIN_VALUE
            var start = true
            val text = StringBuilder(model.cols)
            for (col in 0 until model.cols) {
                val cell = model.cell(row, col)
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
            out.add(runs)
        }
        return out
    }
}
