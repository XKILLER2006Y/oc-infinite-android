# OC Infinite 1.8.1 - the limit recovers even when the app missed it

1.8.0 moved rotation onto the phone, but the recovery had one dependency: the
daemon's watcher had to be alive and reading the engine's event stream at the
moment a free model answered "limit reached". Android can end that: the app
process is frozen or killed, the daemon goes with it, the service restarts, and
the failed step is already in the chat with no event left to watch. The chat
then sat on the error until the person noticed.

This release closes that gap from both ends.

## The app detects the exhausted message and hands it over

After each transcript refresh, when the newest message is the engine's
`provider.free-limit` failure (the typed error, or its "Free usage limit
reached" text), Auto is on, and the failure is under 30 minutes old, the app
calls a new daemon endpoint, `POST /recover`. The daemon's watcher owns the
rotation lock, the pending set and the resume; it changes the IP and posts the
continue message to the same session, exactly as it does for a live event. The
app never rotates on its own, and the same failure is handed over at most once
per 30 minutes; that record survives a restart in SharedPreferences.

## The route engine is supervised

The engine service now checks the daemon every 30 seconds on its worker thread.
If the daemon died while Node kept running, it is started again without
restarting the engine: the engine's proxy environment already points at the
gate, so rotation comes back with it.

## The resume contract is now tested

`infinite.yml` gained a host test job, and a daemon release is published only
after it passes. A Rust test feeds a `session.step.failed` `provider.free-limit`
event through `limit_session`, resumes against a sidecar-shaped mock, and
asserts that the POST to `/api/session/<id>/synthetic` carries the continue
text, `autoResume: true` and the engine's Basic credential.

The same job caught a real defect: the curl shim completed `-w %{http_code}`
only at the end of the process, so a status-only check read the literal format
string. `-o`, `-w`, `%{http_code}` and `-f` are now completed inside the tested
fetch, which restores the status-based proxy and IP checks PROXY and SOCKS use.

## What is pinned

- route engine release `infinite-v0.1.1`
  (arm64 `c57556c0886928a90bfd6a939c4090c95b3619b41cd89c46ecc14420cb7b0886`,
  x86_64 `9fd323611362c700d33790ac4bd3656dc7da207fdcc0e58117097013a82400cc`)
- `infinite-core` at commit `d73724065723d054428375c37ca5acfce412f0b2`

Package `1.8.1`, versionCode 11. Install over 1.8.0; the signing key is
unchanged and no uninstall is needed.

## Not hardware-verified

The OnePlus 11R was not attached for this release. The emulator matrix and the
host tests are green; a real free limit, a real rotation and a recovery that
started while the app was backgrounded still need the checklist pass.
`docs/DEVICE-CHECKLIST.md` carries the steps.
