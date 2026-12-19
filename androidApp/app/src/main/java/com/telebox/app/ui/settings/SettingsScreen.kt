package com.telebox.app.ui.settings

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CleaningServices
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Logout
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.auth.YumaSpoilerVeil
import com.telebox.app.ui.theme.TeleBoxNumericStyles
import com.telebox.app.ui.theme.TeleBoxTheme
import com.telebox.app.ui.theme.TeleBoxThemeMode
import com.telebox.app.ui.theme.VaultAirColorScheme
import com.telebox.app.ui.theme.VaultSlateColorScheme

enum class CacheLimitPreset(val label: String, val bytes: Long) {
    MB_512("512 MB", 512L * 1024L * 1024L),
    GB_2("2 GB", 2L * 1024L * 1024L * 1024L),
    GB_5("5 GB", 5L * 1024L * 1024L * 1024L),
    UNLIMITED("Unlimited", Long.MAX_VALUE)
}

@Immutable
data class SettingsAccountUiModel(
    val displayName: String,
    val username: String,                  // e.g., "@raees_dev"
    val maskedPhone: String,               // e.g., "+92 ••• ••• 4567"
    val dcLabel: String,                   // e.g., "DC 4 (Amsterdam) • grammers MTProto"
    val sessionKeyFingerprint: String,     // e.g., "SHA256: 9F4C 2A10 E8B1 7D34"
    val localSessionStatus: String = "Encrypted on-device"
)

@Immutable
data class SettingsScreenUiState(
    val account: SettingsAccountUiModel,
    val themeMode: TeleBoxThemeMode = TeleBoxThemeMode.SYSTEM,
    val isBiometricLockEnabled: Boolean = false,
    val isBiometricAvailable: Boolean = true,
    val cacheLimit: CacheLimitPreset = CacheLimitPreset.GB_2,
    val currentCacheSizeLabel: String = "0 MB",
    val appVersionLabel: String = "TeleBox v1.0.0 • Rust UniFFI + Media3"
)

@Immutable
data class SettingsScreenActions(
    val onSelectThemeMode: (TeleBoxThemeMode) -> Unit,
    val onToggleBiometricLock: (Boolean) -> Unit,
    val onSelectCacheLimit: (CacheLimitPreset) -> Unit,
    val onClearCache: () -> Unit,
    val onSignOut: () -> Unit
)

