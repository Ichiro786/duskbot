package bot.dusk.nativeapp.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.Preset
import bot.dusk.nativeapp.data.WorkspaceState
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.Room
import bot.dusk.nativeapp.ui.LocalModel
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.avatar.Mood
import bot.dusk.nativeapp.ui.avatar.PixelSprite
import bot.dusk.nativeapp.ui.chat.preview
import bot.dusk.nativeapp.ui.common.ConnectionBanner
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassIconButton
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.common.whenText
import bot.dusk.nativeapp.ui.theme.BotColors
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.theme.LocalHaze
import bot.dusk.nativeapp.ui.theme.glass
import bot.dusk.nativeapp.ui.theme.mix
import dev.chrisbanes.haze.hazeSource

fun Bot.mood(state: WorkspaceState): Mood = when {
    waitingOnYou -> Mood.Waiting
    busy || threadId in state.working -> Mood.Working
    else -> Mood.Idle
}

fun Bot.status(state: WorkspaceState): String = when {
    waitingOnYou -> "Needs you"
    busy || threadId in state.working -> task?.title?.takeIf { it.isNotBlank() }?.let { "Working · $it" } ?: "Working…"
    else -> messages?.lastOrNull { !it.hidden && it.kind != "activity" }?.let(::preview) ?: description.ifBlank { "Say hello" }
}

@Composable
fun HomeScreen(
    model: AppModel,
    openBot: (String) -> Unit,
    openRoom: (String) -> Unit,
    openSearch: () -> Unit,
    openSettings: () -> Unit,
    createBot: () -> Unit,
    addPlace: () -> Unit,
) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val places by model.places.collectAsStateWithLifecycle()
    val shared by model.shared.collectAsStateWithLifecycle()
    val ws = workspace ?: return Empty("No workspace", "Pair this phone with a computer or server.", Modifier.fillMaxSize()) {
        TextButton(onClick = addPlace) { Text("Pair a workspace") }
    }
    val state by ws.state.collectAsStateWithLifecycle()
    val preset = LocalDusk.current.preset
    val haze = LocalHaze.current
    val pinned = state.bots.filter { it.pinned && !it.hidden }
    val rest = state.bots.filter { !it.pinned && !it.hidden }
    val open: (Bot) -> Unit = { bot -> openBot(bot.id) }

    Box(Modifier.fillMaxSize().testTag("home")) {
        LazyColumn(
            Modifier.fillMaxSize().let { if (haze != null) it.hazeSource(haze) else it },
            contentPadding = PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 112.dp,
            ),
        ) {
            item {
                Header(ws.saved.place.label, places?.places?.map { it.place.id to it.place.label }.orEmpty(), ws.saved.place.id, model::switchTo, addPlace, openSettings)
            }
            item { ConnectionBanner(state.link, ws.saved.place.label, ws::retry) }
            if (shared != null) item {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
                        .background(MaterialTheme.colorScheme.tertiaryContainer, RoundedCornerShape(20.dp)).padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Share, null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Spacer(Modifier.width(10.dp))
                    Text("Pick a bot to send what you shared", Modifier.weight(1f), color = MaterialTheme.colorScheme.onTertiaryContainer)
                    TextButton(onClick = { model.takeShared() }) { Text("Cancel") }
                }
            }
            if (!state.loaded) {
                item { Box(Modifier.fillMaxWidth().height(240.dp), contentAlignment = Alignment.Center) { LoadingIndicator() } }
            } else if (state.bots.isEmpty()) {
                item {
                    Empty("No bots yet", "Make your first bot and it shows up here and on the computer.") {
                        TextButton(onClick = createBot) { Text("New bot") }
                    }
                }
            } else when (preset) {
                Preset.Amoled -> amoled(state, pinned, rest, open, createBot)
                Preset.Tonal -> tonal(state, pinned, rest, open, createBot)
                Preset.Ink -> ink(state, pinned + rest, open, createBot)
            }
            if (state.rooms.isNotEmpty()) {
                item { SectionTitle("Rooms") }
                items(state.rooms, key = { "room-${it.id}" }) { room -> RoomRow(room, state, onClick = { openRoom(room.id) }) }
            }
        }
        SearchBar(openSearch, Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun Header(label: String, places: List<Pair<String, String>>, active: String, switchTo: (String) -> Unit, addPlace: () -> Unit, openSettings: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Column(Modifier.padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                Row(
                    Modifier.clip(RoundedCornerShape(16.dp)).clickable { menu = true }.padding(vertical = 4.dp).testTag("home.place"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(Icons.Rounded.ExpandMore, "Switch workspace", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                }
                DropdownMenu(menu, onDismissRequest = { menu = false }) {
                    places.forEach { (id, name) ->
                        DropdownMenuItem(text = { Text(if (id == active) "$name  ✓" else name) }, onClick = { menu = false; switchTo(id) })
                    }
                    DropdownMenuItem(text = { Text("Pair another workspace") }, leadingIcon = { Icon(Icons.Rounded.Add, null) }, onClick = { menu = false; addPlace() })
                }
            }
            GlassIconButton(Icons.Rounded.Settings, "Settings", openSettings, Modifier.testTag("home.settings"))
        }
        Text("Your bots", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 6.dp))
}

@Composable
private fun NewBotPill(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.height(48.dp).glass(CircleShape, elevated = false).clickable(onClick = onClick).padding(horizontal = 18.dp).testTag("home.newBot"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Add, null)
        Spacer(Modifier.width(8.dp))
        Text("New bot", style = MaterialTheme.typography.labelLarge)
    }
}

