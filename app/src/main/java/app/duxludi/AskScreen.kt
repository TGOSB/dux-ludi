package app.duxludi

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Asks about the open guide. The question and answer stay in [state] while the guide is open. */
@Composable
fun AskPanel(state: ReaderState, guide: Guide, app: MainActivity) {
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    if (!Ask.ready(app)) return Column(Modifier.padding(16.dp, 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(tr("Ask a question and get a short answer from this guide. It needs an AI service: Claude or Gemini with your own key, or a free model on your own computer."), color = quiet)
        Button({ app.go(Place.AnswerSetup) }) { Text(tr("Set up")) }
    }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    DisposableEffect(Unit) { onDispose { app.typing = false } }
    LaunchedEffect(Unit) {
        if (state.answer == null) {
            app.typing = true
            delay(250) // The window has to get focus before the keyboard can open.
            focus.requestFocus()
        }
    }
    fun ask() {
        val question = state.question.trim()
        if (question.isEmpty() || state.asking) return
        focusManager.clearFocus()
        app.typing = false
        state.asking = true
        state.answer = null
        state.askProblem = null
        state.launch {
            try {
                state.askProblem = tryOnline {
                    val passages = state.passages()
                    val game = Library.game(guide.gameId)?.name.orEmpty()
                    state.answer = withContext(Dispatchers.IO) { Ask.answer(app, game, question, passages, state.position) }
                }
            } finally {
                state.asking = false
            }
        }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp, 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                state.question, { state.question = it }, Modifier.weight(1f).focusRequester(focus).onFocusChanged { if (it.isFocused) app.typing = true },
                placeholder = { Text(tr("Ask about this guide")) }, singleLine = true,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Send), keyboardActions = KeyboardActions(onSend = { ask() }),
            )
            Button({ ask() }, enabled = !state.asking && state.question.isNotBlank()) { Text(tr("Ask")) }
        }
        if (state.asking) Text(tr("Reading the guide…"), color = quiet)
        state.askProblem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        state.answer?.let { answer ->
            Text(answer.text.replace(Regex("""\s*\[\d{1,3}(?:\s*,\s*\d{1,3})*]"""), ""), fontSize = 16.sp, lineHeight = 23.sp)
            if (answer.sources.isNotEmpty()) Text(tr("From the guide"), Modifier.padding(top = 4.dp), color = quiet, fontSize = 13.sp)
            answer.sources.forEach { s ->
                TextButton({ state.jump(s.position); state.panel = ReaderState.Panel.None }) { Text(s.title, maxLines = 1) }
            }
            if (answer.links.isNotEmpty()) Text(tr("From the web"), Modifier.padding(top = 4.dp), color = quiet, fontSize = 13.sp)
            answer.links.forEach { l -> TextButton({ app.browse(l.address) }) { Text(l.title, maxLines = 1) } }
        }
    }
}

