package app.duxludi.thortest

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** Stands in for the guide reader. Moves itself to the smaller screen on first launch. */
class GuideActivity : Activity() {
    private lateinit var status: TextView
    private lateinit var modeButton: Button
    private var handsOff = false
    private var taps = 0
    private var stickHeld = false
    private var error: String? = null
    private val refresh: () -> Unit = { render() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val pad = (12 * resources.displayMetrics.density).toInt()
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            setBackgroundColor(Color.parseColor("#111827"))
        }
        status = TextView(this).apply { textSize = 15f; setTextColor(Color.WHITE) }
        modeButton = button("") { setHandsOff(!handsOff) }
        column.addView(modeButton)
        column.addView(button("Tap me like a guide") { taps++; render() })
        column.addView(button("Open pretend game on the other screen") { openGame() })
        column.addView(button("Swap this to the other screen") { swap() })
        column.addView(button("Reset counts") {
            taps = 0; Shared.gameButtons = 0; Shared.guideButtons = 0; Shared.lastButton = "none yet"; Shared.changed()
        })
        column.addView(status)
        column.addView(TextView(this).apply {
            textSize = 15f
            setTextColor(Color.LTGRAY)
            text = "\n" + (1..60).joinToString("\n") { "Guide line $it: scroll me while you play." }
        })
        setContentView(ScrollView(this).apply { isFillViewport = true; addView(column) })
        Shared.listeners += refresh
        render()
        if (state == null) moveToSmallScreen()
    }

    override fun onDestroy() {
        Shared.listeners -= refresh
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) = render()

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setOnClickListener { action() }
    }

    private fun here() = @Suppress("DEPRECATION") windowManager.defaultDisplay.displayId

    private fun moveToSmallScreen() {
        val target = Shared.smallest(this)?.displayId ?: return
        if (target != here()) show(Shared.open(this, GuideActivity::class.java, target))
    }

    private fun other() = Shared.displays(this).firstOrNull { it.displayId != here() }?.displayId

    private fun swap() = openOnOther(GuideActivity::class.java)

    private fun openGame() = openOnOther(FakeGameActivity::class.java)

    private fun openOnOther(cls: Class<*>) {
        val target = other()
        show(if (target == null) "Only one screen found" else Shared.open(this, cls, target))
    }

    private fun show(message: String?) {
        error = message
        render()
    }

    private fun setHandsOff(on: Boolean) {
        handsOff = on
        if (on) window.addFlags(FLAG_NOT_FOCUSABLE) else window.clearFlags(FLAG_NOT_FOCUSABLE)
        render()
    }

    private fun render() {
        modeButton.text = if (handsOff) "Hands-off mode: ON" else "Hands-off mode: OFF"
        status.text = buildString {
            append("\nThis is on screen ${here()}. ")
            append(if (hasWindowFocus()) "It HAS the controller.\n" else "It does not have the controller.\n")
            append("Taps: $taps\nButtons to the game: ${Shared.gameButtons}\nButtons to this guide: ${Shared.guideButtons}\n")
            append("Last button: ${Shared.lastButton}\n\nScreens found:\n")
            Shared.displays(this@GuideActivity).forEach {
                append("  ${it.displayId}: ${it.name}, ${it.mode.physicalWidth}x${it.mode.physicalHeight}\n")
            }
            error?.let { append("\n$it\n") }
        }
    }

    private fun count(name: String) {
        Shared.guideButtons++
        Shared.lastButton = "$name, went to the guide"
        Shared.changed()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (Shared.isControllerPress(event)) count(Shared.name(event))
        return super.dispatchKeyEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        val pushed = Shared.isStickPush(event)
        if (pushed && !stickHeld) count("STICK OR D-PAD")
        stickHeld = pushed
        return super.dispatchGenericMotionEvent(event)
    }
}
