package ai.ocinfinity.mobile.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import ai.ocinfinity.mobile.AppViewModel
import ai.ocinfinity.mobile.Screen

@Composable
fun Root(vm: AppViewModel, link: String?) {
    val ui = vm.ui
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) vm.onResume()
            if (event == Lifecycle.Event.ON_STOP) vm.onPause()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(link) {
        if (!link.isNullOrBlank()) vm.offerPairing(link)
    }

    LaunchedEffect(ui.toast) {
        ui.toast?.let { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            vm.dismissToast()
        }
    }

    if (ui.terminalOpen) {
        BackHandler { vm.closeTerminal() }
        TerminalScreen(vm)
        return
    }

    BackHandler(enabled = ui.screen == Screen.Chat) { vm.closeSession() }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val motion = rememberMotionEnabled()
        AnimatedContent(
            targetState = ui.screen,
            transitionSpec = {
                if (!motion) {
                    fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                } else {
                    val forward = targetState.ordinal > initialState.ordinal
                    val enter = slideInHorizontally(tween(260)) { width -> if (forward) width / 5 else -width / 5 } +
                        fadeIn(tween(220))
                    val exit = slideOutHorizontally(tween(200)) { width -> if (forward) -width / 5 else width / 5 } +
                        fadeOut(tween(160))
                    enter togetherWith exit
                }
            },
            label = "screen",
        ) { screen ->
            when (screen) {
                Screen.Connect -> ConnectScreen(vm)
                Screen.Sessions -> SessionsScreen(vm)
                Screen.Chat -> ChatScreen(vm)
            }
        }
    }

    if (ui.engineSheet) EngineSheet(vm)
    if (ui.appUpdateSheet) AppUpdateSheet(vm)
    if (ui.infiniteOpen) InfiniteSheet(vm)
    if (ui.agentsMdOpen) AgentsMdSheet(vm)
    if (ui.providersOpen) ProvidersSheet(vm)
    if (ui.setupOpen) SetupSheet(vm)
    if (ui.settingsOpen) SettingsSheet(vm)
    if (ui.modelSheet) ModelSheet(vm)
    if (ui.agentSheet) AgentSheet(vm)
    if (ui.serversSheet) ServersSheet(vm)
    if (ui.helpOpen) HelpSheet(vm)

    ui.pairingOffer?.let { offer ->
        PairingDialog(
            offer = offer,
            onConfirm = { vm.confirmPairing() },
            onDismiss = { vm.dismissPairing() },
        )
    }
}
