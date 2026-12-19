package com.telebox.app.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationDrawerItemDefaults
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteDefaults
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.telebox.app.ui.components.ActiveTransferPill
import com.telebox.app.ui.components.TransferPillState
import com.telebox.app.ui.theme.TeleBoxNumericStyles

enum class TeleBoxDestination(
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    VAULT("Vault", Icons.Rounded.Folder, Icons.Outlined.Folder),
    MEDIA("Media", Icons.Rounded.PhotoLibrary, Icons.Outlined.PhotoLibrary),
    TRANSFERS("Transfers", Icons.Rounded.SwapVert, Icons.Outlined.SwapVert),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings)
}

@Composable
fun TeleBoxAppShell(
    currentDestination: TeleBoxDestination,
    onDestinationSelected: (TeleBoxDestination) -> Unit,
    transferPillState: TransferPillState,
    isSelectionActive: Boolean,
    onTogglePauseAllTransfers: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable (TeleBoxDestination) -> Unit
) {
    val itemColors = NavigationSuiteDefaults.itemColors(
        navigationBarItemColors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onSurface,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        navigationRailItemColors = NavigationRailItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onSurface,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
        ),
        navigationDrawerItemColors = NavigationDrawerItemDefaults.colors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
            selectedTextColor = MaterialTheme.colorScheme.onPrimaryContainer
        )
    )

    val suiteColors = NavigationSuiteDefaults.colors(
        navigationBarContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        navigationRailContainerColor = MaterialTheme.colorScheme.surfaceContainer,
        navigationDrawerContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
    )

    NavigationSuiteScaffold(
        modifier = modifier.fillMaxSize(),
        navigationSuiteColors = suiteColors,
        navigationSuiteItems = {
            TeleBoxDestination.entries.forEach { destination ->
                val isSelected = destination == currentDestination
                val showTransferBadge =
                    destination == TeleBoxDestination.TRANSFERS && transferPillState.activeCount > 0

                item(
                    selected = isSelected,
                    onClick = { onDestinationSelected(destination) },
                    colors = itemColors,
                    icon = {
                        Icon(
                            imageVector = if (isSelected) destination.selectedIcon else destination.unselectedIcon,
                            contentDescription = destination.label
                        )
                    },
                    label = {
                        Text(
                            text = destination.label,
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    badge = if (showTransferBadge) {
                        {
                            Badge(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ) {
                                Text(
                                    text = transferPillState.activeCount.toString(),
                                    style = TeleBoxNumericStyles.transferThroughput
                                )
                            }
                        }
                    } else {
                        null
                    }
                )
            }
        }
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            content(currentDestination)

            // Dock the live Rust transfer pill only when browsing other tabs without multi-select open
            val showDockedPill = transferPillState.isVisible &&
                currentDestination != TeleBoxDestination.TRANSFERS &&
                !isSelectionActive

            ActiveTransferPill(
                state = if (showDockedPill) transferPillState else TransferPillState(),
                onOpenTransfers = { onDestinationSelected(TeleBoxDestination.TRANSFERS) },
                onTogglePauseAll = onTogglePauseAllTransfers,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 12.dp)
            )
        }
    }
}
