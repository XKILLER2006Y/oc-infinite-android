package ai.ocinfinity.mobile

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import java.io.File

/**
 * The app's own workspace is always writable. A real project folder on shared
 * storage needs "all files access" on Android 11+, because the engine runs
 * POSIX tools that cannot use a SAF content URI.
 */
object StorageAccess {
    fun hasAllFiles(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** The per-app "All files access" screen; the list screen is the fallback. */
    fun allFilesIntent(context: Context): Intent? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            )
        } else {
            null
        }

    fun sharedRoot(): File = Environment.getExternalStorageDirectory()

    /** Subdirectories a picker can show, or null when the listing is hidden. */
    fun directories(dir: File): List<File>? {
        if (!dir.isDirectory || !dir.canRead()) return null
        return dir.listFiles { file -> file.isDirectory && !file.isHidden }
            ?.sortedBy { it.name.lowercase() }
    }

    /** True when the path can be handed to the engine as a session directory. */
    fun usable(dir: File): Boolean = dir.isDirectory && dir.canRead() && dir.canWrite()
}
