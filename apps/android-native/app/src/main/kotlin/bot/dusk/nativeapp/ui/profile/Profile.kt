package bot.dusk.nativeapp.ui.profile

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import bot.dusk.nativeapp.ui.theme.Cookie9
import bot.dusk.nativeapp.ui.theme.mix
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.avatar.Mood
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.avatar.Avatars
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.avatar.PixelSprite
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassIconButton
import bot.dusk.nativeapp.ui.common.GlassTopBar
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import bot.dusk.nativeapp.ui.common.SectionLabel
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.common.whenText
import bot.dusk.nativeapp.ui.home.mood
import bot.dusk.nativeapp.ui.theme.BotColors
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

private val APPROVAL = listOf("ask" to "Ask", "auto" to "Auto", "full" to "Full access")

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorChoices(selected: String?, onPick: (String) -> Unit) {
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        BotColors.choices.forEach { name ->
            val chosen = name == selected
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(BotColors.of(name))
                    .border(if (chosen) 3.dp else 0.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                    .clickable(role = Role.RadioButton) { onPick(name) }
                    .semantics { contentDescription = name; this.selected = chosen },
                contentAlignment = Alignment.Center,
            ) { if (chosen) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.surface) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BodyChoices(selected: String?, color: String?, onPick: (String) -> Unit) {
    val current = Avatars.body(selected)
    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Avatars.bodies.forEach { body ->
            val chosen = body == current
            Column(
                Modifier.width(68.dp).clip(RoundedCornerShape(18.dp))
                    .background(if (chosen) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainer)
                    .clickable(role = Role.RadioButton) { onPick(body) }
                    .semantics { this.selected = chosen }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                PixelSprite(body, BotColors.of(color), Modifier.size(36.dp))
                Text(Avatars.name(body), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(model: AppModel, botId: String, onBack: () -> Unit, openRoutines: () -> Unit, openChat: (String?) -> Unit, openAgent: (String) -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val state by ws.state.collectAsStateWithLifecycle()
    val bot = state.bots.firstOrNull { it.id == botId }
        ?: return Box(Modifier.fillMaxSize().statusBarsPadding()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.padding(12.dp))
            Empty("This bot is gone", "It was removed on the computer.", Modifier.align(Alignment.Center))
        }
    val haptic = rememberHaptic()
    fun patch(build: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) { haptic(Haptic.CONFIRM); ws.patchBot(bot.id, buildJsonObject(build)) }

    val tint = BotColors.of(bot.color)
    val scheme = MaterialTheme.colorScheme
    val dark = LocalDusk.current.dark
    val wash = if (dark) mix(tint, scheme.background, 0.26f) else mix(tint, Color.White, 0.30f)
    val place = ws.saved.place.label
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().testTag("profile")) {
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(wash, scheme.background)))) {
        GlassTopBar("", onBack) {
            GlassIconButton(Icons.Rounded.PushPin, if (bot.pinned) "Unpin" else "Pin", { patch { put("pinned", !bot.pinned) } }, Modifier.testTag("profile.pin").graphicsLayer { alpha = if (bot.pinned) 1f else 0.6f })
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(176.dp).clip(Cookie9).background(if (dark) mix(tint, scheme.background, 0.40f) else mix(tint, Color.White, 0.34f)), contentAlignment = Alignment.Center) {
                PixelSprite(bot.body, tint, Modifier.size(104.dp), bot.mood(state), eyes = Color.White)
            }
            Spacer(Modifier.height(18.dp))
            Text(bot.name, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            if (bot.title.isNotBlank()) Text(bot.title, style = MaterialTheme.typography.titleMedium, color = scheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier.clip(CircleShape).background(scheme.surfaceContainerLowest).padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val mood = bot.mood(state)
                Box(Modifier.size(9.dp).background(when (mood) { Mood.Waiting -> scheme.tertiary; Mood.Working -> scheme.primary; else -> Color(0xFF1E9E5A) }, CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    when (mood) { Mood.Waiting -> "Needs you on $place"; Mood.Working -> "Working on $place"; else -> "Idle on $place" },
                    style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { openChat(null) }, Modifier.weight(1.3f).height(56.dp)) { Icon(Icons.AutoMirrored.Rounded.Chat, null); Spacer(Modifier.width(8.dp)); Text("Message", style = MaterialTheme.typography.titleSmall) }
                FilledTonalButton(onClick = openRoutines, Modifier.weight(1f).height(56.dp)) { Icon(Icons.Rounded.Schedule, null); Spacer(Modifier.width(8.dp)); Text("Routines", maxLines = 1) }
            }
        }
        }

        SectionLabel("Profile")
        ProfileFields(bot) { name, title, description ->
            patch { if (name != bot.name) put("name", name); if (title != bot.title) put("title", title); if (description != bot.description) put("description", description) }
        }

        SectionLabel("Agent")
        AgentRow("Model", bot.model?.model?.let { m -> listOfNotNull(m, bot.model?.effort).joinToString(" · ") } ?: "The engine's default", Icons.Rounded.Memory, "agent.row.model") { openAgent("model") }
        AgentRow("Instructions", "Personality and standing rules", Icons.Rounded.Psychology, "agent.row.instructions") { openAgent("instructions") }
        AgentRow("Memory", "What it keeps between conversations", Icons.AutoMirrored.Rounded.MenuBook, "agent.row.memory") { openAgent("memory") }
        AgentRow("Skills", "Playbooks it can follow", Icons.Rounded.Extension, "agent.row.skills") { openAgent("skills") }
        AgentRow("Routines", "Scheduled and repeating work", Icons.Rounded.Schedule, "agent.row.routines", openRoutines)

        SectionLabel("Colour")
        ColorChoices(bot.color) { patch { put("color", it) } }

        SectionLabel("Look")
        BodyChoices(bot.body, bot.color) { patch { put("mascotBody", it) } }

        SectionLabel("Approvals")
        val mode = bot.approvalMode ?: "full"
        val choices = APPROVAL + listOfNotNull(if (APPROVAL.none { it.first == mode }) mode to mode.replaceFirstChar { it.uppercase() } else null)
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            choices.forEachIndexed { index, (value, label) ->
                SegmentedButton(
                    selected = value == mode,
                    onClick = { if (value != mode) patch { put("approvalMode", value) } },
                    shape = SegmentedButtonDefaults.itemShape(index, choices.size),
                ) { Text(label, maxLines = 1) }
            }
        }
        Text(
            when (mode) { "ask" -> "Asks before every action that changes something."; "auto" -> "The engine decides what is safe and asks about the rest."; "full" -> "Acts without asking."; else -> "Set on the computer." },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
        )

        SectionLabel("Conversations")
        bot.tasks.filter { !it.hidden && !it.archived }.sortedByDescending { it.updatedAt }.take(12).forEach { task ->
            Row(
                Modifier.fillMaxWidth().clickable { openChat(task.threadId) }.padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(task.title.ifBlank { "Untitled conversation" }, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(whenText(task.updatedAt), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun ProfileFields(bot: Bot, save: (String, String, String) -> Unit) {
    var name by rememberSaveable(bot.id, bot.name) { mutableStateOf(bot.name) }
    var title by rememberSaveable(bot.id, bot.title) { mutableStateOf(bot.title) }
    var description by rememberSaveable(bot.id, bot.description) { mutableStateOf(bot.description) }
    val changed = name.trim() != bot.name || title.trim() != bot.title || description != bot.description
    Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(name, { name = it.take(100) }, Modifier.fillMaxWidth(), label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(18.dp), isError = name.isBlank())
        OutlinedTextField(title, { title = it.take(200) }, Modifier.fillMaxWidth(), label = { Text("Title") }, singleLine = true, shape = RoundedCornerShape(18.dp))
        OutlinedTextField(description, { description = it.take(4000) }, Modifier.fillMaxWidth(), label = { Text("About") }, minLines = 2, maxLines = 6, shape = RoundedCornerShape(18.dp))
        if (changed) Button(onClick = { save(name.trim(), title.trim(), description) }, enabled = name.isNotBlank(), modifier = Modifier.align(Alignment.End)) { Text("Save") }
    }
}

@Composable
fun CreateBotScreen(model: AppModel, onBack: () -> Unit, created: (String) -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable { mutableStateOf("") }
    var color by rememberSaveable { mutableStateOf(BotColors.choices.random()) }
    var body by rememberSaveable { mutableStateOf(Avatars.bodies.random()) }
    var busy by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).navigationBarsPadding().testTag("create")) {
        GlassTopBar("New bot", onBack)
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
            BotAvatar(name.ifBlank { "New bot" }, body, color, 104.dp)
        }
        OutlinedTextField(
            name, { name = it.take(100) }, Modifier.fillMaxWidth().padding(horizontal = 20.dp).testTag("create.name"),
            label = { Text("Name") }, singleLine = true, shape = RoundedCornerShape(18.dp),
        )
        SectionLabel("Colour")
        ColorChoices(color) { color = it }
        SectionLabel("Look")
        BodyChoices(body, color) { body = it }
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                busy = true
                scope.launch {
                    try {
                        val bot = ws.createBot(name.trim(), color, body)
                        if (bot != null) created(bot.id) else snackbar.showSnackbar("The workspace didn't create the bot")
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        snackbar.showSnackbar(e.message ?: "Couldn't create the bot")
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = name.isNotBlank() && !busy,
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 16.dp),
            modifier = Modifier.align(Alignment.CenterHorizontally).testTag("create.submit"),
        ) {
            if (busy) LoadingIndicator(Modifier.size(20.dp)) else Text("Create ${name.trim().ifBlank { "bot" }}")
        }
        Spacer(Modifier.height(32.dp))
    }
}
