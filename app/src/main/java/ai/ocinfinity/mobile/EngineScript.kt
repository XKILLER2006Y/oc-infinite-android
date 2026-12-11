package ai.ocinfinity.mobile

/**
 * The Termux bootstrap the phone runs. Pure on purpose: the exact text the user
 * copies is the exact text we execute, so the two can never drift.
 */
object EngineScript {
    const val PORT = 4096
    const val HOME = "/data/data/com.termux/files/home"
    const val PREFIX = "/data/data/com.termux/files/usr"
    const val ENTRY = "opencode.mjs"

    /** Stops any engine process without procps: Termux base images have no pgrep. */
    fun stopScript(): String = """
        for p in /proc/[0-9]*; do
          pid=${'$'}{p#/proc/}
          [ "$(cat "${'$'}p/comm" 2>/dev/null)" = "node" ] || continue
          if tr '\0' ' ' < "${'$'}p/cmdline" 2>/dev/null | grep -q "opencode.mjs serve"; then
            echo "stopping engine ${'$'}pid"
            kill "${'$'}pid" 2>/dev/null || true
          fi
        done
    """.trimIndent()

    fun bootstrap(
        bundleUrl: String,
        password: String,
        home: String = HOME,
        prefix: String = PREFIX,
        port: Int = PORT,
    ): String {
        val engineDir = "$home/.oc-infinite"
        return """
            set -u
            mkdir -p "$engineDir"
            exec >>"$engineDir/engine.log" 2>&1
            echo "=== $(date) start ==="

            if [ ! -x "$prefix/bin/node" ]; then
              echo "installing node"
              pkg update -y >/dev/null 2>&1 || true
              pkg install -y nodejs-lts || { echo "node install failed"; exit 1; }
            fi
            echo "node $(node --version 2>/dev/null || echo missing)"

            if [ ! -f "$engineDir/app/$ENTRY" ]; then
              echo "downloading engine bundle"
              pkg install -y curl tar >/dev/null 2>&1
              rm -rf "$engineDir/app" "$engineDir/bundle.tar.gz"
              curl -L --fail -o "$engineDir/bundle.tar.gz" "$bundleUrl" || { echo "bundle download failed"; exit 1; }
              mkdir -p "$engineDir/app"
              tar -xzf "$engineDir/bundle.tar.gz" -C "$engineDir/app" || { echo "bundle extract failed"; exit 1; }
            fi

            if [ ! -f "$engineDir/app/$ENTRY" ]; then
              echo "bundle is missing $ENTRY"
              exit 1
            fi
            if ! node -e 'require("node:sqlite")' >/dev/null 2>&1; then
              if node --experimental-sqlite -e 'require("node:sqlite")' >/dev/null 2>&1; then
                sqlite_flag="--experimental-sqlite"
              fi
            fi
            # A previous start may still be alive with an older password.
            ${stopScript()}
            echo "starting engine on 127.0.0.1:$port (sqlite: ${'$'}{sqlite_flag:-builtin})"
            export OPENCODE_PASSWORD='$password'
            # Run from the Termux home, not the bundle directory: the agent's
            # project defaults to the user's files, not its own install tree.
            cd "$home"
            exec node ${'$'}sqlite_flag "$engineDir/app/$ENTRY" serve --hostname 127.0.0.1 --port $port
        """.trimIndent()
    }
}
