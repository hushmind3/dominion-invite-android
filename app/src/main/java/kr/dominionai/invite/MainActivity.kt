package kr.dominionai.invite
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import java.util.Locale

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

    fun fetchLang(lang: String): Map<String, String> {
        val out = HashMap<String, String>()
        for (code in listOf(lang, "en", "ko")) {
            try {
                val o = JSONObject(get("/data/lang/$code.json"))
                val it = o.keys()
                while (it.hasNext()) { val k = it.next(); out.putIfAbsent(k, o.optString(k)) }
                if (out.isNotEmpty()) break
            } catch (_: Exception) {}
        }
        return out
    }

    fun useInvite(id: String) {
        postJson("/api/invites/use", JSONObject().put("id", id))
    }

    fun reportInvite(id: String) {
        postJson("/api/invites/report", JSONObject().put("id", id))
    }

    fun fetchRanking(): List<Pair<String, Int>> {
        val root = JSONObject(get("/api/service-ranking"))
        val arr = root.optJSONArray("items") ?: return emptyList()
        val out = ArrayList<Pair<String, Int>>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val today = o.optInt("todayCopies")
            val total = o.optInt("totalCopies")
            out.add(o.optString("service") to (if (today > 0) today else total))
        }
        return out.take(8)
    }

    fun fetchSummary(): Map<String, String> {
        val o = JSONObject(get("/api/ai-stats"))
        val m = HashMap<String, String>()
        for (k in listOf("total","todayAi","humanUvTotal","humanUvToday","pageViews","todayPv","scriptTotal","crawlerTotal","mcpTotal","blockedTotal","todayBlocked","engagedTotal","todayEngaged","pv7d","ai7d","pv30d","ai30d")) {
            m[k] = o.optString(k, "0")
        }
        return m
    }

    fun copyTrack(service: String) {
        try {
            postJson("/api/copy-track", JSONObject().put("service", service))
        } catch (_: Exception) {}
    }
}

private val Bg = Color(0xFF0A0B0E)
private val BgSoft = Color(0xFF0F1116)
private val Panel = Color(0xFF12151B)
private val Panel2 = Color(0xFF161A21)
private val Line = Color(0xFF232833)
private val LineSoft = Color(0xFF1A1E26)
private val Txt = Color(0xFFE8EAF0)
private val Muted = Color(0xFF9AA1AF)
private val Dim = Color(0xFF6F7684)
private val Accent = Color(0xFF7D8CFF)
private val AccentSoft = Color(0x1F7D8CFF)
private val BenefitColor = Color(0xFFB9C0CF)

