package app.duxludi

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import org.json.JSONObject
import java.util.Locale

/** The app's own language. English is in the code, and assets/languages holds the others with the English as the key. */
object Lang {
    val ALL = listOf("en", "de", "es", "fr", "it", "pl", "pt", "tr")

    private var words by mutableStateOf(emptyMap<String, String>())
    var locale: Locale = Locale.getDefault()
        private set

    /** Uses [chosen], or the device's language if that is null. Falls back to English. */
    fun use(c: Context, chosen: String?) {
        val device = c.resources.configuration.locales[0]
        val code = chosen ?: device.language
        locale = if (chosen == null || chosen == device.language) device else Locale.forLanguageTag(chosen)
        words = if (code == "en" || code !in ALL) emptyMap() else read(c.assets.open("languages/$code.json").bufferedReader().use { it.readText() })
    }

    fun read(json: String): Map<String, String> = JSONObject(json).let { o -> o.keys().asSequence().associateWith { o.getString(it) } }

    fun find(english: String) = words[english] ?: english

    /** Puts [values] in the places marked {0}, {1} and so on. A value that holds such a mark itself is left alone. */
    fun fill(text: String, values: Array<out Any?>) = PLACE.replace(text) { m -> values.getOrNull(m.groupValues[1].toInt())?.toString() ?: m.value }

    /** What a language is called, in the app's language. */
    fun nameOf(code: String): String = Locale.forLanguageTag(code).getDisplayLanguage(locale)

    private val PLACE = Regex("""\{(\d)\}""")
}

/** [english] in the app's language. */
fun tr(english: String, vararg values: Any?): String = Lang.find(english).let { if (values.isEmpty()) it else Lang.fill(it, values) }

@Composable
fun LanguageRow() {
    val context = LocalContext.current
    val s = Library.settings
    var choosing by remember { mutableStateOf(false) }
    fun own(code: String) = Locale.forLanguageTag(code).let { it.getDisplayLanguage(it) }.replaceFirstChar { it.uppercase() }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(tr("Language of the app"), Modifier.weight(1f))
        TextButton({ choosing = true }) { Text(s.language?.let(::own) ?: tr("Same as this device")) }
    }
    if (choosing) AlertDialog(
        { choosing = false }, modifier = Modifier.dialogEdge(), title = { Text(tr("Language of the app")) },
        text = {
            LazyColumn {
                items(listOf(null) + Lang.ALL) { code ->
                    Text(code?.let(::own) ?: tr("Same as this device"), Modifier.fillMaxWidth().clickable {
                        choosing = false
                        Library.update(s.copy(language = code))
                        Lang.use(context, code)
                    }.padding(vertical = 14.dp))
                }
            }
        },
        confirmButton = { TextButton({ choosing = false }) { Text(tr("Cancel")) } },
    )
}