@Composable
fun AnswerSetupScreen(app: MainActivity) {
    fun saved(key: String) = Accounts.get(app, key)
    val providers = listOf("claude", "gemini", "other")
    var provider by remember { mutableStateOf(saved(Ask.PROVIDER).ifEmpty { "claude" }) }
    var key by remember { mutableStateOf(saved(Ask.CLAUDE_KEY)) }
    var model by remember { mutableStateOf(saved(Ask.CLAUDE_MODEL).ifEmpty { Ask.CLAUDE_MODELS.keys.first() }) }
    var web by remember { mutableStateOf(saved(Ask.CLAUDE_WEB) == "yes") }
    var geminiKey by remember { mutableStateOf(saved(Ask.GEMINI_KEY)) }
    var geminiModel by remember { mutableStateOf(saved(Ask.GEMINI_MODEL).ifEmpty { Ask.GEMINI_MODELS.keys.first() }) }
    var address by remember { mutableStateOf(saved(Ask.OTHER_ADDRESS)) }
    var otherKey by remember { mutableStateOf(saved(Ask.OTHER_KEY)) }
    var otherModel by remember { mutableStateOf(saved(Ask.OTHER_MODEL)) }
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant

    fun save() = scope.launch {
        busy = true
        problem = tryOnline {
            withContext(Dispatchers.IO) {
                val hello = "Reply with the word ready."
                when (provider) {
                    "claude" -> Ask.claude(key.trim(), model, hello, hello)
                    "gemini" -> Ask.gemini(geminiKey.trim(), geminiModel, hello, hello)
                    else -> Ask.other(address, otherKey.trim(), otherModel.trim(), hello, hello)
                }
            }
        }
        busy = false
        if (problem == null) {
            when (provider) {
                "claude" -> Accounts.set(app, Ask.CLAUDE_KEY to key, Ask.CLAUDE_MODEL to model, Ask.CLAUDE_WEB to if (web) "yes" else "")
                "gemini" -> Accounts.set(app, Ask.GEMINI_KEY to geminiKey, Ask.GEMINI_MODEL to geminiModel)
                else -> Accounts.set(app, Ask.OTHER_ADDRESS to address, Ask.OTHER_KEY to otherKey, Ask.OTHER_MODEL to otherModel)
            }
            Accounts.set(app, Ask.PROVIDER to provider)
            app.say(tr("Answers are ready"))
            app.back()
        }
    }

    @Composable
    fun Secret(value: String, label: String, onChange: (String) -> Unit) = OutlinedTextField(
        value, onChange, Modifier.fillMaxWidth(), label = { Text(label) }, singleLine = true, visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
    )
    Column(Modifier.fillMaxSize()) {
        Header(tr("Answers from guides"), { app.back() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Choices(listOf("Claude", "Gemini", tr("My own server")), providers.indexOf(provider)) { provider = providers[it]; problem = null }
            if (provider == "claude") {
                Text(tr("Each question sends the closest parts of the guide, not all of it, and is billed to your Anthropic account. Opus costs a few cents a question, and Haiku far less."), color = quiet)
                Secret(key, tr("Anthropic API key")) { key = it }
                Choices(Ask.CLAUDE_MODELS.values.toList(), Ask.CLAUDE_MODELS.keys.indexOf(model)) { model = Ask.CLAUDE_MODELS.keys.elementAt(it) }
                Toggle(tr("Search the web too"), tr("If the guide doesn't have the answer, Claude can search the web, up to three times a question. Anthropic charges about 1 cent a search."), web) { web = it }
                TextButton({ app.browse("https://platform.claude.com/settings/keys") }) { Text(tr("Get a key")) }
            } else if (provider == "gemini") {
                Text(tr("Each question sends the closest parts of the guide, not all of it. Google offers a free tier, where it may use what you send to improve its products. In the EU, the UK and Switzerland, use a paid key."), color = quiet)
                Secret(geminiKey, tr("Gemini API key")) { geminiKey = it }
                Choices(Ask.GEMINI_MODELS.values.toList(), Ask.GEMINI_MODELS.keys.indexOf(geminiModel)) { geminiModel = Ask.GEMINI_MODELS.keys.elementAt(it) }
                TextButton({ app.browse("https://aistudio.google.com/apikey") }) { Text(tr("Get a key")) }
            } else {
                Text(tr("Works with Ollama, LM Studio and other servers with an OpenAI-style address. On your own computer it's free."), color = quiet)
                OutlinedTextField(
                    address, { address = it }, Modifier.fillMaxWidth(), label = { Text(tr("Address")) }, placeholder = { Text("my-computer:11434") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                )
                OutlinedTextField(otherModel, { otherModel = it }, Modifier.fillMaxWidth(), label = { Text(tr("Model name")) }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next))
                Secret(otherKey, tr("Key, if the server needs one")) { otherKey = it }
            }
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row {
                Button({ save() }, enabled = !busy && when (provider) { "claude" -> key.isNotBlank(); "gemini" -> geminiKey.isNotBlank(); else -> address.isNotBlank() && otherModel.isNotBlank() }) { Text(if (busy) tr("Checking…") else tr("Check and save")) }
                if (Ask.ready(app)) TextButton({
                    Accounts.set(app, Ask.PROVIDER to "", Ask.CLAUDE_KEY to "", Ask.GEMINI_KEY to "", Ask.OTHER_ADDRESS to "", Ask.OTHER_KEY to "")
                    app.back()
                }) { Text(tr("Turn off")) }
            }
        }
    }
}