private val DominionColors = darkColorScheme(
    primary = Accent, onPrimary = Color.Black,
    background = Bg, onBackground = Txt,
    surface = Panel, onSurface = Txt,
    surfaceVariant = Panel2, onSurfaceVariant = Muted,
    outline = Line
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
                <!doctype html><html><head><meta charset="utf-8"></head>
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme(colorScheme = DominionColors) { DominionApp() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DominionApp() {
    val api = remember { ApiClient() }
    val tokens = remember { TokenProvider() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val sysLang = remember { Locale.getDefault().language.lowercase() }
    var lang by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var services by remember { mutableStateOf<List<ServiceInfo>>(emptyList()) }
    var items by remember { mutableStateOf<List<InviteItem>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var grandTotal by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copiedId by remember { mutableStateOf("") }
    var verified by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var ranking by remember { mutableStateOf<List<Pair<String, Int>>>(emptyList()) }
    var summary by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var showAbout by remember { mutableStateOf(false) }
    var showDelete by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var regService by remember { mutableStateOf("") }
    var regCode by remember { mutableStateOf("") }
    var regRemaining by remember { mutableStateOf("") }
    var regPw by remember { mutableStateOf("") }
    var regBenefit by remember { mutableStateOf("") }
    var regNick by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    fun t(key: String, fallback: String): String = lang[key]?.takeIf { it.isNotBlank() } ?: fallback

    fun load(svc: String) {
        scope.launch {
            loading = true; error = null
            val r = withContext(Dispatchers.IO) { runCatching { api.fetchInvites(svc.ifBlank { null }, 5) } }
            r.onSuccess { items = it.items; grandTotal = it.grandTotal }
                .onFailure { error = it.message ?: "network error" }
            loading = false
        }
    }
    fun loadStats() {
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { api.fetchRanking() to api.fetchSummary() }
            }
            r.onSuccess { ranking = it.first; summary = it.second }
        }
    }

    LaunchedEffect(Unit) {
        scope.launch {
            val l = withContext(Dispatchers.IO) { runCatching { api.fetchLang(sysLang) }.getOrNull() }
            if (l != null) lang = l
            val sv = withContext(Dispatchers.IO) { runCatching { api.fetchServices() }.getOrNull() }
            if (!sv.isNullOrEmpty()) services = sv
        }
        load("")
        loadStats()
        try {
            val tok = tokens.take()
            val ok = withContext(Dispatchers.IO) { runCatching { api.verifyBrowser(tok) }.getOrDefault(false) }
            if (ok) { verified = true; load("") }
        } catch (_: Exception) {}
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DOMINION", fontWeight = FontWeight.ExtraBold, color = Color.White) },
                actions = {
                    TextButton(onClick = { showDelete = true }) { Text("삭제", color = Muted) }
                    TextButton(onClick = { showAbout = true }) { Text("About", color = Muted) }
                    IconButton(onClick = { load(selected); loadStats() }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = Muted) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Bg)
            )
        },
        containerColor = Bg
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            TurnstileBox(tokens)
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    Column(Modifier.padding(top = 6.dp, bottom = 2.dp)) {
                        Text(
                            t("hero.t", "전 세계 개인 AI 비서 초대코드 포털"),
                            color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(23f, androidx.compose.ui.unit.TextUnitType.Sp),
                            fontWeight = FontWeight.ExtraBold, lineHeight = androidx.compose.ui.unit.TextUnit(29f, androidx.compose.ui.unit.TextUnitType.Sp)
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(t("hero.s", "전 세계 모든 AI 서비스의 초대코드와 초대 링크를 올리고, 바로 복사해서 쓰세요."), color = Color(0xFF8F98B8), fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(19f, androidx.compose.ui.unit.TextUnitType.Sp))
                    }
                }
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, Line),
                        colors = CardDefaults.cardColors(containerColor = Panel)
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(t("reg.service", "서비스"), color = Muted, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold)
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(services.filter { it.active > 0 }.take(12)) { s ->
                                    FilterChip(
                                        selected = regService == s.name,
                                        onClick = { regService = s.name },
                                        label = { Text(if (s.ko.isNotBlank()) s.ko else s.name, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp)) }
                                    )
                                }
                            }
                            OutlinedTextField(
                                value = regService, onValueChange = { regService = it },
                                label = { Text(t("reg.code", "초대코드 또는 초대링크").let { "서비스" }) },
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = regCode, onValueChange = { regCode = it },
                                label = { Text(t("reg.code", "초대코드 또는 초대링크")) },
                                placeholder = { Text(t("reg.code.ph", "붙여넣기 · 예: AB12CD"), color = Dim) },
                                singleLine = true, modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = regRemaining, onValueChange = { regRemaining = it.filter(Char::isDigit) },
                                    label = { Text(t("reg.rem", "남은 횟수")) }, singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedTextField(
                                    value = regPw, onValueChange = { regPw = it },
                                    label = { Text(t("reg.del", "삭제 비밀번호")) },
                                    placeholder = { Text(t("reg.del.ph", "예: 4자 이상"), color = Dim) },
                                    singleLine = true, modifier = Modifier.weight(2f)
                                )
                            }
                            TextButton(onClick = { showAdvanced = !showAdvanced }, contentPadding = PaddingValues(0.dp)) {
                                Text(if (showAdvanced) "상세 입력 닫기" else "상세 입력", color = Muted, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp))
                            }
                            if (showAdvanced) {
                                OutlinedTextField(value = regBenefit, onValueChange = { regBenefit = it }, label = { Text(t("reg.benefit", "혜택 설명")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                OutlinedTextField(value = regNick, onValueChange = { regNick = it }, label = { Text(t("reg.nick", "닉네임")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            }
                            Button(
                                enabled = !submitting && regService.isNotBlank() && regCode.isNotBlank(),
                                onClick = {
                                    submitting = true; message = ""
                                    scope.launch {
                                        try {
                                            val tok = tokens.take()
                                            val res = withContext(Dispatchers.IO) {
                                                api.createInvite(regService.trim(), regCode.trim(), regRemaining.toIntOrNull() ?: 1, regBenefit.trim(), regNick.trim(), regPw.trim(), tok)
                                            }
                                            message = "등록 완료: ${res.item.service} ${res.item.code}"
                                            regCode = ""; regRemaining = ""; regPw = ""; regBenefit = ""; regNick = ""
                                            load(selected)
                                        } catch (e: Exception) {
                                            message = "등록 실패: ${e.message}"
                                        }
                                        submitting = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth().height(50.dp),
                                shape = RoundedCornerShape(10.dp),
                                colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                            ) { Text(t("reg.submit", "등록하기"), fontWeight = FontWeight.ExtraBold, fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp)) }
                            if (message.isNotBlank()) Text(message, color = Accent, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp))
                        }
                    }
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        item {
                            ServiceCard("전체", "", grandTotal, selected.isBlank()) { selected = ""; load("") }
                        }
                        items(services.filter { it.active > 0 || it.status == "active" }) { s ->
                            ServiceCard(if (s.ko.isNotBlank()) s.ko else s.name, s.name.take(1).uppercase(), s.active, selected == s.name) {
                                selected = s.name; load(s.name)
                            }
                        }
                    }
                }
                item {
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(t("aiv.codes", "등록된 초대코드"), color = Muted, fontSize = androidx.compose.ui.unit.TextUnit(13f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(if (selected.isBlank()) grandTotal.toString() else selected, color = Muted, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp))
                    }
                }
                if (loading) item { Row(Modifier.fillMaxWidth().padding(18.dp), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator(color = Accent) } }
                error?.let { msg -> item { Text("Error: $msg", color = Color(0xFFFCA5A5), modifier = Modifier.padding(8.dp)) } }
                items(items) { item ->
                    InviteCard(item, copiedId == item.id,
                        onCopy = {
                            clipboard.setText(AnnotatedString(item.code))
                            copiedId = item.id
                            scope.launch { withContext(Dispatchers.IO) { api.copyTrack(item.service) } }
                        },
                        onUse = { scope.launch { message = ""; try { withContext(Dispatchers.IO) { api.useInvite(item.id) }; load(selected) } catch (e: Exception) { message = "사용 처리 실패: ${e.message}" } } },
                        onReport = { scope.launch { message = ""; try { withContext(Dispatchers.IO) { api.reportInvite(item.id) }; load(selected) } catch (e: Exception) { message = "신고 실패: ${e.message}" } } }
                    )
                }
                item {
                    Column(Modifier.padding(top = 4.dp)) {
                        Text(t("list.note", "코드는 자동 삭제 없이 계속 보존 · 만료 신고된 코드는 검토 후 자동 정리 · 같은 코드는 5분 이후 재등록 가능(기존 건 삭제)"), color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(11.5f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp))
                        Spacer(Modifier.height(6.dp))
                        Text(t("foot.note", "등록된 코드는 누구나 볼 수 있습니다. 유효하지 않은 코드는 ‘사용함·만료 신고’로 내려갑니다."), color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(11.5f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(17f, androidx.compose.ui.unit.TextUnitType.Sp))
                    }
                }
                if (ranking.isNotEmpty()) item { RankingCard(ranking, t("rvp.t", "AI 비서 순위")) }
                if (summary.isNotEmpty()) item { SummaryCard(summary, t("aiv.sum", "방문 요약"), verified) }
            }
        }
    }

    if (showDelete) {
        DeleteDialog(defaultService = selected, onDismiss = { showDelete = false }, onSubmit = { code, pw, done ->
            scope.launch {
                message = "Deleting..."
                try {
                    withContext(Dispatchers.IO) { api.deleteInvite(code, pw, selected) }
                    message = "삭제 완료"; showDelete = false; load(selected)
                } catch (e: Exception) { message = "삭제 실패: ${e.message}" }
                done()
            }
        })
    }
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            containerColor = Panel,
            title = { Text("DOMINION Invite") },
            text = {
                Column {
                    Text("Global personal AI assistant invite code portal.", color = Txt)
                    Spacer(Modifier.height(8.dp))
                    Text("No ads, no analytics, no login. Verification uses Cloudflare Turnstile.", color = Muted)
                    Spacer(Modifier.height(8.dp))
                    Text("Privacy policy: $BASE/privacy", color = Muted)
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = { try { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("$BASE/privacy"))) } catch (_: Exception) {} }) { Text("Privacy", color = Accent) }
                    TextButton(onClick = { showAbout = false }) { Text("Close", color = Muted) }
                }
            }
        )
    }
}

