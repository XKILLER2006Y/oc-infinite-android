package ai.ocinfinity.mobile

import android.content.Context
import org.json.JSONObject

/**
 * The route actions a surface outside the app can run: the Quick Settings tile
 * and the engine notification. Both go through the same two calls the panel
 * makes, so a tile tap and a panel tap cannot disagree.
 *
 * The words are pure functions of `/state` so they can be tested without a
 * daemon, and so an unavailable engine says so instead of looking ready.
 */
object InfiniteActions {
    const val ACTION_NEW_IP = "ai.ocinfinity.mobile.infinite.NEW_IP"
    const val ACTION_FIX = "ai.ocinfinity.mobile.infinite.FIX"

    enum class Act { NEW_IP, FIX }

    fun parse(action: String?): Act? = when (action) {
        ACTION_NEW_IP -> Act.NEW_IP
        ACTION_FIX -> Act.FIX
        else -> null
    }

    fun action(act: Act): String = when (act) {
        Act.NEW_IP -> ACTION_NEW_IP
        Act.FIX -> ACTION_FIX
    }

    /** The tile's title. Short: some launchers clip at about twelve characters. */
    const val TILE_LABEL: String = "Change IP"

    /**
     * What the tile says under its title. It has to be readable at a glance and
     * honest when nothing can be done: a tile that says "Auto" while the engine
     * is stopped is worse than one that says to open the app.
     */
    fun tileSubtitle(state: InfiniteState): String = when {
        !state.available -> "No route engine in this build"
        !state.running -> "Open the app to start it"
        state.rotating -> "Changing the address"
        state.recovering -> "Recovering a limit"
        state.mode.uppercase() == "NONE" -> "Direct - no route"
        else -> buildString {
            append(state.mode)
            append(" - ")
            append(state.ip ?: "no address yet")
        }
    }

    /** Active only when the tile could actually do something. */
    fun tileActive(state: InfiniteState): Boolean = state.available && state.running

    /**
     * Runs one action and answers a sentence for the notification or the tile.
     * Blocking: the daemon call can take a minute during a rotation, so this
     * runs on a worker thread, never on the main thread.
     */
    fun run(context: Context, act: Act): String {
        if (!InfiniteDaemon.available(context)) return "This build has no route engine"
        val result = when (act) {
            Act.NEW_IP -> InfiniteDaemon.newIp(context)
            Act.FIX -> InfiniteDaemon.fix(context)
        }
        val state = InfiniteDaemon.state(context)
        return answer(act, result, state)
    }

    /** The sentence for what the daemon answered, without any HTTP. */
    fun answer(act: Act, result: JSONObject, state: InfiniteState): String {
        val message = result.optString("message").takeIf { it.isNotBlank() }
        if (!result.optBoolean("ok", true)) {
            return message ?: "The route engine did not answer"
        }
        message?.let { return it }
        val address = state.ip
        return when (act) {
            Act.NEW_IP -> address?.let { "New address $it" } ?: "Address changed"
            Act.FIX -> address?.let { "Route answers from $it" } ?: "Route checked"
        }
    }
}
