package app.duxludi

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ManualScreen(app: MainActivity, gameId: String) {
    val game = Library.game(gameId) ?: return
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var words by rememberSaveable { mutableStateOf(game.name) }
    var asked by rememberSaveable { mutableStateOf(game.name) }
    var hits by remember { mutableStateOf<List<ManualHit>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf<ManualHit?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var job by remember { mutableStateOf<Job?>(null) }
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    LaunchedEffect(asked) {
        hits = null
        problem = tryOnline { hits = withContext(Dispatchers.IO) { Manuals.search(asked) } }
    }
    fun save(hit: ManualHit) {
        if (saving != null) return
        saving = hit
        progress = 0f
        job = scope.launch {
            try {
                tryOnline {
                    val guide = withContext(Dispatchers.IO) { Manuals.download(hit, gameId) { ensureActive(); progress = it } }
                    Library.add(guide)
                    app.back()
                    app.goToGuide(guide.id)
                }?.let { app.say(it) }
            } finally {
                saving = null
            }
        }
    }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Find a manual"), { app.back() })
        OutlinedTextField(
            words, { words = it }, Modifier.fillMaxWidth().padding(16.dp, 0.dp), singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { focus.clearFocus(); asked = words.trim() }),
        )
        Text(tr("Scans shared at the Internet Archive"), Modifier.padding(16.dp, 6.dp), color = quiet, fontSize = 13.sp)
        saving?.let {
            Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr("Saving {0}", it.title), maxLines = 1)
                    LinearProgressIndicator({ progress.coerceIn(0f, 1f) }, Modifier.fillMaxWidth().padding(top = 6.dp), drawStopIndicator = {})
                }
                TextButton({ job?.cancel() }) { Text(tr("Cancel")) }
            }
        }
        val found = hits
        when {
            problem != null -> PanelNote(problem!!)
            found == null -> PanelNote(tr("Searching…"))
            found.isEmpty() -> PanelNote(tr("No manuals found. Try fewer words, or the name used in another country."))
            else -> LazyColumn {
                items(found, key = { it.id }) { hit ->
                    Column(Modifier.fillMaxWidth().clickable(enabled = saving == null) { save(hit) }.padding(16.dp, 10.dp)) {
                        Text(hit.title)
                        Text(tr("Up to {0} MB", (hit.bytes / 1_000_000).coerceAtLeast(1)), color = quiet, fontSize = 13.sp)
                    }
                }
            }
        }
    }
}
