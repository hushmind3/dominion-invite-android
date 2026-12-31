package kr.dominionai.invite

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max

private const val MAX_FETCH = 5      // server listLimit (matches /api/invites policy)
private const val INITIAL_SHOWN = 3  // v492 mobile: 3 cards, then "더 보기"

enum class FormMode { REGISTER, DELETE }

class RegisterFormState {
    var mode by mutableStateOf(FormMode.REGISTER)
    var code by mutableStateOf("")
    var remaining by mutableStateOf("")
    var pw by mutableStateOf("")
    var benefit by mutableStateOf("")
    var nick by mutableStateOf("")
    var manualSvc by mutableStateOf("")
    var pickerOpen by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var delCode by mutableStateOf("")
    var delPw by mutableStateOf("")
    var delBusy by mutableStateOf(false)
    val t0: Long = System.currentTimeMillis()
}

/**
 * Services shown as tabs / pickable in the form, straight from services.json:
 * every active/low service (so a newly added server service shows up at once)
 * plus any service that currently has codes or is selected.
 */
private fun visibleServices(services: List<ServiceInfo>, counts: Map<String, Int>, selected: String): List<ServiceInfo> =
    services.filter { sv ->
        sv.status == "active" || sv.status == "low" || max(counts[sv.name] ?: 0, 0) > 0 || sv.name == selected
    }

private fun deviceLang(): String {
    val loc = Locale.getDefault()
    val l = loc.language.lowercase()
    if (l == "zh") {
        val c = loc.country.uppercase()
        return if (c == "TW" || c == "HK" || c == "MO") "zh-TW" else "zh-CN"
    }
    return LANGUAGES.firstOrNull { it.code.lowercase() == l }?.code ?: "en"
}

private fun agoText(iso: String, i18n: I18n): String {
    val ms = try { Instant.parse(iso).toEpochMilli() } catch (_: Exception) { return "" }
    val diff = (System.currentTimeMillis() - ms).coerceAtLeast(0L)
    val min = diff / 60000
    return when {
        min < 1 -> i18n.t("ago.now", "방금 전")
        min < 60 -> i18n.fmt("ago.min", min)
        min < 1440 -> i18n.fmt("ago.hour", min / 60)
        else -> i18n.fmt("ago.day", min / 1440)
    }
}

private fun errorText(e: ApiException, i18n: I18n): String {
    val key = when (e.errorCode) {
        "remaining" -> "reg.needLeft"
        "rate", "rejected" -> "err.rate"
        "blocked", "invalid_format" -> "err.format"
        "bad_request", "method" -> "err.req"
        "og_invalid" -> "err.ogInvalid"
        "delpw" -> "err.delpw"
        "too_large" -> "err.large"
        "store" -> "err.store"
        "service" -> "err.svc"
        "code" -> "err.code"
        "not_found", "empty" -> "err.notfound"
        "turnstile" -> "err.ts"
        else -> null
    }
    val generic = i18n.t("err.generic", "실패했습니다. 잠시 후 다시 시도하세요.")
    if (e.errorCode == "dupe") {
        val n = e.body?.optInt("retryAfterMin", 0)?.takeIf { it > 0 } ?: 5
        return i18n.fmt("err.dupe", n)
    }
    return if (key != null) i18n.t(key, generic) else generic
}

private fun defaultBenefit(i18n: I18n, svc: String): String {
    val own = i18n.opt("bf.$svc")
    if (own.isNotBlank()) return own
    return i18n.opt("bf.__default")
}

/* v494: 서비스 공식 아이콘(services.json icon) 우선 → 없으면 Google s2 favicon → 첫 글자(호출부). */
private fun faviconUrl(sv: ServiceInfo?): String? {
    if (sv == null) return null
    val ic = sv.icon?.trim().orEmpty()
    if (ic.isNotEmpty()) return when {
        ic.startsWith("http://", true) || ic.startsWith("https://", true) -> ic
        ic.startsWith("/") -> BASE + ic
        else -> null
    }
    val host = sv.hosts.firstOrNull() ?: return null
    if (host.isBlank()) return null
    return "https://www.google.com/s2/favicons?domain=" + Uri.encode(host) + "&sz=64"
}

