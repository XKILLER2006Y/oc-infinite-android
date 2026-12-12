package ai.ocinfinity.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.ocinfinity.mobile.ui.OcTheme
import ai.ocinfinity.mobile.ui.Root

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)
    private var openSession by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        link = intent?.dataString
        openSession = intent?.getStringExtra(EXTRA_SESSION)
        enableEdgeToEdge()
        setContent {
            val vm: AppViewModel = viewModel()
            val ui = vm.ui
            val dark = when (ui.themeMode) {
                1 -> false
                2 -> true
                else -> isSystemInDarkTheme()
            }
            LaunchedEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            LaunchedEffect(openSession) {
                val session = openSession ?: return@LaunchedEffect
                openSession = null
                vm.requestOpenSession(session)
            }
            OcTheme(themeMode = ui.themeMode, accent = ui.accent, dynamic = ui.dynamic) {
                Root(vm, link)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        link = intent.dataString
        intent.getStringExtra(EXTRA_SESSION)?.let { openSession = it }
    }

    companion object {
        const val EXTRA_SESSION = "ai.ocinfinity.mobile.SESSION"
    }
}
