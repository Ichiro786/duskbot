package bot.dusk.nativeapp.ui.profile

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.Instance
import bot.dusk.nativeapp.protocol.ModelSelection
import bot.dusk.nativeapp.protocol.Skill
import bot.dusk.nativeapp.protocol.WorkspaceClient
import bot.dusk.nativeapp.protocol.str
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassIconButton
import bot.dusk.nativeapp.ui.common.GlassTopBar
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import bot.dusk.nativeapp.ui.common.SectionLabel
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.chat.MarkdownText
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** The agent's settings pages, by [page]: model, instructions, memory or skills. */
@Composable
fun AgentPage(model: AppModel, botId: String, page: String, onBack: () -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val state by ws.state.collectAsStateWithLifecycle()
    val bot = state.bots.firstOrNull { it.id == botId }
        ?: return Box(Modifier.fillMaxSize()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.padding(12.dp))
            Empty("This bot is gone", "It was removed on the computer.", Modifier.align(Alignment.Center))
        }
    when (page) {
        "model" -> ModelPage(ws, bot, onBack)
        "instructions" -> InstructionsPage(ws, bot, onBack)
        "memory" -> MemoryPage(ws, bot, onBack)
        "skills" -> SkillsPage(ws, bot, onBack)
        else -> Box(Modifier.fillMaxSize()) { GlassTopBar("", onBack) }
    }
}

/** What a page has fetched: nothing yet, the answer, or why it failed. */
private sealed interface Load<out T> {
    data object Waiting : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val reason: String) : Load<Nothing>
}

private fun reason(e: Exception) = when (e) {
    is HttpError -> (e.answer as? JsonObject)?.str("error") ?: if (e.status == 403) "Only the workspace's owner can change this" else "The workspace answered ${e.status}"
    else -> e.message ?: "Something went wrong"
}

@Composable
private fun <T> rememberLoad(ws: Workspace, key: Any, fetch: suspend (WorkspaceClient) -> T): Pair<Load<T>, () -> Unit> {
    var attempt by remember { mutableIntStateOf(0) }
    var load by remember(key) { mutableStateOf<Load<T>>(Load.Waiting) }
    LaunchedEffect(key, attempt, ws.client) {
        val client = ws.client
        if (client == null) { load = Load.Failed("${ws.saved.place.label} isn't connected"); return@LaunchedEffect }
        load = Load.Waiting
        load = try { Load.Ready(fetch(client)) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Load.Failed(reason(e)) }
    }
    return load to { attempt += 1 }
}

