package app.duxludi.thortest

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.widget.TextView

/** Stands in for a game: counts every controller press it receives. */
class FakeGameActivity : Activity() {
    private lateinit var text: TextView
    private var stickHeld = false
    private val refresh: () -> Unit = { render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        text = TextView(this).apply {
            gravity = Gravity.CENTER
            textSize = 24f
            setTextColor(Color.WHITE)
        }
        setContentView(text)
        Shared.listeners += refresh
        render()
    }

    override fun onDestroy() {
        Shared.listeners -= refresh
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) = render()

    private fun render() {
        val focused = hasWindowFocus()
        text.setBackgroundColor(Color.parseColor(if (focused) "#14532D" else "#7F1D1D"))
        text.text = "PRETEND GAME (screen ${windowManager.defaultDisplay.displayId})\n\n" +
            (if (focused) "This screen has the controller" else "This screen LOST the controller") +
            "\n\nButtons received here: ${Shared.gameButtons}\nLast button: ${Shared.lastButton}"
    }

    private fun count(name: String) {
        Shared.gameButtons++
        Shared.lastButton = "$name, went to the game"
        Shared.changed()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (Shared.isControllerPress(event)) count(Shared.name(event))
        return if (event.keyCode == KeyEvent.KEYCODE_BACK) true else super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val pushed = Shared.isStickPush(event)
        if (pushed && !stickHeld) count("STICK OR D-PAD")
        stickHeld = pushed
        return super.dispatchGenericMotionEvent(event)
    }
}
