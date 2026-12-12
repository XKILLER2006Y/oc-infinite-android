# OC Infinite 1.7.1 - the engine stops handing out its own keys

Three loose ends from 1.7.0, all of them quiet: commands the model ran could
read the engine's provider keys and password, `engine.log` could grow until the
disk noticed, and every build was signed with a throwaway debug key. This
release closes all three.

## The agent's shell no longer sees your keys

The engine runs on your phone with your credentials in its environment: the
provider keys you typed in Settings, and the random password that protects its
local API. The shell tool used to hand that whole environment to bash, so a
prompt injection in a repository only needed `printenv` to read them.

The engine now strips anything whose name looks like a credential before bash
starts: `*_KEY`, `*_TOKEN`, `*_SECRET`, `*_PASSWORD`, `*_PASSWD`,
`*_CREDENTIAL` and `OPENCODE_PASSWORD`. Commands still get `PATH`, `HOME`, git's
settings and the toolchain.

The interactive terminal is untouched. When you type in it you are the one
running commands, and you keep your own environment.

The rule matches on names, so a credential stored under an unusual name would
still pass; what ships covers everything this app sets plus the common
conventions. A device test in this release plants a sentinel provider key, asks
the mock model to run `env` through the shell tool, and fails if either the key
or the engine password appears while `PATH` does.

## The log cannot fill the phone

`engine.log` rotated at startup and then grew without a limit. A long session
with a chatty tool could fill storage between restarts. A pump thread now drains
the engine's output and, once the file passes 2 MB, keeps only the most recent
1 MB, cutting on a line boundary. The newest output is always what is on disk.

## Updates keep the same signature

Every CI run used to generate a fresh debug keystore, so installing a new build
over an old one could fail with `UPDATE_INCOMPATIBLE`.

From this release the APK is signed with the project's own 4096-bit key, held in
repository secrets and decoded only inside the build. The workflow runs
`apksigner` and fails unless the certificate says `CN=OC Infinite`, so a build
that lost the key cannot quietly ship. The release page appends the signature
the run actually produced.

> Moving from 1.7.0 to 1.7.1 needs one uninstall, because 1.7.0 was
> debug-signed and Android refuses a signature change in place. From 1.7.1 on,
> updates install over each other.

## Verification

Nothing was compiled on a user machine.

- Engine: [48973065051](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48973065051)
  built `engine-v0.3.0` from patched upstream sources, greps the scrub out of
  the built bundle, and publishes a tarball the app pins by SHA-256.
- Signature: [48972736585](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48972736585)
  - `apksigner verify --print-certs` reports `CN=OC Infinite`, and the build
  fails if it does not.
- Device: [48974398956](https://github.com/XKILLER2006Y/oc-infinite-android/actions/runs/48974398956)
  - API 34 and API 36, **23 instrumented tests each, 0 failures, 1 documented
  skip** (`RealProviderTest` when the hosted model refuses the runner's IP),
  including the credential test.

Run IDs, artifact hashes and the two API 34 test flakes found and fixed during
this release are in `docs/VERIFICATION.md`. The 1.7.0 notes are archived in
`docs/releases/1.7.0.md`.
