package kr.dominionai.invite

import org.json.JSONObject

/**
 * One service entry from https://dominionai.kr/data/services.json.
 * Nothing about services is hard-coded in the app: the list, hosts, aliases,
 * short/localized names and counts all come from the server file, so a new
 * service shows up in the tabs and in auto-detection without an app update.
 */
data class ServiceInfo(
    val name: String,      // "n"  canonical name
    val short: String,     // "q"  short name (used outside ko / zh)
    val ko: String,        // "ko" Korean label
    val zh: String,        // "zh" Chinese label (optional)
    val hosts: List<String>,   // "h" hosts used for link auto-detection + favicon
    val aliases: List<String>, // "a" names used for text auto-detection
    val active: Int,       // "active_codes"
    val status: String,    // "status"
    val icon: String? = null // "icon" official icon URL (web SSOT /assets/svc-icons/<slug>.<ext> · null when absent)
)

data class OgInfo(val title: String, val image: String, val host: String)

data class InviteItem(
    val id: String,
    val service: String,
    val code: String,
    val benefit: String,
    val nick: String,
    val remaining: Int?,
    val uses: Int,
    val reportsX: Int,
    val reportsG: Int,
    val ts: String,
    val og: OgInfo?,
    val xt: Long,
    val expAt: Long
)

data class InvitePage(
    val total: Int,
    val grandTotal: Int,
    val counts: Map<String, Int>,
    val items: List<InviteItem>
)

data class CreateResult(val item: InviteItem, val delTok: String)

fun parseItem(o: JSONObject): InviteItem {
    val ogObj = o.optJSONObject("og")
    val og = if (ogObj != null && ogObj.optString("t").isNotBlank()) {
        OgInfo(ogObj.optString("t"), ogObj.optString("i"), ogObj.optString("d"))
    } else null
    return InviteItem(
        id = o.optString("id"),
        service = o.optString("s"),
        code = o.optString("c"),
        benefit = o.optString("b"),
        nick = o.optString("n"),
        remaining = if (o.has("r") && !o.isNull("r")) o.optInt("r") else null,
        uses = o.optInt("u", 0),
        reportsX = o.optInt("x", 0),
        reportsG = o.optInt("g", 0),
        ts = o.optString("t"),
        og = og,
        xt = o.optLong("xt", 0L),
        expAt = o.optLong("expAt", 0L)
    )
}

/** Merge a partial item returned by /api/invites/use|report into an existing row. */
fun mergeItem(old: InviteItem, o: JSONObject): InviteItem {
    val ogObj = o.optJSONObject("og")
    return old.copy(
        service = o.optString("s").ifBlank { old.service },
        code = o.optString("c").ifBlank { old.code },
        benefit = if (o.has("b")) o.optString("b") else old.benefit,
        nick = if (o.has("n")) o.optString("n") else old.nick,
        remaining = if (o.has("r") && !o.isNull("r")) o.optInt("r") else old.remaining,
        uses = if (o.has("u")) o.optInt("u", old.uses) else old.uses,
        reportsX = if (o.has("x")) o.optInt("x", old.reportsX) else old.reportsX,
        reportsG = if (o.has("g")) o.optInt("g", old.reportsG) else old.reportsG,
        ts = o.optString("t").ifBlank { old.ts },
        og = if (ogObj != null && ogObj.optString("t").isNotBlank()) {
            OgInfo(ogObj.optString("t"), ogObj.optString("i"), ogObj.optString("d"))
        } else old.og,
        xt = if (o.has("xt")) o.optLong("xt", 0L) else old.xt,
        expAt = if (o.has("expAt")) o.optLong("expAt", 0L) else old.expAt
    )
}

/** Same label rule as the website: ko -> "ko", zh* -> "zh" then "q", else "q" then "n". */
fun svcLabel(sv: ServiceInfo, langCode: String): String = when {
    langCode == "ko" -> sv.ko.ifBlank { sv.name }
    langCode.startsWith("zh") -> sv.zh.ifBlank { sv.short.ifBlank { sv.name } }
    else -> sv.short.ifBlank { sv.name }
}

fun svcLabelForName(name: String, services: List<ServiceInfo>, langCode: String): String {
    val sv = services.firstOrNull { it.name.equals(name, ignoreCase = true) }
    return if (sv != null) svcLabel(sv, langCode) else name
}
