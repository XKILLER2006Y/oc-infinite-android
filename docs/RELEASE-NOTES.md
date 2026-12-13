# OC Infinite 1.8.2 - the panel is the desktop panel

Two things were true after 1.8.1, and both mattered more than the missing
polish. The Auto-rotate switch on the phone was wired to the wrong option: it
showed the state and changed nothing, so the free-limit reset could not be
turned off - or honestly turned on - from the app. And the panel offered
Psiphon, Lantern and Tor, three routes this APK cannot run, while hiding
URnetwork, Proxy and SOCKS5, three it can.

## The switch now arms the recovery

`infinite-core` keeps two different flags. `auto` arms the watcher: with it off,
`trigger_rotate_async` refuses to rotate at all. `autoRoute` only records that
Auto picked the route in use, so the bar can keep showing Auto. The panel's
switch carried `autoRoute`, which meant flipping it wrote bookkeeping and left
the real switch untouched. It now carries `auto`, the state card shows
`Auto-rotate: armed` or `off` from the daemon, and `/options` accepts it. Off
means a spent route stays spent, which is what the hint has always said.

## The route list is the routes this build has

| shown | what it runs on |
| --- | --- |
| Auto | `AUTO_ORDER`: WARP first, the first route that connects |
| WARP | bundled `wireproxy`, Cloudflare registration in `warp_direct.rs` |
| URnetwork | hosted HTTP proxy, `api.bringyour.com` |
| Proxy | your list, or the free list, through the local gate |
| SOCKS5 | your servers, through the loopback bridge |
| None | direct |

Psiphon, Lantern, Tor, Mullvad and Windscribe drive a separate tunnel program
the desktop installer ships. An APK cannot exec a binary it does not carry, so
those five are named in one line under the list instead of being offered as a
choice that fails after a minute of waiting.

## The rest of the desktop's controls, under "More options"

- **Exit country** - two letters, filters free proxies by country.
- **Fast mode** - send "continue" as soon as the IP changes (about 3-4 s) instead
  of probing it first (about 7 s).
- **Addresses per rotation** - 15 to 50, with **Keep rotating** to ignore the
  count.
- **Change-IP URL** - a provider URL that rotates on open.
- **Proxy list** and **SOCKS5 servers** - the boxes Proxy and SOCKS5 read, saved
  and re-applied when that route is already the one in use.
- **WARP engine** - Automatic or the built-in tunnel, and **Reinforced WARP** for
  Wi-Fi that keeps dropping the tunnel.
- **Resume a goal after the limit** - `autoResumeGoal`, off by default.
- **Forget used addresses** - `clearBurned`, for a free list the provider changed.
- **Restore defaults** - the free proxy list, Auto-rotate on, Fast mode off; the
  route, the SOCKS list and the change-IP URL are the person's own and stay.

The state card also shows token totals: every chat so far, and the ones on the
address in use, read from the daemon's tracker.

## What keeps it honest

The daemon's host tests now assert that `/state` carries every key the panel
reads, and that the stored forms come back (a proxy list normalized to
`http://host:port`, a SOCKS server to `socks5://host:port`); a key that stops
arriving would leave a control showing a default while the daemon still held the
real value. `clearBurned` is tested the same way. On the app side, a JVM test
reads a full `/state` payload through `InfiniteState.fromJson` and checks every
field, the token split, the `undefined` sentinel and the bare-boolean `warp`
answer.

## What is pinned

- route engine release `infinite-v0.1.2`
  (arm64 `539827f84a6f4fb378c6776b61496e7048533b7b69515a3a1e2522d8ac3b6c11`, x86_64 `6e0d5ed357144f15ad0322118cc62f205c16196473df25e542d34a8652f2283b`)
- `infinite-core` at commit `d73724065723d054428375c37ca5acfce412f0b2`

Package `1.8.2`, versionCode 12. Install over 1.8.1; the signing key is
unchanged and no uninstall is needed.

## Not hardware-verified

The OnePlus 11R is still detached. The emulator matrix, the JVM tests and the
daemon host tests are green, but a real free limit, a real rotation, and the
URnetwork, Proxy and SOCKS5 routes have not been run on a phone.
`docs/DEVICE-CHECKLIST.md` carries the steps.