private fun LazyListScope.amoled(state: WorkspaceState, pinned: List<Bot>, rest: List<Bot>, open: (Bot) -> Unit, create: () -> Unit) {
    if (pinned.isNotEmpty()) item {
        val carousel = rememberCarouselState { pinned.size }
        HorizontalMultiBrowseCarousel(
            state = carousel,
            preferredItemWidth = 196.dp,
            itemSpacing = 8.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier.fillMaxWidth().height(168.dp).padding(top = 12.dp).testTag("home.carousel"),
        ) { index ->
            val bot = pinned[index]
            PinnedTile(bot, state, Modifier.maskClip(RoundedCornerShape(28.dp)), onClick = { open(bot) })
        }
    }
    item {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) { NewBotPill(create) }
    }
    sectioned(state, if (pinned.isEmpty()) rest else rest, open)
}

private fun LazyListScope.sectioned(state: WorkspaceState, bots: List<Bot>, open: (Bot) -> Unit) {
    val groups = bots.groupBy { it.section?.takeIf { s -> s.isNotBlank() } }
    groups[null]?.let { list -> items(list, key = { it.id }) { BotRow(it, state, onClick = { open(it) }) } }
    groups.filterKeys { it != null }.forEach { (section, list) ->
        item(key = "section-$section") { SectionTitle(section!!) }
        items(list, key = { it.id }) { BotRow(it, state, onClick = { open(it) }) }
    }
}