@Composable
private fun ServiceCard(label: String, initial: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Card(
        modifier = Modifier.width(122.dp).height(116.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (selected) Accent else LineSoft),
        colors = CardDefaults.cardColors(containerColor = if (selected) Color(0xFF1A1F33) else Panel2),
        onClick = onClick
    ) {
        Column(Modifier.fillMaxSize().padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(if (initial.isBlank()) AccentSoft else Color(0xFF232A44)), contentAlignment = Alignment.Center) {
                Text(if (initial.isBlank()) "AI" else initial, color = Accent, fontWeight = FontWeight.ExtraBold, fontSize = androidx.compose.ui.unit.TextUnit(18f, androidx.compose.ui.unit.TextUnitType.Sp))
            }
            Spacer(Modifier.height(7.dp))
            Text(label, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(if (initial.isBlank()) "$count" else "$count codes", color = if (selected) Accent else Dim, fontSize = androidx.compose.ui.unit.TextUnit(10.5f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 1)
        }
    }
}

@Composable
private fun InviteCard(it: InviteItem, copied: Boolean, onCopy: () -> Unit, onUse: () -> Unit, onReport: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, Line),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 10.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(shape = RoundedCornerShape(999.dp), color = AccentSoft) {
                    Text(it.service, color = Color(0xFFCFD5FF), fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp), maxLines = 1)
                }
                Surface(shape = RoundedCornerShape(999.dp), border = BorderStroke(1.dp, Line), color = Color.Transparent) {
                    Text("잔여 ${it.remaining}", color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp), modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
                Spacer(Modifier.weight(1f))
                Text(it.ts.take(10), color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(12f, androidx.compose.ui.unit.TextUnitType.Sp))
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectionContainer(Modifier.weight(1f)) {
                    Text(
                        it.code, color = Color.White, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold,
                        fontSize = androidx.compose.ui.unit.TextUnit(if (it.code.startsWith("http")) 14f else 21f, androidx.compose.ui.unit.TextUnitType.Sp),
                        maxLines = 1, overflow = TextOverflow.Ellipsis, letterSpacing = if (it.code.startsWith("http")) androidx.compose.ui.unit.TextUnit(0f, androidx.compose.ui.unit.TextUnitType.Sp) else androidx.compose.ui.unit.TextUnit(1.2f, androidx.compose.ui.unit.TextUnitType.Sp)
                    )
                }
                Surface(
                    onClick = onCopy, shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, if (copied) Color(0x734BF08A) else Line),
                    color = if (copied) Color(0x1A3CC86E) else Panel2,
                    modifier = Modifier.height(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(horizontal = 14.dp)) {
                        Text(if (copied) "복사됨" else "복사", color = if (copied) Color(0xFF9EF0B4) else Muted, fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold)
                    }
                }
            }
            if (it.benefit.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(it.benefit, color = BenefitColor, fontSize = androidx.compose.ui.unit.TextUnit(14f, androidx.compose.ui.unit.TextUnitType.Sp), lineHeight = androidx.compose.ui.unit.TextUnit(22f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(it.nick.ifBlank { "Anonymous" }, color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                TextButton(onClick = onUse, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("사용함", color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold) }
                TextButton(onClick = onReport, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) { Text("만료 신고", color = Dim, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold) }
            }
        }
    }
}

