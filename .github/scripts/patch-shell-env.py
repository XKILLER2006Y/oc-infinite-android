"""Keep the engine's credentials out of commands the model runs.

`Shell.create` hands `process.env` to every bash it spawns, so a prompt
injection in a repository only needs to run `printenv` to read the provider keys
and `OPENCODE_PASSWORD`. The interactive terminal is a different path (node-pty,
opened by the person typing), so scrubbing here narrows what an agent command can
read without taking the credentials away from the user's own terminal.

The match is by name, because the value is not knowable here: any variable that
ends in `_KEY`, `_TOKEN`, `_SECRET`, `_PASSWORD`, `_PASSWD` or `_CREDENTIAL`, and
`OPENCODE_PASSWORD` itself. A provider whose key lives in a differently named
variable is not covered; name it `*_API_KEY` or the engine config cannot tell it
apart from ordinary settings either.

Applied in CI to the upstream clone, never to the vendored tree.
"""

import pathlib
import sys

path = pathlib.Path("packages/core/src/shell.ts")
text = path.read_text()

create = '      const create = Effect.fn("Shell.create")(function* <E = never, R = never>('

helper = """      // Commands the model runs must not inherit the engine's credentials.
      const SECRET_ENV = /(^OPENCODE_PASSWORD$|_(KEY|TOKEN|SECRET|PASSWORD|PASSWD|CREDENTIAL)$)/i
      const scrubEnv = (env: NodeJS.ProcessEnv) => {
        const out: NodeJS.ProcessEnv = {}
        for (const key of Object.keys(env)) if (!SECRET_ENV.test(key)) out[key] = env[key]
        return out
      }

""" + create

base_old = """        const baseEnv = target.local
          ? ((Schema.is(SessionSchema.ID)(sessionID) ? yield* environments.get(sessionID) : undefined) ?? process.env)
          : undefined"""

base_new = """        const baseEnv = target.local
          ? scrubEnv(
              (Schema.is(SessionSchema.ID)(sessionID) ? yield* environments.get(sessionID) : undefined) ?? process.env,
            )
          : undefined"""

if create not in text:
    sys.exit("shell.ts no longer matches the shell-env patch; update .github/scripts/patch-shell-env.py")

text = text.replace(create, helper, 1)

if base_old not in text:
    sys.exit("shell.ts no longer matches the shell-env patch; update .github/scripts/patch-shell-env.py")

text = text.replace(base_old, base_new, 1)

if "?? process.env)" in text:
    sys.exit("shell.ts still passes process.env straight through; the patch is incomplete")

path.write_text(text)
print("patched shell.ts: agent commands get a scrubbed environment")