@Composable
fun DominionApp() {
    val ctx = LocalContext.current
    val appCtx = ctx.applicationContext
    val prefs = remember { appCtx.getSharedPreferences("dominion", Context.MODE_PRIVATE) }
    val api = remember { ApiClient() }
    val tokens = remember { TokenProvider() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val i18n = remember { I18n() }

    var showLang by remember { mutableStateOf(false) }
    var services by remember { mutableStateOf<List<ServiceInfo>>(emptyList()) }
    var counts by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    var grandTotal by remember { mutableStateOf(0) }
    var items by remember { mutableStateOf<List<InviteItem>>(emptyList()) }
    var shown by remember { mutableStateOf(INITIAL_SHOWN) }
    var selectedSvc by remember { mutableStateOf("all") }
    var loading by remember { mutableStateOf(true) }
    var loadErr by remember { mutableStateOf(false) }
    var loadSeq by remember { mutableStateOf(0) }
    var copiedId by remember { mutableStateOf("") }
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var mineIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var bumpedId by remember { mutableStateOf("") }
    var hiddenIds by remember { mutableStateOf(prefs.getStringSet("hidden_ids", emptySet())?.toSet() ?: emptySet()) }
    val form = remember { RegisterFormState() }

    fun toast(msg: String) {
        if (msg.isNotBlank()) Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
    }

    fun openExternal(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (_: Exception) {
            try {
                appCtx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) {
            }
        }
    }

    fun selectLang(code: String) {
        i18n.code = code
        prefs.edit().putString("lang", code).apply()
        i18n.dict = builtinDict(code)
        scope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { api.fetchLang(code) }.getOrNull() }
            if (d != null && d.isNotEmpty() && i18n.code == code) {
                i18n.dict = builtinDict(code) + d
            }
        }
    }

    fun loadInvites(svc: String) {
        loadSeq += 1
        val seq = loadSeq
        loading = true
        loadErr = false
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                runCatching { api.fetchInvites(if (svc == "all") null else svc, MAX_FETCH) }
            }
            if (seq != loadSeq) return@launch
            r.onSuccess { page ->
                items = page.items
                grandTotal = page.grandTotal
                if (page.counts.isNotEmpty()) counts = page.counts
                shown = INITIAL_SHOWN
                loadErr = false
            }.onFailure {
                items = emptyList()
                loadErr = true
            }
            loading = false
        }
    }

    fun pickService(key: String) {
        selectedSvc = key
        loadInvites(key)
    }

    fun doCopy(it: InviteItem) {
        clipboard.setText(AnnotatedString(it.code))
        copiedId = it.id
        toast(i18n.t("toast.copied", "복사했습니다"))
        scope.launch {
            withContext(Dispatchers.IO) { api.copyTrack(it.service) }
            delay(1600)
            if (copiedId == it.id) copiedId = ""
        }
    }

    fun doBump(it: InviteItem, kind: String) {
        if (bumpedId == it.id) return
        bumpedId = it.id
        scope.launch {
            try {
                val d = withContext(Dispatchers.IO) { api.bumpInvite(it.id, kind) }
                if (d.optBoolean("deleted")) {
                    val delId = d.optString("id").ifBlank { it.id }
                    items = items.filter { x -> x.id != delId }
                    toast(i18n.t("toast.repdel", "만료 신고가 접수되어 목록에서 삭제했습니다"))
                } else if (d.optBoolean("dup")) {
                    val o = d.optJSONObject("item")
                    if (o != null) items = items.map { x -> if (x.id == it.id) mergeItem(x, o) else x }
                    toast(
                        if (d.optBoolean("already")) i18n.t("toast.repwait", "이미 만료 신고된 코드입니다")
                        else i18n.t("toast.repdup", "이미 이 코드를 신고했습니다")
                    )
                } else {
                    val o = d.optJSONObject("item")
                    items = if (o != null) {
                        items.map { x -> if (x.id == it.id) mergeItem(x, o) else x }
                    } else {
                        items.map { x ->
                            if (x.id != it.id) x
                            else if (kind == "use") x.copy(uses = x.uses + 1) else x
                        }
                    }
                    if (kind == "use") mineIds = mineIds + it.id
                    toast(
                        if (kind == "use") i18n.t("toast.used", "사용 표시를 남겼습니다")
                        else i18n.t("toast.reported", "만료 신고가 접수되었습니다")
                    )
                }
                if (kind == "report") {
                    // Hide the reported card on THIS device only (persisted), then let the next code come up.
                    val nextHidden = hiddenIds + it.id
                    hiddenIds = nextHidden
                    prefs.edit().putStringSet("hidden_ids", HashSet(nextHidden)).apply()
                    val remaining = items.count { x -> x.id != it.id && !nextHidden.contains(x.id) }
                    if (remaining < shown) loadInvites(selectedSvc)
                }
            } catch (e: ApiException) {
                toast(errorText(e, i18n))
            } catch (_: Exception) {
                toast(i18n.t("err.generic", "실패했습니다. 잠시 후 다시 시도하세요."))
            }
            bumpedId = ""
        }
    }

    LaunchedEffect(Unit) {
        val saved = prefs.getString("lang", null)
        val code0 = saved ?: deviceLang()
        i18n.code = code0
        i18n.dict = builtinDict(code0)
        val d = withContext(Dispatchers.IO) { runCatching { api.fetchLang(code0) }.getOrNull() }
        if (d != null && d.isNotEmpty() && i18n.code == code0) i18n.dict = builtinDict(code0) + d
        val sv = withContext(Dispatchers.IO) { runCatching { api.fetchServices() }.getOrNull() }
        if (!sv.isNullOrEmpty()) services = sv
        loadInvites(selectedSvc)
        // Turnstile -> POST /api/verify-browser -> dmn_v verified cookie (24h).
        // The list API returns 5 codes to a verified browser and only 1 to an unverified caller.
        try {
            val tok = tokens.take()
            val ok = withContext(Dispatchers.IO) { runCatching { api.verifyBrowser(tok) }.getOrDefault(false) }
            if (ok) loadInvites(selectedSvc)
        } catch (_: Exception) {
        }
    }

    val visibleItems = items.filter { x -> !hiddenIds.contains(x.id) }

    Box(Modifier.fillMaxSize().background(Dom.Bg)) {
        TurnstileBox(tokens)
        Column(
            Modifier.fillMaxSize().background(Dom.Bg)
                .statusBarsPadding().navigationBarsPadding().imePadding()
        ) {
            DominionHeader(onLang = { showLang = true })
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 20.dp)
            ) {
                item(key = "hero") { Hero(i18n) }
                item(key = "tabs") {
                    ServiceTabs(services, counts, grandTotal, selectedSvc, i18n) { pickService(it) }
                }
                if (loading) {
                    item(key = "loading") {
                        Text(
                            i18n.t("loading", "불러오는 중…"),
                            color = Dom.Dim, fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp)
                        )
                    }
                } else if (loadErr) {
                    item(key = "error") {
                        MessageBox(
                            title = i18n.t("err.load", "목록을 불러오지 못했습니다. 잠시 후 다시 시도해 주세요."),
                            sub = null,
                            action = i18n.t("err.retry", "다시 시도") to { loadInvites(selectedSvc) }
                        )
                    }
                } else if (visibleItems.isEmpty()) {
                    item(key = "empty") {
                        val hasAny = grandTotal > 0
                        MessageBox(
                            title = i18n.t(if (hasAny) "empty.t.filter" else "empty.t", "아직 등록된 코드가 없습니다."),
                            sub = i18n.t(if (hasAny) "empty.s2" else "empty.s", "첫 번째 초대코드를 등록해 보세요."),
                            action = null
                        )
                    }
                } else {
                    val visible = visibleItems.take(shown)
                    items(visible, key = { it.id }) { it ->
                        InviteCard(
                            item = it,
                            i18n = i18n,
                            abUrl = { p -> api.absUrl(p) },
                            services = services,
                            copied = copiedId == it.id,
                            expanded = expandedIds.contains(it.id),
                            mine = mineIds.contains(it.id),
                            busy = bumpedId == it.id,
                            onCopy = { doCopy(it) },
                            onUse = { doBump(it, "use") },
                            onReport = { doBump(it, "report") },
                            onToggleBenefit = {
                                expandedIds = if (expandedIds.contains(it.id)) expandedIds - it.id else expandedIds + it.id
                            },
                            onOpen = { url -> openExternal(url) }
                        )
                    }
                    if (visibleItems.size > shown) {
                        item(key = "more") {
                            MoreButton(label = i18n.fmt("more", visibleItems.size - shown)) { shown = visibleItems.size }
                        }
                    }
                }
                item(key = "register") {
                    RegisterCard(
                        form = form, api = api, tokens = tokens, scope = scope, i18n = i18n,
                        services = services, counts = counts, toast = { toast(it) },
                        onChanged = {
                            selectedSvc = "all"
                            loadInvites("all")
                        }
                    )
                }
                item(key = "footer") { Footer(i18n) { openExternal(it) } }
            }
        }
        if (showLang) {
            LangSheet(
                current = i18n.code,
                onDismiss = { showLang = false },
                onPick = { code -> selectLang(code); showLang = false }
            )
        }
    }
}

