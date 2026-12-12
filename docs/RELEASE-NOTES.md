# OC Infinite 1.7.0 - scrollback, so the terminal remembers

A terminal that forgets is not a terminal. When output scrolled past the top of
the screen, 1.6.0 dropped it: fine for `htop`, useless after a build log, a stack
trace or a long `ls`. This release keeps what left the screen and gives you a way
back to it.

## What changed

**Scrollback, capped at 2,000 rows.** `TerminalModel` stores a row the moment
full-screen scrolling pushes it off the top, with its colours and attributes
intact. The cap is deliberate: a build log fits comfortably, and a runaway
`yes` cannot eat the phone's memory.

**Only full-screen scrolling counts.** Scroll regions are how `vim` and `less`
paint panes; those rows must not leak into the shell's history. `DL`/`IL` inside
a region likewise leave history alone.

**`ED 3` clears it.** Programs that ask the terminal to drop scrollback
(`printf '\033[3J'`, `clear -x`) get exactly that, and `reset`/`RIS` clears it
too.

**Drag to travel, tap to return.** Drag vertically over the screen to move
through history line by line, with the cursor hidden while you are reading the
past. A `↓ N` pill appears in the corner showing how far back you are; one tap
snaps you to live output, and typing does the same thing automatically. New
output does not drag the view while you are reading, and the alt screen (`vim`,
`htop`) never touches history at all.

**Resizing behaves like a desktop terminal.** When the keyboard opens and the
grid shrinks, the cursor stays visible: rows are trimmed from the bottom while
there is room, and only the rows the cursor needs are pushed into scrollback.
The alt screen always trims from the bottom, because it has no history.

## Under the hood

- `TerminalModel` owns an `ArrayDeque<Array<TerminalCell>>`; `pushHistory` copies
  the row at its current width and evicts the oldest beyond `HISTORY_LIMIT`.
- `TerminalRuns.row(model, row)` and `TerminalRuns.historyRow(model, row)` share
  one run-builder, so a history row is coloured exactly like a live one.
- `buildView(model, offset, ...)` assembles the visible window from history plus
  the live grid; it is keyed on `terminalRevision`, `historySize` and `offset`, so
  repaints stay cheap.
- Eight new JVM tests: history fills on full-screen scroll, a scroll region does
  not fill it, `ED 3` empties it, the cap holds under 2,025 rows of output, a
  history row keeps its colour, shrinking keeps the cursor and pushes the top
  into history, shrinking trims the bottom when there is room, and the alt screen
  never fills history on resize.

## Verification

- 107 unit tests (99 + 8 new), 0 failures - GitHub Actions.
- Device matrix: API 34 and API 36, 15 instrumented tests each, 0 failures, 1
  documented skip (`RealProviderTest` when the free hosted model refuses the
  runner's IP).

Full evidence, including the two defects the physical Android 17 phone caught in
1.6.0, is in `docs/VERIFICATION.md`.
