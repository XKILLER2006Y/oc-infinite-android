# Physical-device checklist

The CI matrix is two emulators. That catches layout, API and engine regressions,
but it cannot feel a real phone: OEM battery killers, thermal throttling, a
storage chip under load, or a fingerprint sensor waking the app. This is the
ten-minute pass that closes that gap on hardware the project actually ships to.

Do it once per release on a real phone, and paste the result into the release
issue or a comment on the tag. A release that has not had this pass is still
shipped by the emulators - say so, rather than implying hardware proof.

Results for 1.7.1, 1.9.1, 1.9.2, 1.9.3 and 1.9.4 on a OnePlus 11R:
[`DEVICE-RESULTS.md`](DEVICE-RESULTS.md). The 1.9.1 pass found four app defects
and two route findings; 1.9.2 carries the app fixes, 1.9.3 carries the engine
that owns the route findings, and 1.9.4 fixes the card that the engine's honesty
exposed. Proxy, SOCKS5, Download a list, Tor through Orbot and the four
desktop-program rows are still NOT RUN, and battery and storage are still NOT
MEASURED - the table says so per row instead of borrowing the emulator's result.

## Record this first

- Phone model, Android version, build number
- Release tag and the APK SHA-256 you installed
- Whether it was a clean install or an update over a previous release

## Checks

| Check | Pass criteria |
|---|---|
| Install | `adb install -r` succeeds over a project-signed build; from a 1.7.0-or-earlier build, one uninstall then install succeeds |
| Cold start | Fresh install, tap **Start engine**: engine answers and the UI connects. Record the seconds; the CI budget is 90 s, a real phone should be well under 30 s |
| Warm start | Stop and start again: ready in a few seconds, no duplicate engine process (`pidof` shows one) |
| Font size | Settings -> Display -> largest font. Every control on Connect, Chat, Settings and Terminal exists and scrolls into view; nothing clips mid-word |
| Landscape | Rotate on Connect and Chat. Composer, send and terminal keys remain reachable |
| Dark and light | Both themes render readable text; no white flash when opening a sheet |
| Agent loop | Add a provider key, ask for a shell command. Permission prompt appears, result returns, answer streams |
| Terminal | Run `ls`, then `vim` or `htop`, resize with the keyboard, scroll back, copy the transcript. No corrupted rows after resize |
| Route rotation | Settings -> Model providers as usual, then Infinite: pick **WARP**, wait for "connected" and an exit IP; tap **New IP**, confirm the address changes and a chat still answers. Then force a free-limit answer and confirm the engine changes the route and resumes the same chat. Phone-side, with no PC attached |
| Limit after a freeze | With Auto on and a free model, send a prompt, background the app until the limit lands, then reopen. The chat continues on its own: a new exit IP, the continue message, no tap. Force-stop the app first and repeat; the service should bring the daemon back |
| Route modes | Switch Auto, WARP and None. The engine stays connected across each switch (the gate holds requests), and None goes direct |
| Proxy and SOCKS5 | Infinite -> **More options**: paste one working `host:port` proxy and one working SOCKS5 server, pick Proxy, then SOCKS5. Each reports an exit IP, a chat answers, and **New IP** moves to another entry of the same list |
| URnetwork | Pick URnetwork: a free account is created on first use and an exit IP appears. If the API refuses, the panel says so instead of hanging |
| Options round-trip | After setting exit country, fast mode, an address count and a change-IP URL, close and reopen the panel. Every field shows what was saved. Then **Forget used addresses** and confirm the count goes to zero |
| Auto-rotate off | Turn **Auto-rotate on a spent route** off, force a free-limit answer: the chat stays on the limit and no rotation starts. Turn it on, force another limit: it recovers. This is the switch 1.8.1 wired to the wrong option |
| Fix connection | With a route connected, tap **Fix connection**: the exit address must stay the same. Then turn Wi-Fi off (the tunnel drops), tap it again: the route comes back on its own and the new address is reported |
| Download a list | **More options** -> Proxy list -> paste a plain-text list URL and tap **Add**: the lines appear in the box, then **Save**. A `file://` URL must be refused with a message |
| Change history | Switch routes twice and tap **New IP**, then force-stop the app and reopen Infinite: the same entries are still listed, newest first, ten at most |
| Auto JB | Settings -> Auto JB: turn it on, apply a rule ("answer in one line"), ask a question and confirm the answer follows it. Save the set as a preset, switch to another, force-stop the app and reopen: the same preset is still active |
| Provider lanes | Infinite -> Provider lanes: save a key (or an OmniRoute URL), **Restart engine**, and confirm the lane's models list. With no key, the lane still shows its models and the sheet says no key is saved |
| Route diagnostics | **Copy diagnostics** from the panel: the clipboard holds the state, the options, the change history, the last status lines, both provider lanes and the tails of both logs |
| First run | Fresh install, open Infinite: the setup page lists what this phone has, and **Use Auto** arms Auto-rotate and picks Auto. Settings -> **Run the first-run setup again** opens the same page |
| Health pass | With Auto-rotate off on a named route, turn Wi-Fi off until the route dies and leave the panel open for about a minute: the route comes back with no tap. With Auto-rotate on, repeat: no doctor run during the recovery |
| Tunnel apps | Install Orbot, start it, then Infinite -> **Use Tor**: the SOCKS5 route connects through 9050 and reports an exit IP. With Orbot stopped the button says to start it. With a VPN app active, the panel says the phone is already routed |
| Quick Settings tile | Add **Change IP** to the shade (Edit tiles). Its subtitle names the mode and the exit address while the engine runs, and says to open the app when it is stopped. A tap changes the address and the subtitle follows; the panel shows the same address and a new history entry |
| Notification action | With the engine running in the background, open the engine notification and tap **New IP**: the body shows the answer for a few seconds ("New address …"), the address really changed, and the app shows the same change when opened. With the engine stopped, the action leaves a **Route** notification and no started service remains (`dumpsys activity services` shows none) |
| Background | Send a long prompt, lock the screen for five minutes. Notification arrives; tapping opens that session. Engine still answers afterwards |
| Battery | Engine idle, screen off, one hour. Record the percentage drop; expect low single digits with the exemption granted |
| Storage | Browse a 200 MB folder, run a long session, then check app storage growth is bounded and `engine.log` is at most 2 MB |
| Reboot | Reboot with the engine stopped, open the app: it reports stopped, starts normally, no stale port error |
| Update | Install the next build over this one without uninstalling. Signature and data survive |

## If something fails

Collect `adb logcat -d > logcat.txt`, the app's diagnostics bundle from Settings,
and the step that failed. Open an issue with the record above and the two files.
A red checklist item is more useful than a green claim.
