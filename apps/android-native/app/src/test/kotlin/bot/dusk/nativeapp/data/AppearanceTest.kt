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
    fun presetAndModeAreIndependent() {
        val tonalBlack = Appearance().copy(preset = Preset.Tonal)
        assertEquals(ThemeMode.Black, tonalBlack.mode)
        assertEquals(Preset.Amoled, Appearance().copy(mode = ThemeMode.Light).preset)
    }
}
