package kr.dominionai.invite

import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

const val BASE = "https://dominionai.kr"
const val SITE_KEY = "0x4AAAAAAHF9BTgIkgeYP9yI"

class ApiException(val errorCode: String, val httpCode: Int, val body: JSONObject? = null) : Exception(errorCode)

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

    private fun fullUrl(pathOrUrl: String): String =
        if (pathOrUrl.startsWith("http://") || pathOrUrl.startsWith("https://")) pathOrUrl else BASE + pathOrUrl

    private fun getText(pathOrUrl: String): String {
        val req = Request.Builder().url(fullUrl(pathOrUrl))
            .header("User-Agent", ua).header("Accept", "application/json").get().build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ApiException("http_${r.code}", r.code)
            return r.body?.string() ?: ""
        }
    }

    private fun send(method: String, path: String, json: JSONObject): JSONObject {
        val builder = Request.Builder().url(BASE + path)
            .header("User-Agent", ua).header("Accept", "application/json")
            .header("Origin", BASE).header("Referer", "$BASE/")
            .header("Sec-Fetch-Site", "same-origin")
        val body = json.toString().toRequestBody(jsonType)
        when (method) {
            "POST" -> builder.post(body)
            "DELETE" -> builder.delete(body)
            "PATCH" -> builder.patch(body)
            else -> builder.get()
        }
        client.newCall(builder.build()).execute().use { r ->
            val text = r.body?.string() ?: ""
            val obj = try { JSONObject(text) } catch (_: Exception) { JSONObject() }
            val ok = r.isSuccessful && obj.optBoolean("ok", true)
            if (!ok) {
                val err = obj.optString("error").ifBlank { "http_${r.code}" }
                throw ApiException(err, r.code, obj)
            }
            return obj
        }
    }

    /** https://dominionai.kr/data/services.json */
    fun fetchServices(): List<ServiceInfo> {
        val root = JSONObject(getText("/data/services.json"))
        val arr = root.optJSONArray("services") ?: return emptyList()
        val out = ArrayList<ServiceInfo>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val name = o.optString("n").trim()
            if (name.isEmpty()) continue
            out.add(
                ServiceInfo(
                    name = name,
                    short = o.optString("q").trim(),
                    ko = o.optString("ko").trim(),
                    zh = o.optString("zh").trim(),
                    hosts = o.optJSONArray("h").jsonStrings().map { it.lowercase() },
                    aliases = o.optJSONArray("a").jsonStrings(),
                    active = o.optInt("active_codes", 0),
                    status = o.optString("status"),
                    icon = o.optString("icon").trim().ifBlank { null }
                )
            )
        }
        return out
    }

    /** https://dominionai.kr/api/invites?limit=5&offset=0[&service=] */
    fun fetchInvites(service: String?, limit: Int = 5): InvitePage {
        val q = StringBuilder("/api/invites?limit=$limit&offset=0")
        if (!service.isNullOrBlank() && service != "all") q.append("&service=").append(URLEncoder.encode(service, "UTF-8"))
        val root = JSONObject(getText(q.toString()))
        val out = ArrayList<InviteItem>()
        val arr = root.optJSONArray("items")
        if (arr != null) for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(parseItem(o))
        }
        val counts = HashMap<String, Int>()
        val c = root.optJSONObject("counts")
        if (c != null) {
            val it = c.keys()
            while (it.hasNext()) { val k = it.next(); counts[k] = c.optInt(k, 0) }
        }
        return InvitePage(root.optInt("total", 0), root.optInt("grandTotal", 0), counts, out)
    }

    /** https://dominionai.kr/api/invites/check?service=&code= */
    fun checkDuplicate(service: String, code: String): JSONObject {
        val url = "/api/invites/check?service=" + URLEncoder.encode(service, "UTF-8") +
            "&code=" + URLEncoder.encode(code, "UTF-8")
        return JSONObject(getText(url))
    }

    /** POST /api/verify-browser { token } — Turnstile -> dmn_v verified cookie (24h).
     *  Without this cookie the list API treats the caller as a bot: 1 item instead of 5. */
    fun verifyBrowser(token: String): Boolean {
        val root = send("POST", "/api/verify-browser", JSONObject().put("token", token))
        return root.optBoolean("ok", false) && root.optBoolean("verified", true)
    }

    /** POST /api/invites */
    fun createInvite(
        service: String, code: String, remaining: Int, benefit: String, nick: String,
        delPw: String, turnstileToken: String, t0: Long
    ): CreateResult {
        val body = JSONObject()
            .put("service", service).put("code", code).put("remaining", remaining)
            .put("benefit", benefit).put("nick", nick).put("delPw", delPw)
            .put("hp", "").put("t0", t0)
        if (turnstileToken.isNotBlank()) body.put("turnstileToken", turnstileToken)
        val root = send("POST", "/api/invites", body)
        val item = root.optJSONObject("item")?.let { parseItem(it) } ?: throw ApiException("empty", 200, root)
        return CreateResult(item, root.optString("delTok"))
    }

    /** DELETE /api/invites/delete  body { password, id | code } */
    fun deleteInvite(id: String?, code: String?, password: String) {
        val body = JSONObject().put("password", password)
        if (!id.isNullOrBlank()) body.put("id", id) else body.put("code", code ?: "")
        send("DELETE", "/api/invites/delete", body)
    }

    /** POST /api/invites/use | /api/invites/report  body { id } */
    fun bumpInvite(id: String, kind: String): JSONObject =
        send("POST", "/api/invites/$kind", JSONObject().put("id", id))

    /** POST /api/copy-track  body { service } */
    fun copyTrack(service: String) {
        try { send("POST", "/api/copy-track", JSONObject().put("service", service)) } catch (_: Exception) {}
    }

    /** https://dominionai.kr/data/lang/{code}.json (zh-TW -> zh-tw, zh-CN -> zh-cn) */
    fun fetchLang(code: String): Map<String, String> {
        val o = JSONObject(getText("/data/lang/${code.lowercase()}.json"))
        val m = HashMap<String, String>()
        val it = o.keys()
        while (it.hasNext()) {
            val k = it.next()
            val v = o.optString(k)
            if (v.isNotEmpty()) m[k] = v
        }
        return m
    }

    /** Absolute URL for server paths such as /assets/og/pickle.webp */
    fun absUrl(pathOrUrl: String): String =
        if (pathOrUrl.isBlank()) "" else fullUrl(pathOrUrl)
}

private fun JSONArray?.jsonStrings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i).trim()
        if (s.isNotEmpty()) out.add(s)
    }
    return out
}