@Composable
private fun PinnedTile(bot: Bot, state: WorkspaceState, modifier: Modifier, onClick: () -> Unit) {
    val tint = BotColors.of(bot.color)
    val dusk = LocalDusk.current
    val ground = if (dusk.dark) mix(tint, Color(0xFF0B0B0C), 0.30f) else mix(tint, Color.White, 0.22f)
    val haptic = rememberHaptic()
    Box(
        modifier.fillMaxSize().background(ground).clickable { haptic(Haptic.TAP); onClick() }.padding(16.dp).testTag("tile.${bot.name}"),
    ) {
        PixelSprite(bot.body, tint, Modifier.size(56.dp).align(Alignment.TopStart), bot.mood(state), eyes = Color.White)
        if (bot.unread) Box(Modifier.align(Alignment.TopEnd).size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(bot.name, style = MaterialTheme.typography.titleMedium, color = if (dusk.dark) Color.White else MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(bot.status(state), style = MaterialTheme.typography.bodySmall, color = (if (dusk.dark) Color.White else MaterialTheme.colorScheme.onSurface).copy(alpha = 0.72f), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BotRow(bot: Bot, state: WorkspaceState, onClick: () -> Unit, dense: Boolean = false) {
    val haptic = rememberHaptic()
    val workspace by LocalModel.current.workspace.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    Box {
    Row(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = { haptic(Haptic.TAP); onClick() }, onLongClick = { haptic(Haptic.LONG); menu = true })
            .padding(horizontal = 20.dp, vertical = if (dense) 8.dp else 10.dp).testTag("row.${bot.name}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BotAvatar(bot.name, bot.body, bot.color, if (dense) 40.dp else 52.dp, mood = bot.mood(state))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(bot.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                Spacer(Modifier.weight(1f))
                Text(whenText(bot.updatedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val working = bot.mood(state) == Mood.Working
                val waiting = bot.mood(state) == Mood.Waiting
                Text(
                    bot.status(state), style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = when { waiting -> MaterialTheme.colorScheme.tertiary; working -> MaterialTheme.colorScheme.primary; else -> MaterialTheme.colorScheme.onSurfaceVariant },
                    modifier = Modifier.weight(1f),
                )
                if (bot.unread) Box(Modifier.padding(start = 8.dp).size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
            }
        }
    }
    val ws = workspace
    if (ws != null) DropdownMenu(menu, { menu = false }, offset = androidx.compose.ui.unit.DpOffset(72.dp, 0.dp)) {
        DropdownMenuItem(text = { Text(if (bot.pinned) "Unpin" else "Pin to the top") }, onClick = {
            menu = false
            ws.patchBot(bot.id, kotlinx.serialization.json.buildJsonObject { put("pinned", kotlinx.serialization.json.JsonPrimitive(!bot.pinned)) })
        })
        DropdownMenuItem(text = { Text(if (bot.unread) "Mark as read" else "Mark as unread") }, onClick = {
            menu = false
            if (bot.unread) ws.act { it.markRead(bot.id, null, bot.threadId) }
            else ws.patchBot(bot.id, kotlinx.serialization.json.buildJsonObject { put("unread", kotlinx.serialization.json.JsonPrimitive(true)) })
        })
    }
    }
}

@Composable
private fun RoomRow(room: Room, state: WorkspaceState, onClick: () -> Unit) {
    val members = room.memberIds.mapNotNull { id -> state.bots.firstOrNull { it.id == id } }
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(52.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(18.dp)), contentAlignment = Alignment.Center) {
            if (members.isEmpty()) Icon(Icons.Rounded.Groups, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            else Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                members.take(3).forEach { PixelSprite(it.body, BotColors.of(it.color), Modifier.size(18.dp)) }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(room.name.ifBlank { members.joinToString { it.name } }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                if (room.working || room.threadId in state.working) "Working…" else room.messages?.lastOrNull { !it.hidden }?.let(::preview) ?: members.joinToString { it.name },
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (room.unread) Box(Modifier.size(10.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
    }
}

private fun LazyListScope.tonal(state: WorkspaceState, pinned: List<Bot>, rest: List<Bot>, open: (Bot) -> Unit, create: () -> Unit) {
    if (pinned.isNotEmpty()) {
        item { SectionTitle("Pinned") }
        pinned.chunked(2).forEach { pair ->
            item(key = "pin-${pair.first().id}") {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    pair.forEach { bot -> TonalCard(bot, state, Modifier.weight(1f)) { open(bot) } }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
    item { Row(Modifier.padding(16.dp)) { NewBotPill(create) } }
    item {
        Column(Modifier.padding(horizontal = 12.dp).background(MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(28.dp)).padding(vertical = 6.dp)) {
            rest.forEach { bot -> BotRow(bot, state, onClick = { open(bot) }) }
        }
    }
}

@Composable
private fun TonalCard(bot: Bot, state: WorkspaceState, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier.height(150.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(28.dp)).clip(RoundedCornerShape(28.dp))
            .clickable(onClick = onClick).padding(16.dp).testTag("tile.${bot.name}"),
    ) {
        BotAvatar(bot.name, bot.body, bot.color, 48.dp, mood = bot.mood(state))
        Spacer(Modifier.weight(1f))
        Text(bot.name, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer, maxLines = 1)
        Text(bot.status(state), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f), maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

private fun LazyListScope.ink(state: WorkspaceState, bots: List<Bot>, open: (Bot) -> Unit, create: () -> Unit) {
    item { Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { NewBotPill(create) } }
    bots.forEachIndexed { index, bot ->
        item(key = bot.id) {
            Column {
                if (index > 0) Box(Modifier.padding(start = 74.dp).fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
                BotRow(bot, state, onClick = { open(bot) }, dense = true)
            }
        }
    }
}

@Composable
private fun SearchBar(onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).glass(RoundedCornerShape(30.dp)).clickable(onClick = onClick).padding(horizontal = 20.dp).testTag("home.search"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text("Search bots and chats", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
