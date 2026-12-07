package bot.dusk.nativeapp.ui.home

import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.data.Link
import bot.dusk.nativeapp.ui.common.dot
import bot.dusk.nativeapp.data.WorkspaceState
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.Room
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.avatar.Mood
import bot.dusk.nativeapp.ui.avatar.PixelSprite
import bot.dusk.nativeapp.ui.avatar.RoomAvatar
import bot.dusk.nativeapp.ui.chat.TypingDots
import bot.dusk.nativeapp.ui.chat.preview
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.pressScale
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.common.whenText
import bot.dusk.nativeapp.ui.theme.BotColors
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.theme.glass
import bot.dusk.nativeapp.ui.theme.mix

/** How the AMOLED Pixel and Ink homes differ while sharing one list. */
enum class FlatStyle { Pixel, Ink }

@Composable
private fun accent(style: FlatStyle): Color =
    if (style == FlatStyle.Ink) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.tertiary

@Composable
fun FlatHeader(
    style: FlatStyle,
    label: String,
    link: Link,
    places: List<Pair<String, String>>,
    active: String,
    photo: androidx.compose.ui.graphics.ImageBitmap?,
    switchTo: (String) -> Unit,
    addPlace: () -> Unit,
    openSettings: () -> Unit,
    createBot: () -> Unit,
) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp)) {
        HomeTopRow(
            if (style == FlatStyle.Ink) HeaderLook.Glass else HeaderLook.Solid,
            label, link, places, active, photo, Icons.Rounded.Person, switchTo, addPlace, openSettings, createBot,
        )
        if (style == FlatStyle.Pixel) {
            Text("Your bots", style = MaterialTheme.typography.displaySmall, modifier = Modifier.padding(start = 4.dp, top = 20.dp, bottom = 4.dp))
        }
    }
}

fun LazyListScope.flatHome(
    style: FlatStyle,
    state: WorkspaceState,
    pinned: List<ChatEntry>,
    entries: List<ChatEntry>,
    collapsed: Set<String>,
    toggle: (String) -> Unit,
    open: (Bot) -> Unit,
    openRoom: (Room) -> Unit,
) {
    if (pinned.isNotEmpty()) {
        if (style == FlatStyle.Pixel) item(key = "pinned") { PixelCarousel(pinned, state, open, openRoom) }
        else {
            item(key = "pinned-label") { Label("Pinned") }
            item(key = "pinned") {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("home.pinned")) {
                    items(pinned, key = { it.key }) { entry ->
                        when (entry) {
                            is ChatEntry.OfBot -> BareTile(entry.bot, state) { open(entry.bot) }
                            is ChatEntry.OfRoom -> BareRoomTile(entry.room, state) { openRoom(entry.room) }
                        }
                    }
                }
            }
        }
    }
    val bots = state.bots.count { !it.hidden }
    item(key = "chats-label") {
        Row(Modifier.fillMaxWidth().padding(end = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Label("Chats") }
            if (style == FlatStyle.Pixel) {
                val rooms = state.rooms.size
                val text = listOfNotNull(
                    if (bots == 1) "1 bot" else "$bots bots",
                    if (rooms == 0) null else if (rooms == 1) "1 room" else "$rooms rooms",
                ).joinToString(" · ")
                Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 14.dp))
            }
        }
    }
    entries.filter { it.section == null }.forEach { entry ->
        item(key = entry.key) { FlatRow(entry, state, style, open, openRoom, Modifier.animateItem()) }
    }
    entries.filter { it.section != null }.groupBy { it.section!! }.forEach { (name, list) ->
        val expanded = name !in collapsed
        item(key = "folder-$name") { FlatFolder(name, list, expanded, style, Modifier.animateItem()) { toggle(name) } }
        if (expanded) list.forEach { entry ->
            item(key = "$name/${entry.key}") { FlatRow(entry, state, style, open, openRoom, Modifier.animateItem()) }
        }
    }
}

@Composable
private fun Label(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 20.dp, top = 14.dp, bottom = 6.dp))
}

