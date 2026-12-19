package com.telebox.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// ============================================================================
// Brand Primitives
// ============================================================================
val Cerulean40 = Color(0xFF0066B3)
val Cerulean80 = Color(0xFF6EC2FF)
val Cerulean90 = Color(0xFFD1E8FF)
val Cerulean20 = Color(0xFF00325A)
val Cerulean30 = Color(0xFF004A83)

val VaultMint40 = Color(0xFF0D8A62)
val VaultMint80 = Color(0xFF4ADEA8)
val VaultMint90 = Color(0xFFC5F8E2)
val VaultMint20 = Color(0xFF003826)
val VaultMint30 = Color(0xFF005239)

// ============================================================================
// Register 1A: "Vault Air" (Light Mode — Crisp Tonal Containment)
// ============================================================================
val VaultAirColorScheme = lightColorScheme(
    primary = Cerulean40,
    onPrimary = Color.White,
    primaryContainer = Cerulean90,
    onPrimaryContainer = Color(0xFF001D36),

    secondary = Color(0xFF4F6072),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD3E4F8),
    onSecondaryContainer = Color(0xFF0C1D2C),

    tertiary = VaultMint40,
    onTertiary = Color.White,
    tertiaryContainer = VaultMint90,
    onTertiaryContainer = Color(0xFF002116),

    error = Color(0xFFBA1A1A),
    onError = Color.White,
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),

    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF171C22),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF171C22),
    surfaceVariant = Color(0xFFDEE4EC),
    onSurfaceVariant = Color(0xFF424852),

    // Stepped M3 surface containers (replaces 1dp dividers & heavy drop shadows)
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF2F5FA),
    surfaceContainer = Color(0xFFEDF2F8),
    surfaceContainerHigh = Color(0xFFE2EAF3),
    surfaceContainerHighest = Color(0xFFD9E2EC),

    outline = Color(0xFF727882),
    outlineVariant = Color(0xFFC2C8D2)
)

// ============================================================================
// Register 1B: "Vault Slate" (Dark Mode — Low-Glare Deep Slate)
// ============================================================================
val VaultSlateColorScheme = darkColorScheme(
    primary = Cerulean80,
    onPrimary = Cerulean20,
    primaryContainer = Cerulean30,
    onPrimaryContainer = Cerulean90,

    secondary = Color(0xFFB7C8DC),
    onSecondary = Color(0xFF223242),
    secondaryContainer = Color(0xFF384859),
    onSecondaryContainer = Color(0xFFD3E4F8),

    tertiary = VaultMint80,
    onTertiary = VaultMint20,
    tertiaryContainer = VaultMint30,
    onTertiaryContainer = VaultMint90,

    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),

    background = Color(0xFF0F1419),
    onBackground = Color(0xFFE2E8F0),
    surface = Color(0xFF0F1419),
    onSurface = Color(0xFFE2E8F0),
    surfaceVariant = Color(0xFF28323D),
    onSurfaceVariant = Color(0xFFB8C2CE),

    surfaceContainerLowest = Color(0xFF0A0E12),
    surfaceContainerLow = Color(0xFF131A21),
    surfaceContainer = Color(0xFF171F27),
    surfaceContainerHigh = Color(0xFF212B36),
    surfaceContainerHighest = Color(0xFF2B3745),

    outline = Color(0xFF838E9B),
    outlineVariant = Color(0xFF3A4552)
)

// ============================================================================
// Register 2: "Yuma Obsidian" (Media3 Player, Lightbox & 2FA Veil)
// ============================================================================
val YumaObsidianColorScheme = darkColorScheme(
    primary = Cerulean80,
    onPrimary = Color(0xFF001D36),
    primaryContainer = Color(0xFF16324A),
    onPrimaryContainer = Color(0xFFD1E8FF),
    tertiary = VaultMint80,
    onTertiary = Color(0xFF002116),
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000),
    background = Color(0xFF05070A),
    onBackground = Color(0xFFF3F6FA),
    surface = Color(0xFF05070A),
    onSurface = Color(0xFFF3F6FA),
    surfaceContainer = Color(0x14FFFFFF),      // rgba(255,255,255,0.08) glass
    surfaceContainerHigh = Color(0x24FFFFFF),  // rgba(255,255,255,0.14) glass
    surfaceContainerHighest = Color(0x33FFFFFF),
    onSurfaceVariant = Color(0xFFB3BCC8),
    outlineVariant = Color(0x26FFFFFF)
)

// ============================================================================
// Extended Semantic Tokens (Offline Badges, Yuma Glass, MIME Tints)
// ============================================================================
@Immutable
data class TeleBoxExtendedColors(
    val cachedOfflineBadge: Color,
    val transferActiveRing: Color,
    val yumaGlassSurface: Color,
    val yumaGlassElevated: Color,
    val yumaLegacyScrimFallback: Color, // Used on Android 8-11 (API 26-30) instead of RenderEffect blur
    val mimeDocContainer: Color,
    val mimeDocGlyph: Color,
    val mimeArchiveContainer: Color,
    val mimeArchiveGlyph: Color,
    val mimeAudioContainer: Color,
    val mimeAudioGlyph: Color,
    val mimeApkContainer: Color,
    val mimeApkGlyph: Color,
    val mimeVideoContainer: Color,
    val mimeVideoGlyph: Color
)

val VaultAirExtendedColors = TeleBoxExtendedColors(
    cachedOfflineBadge = VaultMint40,
    transferActiveRing = Cerulean40,
    yumaGlassSurface = Color(0x14FFFFFF),
    yumaGlassElevated = Color(0x24FFFFFF),
    yumaLegacyScrimFallback = Color(0xE60D1218),
    mimeDocContainer = Color(0xFFE3EEF9),
    mimeDocGlyph = Color(0xFF1D5B96),
    mimeArchiveContainer = Color(0xFFFDF0D5),
    mimeArchiveGlyph = Color(0xFF9A6100),
    mimeAudioContainer = Color(0xFFEEE8FC),
    mimeAudioGlyph = Color(0xFF5D3AA8),
    mimeApkContainer = Color(0xFFDDF5EE),
    mimeApkGlyph = Color(0xFF0B7254),
    mimeVideoContainer = Color(0xFFFCE7ED),
    mimeVideoGlyph = Color(0xFFA6294E)
)

val VaultSlateExtendedColors = TeleBoxExtendedColors(
    cachedOfflineBadge = VaultMint80,
    transferActiveRing = Cerulean80,
    yumaGlassSurface = Color(0x14FFFFFF),
    yumaGlassElevated = Color(0x24FFFFFF),
    yumaLegacyScrimFallback = Color(0xE60D1218),
    mimeDocContainer = Color(0xFF192B3D),
    mimeDocGlyph = Color(0xFF8CC4FF),
    mimeArchiveContainer = Color(0xFF332712),
    mimeArchiveGlyph = Color(0xFFFFC86B),
    mimeAudioContainer = Color(0xFF281F3D),
    mimeAudioGlyph = Color(0xFFCBB2FF),
    mimeApkContainer = Color(0xFF123027),
    mimeApkGlyph = Color(0xFF63E3B6),
    mimeVideoContainer = Color(0xFF381A24),
    mimeVideoGlyph = Color(0xFFFF9DB6)
)
