package bot.dusk.nativeapp

import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import bot.dusk.nativeapp.data.AppTheme
import bot.dusk.nativeapp.data.Preset
import bot.dusk.nativeapp.data.Settings
import bot.dusk.nativeapp.data.ThemeMode
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Frame timing while a person uses the app: real swipes and taps through UiAutomator with animations on, measured by
 * the system's own frame statistics (`dumpsys gfxinfo`) for each style. Needs a paired workspace with the fixture's
 * long chat (Ledger), so CI runs it after [JourneyTest]. Each result is reported as an instrumentation status line.
 */
@RunWith(AndroidJUnit4::class)
class MotionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val pkg = instrumentation.targetContext.packageName

    private fun shell(command: String): String = device.executeShellCommand(command)

    private fun animations(scale: String) {
        for (name in listOf("window_animation_scale", "transition_animation_scale", "animator_duration_scale")) shell("settings put global $name $scale")
    }

    private fun measure(name: String, run: () -> Unit) {
        shell("dumpsys gfxinfo $pkg reset")
        run()
        val stats = shell("dumpsys gfxinfo $pkg")
        fun field(label: String) = Regex("$label: ([^\\n]+)").find(stats)?.groupValues?.get(1)?.trim().orEmpty()
        val line = listOf(
            "frames=" + field("Total frames rendered"),
            "janky=" + field("Janky frames"),
            "p50=" + field("50th percentile"),
            "p90=" + field("90th percentile"),
            "p99=" + field("99th percentile"),
            "slowUi=" + field("Number Slow UI thread"),
            "slowDraw=" + field("Number Slow issue draw commands"),
        ).joinToString(" ")
        instrumentation.sendStatus(0, Bundle().apply { putString("frames", "$name $line") })
    }

    private fun fling(up: Boolean, times: Int) {
        val x = device.displayWidth / 2
        val top = device.displayHeight * 3 / 10
        val bottom = device.displayHeight * 7 / 10
        repeat(times) {
            if (up) device.swipe(x, bottom, x, top, 12) else device.swipe(x, top, x, bottom, 12)
            Thread.sleep(700)
        }
    }

    @Test
    fun framesWhileScrollingTypingAndNavigatingInEachStyle() {
        val settings = Settings(instrumentation.targetContext)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var ledger: String? = null
        val deadline = System.currentTimeMillis() + 90_000
        while (ledger == null && System.currentTimeMillis() < deadline) {
            scenario.onActivity { activity ->
                ledger = ViewModelProvider(activity)[AppModel::class.java].workspace.value?.state?.value?.bots?.firstOrNull { it.name == "Ledger" }?.id
            }
            if (ledger == null) Thread.sleep(500)
        }
        assumeTrue("the workspace with the long chat is paired", ledger != null)
        animations("1")
        try {
            for ((preset, mode) in listOf(Preset.Amoled to ThemeMode.Black, Preset.Tonal to ThemeMode.Dark, Preset.Ink to ThemeMode.Dark)) {
                runBlocking {
                    settings.setTheme(AppTheme.of(preset)); settings.setHome(preset); settings.setChat(preset); settings.setMode(mode)
                }
                device.pressBack(); device.pressBack()
                shell("am start -W -n $pkg/bot.dusk.nativeapp.MainActivity")
                device.wait(Until.hasObject(By.textContains("Ledger")), 30_000)
                Thread.sleep(1_500)
                val style = preset.name.lowercase()
                measure("$style.home.scroll") { fling(up = true, times = 3); fling(up = false, times = 3) }
                measure("$style.chat.open") {
                    shell("am start -W -a android.intent.action.VIEW -d 'duskbot://open?bot=${Uri.encode(ledger)}' $pkg")
                    device.wait(Until.hasObject(By.textStartsWith("Message")), 15_000)
                    Thread.sleep(1_500)
                }
                measure("$style.chat.scroll") { fling(up = false, times = 5); fling(up = true, times = 5) }
                measure("$style.keyboard") {
                    repeat(3) {
                        device.findObject(By.textStartsWith("Message"))?.click() ?: device.click(device.displayWidth / 2, device.displayHeight * 93 / 100)
                        Thread.sleep(1_200)
                        device.pressBack()
                        Thread.sleep(1_000)
                    }
                }
                measure("$style.back.home") {
                    device.pressBack()
                    device.wait(Until.hasObject(By.textContains("Ledger")), 10_000)
                    Thread.sleep(1_500)
                }
            }
        } finally {
            animations("0")
            runBlocking { settings.setTheme(AppTheme.Amoled); settings.setHome(Preset.Amoled); settings.setChat(Preset.Amoled); settings.setMode(ThemeMode.Black) }
            scenario.close()
        }
    }

    /**
     * Each style in dark and light, and mixed combinations, on home and in the long chat with messages scrolled under
     * the header and the composer, saved as `m-` screenshots.
     */
    @Test
    fun appearanceMatrix() {
        val settings = Settings(instrumentation.targetContext)
        val scenario = ActivityScenario.launch(MainActivity::class.java)
        var ledger: String? = null
        val deadline = System.currentTimeMillis() + 90_000
        while (ledger == null && System.currentTimeMillis() < deadline) {
            scenario.onActivity { activity ->
                ledger = ViewModelProvider(activity)[AppModel::class.java].workspace.value?.state?.value?.bots?.firstOrNull { it.name == "Ledger" }?.id
            }
            if (ledger == null) Thread.sleep(500)
        }
        assumeTrue("the workspace with the long chat is paired", ledger != null)
        val matched = Preset.entries.flatMap { p -> listOf(Triple(p, p, p) to (if (p == Preset.Amoled) ThemeMode.Black else ThemeMode.Dark), Triple(p, p, p) to ThemeMode.Light) }
        val mixed = listOf(
            Triple(Preset.Tonal, Preset.Amoled, Preset.Ink) to ThemeMode.Dark,
            Triple(Preset.Ink, Preset.Tonal, Preset.Amoled) to ThemeMode.Dark,
            Triple(Preset.Amoled, Preset.Ink, Preset.Tonal) to ThemeMode.Black,
        )
        try {
            for ((combo, mode) in matched + mixed) {
                val (theme, home, chat) = combo
                runBlocking { settings.setTheme(AppTheme.of(theme)); settings.setHome(home); settings.setChat(chat); settings.setMode(mode) }
                val name = "m-${theme.name.lowercase()}-${home.name.lowercase()}-${chat.name.lowercase()}-${mode.name.lowercase()}"
                device.pressBack(); device.pressBack()
                shell("am start -W -n $pkg/bot.dusk.nativeapp.MainActivity")
                device.wait(Until.hasObject(By.textContains("Ledger")), 30_000)
                Thread.sleep(1_200)
                device.swipe(device.displayWidth / 2, device.displayHeight * 6 / 10, device.displayWidth / 2, device.displayHeight * 5 / 10, 20)
                Thread.sleep(900)
                saveShot("$name-home")
                shell("am start -W -a android.intent.action.VIEW -d 'duskbot://open?bot=${Uri.encode(ledger)}' $pkg")
                device.wait(Until.hasObject(By.textStartsWith("Message")), 15_000)
                Thread.sleep(1_200)
                device.swipe(device.displayWidth / 2, device.displayHeight * 4 / 10, device.displayWidth / 2, device.displayHeight * 6 / 10, 20)
                Thread.sleep(900)
                saveShot("$name-chat")
                device.pressBack()
            }
        } finally {
            runBlocking { settings.setTheme(AppTheme.Amoled); settings.setHome(Preset.Amoled); settings.setChat(Preset.Amoled); settings.setMode(ThemeMode.Black) }
            scenario.close()
        }
    }
}
