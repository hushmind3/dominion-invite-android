package kr.dominionai.invite

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val BASE = "https://dominionai.kr"
private const val SITE_KEY = "0x4AAAAAAHF9BTgIkgeYP9yI"

data class ServiceInfo(val name: String, val ko: String, val active: Int, val status: String)
data class InviteItem(
    val id: String, val service: String, val code: String, val benefit: String,
    val nick: String, val remaining: Int, val uses: Int, val reports: Int, val ts: String
)
data class InvitePage(val total: Int, val grandTotal: Int, val items: List<InviteItem>)
data class CreateResult(val item: InviteItem, val delTok: String, val editToken: String)

class MemoryCookieJar : CookieJar {
    private val store = mutableMapOf<String, List<Cookie>>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { store[url.host] = cookies }
    override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host] ?: emptyList()
}

class ApiClient {
    private val client = OkHttpClient.Builder()
        .cookieJar(MemoryCookieJar())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()
    private val ua = "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun get(path: String): String {
        val req = Request.Builder().url(BASE + path)
            .header("User-Agent", ua).header("Accept", "application/json").get().build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw RuntimeException("HTTP ${r.code}")
            return r.body?.string() ?: ""
        }
    }

    private fun postJson(path: String, json: JSONObject, extraHeaders: Map<String, String> = emptyMap()): String {
        val b = Request.Builder().url(BASE + path)
            .header("User-Agent", ua).header("Accept", "application/json")
            .header("Origin", BASE).header("Referer", "$BASE/")
            .header("Sec-Fetch-Site", "same-origin")
            .post(json.toString().toRequestBody(jsonType))
        for ((k, v) in extraHeaders) b.header(k, v)
        client.newCall(b.build()).execute().use { r ->
            val text = r.body?.string() ?: ""
            if (!r.isSuccessful) {
                val err = try { JSONObject(text).optString("error") } catch (_: Exception) { "" }
                throw RuntimeException(if (err.isNotBlank()) err else "HTTP ${r.code}")
            }
            return text
        }
    }

    fun fetchServices(): List<ServiceInfo> {
        val root = JSONObject(get("/data/services.json"))
        val arr = root.optJSONArray("services") ?: return emptyList()
        val out = ArrayList<ServiceInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(ServiceInfo(o.optString("n"), o.optString("ko"), o.optInt("active_codes"), o.optString("status")))
        }
        return out
    }

    fun fetchInvites(service: String?, limit: Int = 5): InvitePage {
        val q = StringBuilder("/api/invites?limit=$limit&offset=0")
        if (!service.isNullOrBlank()) q.append("&service=").append(URLEncoder.encode(service, "UTF-8"))
        val root = JSONObject(get(q.toString()))
        val arr = root.optJSONArray("items")
        val out = ArrayList<InviteItem>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parseItem(o))
        }
        return InvitePage(root.optInt("total"), root.optInt("grandTotal"), out)
    }

    private fun parseItem(o: JSONObject) = InviteItem(
        id = o.optString("id"), service = o.optString("s"), code = o.optString("c"),
        benefit = o.optString("b"), nick = o.optString("n"), remaining = o.optInt("r"),
        uses = o.optInt("u"), reports = o.optInt("g"), ts = o.optString("t")
    )

    fun verifyBrowser(token: String): Boolean {
        val text = postJson("/api/verify-browser", JSONObject().put("token", token))
        return try { JSONObject(text).optBoolean("ok") } catch (_: Exception) { false }
    }

    fun createInvite(
        service: String, code: String, remaining: Int, benefit: String, nick: String,
        delPw: String, turnstileToken: String
    ): CreateResult {
        val body = JSONObject()
            .put("service", service).put("code", code).put("remaining", remaining)
            .put("turnstileToken", turnstileToken)
        if (benefit.isNotBlank()) body.put("benefit", benefit)
        if (nick.isNotBlank()) body.put("nick", nick)
        if (delPw.isNotBlank()) body.put("delPw", delPw)
        val root = JSONObject(postJson("/api/invites", body))
        val item = root.optJSONObject("item")?.let { parseItem(it) }
            ?: throw RuntimeException("empty response")
        return CreateResult(item, root.optString("delTok"), root.optString("editToken"))
    }

    fun deleteInvite(code: String, password: String, service: String) {
        val body = JSONObject().put("code", code).put("password", password)
        if (service.isNotBlank()) body.put("service", service)
        postJson("/api/invites/delete", body)
    }

    fun copyTrack(service: String) {
        try {
            postJson("/api/copy-track", JSONObject().put("service", service))
        } catch (_: Exception) {}
    }
}

private val DominionColors = darkColorScheme(
    primary = Color(0xFF60A5FA), onPrimary = Color(0xFF0B1220),
    background = Color(0xFF0B1220), onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF111827), onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF1F2937), onSurfaceVariant = Color(0xFFCBD5E1)
)

