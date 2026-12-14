package ai.ocinfinity.mobile

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import org.json.JSONObject

enum class Screen { Connect, Sessions, Chat }

/** A pairing link that arrived from outside; nothing happens until the user confirms. */
data class PairingOffer(
    val link: String,
    val host: String,
    val cleartext: Boolean,
)

/** A prompt the network has not acknowledged yet, shown so a send is never invisible. */
data class PendingSend(
    val id: String,
    val text: String,
    val attachments: Int,
    val created: Long,
)

/** Text and attachments handed back to the composer when a send fails. */
data class Draft(val text: String, val files: List<JSONObject>)

data class UiState(
    val screen: Screen = Screen.Connect,
    val config: ServerConfig? = null,
    val servers: List<ServerConfig> = emptyList(),
    val connecting: Boolean = false,
    val connectError: String? = null,
    val pairingOffer: PairingOffer? = null,
    val info: ServerInfo? = null,
    val sessions: List<SessionInfo> = emptyList(),
    val sessionsLoading: Boolean = false,
    val sessionsError: String? = null,
    val search: String = "",
    val session: SessionInfo? = null,
    val messages: List<ChatMessage> = emptyList(),
    val chatLoading: Boolean = false,
    val chatError: String? = null,
    val olderCursor: String? = null,
    val hasOlder: Boolean = false,
    val loadingOlder: Boolean = false,
    val prependGeneration: Int = 0,
    val prepended: Int = 0,
    val olderLoaded: Boolean = false,
    val sending: Boolean = false,
    val pending: List<PendingSend> = emptyList(),
    val draft: Draft? = null,
    val busy: Boolean = false,
    val permissionBusy: String? = null,
    val permissions: List<PermissionRequest> = emptyList(),
    val models: List<ModelInfo> = emptyList(),
    val providers: List<ProviderInfo> = emptyList(),
    val agents: List<AgentInfo> = emptyList(),
    val themeMode: Int = 0,
    val accent: Int = 0,
    val dynamic: Boolean = false,
    val workdir: String = "",
    val allFiles: Boolean = false,
    val engineVersion: String? = null,
    val engineUpdate: EngineUpdater.Release? = null,
    val engineUpdateStatus: String? = null,
    val engineUpdateBusy: Boolean = false,
    val engineUpdating: Boolean = false,
    val appVersionName: String = "",
    val appVersionCode: Int = 0,
    val appUpdate: AppUpdater.Release? = null,
    val appUpdateStatus: String? = null,
    val appUpdateBusy: Boolean = false,
    val appUpdateProgress: Int = -1,
    val appUpdateBytes: Long = 0,
    val appUpdateTotal: Long = 0,
    val appUpdateRate: Long = 0,
    val appUpdatePart: Boolean = false,
    val appDismissed: Set<String> = emptySet(),
    val appUpdateSheet: Boolean = false,
    val infinite: InfiniteState = InfiniteState(),
    val infiniteBusy: Boolean = false,
    val infiniteVerbose: Boolean = false,
    val infiniteAdvanced: Boolean = false,
    val agentsMd: AgentsMdState = AgentsMdState(),
    val agentsBusy: Boolean = false,
    val lanes: ProviderStatus = ProviderStatus(),
    val agentsMdOpen: Boolean = false,
    val providersOpen: Boolean = false,
    val setupOpen: Boolean = false,
    val tunnels: List<RouteExtras.Tunnel> = emptyList(),
    val vpnActive: Boolean = false,
    val orbotReady: Boolean = false,
    val terminalOpen: Boolean = false,
    val terminalRevision: Long = 0L,
    val terminalConnected: Boolean = false,
    val terminalError: String? = null,
    val terminalFont: Int = 12,
    val providerKeys: Map<String, String> = emptyMap(),
    val streamConnected: Boolean = false,
    val latency: Long? = null,
    val usage: String? = null,
    val infiniteOpen: Boolean = false,
    val settingsOpen: Boolean = false,
    val modelSheet: Boolean = false,
    val agentSheet: Boolean = false,
    val serversSheet: Boolean = false,
    val helpOpen: Boolean = false,
    val toast: String? = null,
    val generation: Int = 0,
    val engine: EngineState = EngineState(),
    val engineSheet: Boolean = false,
    val tools: Map<String, Boolean> = emptyMap(),
) {
    val connected: Boolean get() = config != null && info != null
}

