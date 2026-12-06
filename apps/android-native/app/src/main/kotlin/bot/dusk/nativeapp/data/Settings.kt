package bot.dusk.nativeapp.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class Preset(val label: String) { Amoled("AMOLED Pixel"), Tonal("Tonal Expressive"), Ink("Quiet Ink") }

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark"), Black("Black") }

data class Appearance(
    val preset: Preset = Preset.Amoled,
    val mode: ThemeMode = ThemeMode.Black,
    val materialYou: Boolean = true,
    val skin: String? = null,
    val textScale: Float = 1f,
    val haptics: Boolean = true,
    val reducedMotion: Boolean = false,
) {
    /** Black belongs to AMOLED Pixel and System to the other presets; a Light or Dark the person picked stays. */
    fun modeFor(next: Preset): ThemeMode = when {
        next == Preset.Amoled && mode == ThemeMode.System -> ThemeMode.Black
        next != Preset.Amoled && mode == ThemeMode.Black -> ThemeMode.System
        else -> mode
    }
}

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

/** Appearance and drafts. Only keys the user sets are written, so a new version's defaults never overwrite a choice. */
class Settings(private val context: Context) {
    private object K {
        val preset = stringPreferencesKey("appearance.preset")
        val mode = stringPreferencesKey("appearance.mode")
        val materialYou = booleanPreferencesKey("appearance.materialYou")
        val skin = stringPreferencesKey("appearance.skin")
        val textScale = floatPreferencesKey("appearance.textScale")
        val haptics = booleanPreferencesKey("appearance.haptics")
        val reducedMotion = booleanPreferencesKey("appearance.reducedMotion")
        val notifyAsked = booleanPreferencesKey("notifications.asked")
        fun draft(thread: String) = stringPreferencesKey("draft.$thread")
    }

    val appearance: Flow<Appearance> = context.store.data.map { p ->
        val defaults = Appearance()
        Appearance(
            preset = p[K.preset]?.let { v -> Preset.entries.firstOrNull { it.name == v } } ?: defaults.preset,
            mode = p[K.mode]?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } } ?: defaults.mode,
            materialYou = p[K.materialYou] ?: defaults.materialYou,
            skin = p[K.skin]?.takeIf { it.isNotEmpty() },
            textScale = p[K.textScale] ?: defaults.textScale,
            haptics = p[K.haptics] ?: defaults.haptics,
            reducedMotion = p[K.reducedMotion] ?: defaults.reducedMotion,
        )
    }

    suspend fun setPreset(value: Preset, current: Appearance) = context.store.edit {
        it[K.preset] = value.name
        val mode = current.modeFor(value)
        if (mode != current.mode) it[K.mode] = mode.name
    }
    suspend fun setMode(value: ThemeMode) = context.store.edit { it[K.mode] = value.name }
    suspend fun setMaterialYou(value: Boolean) = context.store.edit { it[K.materialYou] = value }
    suspend fun setSkin(value: String?) = context.store.edit { it[K.skin] = value.orEmpty() }
    suspend fun setTextScale(value: Float) = context.store.edit { it[K.textScale] = value }
    suspend fun setHaptics(value: Boolean) = context.store.edit { it[K.haptics] = value }
    suspend fun setReducedMotion(value: Boolean) = context.store.edit { it[K.reducedMotion] = value }

    suspend fun notificationsAsked(): Boolean = context.store.data.first()[K.notifyAsked] == true
    suspend fun markNotificationsAsked() = context.store.edit { it[K.notifyAsked] = true }

    suspend fun draft(thread: String): String = context.store.data.first()[K.draft(thread)].orEmpty()
    suspend fun saveDraft(thread: String, text: String) = context.store.edit {
        if (text.isBlank()) it.remove(K.draft(thread)) else it[K.draft(thread)] = text
    }
}