class TokenProvider {
    private val queue = ArrayDeque<String>()
    private var waiter: CompletableDeferred<String>? = null
    var reset: (() -> Unit)? = null
    fun onToken(t: String) {
        if (t.isBlank()) return
        val w: CompletableDeferred<String>?
        synchronized(this) {
            w = waiter
            if (w != null) waiter = null else queue.addLast(t)
        }
        w?.complete(t)
    }
    suspend fun take(): String {
        val ready = synchronized(this) { if (queue.isNotEmpty()) queue.removeFirst() else null }
        if (ready != null) { reset?.invoke(); return ready }
        val d = CompletableDeferred<String>()
        synchronized(this) { waiter = d }
        val tok = withTimeout(20000) { d.await() }
        reset?.invoke()
        return tok
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = DominionColors) { DominionApp() } }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun TurnstileBox(provider: TokenProvider) {
    AndroidView(
        modifier = Modifier.size(1.dp),
        factory = { ctx ->
            val handler = Handler(Looper.getMainLooper())
            val web = WebView(ctx)
            web.settings.javaScriptEnabled = true
            web.settings.domStorageEnabled = true
            web.webViewClient = WebViewClient()
            web.addJavascriptInterface(object {
                @JavascriptInterface fun onToken(t: String) { provider.onToken(t) }
                @JavascriptInterface fun onError(e: String) {}
            }, "DominionTS")
            provider.reset = { handler.post { web.evaluateJavascript("window.__resetTs&&window.__resetTs()", null) } }
            val html = """
                <!doctype html><html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"></head>
                <body><div id="ts"></div>
                <script>
                var wid=null;
                function init(){
                  try{
                    wid=turnstile.render('#ts',{sitekey:'$SITE_KEY',action:'verify',appearance:'interaction-only',
                      callback:function(t){DominionTS.onToken(t);},
                      'error-callback':function(c){DominionTS.onError(String(c));},
                      'expired-callback':function(){}});
                  }catch(e){}
                }
                window.__resetTs=function(){try{if(wid!==null)turnstile.reset(wid);}catch(e){}};
                </script>
                <script src="https://challenges.cloudflare.com/turnstile/v0/api.js?render=explicit&onload=init" async defer></script>
                </body></html>
            """.trimIndent()
            web.loadDataWithBaseURL(BASE, html, "text/html", "utf-8", null)
            web
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DominionApp() {
    val api = remember { ApiClient() }
    val tokens = remember { TokenProvider() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var services by remember { mutableStateOf<List<ServiceInfo>>(emptyList()) }
    var items by remember { mutableStateOf<List<InviteItem>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var grandTotal by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copiedId by remember { mutableStateOf("") }
    var verified by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showRegister by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    fun load(svc: String) {
        scope.launch {
            loading = true; error = null
            val r = withContext(Dispatchers.IO) { runCatching { api.fetchInvites(svc.ifBlank { null }) } }
            r.onSuccess { items = it.items; grandTotal = it.grandTotal }
                .onFailure { error = it.message ?: "network error" }
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        val r = withContext(Dispatchers.IO) { runCatching { api.fetchServices() } }
        r.onSuccess { services = it }
        load("")
        try {
            val tok = tokens.take()
            val ok = withContext(Dispatchers.IO) { runCatching { api.verifyBrowser(tok) }.getOrDefault(false) }
            if (ok) { verified = true; load(selected) }
        } catch (_: Exception) {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DOMINION", fontWeight = FontWeight.Bold) },
                actions = {
                    TextButton(onClick = { showAbout = true }) { Text("About") }
                    IconButton(onClick = { load(selected) }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        bottomBar = {
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(onClick = { showRegister = true }, modifier = Modifier.weight(1f)) { Text("Register") }
                OutlinedButton(onClick = { showDelete = true }, modifier = Modifier.weight(1f)) { Text("Delete") }
            }
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            TurnstileBox(tokens)
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item { FilterChip(selected = selected.isBlank(), onClick = { selected = ""; load("") }, label = { Text("All") }) }
                items(services.filter { it.active > 0 || it.status == "active" }) { s ->
                    FilterChip(
                        selected = selected == s.name,
                        onClick = { selected = s.name; load(s.name) },
                        label = { Text(if (s.ko.isNotBlank()) s.ko else s.name) }
                    )
                }
            }
            Text(
                text = (if (selected.isBlank()) "Total $grandTotal · latest ${items.size}" else "$selected · ${items.size}") + (if (verified) " · verified" else ""),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            if (message.isNotBlank()) Text(message, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp))
            if (loading) Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
            error?.let { Text("Error: $it", color = Color(0xFFFCA5A5), modifier = Modifier.padding(16.dp)) }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items) { item ->
                    InviteCard(item, copiedId == item.id) {
                        clipboard.setText(AnnotatedString(item.code))
                        copiedId = item.id
                        scope.launch { withContext(Dispatchers.IO) { api.copyTrack(item.service) } }
                    }
                }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }

    if (showRegister) {
        RegisterDialog(
            services = services, defaultService = selected,
            onDismiss = { showRegister = false },
            onSubmit = { svc, code, remaining, benefit, nick, pw, done ->
                scope.launch {
                    message = "Submitting..."
                    try {
                        val tok = tokens.take()
                        val res = withContext(Dispatchers.IO) { api.createInvite(svc, code, remaining, benefit, nick, pw, tok) }
                        message = "Registered: ${res.item.service} ${res.item.code}"
                        showRegister = false
                        load(selected)
                    } catch (e: Exception) {
                        message = "Register failed: ${e.message}"
                    }
                    done()
                }
            }
        )
    }
    if (showDelete) {
        DeleteDialog(
            defaultService = selected,
            onDismiss = { showDelete = false },
            onSubmit = { code, pw, done ->
                scope.launch {
                    message = "Deleting..."
                    try {
                        withContext(Dispatchers.IO) { api.deleteInvite(code, pw, selected) }
                        message = "Deleted"
                        showDelete = false
                        load(selected)
                    } catch (e: Exception) {
                        message = "Delete failed: ${e.message}"
                    }
                    done()
                }
            }
        )
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("DOMINION Invite") },
            text = {
                Column {
                    Text("Global personal AI assistant invite code portal.")
                    Spacer(Modifier.height(8.dp))
                    Text("No ads, no analytics, no login. Invite codes are user-submitted public data. Verification uses Cloudflare Turnstile.")
                    Spacer(Modifier.height(8.dp))
                    Text("Privacy policy: $BASE/privacy")
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$BASE/privacy"))) } catch (_: Exception) {}
                    }) { Text("Privacy") }
                    TextButton(onClick = { showAbout = false }) { Text("Close") }
                }
            }
        )
    }
}

@Composable
private fun RegisterDialog(
    services: List<ServiceInfo>, defaultService: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, Int, String, String, String, () -> Unit) -> Unit
) {
    var service by remember { mutableStateOf(defaultService) }
    var code by remember { mutableStateOf("") }
    var remaining by remember { mutableStateOf("1") }
    var benefit by remember { mutableStateOf("") }
    var nick by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Register invite") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = service, onValueChange = { service = it }, label = { Text("Service (e.g. Pickle)") }, singleLine = true)
                if (services.isNotEmpty()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(services.take(12)) { s ->
                            FilterChip(selected = service == s.name, onClick = { service = s.name }, label = { Text(s.name) })
                        }
                    }
                }
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Invite code or URL") }, singleLine = true)
                OutlinedTextField(value = remaining, onValueChange = { remaining = it.filter(Char::isDigit) }, label = { Text("Remaining uses") }, singleLine = true)
                OutlinedTextField(value = benefit, onValueChange = { benefit = it }, label = { Text("Benefit (optional)") }, singleLine = true)
                OutlinedTextField(value = nick, onValueChange = { nick = it }, label = { Text("Nickname (optional)") }, singleLine = true)
                OutlinedTextField(value = pw, onValueChange = { pw = it }, label = { Text("Delete password (4+ chars, optional)") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(enabled = !busy && service.isNotBlank() && code.isNotBlank(), onClick = {
                busy = true
                onSubmit(service.trim(), code.trim(), remaining.toIntOrNull() ?: 1, benefit.trim(), nick.trim(), pw.trim()) { busy = false }
            }) { Text(if (busy) "Wait..." else "Submit") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun DeleteDialog(
    defaultService: String,
    onDismiss: () -> Unit,
    onSubmit: (String, String, () -> Unit) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Delete invite") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (defaultService.isBlank()) "Enter the invite code or URL and its delete password." else "Service: $defaultService — enter code and delete password.")
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("Invite code or URL") }, singleLine = true)
                OutlinedTextField(value = pw, onValueChange = { pw = it }, label = { Text("Delete password") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(enabled = !busy && code.isNotBlank() && pw.isNotBlank(), onClick = {
                busy = true
                onSubmit(code.trim(), pw.trim()) { busy = false }
            }) { Text(if (busy) "Wait..." else "Delete") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun InviteCard(it: InviteItem, copied: Boolean, onCopy: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(it.service, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
                Text("left ${it.remaining} · used ${it.uses}", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(8.dp))
            SelectionContainer {
                Text(
                    it.code, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (it.benefit.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(it.benefit, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Button(onClick = onCopy) { Text(if (copied) "Copied" else "Copy") }
            }
        }
    }
}
