package ai.ocinfinity.mobile

import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import java.util.concurrent.Executors

/**
 * The desktop's **Change IP** button as a Quick Settings tile: the phone's own
 * surface for the one action a person reaches for while another app is in front.
 *
 * The tile is a view of `/state`, not a second source of truth: it repaints from
 * the daemon on every pull-down, and a tap runs the same `POST /new-ip` the
 * panel runs. It never starts the daemon, because the foreground service is the
 * supervisor; a tile that spawned a process would leave one nobody watches.
 */
class InfiniteTileService : TileService() {
    private val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "oc-tile").apply { isDaemon = true }
    }

    private var lastState: InfiniteState? = null
    private var busy = false

    override fun onStartListening() {
        refresh()
    }

    override fun onClick() {
        if (busy) return
        busy = true
        paint()
        val context = applicationContext
        worker.execute {
            val text = runCatching { InfiniteActions.run(context, InfiniteActions.Act.NEW_IP) }
                .getOrElse { "The route engine did not answer" }
            val state = runCatching { InfiniteDaemon.state(context) }.getOrNull()
            handler.post {
                busy = false
                state?.let { lastState = it }
                paint(note = text)
            }
        }
    }

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }

    /** Reads the daemon off the main thread; a tile repaint has to be on it. */
    private fun refresh() {
        val context = applicationContext
        worker.execute {
            val state = if (InfiniteDaemon.available(context)) {
                runCatching { InfiniteDaemon.state(context) }.getOrNull()
            } else {
                null
            }
            handler.post {
                lastState = state ?: InfiniteState(available = InfiniteDaemon.available(context))
                paint()
            }
        }
    }

    private fun paint(note: String? = null) {
        val tile = qsTile ?: return
        val state = lastState ?: InfiniteState()
        val usable = InfiniteActions.tileActive(state)
        tile.state = when {
            !usable -> Tile.STATE_UNAVAILABLE
            busy || state.rotating || state.recovering -> Tile.STATE_ACTIVE
            else -> Tile.STATE_INACTIVE
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_route)
        tile.label = if (busy) "Changing IP" else InfiniteActions.TILE_LABEL
        val text = when {
            busy -> "Working"
            note != null -> note
            else -> InfiniteActions.tileSubtitle(state)
        }
        // Both properties arrived after the tile itself: API 29 for the subtitle,
        // 30 for the description screen readers use.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = text
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) tile.stateDescription = text
        tile.updateTile()
    }
}
