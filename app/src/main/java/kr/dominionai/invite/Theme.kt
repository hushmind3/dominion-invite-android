package kr.dominionai.invite

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color

// Palette copied 1:1 from dominionai.kr v492 /styles.css :root and
// /assets/board.css (01-header-cards, 02-panels-forms, 03-mobile).
object Dom {
    val Bg = Color(0xFF0A0B0E)            // --bg
    val BgSoft = Color(0xFF0F1116)        // --bg-soft
    val Panel = Color(0xFF12151B)         // --panel
    val Panel2 = Color(0xFF161A21)        // --panel-2
    val Line = Color(0xFF232833)          // --line
    val LineSoft = Color(0xFF1A1E26)      // --line-soft
    val Text = Color(0xFFE8EAF0)          // --text
    val Muted = Color(0xFF9AA1AF)         // --muted
    val Dim = Color(0xFF6F7684)           // --dim
    val Accent = Color(0xFF7D8CFF)        // --accent
    val AccentSoft = Color(0x1F7D8CFF)    // rgba(125,140,255,.12)
    val AccentBg16 = Color(0x297D8CFF)    // rgba(125,140,255,.16) selected tab / lang option
    val AccentBg30 = Color(0x4D7D8CFF)    // rgba(125,140,255,.30) selected tab count
    val AccentBorder60 = Color(0x997D8CFF)
    val AccentBorder45 = Color(0x737D8CFF)
    val HeroSub = Color(0xFF8F98B8)       // .ib-hero-sub
    val ChipTxt = Color(0xFFCFD5FF)       // .svc / .tab .c
    val Benefit = Color(0xFFB9C0CF)       // .benefit
    val OkTxt = Color(0xFF9EF0B4)         // .cp.ok
    val OkBorder = Color(0x734BF08A)      // rgba(120,240,150,.45)
    val OkBg = Color(0x1A3CC86E)          // rgba(60,200,110,.1)
    val Warn = Color(0xFFF4C56A)          // .dup-note.warn
    val RedTxt = Color(0xFFFFB3B3)        // .reg-del-toggle
    val RedBorder = Color(0x59FF7878)     // rgba(255,120,120,.35)
    val RedBorderStrong = Color(0x8CFF7878) // rgba(255,120,120,.55)
    val RedBg = Color(0x29DC2626)         // rgba(220,38,38,.16)
    val RepxBg = Color(0xFFDC2626)        // .chip2.repx
    val RepxBorder = Color(0xFFFF6B6B)
    val GoneTxt = Color(0xFFFF9B9B)       // .chip2.gone
    val PrimaryBtn = Color(0xFFE9EBF5)    // .submit background
    val PrimaryBtnTxt = Color(0xFF0A0B0E) // .submit color
    val White = Color(0xFFFFFFFF)
    val White10 = Color(0x1AFFFFFF)
    val White07 = Color(0x12FFFFFF)
    val White035 = Color(0x09FFFFFF)
    val White06 = Color(0x0FFFFFFF)
    val White13 = Color(0x21FFFFFF)
    val Black = Color(0xFF000000)
}

val DominionColors = darkColorScheme(
    primary = Dom.Accent,
    onPrimary = Dom.Black,
    background = Dom.Bg,
    onBackground = Dom.Text,
    surface = Dom.Panel,
    onSurface = Dom.Text,
    surfaceVariant = Dom.Panel2,
    onSurfaceVariant = Dom.Muted,
    outline = Dom.Line
)
