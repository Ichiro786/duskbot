package bot.dusk.nativeapp.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Test

class ContentTest {
    @Test
    fun attachmentLinesAreSplitFromText() {
        val text = "Look at this\n\n<attached-image path=\"/data/a b.png\" name=\"a &quot;b&quot;.png\" />\n<attached-file path=\"/x/report.pdf\" name=\"report.pdf\" />"
        val split = splitAttachments(text)
        assertEquals("Look at this", split.text)
        assertEquals(listOf(FileRef("/data/a b.png", "a \"b\".png")), split.images)
        assertEquals(listOf(FileRef("/x/report.pdf", "report.pdf")), split.files)
    }

    @Test
    fun attachmentMarkupInsideCodeStaysText() {
        val text = "```\n<attached-file path=\"/x\" name=\"y\" />\n```"
        val split = splitAttachments(text)
        assertEquals(text, split.text)
        assertEquals(emptyList<FileRef>(), split.files)
    }

    @Test
    fun pastedTextIsLiftedOut() {
        val split = splitAttachments("hi\n<pasted-text index=\"1\">\nline one\nline two\n</pasted-text>")
        assertEquals("hi", split.text)
        assertEquals(listOf("line one\nline two"), split.pastes)
    }

    @Test
    fun namesAreCleaned() {
        val split = splitAttachments("<attached-file path=\"/a/b/../evil‮name.txt\" />")
        assertEquals("evil name.txt", split.files.single().name)
    }

    @Test
    fun composedMessagesRoundTrip() {
        val images = listOf(FileRef("/u/1.png", "photo <1>.png"))
        val files = listOf(FileRef("/u/n\"ote.txt", "n\"ote.txt"))
        val split = splitAttachments(composeMessage("  hello  ", images, files))
        assertEquals("hello", split.text)
        assertEquals(images, split.images)
        assertEquals(files, split.files)
    }

    @Test
    fun decodingIsOnePass() {
        assertEquals("&lt;", decodeAttribute("&amp;lt;"))
        assertEquals("a\tb\nc", decodeAttribute("a&#9;b&#10;c"))
        assertEquals("&amp;lt;", encodeAttribute("&lt;"))
    }
}