// ───────────────────────────── Header / hero ─────────────────────────────

@Composable
private fun DominionHeader(onLang: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(7.dp)).background(Color(0xFF1A2040))
                .border(1.dp, Dom.AccentBorder60, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("D", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            "DominionAI", color = Dom.Text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
            letterSpacing = 1.3.sp, maxLines = 1, modifier = Modifier.weight(1f)
        )
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(999.dp)).clickable(onClick = onLang),
            contentAlignment = Alignment.Center
        ) {
            Text("🌐", fontSize = 18.sp)
        }
    }
    HorizontalDivider(color = Dom.LineSoft, thickness = 1.dp)
}

@Composable
private fun Hero(i18n: I18n) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp)) {
        Text(
            i18n.t("hero.t", "전 세계 개인 AI 비서 초대코드 포털"),
            color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold,
            lineHeight = 25.sp, letterSpacing = (-0.4).sp
        )
        Spacer(Modifier.height(2.dp))
        Text(
            i18n.t("hero.s", ""),
            color = Dom.HeroSub, fontSize = 12.5.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

// ───────────────────────────── Service tabs ─────────────────────────────

@Composable
private fun ServiceTabs(
    services: List<ServiceInfo>,
    counts: Map<String, Int>,
    grandTotal: Int,
    selected: String,
    i18n: I18n,
    onPick: (String) -> Unit
) {
    val visible = visibleServices(services, counts, selected)
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "all") {
            ServiceTile(
                label = i18n.t("tabs.all", "전체"), svc = null, count = grandTotal,
                selected = selected == "all", onClick = { onPick("all") }
            )
        }
        items(visible, key = { it.name }) { sv ->
            ServiceTile(
                label = svcLabel(sv, i18n.code), svc = sv, count = counts[sv.name] ?: sv.active,
                selected = selected == sv.name, onClick = { onPick(sv.name) }
            )
        }
    }
}

