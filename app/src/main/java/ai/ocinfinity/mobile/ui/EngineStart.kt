package ai.ocinfinity.mobile.ui

import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import ai.ocinfinity.mobile.AppViewModel

/**
 * Termux declares RUN_COMMAND as a runtime permission, so Android requires an
 * explicit grant before the app may start the on-device engine.
 */
@Composable
fun engineStarter(vm: AppViewModel): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.startEngine()
        } else {
            vm.toast("Allow Termux commands to start the engine")
        }
    }
    return {
        val granted = ContextCompat.checkSelfPermission(context, "com.termux.permission.RUN_COMMAND") ==
            PackageManager.PERMISSION_GRANTED
        if (granted) {
            vm.startEngine()
        } else {
            launcher.launch("com.termux.permission.RUN_COMMAND")
        }
    }
}