@Composable
private fun RankingCard(rows: List<Pair<String, Int>>, title: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Line),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(vertical = 10.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = androidx.compose.ui.unit.TextUnit(14.5f, androidx.compose.ui.unit.TextUnitType.Sp), modifier = Modifier.padding(horizontal = 12.dp))
            Spacer(Modifier.height(8.dp))
            LazyRow(contentPadding = PaddingValues(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(rows.withIndex().toList()) { (idx, row) ->
                    Surface(shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, LineSoft), color = Panel2, modifier = Modifier.width(150.dp)) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("${idx + 1}", color = if (idx < 3) Color(0xFFFFCD6E) else Dim, fontWeight = FontWeight.Bold, modifier = Modifier.width(20.dp))
                            Text(row.first, color = Color.White, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text(row.second.toString(), color = Accent, fontSize = androidx.compose.ui.unit.TextUnit(11.5f, androidx.compose.ui.unit.TextUnitType.Sp), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryCard(s: Map<String, String>, title: String, verified: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Line),
        colors = CardDefaults.cardColors(containerColor = Panel)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = androidx.compose.ui.unit.TextUnit(15f, androidx.compose.ui.unit.TextUnitType.Sp))
            SummaryRow("총 AI 방문", "+${s["todayAi"] ?: "0"}", s["total"] ?: "–")
            SummaryRow("MCP", "+0", s["mcpTotal"] ?: "–")
            SummaryRow("스크립트", "+0", s["scriptTotal"] ?: "–")
            SummaryRow("크롤러", "+0", s["crawlerTotal"] ?: "–")
            SummaryRow("방어", "+${s["todayBlocked"] ?: "0"}", s["blockedTotal"] ?: "–")
            SummaryRow("UV (순방문)", "+${s["humanUvToday"] ?: "0"}", s["humanUvTotal"] ?: "–")
            SummaryRow("실제 활동", "+${s["todayEngaged"] ?: "0"}", s["engagedTotal"] ?: "–")
            SummaryRow("PV (페이지 조회)", "+${s["todayPv"] ?: "0"}", "${s["pageViews"] ?: "–"}${if (verified) " · verified" else ""}")
        }
    }
}

