package app.duxludi.thortest

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent

/** Counters shared by the two screens (both run in the same process). */
object Shared {
    var gameButtons = 0
    var guideButtons = 0
    var lastButton = "none yet"
    val listeners = mutableSetOf<() -> Unit>()

    fun changed() = listeners.toList().forEach { it() }

    fun displays(c: Context): List<Display> =
        c.getSystemService(DisplayManager::class.java).displays.toList()

    /** The panel with the fewest pixels. On the Thor that is the bottom one. */
    fun smallest(c: Context): Display? =
        displays(c).takeIf { it.size > 1 }?.minByOrNull { it.mode.physicalWidth * it.mode.physicalHeight }

    fun open(from: Activity, cls: Class<*>, displayId: Int): String? = try {
        from.startActivity(
            Intent(from, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle(),
        )
        null
    } catch (e: RuntimeException) {
        "Could not open on screen $displayId: ${e.message}"
    }

    fun isControllerPress(e: KeyEvent) =
        e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && e.flags and KeyEvent.FLAG_FALLBACK == 0 &&
            e.keyCode !in setOf(KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_POWER)

    fun isStickPush(e: MotionEvent) =
        e.isFromSource(InputDevice.SOURCE_JOYSTICK) &&
            listOf(MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y)
                .any { kotlin.math.abs(e.getAxisValue(it)) > 0.7f }

    fun name(e: KeyEvent) = KeyEvent.keyCodeToString(e.keyCode).removePrefix("KEYCODE_").replace('_', ' ')
}
