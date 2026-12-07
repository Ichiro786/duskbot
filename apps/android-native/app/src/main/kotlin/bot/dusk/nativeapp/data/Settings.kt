package bot.dusk.nativeapp.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import bot.dusk.nativeapp.protocol.HomeLayout
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** A design family. It names the app's colours (theme), the home screen's layout and the conversation's layout, each set on its own. */
enum class Preset(val label: String) { Amoled("AMOLED Pixel"), Tonal("Tonal Expressive"), Ink("Quiet Ink") }

/** The app's colours: one of the three families, or the phone's own (Material You on Android 12+, the system's light or dark). */
enum class AppTheme(val label: String, val family: Preset) {
    Amoled("AMOLED Pixel", Preset.Amoled), Tonal("Tonal Expressive", Preset.Tonal), Ink("Quiet Ink", Preset.Ink), System("System", Preset.Tonal);
    companion object { fun of(preset: Preset) = entries.first { it.family == preset && it != System } }
}

enum class ThemeMode(val label: String) { System("System"), Light("Light"), Dark("Dark"), Black("Black") }

data class Appearance(
    val theme: AppTheme = AppTheme.Amoled,
    val home: Preset = Preset.Amoled,
    val chat: Preset = Preset.Amoled,
    val mode: ThemeMode = ThemeMode.Black,
    val materialYou: Boolean = true,
    val skin: String? = null,
    val textScale: Float = 1f,
    val haptics: Boolean = true,
    val reducedMotion: Boolean = false,
)

private val Context.store: DataStore<Preferences> by preferencesDataStore("settings")

private object K {
    /** One key held all three choices before they split; it stays as each one's fallback, so an update keeps the look. */
    val preset = stringPreferencesKey("appearance.preset")
    val theme = stringPreferencesKey("appearance.theme")
    val home = stringPreferencesKey("appearance.home")
    val chat = stringPreferencesKey("appearance.chat")
    val mode = stringPreferencesKey("appearance.mode")
    val materialYou = booleanPreferencesKey("appearance.materialYou")
    val skin = stringPreferencesKey("appearance.skin")
    val textScale = floatPreferencesKey("appearance.textScale")
    val haptics = booleanPreferencesKey("appearance.haptics")
    val reducedMotion = booleanPreferencesKey("appearance.reducedMotion")
    val notifyAsked = booleanPreferencesKey("notifications.asked")
    fun draft(thread: String) = stringPreferencesKey("draft.$thread")
    fun wakeOnOpen(placeId: String) = booleanPreferencesKey("wake.open.$placeId")
    fun pinnedRooms(placeId: String) = stringPreferencesKey("home.pinnedRooms.$placeId")
    fun order(placeId: String) = stringPreferencesKey("home.order.$placeId")
}

internal fun readAppearance(p: Preferences): Appearance {
    val defaults = Appearance()
    val before = p[K.preset]?.let { v -> Preset.entries.firstOrNull { it.name == v } }
    fun style(key: Preferences.Key<String>) = p[key]?.let { v -> Preset.entries.firstOrNull { it.name == v } }
    return Appearance(
        theme = p[K.theme]?.let { v -> AppTheme.entries.firstOrNull { it.name == v } } ?: before?.let(AppTheme::of) ?: defaults.theme,
        home = style(K.home) ?: before ?: defaults.home,
        chat = style(K.chat) ?: before ?: defaults.chat,
        mode = p[K.mode]?.let { v -> ThemeMode.entries.firstOrNull { it.name == v } } ?: defaults.mode,
        materialYou = p[K.materialYou] ?: defaults.materialYou,
        skin = p[K.skin]?.takeIf { it.isNotEmpty() },
        textScale = p[K.textScale] ?: defaults.textScale,
        haptics = p[K.haptics] ?: defaults.haptics,
        reducedMotion = p[K.reducedMotion] ?: defaults.reducedMotion,
    )
}

/** Appearance and drafts. Only keys the user sets are written, so a new version's defaults never overwrite a choice. */
class Settings(private val context: Context) {
    val appearance: Flow<Appearance> = context.store.data.map(::readAppearance)

    suspend fun setTheme(value: AppTheme) = context.store.edit { it[K.theme] = value.name }
    suspend fun setHome(value: Preset) = context.store.edit { it[K.home] = value.name }
    suspend fun setChat(value: Preset) = context.store.edit { it[K.chat] = value.name }
    suspend fun setMode(value: ThemeMode) = context.store.edit { it[K.mode] = value.name }
    suspend fun setMaterialYou(value: Boolean) = context.store.edit { it[K.materialYou] = value }
    suspend fun setSkin(value: String?) = context.store.edit { it[K.skin] = value.orEmpty() }
    suspend fun setTextScale(value: Float) = context.store.edit { it[K.textScale] = value }
    suspend fun setHaptics(value: Boolean) = context.store.edit { it[K.haptics] = value }
    suspend fun setReducedMotion(value: Boolean) = context.store.edit { it[K.reducedMotion] = value }

    suspend fun notificationsAsked(): Boolean = context.store.data.first()[K.notifyAsked] == true
    suspend fun markNotificationsAsked() = context.store.edit { it[K.notifyAsked] = true }

    /** Whether opening dusk bot wakes this place when it's a sleeping Cloud; a message always wakes it. */
    fun wakeOnOpen(placeId: String): Flow<Boolean> = context.store.data.map { it[K.wakeOnOpen(placeId)] ?: true }
    suspend fun setWakeOnOpen(placeId: String, on: Boolean) = context.store.edit { it[K.wakeOnOpen(placeId)] = on }
    suspend fun forgetPlace(placeId: String) = context.store.edit {
        it.remove(K.wakeOnOpen(placeId))
        it.remove(K.pinnedRooms(placeId))
        it.remove(K.order(placeId))
    }

    fun homeLayout(placeId: String): Flow<HomeLayout> = context.store.data.map { p ->
        fun ids(key: Preferences.Key<String>) = p[key].orEmpty().split('\n').filter { it.isNotEmpty() }
        HomeLayout(ids(K.pinnedRooms(placeId)).toSet(), ids(K.order(placeId)))
    }
    suspend fun setHomeLayout(placeId: String, layout: HomeLayout) = context.store.edit {
        it[K.pinnedRooms(placeId)] = layout.pinnedRooms.joinToString("\n")
        it[K.order(placeId)] = layout.order.joinToString("\n")
    }

    suspend fun draft(thread: String): String = context.store.data.first()[K.draft(thread)].orEmpty()
    suspend fun saveDraft(thread: String, text: String) = context.store.edit {
        if (text.isBlank()) it.remove(K.draft(thread)) else it[K.draft(thread)] = text
    }
}