@Composable
private fun SummaryRow(label: String, grow: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Txt, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp), modifier = Modifier.weight(1f))
        Text(grow, color = Color(0xFF9EF0B4), fontSize = androidx.compose.ui.unit.TextUnit(11f, androidx.compose.ui.unit.TextUnitType.Sp), modifier = Modifier.padding(end = 8.dp))
        Text(value, color = Color.White, fontWeight = FontWeight.Bold, fontSize = androidx.compose.ui.unit.TextUnit(13.5f, androidx.compose.ui.unit.TextUnitType.Sp))
    }
}

@Composable
private fun DeleteDialog(defaultService: String, onDismiss: () -> Unit, onSubmit: (String, String, () -> Unit) -> Unit) {
    var code by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = Panel,
        title = { Text("초대코드 삭제") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (defaultService.isBlank()) "코드 또는 초대 링크와 삭제 비밀번호를 입력하세요." else "서비스: $defaultService — 코드와 삭제 비밀번호를 입력하세요.", color = Muted, fontSize = androidx.compose.ui.unit.TextUnit(12.5f, androidx.compose.ui.unit.TextUnitType.Sp))
                OutlinedTextField(value = code, onValueChange = { code = it }, label = { Text("초대코드 또는 초대링크") }, singleLine = true)
                OutlinedTextField(value = pw, onValueChange = { pw = it }, label = { Text("삭제 비밀번호") }, singleLine = true)
            }
        },
        confirmButton = {
            Button(enabled = !busy && code.isNotBlank() && pw.isNotBlank(), onClick = { busy = true; onSubmit(code.trim(), pw.trim()) { busy = false } }) { Text(if (busy) "처리 중..." else "삭제") }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDismiss) { Text("취소", color = Muted) } }
    )
}