@Composable
private fun ServiceTile(
    label: String,
    svc: ServiceInfo?,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(13.dp)
    Column(
        modifier = Modifier.width(76.dp).height(84.dp).clip(shape)
            .background(if (selected) Dom.AccentBg16 else Dom.Panel2)
            .border(1.dp, if (selected) Dom.AccentBorder60 else Dom.LineSoft, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
    ) {
        Box(
            Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
                .background(if (selected) Color(0x387D8CFF) else Dom.White07)
                .border(1.dp, Dom.White13, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            val icon = faviconUrl(svc)
            var iconLoaded by remember(icon) { mutableStateOf(false) }
            var iconFailed by remember(icon) { mutableStateOf(false) }
            if (icon == null || iconFailed || !iconLoaded) {
                Text(
                    if (svc == null) "AI" else label.trim().take(1).uppercase(),
                    color = Color.White, fontSize = if (svc == null) 11.sp else 13.sp, fontWeight = FontWeight.Bold
                )
            }
            if (icon != null && !iconFailed) {
                AsyncImage(
                    model = icon, contentDescription = null, contentScale = ContentScale.Fit,
                    onSuccess = { iconLoaded = true },
                    onError = { iconFailed = true },
                    modifier = Modifier.size(24.dp).clip(RoundedCornerShape(6.dp))
                )
            }
        }
        Text(
            label, color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.ExtraBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Box(
            Modifier.clip(RoundedCornerShape(999.dp))
                .background(if (selected) Dom.AccentBg30 else Dom.White10)
                .padding(horizontal = 5.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                count.toString(), color = if (selected) Color.White else Dom.ChipTxt,
                fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1
            )
        }
    }
}

// ───────────────────────────── Invite card ─────────────────────────────

@Composable
private fun InviteCard(
    item: InviteItem,
    i18n: I18n,
    abUrl: (String) -> String,
    services: List<ServiceInfo>,
    copied: Boolean,
    expanded: Boolean,
    mine: Boolean,
    busy: Boolean,
    onCopy: () -> Unit,
    onUse: () -> Unit,
    onReport: () -> Unit,
    onToggleBenefit: () -> Unit,
    onOpen: (String) -> Unit
) {
    val link = isLinkText(item.code)
    val host = if (link) hostOfLink(item.code) else ""
    val svc = services.firstOrNull { it.name.equals(item.service, true) }
    val svcName = svcLabelForName(item.service, services, i18n.code)
    val svcHost = svc?.hosts?.firstOrNull().orEmpty()
    val serverOg = item.og
    /* v494: og 가 비어 있거나 og.img 가 없어도 code 가 URL(링크형)이면 웹처럼 122dp 미리보기 박스를 띄운다 —
       제목=서비스명, 도메인=호스트(pickle.com 등), 썸네일=서비스 공식 아이콘(OgBox 폴백). */
    val og: OgInfo? = when {
        serverOg != null -> OgInfo(
            title = serverOg.title.ifBlank { svcName }.ifBlank { host },
            image = abUrl(serverOg.image),
            host = serverOg.host.ifBlank { if (link) host else svcHost }
        )
        link -> OgInfo(
            title = svcName.ifBlank { host }.ifBlank { item.service },
            image = "",
            host = host.ifBlank { svcHost }
        )
        else -> null
    }
    val hasOg = og != null
    val dead = item.reportsX >= 3 || item.reportsG >= 3

    val cardModifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp)
        .alpha(if (dead) 0.62f else 1f)
        .clip(RoundedCornerShape(14.dp))
        .background(Brush.verticalGradient(listOf(Dom.Panel, Dom.BgSoft)))
        .border(1.dp, Dom.Line, RoundedCornerShape(14.dp))
        .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 12.dp)

    if (hasOg) {
        Row(cardModifier, verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                InviteMain(
                    item = item, i18n = i18n, svc = svc, link = link, hasOg = true,
                    expanded = expanded, mine = mine, busy = busy, copied = copied,
                    onCopy = onCopy, onUse = onUse, onReport = onReport, onToggleBenefit = onToggleBenefit
                )
            }
            Spacer(Modifier.width(8.dp))
            OgBox(
                og = og!!, iconUrl = faviconUrl(svc),
                openUrl = if (link) (if (item.code.startsWith("http", true)) item.code else "https://${item.code.trimStart('/')}") else null,
                fallbackLabel = svcName,
                onOpen = onOpen, modifier = Modifier.width(122.dp)
            )
        }
    } else {
        Column(cardModifier) {
            InviteMain(
                item = item, i18n = i18n, svc = svc, link = link, hasOg = false,
                expanded = expanded, mine = mine, busy = busy, copied = copied,
                onCopy = onCopy, onUse = onUse, onReport = onReport, onToggleBenefit = onToggleBenefit
            )
        }
    }
}

