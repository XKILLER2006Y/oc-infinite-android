package ai.ocinfinity.mobile

import java.io.File

/**
 * Tools shipped inside the APK as native libraries. Android only lets an app
 * exec from its native library directory, and the packer only accepts
 * `lib*.so` names, so each binary is stored under a lib name and exposed to the
 * engine through a symlink in `$HOME/bin`.
 */
object Toolchain {
    const val BASH = "libbash_exec.so"
    const val NODE = "libnode_exec.so"
    const val RIPGREP = "librg_exec.so"
    const val GIT = "libgit_exec.so"
    const val GIT_REMOTE_HTTP = "libgit_remote_http_exec.so"

    /**
     * link name in $HOME/bin -> target. A relative target lives in the app's
     * native library directory; an absolute one is a system binary.
     */
    val LINKS: List<Pair<String, String>> = listOf(
        "bash" to BASH,
        "node" to NODE,
        "rg" to RIPGREP,
        "git" to GIT,
        "git-remote-http" to GIT_REMOTE_HTTP,
        "git-remote-https" to GIT_REMOTE_HTTP,
        "sh" to systemSh(),
    )

    /** Binaries the agent's tools need. Diagnostics reports each one. */
    val REQUIRED: List<String> = listOf(BASH, RIPGREP, GIT, GIT_REMOTE_HTTP)

    fun isSystemLink(target: String): Boolean = target.startsWith("/")

    /** Toybox sh is always present; it is the fallback when bash is missing. */
    fun systemSh(): String = "/system/bin/sh"

    /** Toybox kill stops an engine orphaned by a previous app process. */
    fun systemKill(): String = "/system/bin/kill"
}

/**
 * The environment the engine and every command it runs inherit.
 *
 * Pure so it can be unit-tested without an Android device; [EngineRuntime]
 * creates the directories and symlinks it names.
 */
object EngineEnv {
    fun build(
        home: String,
        nativeDir: String,
        cacheDir: String,
        password: String,
        certificate: String?,
        providerKeys: Map<String, String>,
        shell: String,
        ptyPath: String? = null,
    ): Map<String, String> {
        val bin = "$home/bin"
        val env = linkedMapOf(
            "HOME" to home,
            "TMPDIR" to cacheDir,
            "XDG_CACHE_HOME" to "$cacheDir/xdg",
            // $HOME/bin first: bash, rg and git. Then the system's toybox
            // applets, which the model's commands (ls, cat, sed, find) use.
            "PATH" to "$bin:/system/bin:/system/xbin",
            // The shell tool asks the engine for the user's shell; bash is what
            // it finds and what the model's command syntax expects.
            "SHELL" to shell,
            "TERM" to "dumb",
            "NO_COLOR" to "1",
            "PAGER" to "cat",
            "GIT_EXEC_PATH" to bin,
            "GIT_PAGER" to "cat",
            "GIT_TERMINAL_PROMPT" to "0",
            "GIT_CONFIG_NOSYSTEM" to "1",
            "GIT_TEMPLATE_DIR" to "$home/git-templates",
            "LD_LIBRARY_PATH" to nativeDir,
            "OPENCODE_PASSWORD" to password,
        )
        // The engine's lazy PTY loader reads this; without it, terminals stay
        // disabled and everything else works.
        ptyPath?.let { env["OPENCODE_NODE_PTY_PATH"] = it }
        certificate?.let {
            env["SSL_CERT_FILE"] = it
            env["SSL_CERT_DIR"] = File(it).parent.orEmpty()
            // Git talks to HTTPS through libcurl, which honours this even when
            // the OpenSSL default trust file is missing on Android.
            env["GIT_SSL_CAINFO"] = it
        }
        providerKeys.forEach { (name, value) ->
            if (value.isNotBlank()) env[name] = value
        }
        return env
    }
}
