package bot.dusk.nativeapp.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppearanceTest {
    @Test
    fun freshInstallIsAmoledPixelOnTrueBlack() {
        val fresh = Appearance()
        assertEquals(Preset.Amoled, fresh.preset)
        assertEquals(ThemeMode.Black, fresh.mode)
        assertEquals(true, fresh.materialYou)
        assertEquals(null, fresh.skin)
        assertEquals(1f, fresh.textScale)
    }

    @Test
    fun choosingAPresetBringsItsMode() {
        val fresh = Appearance()
        assertEquals(ThemeMode.System, fresh.modeFor(Preset.Tonal))
        assertEquals(ThemeMode.System, fresh.modeFor(Preset.Ink))
        assertEquals(ThemeMode.Black, fresh.copy(preset = Preset.Tonal, mode = ThemeMode.System).modeFor(Preset.Amoled))
        assertEquals(ThemeMode.Light, fresh.copy(mode = ThemeMode.Light).modeFor(Preset.Tonal))
        assertEquals(ThemeMode.Dark, fresh.copy(preset = Preset.Tonal, mode = ThemeMode.Dark).modeFor(Preset.Amoled))
    }
}
