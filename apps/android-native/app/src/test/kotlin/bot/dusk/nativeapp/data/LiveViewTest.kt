package bot.dusk.nativeapp.data

import bot.dusk.nativeapp.protocol.BrowserTab
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveViewTest {
    private val example = BrowserTab("1", "Example Domain", "https://example.com/", active = true)

    @Test fun aLinkInThePageMovesTheAddressWhileTheTabListLags() {
        val view = LiveView().withTabs(listOf(example)).copy(url = "https://www.iana.org/help/example-domains")
        val lagging = view.withTabs(listOf(example))
        assertEquals("https://www.iana.org/help/example-domains", lagging.address)
    }

    @Test fun anotherTabInFrontTakesItsAddress() {
        val other = BrowserTab("2", "Google", "https://www.google.com/", active = true)
        val view = LiveView().withTabs(listOf(example)).copy(url = "https://www.iana.org/")
        assertEquals("https://www.google.com/", view.withTabs(listOf(example.copy(active = false), other)).address)
    }

    @Test fun withoutAnAddressEventTheTabListGivesIt() {
        assertEquals("https://example.com/", LiveView(tabs = listOf(example)).address)
    }
}
