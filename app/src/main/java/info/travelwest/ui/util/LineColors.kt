package info.travelwest.ui.util

import androidx.compose.ui.graphics.Color
import info.travelwest.data.local.AppColorTheme
import android.graphics.Color as AndroidColor

/**
 * Stable, deterministic colours for bus line names. Any string works (1, 2, U3, A4, …):
 * the same line always gets the same colour, in both the arrivals board and the map.
 * The selected colour theme controls the saturation/brightness of the palette.
 */
object LineColors {
    /** ARGB int suitable for android.graphics drawable tinting. */
    fun argb(
        lineName: String,
        theme: AppColorTheme = AppColorTheme.TRAVELWEST,
    ): Int {
        val hash = fnv1a(lineName.trim().ifBlank { "?" })
        // Golden-ratio spacing keeps similar strings far apart on the colour wheel.
        val hue = ((hash and 0x7fff_ffff).toFloat() * 137.508f) % 360f
        return AndroidColor.HSVToColor(floatArrayOf(hue, theme.palette.lineSaturation, theme.palette.lineValue))
    }

    /** Compose colour for the arrival board badge. */
    fun compose(
        lineName: String,
        theme: AppColorTheme = AppColorTheme.TRAVELWEST,
    ): Color = Color(argb(lineName, theme))

    /** White or black text chosen for legibility against [argb]. */
    fun textColor(
        lineName: String,
        theme: AppColorTheme = AppColorTheme.TRAVELWEST,
    ): Color {
        val colour = argb(lineName, theme)
        val r = AndroidColor.red(colour)
        val g = AndroidColor.green(colour)
        val b = AndroidColor.blue(colour)
        val luminance = (0.299f * r + 0.587f * g + 0.114f * b) / 255f
        return if (luminance > 0.6f) Color(0xFF1A1A1A) else Color.White
    }

    /** FNV-1a 32-bit hash: stable across app restarts and devices. */
    private fun fnv1a(text: String): Int {
        var hash: Int = 0x811c9dc5.toInt()
        for (byte in text.toByteArray(Charsets.UTF_8)) {
            hash = (hash xor (byte.toInt() and 0xff)) * 0x0100_0193
        }
        return hash
    }
}