@Composable
private fun InviteMain(
    item: InviteItem,
    i18n: I18n,
    svc: ServiceInfo?,
    link: Boolean,
    hasOg: Boolean,
    expanded: Boolean,
    mine: Boolean,
    busy: Boolean,
    copied: Boolean,
    onCopy: () -> Unit,
    onUse: () -> Unit,
    onReport: () -> Unit,
    onToggleBenefit: () -> Unit
) {
    val repN = max(item.reportsX, item.reportsG)
    val dead = item.reportsX >= 3 || item.reportsG >= 3
    val ago = agoText(item.ts, i18n)

    // top row: service chip · status chips · time
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            Modifier.weight(1f).clipToBounds(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            ServiceChip(
                label = svcLabelForName(item.service, if (svc != null) listOf(svc) else emptyList(), i18n.code),
                iconUrl = faviconUrl(svc),
                hasOg = hasOg
            )
            if (repN >= 1) {
                val exp = if (item.expAt > 0) item.expAt else if (item.xt > 0) item.xt + 24L * 3600_000L else 0L
                val repLabel = if (exp > 0) {
                    val h = max(1L, ceil((exp - System.currentTimeMillis()).coerceAtLeast(0L) / 3600_000.0).toLong())
                    i18n.fmt("card.repexp", h)
                } else i18n.fmt("card.repx", repN)
                Chip(repLabel, fg = Color.White, border = Dom.RepxBorder, bg = Dom.RepxBg, small = hasOg, weight = FontWeight.ExtraBold)
            }
            if (dead) {
                Chip(i18n.t("card.dead", "만료 처리됨"), fg = Dom.GoneTxt, border = Color(0x6BFF7878), bg = Color.Transparent, small = hasOg)
            } else if (!hasOg || repN < 1) {
                val r = item.remaining
                when {
                    r == null -> Chip(i18n.t("card.unknown", "잔여 미상"), fg = Dom.Dim, border = Dom.Line, bg = Color.Transparent, small = hasOg)
                    r > 0 -> Chip(i18n.fmt("card.left", r), fg = Dom.Dim, border = Dom.Line, bg = Color.Transparent, small = hasOg)
                    else -> Chip(i18n.t("card.gone", "소진"), fg = Dom.GoneTxt, border = Color(0x6BFF7878), bg = Color.Transparent, small = hasOg)
                }
            }
            if (!hasOg && item.uses > 0) {
                Chip(i18n.fmt("card.usedn", item.uses), fg = Dom.Dim, border = Dom.Line, bg = Color.Transparent, small = hasOg)
            }
        }
        if (ago.isNotBlank()) {
            Text(
                ago, color = Dom.Dim, fontSize = if (hasOg) 10.sp else 12.5.sp,
                maxLines = 1, softWrap = false
            )
        }
    }

    Spacer(Modifier.height(if (hasOg) 6.dp else 8.dp))

    // code row: code/link (1 line) + copy button
    val display = if (link) item.code.replace(Regex("^https?://", RegexOption.IGNORE_CASE), "") else item.code
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (hasOg) 5.dp else 8.dp)) {
        Text(
            display,
            color = if (link) Dom.ChipTxt else Color.White,
            fontFamily = FontFamily.Monospace,
            fontWeight = if (link) FontWeight.SemiBold else FontWeight.Bold,
            fontSize = when {
                link && hasOg -> 12.5.sp
                link -> 14.sp
                hasOg -> 18.sp
                else -> 21.sp
            },
            lineHeight = if (hasOg) 26.sp else 32.sp,
            letterSpacing = if (link) 0.sp else 1.2.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        CopyButton(copied = copied, small = hasOg, i18n = i18n, onClick = onCopy)
    }

    // user-written benefit: 1 line (OG card) / 2 lines, tap to expand
    if (item.benefit.isNotBlank()) {
        Spacer(Modifier.height(if (hasOg) 5.dp else 8.dp))
        Text(
            item.benefit,
            color = Dom.Benefit,
            fontSize = if (hasOg) 12.sp else 14.sp,
            lineHeight = if (hasOg) 16.2.sp else 22.4.sp,
            maxLines = if (expanded) Int.MAX_VALUE else if (hasOg) 1 else 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.fillMaxWidth().clickable(onClick = onToggleBenefit)
        )
    }

    // foot: nick + 사용함 / 만료 신고
    Spacer(Modifier.height(if (hasOg) 6.dp else 10.dp))
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (hasOg) 5.dp else 8.dp)
    ) {
        Text(
            item.nick.ifBlank { i18n.t("card.anon", "익명") },
            color = Dom.Dim, fontSize = if (hasOg) 11.sp else 12.5.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        ActButton(i18n.t("card.used", "사용함"), done = mine, enabled = !busy, small = hasOg, onClick = onUse)
        ActButton(i18n.t("card.report", "만료 신고"), done = false, enabled = !busy, small = hasOg, onClick = onReport)
    }
}

@Composable
private fun ServiceChip(label: String, iconUrl: String?, hasOg: Boolean) {
    Row(
        Modifier.clip(RoundedCornerShape(999.dp)).background(Dom.AccentSoft)
            .border(1.dp, Dom.AccentBorder45, RoundedCornerShape(999.dp))
            .padding(horizontal = if (hasOg) 5.dp else 9.dp, vertical = if (hasOg) 1.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (hasOg) 3.dp else 5.dp)
    ) {
        if (iconUrl != null) {
            val s = if (hasOg) 12.dp else 15.dp
            AsyncImage(
                model = iconUrl, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.size(s).clip(RoundedCornerShape(3.dp))
            )
        }
        Text(
            label, color = Dom.ChipTxt, fontSize = if (hasOg) 11.sp else 12.5.sp,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun Chip(
    text: String,
    fg: Color,
    border: Color,
    bg: Color,
    small: Boolean,
    weight: FontWeight = FontWeight.Normal
) {
    Text(
        text, color = fg,
        fontSize = if (small) 10.5.sp else 12.sp,
        fontWeight = weight,
        maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(999.dp)).background(bg)
            .border(1.dp, border, RoundedCornerShape(999.dp))
            .padding(horizontal = if (small) 4.dp else 8.dp, vertical = if (small) 1.dp else 2.dp)
    )
}

@Composable
private fun CopyButton(copied: Boolean, small: Boolean, i18n: I18n, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.heightIn(min = if (small) 32.dp else 44.dp).clip(shape)
            .background(if (copied) Dom.OkBg else Dom.Panel2)
            .border(1.dp, if (copied) Dom.OkBorder else Dom.Line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = if (small) 8.dp else 14.dp, vertical = if (small) 5.dp else 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            if (copied) i18n.t("card.copied", "복사됨 ✓") else i18n.t("card.copy", "복사"),
            color = if (copied) Dom.OkTxt else Dom.Muted,
            fontSize = if (small) 11.5.sp else 14.sp, fontWeight = FontWeight.Bold, maxLines = 1
        )
    }
}

@Composable
private fun ActButton(text: String, done: Boolean, enabled: Boolean, small: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier.heightIn(min = if (small) 30.dp else 44.dp).clip(shape)
            .border(1.dp, if (done) Dom.OkBorder else Dom.Line, shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (small) 7.dp else 12.dp, vertical = if (small) 5.dp else 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text, color = if (done) Dom.OkTxt else Dom.Dim,
            fontSize = if (small) 11.sp else 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1
        )
    }
}

