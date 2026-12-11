package ai.ocinfinity.mobile

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.ocinfinity.mobile.ui.OcTheme
import ai.ocinfinity.mobile.ui.Root

class MainActivity : ComponentActivity() {
    private var link by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        link = intent?.dataString
        enableEdgeToEdge()
        setContent {
            val vm: AppViewModel = viewModel()
            val ui = vm.ui
            OcTheme(themeMode = ui.themeMode, accent = ui.accent, dynamic = ui.dynamic) {
                Root(vm, link)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        link = intent.dataString
    }
}
