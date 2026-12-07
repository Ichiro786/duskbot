package bot.dusk.nativeapp.ui.home

import bot.dusk.nativeapp.ui.rooms.NewRoomSheet
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.runtime.CompositionLocalProvider
import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.rounded.MarkChatUnread
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.PushPin
import bot.dusk.nativeapp.ui.common.MenuDivider
import bot.dusk.nativeapp.ui.common.MenuHeader
import bot.dusk.nativeapp.ui.common.MenuAction
import bot.dusk.nativeapp.ui.common.GlassDropdown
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
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import bot.dusk.nativeapp.ui.common.pressScale
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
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
    val account by model.account.collectAsStateWithLifecycle()
    val ws = workspace ?: return Empty("No workspace", "Pair this phone with a computer or server.", Modifier.fillMaxSize()) {
        TextButton(onClick = addPlace) { Text("Pair a workspace") }
    }
    val state by ws.state.collectAsStateWithLifecycle()
    val preset = LocalDusk.current.home
    val haze = LocalHaze.current
    val pinned = state.bots.filter { it.pinned && !it.hidden }
    val home = remember(ws) { HomeControl() }
    BackHandler(enabled = home.selecting || home.reordering) { home.clear(); home.reordering = false }
    val open: (Bot) -> Unit = { bot -> openBot(bot.id) }
    val placeList = places?.places?.map { it.place.id to it.shown }.orEmpty()
    var collapsed by rememberSaveable { mutableStateOf(listOf<String>()) }
    val tonal = preset == Preset.Tonal
    val ground = if (tonal && !LocalDusk.current.dark) MaterialTheme.colorScheme.surfaceContainer else MaterialTheme.colorScheme.background

    CompositionLocalProvider(LocalHome provides home) {
    Box(Modifier.fillMaxSize().background(ground).testTag("home")) {
        LazyColumn(
            Modifier.fillMaxSize().let { if (haze != null) it.hazeSource(haze) else it },
            contentPadding = PaddingValues(
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding(),
                bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 112.dp,
            ),
        ) {
            item {
                if (tonal) TonalHeader(ws.saved.shown, state.link, placeList, ws.saved.place.id, account.photo, model::switchTo, addPlace, openSettings, createBot)
                else FlatHeader(
                    if (preset == Preset.Ink) FlatStyle.Ink else FlatStyle.Pixel,
                    ws.saved.shown, state.link, placeList, ws.saved.place.id, account.photo, model::switchTo, addPlace, openSettings, createBot,
                )
            }
            item { ConnectionBanner(state.link, ws.saved.shown, ws::retry, ws::wake) }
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
            } else {
                val toggle = { name: String -> collapsed = if (name in collapsed) collapsed - name else collapsed + name }
                val enter = { room: Room -> openRoom(room.id) }
                val tiles = if (home.reordering && pinned.size > 1) {
                    item(key = "reorder") { PinnedReorder(pinned, ws::reorder) { home.reordering = false } }
                    emptyList<Bot>()
                } else pinned
                when (preset) {
                    Preset.Tonal -> tonalHome(state, tiles, collapsed.toSet(), toggle, open, enter)
                    Preset.Amoled -> flatHome(FlatStyle.Pixel, state, tiles, collapsed.toSet(), toggle, open, enter)
                    Preset.Ink -> flatHome(FlatStyle.Ink, state, tiles, collapsed.toSet(), toggle, open, enter)
                }
            }
        }
        if (home.selecting) SelectionBar(ws, state, home, Modifier.align(Alignment.BottomCenter))
        else SearchBar(if (preset == Preset.Ink) "Search" else "Search chats and messages", openSearch, Modifier.align(Alignment.BottomCenter))
    }
    home.newRoom?.let { chosen ->
        NewRoomSheet(ws, state.bots.filter { !it.hidden }, chosen, onDismiss = { home.newRoom = null }) { room ->
            home.newRoom = null
            openRoom(room.id)
        }
    }
    }
}

@Composable
fun PlaceMenu(expanded: Boolean, places: List<Pair<String, String>>, active: String, switchTo: (String) -> Unit, addPlace: () -> Unit, onDismiss: () -> Unit) {
    GlassDropdown(expanded, onDismiss, tag = "home.places") {
        listOf(MenuHeader("Workspaces")) +
            places.map { (id, name) -> MenuAction(name, null, "home.place.$id", selected = id == active) { switchTo(id) } } +
            listOf(MenuDivider, MenuAction("Pair another workspace", Icons.Rounded.Add, "home.place.add") { addPlace() })
    }
}

@Composable
fun BotMenu(bot: Bot, expanded: Boolean, onDismiss: () -> Unit) {
    val workspace by LocalModel.current.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return
    val home = LocalHome.current
    GlassDropdown(expanded, onDismiss, tag = "home.bot.menu") {
        val pinnedCount = ws.state.value.bots.count { it.pinned && !it.hidden }
        listOfNotNull(
            MenuAction(if (bot.pinned) "Unpin" else "Pin to the top", Icons.Rounded.PushPin, "home.bot.pin") {
                ws.patchBot(bot.id, buildJsonObject { put("pinned", JsonPrimitive(!bot.pinned)) })
            },
            MenuAction(if (bot.unread) "Mark as read" else "Mark as unread", if (bot.unread) Icons.Rounded.MarkChatRead else Icons.Rounded.MarkChatUnread, "home.bot.unread") {
                if (bot.unread) ws.act { it.markRead(bot.id, null, bot.threadId) }
                else ws.patchBot(bot.id, buildJsonObject { put("unread", JsonPrimitive(true)) })
            },
            if (bot.pinned && pinnedCount > 1) MenuAction("Reorder pinned", Icons.Rounded.SwapVert, "home.bot.reorder") { home.reordering = true } else null,
            if (!bot.pinned) MenuAction("Select", Icons.Rounded.CheckCircle, "home.bot.select") { home.toggle(bot.id) } else null,
            MenuDivider,
            MenuAction("New room with ${bot.name}", Icons.Rounded.GroupAdd, "home.bot.room") { home.newRoom = setOf(bot.id) },
        )
    }
}

@Composable
private fun SearchBar(label: String, onClick: () -> Unit, modifier: Modifier) {
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).glass(RoundedCornerShape(30.dp)).clickable(onClick = onClick).padding(horizontal = 20.dp).testTag("home.search"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
