# OC Infinite 1.8.3 - what a phone actually needs from the desktop

1.8.2 made the panel honest. This release adds the three things from the desktop
that a phone can run and would miss, and leaves out the ones that only make sense
with a keyboard or a second app.

## Fix connection

The desktop's doctor, as a button. It checks the exit address first, and a route
that answers is left exactly as it is: `check_ip` restarts only a tunnel that is
gone (Tor, Psiphon, Lantern, URnetwork), never one that is merely slow. When
nothing answers it takes the rotation lock and repairs.

The desktop's dialog always runs Auto. Here the repair follows what the person
chose: Auto when Auto is on, and otherwise the route picked by name. A phone that
lost Wi-Fi for a minute should not silently swap a working URnetwork login for
WARP.

## Recent changes, kept where the change happens

The desktop keeps its last ten changes in the renderer's local storage. Android
can kill the app between a rotation and the next launch, and the daemon is the
party that performs the change, so the daemon keeps them:
`$HOME/.local/state/opencode-infinite/history.json`, ten at most, newest first,
each `{at, mode, ok, ip}`. Every switch, **New IP**, **Fix connection** and a
doctor check that found the route healthy is recorded; `/state` carries the list
and the panel shows it with the time and the address that answered.

## Download a list

The desktop's Advanced tab can pull a proxy list from a URL. `POST /fetch-list`
hands the URL to the engine's `fetch_list`, which accepts only `http`/`https`,
caps the body at 2 MB and gives up after 10 s. What arrives is appended to the
proxy box, shown before it is saved, and saved with it — the panel never writes a
list the person has not seen.

## What is still not here, and why

- **Psiphon, Lantern, Tor, Mullvad, Windscribe** — a route that needs a tunnel
  program an APK cannot carry. The panel names them instead of failing at them.
- **A setup wizard** — the panel is the wizard: Auto is one tap and it reports
  what it found.
- **The AGENTS.md editor** — a long instruction file on a phone keyboard is worse
  than the default the daemon already syncs.
- **A token readout in the chat header** — the panel shows the totals, and the
  header on a phone has no room for a second number.

## What keeps it honest

Six daemon host tests, including the ring that keeps the newest ten changes and
`/state` carrying them, and `fetch_list` refusing a `file://` URL. The JVM test
reads a full payload — history included — back through `InfiniteState.fromJson`.

## What is pinned

- route engine release `infinite-v0.1.3`
  (arm64 `02bbd500b004f4f2b1ba71f398d8fbbe81d6494ecdc3c250096f0780f530b407`,
  x86_64 `e4bb868279a878050a0fa7fb4170df6fee91fcd6a6c78902cfd550d62c1366c4`)
- `infinite-core` at commit `d73724065723d054428375c37ca5acfce412f0b2`

Package `1.8.3`, versionCode 13. Install over 1.8.2; the signing key is
unchanged and no uninstall is needed.

## Not hardware-verified

The OnePlus 11R is still detached. The emulator matrix (167 unit tests), the JVM
tests and the six daemon host tests are green, but **Fix connection** against a
real dropped Wi-Fi, a real list download and the history across a process kill
have not been run on a phone. `docs/DEVICE-CHECKLIST.md` carries the rows.
