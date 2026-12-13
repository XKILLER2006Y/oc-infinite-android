package ai.ocinfinity.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.net.InetSocketAddress
import java.net.Socket

/**
 * The desktop's route list includes Psiphon, Lantern, Tor, Mullvad and
 * Windscribe, which it drives through tunnel programs it ships. An APK cannot
 * ship those, but Android users usually have the app instead — and a VPN app
 * routes the whole phone, so the engine follows it without a proxy. Tor is the
 * exception that can still be a route of its own: Orbot exposes a SOCKS5 port,
 * and the SOCKS route already knows how to use one.
 */
object RouteExtras {
    data class Tunnel(
        val id: String,
        val name: String,
        val pkg: String,
        /** What the app does once it is running, in the panel's words. */
        val note: String,
    )

    val TUNNELS: List<Tunnel> = listOf(
        Tunnel(
            id = "TOR",
            name = "Tor",
            pkg = "org.torproject.android",
            note = "Orbot. Start its VPN or SOCKS mode; the panel then connects through 127.0.0.1:9050.",
        ),
        Tunnel(
            id = "PSIPHON",
            name = "Psiphon",
            pkg = "com.psiphon3",
            note = "Routes the whole phone while it runs, so the engine follows it.",
        ),
        Tunnel(
            id = "LANTERN",
            name = "Lantern",
            pkg = "org.getlantern.lantern",
            note = "Routes the whole phone while it runs, so the engine follows it.",
        ),
        Tunnel(
            id = "MULLVAD",
            name = "Mullvad",
            pkg = "net.mullvad.mullvadvpn",
            note = "Routes the whole phone while it runs; pick the server in Mullvad.",
        ),
        Tunnel(
            id = "WINDSCRIBE",
            name = "Windscribe",
            pkg = "com.windscribe.vpn",
            note = "Routes the whole phone while it runs; pick the server in Windscribe.",
        ),
    )

    private const val ORBOT_PORT = 9050

    /** The tunnel apps this phone actually has, in the desktop's order. */
    fun installed(context: Context): List<Tunnel> =
        TUNNELS.filter { isInstalled(context, it.pkg) }

    fun isInstalled(context: Context, pkg: String): Boolean = runCatching {
        context.packageManager.getPackageInfo(pkg, 0)
        true
    }.getOrElse { false }

    /** Opens the app's own screen; a VPN has to be switched on there, not here. */
    fun open(context: Context, pkg: String): Boolean = runCatching {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
            ?: return false
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrElse { false }

    /** True while any VPN app holds the phone's tunnel. */
    fun vpnActive(context: Context): Boolean = runCatching {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        manager.allNetworks.any { network ->
            manager.getNetworkCapabilities(network)
                ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        }
    }.getOrElse { false }

    /**
     * Orbot answers on loopback when it is running. `false` is not an error: the
     * panel then says to start it instead of failing a mode switch.
     */
    fun orbotListening(): Boolean = socksOpen("127.0.0.1", ORBOT_PORT)

    fun socksOpen(host: String, port: Int, timeoutMs: Int = 350): Boolean = runCatching {
        Socket().use { socket ->
            socket.connect(InetSocketAddress(host, port), timeoutMs)
            true
        }
    }.getOrElse { false }

    /** The SOCKS5 entry the route engine's bridge expects. */
    fun orbotSocks(): String = "127.0.0.1:$ORBOT_PORT"

    /** A short "what this build can do here" line for the panel. */
    fun summary(context: Context): String {
        val installed = installed(context)
        val vpn = vpnActive(context)
        val parts = mutableListOf<String>()
        if (vpn) parts += "a VPN app is active, so the whole phone is already routed"
        if (installed.isEmpty()) {
            parts += "no tunnel app found"
        } else {
            parts += installed.joinToString(", ") { it.name } + " installed"
        }
        if (isInstalled(context, "org.torproject.android") && orbotListening()) {
            parts += "Orbot answers on 9050"
        }
        return parts.joinToString("; ")
    }

    /** Shown under the tunnel list: what the desktop's extra modes map to here. */
    const val EXPLAINER: String =
        "The desktop ships Psiphon, Lantern, Tor, Mullvad and Windscribe as programs. On a phone the app is the program: " +
            "a VPN app routes every app, so the engine follows it, and Orbot gives Tor a SOCKS5 port this build can use. " +
            "The engine's own routes are the ones above."

    /** True when the package is a tunnel app this panel can offer to open. */
    fun known(pkg: String): Boolean = TUNNELS.any { it.pkg == pkg }
}
