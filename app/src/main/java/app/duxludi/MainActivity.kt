package app.duxludi

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.SystemBarStyle
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.IntentCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Place {
    data object Home : Place
    data object Preferences : Place
    data class OfGame(val id: String) : Place
    data class Tasks(val gameId: String) : Place
    data class Achievements(val gameId: String) : Place
    data class Manuals(val gameId: String) : Place
    data object AnswerSetup : Place
    data class Web(val gameId: String) : Place
    data class Reading(val guideId: String) : Place
}

class MainActivity : ComponentActivity() {
    val places = mutableStateListOf<Place>(Place.Home)

    /** Files sent from another app, waiting for the person to pick a game. */
    var incoming by mutableStateOf<List<Uri>>(emptyList())

    /** The reader on screen, if any. Controller buttons go to it. */
    var reader: ReaderState? = null

    /** True while the person types, because a window that refuses focus cannot show a keyboard. */
    var typing by mutableStateOf(false)

    /** The game being played on the other screen, as far as anyone can tell. */
    var playing by mutableStateOf<Playing?>(null)
        private set
    private var followed: String? = null
    private var openedByItself: Place? = null

    /** Opens the guide last read for [game], or its page if there is none. */
    fun openGame(game: Game) {
        val guide = Library.guidesOf(game.id).firstOrNull { it.opened > 0 } ?: Library.guidesOf(game.id).singleOrNull()
        if (guide != null) goToGuide(guide.id) else go(Place.OfGame(game.id))
    }

    private suspend fun watch() {
        while (true) {
            val found = withContext(Dispatchers.IO) { Watcher.look(this@MainActivity, Library.settings) }
            playing = found
            val title = found?.title
            // Once per game, and only from the library or a page this opened, so it never pulls anyone out of a guide they chose.
            val free = places.last() == Place.Home || places.last() == openedByItself
            if (title != null && title != followed && free && Library.settings.follow && incoming.isEmpty()) {
                followed = title
                Detect.match(title, Library.games)?.let {
                    openGame(it)
                    openedByItself = places.last()
                }
            }
            delay(4000)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        Library.load(this)
        if (state == null && movedToSmallScreen()) return
        if (state == null) startAt(intent) else state.getString(Screens.GUIDE)?.let { goToGuide(it) }

        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { watch() } }
        setContent {
            val look = Look.of(Library.settings.theme)
            LaunchedEffect(look) {
                val bars = if (look.dark) SystemBarStyle.dark(0) else SystemBarStyle.light(0, 0)
                enableEdgeToEdge(bars, bars)
            }
            val place = places.last()
            // The achievement list only needs taps, so it can leave the controller with the game too.
            val reading = place is Place.Reading || place is Place.Achievements && Library.game(place.gameId)?.retroId != null && Retro.connected(this)
            LaunchedEffect(reading, typing, Library.settings.handsOff) {
                val handsOff = reading && !typing && Library.settings.handsOff && Screens.other(this@MainActivity) != null
                setFlag(FLAG_NOT_FOCUSABLE, handsOff)
                if (typing) takeController()
            }
            LaunchedEffect(reading, Library.settings.keepScreenOn) {
                setFlag(FLAG_KEEP_SCREEN_ON, reading && Library.settings.keepScreenOn)
            }
            DuxTheme(look) {
                Surface(Modifier.fillMaxSize(), color = look.bg, contentColor = look.ink) {
                  Box(Modifier.safeDrawingPadding()) {
                    BackHandler(places.size > 1) { back() }
                    when (place) {
                        Place.Home -> HomeScreen(this@MainActivity)
                        Place.Preferences -> PreferencesScreen(this@MainActivity)
                        is Place.OfGame -> GameScreen(this@MainActivity, place.id)
                        is Place.Tasks -> ChecklistScreen(this@MainActivity, place.gameId)
                        is Place.Achievements -> AchievementsScreen(this@MainActivity, place.gameId)
                        is Place.Manuals -> ManualScreen(this@MainActivity, place.gameId)
                        Place.AnswerSetup -> AnswerSetupScreen(this@MainActivity)
                        is Place.Web -> WebScreen(this@MainActivity, place.gameId)
                        is Place.Reading -> ReaderScreen(this@MainActivity, place.guideId)
                    }
                    if (incoming.isNotEmpty()) ChooseGame(this@MainActivity)
                  }
                }
            }
        }
    }

