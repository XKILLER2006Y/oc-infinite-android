# OC Infinite 1.6.0 — the terminal is real, the interface grew up

Two things changed enough to earn a version bump.

## The terminal is an emulator, not a transcript

1.5.0 proved the shell: a real bionic PTY under the app's own uid. This release
makes what that shell paints actually visible.

- A Kotlin VT parser and cell grid replace the line-folding view. Cursor
  addressing, erase in display/line, insert and delete line/character, scroll
  regions with history, the alternate screen (`47`, `1047`, `1049`), and
  `CSI 6n`/`CSI c` replies.
- Colour is real: SGR 16, 256 and 24-bit, plus bold, italic, underline, strike,
  dim, reverse and hidden. DEC line drawing and wide CJK/emoji cells are handled
  with their own width table.
- Bytes are decoded incrementally, so a UTF-8 sequence split across two
  WebSocket frames no longer prints a replacement glyph.
- Bracketed paste and application cursor mode work, which is what `vim` and
  `less` check for.
- Input: a hardware keyboard sends Enter, Tab, Esc, arrows, Page keys and
  Ctrl+letter; a one-thumb bar sends esc, tab, ctrl, alt, `⌃C`, arrows, copy,
  paste and clear. Ctrl/alt latch for the next key, then release.

Out of scope, stated plainly: sixel, the kitty graphics protocol, and mouse
reporting. Those need a GPU surface, not a text grid.

## The interface was rebuilt around the OpenCode app

- One type ramp with tight tracking replaces the ad-hoc sizes; labels are mono,
  body is sans, and display text is one weight.
- Sessions read like the desktop app: a stable project avatar, the title on one
  line, then project · model · age in a single muted run.
- Every control that gets tapped is at least 44dp — search, session menus, send,
  permission buttons, terminal keys.
- Motion is gated on `ValueAnimator.areAnimatorsEnabled()`: with reduced motion
  or battery saver on, pulses, shimmer and the terminal cursor hold still.
- The terminal has a status rail that says connected, connecting, or the engine's
  error, instead of hiding it in a subtitle.
- New: open the terminal straight from the sessions header or the chat top bar.

## Install

1. Download `app-release.apk` (arm64). `app-release-x86_64.apk` is the emulator
   split.
2. Install and open. The engine is bundled; tap **Start engine**.
3. Add a provider key in Settings, then connect. Nothing leaves the phone unless
   you point the engine at a remote model.

## Verification

Nothing in this release was compiled on a user machine. GitHub Actions built the
APKs, ran the JVM suite and the instrumented suite; `docs/VERIFICATION.md` links
the runs, the test counts and the artifact hashes. The headline tests:

- `TerminalModelTest` — 26 cases covering the parser, grid, alternate screen,
  colours and replies.
- `TerminalFlowTest` — opens a real PTY through the engine, writes
  `ESC[2J ESC[1;1H OC_VT_OK`, and asserts the model's first row on a device.
- `PtyTest` — the 1.5.0 proof that `forkpty` survives Android's seccomp, kept
  green so packaging regressions fail loudly.
