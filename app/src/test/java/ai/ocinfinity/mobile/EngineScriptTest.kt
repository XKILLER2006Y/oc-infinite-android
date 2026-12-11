package ai.ocinfinity.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineScriptTest {
    private val script = EngineScript.bootstrap("https://example.test/engine.tar.gz", "local-secret")

    @Test
    fun `installs node before downloading the bundle`() {
        val install = script.indexOf("pkg install -y nodejs-lts")
        val download = script.indexOf("curl -L --fail")
        assertTrue("node install must come first", install in 0 until download)
    }

    @Test
    fun `downloads the published bundle once`() {
        assertTrue(script.contains("https://example.test/engine.tar.gz"))
        assertTrue(script.contains("if [ ! -f \"${EngineScript.HOME}/.oc-infinite/app/${EngineScript.ENTRY}\" ]"))
    }

    @Test
    fun `runs from the termux home so projects are not the bundle`() {
        assertTrue(script.contains("cd \"${EngineScript.HOME}\""))
        assertTrue(script.contains("serve --hostname 127.0.0.1 --port ${EngineScript.PORT}"))
    }

    @Test
    fun `enables node sqlite on runtimes that still gate it`() {
        assertTrue(script.contains("require(\"node:sqlite\")"))
        assertTrue(script.contains("--experimental-sqlite"))
    }

    @Test
    fun `does not double start an engine`() {
        assertTrue(script.contains("/proc/[0-9]*"))
        assertTrue(!script.contains("pgrep"))
    }

    @Test
    fun `stop kills only node processes running the engine`() {
        val stop = EngineScript.stopScript()
        assertTrue(stop.contains("/proc/[0-9]*"))
        assertTrue(stop.contains("comm"))
        assertTrue(stop.contains("/cmdline"))
        assertTrue(stop.contains("opencode.mjs serve"))
        assertTrue(stop.contains("kill "))
        assertTrue(!stop.contains("pgrep"))
    }

    @Test
    fun `logs to a file the user can read`() {
        assertTrue(script.contains("exec >>\"${EngineScript.HOME}/.oc-infinite/engine.log\" 2>&1"))
    }

    @Test
    fun `custom port is honoured`() {
        val custom = EngineScript.bootstrap("https://example.test/e.tgz", "local-secret", port = 5000)
        assertTrue(custom.contains("--port 5000"))
    }

    @Test
    fun `engine is started with the local credential`() {
        val export = script.indexOf("export OPENCODE_PASSWORD='local-secret'")
        val exec = script.indexOf("exec node ")
        assertTrue("password must be exported before node starts", export in 0 until exec)
    }
}