    /** Keys go to the screen used last. A tap on a hands-off window doesn't count, so ask for them before typing. */
    private fun takeController() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
    }

    private fun setFlag(flag: Int, on: Boolean) = if (on) window.addFlags(flag) else window.clearFlags(flag)

    /** On a two-screen handheld the launcher usually opens apps on the main screen, where the game goes. */
    private fun movedToSmallScreen(): Boolean {
        if (intent.action != Intent.ACTION_MAIN || intent.hasExtra(Screens.PLACED) || !Library.settings.smallScreenFirst) return false
        val target = Screens.smallest(this) ?: return false
        if (target == Screens.current(this) || !Screens.open(this, target)) return false
        finishAndRemoveTask()
        return true
    }

    private fun startAt(intent: Intent) {
        intent.getStringExtra(Screens.GUIDE)?.let { goToGuide(it) } ?: intent.getStringExtra(Screens.GAME)?.let { go(Place.OfGame(it)) }
        incoming = when (intent.action) {
            Intent.ACTION_VIEW -> listOfNotNull(intent.data)
            Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java))
            else -> emptyList()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        startAt(intent)
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        (places.last() as? Place.Reading)?.let { out.putString(Screens.GUIDE, it.guideId) }
    }

    override fun onStop() {
        super.onStop()
        Library.flush()
    }

    fun go(place: Place) { if (places.last() != place) places += place }

    fun back() { if (places.size > 1) places.removeAt(places.lastIndex) }

    fun goToGuide(id: String) {
        val guide = Library.guide(id) ?: return
        places.clear()
        places += listOf(Place.Home, Place.OfGame(guide.gameId), Place.Reading(id))
    }

    /** Moves this window, with whatever it is showing, to the other screen. */
    fun swapScreens() {
        val target = Screens.other(this) ?: return say("There is only one screen")
        val place = places.last()
        val moved = Screens.open(
            this, target, (place as? Place.Reading)?.guideId,
            (place as? Place.OfGame)?.id ?: (place as? Place.Tasks)?.gameId ?: (place as? Place.Web)?.gameId ?: (place as? Place.Achievements)?.gameId ?: (place as? Place.Manuals)?.gameId,
        )
        if (moved) finishAndRemoveTask() else say("This device won't open the app on the other screen")
    }

    fun openOnOtherScreen(guideId: String) {
        val target = Screens.other(this) ?: return say("There is only one screen")
        if (!Screens.open(this, target, guideId)) say("This device won't open the app on the other screen")
    }

    fun say(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val r = reader
        if (r != null && !typing && places.last() is Place.Reading) {
            val command: (() -> Unit)? = when (event.keyCode) {
                KeyEvent.KEYCODE_BUTTON_R1, KeyEvent.KEYCODE_PAGE_DOWN, KeyEvent.KEYCODE_SPACE -> ({ r.page(1) })
                KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_PAGE_UP -> ({ r.page(-1) })
                KeyEvent.KEYCODE_BUTTON_R2 -> ({ r.section(1) })
                KeyEvent.KEYCODE_BUTTON_L2 -> ({ r.section(-1) })
                KeyEvent.KEYCODE_DPAD_DOWN -> if (r.panelOpen) null else ({ r.step(1) })
                KeyEvent.KEYCODE_DPAD_UP -> if (r.panelOpen) null else ({ r.step(-1) })
                KeyEvent.KEYCODE_BUTTON_X -> ({ r.toggleContents() })
                else -> null
            }
            if (command != null) {
                if (event.action == KeyEvent.ACTION_DOWN) command()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }
}
