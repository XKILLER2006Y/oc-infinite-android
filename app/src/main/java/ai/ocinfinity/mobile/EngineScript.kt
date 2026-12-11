package ai.ocinfinity.mobile

/**
 * The Termux bootstrap the phone runs. Pure on purpose: the exact text the user
 * copies is the exact text we execute, and both are unit-tested.
 */
object EngineScript {
    const val PORT = 4096
    const val HOME = "/data/data/com.termux/files/home"
    const val PREFIX = "/data/data/com.termux/files/usr"

    fun bootstrap(
        bundleUrl: String,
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
              pkg install -y nodejs-lts || { echo "node install failed"; exit 1; }
            fi

            if [ ! -f "$engineDir/app/opencode.js" ]; then
              echo "downloading engine bundle"
              pkg install -y curl tar >/dev/null 2>&1
              rm -rf "$engineDir/app" "$engineDir/bundle.tar.gz"
              curl -L --fail -o "$engineDir/bundle.tar.gz" "$bundleUrl" || { echo "bundle download failed"; exit 1; }
              mkdir -p "$engineDir/app"
              tar -xzf "$engineDir/bundle.tar.gz" -C "$engineDir/app" || { echo "bundle extract failed"; exit 1; }
            fi

            cd "$engineDir/app"
            if pgrep -f "opencode.js serve" >/dev/null 2>&1; then
              echo "engine already running"
              exit 0
            fi
            echo "starting engine on 127.0.0.1:$port"
            exec node ./opencode.js serve --hostname 127.0.0.1 --port $port
        """.trimIndent()
    }
}
