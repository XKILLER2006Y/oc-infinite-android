package ai.ocinfinity.mobile

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings

/**
 * Android's power management can freeze or kill a background app, and OEM builds
 * (ColorOS, OxygenOS, MIUI) trim harder than stock. A foreground service gets the
 * engine most of the way; the exemption is the one switch the user controls that
 * makes it dependable when the screen is off.
 *
 * Pure intent construction, so the sheet can show the real state instead of
 * promising something it cannot check.
 */
object Battery {
    fun exempt(context: Context): Boolean {
        val power = context.getSystemService(PowerManager::class.java) ?: return false
        return power.isIgnoringBatteryOptimizations(context.packageName)
    }

    /** The direct request when the system allows it. */
    fun requestIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${context.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** The list of apps when a build refuses the direct dialog. */
    fun listIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun request(context: Context) {
        val direct = runCatching { context.startActivity(requestIntent(context)) }
        if (direct.isFailure) runCatching { context.startActivity(listIntent()) }
    }
}
