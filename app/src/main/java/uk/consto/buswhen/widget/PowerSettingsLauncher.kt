package uk.consto.buswhen.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/**
 * Opens the system page for this app's battery mode, where the user can change
 * "Optimised" to "Unrestricted". Falls back to the app's system info page.
 */
object PowerSettingsLauncher {
    fun isExempt(context: Context): Boolean {
        val manager = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        return manager?.isIgnoringBatteryOptimizations(context.packageName) == true
    }

    fun open(context: Context) {
        val packageUri = Uri.parse("package:${context.packageName}")
        val candidates =
            listOf(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, packageUri),
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri),
            )
        candidates
            .map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
            .firstOrNull { it.resolveActivity(context.packageManager) != null }
            ?.let { runCatching { context.startActivity(it) } }
    }
}
