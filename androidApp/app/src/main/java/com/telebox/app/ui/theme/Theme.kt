package com.telebox.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

enum class TeleBoxThemeMode {
    SYSTEM,
    VAULT_AIR,
    VAULT_SLATE,
    DYNAMIC
}

val TeleBoxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),       // File & folder tiles
    large = RoundedCornerShape(24.dp),        // Bottom sheets, hero cards, selected tile morph
    extraLarge = RoundedCornerShape(28.dp)
)

val LocalTeleBoxColors = staticCompositionLocalOf { VaultAirExtendedColors }

object TeleBoxTheme {
    val extendedColors: TeleBoxExtendedColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTeleBoxColors.current

    /**
     * Backwards-compatible semantic bridge used by existing TeleBox screens.
     * Every value now resolves from the active Vault Air / Vault Slate / Yuma
     * Obsidian scheme so legacy call sites automatically pick up the new palette.
     */
    val colors: TeleBoxBridgeColors
        @Composable
        @ReadOnlyComposable
        get() = LocalTeleBoxBridgeColors.current
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TeleBoxTheme(
    themeMode: TeleBoxThemeMode = TeleBoxThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        TeleBoxThemeMode.VAULT_AIR -> false
        TeleBoxThemeMode.VAULT_SLATE -> true
        TeleBoxThemeMode.SYSTEM, TeleBoxThemeMode.DYNAMIC -> systemDark
    }

    val context = LocalContext.current
    val colorScheme = when {
        themeMode == TeleBoxThemeMode.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> VaultSlateColorScheme
        else -> VaultAirColorScheme
    }

    val extended = if (useDark) VaultSlateExtendedColors else VaultAirExtendedColors
    val bridge = remember(colorScheme, extended, useDark) {
        teleBoxBridgeColors(colorScheme, extended, useDark)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !useDark
                isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(
        LocalTeleBoxColors provides extended,
        LocalTeleBoxBridgeColors provides bridge
    ) {
        MaterialExpressiveTheme(
            colorScheme = colorScheme,
            typography = TeleBoxTypography,
            shapes = TeleBoxShapes,
            motionScheme = MotionScheme.expressive(),
            content = content
        )
    }
}

/**
 * Scoped wrapper for the Media3 video/audio player, full-screen image lightbox,
 * and sensitive 2FA spoiler overlays. Always dark + obsidian glass tokens.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun YumaObsidianTheme(
    content: @Composable () -> Unit
) {
    val bridge = remember { teleBoxBridgeColors(YumaObsidianColorScheme, VaultSlateExtendedColors, true) }
    CompositionLocalProvider(
        LocalTeleBoxColors provides VaultSlateExtendedColors,
        LocalTeleBoxBridgeColors provides bridge
    ) {
        MaterialExpressiveTheme(
            colorScheme = YumaObsidianColorScheme,
            typography = TeleBoxTypography,
            shapes = TeleBoxShapes,
            motionScheme = MotionScheme.expressive(),
            content = content
        )
    }
}

// ============================================================================
// Legacy bridge — keeps existing screens compiling while inheriting new tokens
// ============================================================================

@Immutable
data class TeleBoxBridgeColors(
    val bg: Color,
    val surface: Color,
    val primary: Color,
    val secondary: Color,
    val text: Color,
    val subtext: Color,
    val border: Color,
    val hover: Color,
    val glass: Color,
    val authGlass: Color,
    val glassInput: Color,
    val authGradient: Brush,
    val danger: Color,
    val dangerSoft: Color,
    val success: Color,
    val warning: Color,
    val info: Color,
    val onPrimary: Color,
    val overlayScrim: Color,
    val confirmSurface: Color,
    val brand: Color,
    val fileImage: Color,
    val fileVideo: Color,
    val fileAudio: Color,
    val filePdf: Color,
    val fileDocument: Color,
    val fileText: Color,
    val fileSpreadsheet: Color,
    val filePresentation: Color,
    val fileArchive: Color,
    val fileCode: Color,
    val fileFolder: Color,
    val fileGeneric: Color
)

private fun teleBoxBridgeColors(
    scheme: ColorScheme,
    extended: TeleBoxExtendedColors,
    dark: Boolean
): TeleBoxBridgeColors = TeleBoxBridgeColors(
    bg = scheme.background,
    surface = if (dark) scheme.surfaceContainerHigh else scheme.surfaceContainerLowest,
    primary = scheme.primary,
    secondary = scheme.secondary,
    text = scheme.onSurface,
    subtext = scheme.onSurfaceVariant,
    border = scheme.outlineVariant,
    hover = scheme.surfaceContainerHighest,
    glass = scheme.surfaceContainer.copy(alpha = 0.92f),
    authGlass = scheme.surfaceContainer.copy(alpha = if (dark) 0.88f else 0.90f),
    glassInput = scheme.surfaceContainerLowest.copy(alpha = if (dark) 0.78f else 0.86f),
    authGradient = Brush.linearGradient(listOf(scheme.primaryContainer, scheme.background)),
    danger = scheme.error,
    dangerSoft = scheme.error.copy(alpha = if (dark) 0.16f else 0.12f),
    success = extended.cachedOfflineBadge,
    warning = if (dark) Color(0xFFFFC86B) else Color(0xFFC47B16),
    info = scheme.primary,
    onPrimary = scheme.onPrimary,
    overlayScrim = if (dark) Color(0x99000000) else Color(0xB3000000),
    confirmSurface = scheme.surfaceContainerHigh,
    brand = scheme.primary,
    fileImage = if (dark) Color(0xFFFFB1C8) else Color(0xFFB3245C),
    fileVideo = extended.mimeVideoGlyph,
    fileAudio = extended.mimeAudioGlyph,
    filePdf = if (dark) Color(0xFFFF8A8A) else Color(0xFFB3261E),
    fileDocument = extended.mimeDocGlyph,
    fileText = if (dark) Color(0xFFB8C2CE) else Color(0xFF4F6072),
    fileSpreadsheet = extended.mimeApkGlyph,
    filePresentation = if (dark) Color(0xFFFFB77C) else Color(0xFFB25E00),
    fileArchive = extended.mimeArchiveGlyph,
    fileCode = if (dark) Color(0xFFB7C4FF) else Color(0xFF465AA8),
    fileFolder = if (dark) Color(0xFF8CC4FF) else Cerulean40,
    fileGeneric = if (dark) Color(0xFFB8C2CE) else Color(0xFF4F6072)
)

private val LocalTeleBoxBridgeColors = staticCompositionLocalOf {
    teleBoxBridgeColors(VaultAirColorScheme, VaultAirExtendedColors, false)
}

private fun Context.findActivity(): Activity? {
    var current: Context? = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
