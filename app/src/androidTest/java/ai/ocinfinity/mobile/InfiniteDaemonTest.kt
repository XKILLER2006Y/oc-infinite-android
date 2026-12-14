package ai.ocinfinity.mobile

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit

/**
 * The phone's route engine, on the device: the daemon answers, the gate it owns
 * tunnels a CONNECT, and the WARP tunnel is shipped and executable.
 *
 * The external network is not required: the gate is proven against a loopback
 * echo server, which is the part the engine depends on for every request.
 */
@RunWith(AndroidJUnit4::class)
class InfiniteDaemonTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Before
    fun setUp() {
        // Every test class runs in one instrumentation process, and `start`
        // adopts an engine that is already alive - which skips the route engine
        // this class is about. Run 49281853306 failed here on `route engine not
        // running: null` because the class before it left a child behind.
        EngineService.stop(context)
        runCatching { context.stopService(android.content.Intent(context, EngineService::class.java)) }
        EngineRuntime.stop()
        InfiniteDaemon.stop()
        awaitEngineClosed()
    }

    @After
    fun tearDown() {
        EngineRuntime.stop()
        InfiniteDaemon.stop()
    }

    /** The port must be free before a start: an adopted child answers as ours. */
    private fun awaitEngineClosed() {
        val deadline = System.currentTimeMillis() + 30_000
        while (System.currentTimeMillis() < deadline && enginePortOpen()) Thread.sleep(150)
    }

    private fun enginePortOpen(): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", EngineRuntime.PORT), 200) }
        true
    }.getOrElse { false }

    @Test(timeout = 120_000)
    fun theRouteEngineStartsAndReportsItself() {
        assumeTrue("this build has no route engine", InfiniteDaemon.available(context))
        // Starting the engine is what enables the route engine in the app; the
        // daemon must be up first, or the engine has no proxy to talk through.
        assertTrue("engine failed to start: ${EngineRuntime.lastError}", EngineRuntime.start(context).isSuccess)

        // `start` returns before Node binds the port, so the daemon's `engine`
        // field is only meaningful once the server has answered.
        val engine = EngineManager(context)
        val deadline = System.currentTimeMillis() + 60_000
        while (System.currentTimeMillis() < deadline && engine.probe().status != EngineStatus.Running) {
            Thread.sleep(300)
        }
        assertEquals("the engine never answered", EngineStatus.Running, engine.probe().status)

        assertTrue("route engine not running: ${InfiniteDaemon.lastError}", InfiniteDaemon.health(context))
        assertTrue("the proxy gate is not listening", gateOpen())

        val state = InfiniteDaemon.state(context)
        Log.i(TAG, "state: $state")
        assertTrue("daemon not running: $state", state.running)
        assertTrue("the engine is not reachable: $state", state.engine)
        assertTrue("mode missing: $state", state.mode.isNotBlank())
    }

    @Test(timeout = 120_000)
    fun theGateTunnelsAConnectEvenInNone() {
        assumeTrue("this build has no route engine", InfiniteDaemon.available(context))
        assertTrue("route engine failed to start: ${InfiniteDaemon.lastError}", InfiniteDaemon.start(context).isSuccess)
        // None is a direct connection; the gate must still carry the tunnel, or
        // every engine request would fail the moment a mode is off.
        val none = InfiniteDaemon.setMode(context, "NONE")
        assertTrue("mode NONE was refused: $none", none.optBoolean("ok"))
        assertTrue("the proxy gate is not listening", gateOpen())

        ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1")).use { echo ->
            echo.soTimeout = 15_000
            val worker = Thread {
                runCatching {
                    echo.accept().use { peer ->
                        peer.soTimeout = 15_000
                        peer.getOutputStream().write("pong".toByteArray())
                        peer.getOutputStream().flush()
                    }
                }
            }
            worker.isDaemon = true
            worker.start()

            Socket().use { client ->
                client.connect(InetSocketAddress("127.0.0.1", 18120), 3_000)
                client.soTimeout = 15_000
                val head = "CONNECT 127.0.0.1:${echo.localPort} HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n"
                client.getOutputStream().write(head.toByteArray())
                client.getOutputStream().flush()

                val reply = ByteArray(128)
                val read = client.getInputStream().read(reply)
                assertTrue("the gate closed the tunnel", read > 0)
                val text = String(reply, 0, read)
                Log.i(TAG, "gate reply: ${text.lineSequence().first()}")
                assertTrue("the gate refused the tunnel: $text", text.startsWith("HTTP/1.1 200"))
            }
            worker.join(TimeUnit.SECONDS.toMillis(15))
        }
    }

    @Test(timeout = 60_000)
    fun theWarpTunnelShipsAndIsExecutable() {
        assumeTrue("this build has no route engine", InfiniteDaemon.available(context))
        val bin = EngineRuntime.binDir(context)
        val tunnel = File(bin, "wireproxy")
        assertTrue("wireproxy link missing from $bin", tunnel.canExecute())
        // The name infinite-core resolves first for this ABI.
        val arch = if (android.os.Build.SUPPORTED_ABIS.firstOrNull() == "x86_64") "x64" else "arm64"
        assertTrue(
            "wireproxy-linux-$arch link missing from $bin",
            File(bin, "wireproxy-linux-$arch").canExecute(),
        )
        // And the engine has to find the same file from its resource dirs.
        assertTrue("route engine failed to start: ${InfiniteDaemon.lastError}", InfiniteDaemon.start(context).isSuccess)
        val state = InfiniteDaemon.state(context)
        assertTrue("the route engine does not see the tunnel: $state", state.warpReady)
        assertTrue("an absent IP must not leak the sentinel: $state", state.ip == null || !state.ip.startsWith("{"))
    }

    @Test(timeout = 90_000)
    fun optionsRoundTripThroughTheDaemon() {
        assumeTrue("this build has no route engine", InfiniteDaemon.available(context))
        assertTrue(InfiniteDaemon.start(context).isSuccess)
        val raw = InfiniteDaemon.setOptions(context, JSONObject().put("rotateForever", false))
        Log.i(TAG, "options: $raw")
        assertTrue("options were refused: $raw", raw.optBoolean("ok"))
        val state = InfiniteDaemon.state(context)
        assertTrue("state has no mode: $state", state.mode.isNotBlank())
        assertTrue("rotateForever did not stick: $state", !state.rotateForever)
    }

    private fun gateOpen(): Boolean = runCatching {
        Socket().use { it.connect(InetSocketAddress("127.0.0.1", 18120), 500) }
        true
    }.getOrElse { false }

    companion object {
        private const val TAG = "InfiniteDaemonTest"
    }
}
