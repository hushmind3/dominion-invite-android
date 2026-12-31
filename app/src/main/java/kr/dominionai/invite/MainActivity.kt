package kr.dominionai.invite

import android.os.Bundle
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ServiceInfo(val name: String, val ko: String, val active: Int, val status: String)
data class InviteItem(
    val id: String, val service: String, val code: String, val benefit: String,
    val nick: String, val remaining: Int, val uses: Int, val reports: Int, val ts: String,
    val ogTitle: String, val ogImage: String
)
data class InvitePage(val total: Int, val grandTotal: Int, val items: List<InviteItem>)

class MemoryCookieJar : CookieJar {
    private val store = mutableMapOf<String, List<Cookie>>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) { store[url.host] = cookies }
    override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host] ?: emptyList()
}

class ApiClient {
    private val client = OkHttpClient.Builder()
        .cookieJar(MemoryCookieJar())
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val ua = "Mozilla/5.0 (Linux; Android 15; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36"
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    private fun get(path: String): String {
        val req = Request.Builder().url("https://dominionai.kr$path")
            .header("User-Agent", ua).header("Accept", "application/json").get().build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw RuntimeException("HTTP ${r.code}")
            return r.body?.string() ?: ""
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
        if (!service.isNullOrBlank()) q.append("&service=").append(java.net.URLEncoder.encode(service, "UTF-8"))
        val root = JSONObject(get(q.toString()))
        val arr = root.optJSONArray("items")
        val out = ArrayList<InviteItem>()
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val og = o.optJSONObject("og")
            out.add(InviteItem(
                id = o.optString("id"), service = o.optString("s"), code = o.optString("c"),
                benefit = o.optString("b"), nick = o.optString("n"), remaining = o.optInt("r"),
                uses = o.optInt("u"), reports = o.optInt("g"), ts = o.optString("t"),
                ogTitle = og?.optString("t") ?: "", ogImage = og?.optString("i") ?: ""
            ))
        }
        return InvitePage(root.optInt("total"), root.optInt("grandTotal"), out)
    }

    fun copyTrack(service: String) {
        try {
            val body = JSONObject().put("service", service).toString().toRequestBody(jsonType)
            val req = Request.Builder().url("https://dominionai.kr/api/copy-track")
                .header("User-Agent", ua)
                .header("Origin", "https://dominionai.kr")
                .header("Referer", "https://dominionai.kr/")
                .header("Sec-Fetch-Site", "same-origin")
                .post(body).build()
            client.newCall(req).execute().use { }
        } catch (_: Exception) {}
    }
}

private val DominionColors = darkColorScheme(
    primary = Color(0xFF60A5FA), onPrimary = Color(0xFF0B1220),
    background = Color(0xFF0B1220), onBackground = Color(0xFFE5E7EB),
    surface = Color(0xFF111827), onSurface = Color(0xFFE5E7EB),
    surfaceVariant = Color(0xFF1F2937), onSurfaceVariant = Color(0xFFCBD5E1)
)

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
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    var services by remember { mutableStateOf<List<ServiceInfo>>(emptyList()) }
    var items by remember { mutableStateOf<List<InviteItem>>(emptyList()) }
    var selected by remember { mutableStateOf("") }
    var grandTotal by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var copiedId by remember { mutableStateOf("") }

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
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("DOMINION", fontWeight = FontWeight.Bold) },
                actions = {
                    IconButton(onClick = { load(selected) }) { Icon(Icons.Filled.Refresh, contentDescription = "Refresh") }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                    actionIconContentColor = MaterialTheme.colorScheme.onSurface
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    FilterChip(selected = selected.isBlank(), onClick = { selected = ""; load("") }, label = { Text("All") })
                }
                items(services.filter { it.active > 0 || it.status == "active" }) { s ->
                    FilterChip(
                        selected = selected == s.name,
                        onClick = { selected = s.name; load(s.name) },
                        label = { Text(if (s.ko.isNotBlank()) s.ko else s.name) }
                    )
                }
            }
            Text(
                text = if (selected.isBlank()) "Total $grandTotal codes · latest ${items.size}" else "$selected · ${items.size}",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            if (loading) {
                Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                }
            }
            error?.let {
                Text("Error: $it", color = Color(0xFFFCA5A5), modifier = Modifier.padding(16.dp))
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items) { it -> InviteCard(it, copiedId == it.id) {
                    clipboard.setText(AnnotatedString(it.code))
                    copiedId = it.id
                    scope.launch { withContext(Dispatchers.IO) { api.copyTrack(it.service) } }
                } }
                item { Spacer(Modifier.height(12.dp)) }
            }
        }
    }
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
