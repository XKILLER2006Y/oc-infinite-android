package ai.ocinfinity.mobile.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import ai.ocinfinity.mobile.AppViewModel

/**
 * Starting the engine is a plain button: the Node runtime ships inside the APK,
 * so there is no third-party app to install. Android 13+ wants a notification
 * permission for the foreground service; the engine starts either way, so a
 * denied prompt only hides the ongoing notification.
 */
@Composable
fun engineStarter(vm: AppViewModel): () -> Unit {
    val context = LocalContext.current
    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { vm.startEngine() }
    return {
        val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        if (needsPermission) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            vm.startEngine()
        }
    }
}