@Composable
private fun OgBox(og: OgInfo, iconUrl: String?, openUrl: String?, fallbackLabel: String, onOpen: (String) -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(9.dp)
    var imgFailed by remember(og.image) { mutableStateOf(false) }
    var iconFailed by remember(iconUrl) { mutableStateOf(false) }
    Column(
        modifier.clip(shape).background(Dom.White035).border(1.dp, Dom.Line, shape)
            .clickable(enabled = openUrl != null) { if (openUrl != null) onOpen(openUrl) }
            .padding(6.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(6.dp))
                .background(Dom.White06).border(1.dp, Dom.LineSoft, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            val hasImg = og.image.isNotBlank() && !imgFailed
            val showIcon = !hasImg && iconUrl != null && !iconFailed
            if (!hasImg && !showIcon) {
                Text(
                    fallbackLabel.trim().take(1).uppercase().ifBlank { "?" },
                    color = Dom.ChipTxt, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold
                )
            }
            if (hasImg) {
                AsyncImage(
                    model = og.image, contentDescription = null, contentScale = ContentScale.Crop,
                    onError = { imgFailed = true },
                    modifier = Modifier.fillMaxSize()
                )
            } else if (showIcon) {
                /* v494: og.img 가 없거나 실패하면 서비스 공식 아이콘으로 폴백(웹 ogFallback 과 동일) */
                AsyncImage(
                    model = iconUrl, contentDescription = null, contentScale = ContentScale.Fit,
                    onError = { iconFailed = true },
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(7.dp))
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            og.title.ifBlank { og.host }, color = Dom.Text, fontSize = 11.sp,
            lineHeight = 14.3.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                og.host, color = Dom.Dim, fontSize = 10.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            Text("↗", color = Dom.Muted, fontSize = 9.5.sp)
        }
    }
}

// ───────────────────────────── list chrome ─────────────────────────────

@Composable
private fun MoreButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).height(46.dp)
            .clip(shape).background(Dom.Panel).border(1.dp, Dom.Line, shape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Dom.ChipTxt, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun MessageBox(title: String, sub: String?, action: Pair<String, () -> Unit>?) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 5.dp).clip(shape)
            .background(Dom.BgSoft).border(1.dp, Dom.Line, shape).padding(horizontal = 20.dp, vertical = 26.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(title, color = Dom.Text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        if (!sub.isNullOrBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(sub, color = Dom.Dim, fontSize = 13.5.sp, textAlign = TextAlign.Center)
        }
        if (action != null) {
            Spacer(Modifier.height(12.dp))
            val bShape = RoundedCornerShape(8.dp)
            Box(
                Modifier.heightIn(min = 40.dp).clip(bShape).background(Dom.Panel2)
                    .border(1.dp, Dom.Line, bShape).clickable { action.second() }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(action.first, color = Dom.Muted, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

// ───────────────────────────── Register / delete ─────────────────────────────

@Composable
private fun RegisterCard(
    form: RegisterFormState,
    api: ApiClient,
    tokens: TokenProvider,
    scope: CoroutineScope,
    i18n: I18n,
    services: List<ServiceInfo>,
    counts: Map<String, Int>,
    toast: (String) -> Unit,
    onChanged: () -> Unit
) {
    val detected = remember(form.code, services) {
        if (form.manualSvc.isNotBlank()) null else detectService(form.code, services)
    }
    val resolved: String? = when {
        form.manualSvc.isNotBlank() -> form.manualSvc
        detected != null -> detected
        else -> null
    }
    val shownSvc = resolved
    val pickable = visibleServices(services, counts, "")

    fun submitRegister() {
        if (form.busy) return
        val raw = form.code.trim()
        if (raw.isEmpty()) { toast(i18n.t("err.code", "코드를 입력하세요.")); return }
        val svc = resolved
        if (svc.isNullOrBlank()) { toast(i18n.t("reg.needSvc", "서비스를 확인할 수 없어요. 직접 입력해 주세요.")); return }
        val remRaw = form.remaining.trim()
        if (remRaw.isEmpty()) { toast(i18n.t("reg.needLeft", "남은 횟수를 입력해 주세요")); return }
        val remNum = remRaw.toIntOrNull()
        if (remNum == null || remNum < 1) { toast(i18n.t("err.rem", "남은 횟수를 1 이상 입력해 주세요")); return }
        val pw = form.pw.trim()
        if (pw.isNotEmpty() && pw.length < 4) { toast(i18n.t("err.delpw", "삭제 비밀번호는 4자 이상이어야 합니다")); return }
        val code = extractCode(raw)
        form.busy = true
        scope.launch {
            val tok = try { tokens.take() } catch (_: Exception) { "" }
            try {
                val benefit = form.benefit.trim().ifBlank { defaultBenefit(i18n, svc) }
                val nick = form.nick.trim().ifBlank { "Anonymous" }
                withContext(Dispatchers.IO) {
                    api.createInvite(svc, code, remNum.coerceIn(1, 99), benefit, nick, pw, tok, form.t0)
                }
                toast(i18n.t("toast.posted", "등록했습니다"))
                form.code = ""
                form.remaining = ""
                form.pw = ""
                form.benefit = ""
                form.nick = ""
                form.manualSvc = ""
                onChanged()
            } catch (e: ApiException) {
                toast(errorText(e, i18n))
            } catch (_: Exception) {
                toast(i18n.t("err.generic", "실패했습니다. 잠시 후 다시 시도하세요."))
            }
            form.busy = false
        }
    }

    fun submitDelete() {
        if (form.delBusy) return
        val raw = form.delCode.trim()
        val pw = form.delPw
        if (raw.length < 2) { toast(i18n.t("err.code", "코드를 입력하세요.")); return }
        if (pw.length < 4) { toast(i18n.t("err.delpw", "삭제 비밀번호는 4자 이상이어야 합니다")); return }
        val idRe = Regex("^i:\\d{14}:[a-z0-9]{4}$")
        form.delBusy = true
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (idRe.matches(raw)) api.deleteInvite(id = raw, code = null, password = pw)
                    else api.deleteInvite(id = null, code = extractCode(raw), password = pw)
                }
                toast(i18n.t("toast.delok", "삭제했습니다"))
                form.delCode = ""
                form.delPw = ""
                form.mode = FormMode.REGISTER
                form.manualSvc = ""
                onChanged()
            } catch (e: ApiException) {
                val msg = when (e.errorCode) {
                    "delpw" -> i18n.t("reg.delnote", "삭제는 등록 시 정한 삭제 비밀번호로 본인만 가능합니다.")
                    "not_found", "empty" -> i18n.t("err.notfound", "이미 삭제되었거나 찾을 수 없는 코드입니다.")
                    "rate" -> i18n.t("err.rate", "잠시 후 다시 시도하세요.")
                    else -> errorText(e, i18n)
                }
                toast(msg)
            } catch (_: Exception) {
                toast(i18n.t("err.generic", "실패했습니다. 잠시 후 다시 시도하세요."))
            }
            form.delBusy = false
        }
    }

    val cardShape = RoundedCornerShape(14.dp)
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp).clip(cardShape)
            .background(Dom.BgSoft).border(1.dp, Dom.Line, cardShape)
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 14.dp)
    ) {
        if (form.mode == FormMode.REGISTER) {
            Field(
                label = i18n.t("reg.code", "초대코드 또는 초대링크"),
                value = form.code,
                onChange = { form.code = it; form.manualSvc = ""; form.pickerOpen = false },
                placeholder = i18n.t("reg.code.ph", "앱에서 복사한 그대로 붙여넣기"),
                maxLength = 120
            )
            if (shownSvc != null) {
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    val label = svcLabelForName(shownSvc, services, i18n.code)
                    Text(
                        if (detected != null) i18n.t("reg.autosel", "✓ {svc} 자동 감지됨").replace("{svc}", label)
                        else "✓ $label",
                        color = Dom.OkTxt, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        if (form.manualSvc.isNotBlank()) i18n.t("reg.auto", "자동 감지")
                        else i18n.t("reg.manual", "직접 입력"),
                        color = Dom.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            if (form.manualSvc.isNotBlank()) {
                                form.manualSvc = ""
                                form.pickerOpen = false
                            } else {
                                form.pickerOpen = true
                            }
                        }.padding(start = 8.dp, top = 4.dp, bottom = 4.dp)
                    )
                }
            } else if (form.code.isNotBlank()) {
                Text(
                    i18n.t("reg.needSvc", "서비스를 확인할 수 없어요. 직접 입력해 주세요."),
                    color = Dom.Warn, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
            val showPicker = form.code.isNotBlank() && pickable.isNotEmpty() && (shownSvc == null || form.pickerOpen)
            if (showPicker) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(pickable, key = { it.name }) { sv ->
                        val on = form.manualSvc == sv.name
                        Text(
                            svcLabel(sv, i18n.code),
                            color = if (on) Color.White else Dom.Muted,
                            fontSize = 12.5.sp,
                            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(999.dp))
                                .background(if (on) Dom.AccentBg16 else Dom.Panel)
                                .border(1.dp, if (on) Dom.AccentBorder60 else Dom.Line, RoundedCornerShape(999.dp))
                                .clickable {
                                    if (on) form.manualSvc = ""
                                    else { form.manualSvc = sv.name; form.pickerOpen = false }
                                }
                                .padding(horizontal = 11.dp, vertical = 7.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
                Field(
                    label = i18n.t("reg.rem", "남은 횟수"),
                    value = form.remaining,
                    onChange = { v -> form.remaining = v.filter { it.isDigit() }.take(2) },
                    placeholder = "1~99",
                    keyboardType = KeyboardType.Number,
                    maxLength = 2,
                    modifier = Modifier.weight(1f)
                )
                Field(
                    label = i18n.t("reg.del", "삭제 비밀번호"),
                    value = form.pw,
                    onChange = { form.pw = it },
                    placeholder = i18n.t("reg.del.ph", "예: 4자 이상"),
                    isPassword = true,
                    maxLength = 64,
                    modifier = Modifier.weight(2f)
                )
            }
            Spacer(Modifier.height(10.dp))
            Field(
                label = i18n.t("reg.benefit", "혜택 설명"),
                value = form.benefit,
                onChange = { form.benefit = it },
                placeholder = i18n.t("reg.benefit.ph", "예: 양쪽 10억 토큰 / 7일 무료 / $10 크레딧"),
                maxLength = 120
            )
            Spacer(Modifier.height(10.dp))
            Field(
                label = i18n.t("reg.nick", "닉네임"),
                value = form.nick,
                onChange = { form.nick = it },
                placeholder = i18n.t("reg.nick.ph", "예: 토큰나눔"),
                maxLength = 24
            )
        } else {
            Field(
                label = i18n.t("reg.code", "초대코드 또는 초대링크"),
                value = form.delCode,
                onChange = { form.delCode = it },
                placeholder = i18n.t("reg.code.ph", "앱에서 복사한 그대로 붙여넣기"),
                maxLength = 200
            )
            Spacer(Modifier.height(10.dp))
            Field(
                label = i18n.t("reg.del", "삭제 비밀번호"),
                value = form.delPw,
                onChange = { form.delPw = it },
                placeholder = i18n.t("reg.del.ph", "예: 4자 이상"),
                isPassword = true,
                maxLength = 64
            )
        }

        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HalfButton(
                text = i18n.t("reg.submit", "등록하기"),
                style = if (form.mode == FormMode.REGISTER) HalfStyle.PRIMARY else HalfStyle.OUTLINE,
                enabled = if (form.mode == FormMode.REGISTER) !form.busy else true,
                modifier = Modifier.weight(1f)
            ) {
                if (form.mode == FormMode.REGISTER) {
                    submitRegister()
                } else {
                    // 삭제 → 등록하기: back to auto-detection
                    form.mode = FormMode.REGISTER
                    form.manualSvc = ""
                    form.delPw = ""
                }
            }
            HalfButton(
                text = i18n.t("card.del", "삭제"),
                style = if (form.mode == FormMode.REGISTER) HalfStyle.DANGER_OUTLINE else HalfStyle.DANGER_ACTIVE,
                enabled = if (form.mode == FormMode.DELETE) !form.delBusy else true,
                modifier = Modifier.weight(1f)
            ) {
                if (form.mode == FormMode.REGISTER) {
                    form.mode = FormMode.DELETE
                    if (form.delCode.isBlank()) form.delCode = form.code
                    if (form.pw.isNotBlank()) form.delPw = form.pw
                } else {
                    submitDelete()
                }
            }
        }
    }
}

