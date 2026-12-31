package kr.dominionai.invite

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class LangOption(val code: String, val label: String)

/** The 39 languages offered by dominionai.kr (same order as the site's language sheet). */
val LANGUAGES: List<LangOption> = listOf(
    LangOption("ko", "한국어"),
    LangOption("en", "English"),
    LangOption("ja", "日本語"),
    LangOption("zh-TW", "繁體中文"),
    LangOption("zh-CN", "简体中文"),
    LangOption("id", "Bahasa Indonesia"),
    LangOption("vi", "Tiếng Việt"),
    LangOption("th", "ไทย"),
    LangOption("de", "Deutsch"),
    LangOption("es", "Español"),
    LangOption("ar", "العربية"),
    LangOption("hi", "हिन्दी"),
    LangOption("pt", "Português"),
    LangOption("fr", "Français"),
    LangOption("ru", "Русский"),
    LangOption("bn", "বাংলা"),
    LangOption("ur", "اردو"),
    LangOption("tr", "Türkçe"),
    LangOption("it", "Italiano"),
    LangOption("pl", "Polski"),
    LangOption("ms", "Bahasa Melayu"),
    LangOption("nl", "Nederlands"),
    LangOption("tl", "Tagalog"),
    LangOption("fa", "فارسی"),
    LangOption("uk", "Українська"),
    LangOption("uz", "Oʻzbekcha"),
    LangOption("kk", "Қазақша"),
    LangOption("sw", "Kiswahili"),
    LangOption("ha", "Hausa"),
    LangOption("am", "አማርኛ"),
    LangOption("ro", "Română"),
    LangOption("el", "Ελληνικά"),
    LangOption("cs", "Čeština"),
    LangOption("sv", "Svenska"),
    LangOption("he", "עברית"),
    LangOption("ta", "தமிழ்"),
    LangOption("te", "తెలుగు"),
    LangOption("mr", "मराठी"),
    LangOption("kn", "ಕನ್ನಡ")
)

/**
 * Dictionary state. The server dictionary (/data/lang/{code}.json) replaces the
 * built-in fallback as soon as it arrives; [t] falls back en -> ko -> literal.
 */
class I18n {
    var code by mutableStateOf("ko")
    var dict by mutableStateOf<Map<String, String>>(BUILTIN_KO)

    fun opt(key: String): String {
        val v = dict[key]?.takeIf { it.isNotBlank() }
            ?: BUILTIN_EN[key]?.takeIf { it.isNotBlank() }
            ?: BUILTIN_KO[key]?.takeIf { it.isNotBlank() }
        return v ?: ""
    }

    fun t(key: String, fallback: String? = null): String {
        val v = opt(key)
        return v.ifBlank { fallback ?: key }
    }

    fun fmt(key: String, n: Any): String = t(key).replace("{n}", n.toString())
}
