package bot.dusk.nativeapp.ui.chat

import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.data.WorkspaceState
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.protocol.bool
import bot.dusk.nativeapp.protocol.str
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.home.mood
import bot.dusk.nativeapp.ui.home.status
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date

fun sessionLabel(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val day = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
    return when (day) {
        today -> "Today $time"
        today.minusDays(1) -> "Yesterday $time"
        else -> "${day.format(if (day.year == today.year) DateTimeFormatter.ofPattern("EEE d MMM") else DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))} $time"
    }
}

@Composable
fun SessionLabel(at: Long) {
    Box(Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 8.dp), contentAlignment = Alignment.Center) {
        Text(sessionLabel(at), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun stepName(message: Message): String =
    message.tool?.str("spoken") ?: message.tool?.str("summary") ?: message.tool?.str("name") ?: "Used a tool"

@Composable
fun StepsChip(steps: List<Message>) {
    val scheme = MaterialTheme.colorScheme
    var open by rememberSaveable(steps.first().id) { mutableStateOf(false) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "steps")
    val failed = steps.count { it.tool?.bool("ok") == false }
    val seconds = ((steps.last().at - steps.first().at) / 1000).takeIf { steps.size > 1 && it > 0 }
    val title = if (steps.size == 1) stepName(steps.first()) else "${steps.size} steps · ${stepName(steps.last())}"
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            Modifier.widthIn(max = 360.dp).clip(CircleShape).background(scheme.surfaceContainerHigh)
                .clickable(role = Role.Button, onClickLabel = if (open) "Hide steps" else "Show steps") { open = !open }
                .padding(start = 10.dp, end = 10.dp, top = 7.dp, bottom = 7.dp).testTag("tool"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (failed > 0) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle, null, Modifier.size(18.dp),
                tint = if (failed > 0) scheme.error else scheme.primary,
            )
            Spacer(Modifier.width(8.dp))
            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (seconds != null) {
                Spacer(Modifier.width(8.dp))
                Text("$seconds s", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.ExpandMore, null, Modifier.padding(start = 4.dp).size(18.dp).rotate(turn), tint = scheme.onSurfaceVariant)
        }
        AnimatedVisibility(open) {
            Column(Modifier.padding(start = 8.dp, top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                steps.forEach { ToolLine(it) }
            }
        }
    }
}

/** Reads one message at a time through the phone's text-to-speech engine; [speaking] is the id being read. */
@Stable
class Reader(private val tts: TextToSpeech) {
    var speaking by mutableStateOf<String?>(null)
        private set

    fun toggle(message: Message) {
        if (speaking == message.id) {
            tts.stop()
            speaking = null
            return
        }
        speaking = message.id
        tts.speak(splitAttachments(message.text).text.replace(Regex("[#>*_`~|]+"), " "), TextToSpeech.QUEUE_FLUSH, null, message.id)
    }

    internal fun finished(id: String?) {
        if (speaking == id) speaking = null
    }
}

@Composable
fun rememberReader(): Reader {
    val context = LocalContext.current
    val reader = remember {
        var ref: Reader? = null
        val tts = TextToSpeech(context.applicationContext) {}
        tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) = Unit
            override fun onDone(utteranceId: String?) { ref?.finished(utteranceId) }
            @Deprecated("Required by the abstract class on API 21+")
            override fun onError(utteranceId: String?) { ref?.finished(utteranceId) }
        })
        Reader(tts).also { ref = it } to tts
    }
    DisposableEffect(Unit) { onDispose { reader.second.shutdown() } }
    return reader.first
}

@Composable
fun ReplyActions(message: Message, reader: Reader, onCopy: () -> Unit, onShare: () -> Unit, onMore: () -> Unit) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    val reading = reader.speaking == message.id
    Row(Modifier.padding(start = 8.dp, top = 2.dp).testTag("reply.actions")) {
        IconButton(onClick = onCopy) { Icon(Icons.Rounded.ContentCopy, "Copy reply", Modifier.size(20.dp), tint = tint) }
        IconButton(onClick = { reader.toggle(message) }) {
            Icon(if (reading) Icons.Rounded.Stop else Icons.AutoMirrored.Rounded.VolumeUp, if (reading) "Stop reading" else "Read aloud", Modifier.size(20.dp), tint = tint)
        }
        IconButton(onClick = onShare) { Icon(Icons.Rounded.Share, "Share reply", Modifier.size(20.dp), tint = tint) }
        IconButton(onClick = onMore) { Icon(Icons.Rounded.MoreHoriz, "More actions", Modifier.size(20.dp), tint = tint) }
    }
}

@Composable
fun TonalChatHeader(
    state: WorkspaceState,
    bot: Bot?,
    roomName: String?,
    memberCount: Int,
    onBack: () -> Unit,
    openProfile: () -> Unit,
    openTasks: () -> Unit,
    newTask: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(scheme.surfaceContainerLow).statusBarsPadding().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("back")) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                .let { if (bot != null) it.clickable(role = Role.Button, onClickLabel = "Open profile", onClick = openProfile) else it }
                .padding(horizontal = 4.dp, vertical = 4.dp).testTag("chat.header"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bot != null) BotAvatar(bot.name, bot.body, bot.color, 36.dp, mood = bot.mood(state))
            else Box(Modifier.size(36.dp).background(scheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Forum, null, Modifier.size(20.dp), tint = scheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(bot?.name ?: roomName ?: "Room", style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (bot == null) Text("$memberCount bots", style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        if (bot != null) {
            Row(
                Modifier.widthIn(max = 150.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = "Conversations", onClick = openTasks)
                    .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp).testTag("chat.tasks"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(bot.task?.title?.takeIf { it.isNotBlank() } ?: bot.status(state), style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = scheme.onSurfaceVariant)
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Rounded.MoreVert, "More") }
                DropdownMenu(menu, { menu = false }) {
                    DropdownMenuItem(text = { Text("New conversation") }, leadingIcon = { Icon(Icons.Rounded.Add, null) }, onClick = { menu = false; newTask() }, modifier = Modifier.testTag("chat.new"))
                    DropdownMenuItem(text = { Text("Conversations") }, leadingIcon = { Icon(Icons.Rounded.Forum, null) }, onClick = { menu = false; openTasks() })
                    DropdownMenuItem(text = { Text("Bot profile") }, leadingIcon = { Icon(Icons.Rounded.Person, null) }, onClick = { menu = false; openProfile() })
                }
            }
        }
    }
}