class AppViewModel @JvmOverloads constructor(
    app: Application,
    autoProbe: Boolean = true,
) : AndroidViewModel(app) {
    private val prefs: Prefs = (app as OcApp).prefs
    private val engine = EngineManager(app)
    private val notifier by lazy { SessionNotifier(app) }
    private var pendingSessionID: String? = null
    private var api: Api? = null
    private var eventsCall: Call? = null
    private var streamGeneration = 0
    private var sessionsGeneration = 0
    private var chatDebounce: Job? = null
    private var chatRequest = 0
    private var chatDone: String? = null
    private var sessionsDebounce: Job? = null
    private var pollJob: Job? = null
    private var appDownloadJob: Job? = null
    private var streamRetry = 0
    private val recoveriesInFlight = mutableSetOf<String>()
    private var foreground = true
    private var engineStartInFlight = false
    private var credentialRepairTried = false
    private var autoStartSuppressed = false
    private var lastHealAt = 0L
    private var lastAppCheckAt = 0L
    private var pollTick = 0

    var ui by mutableStateOf(initialState())
        private set

    private fun initialState(): UiState {
        val servers = prefs.servers
        val app = getApplication<Application>()
        // A null active id is a sign-out, not "pick the first server again":
        // relaunching must not silently reconnect to the machine the user left.
        val active = prefs.activeId?.let { id -> servers.firstOrNull { it.id == id } }
        return UiState(
            servers = servers,
            config = active,
            screen = if (active == null) Screen.Connect else Screen.Sessions,
            themeMode = prefs.themeMode,
            accent = prefs.accent,
            dynamic = prefs.dynamicColor,
            workdir = prefs.workdir,
            terminalFont = TerminalModel.clampFont(prefs.terminalFont),
            providerKeys = prefs.providerKeys,
            infiniteVerbose = prefs.infiniteVerbose,
            infiniteAdvanced = prefs.infiniteAdvanced,
            // PackageManager and ConnectivityManager are local calls; the Orbot
            // probe opens a socket, so it lives in refreshRoutes.
            tunnels = RouteExtras.installed(app),
            vpnActive = RouteExtras.vpnActive(app),
            // Read from the installed package, so the label can never drift from
            // the build that is running.
            appVersionName = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }
                .getOrNull()
                .orEmpty(),
            appVersionCode = runCatching {
                val info = app.packageManager.getPackageInfo(app.packageName, 0)
                @Suppress("DEPRECATION")
                if (android.os.Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
            }.getOrNull() ?: 0,
        )
    }

    init {
        // A saved remote server can be probed right away. The on-device engine
        // has to start first, so [probeEngine] owns that path and connects as
        // soon as the loopback server answers.
        val active = ui.config
        if (active != null && !Api.isLoopback(active.baseUrl)) {
            api = Api(active)
            boot()
        }
        // Layout tests render the first screen without booting an engine.
        if (autoProbe) probeEngine(autoStart = true)
        // The release channel is asked once per start. Silent: nothing shows
        // unless there is a newer release that has not been dismissed.
        if (autoProbe) checkAppUpdate()
    }

    // ---- on-device engine ----

    fun probeEngine(autoStart: Boolean = false) {
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) { engine.probe() }
            val tools = withContext(Dispatchers.IO) { engine.toolchain() }
            ui = ui.copy(engine = state, tools = tools)
            val local = ui.config?.let { Api.isLoopback(it.baseUrl) } ?: true
            if (!local) return@launch
            when (state.status) {
                EngineStatus.Running -> {
                    credentialRepairTried = false
                    if (!ui.connected) connectLocalIfNeeded()
                }

                EngineStatus.Stopped, EngineStatus.Unknown -> {
                    if (EngineRuntime.running()) {
                        waitForEngine()
                    } else if (autoStart) {
                        startEngine(auto = true)
                    }
                }

                EngineStatus.Starting -> {
                    // A service-originated start has no UI waiter; adopt it.
                    if (!engineStartInFlight) waitForEngine()
                }

                EngineStatus.Error -> {
                    // The engine answers but with a credential from a previous
                    // install (restore, backup). One restart re-seals it.
                    val credential = state.detail?.contains("credential", ignoreCase = true) == true
                    if (credential && !credentialRepairTried) {
                        credentialRepairTried = true
                        restartEngine()
                    }
                }

                else -> Unit
            }
        }
    }

    fun startEngine(auto: Boolean = false) {
        if (auto && autoStartSuppressed) return
        if (engineStartInFlight) return
        autoStartSuppressed = false
        engineStartInFlight = true
        ui = ui.copy(engine = ui.engine.copy(busy = true))
        viewModelScope.launch {
            try {
                val started = withContext(Dispatchers.IO) { engine.start() }
                val tools = withContext(Dispatchers.IO) { engine.toolchain() }
                ui = ui.copy(engine = started.copy(busy = false), tools = tools)
                if (started.status == EngineStatus.Error || started.status == EngineStatus.NotInstalled) {
                    ui = ui.copy(toast = started.detail)
                    return@launch
                }
                waitForEngine()
            } finally {
                engineStartInFlight = false
            }
        }
    }

    /** Stop, then start again, so a changed provider key or workdir applies. */
    fun restartEngine() {
        if (engineStartInFlight) return
        engineStartInFlight = true
        ui = ui.copy(engine = ui.engine.copy(busy = true))
        viewModelScope.launch {
            try {
                val started = withContext(Dispatchers.IO) { engine.restart() }
                val tools = withContext(Dispatchers.IO) { engine.toolchain() }
                ui = ui.copy(engine = started.copy(busy = false), tools = tools)
                if (started.status == EngineStatus.Error) {
                    ui = ui.copy(toast = started.detail)
                    return@launch
                }
                waitForEngine()
            } finally {
                engineStartInFlight = false
            }
        }
    }

    private var engineWaitInFlight = false

    private suspend fun waitForEngine() {
        if (engineWaitInFlight) return
        engineWaitInFlight = true
        try {
            waitForEngineLoop()
        } finally {
            engineWaitInFlight = false
        }
    }

    private suspend fun waitForEngineLoop() {
        val deadline = System.currentTimeMillis() + 3 * 60_000L
        var waited = 0L
        while (System.currentTimeMillis() < deadline) {
            delay(1200)
            waited += 1200
            val state = withContext(Dispatchers.IO) { engine.probe() }
            val alive = EngineRuntime.running()
            ui = ui.copy(
                engine = if (state.status == EngineStatus.Running) {
                    state
                } else {
                    state.copy(
                        status = if (alive) EngineStatus.Starting else state.status,
                        busy = true,
                        detail = "unpacking the engine - ${waited / 1000}s",
                    )
                },
            )
            if (state.status == EngineStatus.Running) {
                ui = ui.copy(tools = withContext(Dispatchers.IO) { engine.toolchain() })
                connectLocalIfNeeded()
                return
            }
            val failure = EngineRuntime.lastError
            if (failure != null) {
                ui = ui.copy(
                    engine = ui.engine.copy(status = EngineStatus.Error, busy = false, detail = failure),
                    toast = failure,
                )
                return
            }
            // A process that exited on its own will never bind the port.
            if (!alive && waited > 3_000) {
                val tail = engine.logTail(30)
                val detail = tail.ifBlank {
                    "The engine exited before it answered. Open the engine log for the reason."
                }
                ui = ui.copy(
                    engine = ui.engine.copy(status = EngineStatus.Error, busy = false, detail = detail),
                    toast = "The engine stopped. Its log has the reason.",
                )
                return
            }
        }
        ui = ui.copy(
            engine = ui.engine.copy(
                status = EngineStatus.Error,
                busy = false,
                detail = "The engine did not answer on 127.0.0.1:${EngineManager.PORT}. Open the engine sheet for its log.",
            ),
            toast = "Engine did not start. The engine sheet shows its log.",
        )
    }

    /** Connecting to the phone's own engine must not hijack a remote server. */
    private fun connectLocalIfNeeded() {
        if (ui.config == null || Api.isLoopback(ui.config!!.baseUrl)) connect(localConfig())
    }

    fun stopEngine() {
        autoStartSuppressed = true
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) { engine.stop() }
            ui = ui.copy(engine = state)
            delay(1200)
            probeEngine()
        }
    }

    fun openEngineSheet() {
        ui = ui.sheet("engine")
        probeEngine()
    }

    fun closeEngineSheet() {
        ui = ui.copy(engineSheet = false)
    }

    fun connectLocal() {
        if (ui.engine.status == EngineStatus.Running || EngineRuntime.running()) {
            connect(localConfig())
        } else {
            // No server to connect to yet: starting it ends in a local connect.
            startEngine()
        }
    }

    /** Keys are read by the engine at start; a restart applies a change. */
    fun setProviderKey(name: String, value: String) {
        prefs.setProviderKey(name, value)
        ui = ui.copy(providerKeys = prefs.providerKeys)
    }

    fun engineLogTail(): String = engine.logTail()

    /** Plain-text support bundle; no provider keys, no local credential. */
    fun diagnosticsText(): String {
        val app = getApplication<Application>()
        val version = runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull() ?: "unknown"
        return Diagnostics.build(
            appVersion = version,
            androidRelease = android.os.Build.VERSION.RELEASE,
            androidSdk = android.os.Build.VERSION.SDK_INT,
            device = Diagnostics.deviceLabel(),
            engine = ui.engine,
            tools = ui.tools,
            bundleInstalled = engine.bundleInstalled(),
            toolchainError = EngineRuntime.toolchainError,
            logTail = engine.logTail(30),
        )
    }

    /** The loopback engine answers only for the credential it was started with. */
    private fun localConfig() = ServerConfig(
        id = EngineManager.LOCAL_URL,
        label = "On this phone",
        baseUrl = EngineManager.LOCAL_URL,
        token = prefs.localToken,
    )

    private fun boot() {
        viewModelScope.launch {
            ui = ui.copy(connecting = true)
            try {
                val api = api ?: return@launch
                val info = withContext(Dispatchers.IO) { api.info() }
                ui = ui.copy(info = info, connecting = false, connectError = null)
                startStream()
                refreshSessions()
                loadCatalog()
                startPolling()
                openPendingSession()
            } catch (e: Exception) {
                ui = ui.copy(
                    connecting = false,
                    connectError = e.message ?: "Connection failed",
                    screen = Screen.Connect,
                    config = null,
                )
            }
        }
    }

    // ---- connection ----

    fun connect(config: ServerConfig) {
        val token = config.token.ifBlank {
            if (Api.isLoopback(config.baseUrl)) prefs.localToken else ""
        }
        val clean = config.copy(baseUrl = Api.normalizeBaseUrl(config.baseUrl), token = token)
        if (clean.baseUrl.isEmpty()) {
            ui = ui.copy(connectError = "Enter the server address first")
            return
        }
        stopStream()
        prefs.save(clean)
        api = Api(clean)
        ui = ui.copy(
            config = clean,
            servers = prefs.servers,
            screen = Screen.Sessions,
            session = null,
            messages = emptyList(),
            connectError = null,
            generation = ui.generation + 1,
        )
        boot()
    }

    /**
     * A pairing link can arrive from any web page. Nothing is saved and no
     * request is sent until the user confirms the host in a dialog.
     */
    fun offerPairing(link: String) {
        val parsed = Api.parsePairingInput(link) ?: return
        if (ui.pairingOffer?.link == link) return
        val base = parsed.first.trimEnd('/')
        ui = ui.copy(
            pairingOffer = PairingOffer(
                link = link,
                host = base.removePrefix("http://").removePrefix("https://"),
                cleartext = Api.cleartextRisk(base),
            ),
        )
    }

    fun confirmPairing() {
        val offer = ui.pairingOffer ?: return
        ui = ui.copy(pairingOffer = null)
        pair(offer.link)
    }

    fun dismissPairing() {
        if (ui.pairingOffer != null) ui = ui.copy(pairingOffer = null)
    }

    fun pair(input: String) {
        val parsed = Api.parsePairingInput(input)
        if (parsed == null) {
            ui = ui.copy(connectError = "Paste the full pairing link, for example http://192.168.1.9:4096/auth/connect/CODE")
            return
        }
        ui = ui.copy(connecting = true, connectError = null, pairingOffer = null)
        viewModelScope.launch {
            try {
                val token = withContext(Dispatchers.IO) { Api.redeemPairing(parsed.first, parsed.second) }
                if (token.isBlank()) throw ApiException("The server did not return a token")
                // The same host can arrive with or without a scheme; keying on
                // the normal form stops one server becoming two saved rows.
                val base = Api.normalizeBaseUrl(parsed.first)
                val label = base.removePrefix("http://").removePrefix("https://")
                connect(
                    ServerConfig(
                        id = base,
                        label = label,
                        baseUrl = base,
                        token = token,
                    ),
                )
            } catch (e: Exception) {
                ui = ui.copy(connecting = false, connectError = e.message ?: "Pairing failed")
            }
        }
    }

    fun switchServer(id: String) {
        val server = ui.servers.firstOrNull { it.id == id } ?: return
        connect(server.copy(baseUrl = server.baseUrl))
    }

    fun deleteServer(id: String) {
        prefs.remove(id)
        val remaining = prefs.servers
        val active = remaining.firstOrNull { it.id == prefs.activeId }
        ui = ui.copy(servers = remaining, serversSheet = active != null)
        if (id == ui.config?.id) {
            stopStream()
            api = null
            if (active == null) {
                ui = ui.copy(config = null, info = null, screen = Screen.Connect, sessions = emptyList())
            } else {
                connect(active)
            }
        }
    }

    fun signOut() {
        stopStream()
        api = null
        prefs.activeId = null
        ui = ui.copy(
            config = null,
            info = null,
            screen = Screen.Connect,
            sessions = emptyList(),
            messages = emptyList(),
            session = null,
            servers = prefs.servers,
        )
    }

    // ---- sessions ----

    fun setSearch(text: String) {
        ui = ui.copy(search = text)
        sessionsDebounce?.cancel()
        sessionsDebounce = viewModelScope.launch {
            delay(320)
            refreshSessions(showLoading = false)
        }
    }

    fun refreshSessions(showLoading: Boolean = true) {
        val api = api ?: return
        // A slow request for an older query must not overwrite a newer answer.
        val generation = ++sessionsGeneration
        val query = ui.search
        if (showLoading) ui = ui.copy(sessionsLoading = true, sessionsError = null)
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { api.sessions(query, 80) }
                if (generation != sessionsGeneration) return@launch
                ui = ui.copy(sessions = list, sessionsLoading = false, sessionsError = null)
            } catch (e: Exception) {
                if (generation != sessionsGeneration) return@launch
                ui = ui.copy(sessionsLoading = false, sessionsError = e.message ?: "Could not load sessions")
            }
        }
    }

    fun newSession() {
        val api = api ?: return
        viewModelScope.launch {
            try {
                val session = withContext(Dispatchers.IO) { api.createSession(directory = prefs.workdir) }
                ui = ui.copy(sessions = listOf(session) + ui.sessions)
                openSession(session)
            } catch (e: Exception) {
                ui = ui.copy(toast = e.message ?: "Could not create a session")
            }
        }
    }

    fun deleteSession(session: SessionInfo) {
        val api = api ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.deleteSession(session.id) }
                ui = ui.copy(sessions = ui.sessions.filterNot { it.id == session.id })
                if (ui.session?.id == session.id) closeSession()
            } catch (e: Exception) {
                ui = ui.copy(toast = e.message ?: "Delete failed")
            }
        }
    }

    fun renameSession(session: SessionInfo, title: String) {
        val api = api ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.renameSession(session.id, title) }
                val updated = ui.sessions.map { if (it.id == session.id) it.copy(title = title) else it }
                ui = ui.copy(
                    sessions = updated,
                    session = if (ui.session?.id == session.id) ui.session?.copy(title = title) else ui.session,
                )
            } catch (e: Exception) {
                ui = ui.copy(toast = e.message ?: "Rename failed")
            }
        }
    }

    // ---- chat ----

    fun openSession(session: SessionInfo) {
        AppForeground.sessionID = session.id
        chatRequest++
        chatDone = null
        ui = ui.copy(
            session = session,
            screen = Screen.Chat,
            messages = emptyList(),
            chatLoading = true,
            chatError = null,
            permissions = emptyList(),
            busy = session.busy,
            olderCursor = null,
            hasOlder = false,
            loadingOlder = false,
            prependGeneration = 0,
            prepended = 0,
            olderLoaded = false,
            sending = false,
            pending = emptyList(),
            draft = null,
            permissionBusy = null,
            generation = ui.generation + 1,
        )
        notifier.cancelReply(session.id)
        refreshChat()
        loadPermissions()
        loadCatalog()
    }

    fun closeSession() {
        AppForeground.sessionID = null
        chatRequest++
        chatDone = null
        ui = ui.copy(
            session = null,
            screen = Screen.Sessions,
            messages = emptyList(),
            permissions = emptyList(),
            olderCursor = null,
            hasOlder = false,
            loadingOlder = false,
            olderLoaded = false,
            sending = false,
            pending = emptyList(),
            draft = null,
            permissionBusy = null,
        )
        refreshSessions(showLoading = false)
    }

    /** A notification tapped while the app was cold: open that session once connected. */
    fun requestOpenSession(sessionID: String) {
        pendingSessionID = sessionID
        openPendingSession()
    }

    private fun openPendingSession() {
        val id = pendingSessionID ?: return
        val api = api ?: return
        if (ui.info == null) return
        pendingSessionID = null
        viewModelScope.launch {
            val session = withContext(Dispatchers.IO) { runCatching { api.session(id) }.getOrNull() } ?: return@launch
            openSession(session)
        }
    }

    fun refreshChat(done: String? = null) {
        val api = api ?: return
        val session = ui.session ?: return
        val request = ++chatRequest
        if (done != null) chatDone = done
        // A newer refresh can supersede the one a send started; carrying the id
        // in a field means the row is still cleared when that newer page lands.
        val applied = chatDone
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { api.messagesPage(session.id) }
                val fresh = withContext(Dispatchers.IO) { runCatching { api.session(session.id) }.getOrNull() }
                val permissions = withContext(Dispatchers.IO) { api.permissions(session.id) }
                // Polls can overlap while the agent streams. Only the newest
                // request owns the transcript; an older answer would rewind it.
                if (request != chatRequest) return@launch
                // "More pages exist" is not "older pages are loaded". Keying the
                // merge on `hasOlder` drops the history the user pulled in as
                // soon as the oldest page arrives and clears the flag.
                val keepOlder = ui.olderLoaded
                val messages = if (keepOlder) Api.mergeOlder(ui.messages, page.messages) else page.messages
                // The session record knows whether the agent runs; the message
                // list alone cannot tell a running agent from an empty session.
                val running = fresh?.busy
                    ?: (messages.lastOrNull()?.let { it.role == Role.Assistant && !it.completed } == true)
                if (ui.session?.id == session.id) {
                    ui = ui.copy(
                        messages = messages,
                        chatLoading = false,
                        chatError = null,
                        permissions = permissions,
                        busy = running,
                        session = fresh ?: ui.session,
                        olderCursor = if (keepOlder) ui.olderCursor else page.olderCursor,
                        hasOlder = if (keepOlder) ui.hasOlder else page.olderCursor != null,
                        olderLoaded = keepOlder,
                        sending = if (applied == null) ui.sending else false,
                        pending = if (applied == null) ui.pending else ui.pending.filterNot { it.id == applied },
                    )
                    if (applied != null) chatDone = null
                    if (!running) maybeRecoverLimit(session, messages)
                }
            } catch (e: Exception) {
                if (request != chatRequest) return@launch
                if (ui.session?.id == session.id) {
                    ui = ui.copy(
                        chatLoading = false,
                        chatError = e.message ?: "Could not load the conversation",
                        sending = if (applied == null) ui.sending else false,
                        pending = if (applied == null) ui.pending else ui.pending.filterNot { it.id == applied },
                    )
                    if (applied != null) chatDone = null
                }
            }
        }
    }

    /**
     * The route engine recovers a free limit it sees on the engine's event
     * stream. Android can keep this process from reading that stream - frozen
     * in the background, killed and restarted - and then the failed step is
     * already on the last message with nobody left to act on it. Hand that
     * chat to the same watcher once; it still owns the rotation, the lock and
     * the "continue" message, so the UI never rotates on its own.
     */
    private fun maybeRecoverLimit(session: SessionInfo, messages: List<ChatMessage>) {
        if (ui.infiniteBusy || !ui.infinite.auto) return
        val last = messages.lastOrNull() ?: return
        if (!InfiniteRecovery.isFreeLimit(last)) return
        val now = System.currentTimeMillis()
        if (!InfiniteRecovery.isRecent(last.created, now)) return
        val context = getApplication<Application>()
        if (!InfiniteDaemon.available(context)) return
        val key = InfiniteRecovery.key(session.id, last.id)
        if (key in recoveriesInFlight || !InfiniteRecovery.due(prefs.recoveries(), key, now)) return
        recoveriesInFlight.add(key)
        viewModelScope.launch {
            try {
                val accepted = withContext(Dispatchers.IO) { InfiniteDaemon.recover(context, session.id) }
                if (accepted) {
                    prefs.rememberRecovery(key, now)
                    ui = ui.copy(toast = "Free limit hit — changing the IP and continuing")
                }
            } finally {
                recoveriesInFlight.remove(key)
            }
        }
    }

    /** Prepends one page of history; the UI keeps its scroll anchor. */
    fun loadOlder() {
        val api = api ?: return
        val session = ui.session ?: return
        val cursor = ui.olderCursor ?: return
        if (ui.loadingOlder || !ui.hasOlder) return
        ui = ui.copy(loadingOlder = true)
        viewModelScope.launch {
            try {
                val page = withContext(Dispatchers.IO) { api.messagesPage(session.id, cursor = cursor) }
                if (ui.session?.id != session.id) return@launch
                ui = ui.copy(
                    messages = page.messages + ui.messages,
                    olderCursor = page.olderCursor,
                    hasOlder = page.olderCursor != null,
                    olderLoaded = true,
                    loadingOlder = false,
                    prependGeneration = ui.prependGeneration + 1,
                    prepended = page.messages.size,
                )
            } catch (e: Exception) {
                if (ui.session?.id != session.id) return@launch
                ui = ui.copy(loadingOlder = false, toast = e.message ?: "Could not load older messages")
            }
        }
    }

    fun send(text: String, files: List<JSONObject> = emptyList()) {
        val api = api ?: return
        val session = ui.session ?: return
        if (text.isBlank() && files.isEmpty()) return
        if (ui.sending) return
        val pending = PendingSend(
            id = "pending-${System.nanoTime()}",
            text = text,
            attachments = files.size,
            created = System.currentTimeMillis(),
        )
        ui = ui.copy(sending = true, busy = true, pending = ui.pending + pending)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.prompt(session.id, text, files) }
                // The local row lives until the refetch it triggers has replaced
                // it, so the prompt is never invisible after the composer clears.
                refreshChat(done = pending.id)
                refreshSessions(showLoading = false)
            } catch (e: Exception) {
                // Hand the prompt back rather than swallowing it in a toast.
                ui = ui.copy(
                    sending = false,
                    busy = false,
                    pending = ui.pending.filterNot { it.id == pending.id },
                    draft = Draft(text, files),
                    toast = e.message ?: "Message failed",
                )
            }
        }
    }

    /** The composer has taken a failed draft back. */
    fun consumeDraft() {
        if (ui.draft != null) ui = ui.copy(draft = null)
    }

    fun stop() {
        val api = api ?: return
        val session = ui.session ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.interrupt(session.id) }
                ui = ui.copy(busy = false)
                delay(400)
                refreshChat()
            } catch (e: Exception) {
                ui = ui.copy(toast = e.message ?: "Could not stop the run")
            }
        }
    }

    fun replyPermission(request: PermissionRequest, decision: String) {
        val api = api ?: return
        if (ui.permissionBusy != null) return
        ui = ui.copy(permissionBusy = request.id)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.replyPermission(request.sessionID, request.id, decision) }
                ui = ui.copy(
                    permissions = ui.permissions.filterNot { it.id == request.id },
                    permissionBusy = null,
                )
            } catch (e: Exception) {
                // The reply may have landed even though the response did not.
                ui = ui.copy(permissionBusy = null, toast = e.message ?: "Permission reply failed")
            }
            // A banner is truthful only while the server still lists the request.
            // Re-read instead of trusting the optimistic removal.
            loadPermissions()
        }
    }

    fun loadPermissions() {
        val api = api ?: return
        val session = ui.session ?: return
        viewModelScope.launch {
            try {
                val list = withContext(Dispatchers.IO) { api.permissions(session.id) }
                if (ui.session?.id == session.id) ui = ui.copy(permissions = list)
            } catch (e: Exception) {
                // Permission listing is best effort; the event stream still surfaces new requests.
            }
        }
    }

    // ---- catalog ----

    fun loadCatalog() {
        val api = api ?: return
        viewModelScope.launch {
            try {
                val models = withContext(Dispatchers.IO) { api.models() }
                val providers = withContext(Dispatchers.IO) { api.providers() }
                val agents = withContext(Dispatchers.IO) { api.agents() }
                ui = ui.copy(
                    models = models.filter { it.providerID.isNotBlank() && it.id.isNotBlank() },
                    providers = providers,
                    agents = agents.filter { !it.hidden && it.mode != "subagent" },
                )
            } catch (e: Exception) {
                // Catalog is optional: the chat still works with whatever the session already selected.
            }
        }
    }

    fun selectModel(model: ModelInfo) {
        val api = api ?: return
        val session = ui.session ?: return
        ui = ui.copy(modelSheet = false)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.selectModel(session.id, model.providerID, model.id) }
                ui = ui.copy(
                    session = ui.session?.copy(providerID = model.providerID, modelID = model.id),
                    toast = "Model set to ${model.label}",
                )
            } catch (e: Exception) {
                ui = ui.copy(toast = e.message ?: "Could not switch models")
            }
        }
    }

    fun selectAgent(agent: AgentInfo) {
        val api = api ?: return
        val session = ui.session ?: return
        ui = ui.copy(agentSheet = false)
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { api.selectAgent(session.id, agent.id) }
                ui = ui.copy(session = ui.session?.copy(agentID = agent.id), toast = "Agent set to ${agent.name}")
            } catch (e: Exception) {
                ui = ui.copy(toast = e.message ?: "Could not switch agents")
            }
        }
    }

    // ---- diagnostics ----

    fun measureLatency() {
        val api = api ?: return
        viewModelScope.launch {
            try {
                val ms = withContext(Dispatchers.IO) { api.latency() }
                ui = ui.copy(latency = ms)
            } catch (e: Exception) {
                ui = ui.copy(latency = null)
            }
        }
    }

    fun loadUsage() {
        val api = api ?: return
        viewModelScope.launch {
            val usage = withContext(Dispatchers.IO) { api.usageLimits() }
            ui = ui.copy(usage = usage)
        }
    }

    // ---- events ----

    private fun handleEvent(event: JSONObject) {
        val type = event.orEmpty("type")
        if (type == "server.connected") {
            ui = ui.copy(streamConnected = true)
            return
        }
        val data = event.objOrNull("data")
        val eventSession = data?.str("sessionID")
            ?: data?.objOrNull("session")?.str("id")
            ?: data?.objOrNull("info")?.str("id")
        val relevant = type.startsWith("session.") || type.startsWith("permission.") ||
            type.startsWith("rpc.") || type.startsWith("server.")
        if (!relevant) return
        if (type.startsWith("permission.")) loadPermissions()
        val current = ui.session
        if (current != null && (eventSession == null || eventSession == current.id)) {
            scheduleChatRefresh()
        }
        if (type.startsWith("session.") && (eventSession == null || current == null || eventSession == current.id)) {
            scheduleSessionsRefresh()
        }
    }

    private fun scheduleChatRefresh() {
        chatDebounce?.cancel()
        chatDebounce = viewModelScope.launch {
            delay(200)
            refreshChat()
        }
    }

    private fun scheduleSessionsRefresh() {
        sessionsDebounce?.cancel()
        sessionsDebounce = viewModelScope.launch {
            delay(400)
            refreshSessions(showLoading = false)
        }
    }

    private fun startStream() {
        val api = api ?: return
        val generation = ++streamGeneration
        eventsCall?.cancel()
        eventsCall = api.eventStream(
            onOpen = {
                if (generation == streamGeneration) {
                    streamRetry = 0
                    viewModelScope.launch { ui = ui.copy(streamConnected = true) }
                }
            },
            onEvent = { event ->
                if (generation == streamGeneration) {
                    viewModelScope.launch { handleEvent(event) }
                }
            },
            onClosed = {
                if (generation == streamGeneration) {
                    viewModelScope.launch {
                        ui = ui.copy(streamConnected = false)
                        // Back off when the engine is down; a phone should not
                        // hammer loopback twice a second while it restarts.
                        val wait = (2_500L shl streamRetry.coerceAtMost(4)).coerceAtMost(30_000L)
                        streamRetry++
                        delay(wait)
                        if (generation == streamGeneration && ui.config != null && foreground) startStream()
                    }
                }
            },
        )
    }

    private fun stopStream() {
        streamGeneration++
        eventsCall?.cancel()
        eventsCall = null
        ui = ui.copy(streamConnected = false)
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = viewModelScope.launch {
            while (isActive) {
                delay(5000)
                if (ui.screen == Screen.Chat && ui.busy) refreshChat()
                if (ui.screen == Screen.Connect) probeEngine(autoStart = false)
                if (ui.screen == Screen.Sessions && !ui.streamConnected) refreshSessions(showLoading = false)
                if (ui.infiniteOpen || ui.setupOpen) refreshInfinite()
                // Every fourth tick is the desktop's 20-second health pass; the
                // repair itself is rate-limited to once every two minutes.
                if (++pollTick % 4 == 0) healRouteIfNeeded()
            }
        }
    }

    // ---- ui plumbing ----

    fun setThemeMode(mode: Int) {
        prefs.themeMode = mode
        ui = ui.copy(themeMode = mode)
    }

    fun setAccent(accent: Int) {
        prefs.accent = accent
        ui = ui.copy(accent = accent)
    }

    fun setDynamic(enabled: Boolean) {
        prefs.dynamicColor = enabled
        ui = ui.copy(dynamic = enabled)
    }

    fun setWorkdir(value: String) {
        prefs.workdir = value
        ui = ui.copy(workdir = prefs.workdir)
    }

    /** Terminal text size, clamped so a pinch or a tap cannot make it unusable. */
    fun setTerminalFont(sp: Int) {
        val size = TerminalModel.clampFont(sp)
        prefs.terminalFont = size
        ui = ui.copy(terminalFont = size)
    }

    /** Shared-storage access can change while the app is backgrounded. */
    fun probeStorage() {
        ui = ui.copy(allFiles = StorageAccess.hasAllFiles(getApplication()))
    }

    /**
     * The app channel. Silent on start: a newer release opens the update sheet
     * once, and **Later** means that release is never announced again. Nothing
     * downloads or installs without a tap.
     */
    fun checkAppUpdate(manual: Boolean = false) {
        if (ui.appUpdateBusy) return
        lastAppCheckAt = System.currentTimeMillis()
        if (manual) ui = ui.copy(appUpdateBusy = true, appUpdateStatus = null)
        val app = getApplication<Application>()
        val installed = ui.appVersionName
        val installedVersion = EngineUpdater.version(installed)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                // Every verified APK is ~93 MiB. An APK older than the installed
                // version can never be installed again, so it goes at the next
                // start; the one matching the install is kept for an hour in case
                // Android's installer is still reading it.
                runCatching { AppUpdater.prune(app, installedVersion ?: emptyList()) }
                runCatching { AppUpdater.newest(AppUpdater.fetch(), installedVersion) }
            }
            val release = result.getOrNull()
            val dismissed = prefs.dismissedAppUpdates
            val announce = release != null && release.tag !in dismissed
            ui = ui.copy(
                appUpdateBusy = false,
                appUpdate = release,
                appDismissed = dismissed,
                // A stopped transfer leaves its bytes behind; the button says
                // "Continue download" instead of looking like a fresh start.
                appUpdatePart = release != null && AppUpdater.hasPart(app, release.versionName),
                appUpdateStatus = result.fold(
                    onSuccess = { found ->
                        when {
                            found == null -> "Up to date · ${ui.appVersionName.ifBlank { "unknown" }}"
                            else -> "${found.versionName} is available"
                        }
                    },
                    onFailure = { "Check failed: ${it.message ?: it.javaClass.simpleName}" },
                ),
                appUpdateSheet = ui.appUpdateSheet || (manual || announce),
            )
        }
    }

    fun openAppUpdate() {
        ui = ui.copy(appUpdateSheet = true)
        if (ui.appUpdate == null && !ui.appUpdateBusy) checkAppUpdate(manual = true)
    }

    fun closeAppUpdate() {
        ui = ui.copy(appUpdateSheet = false)
    }

    /** **Later**: this exact release is never announced again. */
    fun dismissAppUpdate() {
        val release = ui.appUpdate
        if (release != null) prefs.dismissedAppUpdates = prefs.dismissedAppUpdates + release.tag
        ui = ui.copy(appUpdateSheet = false)
    }

    /** Forgets every dismissal, so the next check may announce again. */
    fun clearDismissedAppUpdates() {
        prefs.dismissedAppUpdates = emptySet()
        ui = ui.copy(appDismissed = emptySet())
        checkAppUpdate(manual = true)
    }

    /** Asks the channel again, but never more often than the interval allows. */
    fun maybeRecheckAppUpdate(now: Long = System.currentTimeMillis()) {
        if (!AppUpdater.shouldRecheck(lastAppCheckAt, now)) return
        checkAppUpdate()
    }

    fun downloadAppUpdate() {
        val release = ui.appUpdate ?: return
        if (ui.appUpdateBusy) return
        val app = getApplication<Application>()
        if (!AppUpdater.canInstall(app)) {
            // The installer prompt cannot be skipped, so send the person to the
            // one setting that lets it appear instead of failing silently.
            ui = ui.copy(appUpdateStatus = "Allow installs from this app, then tap Download again.")
            runCatching { app.startActivity(AppUpdater.installPermissionIntent(app)) }
            return
        }
        ui = ui.copy(
            appUpdateBusy = true,
            appUpdateProgress = 0,
            appUpdateBytes = 0,
            appUpdateTotal = release.size,
            appUpdateRate = 0,
            appUpdateStatus = "Downloading ${release.versionName}…",
        )
        appDownloadJob = viewModelScope.launch {
            // [0] last percent, [1] when the sheet was last updated.
            val lastPercent = longArrayOf(-1L, 0L)
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            // The rate covers this attempt only: on a resumed transfer the bytes
            // already on disk were not downloaded now, and counting them makes
            // the line lie about the connection.
            val startedAt = longArrayOf(0L)
            val baseline = longArrayOf(-1L)
            // When a chunk last arrived: a transfer that goes quiet is reported,
            // not left spinning at 0%.
            val lastChunkAt = longArrayOf(0L)
            val stall = launch {
                while (isActive) {
                    delay(5_000L)
                    if (AppUpdater.stalled(lastChunkAt[0], System.currentTimeMillis())) {
                        ui = ui.copy(
                            appUpdateBusy = false,
                            appUpdateRate = 0,
                            appUpdateStatus = "No data for 30 s, so the transfer was stopped. " +
                                "${AppUpdater.size(ui.appUpdateBytes)} is kept - Continue download resumes.",
                        )
                        // Stop the transfer itself: the read is blocked on a socket
                        // that is not answering.
                        val job = appDownloadJob
                        appDownloadJob = null
                        job?.cancel()
                        break
                    }
                }
            }
            val result = withContext(Dispatchers.IO) {
                val self = coroutineContext
                AppUpdater.download(app, release, onProgress = { written, total ->
                    lastChunkAt[0] = System.currentTimeMillis()
                    if (startedAt[0] == 0L) {
                        startedAt[0] = System.currentTimeMillis()
                        baseline[0] = written
                    }
                    val percent = if (total > 0) ((written * 100) / total).toInt() else -1
                    val elapsed = (System.currentTimeMillis() - startedAt[0]).coerceAtLeast(1)
                    val rate = AppUpdater.transferRate(written, baseline[0], elapsed)
                    // The callback fires per 64 KiB, off the main thread. Publish
                    // on a percent step or once a second, so the byte count and
                    // the rate are not frozen between steps; only from main.
                    val now = System.currentTimeMillis()
                    if (percent != lastPercent[0].toInt() || percent < 0 || now - lastPercent[1] >= 1000) {
                        lastPercent[0] = percent.toLong()
                        lastPercent[1] = now
                        main.post {
                            ui = ui.copy(
                                appUpdateProgress = percent,
                                appUpdateBytes = written,
                                appUpdateTotal = if (total > 0) total else ui.appUpdateTotal,
                                appUpdateRate = rate,
                                appUpdatePart = true,
                            )
                        }
                    }
                }, isActive = { self.isActive })
            }
            stall.cancel()
            result.fold(
                onSuccess = { apk ->
                    // The digest proved the bytes; this proves the bytes are the
                    // version that was announced. A mismatched release asset
                    // passes every hash check and still installs the wrong app.
                    val identity = AppUpdater.apkIdentity(app, apk)
                    val installed = ui.appVersionCode.toLong()
                    when {
                        identity == null -> {
                            apk.delete()
                            ui = ui.copy(
                                appUpdateBusy = false,
                                appUpdateProgress = -1,
                                appUpdateRate = 0,
                                appUpdatePart = false,
                                appUpdateStatus = "The downloaded file is not a readable APK, so it was discarded.",
                            )
                        }
                        installed > 0 && !AppUpdater.newerThan(identity.versionCode, installed) -> {
                            apk.delete()
                            ui = ui.copy(
                                appUpdateBusy = false,
                                appUpdateProgress = -1,
                                appUpdateRate = 0,
                                appUpdatePart = false,
                                appUpdateStatus = "That APK is ${identity.versionName} (${identity.versionCode}), " +
                                    "which is not newer than the installed ${ui.appVersionName} (${ui.appVersionCode}). Discarded.",
                            )
                        }
                        else -> {
                            ui = ui.copy(
                                appUpdateBusy = false,
                                appUpdateProgress = 100,
                                appUpdateRate = 0,
                                appUpdatePart = false,
                                appUpdateStatus = "Verified v${identity.versionName} (${identity.versionCode}). Android will ask before installing.",
                            )
                            AppUpdater.install(app, apk).onFailure { error ->
                                ui = ui.copy(appUpdateStatus = "Could not open the installer: ${error.message}")
                            }
                        }
                    }
                },
                onFailure = { error ->
                    // A cancel keeps the bytes; a failure may have kept them too
                    // (a cut-off is resumable). Say which, and how much is held.
                    val kept = if (ui.appUpdateBytes > 0) {
                        " ${AppUpdater.size(ui.appUpdateBytes)} is kept, so Download continues from there."
                    } else {
                        ""
                    }
                    ui = ui.copy(
                        appUpdateBusy = false,
                        appUpdateRate = 0,
                        appUpdateStatus = if (error is kotlinx.coroutines.CancellationException) {
                            "Download stopped.$kept"
                        } else {
                            (error.message ?: "Download failed") + kept
                        },
                    )
                },
            )
            appDownloadJob = null
        }
    }

    /** Stops the transfer. The bytes already on disk survive, by design. */
    fun cancelAppUpdate() {
        appDownloadJob?.cancel()
        appDownloadJob = null
        ui = ui.copy(
            appUpdateBusy = false,
            appUpdateRate = 0,
            appUpdateStatus = if (ui.appUpdateBytes > 0) {
                "Download stopped. ${AppUpdater.size(ui.appUpdateBytes)} is kept, so Download continues from there."
            } else {
                "Download stopped."
            },
        )
    }

    /** The bundle on disk is what runs, not the APK's stamped copy. */
    fun checkEngineUpdate() {
        if (ui.engineUpdateBusy || ui.engineUpdating) return
        ui = ui.copy(engineUpdateBusy = true, engineUpdateStatus = null)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val installed = withContext(Dispatchers.IO) { EngineRuntime.bundleVersion(app) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    EngineUpdater.newest(EngineUpdater.fetch(), installed?.let { EngineUpdater.version(it) })
                }
            }
            ui = ui.copy(
                engineVersion = installed,
                engineUpdateBusy = false,
                engineUpdate = result.getOrNull(),
                engineUpdateStatus = result.fold(
                    onSuccess = { release ->
                        if (release == null) "No newer engine · ${installed ?: "unknown"}" else "${release.tag} is available"
                    },
                    onFailure = { "Check failed: ${it.message ?: it.javaClass.simpleName}" },
                ),
            )
        }
    }

    fun installEngineUpdate() {
        val release = ui.engineUpdate ?: return
        if (ui.engineUpdating) return
        ui = ui.copy(engineUpdating = true, engineUpdateStatus = "Downloading ${release.tag}…")
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) { EngineUpdater.install(app, release) }
            val installed = withContext(Dispatchers.IO) { EngineRuntime.bundleVersion(app) }
            ui = ui.copy(
                engineUpdating = false,
                engineVersion = installed,
                engineUpdate = null,
                engineUpdateStatus = result.fold(
                    onSuccess = { tag -> "Installed $tag" },
                    onFailure = { "Install failed: ${it.message}" },
                ),
            )
            if (result.isSuccess) {
                credentialRepairTried = false
                probeEngine()
                reconnect()
            }
        }
    }

    // ---- terminal ----

    /** The PTY's screen. Mutated on the main thread; Compose repaints on revision. */
    val terminalModel = TerminalModel()
    private var terminal: EngineTerminal? = null

    fun openTerminal() {
        val api = api ?: run {
            toast("Connect to the engine first")
            return
        }
        terminal?.close()
        terminalModel.reset()
        ui = ui.copy(
            terminalOpen = true,
            terminalRevision = terminalModel.revision,
            terminalConnected = false,
            terminalError = null,
        )
        val directory = prefs.workdir.takeIf { it.isNotBlank() }
        val engine = EngineTerminal(
            api = api,
            directory = directory,
            onText = { chunk ->
                viewModelScope.launch {
                    terminalModel.feed(chunk)
                    val reply = terminalModel.takeResponses()
                    if (reply.isNotEmpty()) terminal?.send(reply)
                    ui = ui.copy(terminalRevision = terminalModel.revision)
                }
            },
            onState = { connected, error ->
                viewModelScope.launch {
                    ui = ui.copy(terminalConnected = connected, terminalError = error)
                }
            },
        )
        terminal = engine
        engine.open()
    }

    fun closeTerminal() {
        terminal?.close()
        terminal = null
        ui = ui.copy(terminalOpen = false, terminalConnected = false, terminalError = null)
    }

    fun terminalSend(text: String) {
        terminal?.send(text)
    }

    fun terminalInterrupt() {
        terminal?.send("\u0003")
    }

    fun terminalResize(cols: Int, rows: Int) {
        if (cols == terminalModel.cols && rows == terminalModel.rows) return
        terminalModel.resize(cols, rows)
        terminal?.resize(cols, rows)
        ui = ui.copy(terminalRevision = terminalModel.revision)
    }

    fun terminalClear() {
        // Ctrl-L asks the shell to clear its own screen. Resetting the model
        // alone would leave the shell's cursor and erase state pointing at text
        // the model no longer has, so the next prompt paints in the wrong place.
        val live = terminal
        if (live != null && ui.terminalConnected) {
            live.send("\u000c")
            return
        }
        terminalModel.reset()
        ui = ui.copy(terminalRevision = terminalModel.revision)
    }

    fun openInfinite() {
        // The desktop opens its ConnectionDialog once on a new install. The
        // phone's version is one page: what works here, and one tap to use it.
        if (!prefs.infiniteSetupDone) {
            openSetup()
            return
        }
        showInfinite()
    }

    private fun showInfinite() {
        ui = ui.sheet("infinite")
        measureLatency()
        loadUsage()
        refreshInfinite()
        refreshRoutes()
    }

    /** What this phone can route through right now: VPN apps, Orbot, the VPN flag. */
    fun refreshRoutes() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val found = withContext(Dispatchers.IO) {
                Triple(
                    RouteExtras.installed(app),
                    RouteExtras.vpnActive(app),
                    RouteExtras.orbotListening(),
                )
            }
            ui = ui.copy(tunnels = found.first, vpnActive = found.second, orbotReady = found.third)
        }
    }

    fun openSetup() {
        ui = ui.sheet("setup").copy(setupOpen = true)
        refreshRoutes()
        // The page reports what the route engine says, never the defaults the
        // screen started with. 1.9.1 skipped this, so a phone with the daemon up
        // read "Route engine: missing" on its own first-run page.
        refreshInfinite()
    }

    fun closeSetup(skip: Boolean = false) {
        prefs.infiniteSetupDone = true
        ui = ui.copy(setupOpen = false)
        if (skip) return
        showInfinite()
    }

    /**
     * One tap on the first-run page: Auto, Auto-rotate armed, panel open.
     *
     * Both daemon calls go out from one coroutine. `setInfiniteAutoRotate` takes
     * the busy flag, and `setInfiniteMode` returns at its guard while that flag
     * is held — so calling them in sequence from the click thread, which is what
     * 1.9.1 did, armed Auto-rotate and silently left the mode where it was.
     */
    fun setupAuto() {
        prefs.infiniteSetupDone = true
        showInfinite()
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val app = getApplication<Application>()
            try {
                withContext(Dispatchers.IO) {
                    InfiniteDaemon.setOptions(app, JSONObject().put("auto", true))
                }
                val result = withContext(Dispatchers.IO) { InfiniteDaemon.setMode(app, "AUTO") }
                val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(app) }
                val message = result.optString("message").takeIf { it.isNotBlank() }
                ui = ui.copy(
                    infinite = state,
                    infiniteBusy = false,
                    toast = if (result.optBoolean("ok")) {
                        message ?: "Auto is armed; the first request picks the route."
                    } else {
                        message ?: "The route engine did not answer"
                    },
                )
                if (result.optBoolean("ok")) probeEngine()
            } finally {
                if (ui.infiniteBusy) ui = ui.copy(infiniteBusy = false)
            }
        }
    }

    /** Reads the route engine's live state for the Infinite panel. */
    fun refreshInfinite() {
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) {
                InfiniteDaemon.state(getApplication<Application>())
            }
            ui = ui.copy(infinite = state)
        }
    }

    /** Auto picks the first route that connects; a name picks that route; NONE is direct. */
    fun setInfiniteMode(mode: String) {
        if (ui.infiniteBusy) return
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                InfiniteDaemon.setMode(getApplication<Application>(), mode)
            }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(getApplication<Application>()) }
            val message = result.optString("message").takeIf { it.isNotBlank() }
            ui = ui.copy(
                infinite = state,
                infiniteBusy = false,
                toast = if (result.optBoolean("ok")) message else message ?: "The route engine did not answer",
            )
            // A route that did not work leaves the engine where it was.
            if (result.optBoolean("ok")) probeEngine()
        }
    }

    /** Rotates the route in use and reports the address that actually answers. */
    fun infiniteNewIp() {
        if (ui.infiniteBusy) return
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                InfiniteDaemon.newIp(getApplication<Application>())
            }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(getApplication<Application>()) }
            val ip = result.optString("ip").takeIf { it.isNotBlank() }
            val message = result.optString("message").takeIf { it.isNotBlank() }
            ui = ui.copy(
                infinite = state,
                infiniteBusy = false,
                toast = when {
                    result.optBoolean("ok") && ip != null -> "New IP: $ip"
                    result.optBoolean("ok") -> message ?: "New IP"
                    else -> message ?: "The route engine did not answer"
                },
            )
        }
    }

    /**
     * Stops a rotation or a switch that is taking too long. This is the one
     * control that has to work *while* an action runs — the daemon's own budget
     * is 240 s, and `/stop` cancels the rotation and force-releases the lock —
     * so it does not return early on the busy flag the way the others do.
     */
    fun infiniteStop() {
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                InfiniteDaemon.stopAction(getApplication<Application>())
            }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(getApplication<Application>()) }
            ui = ui.copy(
                infinite = state,
                infiniteBusy = false,
                toast = result.optString("message").takeIf { it.isNotBlank() },
            )
        }
    }

    /**
     * Auto-rotate: `auto` is the switch that arms the free-limit reset. The
     * watcher refuses to rotate when it is off, so this — not `autoRoute`,
     * which only records that Auto picked the route — is what the panel's
     * switch must carry.
     */
    fun setInfiniteAutoRotate(on: Boolean) = setInfiniteOptions(JSONObject().put("auto", on))

    /** Keep changing IPs until one answers instead of stopping after `attempts`. */
    fun setInfiniteRotateForever(on: Boolean) =
        setInfiniteOptions(JSONObject().put("rotateForever", on))

    /** Sends "continue" as soon as the IP changes instead of probing it first. */
    fun setInfiniteFast(on: Boolean) = setInfiniteOptions(JSONObject().put("fast", on))

    /** Tighter WARP timings for Wi-Fi that drops the tunnel. */
    fun setInfiniteWarpStable(on: Boolean) =
        setInfiniteOptions(JSONObject().put("warpStable", on))

    /** Resumes a `/goal` paused by the free limit after a rotation worked. */
    fun setInfiniteAutoResumeGoal(on: Boolean) =
        setInfiniteOptions(JSONObject().put("autoResumeGoal", on))

    fun setInfiniteWarpEngine(engine: String) =
        setInfiniteOptions(JSONObject().put("warpEngine", engine))

    /** How many addresses one rotation tries before it reports. The daemon clamps 15..50. */
    fun setInfiniteAttempts(value: Int) =
        setInfiniteOptions(JSONObject().put("attempts", value.coerceIn(15, 50)))

    /** Two letters, like ES; the daemon drops anything else back to "any country". */
    fun setInfiniteCountry(value: String) =
        setInfiniteOptions(JSONObject().put("country", value.trim().uppercase().take(2)))

    /** A provider URL that changes the IP when it is opened. */
    fun setInfiniteRotateUrl(value: String) =
        setInfiniteOptions(JSONObject().put("rotateUrl", value.trim()))

    /** The Proxy mode's list; empty means the free list. */
    fun setInfiniteProxies(value: String) =
        setInfiniteOptions(JSONObject().put("custom", value), reapply = "PROXY")

    /** The SOCKS5 list the bridge connects through. */
    fun setInfiniteSocks(value: String) =
        setInfiniteOptions(JSONObject().put("socks", value), reapply = "SOCKS")

    /**
     * The daemon only reads a list when the mode starts, so a change while that
     * mode is the route in use re-applies it, the same as the desktop settings.
     */
    private fun setInfiniteOptions(patch: JSONObject, reapply: String? = null) {
        if (ui.infiniteBusy) return
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) { InfiniteDaemon.setOptions(app, patch) }
            var message = result.optString("message").takeIf { it.isNotBlank() }
            if (result.optBoolean("ok") && reapply != null && ui.infinite.mode.uppercase() == reapply) {
                val applied = withContext(Dispatchers.IO) { InfiniteDaemon.setMode(app, reapply) }
                message = applied.optString("message").takeIf { it.isNotBlank() } ?: message
            }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(app) }
            ui = ui.copy(infinite = state, infiniteBusy = false, toast = message)
        }
    }

    /** Hands out addresses a rotation already used, for a list the provider changed. */
    fun infiniteClearBurned() {
        if (ui.infiniteBusy) return
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) { InfiniteDaemon.clearBurned(app) }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(app) }
            ui = ui.copy(
                infinite = state,
                infiniteBusy = false,
                toast = result.optString("message").takeIf { it.isNotBlank() },
            )
        }
    }

    /**
     * Puts the tuning back the way the desktop's Restore defaults does: the free
     * proxy list, Auto-rotate on, Fast mode off. The route, the SOCKS list and
     * the change-IP URL are the person's own and stay.
     */
    fun infiniteRestoreDefaults() = setInfiniteOptions(
        JSONObject()
            .put("auto", true)
            .put("country", "")
            .put("custom", "")
            .put("fast", false)
            .put("rotateForever", false)
            .put("autoResumeGoal", false),
    )

    /**
     * The connection doctor: checks the exit address and rebuilds the route only
     * when nothing answers. On Auto it runs the ordered search; on a route the
     * person picked by name it reconnects that one, so a working URnetwork login
     * is not swapped for WARP because the Wi-Fi blinked.
     */
    fun infiniteFixConnection() {
        if (ui.infiniteBusy) return
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) { InfiniteDaemon.fix(app) }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(app) }
            val message = result.optString("message").takeIf { it.isNotBlank() }
            ui = ui.copy(
                infinite = state,
                infiniteBusy = false,
                toast = when {
                    result.optBoolean("ok") -> message ?: "The route answers"
                    else -> message ?: "Nothing answered; the route was left as it was"
                },
            )
        }
    }

    /**
     * Downloads a proxy list and adds it to the one saved, the desktop's Advanced
     * tab does the same. The download happens in the daemon, which caps the body
     * and refuses anything that is not a web URL.
     */
    fun infiniteFetchList(url: String) {
        val address = url.trim()
        if (address.isEmpty() || ui.infiniteBusy) return
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) { InfiniteDaemon.fetchList(app, address) }
            val fetched = result.optString("text")
            if (!result.optBoolean("ok") || fetched.isBlank()) {
                ui = ui.copy(
                    infiniteBusy = false,
                    toast = result.optString("message").takeIf { it.isNotBlank() }
                        ?: "That URL did not return a plain-text list",
                )
                return@launch
            }
            val existing = ui.infinite.custom.trim()
            val merged = listOf(existing, fetched.trim()).filter { it.isNotEmpty() }.joinToString("\n")
            ui = ui.copy(infiniteBusy = false)
            val lines = fetched.lineSequence().count { it.isNotBlank() }
            toast("Added $lines ${if (lines == 1) "line" else "lines"} from that URL; saving.")
            setInfiniteProxies(merged)
        }
    }

    fun reconnect() {
        startStream()
        measureLatency()
        refreshSessions(showLoading = false)
    }

    // ---- Infinite: parity surfaces ----

    /** The status card's full detail, the desktop's "Full detail" switch. */
    fun setInfiniteVerbose(on: Boolean) {
        prefs.infiniteVerbose = on
        ui = ui.copy(infiniteVerbose = on)
    }

    /** The panel opens with the tuning visible; the desktop's Advanced mode. */
    fun setInfiniteAdvanced(on: Boolean) {
        prefs.infiniteAdvanced = on
        ui = ui.copy(infiniteAdvanced = on)
    }

    /** Opens a tunnel app: an Android VPN is switched on there, not from here. */
    fun openTunnel(pkg: String) {
        if (!RouteExtras.open(getApplication(), pkg)) toast("That app could not be opened")
    }

    /**
     * Tor on a phone is Orbot's SOCKS5 port. If Orbot is running, the SOCKS
     * route carries it; otherwise the panel says to start it rather than
     * switching to a route that cannot answer.
     */
    fun connectTor() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val ready = withContext(Dispatchers.IO) { RouteExtras.orbotListening() }
            ui = ui.copy(orbotReady = ready)
            if (!ready) {
                toast(
                    if (RouteExtras.isInstalled(app, "org.torproject.android")) {
                        "Start Orbot first, then choose Tor again"
                    } else {
                        "Install Orbot, start it, then choose Tor again"
                    },
                )
                return@launch
            }
            // The saved list is what the SOCKS route connects through; write it
            // and switch, so the person does not have to type a port.
            ui = ui.copy(infiniteBusy = true)
            val saved = withContext(Dispatchers.IO) {
                InfiniteDaemon.setOptions(app, JSONObject().put("socks", RouteExtras.orbotSocks()))
            }
            val switched = withContext(Dispatchers.IO) { InfiniteDaemon.setMode(app, "SOCKS") }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(app) }
            ui = ui.copy(
                infinite = state,
                infiniteBusy = false,
                toast = switched.optString("message").takeIf { it.isNotBlank() }
                    ?: saved.optString("message").takeIf { it.isNotBlank() }
                    ?: "Tor through Orbot",
            )
            if (switched.optBoolean("ok")) probeEngine()
        }
    }

    // ---- Auto JB ----

    fun openAgentsMd() {
        ui = ui.sheet("agentsMd").copy(agentsMdOpen = true)
        loadAgentsMd()
    }

    fun closeAgentsMd() {
        ui = ui.copy(agentsMdOpen = false)
    }

    fun loadAgentsMd() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.agentsMd(app) }
            ui = ui.copy(agentsMd = state)
        }
    }

    /** Every Auto JB call answers the whole state, so the panel keeps no copy. */
    private fun agentAction(message: String? = null, work: () -> AgentsMdState) {
        if (ui.agentsBusy) return
        ui = ui.copy(agentsBusy = true)
        viewModelScope.launch {
            val state = withContext(Dispatchers.IO) { work() }
            ui = ui.copy(
                agentsMd = state,
                agentsBusy = false,
                toast = state.message.takeIf { it.isNotBlank() }
                    ?: message?.takeIf { state.ok },
            )
        }
    }

    fun setAutoJbEnabled(on: Boolean) {
        val app = getApplication<Application>()
        agentAction(if (on) "Auto JB on" else "Auto JB off") {
            InfiniteDaemon.setAutoJbEnabled(app, on)
        }
    }

    fun applyAutoJb(content: String) {
        val app = getApplication<Application>()
        agentAction("Applied") { InfiniteDaemon.setAutoJbContent(app, content) }
    }

    fun resetAutoJb() {
        val app = getApplication<Application>()
        agentAction("Cleared") { InfiniteDaemon.resetAutoJb(app) }
    }

    fun selectAutoJbPreset(id: String) {
        val app = getApplication<Application>()
        agentAction("Preset loaded") { InfiniteDaemon.selectAutoJbPreset(app, id) }
    }

    fun saveAutoJbPreset(name: String, content: String) {
        if (name.isBlank() || content.isBlank()) return
        val app = getApplication<Application>()
        agentAction("Preset saved") { InfiniteDaemon.saveAutoJbPreset(app, name.trim(), content) }
    }

    fun deleteAutoJbPreset(id: String) {
        val app = getApplication<Application>()
        agentAction("Preset removed") { InfiniteDaemon.deleteAutoJbPreset(app, id) }
    }

    // ---- provider lanes ----

    fun openProviders() {
        ui = ui.sheet("providers").copy(providersOpen = true)
        refreshProviders()
    }

    fun closeProviders() {
        ui = ui.copy(providersOpen = false)
    }

    fun refreshProviders() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val status = withContext(Dispatchers.IO) { InfiniteDaemon.providers(app) }
            ui = ui.copy(lanes = status)
        }
    }

    /**
     * The two free lanes the desktop writes into opencode.json. The engine reads
     * that file at start, so a change lands after a restart; the sheet says so.
     */
    fun saveProviderLanes(deepaiKey: String, omnirouteUrl: String, omnirouteKey: String) {
        ui = ui.copy(infiniteBusy = true)
        viewModelScope.launch {
            val app = getApplication<Application>()
            val result = withContext(Dispatchers.IO) {
                InfiniteDaemon.saveProviders(app, deepaiKey, omnirouteUrl, omnirouteKey)
            }
            val status = withContext(Dispatchers.IO) { InfiniteDaemon.providers(app) }
            ui = ui.copy(
                lanes = status,
                infiniteBusy = false,
                toast = result.optString("message").takeIf { it.isNotBlank() }
                    ?: if (result.optBoolean("ok")) "Saved" else "The keys were not saved",
            )
        }
    }

    /**
     * Support bundle for the route engine: its state, history, lines and logs.
     *
     * The state is a real HTTP round trip to the daemon, so this is a suspend
     * call. 1.9.1 ran it straight from the sheet's click handler, and Android
     * answered the main-thread socket with NetworkOnMainThreadException — the
     * bundle that got copied was the exception, not the route.
     */
    suspend fun infiniteDiagnosticsText(): String = withContext(Dispatchers.IO) {
        val app = getApplication<Application>()
        val body = runCatching { InfiniteDaemon.diagnostics(app).toString(2) }.getOrNull()
            ?: "The route engine did not answer"
        buildString {
            appendLine("OC Infinite route diagnostics")
            appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}) - ${Diagnostics.deviceLabel()}")
            appendLine(body)
            val daemon = InfiniteDaemon.tail(app, 40)
            if (daemon.isNotBlank()) {
                appendLine("--- route engine log ---")
                appendLine(daemon)
            }
            val engine = engine.logTail(40)
            if (engine.isNotBlank()) {
                appendLine("--- engine log ---")
                appendLine(engine)
            }
        }
    }

    /** Fetches the bundle off the click thread, then puts it on the clipboard. */
    fun copyInfiniteDiagnostics() {
        viewModelScope.launch {
            val text = infiniteDiagnosticsText()
            runCatching {
                val clipboard = getApplication<Application>()
                    .getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(
                    ClipData.newPlainText("OC Infinite route diagnostics", text),
                )
            }
            toast("Route diagnostics copied")
        }
    }

    /**
     * The desktop heals a dead route on its own: a mode other than Direct whose
     * proxy stopped answering is repaired at most every two minutes, but only
     * while Auto-rotate is off — during a limit recovery the watcher owns the
     * route and a doctor switching modes would break it.
     */
    private fun healRouteIfNeeded() {
        val route = ui.infinite
        if (!route.running || route.mode.uppercase() == "NONE") return
        if (route.auto || route.recovering || route.rotating || ui.infiniteBusy) return
        val now = System.currentTimeMillis()
        if (now - lastHealAt < 120_000) return
        lastHealAt = now
        val app = getApplication<Application>()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { InfiniteDaemon.fix(app) }
            val state = withContext(Dispatchers.IO) { InfiniteDaemon.state(app) }
            val message = result.optString("message").takeIf { it.isNotBlank() }
            ui = ui.copy(infinite = state, toast = if (result.optBoolean("ok")) null else message)
        }
    }

    /** Keeps the surface honest after the app was backgrounded. */
    fun onResume() {
        foreground = true
        AppForeground.enter(ui.session?.id)
        probeEngine(autoStart = true)
        probeStorage()
        // The channel is asked on start. An app left open for hours would never
        // see a release that landed meanwhile, so coming back asks again - at
        // most once per interval, and a dismissed release still stays quiet.
        maybeRecheckAppUpdate()
        if (ui.config == null) return
        if (!ui.streamConnected) startStream()
        startPolling()
        if (ui.screen == Screen.Chat) refreshChat() else refreshSessions(showLoading = false)
        openPendingSession()
    }

    /** Nothing on screen means no stream and no polling; battery is not free. */
    fun onPause() {
        foreground = false
        AppForeground.leave()
        stopStream()
        pollJob?.cancel()
        pollJob = null
    }

    fun closeInfinite() {
        ui = ui.copy(infiniteOpen = false)
    }

    fun openSettings() {
        ui = ui.sheet("settings").copy(engineVersion = EngineRuntime.bundleVersion(getApplication()))
        probeEngine()
        probeStorage()
    }

    fun closeSettings() {
        ui = ui.copy(settingsOpen = false)
    }

    fun openModelSheet() {
        if (ui.models.isEmpty()) loadCatalog()
        ui = ui.sheet("model")
    }

    fun openAgentSheet() {
        if (ui.agents.isEmpty()) loadCatalog()
        ui = ui.sheet("agent")
    }

    fun openServersSheet() {
        ui = ui.sheet("servers")
    }

    fun closeSheets() {
        ui = ui.copy(modelSheet = false, agentSheet = false, serversSheet = false, helpOpen = false)
    }

    fun openHelp() {
        ui = ui.sheet("help")
    }

    /** Only one sheet at a time: stacked bottom sheets are a mess on a phone. */
    private fun UiState.sheet(name: String): UiState = copy(
        infiniteOpen = name == "infinite",
        settingsOpen = name == "settings",
        modelSheet = name == "model",
        agentSheet = name == "agent",
        serversSheet = name == "servers",
        helpOpen = name == "help",
        engineSheet = name == "engine",
        agentsMdOpen = name == "agentsMd",
        providersOpen = name == "providers",
        setupOpen = name == "setup",
    )

    fun toast(message: String?) {
        ui = ui.copy(toast = message)
    }

    fun dismissToast() {
        ui = ui.copy(toast = null)
    }

    fun clearConnectError() {
        ui = ui.copy(connectError = null)
    }
}