@Composable
private fun <T> Loaded(load: Load<T>, retry: () -> Unit, content: @Composable (T) -> Unit) {
    AnimatedContent(load, transitionSpec = { fadeIn() togetherWith fadeOut() }, contentKey = { it::class }, label = "load") { current ->
        when (current) {
            Load.Waiting -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            is Load.Failed -> Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(current.reason, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = retry) { Text("Try again") }
            }
            is Load.Ready -> content(current.value)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModelPage(ws: Workspace, bot: Bot, onBack: () -> Unit) {
    val (load, retry) = rememberLoad(ws, bot.id) { it.instances() }
    val snackbar = LocalSnackbar.current
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    var chosen by remember(bot.model) { mutableStateOf(bot.model ?: ModelSelection()) }
    fun save(next: ModelSelection) {
        haptic(Haptic.CONFIRM)
        val before = chosen
        chosen = next
        scope.launch {
            try {
                ws.client?.setModel(bot.id, bot.threadId, next) ?: throw IllegalStateException("${ws.saved.place.label} isn't connected")
                snackbar.showSnackbar("${bot.name} now uses ${next.model ?: "the default model"}")
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                chosen = before
                snackbar.showSnackbar(reason(e))
            }
        }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("agent.model")) {
        GlassTopBar("Model", onBack, subtitle = bot.name)
        Loaded(load, retry) { instances: List<Instance> ->
            val sorted = instances.sortedByDescending { it.available }
            LazyColumn(Modifier.fillMaxSize().testTag("model.list")) {
                val current = sorted.firstOrNull { it.id == chosen.instanceId }
                val option = current?.models?.firstOrNull { it.id == chosen.model }
                val efforts = option?.efforts?.ifEmpty { null } ?: current?.efforts.orEmpty()
                if (efforts.isNotEmpty()) item(key = "thinking") { Column {
                    SectionLabel("Thinking")
                    FlowRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        (listOf<String?>(null) + efforts).forEach { level ->
                            FilterChip(
                                selected = chosen.effort == level, onClick = { if (chosen.effort != level) save(chosen.copy(effort = level)) },
                                label = { Text(level?.replaceFirstChar { it.uppercase() } ?: "Default") },
                                modifier = Modifier.testTag("effort.${level ?: "default"}"),
                            )
                        }
                    }
                } }
                sorted.forEach { instance ->
                    item(key = "i.${instance.id}") { Column {
                        SectionLabel(instance.name)
                        if (!instance.available) Text(
                            instance.reason ?: "Not ready on the computer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    } }
                    items(instance.models, key = { "m.${instance.id}.${it.id}" }) { m ->
                        val selected = chosen.instanceId == instance.id && chosen.model == m.id
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(20.dp))
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                .selectable(selected, enabled = instance.available, role = Role.RadioButton) { if (!selected) save(ModelSelection(instance.id, m.id, null)) }
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .testTag("model.${m.id}"),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.label, style = MaterialTheme.typography.bodyLarge, color = if (instance.available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                m.provider?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                            }
                            if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
                if (sorted.isEmpty()) item { Empty("No engines yet", "Add an AI engine on the computer, then choose it here.", Modifier.fillMaxWidth()) }
                item { Spacer(Modifier.height(32.dp)) }
            }
        }
    }
}

@Composable
private fun InstructionsPage(ws: Workspace, bot: Bot, onBack: () -> Unit) {
    val (load, retry) = rememberLoad(ws, bot.id) { it.soul(bot.id) }
    val snackbar = LocalSnackbar.current
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding().testTag("agent.instructions")) {
        GlassTopBar("Instructions", onBack, subtitle = bot.name)
        Loaded(load, retry) { soul ->
            var text by remember(soul) { mutableStateOf(soul.text) }
            var saving by remember { mutableStateOf(false) }
            val bytes = text.toByteArray().size
            val limit = soul.limit
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Who ${bot.name} is and how it works: its personality, what it should always or never do. It reads this before every turn.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    text, { text = it }, Modifier.fillMaxWidth().testTag("instructions.field"), minLines = 10,
                    shape = RoundedCornerShape(20.dp), isError = limit != null && bytes > limit,
                    supportingText = { Text(if (limit != null) "$bytes of $limit bytes" else "$bytes bytes") },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (text != soul.text) TextButton(onClick = { text = soul.text }) { Text("Undo changes") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = text != soul.text && !saving && (limit == null || bytes <= limit),
                        onClick = {
                            saving = true
                            scope.launch {
                                try {
                                    ws.client?.setSoul(bot.id, text) ?: throw IllegalStateException("${ws.saved.place.label} isn't connected")
                                    haptic(Haptic.CONFIRM)
                                    snackbar.showSnackbar("Instructions saved")
                                    retry()
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                                    snackbar.showSnackbar(reason(e))
                                } finally { saving = false }
                            }
                        },
                        modifier = Modifier.testTag("instructions.save"),
                    ) { if (saving) LoadingIndicator(Modifier.size(20.dp)) else Text("Save") }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun MemoryPage(ws: Workspace, bot: Bot, onBack: () -> Unit) {
    val (load, retry) = rememberLoad(ws, bot.id) { it.memoryFiles(bot.id) }
    var open by remember { mutableStateOf<String?>(null) }
    val current = open
    if (current != null) return MemoryNote(ws, bot, current, onBack = { open = null; retry() })
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("agent.memory")) {
        GlassTopBar("Memory", onBack, subtitle = bot.name)
        Text(
            "What ${bot.name} keeps between conversations. MEMORY.md is the index it reads first; the notes hold the details.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
        Loaded(load, retry) { files: List<String> ->
            LazyColumn(Modifier.fillMaxSize()) {
                items(files, key = { it }) { path ->
                    Row(
                        Modifier.fillMaxWidth().clickable { open = path }.padding(horizontal = 24.dp, vertical = 16.dp).testTag("memory.file"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Description, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(16.dp))
                        Text(path.substringAfterLast('/'), style = MaterialTheme.typography.bodyLarge, fontWeight = if (path == "MEMORY.md") FontWeight.SemiBold else null, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
private fun MemoryNote(ws: Workspace, bot: Bot, path: String, onBack: () -> Unit) {
    val (load, retry) = rememberLoad(ws, bot.id + path) { it.memoryFile(bot.id, path) }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val haptic = rememberHaptic()
    var deleting by remember { mutableStateOf(false) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().imePadding().navigationBarsPadding().testTag("memory.note")) {
        GlassTopBar(path.substringAfterLast('/'), onBack, subtitle = "${bot.name}'s memory") {
            if (path != "MEMORY.md") IconButton(onClick = { deleting = true }) { Icon(Icons.Rounded.Delete, "Delete this note") }
        }
        Loaded(load, retry) { (saved, hash) ->
            var text by remember(saved, hash) { mutableStateOf(saved) }
            var base by remember(hash) { mutableStateOf(hash) }
            var editing by remember { mutableStateOf(false) }
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).animateContentSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editing) OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), minLines = 12, shape = RoundedCornerShape(20.dp))
                else if (text.isBlank()) Text("Nothing here yet.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                else SelectionContainer { MarkdownText(text, MaterialTheme.colorScheme.onSurface) }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    if (!editing) Button(onClick = { editing = true }, Modifier.testTag("memory.edit")) { Text("Edit") }
                    else {
                        TextButton(onClick = { text = saved; editing = false }) { Text("Cancel") }
                        Spacer(Modifier.width(8.dp))
                        Button(enabled = text != saved, onClick = {
                            scope.launch {
                                try {
                                    base = ws.client?.saveMemoryFile(bot.id, path, text, base) ?: throw IllegalStateException("${ws.saved.place.label} isn't connected")
                                    haptic(Haptic.CONFIRM)
                                    editing = false
                                    snackbar.showSnackbar("Saved")
                                    retry()
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                                    snackbar.showSnackbar(if (e is HttpError && e.status == 409) "${bot.name} changed this note meanwhile. Reopen it to see the new version." else reason(e))
                                }
                            }
                        }) { Text("Save") }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    if (deleting) AlertDialog(
        onDismissRequest = { deleting = false },
        title = { Text("Delete this note?") },
        text = { Text("${bot.name} forgets what ${path.substringAfterLast('/')} holds. The memory journal on the computer can bring it back.") },
        confirmButton = {
            TextButton(onClick = {
                deleting = false
                scope.launch {
                    try { ws.client?.deleteMemoryFile(bot.id, path); onBack() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(reason(e)) }
                }
            }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = { deleting = false }) { Text("Cancel") } },
    )
}

@Composable
private fun SkillsPage(ws: Workspace, bot: Bot, onBack: () -> Unit) {
    val (load, retry) = rememberLoad(ws, bot.id) { it.skills(bot.id) }
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    val haptic = rememberHaptic()
    var reading by remember { mutableStateOf<Skill?>(null) }
    val skill = reading
    if (skill != null) return SkillText(ws, bot, skill, onBack = { reading = null })
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("agent.skills")) {
        GlassTopBar("Skills", onBack, subtitle = bot.name)
        Loaded(load, retry) { skills: List<Skill> ->
            var switched by remember(skills) { mutableStateOf(skills.associate { it.name to it.enabled }) }
            if (skills.isEmpty()) Empty("No skills yet", "Skills are playbooks ${bot.name} can follow. Add them on the computer.", Modifier.fillMaxWidth())
            LazyColumn(Modifier.fillMaxSize()) {
                items(skills, key = { it.name }) { s ->
                    val on = switched[s.name] ?: s.enabled
                    Row(
                        Modifier.fillMaxWidth().clickable { reading = s }.padding(horizontal = 24.dp, vertical = 12.dp).testTag("skill.${s.name}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(s.name, style = MaterialTheme.typography.bodyLarge)
                            if (s.description.isNotBlank()) Text(s.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(on, { next ->
                            haptic(Haptic.TAP)
                            switched = switched + (s.name to next)
                            scope.launch {
                                try { ws.client?.setSkillEnabled(bot.id, s.name, next) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                                    switched = switched + (s.name to !next)
                                    snackbar.showSnackbar(reason(e))
                                }
                            }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun SkillText(ws: Workspace, bot: Bot, skill: Skill, onBack: () -> Unit) {
    val (load, retry) = rememberLoad(ws, bot.id + skill.name) { it.skillText(bot.id, skill.name) }
    androidx.activity.compose.BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("skill.text")) {
        GlassTopBar(skill.name, onBack, subtitle = if (skill.enabled) "On" else "Off")
        Loaded(load, retry) { text: String ->
            SelectionContainer(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
                MarkdownText(text, MaterialTheme.colorScheme.onSurface)
            }
        }
    }
}

/** A row that opens one of the agent's settings pages. */
@Composable
fun AgentRow(title: String, value: String?, icon: androidx.compose.ui.graphics.vector.ImageVector, tag: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).background(scheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, Modifier.size(20.dp), tint = scheme.onSecondaryContainer)
        }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = scheme.onSurfaceVariant)
    }
}