@Composable
fun SettingsScreen(
    state: SettingsScreenUiState,
    actions: SettingsScreenActions,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var showSignOutDialog by rememberSaveable { mutableStateOf(false) }

    if (showSignOutDialog) {
        AlertDialog(
            onDismissRequest = { showSignOutDialog = false },
            icon = { Icon(imageVector = Icons.Outlined.Logout, contentDescription = null) },
            title = { Text("Sign out of TeleBox?") },
            text = {
                Text(
                    "Your local MTProto session key will be wiped from this device. " +
                        "Your files inside Telegram remain untouched."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showSignOutDialog = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        actions.onSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Sign out")
                }
            },
            dismissButton = {
                TextButton(onClick = { showSignOutDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 96.dp
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        item(key = "settings_header") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
        }

        // 1. Connected Telegram Account
        item(key = "account_card") {
            AccountIdentityCard(
                account = state.account,
                onRequestSignOut = { showSignOutDialog = true }
            )
        }

        // 2. Dual-Register Theme Switcher
        item(key = "theme_switcher_card") {
            ThemeSelectorCard(
                selectedMode = state.themeMode,
                onSelectMode = { mode ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    actions.onSelectThemeMode(mode)
                }
            )
        }

        // 3. Security & YumaSpoilerVeil MTProto Session Card
        item(key = "security_session_card") {
            SecurityAndSessionCard(
                account = state.account,
                isBiometricEnabled = state.isBiometricLockEnabled,
                isBiometricAvailable = state.isBiometricAvailable,
                onToggleBiometric = { enabled ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    actions.onToggleBiometricLock(enabled)
                }
            )
        }

        // 4. Local Cache & Quota Controls
        item(key = "cache_controls_card") {
            StorageAndCacheCard(
                currentCacheSizeLabel = state.currentCacheSizeLabel,
                selectedLimit = state.cacheLimit,
                onSelectLimit = { preset ->
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    actions.onSelectCacheLimit(preset)
                },
                onClearCache = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    actions.onClearCache()
                }
            )
        }

        // 5. Engine & Version Footer
        item(key = "about_footer") {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = state.appVersionLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun AccountIdentityCard(
    account: SettingsAccountUiModel,
    onRequestSignOut: () -> Unit
) {
    val extended = TeleBoxTheme.extendedColors
    val initial = account.displayName.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "T"

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = initial,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${account.username} • ${account.maskedPhone}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.VerifiedUser,
                            contentDescription = null,
                            tint = extended.cachedOfflineBadge,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "MTProto Direct",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }

                TextButton(
                    onClick = onRequestSignOut,
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sign out")
                }
            }
        }
    }
}

@Composable
private fun ThemeSelectorCard(
    selectedMode: TeleBoxThemeMode,
    onSelectMode: (TeleBoxThemeMode) -> Unit
) {
    val supportsDynamicColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.Palette,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Column {
                    Text(
                        text = "Vault Appearance",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Media player always uses Yuma Obsidian dark glass.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // 2x2 swatch grid
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThemeOptionTile(
                        title = "Vault Air",
                        subtitle = "Crisp light",
                        canvasColor = VaultAirColorScheme.background,
                        surfaceColor = VaultAirColorScheme.surfaceContainerHigh,
                        accentColor = VaultAirColorScheme.primary,
                        selected = selectedMode == TeleBoxThemeMode.VAULT_AIR,
                        enabled = true,
                        onClick = { onSelectMode(TeleBoxThemeMode.VAULT_AIR) },
                        modifier = Modifier.weight(1f)
                    )
                    ThemeOptionTile(
                        title = "Vault Slate",
                        subtitle = "Low-glare dark",
                        canvasColor = VaultSlateColorScheme.background,
                        surfaceColor = VaultSlateColorScheme.surfaceContainerHigh,
                        accentColor = VaultSlateColorScheme.primary,
                        selected = selectedMode == TeleBoxThemeMode.VAULT_SLATE,
                        enabled = true,
                        onClick = { onSelectMode(TeleBoxThemeMode.VAULT_SLATE) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    ThemeOptionTile(
                        title = "Dynamic Monet",
                        subtitle = if (supportsDynamicColor) "Wallpaper tint" else "Android 12+ only",
                        canvasColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        surfaceColor = MaterialTheme.colorScheme.secondaryContainer,
                        accentColor = MaterialTheme.colorScheme.tertiary,
                        selected = selectedMode == TeleBoxThemeMode.DYNAMIC,
                        enabled = supportsDynamicColor,
                        onClick = { onSelectMode(TeleBoxThemeMode.DYNAMIC) },
                        modifier = Modifier.weight(1f)
                    )
                    ThemeOptionTile(
                        title = "Follow System",
                        subtitle = "Air / Slate auto",
                        canvasColor = VaultAirColorScheme.background,
                        surfaceColor = VaultSlateColorScheme.surfaceContainerHigh,
                        accentColor = VaultAirColorScheme.primary,
                        selected = selectedMode == TeleBoxThemeMode.SYSTEM,
                        enabled = true,
                        onClick = { onSelectMode(TeleBoxThemeMode.SYSTEM) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ThemeOptionTile(
    title: String,
    subtitle: String,
    canvasColor: Color,
    surfaceColor: Color,
    accentColor: Color,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cornerRadius by animateDpAsState(
        targetValue = if (selected) 22.dp else 16.dp,
        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
        label = "theme_tile_corner"
    )
    val containerColor by animateColorAsState(
        targetValue = if (selected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "theme_tile_container"
    )

    val tileShape = RoundedCornerShape(cornerRadius)

    Surface(
        shape = tileShape,
        color = containerColor,
        border = if (selected) BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary) else null,
        modifier = modifier
            .alpha(if (enabled) 1f else 0.48f)
            .clip(tileShape)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                // Mini palette preview dots
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    SwatchDot(color = canvasColor)
                    SwatchDot(color = surfaceColor)
                    SwatchDot(color = accentColor)
                }

                if (selected) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SwatchDot(color: Color) {
    Box(
        modifier = Modifier
            .size(16.dp)
            .background(color, CircleShape)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
    )
}

@Composable
private fun SecurityAndSessionCard(
    account: SettingsAccountUiModel,
    isBiometricEnabled: Boolean,
    isBiometricAvailable: Boolean,
    onToggleBiometric: (Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            // Biometric App Lock row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Outlined.Fingerprint,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Biometric Vault Lock",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isBiometricAvailable) {
                            "Require fingerprint or face unlock when opening TeleBox"
                        } else {
                            "Biometric hardware not enrolled on this device"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = isBiometricEnabled,
                    onCheckedChange = onToggleBiometric,
                    enabled = isBiometricAvailable
                )
            }

            // Sensitive MTProto Session details guarded by YumaSpoilerVeil
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Local Rust MTProto Session",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                YumaSpoilerVeil(
                    hiddenLabel = "Tap to inspect DC & session fingerprint",
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = account.dcLabel,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = account.sessionKeyFingerprint,
                            style = TeleBoxNumericStyles.transferThroughput,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Keystore: ${account.localSessionStatus}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageAndCacheCard(
    currentCacheSizeLabel: String,
    selectedLimit: CacheLimitPreset,
    onSelectLimit: (CacheLimitPreset) -> Unit,
    onClearCache: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Local Cache Limit",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Currently using $currentCacheSizeLabel",
                            style = TeleBoxNumericStyles.transferThroughput,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                FilledTonalButton(
                    onClick = onClearCache,
                    shape = CircleShape
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CleaningServices,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Clear")
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(
                    items = CacheLimitPreset.entries,
                    key = { it.name }
                ) { preset ->
                    FilterChip(
                        selected = preset == selectedLimit,
                        onClick = { onSelectLimit(preset) },
                        label = {
                            Text(
                                text = preset.label,
                                style = TeleBoxNumericStyles.transferThroughput
                            )
                        },
                        shape = CircleShape
                    )
                }
            }
        }
    }
}