@Composable
private fun PixelCarousel(pinned: List<ChatEntry>, state: WorkspaceState, open: (Bot) -> Unit, openRoom: (Room) -> Unit) {
    val carousel = rememberCarouselState { pinned.size }
    HorizontalMultiBrowseCarousel(
        state = carousel,
        preferredItemWidth = 220.dp,
        itemSpacing = 10.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().height(196.dp).padding(top = 12.dp).testTag("home.carousel"),
    ) { index ->
        when (val entry = pinned[index]) {
            is ChatEntry.OfBot -> PixelTile(entry.bot, state, Modifier.maskClip(RoundedCornerShape(32.dp))) { open(entry.bot) }
            is ChatEntry.OfRoom -> PixelRoomTile(entry.room, state, Modifier.maskClip(RoundedCornerShape(32.dp))) { openRoom(entry.room) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PixelTile(bot: Bot, state: WorkspaceState, modifier: Modifier, onClick: () -> Unit) {
    val tint = BotColors.of(bot.color)
    val dusk = LocalDusk.current
    val ground = if (dusk.dark) mix(tint, Color(0xFF0B0B0C), 0.30f) else mix(tint, Color.White, 0.22f)
    val ink = if (dusk.dark) Color.White else MaterialTheme.colorScheme.onSurface
    val haptic = rememberHaptic()
    var menu by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    Box(
        modifier.fillMaxSize().pressScale(press, 0.96f).background(ground)
            .combinedClickable(press, LocalIndication.current, onClick = { haptic(Haptic.TAP); onClick() }, onLongClick = { haptic(Haptic.LONG); menu = true })
            .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp).testTag("tile.${bot.name}"),
    ) {
        PixelSprite(bot.body, tint, Modifier.size(64.dp).align(Alignment.TopStart), bot.mood(state), eyes = Color.White)
        if (bot.mood(state) == Mood.Working) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).size(18.dp), color = ink, strokeWidth = 2.dp)
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(bot.name, style = MaterialTheme.typography.headlineMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val unread = bot.unreadChats()
            val sub = when {
                bot.waitingOnYou -> "Needs you"
                unread > 0 -> "$unread new"
                bot.mood(state) == Mood.Working -> "Working…"
                else -> bot.title.ifBlank { bot.description }
            }
            if (sub.isNotBlank()) {
                val subColor = if (dusk.dark) mix(tint, Color.White, 0.55f) else mix(tint, Color.Black, 0.45f)
                Text(sub, style = MaterialTheme.typography.bodyLarge, color = subColor, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        BotMenu(bot, menu) { menu = false }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PixelRoomTile(room: Room, state: WorkspaceState, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val haptic = rememberHaptic()
    var menu by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val members = room.members(state)
    val working = room.working || room.threadId in state.working
    Box(
        modifier.fillMaxSize().pressScale(press, 0.96f).background(scheme.surfaceContainerHigh)
            .combinedClickable(press, LocalIndication.current, onClick = { haptic(Haptic.TAP); onClick() }, onLongClick = { haptic(Haptic.LONG); menu = true })
            .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 18.dp).testTag("tile.room.${room.name}"),
    ) {
        RoomAvatar(members, 64.dp, Modifier.align(Alignment.TopStart))
        if (working) CircularProgressIndicator(Modifier.align(Alignment.TopEnd).size(18.dp), color = scheme.onSurface, strokeWidth = 2.dp)
        Column(Modifier.align(Alignment.BottomStart)) {
            Text(room.title(members), style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = when {
                working -> "Working…"
                room.unread -> "New messages"
                else -> members.joinToString { it.name }
            }
            Text(sub, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        RoomMenu(room, menu) { menu = false }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BareRoomTile(room: Room, state: WorkspaceState, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    var menu by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val members = room.members(state)
    Column(
        Modifier.width(86.dp).pressScale(press, 0.9f).clip(RoundedCornerShape(20.dp))
            .combinedClickable(press, LocalIndication.current, role = Role.Button, onClick = { haptic(Haptic.TAP); onClick() }, onLongClick = { haptic(Haptic.LONG); menu = true })
            .padding(vertical = 8.dp).testTag("tile.room.${room.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            RoomAvatar(members, 52.dp)
            if (room.unread) Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(11.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
        }
        Spacer(Modifier.height(8.dp))
        Text(
            room.title(members), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            fontWeight = if (room.unread) FontWeight.Bold else FontWeight.Normal,
        )
        RoomMenu(room, menu) { menu = false }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BareTile(bot: Bot, state: WorkspaceState, onClick: () -> Unit) {
    val haptic = rememberHaptic()
    var menu by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val unread = bot.unreadChats() > 0
    Column(
        Modifier.width(86.dp).pressScale(press, 0.9f).clip(RoundedCornerShape(20.dp))
            .combinedClickable(press, LocalIndication.current, role = Role.Button, onClick = { haptic(Haptic.TAP); onClick() }, onLongClick = { haptic(Haptic.LONG); menu = true })
            .padding(vertical = 8.dp).testTag("tile.${bot.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
            PixelSprite(bot.body, BotColors.of(bot.color), Modifier.size(52.dp), bot.mood(state))
            when {
                bot.mood(state) == Mood.Working -> CircularProgressIndicator(Modifier.align(Alignment.TopEnd).size(14.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onSurface)
                unread -> Box(Modifier.align(Alignment.TopEnd).offset(x = 4.dp, y = (-4).dp).size(11.dp).background(MaterialTheme.colorScheme.onSurface, CircleShape))
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            bot.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            fontWeight = if (unread) FontWeight.Bold else FontWeight.Normal,
        )
        BotMenu(bot, menu) { menu = false }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FlatRow(entry: ChatEntry, state: WorkspaceState, style: FlatStyle, open: (Bot) -> Unit, openRoom: (Room) -> Unit, modifier: Modifier = Modifier) {
    val haptic = rememberHaptic()
    var menu by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    val home = LocalHome.current
    val picked = entry.key in home.selected
    val pick = animateFloatAsState(if (picked) 1f else 0f, tween(200), label = "picked")
    val pickColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
    Box(modifier.pressScale(press, 0.98f).drawBehind { if (pick.value > 0f) drawRect(pickColor.copy(alpha = pickColor.alpha * pick.value)) }) {
        Row(
            Modifier.fillMaxWidth()
                .combinedClickable(
                    interactionSource = press,
                    indication = LocalIndication.current,
                    role = Role.Button,
                    onClick = {
                        haptic(Haptic.TAP)
                        if (home.selecting) home.toggle(entry.key)
                        else when (entry) { is ChatEntry.OfBot -> open(entry.bot); is ChatEntry.OfRoom -> openRoom(entry.room) }
                    },
                    onLongClick = {
                        haptic(Haptic.LONG)
                        if (home.selecting) home.toggle(entry.key) else menu = true
                    },
                )
                .semantics { if (home.selecting) selected = picked }
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .testTag(when (entry) { is ChatEntry.OfBot -> "row.${entry.bot.name}"; is ChatEntry.OfRoom -> "room.${entry.room.name}" }),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (entry) {
                is ChatEntry.OfBot -> BotLine(entry.bot, state, style)
                is ChatEntry.OfRoom -> RoomLine(entry.room, state, style)
            }
            if (home.selecting) SelectMark(picked)
        }
        when (entry) {
            is ChatEntry.OfBot -> BotMenu(entry.bot, menu) { menu = false }
            is ChatEntry.OfRoom -> RoomMenu(entry.room, menu) { menu = false }
        }
    }
}

@Composable
private fun Face(bot: Bot, state: WorkspaceState, style: FlatStyle) {
    if (style == FlatStyle.Pixel) BotAvatar(bot.name, bot.body, bot.color, 56.dp, mood = bot.mood(state))
    else Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { PixelSprite(bot.body, BotColors.of(bot.color), Modifier.size(44.dp), bot.mood(state)) }
}

@Composable
private fun RowScope.BotLine(bot: Bot, state: WorkspaceState, style: FlatStyle) {
    val scheme = MaterialTheme.colorScheme
    val mood = bot.mood(state)
    val unread = bot.unreadChats()
    Face(bot, state, style)
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        Title(bot.name, whenText(bot.updatedAt))
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val last = bot.messages?.lastOrNull { !it.hidden && it.kind != "activity" }?.let(::preview) ?: bot.description.ifBlank { "Say hello" }
            when (mood) {
                Mood.Waiting -> Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = scheme.onSurface)) { append("Needs you") }
                        append(" · ")
                        append(last)
                    },
                    style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Mood.Working -> {
                    TypingDots(scheme.onSurfaceVariant, dot = 5)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        bot.task?.title?.takeIf { it.isNotBlank() } ?: "working…", style = MaterialTheme.typography.bodyLarge,
                        color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    )
                }
                else -> Text(last, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            }
            Unread(unread, style)
        }
    }
}

@Composable
private fun RowScope.RoomLine(room: Room, state: WorkspaceState, style: FlatStyle) {
    val scheme = MaterialTheme.colorScheme
    val members = room.memberIds.mapNotNull { id -> state.bots.firstOrNull { it.id == id } }
    RoomAvatar(members, 56.dp)
    Spacer(Modifier.width(16.dp))
    Column(Modifier.weight(1f)) {
        val at = room.messages?.lastOrNull { !it.hidden }?.at ?: room.createdAt
        Title(room.name.ifBlank { members.joinToString { it.name } }, whenText(at))
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val last = room.messages?.lastOrNull { !it.hidden && it.kind != "activity" }
            val speaker = last?.from?.let { id -> state.bots.firstOrNull { it.id == id }?.name }
            val working = room.working || room.threadId in state.working
            if (working) {
                TypingDots(scheme.onSurfaceVariant, dot = 5)
                Spacer(Modifier.width(8.dp))
            }
            val text = when {
                working -> "working…"
                last == null -> members.joinToString { it.name }
                speaker != null && !last.isUser -> "$speaker: ${preview(last)}"
                else -> preview(last)
            }
            Text(text, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Unread(if (room.unread) 1 else 0, style)
        }
    }
}

@Composable
private fun Title(name: String, time: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Text(time, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun Unread(count: Int, style: FlatStyle) {
    if (count <= 0) return
    val color = accent(style)
    val on = if (style == FlatStyle.Ink) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.onTertiary
    if (count == 1) Box(Modifier.padding(start = 10.dp).size(12.dp).background(color, CircleShape))
    else Box(
        Modifier.padding(start = 10.dp).height(26.dp).widthIn(min = 26.dp).background(color, CircleShape).padding(horizontal = 7.dp),
        contentAlignment = Alignment.Center,
    ) { Text(if (count > 99) "99+" else "$count", style = MaterialTheme.typography.labelLarge, color = on) }
}

@Composable
private fun FlatFolder(name: String, entries: List<ChatEntry>, expanded: Boolean, style: FlatStyle, modifier: Modifier = Modifier, onToggle: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val turn by animateFloatAsState(if (expanded) 90f else 0f, label = "folder")
    val unread = entries.count { (it is ChatEntry.OfBot && it.bot.unread) || (it is ChatEntry.OfRoom && it.room.unread) }
    Row(
        modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = if (expanded) "Collapse $name" else "Expand $name", onClick = onToggle)
            .padding(start = 22.dp, end = 16.dp, top = 16.dp, bottom = 16.dp).testTag("folder.$name"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Folder, null, tint = scheme.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            if (unread > 0) "$unread unread" else if (entries.size == 1) "1 chat" else "${entries.size} chats",
            style = MaterialTheme.typography.labelLarge, color = if (unread > 0) scheme.onSurface else scheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.rotate(turn), tint = scheme.onSurfaceVariant)
    }
}
