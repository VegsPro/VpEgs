package com.vpegs.ms.ui.theme

import androidx.compose.ui.graphics.Color

// Mutable theme tokens (updated by applyPalette)
var GlassBg = Color(0xFF020617)
var GlassSurface = Color(0xCC0F172A)
var GlassSurfaceHigh = Color(0xE61E293B)
var GlassBorder = Color(0x33FFFFFF)
var GlassPrimary = Color(0xFF38BDF8)
var GlassPrimarySoft = Color(0x3338BDF8)
var GlassAccent = Color(0xFF22D3EE)
var GlassText = Color(0xFFF1F5F9)
var GlassTextMuted = Color(0xFF94A3B8)
var GlassDanger = Color(0xFFF87171)
var GlassWarning = Color(0xFFFBBF24)
var GlassSuccess = Color(0xFF4ADE80)
var GlassIsLight = false

/** Premium themes for VpEgs 2.0 */
enum class AppThemeId(val title: String) {
    MIDNIGHT_BLUE("Midnight Blue"),
    PURE_BLACK("Pure Black"),
    ARCTIC_BLUE("Arctic Blue"),
    DEEP_PURPLE("Deep Purple"),
    GRAPHITE("Graphite"),
    DARK_GREEN("Forest"),
    LIGHT_BLUE("Arctic Light"),
    LIGHT_GRAY("Pearl");
}

data class ThemePalette(
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val border: Color,
    val primary: Color,
    val primarySoft: Color,
    val accent: Color,
    val text: Color,
    val textMuted: Color,
    val isLight: Boolean
)

fun paletteFor(id: AppThemeId): ThemePalette = when (id) {
    AppThemeId.MIDNIGHT_BLUE -> ThemePalette(
        Color(0xFF030712), Color(0xD90B1220), Color(0xE6111B2E), Color(0x28A5C4E8),
        Color(0xFF38BDF8), Color(0x4038BDF8), Color(0xFF22D3EE),
        Color(0xFFF1F5F9), Color(0xFF8BA3C7), false
    )
    AppThemeId.PURE_BLACK -> ThemePalette(
        Color(0xFF000000), Color(0xE6121212), Color(0xF01C1C1C), Color(0x22FFFFFF),
        Color(0xFF60A5FA), Color(0x3360A5FA), Color(0xFF93C5FD),
        Color(0xFFF5F5F5), Color(0xFFA3A3A3), false
    )
    AppThemeId.ARCTIC_BLUE -> ThemePalette(
        Color(0xFF0A1628), Color(0xD9122840), Color(0xE61A3554), Color(0x3370B0E0),
        Color(0xFF7DD3FC), Color(0x407DD3FC), Color(0xFFBAE6FD),
        Color(0xFFF0F9FF), Color(0xFF9CB4CC), false
    )
    AppThemeId.DEEP_PURPLE -> ThemePalette(
        Color(0xFF0A0612), Color(0xD9180F28), Color(0xE6281A40), Color(0x33C4B5FD),
        Color(0xFFA78BFA), Color(0x40A78BFA), Color(0xFFC4B5FD),
        Color(0xFFF5F3FF), Color(0xFFA89CC8), false
    )
    AppThemeId.GRAPHITE -> ThemePalette(
        Color(0xFF0C0E12), Color(0xD91A1D24), Color(0xE6282C36), Color(0x28E2E8F0),
        Color(0xFF94A3B8), Color(0x4094A3B8), Color(0xFFCBD5E1),
        Color(0xFFF8FAFC), Color(0xFF94A3B8), false
    )
    AppThemeId.DARK_GREEN -> ThemePalette(
        Color(0xFF03120A), Color(0xCC0C1F16), Color(0xE6143324), Color(0x3334D399),
        Color(0xFF34D399), Color(0x3334D399), Color(0xFF6EE7B7),
        Color(0xFFECFDF5), Color(0xFF8BA89A), false
    )
    AppThemeId.LIGHT_BLUE -> ThemePalette(
        Color(0xFFF0F9FF), Color(0xF0FFFFFF), Color(0xFFF1F5F9), Color(0x18000000),
        Color(0xFF0284C7), Color(0x330284C7), Color(0xFF0EA5E9),
        Color(0xFF0F172A), Color(0xFF64748B), true
    )
    AppThemeId.LIGHT_GRAY -> ThemePalette(
        Color(0xFFF8FAFC), Color(0xF0FFFFFF), Color(0xFFF1F5F9), Color(0x18000000),
        Color(0xFF475569), Color(0x33475569), Color(0xFF64748B),
        Color(0xFF0F172A), Color(0xFF64748B), true
    )
}

fun applyPalette(p: ThemePalette) {
    GlassBg = p.bg
    GlassSurface = p.surface
    GlassSurfaceHigh = p.surfaceHigh
    GlassBorder = p.border
    GlassPrimary = p.primary
    GlassPrimarySoft = p.primarySoft
    GlassAccent = p.accent
    GlassText = p.text
    GlassTextMuted = p.textMuted
    GlassIsLight = p.isLight
}

/** Migrate old theme ids stored in prefs. */
fun migrateThemeId(raw: String): AppThemeId = when (raw) {
    "DARK_BLUE" -> AppThemeId.MIDNIGHT_BLUE
    "DARK_PURPLE" -> AppThemeId.DEEP_PURPLE
    "DARK_ORANGE" -> AppThemeId.GRAPHITE
    "LIGHT_PURPLE" -> AppThemeId.LIGHT_BLUE
    else -> try { AppThemeId.valueOf(raw) } catch (_: Exception) { AppThemeId.MIDNIGHT_BLUE }
}
