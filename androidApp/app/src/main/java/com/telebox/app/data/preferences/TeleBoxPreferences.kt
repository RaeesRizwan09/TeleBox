package com.telebox.app.data.preferences

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.telebox.app.ui.settings.CacheLimitPreset
import com.telebox.app.ui.theme.TeleBoxThemeMode
import com.telebox.app.ui.vault.VaultLayoutMode
import com.telebox.app.ui.vault.VaultSortOrder
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private val Context.teleBoxDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "telebox_user_preferences"
)

@Immutable
data class TeleBoxUserPreferences(
    val themeMode: TeleBoxThemeMode = TeleBoxThemeMode.SYSTEM,
    val cacheLimit: CacheLimitPreset = CacheLimitPreset.GB_2,
    val isBiometricLockEnabled: Boolean = false,
    val vaultLayoutMode: VaultLayoutMode = VaultLayoutMode.GRID,
    val vaultSortOrder: VaultSortOrder = VaultSortOrder.DATE_DESC,
    val telegramApiId: String = "",
    val telegramApiHash: String = ""
)

class TeleBoxPreferencesRepository(
    private val context: Context
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CACHE_LIMIT = stringPreferencesKey("cache_limit_preset")
        val BIOMETRIC_LOCK = booleanPreferencesKey("biometric_lock_enabled")
        val VAULT_LAYOUT = stringPreferencesKey("vault_layout_mode")
        val VAULT_SORT = stringPreferencesKey("vault_sort_order")
        val TELEGRAM_API_ID = stringPreferencesKey("telegram_api_id")
        val TELEGRAM_API_HASH = stringPreferencesKey("telegram_api_hash")
    }

    val preferencesFlow: Flow<TeleBoxUserPreferences> = context.teleBoxDataStore.data
        .catch { cause ->
            if (cause is IOException) emit(emptyPreferences()) else throw cause
        }
        .map { prefs ->
            TeleBoxUserPreferences(
                themeMode = prefs[Keys.THEME_MODE].toEnumOrDefault(TeleBoxThemeMode.SYSTEM),
                cacheLimit = prefs[Keys.CACHE_LIMIT].toEnumOrDefault(CacheLimitPreset.GB_2),
                isBiometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK] ?: false,
                vaultLayoutMode = prefs[Keys.VAULT_LAYOUT].toEnumOrDefault(VaultLayoutMode.GRID),
                vaultSortOrder = prefs[Keys.VAULT_SORT].toEnumOrDefault(VaultSortOrder.DATE_DESC),
                telegramApiId = prefs[Keys.TELEGRAM_API_ID].orEmpty(),
                telegramApiHash = prefs[Keys.TELEGRAM_API_HASH].orEmpty()
            )
        }

    suspend fun setThemeMode(mode: TeleBoxThemeMode) {
        context.teleBoxDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setCacheLimit(preset: CacheLimitPreset) {
        context.teleBoxDataStore.edit { it[Keys.CACHE_LIMIT] = preset.name }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        context.teleBoxDataStore.edit { it[Keys.BIOMETRIC_LOCK] = enabled }
    }

    suspend fun setVaultLayoutMode(mode: VaultLayoutMode) {
        context.teleBoxDataStore.edit { it[Keys.VAULT_LAYOUT] = mode.name }
    }

    suspend fun setVaultSortOrder(order: VaultSortOrder) {
        context.teleBoxDataStore.edit { it[Keys.VAULT_SORT] = order.name }
    }

    suspend fun setTelegramApiCredentials(apiId: String, apiHash: String) {
        context.teleBoxDataStore.edit { prefs ->
            prefs[Keys.TELEGRAM_API_ID] = apiId.trim()
            prefs[Keys.TELEGRAM_API_HASH] = apiHash.trim()
        }
    }

    private inline fun <reified T : Enum<T>> String?.toEnumOrDefault(default: T): T {
        if (this.isNullOrBlank()) return default
        return runCatching { enumValueOf<T>(this) }.getOrDefault(default)
    }
}
