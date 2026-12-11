"""Make the node-pty native addon lazy.

OpenCode Infinite's CLI requires @lydell/node-pty at module scope, so a bundle
without a bionic `.node` file cannot even print `--version`. The phone never
opens a terminal, so loading on first use is enough: the server starts, chat and
tools work, and only an actual terminal request fails.

Applied in CI to the upstream clone, never to a developer machine.
"""

import pathlib
import sys

path = pathlib.Path("packages/core/src/pty/pty.node.ts")
text = path.read_text()

old = (
    'const pty = createRequire(import.meta.url)(process.env.OPENCODE_NODE_PTY_PATH ?? "@lydell/node-pty") as {\n'
    "  spawn: typeof spawn\n"
    "}"
)
new = (
    "let pty: { spawn: typeof spawn } | undefined\n"
    "function loadPty() {\n"
    '  pty ??= createRequire(import.meta.url)(process.env.OPENCODE_NODE_PTY_PATH ?? "@lydell/node-pty")\n'
    "  return pty\n"
    "}"
)

if old not in text:
    sys.exit("pty.node.ts no longer matches the lazy-pty patch; update .github/scripts/patch-pty.py")

text = text.replace(old, new).replace("const proc = pty.spawn(", "const proc = loadPty().spawn(")
path.write_text(text)
print("patched pty.node.ts: native addon now loads on first use")