private enum class HalfStyle { PRIMARY, OUTLINE, DANGER_OUTLINE, DANGER_ACTIVE }

@Composable
private fun HalfButton(text: String, style: HalfStyle, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    val bg = when (style) {
        HalfStyle.PRIMARY -> Dom.PrimaryBtn
        HalfStyle.OUTLINE -> Dom.Panel
        HalfStyle.DANGER_OUTLINE -> Dom.Panel
        HalfStyle.DANGER_ACTIVE -> Dom.RedBg
    }
    val fg = when (style) {
        HalfStyle.PRIMARY -> Dom.PrimaryBtnTxt
        HalfStyle.OUTLINE -> Dom.Text
        HalfStyle.DANGER_OUTLINE -> Dom.RedTxt
        HalfStyle.DANGER_ACTIVE -> Color.White
    }
    val border = when (style) {
        HalfStyle.PRIMARY -> Dom.PrimaryBtn
        HalfStyle.OUTLINE -> Dom.Line
        HalfStyle.DANGER_OUTLINE -> Dom.RedBorder
        HalfStyle.DANGER_ACTIVE -> Dom.RedBorderStrong
    }
    Box(
        modifier.heightIn(min = 50.dp).alpha(if (enabled) 1f else 0.6f).clip(shape)
            .background(bg).border(1.dp, border, shape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String = "",
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    maxLength: Int = 200,
    modifier: Modifier = Modifier,
    minHeight: Int = 46
) {
    val shape = RoundedCornerShape(9.dp)
    Column(modifier) {
        Text(
            label, color = Dom.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(bottom = 5.dp)
        )
        BasicTextField(
            value = value,
            onValueChange = { if (it.length <= maxLength) onChange(it) },
            singleLine = true,
            textStyle = TextStyle(color = Dom.Text, fontSize = 16.sp),
            cursorBrush = SolidColor(Dom.Accent),
            keyboardOptions = KeyboardOptions(keyboardType = if (isPassword) KeyboardType.Password else keyboardType),
            visualTransformation = if (isPassword) PasswordVisualTransformation() else VisualTransformation.None,
            modifier = Modifier.fillMaxWidth().heightIn(min = minHeight.dp).clip(shape)
                .background(Dom.Panel).border(1.dp, Dom.Line, shape)
                .padding(horizontal = 10.dp, vertical = 11.dp),
            decorationBox = { innerTextField ->
                Box(contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(
                            placeholder, color = Dom.Dim, fontSize = 16.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    innerTextField()
                }
            }
        )
    }
}

// ───────────────────────────── Footer ─────────────────────────────

@Composable
private fun Footer(i18n: I18n, onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 20.dp)) {
        HorizontalDivider(color = Dom.LineSoft, thickness = 1.dp)
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text("© 2026 DOMINION · All Rights Reserved", color = Dom.Dim, fontSize = 12.sp, lineHeight = 18.sp)
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    i18n.t("foot.terms", "이용약관"), color = Dom.Muted, fontSize = 12.sp,
                    modifier = Modifier.clickable { onOpen("$BASE/terms") }.padding(vertical = 6.dp)
                )
                Text(" · ", color = Dom.Dim, fontSize = 12.sp)
                Text(
                    i18n.t("foot.privacy", "개인정보처리방침"), color = Dom.Muted, fontSize = 12.sp,
                    modifier = Modifier.clickable { onOpen("$BASE/privacy") }.padding(vertical = 6.dp)
                )
            }
        }
    }
}

// ───────────────────────────── Language sheet ─────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LangSheet(current: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Dom.Panel,
        contentColor = Dom.Text,
        dragHandle = {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.width(36.dp).height(4.dp).clip(RoundedCornerShape(999.dp)).background(Color(0x2EFFFFFF)))
            }
        }
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState())
                .padding(start = 12.dp, end = 12.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LANGUAGES.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pair.forEach { opt ->
                        val on = opt.code == current
                        val shape = RoundedCornerShape(9.dp)
                        Box(
                            Modifier.weight(1f).heightIn(min = 42.dp).clip(shape)
                                .background(if (on) Dom.AccentBg16 else Color.Transparent)
                                .border(1.dp, if (on) Color(0xA67D8CFF) else Dom.Line, shape)
                                .clickable { onPick(opt.code) }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                opt.label, color = if (on) Color.White else Dom.Text,
                                fontSize = 13.5.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
