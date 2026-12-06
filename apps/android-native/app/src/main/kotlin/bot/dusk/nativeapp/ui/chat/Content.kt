package bot.dusk.nativeapp.ui.chat

import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.protocol.str

data class FileRef(val path: String, val name: String)

data class Split(val text: String, val images: List<FileRef>, val files: List<FileRef>, val pastes: List<String>)

private val ATTACHED = Regex("""^\s*<attached-(image|file)\s+path="([^"]*)"(?:\s+name="([^"]*)")?\s*/>\s*$""")
private val PASTE_OPEN = Regex("""^\s*<pasted-text(?:\s+index="\d+")?>\s*$""")

/** src/lib/composer-attachments.ts decodeAttachmentAttribute: one pass only, so encoded markup stays text. */
fun decodeAttribute(value: String): String = Regex("&(quot|lt|gt|amp);|&#(9|10|13);").replace(value) { m ->
    when (m.groupValues[1].ifEmpty { m.groupValues[2] }) {
        "quot" -> "\""; "lt" -> "<"; "gt" -> ">"; "amp" -> "&"; "9" -> "\t"; "10" -> "\n"; "13" -> "\r"; else -> m.value
    }
}

fun encodeAttribute(value: String): String = value
    .replace("&", "&amp;").replace("\"", "&quot;").replace("<", "&lt;").replace(">", "&gt;")
    .replace("\t", "&#9;").replace("\r", "&#13;").replace("\n", "&#10;")

private fun cleanName(path: String, supplied: String?): String {
    val decoded = supplied?.let(::decodeAttribute) ?: path
    val base = decoded.substringAfterLast('/').substringAfterLast('\\')
    val safe = base.map { c -> if (c.code <= 31 || c.code in 127..159 || c.code in 0x202A..0x202E || c.code in 0x2066..0x2069) ' ' else c }
        .joinToString("").replace(Regex("\\s+"), " ").trim()
    return safe.ifEmpty { "Attached file" }.take(180)
}

/** Attachment lines a message carries, outside code fences, split from the text it shows. */
fun splitAttachments(text: String): Split {
    val images = mutableListOf<FileRef>()
    val files = mutableListOf<FileRef>()
    val pastes = mutableListOf<String>()
    val shown = StringBuilder()
    var fence: String? = null
    val lines = text.split('\n')
    var i = 0
    while (i < lines.size) {
        val line = lines[i]
        val trimmed = line.trimStart()
        val marker = Regex("^(`{3,}|~{3,})").find(trimmed)?.value
        if (fence == null && marker != null) fence = marker
        else if (fence != null && marker != null && trimmed.startsWith(fence) && trimmed.trim().all { it == fence!![0] }) fence = null
        if (fence == null) {
            val m = ATTACHED.matchEntire(line)
            if (m != null) {
                val path = decodeAttribute(m.groupValues[2])
                val ref = FileRef(path, cleanName(path, m.groupValues[3].ifEmpty { null }))
                if (m.groupValues[1] == "image") images += ref else files += ref
                i++
                continue
            }
            if (PASTE_OPEN.matches(line)) {
                val end = (i + 1 until lines.size).firstOrNull { lines[it].trim() == "</pasted-text>" }
                if (end != null) {
                    pastes += lines.subList(i + 1, end).joinToString("\n")
                    i = end + 1
                    continue
                }
            }
        }
        shown.append(line).append('\n')
        i++
    }
    return Split(shown.toString().trim(), images, files, pastes)
}

fun preview(message: Message): String {
    val split = splitAttachments(message.text)
    val text = split.text.replace(Regex("[#>*_`~]+"), "").replace(Regex("\\s+"), " ").trim()
    return when {
        message.card != null -> message.card?.str("title") ?: "Asked a question"
        message.kind == "activity" -> message.tool?.str("spoken") ?: message.tool?.str("summary") ?: "Used a tool"
        text.isNotEmpty() -> (if (message.isUser) "You: " else "") + text
        split.images.isNotEmpty() -> if (message.isUser) "You sent a photo" else "Photo"
        split.files.isNotEmpty() -> split.files.first().name
        else -> ""
    }
}

fun composeMessage(text: String, images: List<FileRef>, files: List<FileRef>): String {
    val parts = mutableListOf(text.trim())
    images.forEach { parts += "<attached-image path=\"${encodeAttribute(it.path)}\" name=\"${encodeAttribute(it.name)}\" />" }
    files.forEach { parts += "<attached-file path=\"${encodeAttribute(it.path)}\" name=\"${encodeAttribute(it.name)}\" />" }
    return parts.filter { it.isNotEmpty() }.joinToString("\n\n")
}
