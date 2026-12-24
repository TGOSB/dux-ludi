package app.duxludi

import android.annotation.SuppressLint
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

object Monthly {
    val ADDRESS = "https://www.reddit.com/r/SBCGaming/search/?q=${Net.encode("title:\"game of the month\"")}&sort=new"

    /** Takes the game out of a post's title, such as "February 2025 Game of the Month: Metal Gear Solid (PS1) : r/SBCGaming". Empty if it isn't there. */
    fun game(title: String): String {
        val post = title.replace(Regex("""\s*[:|–-]\s*(r/SBCGaming|reddit).*$""", RegexOption.IGNORE_CASE), "")
        val rest = Regex("""game of the month\b[^:–-]*[:–-]\s*(.+)$""", RegexOption.IGNORE_CASE).find(post)?.groupValues?.get(1) ?: return ""
        return rest.replace(Regex("""\s*[(\[].*$"""), "").trim(' ', '"', '“', '”', '!')
    }
}

/** Shows the r/SBCGaming community's game of the month and adds it to the library. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun MonthlyScreen(app: MainActivity) {
    var title by remember { mutableStateOf("") }
    var naming by remember { mutableStateOf(false) }
    val web = remember {
        WebView(app).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.scheme != "https" && request.url.scheme != "http"
                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    app.say(tr("The web page stopped responding"))
                    app.back()
                    return true
                }
            }
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onReceivedTitle(view: WebView, text: String) { title = text }
            }
            loadUrl(Monthly.ADDRESS)
        }
    }
    DisposableEffect(Unit) { onDispose { web.destroy() } }
    BackHandler { if (web.canGoBack()) web.goBack() else app.back() }
    Column(Modifier.fillMaxSize()) {
        Header(tr("Game of the Month"), { app.back() })
        AndroidView({ web }, Modifier.weight(1f).fillMaxWidth())
        Row(Modifier.fillMaxWidth().raised().padding(12.dp, 2.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tr("Open this month's post, then add its game."), Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Button({ naming = true }) { Text(tr("Add game")) }
        }
    }
    if (naming) NameDialog(tr("Add a game"), tr("Game name"), Monthly.game(title), { naming = false }, action = tr("Add")) { name ->
        app.back()
        Library.games.firstOrNull { Detect.key(it.name) == Detect.key(name) }?.let { app.go(Place.OfGame(it.id)) } ?: app.startGame(name)
    }
}
