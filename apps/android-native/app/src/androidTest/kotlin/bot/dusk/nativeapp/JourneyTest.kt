package bot.dusk.nativeapp

import android.util.Base64
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import bot.dusk.nativeapp.ui.chat.ComposerTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Pairs with the CI phone fixture (`-e pairLinkB64`), then walks home, chat, the composer and appearance in every preset. */
@RunWith(AndroidJUnit4::class)
class JourneyTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val link = InstrumentationRegistry.getArguments().getString("pairLinkB64")
        ?.let { String(Base64.decode(it, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)) }

    private fun has(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun await(tag: String, timeout: Long = 30_000) = rule.waitUntil(timeout) { has(tag) }
    private fun tag(tag: String): SemanticsNodeInteraction = rule.onAllNodesWithTag(tag).onFirst()

    private fun openBot(name: String) {
        rule.waitUntil(30_000) { has("tile.$name") || has("row.$name") }
        tag(if (has("tile.$name")) "tile.$name" else "row.$name").performSemanticsAction(SemanticsActions.OnClick)
        await("chat")
        await("transcript")
    }

    private fun agentPage(page: String, loaded: String, shot: String) {
        tag("agent.row.$page").performScrollTo().performClick()
        await(loaded)
        Thread.sleep(1_200)
        saveShot(shot)
        back()
        await("profile")
    }

    private fun back() {
        Espresso.closeSoftKeyboard()
        Espresso.pressBack()
        rule.waitForIdle()
    }

    /** Sets the theme, home style and conversation style to one family, each with its own control. */
    private fun usePreset(preset: String, home: String = preset, chat: String = preset) {
        tag("home.settings").performClick()
        await("settings")
        rule.onNode(hasText("Appearance")).performClick()
        await("appearance")
        tag("theme.$preset").performScrollTo().performClick()
        tag("homestyle.$home").performScrollTo().performClick()
        tag("chatstyle.$chat").performScrollTo().performClick()
        rule.waitForIdle()
        tag("mode.Light").performScrollTo()
    }

    private fun useMode(mode: String) {
        tag("home.settings").performClick()
        await("settings")
        rule.onNode(hasText("Appearance")).performClick()
        await("appearance")
        tag("mode.$mode").performScrollTo().performClick()
        rule.waitForIdle()
        back(); back()
        await("home")
    }

    @Test
    fun pairsThenWalksTheApp() {
        assumeTrue("needs -e pairLinkB64 from the phone fixture", link != null)
        rule.explained("journey") { walk() }
    }

    private fun walk() {
        val model = ViewModelProvider(rule.activity)[AppModel::class.java]
        if (has("pair.landing")) saveShot("00-pair")
        rule.runOnUiThread { model.handleLink(link!!) }
        await("home", 60_000)
        rule.waitUntil(60_000) { has("tile.Rivet") }
        saveShot("01-home-amoled")

        openBot("Rivet")
        rule.waitUntil(30_000) { has("bubble.user") }
        saveShot("02-chat-amoled")

        val field = rule.onNodeWithTag(ComposerTags.FIELD)
        rule.openKeyboard(rule.activity, field)
        field.performTextInput("Hello from the native app")
        Thread.sleep(800)
        rule.waitForIdle()
        val before = field.getBoundsInRoot()
        rule.onNodeWithTag(ComposerTags.PLUS).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(ComposerTags.PICKER).assertIsDisplayed()
        field.assertIsFocused()
        Thread.sleep(800)
        assertTrue("the keyboard closed when + was tapped", rule.activity.imeVisible())
        assertEquals(before.top.value, field.getBoundsInRoot().top.value, 1f)
        saveShot("03-chat-picker-amoled")
        rule.onNodeWithTag(ComposerTags.PLUS).performClick()
        rule.onNodeWithTag(ComposerTags.SEND).performClick()
        rule.waitUntil(30_000) {
            rule.onAllNodes(hasText("Hello from the native app")).fetchSemanticsNodes().isNotEmpty() &&
                !has("bubble.sending")
        }
        assertTrue("the send failed", rule.onAllNodes(hasText("Not sent")).fetchSemanticsNodes().isEmpty())
        saveShot("04-chat-sent-amoled")
        Espresso.closeSoftKeyboard()
        rule.waitForIdle()
        rule.onAllNodesWithTag("bubble.bot").onFirst().performTouchInput { longClick(androidx.compose.ui.geometry.Offset(left + 90f, bottom - 60f)) }
        await("menu.actions")
        Thread.sleep(600)
        saveShot("17-hold-menu-amoled")
        tag("react.2").performClick()
        rule.waitUntil(15_000) { !has("menu") && has("reaction.chip") }
        saveShot("18-reaction-amoled")
        tag("chat.computer").performClick()
        rule.waitUntil(30_000) { has("browser.status") || has("computer.sheet") }
        Thread.sleep(2_500)
        saveShot("21-computer-amoled")
        back()
        await("chat")
        tag("chat.tasks").performClick()
        await("task")
        Thread.sleep(700)
        saveShot("26-conversations-amoled")
        back()
        rule.waitUntil(10_000) { !has("tasks") }
        tag("chat.header").performClick()
        await("profile")
        saveShot("11-profile")
        agentPage("model", "agent.model", "22-agent-model")
        agentPage("instructions", "instructions.field", "23-agent-instructions")
        agentPage("memory", "agent.memory", "24-agent-memory")
        agentPage("skills", "agent.skills", "25-agent-skills")
        back()
        await("chat")
        back()
        await("home")

        tag("home.search").performClick()
        await("search")
        tag("search.field").performTextInput("hello")
        rule.waitUntil(30_000) { has("search.hit") }
        Espresso.closeSoftKeyboard()
        saveShot("12-search")
        back()
        await("home")

        tag("home.settings").performClick()
        await("settings")
        saveShot("05-settings")
        rule.onNode(hasText("Appearance")).performClick()
        await("appearance")
        saveShot("06-appearance")
        back(); back()

        usePreset("Tonal")
        tag("mode.Light").performClick()
        back(); back()
        await("home")
        await("home.pinned")
        assertTrue("Tonal shows its own header", has("home.newBot") && has("home.place"))
        saveShot("07-home-tonal")
        openBot("Rivet")
        rule.waitUntil(30_000) { has("reply.actions") }
        saveShot("08-chat-tonal")
        back()
        await("home")

        useMode("Black")
        saveShot("13-home-tonal-black")
        openBot("Rivet")
        saveShot("14-chat-tonal-black")
        back()
        await("home")

        usePreset("Ink")
        tag("mode.Light").performClick()
        back(); back()
        await("home")
        saveShot("09-home-ink")
        openBot("Rivet")
        saveShot("10-chat-ink")
        back()
        await("home")

        usePreset("Amoled")
        tag("mode.Light").performClick()
        back(); back()
        await("home")
        saveShot("15-home-amoled-light")
        openBot("Rivet")
        saveShot("16-chat-amoled-light")
        back()
        await("home")

        useMode("Black")
        usePreset("Amoled", home = "Tonal", chat = "Ink")
        back(); back()
        await("home")
        await("home.pinned")
        saveShot("19-home-tonal-on-amoled")
        openBot("Rivet")
        saveShot("20-chat-ink-on-amoled")
        back()
        await("home")
        usePreset("Amoled")
        back(); back()
    }
}
