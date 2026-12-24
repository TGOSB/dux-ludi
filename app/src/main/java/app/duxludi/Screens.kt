package app.duxludi

import android.app.Activity
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.view.Display

/** Finds the device's screens and moves the app between them. */
object Screens {
    const val PLACED = "placed"
    const val GUIDE = "guide"
    const val GAME = "game"

    private fun all(c: Context): List<Display> =
        c.getSystemService(DisplayManager::class.java).displays.filter { it.flags and Display.FLAG_PRIVATE == 0 }

    @Suppress("DEPRECATION")
    fun current(a: Activity): Int = a.windowManager.defaultDisplay.displayId

    fun other(a: Activity): Int? = all(a).firstOrNull { it.displayId != current(a) }?.displayId

    fun smallest(c: Context): Int? =
        all(c).takeIf { it.size > 1 }?.minByOrNull { it.mode.physicalWidth * it.mode.physicalHeight }?.displayId

    /** Brings back a window that is open on [displayId] already. Returns false if there is none. */
    fun show(a: Activity, displayId: Int): Boolean {
        val there = windows.lastOrNull { it !== a && !it.isFinishing && !it.isDestroyed && current(it) == displayId } ?: return false
        val task = a.getSystemService(ActivityManager::class.java).appTasks.firstOrNull {
            @Suppress("DEPRECATION")
            it.taskInfo?.id == there.taskId
        } ?: return false
        task.moveToFront()
        return true
    }

    /** Every open window of the app. */
    val windows = mutableListOf<Activity>()

    /** Opens a window of the app on [displayId], showing the given guide or game. Returns false if the device refuses. */
    fun open(a: Activity, displayId: Int, guideId: String? = null, gameId: String? = null, beside: Boolean = false): Boolean {
        val intent = Intent(a, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            .addFlags(if (beside) Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT else 0).putExtra(PLACED, true).putExtra(GUIDE, guideId).putExtra(GAME, gameId)
        return try {
            a.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
            true
        } catch (e: SecurityException) {
            false
        }
    }
}
