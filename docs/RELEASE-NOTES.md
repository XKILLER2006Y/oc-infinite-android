# OC Infinite 1.7.0 - the terminal remembers, answers read like code

Three problems this release fixes, all of them things you notice on day two: a
terminal that forgot everything above the fold, answers whose links and tables
died in plain text, and text too small to read with an engine Android could
freeze.

## The terminal remembers

Scrollback, capped at 2,000 rows. `TerminalModel` keeps a row the moment
full-screen scrolling pushes it off the top, with its colours and attributes
intact. The cap is deliberate: a build log fits comfortably, and a runaway
`yes` cannot eat the phone's memory.

- Only full-screen scrolling counts. Scroll regions are how `vim` and `less`
  paint panes; those rows must not leak into the shell's history.
- `ED 3` (`printf '\033[3J'`, `clear -x`) empties it, and `reset` clears it too.
- Drag vertically to travel through history line by line, with the cursor hidden
  while you read the past. A `↓ N` pill shows how far back you are; one tap, or
  any keystroke, returns to live output.
- New output advances your offset instead of dragging the view, and the alt
  screen never touches history.
- Resizing follows xterm: when the keyboard opens, rows are trimmed from the
  bottom while there is room, and only the rows the cursor needs move into
  scrollback. The prompt stays on screen. Growing the window again adds blank
  rows instead of pulling rows back out of history — the same choice xterm makes
  when it does not reflow — so the row you scrolled past stays where it is.

## Answers render the way models write them

- Links are real links: markdown `[label](url)`, angle `<https://...>` and bare
  URLs open in the browser. Trailing prose punctuation is trimmed, and a closing
  paren stays only when the URL opened it.
- Ordered lists keep their numbers, indentation becomes depth, blockquotes get a
  lime rail, and `---` is a hairline rather than a list item.
- Pipe tables render as a scrollable grid with the alignment the separator asked
  for; a header without a separator stays prose, and a short row never throws.
- Inline bold, italic, code and strikethrough were already there; code blocks
  longer than 26 lines now collapse to 20 with a Show-all control, so one
  generated file no longer pushes the rest of the answer off screen.
- The parser stays forgiving mid-stream: an unterminated fence is still code.

## Terminal text and honest copy

- `A−`/`A+` in the key bar sets the grid between 9 and 20 sp and the choice
  survives restarts.
- Copy now hands over the whole transcript - scrollback plus the live screen -
  instead of only the visible page, with trailing blank rows trimmed and interior
  ones kept.

## The engine survives the screen going off

Settings has a Reliability section with the real state of Android's battery
optimization and a one-tap request to exempt the app. Foreground service plus
exemption is what keeps a long build alive on OEM Android; without it, ColorOS
and friends will freeze the engine the moment the screen sleeps.

## Hardening

The release also closes an audit of the whole app. The ones you can feel:

- A pairing link now asks before it adds a server. Before, a link opened in a
  browser could silently attach a server you did not choose.
- Removing a saved server asks first, and signing out stays signed out.
- Server tokens are sealed with the Android keystore rather than left in plain
  preferences; an existing install migrates on first read.
- A failed engine update rolls back instead of leaving a half-swapped bundle,
  and a stale port from a killed engine is reclaimed instead of blocking start.
- A permission banner disappears once anyone answers it, and two different
  sessions can no longer overwrite each other's notification.
- Reduced motion is honoured without restarting the app, SHOW/HIDE and the
  remove button meet the 44 dp touch target, and the status dot only pulses
  while the engine is actually starting.

## Verification

Every build in this release ran in GitHub Actions; nothing was compiled on a
user machine, and nothing here is hand-counted.

- Unit tests and both APKs: the `android` run for the release commit. It also
  asserts that the APK really carries the Node runtime, bash, ripgrep, git,
  both `pty.node` builds and the CA bundle before the artifact is uploaded.
- Device matrix: API 34 and API 36, **22 instrumented tests each, 0 failures, 1
  documented skip** (`RealProviderTest` when the free hosted model refuses the
  runner's IP). Run
  [48970719202](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48970719202).

The engine bundle and both Node runtimes are pinned by SHA-256 and verified
before they are unpacked into the APK, so a replaced or truncated release asset
fails the build instead of shipping. The CA bundle is vendored in the repository
for the same reason: what the build reads is what you can audit.

`app-release.apk` is a sideload build with minification off, not a store-ready
artifact. From 1.7.1 it is signed with the project's own release key, kept in
repository secrets, so later updates install straight over it. The release page
appends the signature the run actually produced; a fork or a local build without
the secret falls back to the debug key and says so.

> Installing 1.7.1 over a 1.7.0 build needs one uninstall first: 1.7.0 was
> debug-signed and Android refuses a signature change in place. Every release
> after this one installs normally.

Run IDs, the commit, artifact hashes and the two defects the physical Android 17
phone caught in 1.6.0 are in `docs/VERIFICATION.md`.
