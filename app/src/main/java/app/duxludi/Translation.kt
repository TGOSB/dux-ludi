package app.duxludi

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.MlKit
import com.google.mlkit.common.MlKitException
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Translates one guide on the device. Languages are downloaded once, and then it works offline. */
class Interpreter(val from: String, val to: String) {
    private val translator = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(from).setTargetLanguage(to).build())
    private val done = HashMap<String, String>()

    fun known(text: String) = done[text]

    suspend fun prepare() { translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await() }

    suspend fun translate(text: String): String = done[text] ?: try {
        translator.translate(text).await().also { done[text] = it }
    } catch (e: MlKitException) {
        text // One odd line shouldn't blank out the page.
    }

    fun close() = translator.close()

    companion object {
        private var started = false

        fun start(c: Context) {
            if (!started) MlKit.initialize(c.applicationContext)
            started = true
        }

        /** Codes and names of every language, in order of name. */
        val languages: List<Pair<String, String>> by lazy {
            TranslateLanguage.getAllLanguages().map { it to Locale.forLanguageTag(it).displayLanguage }.sortedBy { it.second }
        }

        /** The device's language if it can be translated to, and English if not. */
        fun home() = TranslateLanguage.fromLanguageTag(Locale.getDefault().language) ?: TranslateLanguage.ENGLISH

        /** The language [sample] is written in, or null if unclear. */
        suspend fun identify(sample: String): String? {
            val client = LanguageIdentification.getClient()
            return try { TranslateLanguage.fromLanguageTag(client.identifyLanguage(sample.take(4000)).await()) } finally { client.close() }
        }
    }
}

private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
}

/** Sets up the translation the guide asks for. Null while it is off or getting ready; [ReaderState.notice] says which. */
@Composable
fun rememberInterpreter(guide: Guide, state: ReaderState, sample: String?): Interpreter? {
    val context = LocalContext.current
    var ready by remember(guide.id) { mutableStateOf<Interpreter?>(null) }
    LaunchedEffect(guide.id, guide.translateTo, sample != null) {
        val to = guide.translateTo
        ready = null
        state.notice = null
        if (to == null || sample == null) return@LaunchedEffect
        var made: Interpreter? = null
        try {
            state.notice = "Getting ready to translate…"
            Interpreter.start(context)
            val from = Interpreter.identify(sample)
            if (from == null || from == to) {
                val why = if (from == null) "The guide's language wasn't recognized" else "This guide is already in ${Locale.forLanguageTag(to).displayLanguage}"
                Toast.makeText(context, why, Toast.LENGTH_LONG).show()
                state.notice = null
                Library.guide(guide.id)?.let { Library.update(it.copy(translateTo = null)) }
                return@LaunchedEffect
            }
            made = Interpreter(from, to)
            state.notice = "Downloading ${Locale.forLanguageTag(from).displayLanguage} and ${Locale.forLanguageTag(to).displayLanguage}, once…"
            made.prepare()
            state.notice = null
            ready = made
            kotlinx.coroutines.awaitCancellation()
        } catch (e: MlKitException) {
            state.notice = "The languages could not be downloaded. Check the connection and turn translation on again."
        } finally {
            ready = null
            made?.close()
        }
    }
    return ready
}

/** [text] in the wanted language. Shows the original until that is ready. */
@Composable
fun translated(text: String, interpreter: Interpreter?): String {
    if (interpreter == null) return text
    val shown by produceState(interpreter.known(text) ?: text, text, interpreter) { value = interpreter.translate(text) }
    return shown
}
