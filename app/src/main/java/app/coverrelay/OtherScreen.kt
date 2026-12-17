package app.coverrelay

import android.content.Context
import android.hardware.display.DisplayManager
import android.view.Display

/**
 * Which display is the other screen (the Thor's bottom one). Android can also list virtual displays made by other apps,
 * screen recording or casting. A window put on one of those is never seen, so built-in screens come first, and private
 * and virtual displays are never used.
 */
object OtherScreen {
    // Display.getType() isn't public, so it may not answer. The name is used then.
    private fun type(d: Display): Int? = runCatching { Display::class.java.getMethod("getType").invoke(d) as Int }.getOrNull()

    private fun score(d: Display): Int? = if (d.flags and Display.FLAG_PRIVATE != 0) null else when (type(d)) {
        1 -> 3 // built in
        2 -> 2 // plugged in
        null -> if (d.name.contains("virtual", true)) null else 1
        5 -> null // virtual
        else -> 0 // wireless, and the overlays used for testing
    }

    private fun all(context: Context) = context.getSystemService(DisplayManager::class.java).displays.toList()

    /** The screen besides [here] that someone can see, or null. */
    fun other(context: Context, here: Int): Display? =
        all(context).filter { it.displayId != here && score(it) != null }.maxByOrNull { score(it)!! }

    /** Every display Android lists, for Options. */
    fun describe(context: Context): String = all(context).joinToString("\n") { d ->
        val type = when (type(d)) { 1 -> "built in"; 2 -> "plugged in"; 3 -> "wireless"; 4 -> "simulated"; 5 -> "virtual"; else -> "type unknown" }
        val state = when (d.state) { Display.STATE_ON -> "on"; Display.STATE_OFF -> "off"; else -> "state ${d.state}" }
        "Screen ${d.displayId}: ${d.name}, $type, $state"
    }
}
