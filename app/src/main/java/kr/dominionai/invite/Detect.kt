package kr.dominionai.invite

/**
 * Service auto-detection driven ONLY by https://dominionai.kr/data/services.json
 * (each service's "h" hosts and "a" aliases + its names). No service list is
 * hard-coded here, so a service added on the server is detected immediately.
 */
private val URL_RE = Regex(
    """https?://[^\s<>"'`]+|(?:[a-z0-9-]+\.)+[a-z]{2,12}(?::\d+)?(?:[/?#][^\s<>"'`]*)?""",
    RegexOption.IGNORE_CASE
)
private val TOKEN_RE = Regex("""[\p{L}\p{N}][\p{L}\p{N}_-]*""")
private val LINK_RE = Regex(
    """^(?:https?://|(?:[a-z0-9-]+\.)+[a-z]{2,12}(?::\d+)?[/?#])""",
    RegexOption.IGNORE_CASE
)
private val KEYWORD_CODE_RE = Regex(
    """(?:초대\s*코드|초대\s*링크|코드|code|invite(?:\s*code)?|link)\s*[:：=\-]?\s*([A-Za-z0-9][A-Za-z0-9_\-./:?=&]{3,120})""",
    RegexOption.IGNORE_CASE
)
private val HOST_RE = Regex("""^[a-zA-Z][a-zA-Z0-9+.\-]*://([^/?#\s]+)""")
private const val TRIM_CHARS = "),.;:!?'\"]}>\u3002\uff0c"

/** Same notion of "invite link" as the website (scheme URL or bare host/path). */
fun isLinkText(v: String): Boolean = LINK_RE.containsMatchIn(v.trim())

fun hostOfLink(raw: String): String {
    val s = raw.trim()
    if (s.isEmpty()) return ""
    val withScheme = if (s.startsWith("http://", true) || s.startsWith("https://", true)) s else "https://$s"
    val m = HOST_RE.find(withScheme) ?: return ""
    val authority = m.groupValues[1].substringAfterLast('@')
    return authority.substringBefore(':').lowercase().removePrefix("www.")
}

fun findUrlIn(text: String): String? =
    URL_RE.find(text)?.value?.trimEnd(*TRIM_CHARS.toCharArray())?.takeIf { it.isNotBlank() }

/** Detect the service name (services.json "n") from a pasted code, link or sentence. */
fun detectService(raw: String, services: List<ServiceInfo>): String? {
    val txt = raw.replace(Regex("\\s+"), " ").trim()
    if (txt.isEmpty() || services.isEmpty()) return null

    // 1) host match against services.json "h"
    val url = findUrlIn(txt)
    val host = if (url != null) hostOfLink(url) else ""
    if (host.isNotEmpty()) {
        var bestHost = ""
        var bestSvc: String? = null
        for (sv in services) for (h in sv.hosts) {
            if (h.isNotEmpty() && (host == h || host.endsWith("." + h)) && h.length > bestHost.length) {
                bestHost = h
                bestSvc = sv.name
            }
        }
        if (bestSvc != null) return bestSvc
    }

    // 2) name / alias token match against services.json "a", "n", "q", "ko", "zh"
    val low = txt.lowercase()
    val tokens = TOKEN_RE.findAll(low).map { it.value }.toList()
    var best: String? = null
    var bestLen = 0
    for (sv in services) {
        val cands = ArrayList<String>()
        cands.addAll(sv.aliases)
        cands.add(sv.name)
        cands.add(sv.short)
        cands.add(sv.ko)
        cands.add(sv.zh)
        for (c in cands) {
            val cl = c.trim().lowercase()
            if (cl.length < 2) continue
            val hit = if (cl.contains(" ")) low.contains(cl) else tokens.contains(cl)
            if (hit && cl.length > bestLen) {
                best = sv.name
                bestLen = cl.length
            }
        }
    }
    return best
}

/** Normalize the pasted text into the code/link that is sent to the server. */
fun extractCode(raw: String): String {
    val txt = raw.replace(Regex("\\s+"), " ").trim()
    if (txt.isEmpty()) return ""
    val url = findUrlIn(txt)
    if (url != null) return url
    val kw = KEYWORD_CODE_RE.find(txt)
    if (kw != null) {
        val c = kw.groupValues[1].trimEnd(*TRIM_CHARS.toCharArray())
        if (c.isNotBlank()) return c
    }
    return txt
}
