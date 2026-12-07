package bot.dusk.nativeapp.ui.chat

import bot.dusk.nativeapp.ui.rooms.RoomSheet
import bot.dusk.nativeapp.ui.common.DialogField
import bot.dusk.nativeapp.ui.common.DialogAction
import bot.dusk.nativeapp.ui.common.GlassDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Reply
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.Alignment
import bot.dusk.nativeapp.ui.computer.ComputerSheet
import bot.dusk.nativeapp.ui.computer.opensBrowserDirectly
import androidx.compose.ui.geometry.Rect
import androidx.compose.material.icons.rounded.Image
import bot.dusk.nativeapp.protocol.pinnedMessageId
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.Link
import bot.dusk.nativeapp.data.takesMessages
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.data.WorkspaceState
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.protocol.Task
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.common.GlassSheet
import bot.dusk.nativeapp.ui.common.ConnectionBanner
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassIconButton
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.common.whenText
import bot.dusk.nativeapp.ui.home.mood
import bot.dusk.nativeapp.ui.home.status
import bot.dusk.nativeapp.ui.theme.LocalHaze
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.data.Preset
import bot.dusk.nativeapp.ui.theme.glass
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class Pending(val message: Message, val file: FileRef)

@Composable
fun ChatScreen(
    model: AppModel,
    botId: String?,
    roomId: String?,
    thread: String?,
    focusMessage: String?,
    onBack: () -> Unit,
    openProfile: () -> Unit,
    openBrowser: (String?) -> Unit = {},
) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val state by ws.state.collectAsStateWithLifecycle()
    val bot = botId?.let { id -> state.bots.firstOrNull { it.id == id } }
    val room = roomId?.let { id -> state.rooms.firstOrNull { it.id == id } }
    if (bot == null && room == null) {
        if (!state.loaded) return Loading(Modifier.fillMaxSize())
        return Box(Modifier.fillMaxSize().statusBarsPadding()) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.padding(12.dp))
            Empty(if (botId != null) "This bot is gone" else "This room is gone", "It was removed on the computer.", Modifier.align(Alignment.Center))
        }
    }
    val threadId = bot?.threadId ?: room!!.threadId
    val messages = bot?.messages ?: room?.messages
    val online = state.link is Link.Online
    val composer = remember(threadId) { ComposerState() }

    LaunchedEffect(Unit) { model.takeShared()?.let { composer.insert(it) } }

    var asked by remember { mutableStateOf(false) }
    LaunchedEffect(thread, bot?.id, online) {
        if (!asked && online && bot != null && thread != null && bot.threadId != thread && bot.tasks.any { it.threadId == thread }) {
            asked = true
            ws.loadThread(bot.id, thread)
        }
    }
    LaunchedEffect(threadId, messages == null, online) {
        if (messages == null && online) {
            if (bot != null) ws.loadThread(bot.id, threadId) else if (room != null) ws.loadRoom(room.id, threadId)
        }
    }
    val unread = bot?.unread ?: room?.unread ?: false
    LaunchedEffect(threadId, unread, online) {
        if (unread && online) ws.act { it.markRead(bot?.id, room?.id, threadId) }
    }

    Conversation(model, ws, state, bot, room?.name, room?.memberIds.orEmpty(), threadId, messages, composer, focusMessage, onBack, openProfile, openBrowser)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Conversation(
    model: AppModel,
    ws: Workspace,
    state: WorkspaceState,
    bot: Bot?,
    roomName: String?,
    members: List<String>,
    threadId: String,
    messages: List<Message>?,
    composer: ComposerState,
    focusMessage: String?,
    onBack: () -> Unit,
    openProfile: () -> Unit,
    openBrowser: (String?) -> Unit,
) {
    val haze = LocalHaze.current
    val snackbar = LocalSnackbar.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val list = rememberLazyListState()
    val online = state.link is Link.Online
    val working = threadId in state.working || bot?.busy == true
    val live = state.streaming[threadId]
    val entries = remember(messages) { timeline(messages.orEmpty()).asReversed() }
    val reader = rememberReader()
    val hasMore = if (bot != null) bot.hasMore && threadId !in state.noOlder else threadId !in state.noOlder && !messages.isNullOrEmpty()
    val loadingOlder = threadId in state.olderLoading
    val showLive = live != null || working
    val speakers = remember(state.bots, members) {
        state.bots.filter { bot == null && it.id in members }.associate { it.id to Triple(it.name, it.body, it.color) }
    }

    var composerHeight by remember { mutableIntStateOf(0) }
    val still = LocalDusk.current.reducedMotion
    val bottomPad by animateDpAsState(with(density) { composerHeight.toDp() } + 8.dp, spring(stiffness = Spring.StiffnessMediumLow), label = "composer")
    val openedAt = remember(threadId) { System.currentTimeMillis() }
    val initial = remember(threadId, messages == null) { messages?.mapTo(HashSet()) { it.id } }
    val handoff = remember(threadId) { IntArray(1) }
    val played = remember(threadId) { HashSet<String>() }
    val arrived = remember(threadId, messages, initial) { arrivals(messages, initial, openedAt) }
    var held by remember { mutableStateOf<Pair<Message, Rect>?>(null) }
    var selecting by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<Message?>(null) }
    var focus by remember { mutableStateOf(focusMessage?.let { it to 0 }) }
    val places = remember(threadId) { HashMap<String, LayoutCoordinates>() }
    val roomId = if (bot == null) roomIdOf(state, threadId) else null
    val pinnedId = bot?.pinnedMessageId ?: state.rooms.firstOrNull { it.id == roomId }?.pinnedMessageId
    val pinned = pinnedId?.let { id -> messages?.firstOrNull { it.id == id } }
    var viewing by remember { mutableStateOf<String?>(null) }
    var tasksOpen by remember { mutableStateOf(false) }
    var modelOpen by remember { mutableStateOf(false) }
    var roomOpen by remember { mutableStateOf(false) }
    val memberBots = remember(state.bots, members) { members.mapNotNull { id -> state.bots.firstOrNull { it.id == id } } }
    var computerOpen by remember { mutableStateOf(false) }
    val cloudHome by produceState(false, ws.client) { value = runCatching { ws.client?.cloudHome() == true }.getOrDefault(false) }
    val openComputer: (() -> Unit)? = bot?.takeIf { it.hasBrowser || it.computer != "off" }?.let { b ->
        { if (opensBrowserDirectly(b, cloudHome)) openBrowser(threadId) else computerOpen = true }
    }
    var highlighted by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf<Pending?>(null) }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri: Uri? ->
        val target = pending ?: return@rememberLauncherForActivityResult
        pending = null
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val client = ws.client ?: throw IllegalStateException("Not connected")
                val bytes = client.fileBytes(threadId, target.message.id, target.file.path)
                withContext(Dispatchers.IO) { context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } }
                snackbar.showSnackbar("Saved ${target.file.name}")
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                snackbar.showSnackbar("Couldn't save ${target.file.name}")
            }
        }
    }

    val canPage by rememberUpdatedState(hasMore && !loadingOlder)
    LaunchedEffect(list, threadId) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index to list.layoutInfo.totalItemsCount }
            .distinctUntilChanged()
            .collect { (last, total) -> if (last != null && total > 0 && last >= total - 4 && canPage) ws.loadOlder(threadId) }
    }
    LaunchedEffect(focus, entries.size) {
        val target = focus?.first ?: return@LaunchedEffect
        val at = entries.indexOfFirst { entry -> entry.first.id == target || entry is Entry.Steps && entry.steps.any { it.id == target } }
        if (at >= 0) {
            list.scrollToItem(at + if (showLive) 1 else 0)
            highlighted = target
            delay(2_500)
            highlighted = null
        } else if (hasMore && !loadingOlder && entries.isNotEmpty()) ws.loadOlder(threadId)
    }
    val newest = messages?.lastOrNull()?.id
    val bottomOf = remember(threadId) { arrayOfNulls<String>(1) }
    SideEffect {
        val now = "$newest/$showLive"
        if (bottomOf[0] != now) {
            bottomOf[0] = now
            if (list.firstVisibleItemIndex == 0) list.requestScrollToItem(0)
        }
    }
    LaunchedEffect(newest) {
        if (list.firstVisibleItemIndex in 1..2) list.animateScrollToItem(0)
    }
    val scrolledUnder by remember { derivedStateOf { list.canScrollForward } }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).imePadding().testTag("chat")) {
        when {
            messages == null -> Loading(Modifier.fillMaxSize())
            else -> LazyColumn(
                Modifier.fillMaxSize().let { if (haze != null) it.hazeSource(haze) else it }.testTag("transcript"),
                state = list,
                reverseLayout = true,
                contentPadding = PaddingValues(
                    top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 84.dp + if (pinnedId != null) 60.dp else 0.dp,
                    bottom = bottomPad,
                ),
            ) {
                if (showLive) item(key = "live") {
                    LiveBubble(live, bot?.body, bot?.color, onShown = { handoff[0] = it }, modifier = Modifier.listMotion(this, still))
                }
                val latestReply = if (showLive) null else latestReply(entries)
                items(entries, key = { it.key }) { entry ->
                    val message = entry.first
                    val isNew = remember(entry.key) { message.id in arrived && played.add(entry.key) }
                    val takesOver = remember(entry.key) { if (isNew && !message.isUser && entry is Entry.One) handoff[0].also { handoff[0] = 0 } else 0 }
                    Column(
                        Modifier.listMotion(this, still).let { if (entry === entries.firstOrNull()) it.animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)) else it }
                            .arrive(isNew && takesOver == 0, rise = if (message.isUser) 18.dp else 10.dp, origin = if (message.isUser) TransformOrigin(1f, 1f) else TransformOrigin(0f, 1f)),
                    ) {
                    entry.opensAt?.let { SessionLabel(it) }
                    when {
                        entry is Entry.Steps -> StepsChip(entry.steps, running = working && entry === entries.firstOrNull())
                        message.card != null -> CardView(message, ws, bot?.id, threadId)
                        else -> SwipeToReply(
                            enabled = online && !message.id.startsWith(Workspace.LOCAL),
                            mine = message.isUser,
                            onReply = { composer.replyTo = message; composer.editing = null },
                        ) { Bubble(
                            message, ws, bot?.id, threadId,
                            speaker = message.from?.let { speakers[it] },
                            failed = message.sendId != null && message.sendId in state.failedSends,
                            onLong = { m, at -> haptic(Haptic.LONG); held = m to at },
                            onOpenImage = { viewing = it },
                            onDownload = { m, file -> pending = Pending(m, file); save.launch(file.name) },
                            onRetry = { m -> ws.send(bot?.id, if (bot == null) roomIdOf(state, threadId) else null, threadId, m.text, sendId = m.sendId ?: java.util.UUID.randomUUID().toString()) },
                            onDiscard = { m -> m.sendId?.let { ws.discardFailed(threadId, it) } },
                            highlighted = highlighted == message.id,
                            revealFrom = if (isNew && !message.isUser) takesOver else null,
                            held = held?.first?.id == message.id,
                            onReact = if (online && !message.id.startsWith(Workspace.LOCAL)) { emoji -> haptic(Haptic.CONFIRM); ws.react(threadId, message, emoji) } else null,
                            places = places,
                        ) }
                    }
                    AnimatedVisibility(message == latestReply, enter = fadeIn(tween(280, delayMillis = 120)) + expandVertically(), exit = fadeOut(tween(120)) + shrinkVertically()) {
                        ReplyActions(
                            message, reader,
                            onCopy = { clipboard.setText(AnnotatedString(splitAttachments(message.text).text)); scope.launch { snackbar.showSnackbar("Copied") } },
                            onShare = { shareText(context, splitAttachments(message.text).text) },
                            onMore = { held = message to boundsOf(places[message.id]) },
                        )
                    }
                    }
                }
                if (loadingOlder) item(key = "older") { Box(Modifier.listMotion(this, still).fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(32.dp)) } }
                if (entries.isEmpty() && !showLive) item(key = "empty") {
                    Empty(bot?.let { "Say hello to ${it.name}" } ?: "Say hello", bot?.description?.ifBlank { null } ?: "Messages you send here go to the computer this phone is paired with.", Modifier.fillMaxWidth())
                }
            }
        }

        Column(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            ChatBar(
                LocalDusk.current.chat, state, bot, roomName, memberBots, onBack, if (bot != null) openProfile else { { roomOpen = true } },
                openTasks = { tasksOpen = true }, newTask = { bot?.let { ws.newTask(it.id) } }, openComputer = openComputer,
                shareChat = messages?.takeIf { list -> list.any { !it.hidden && it.text.isNotBlank() } }?.let { list -> { shareText(context, transcript(list, bot?.name, memberBots)) } },
                scrolledUnder = { scrolledUnder },
            )
            ConnectionBanner(state.link, ws.saved.shown, ws::retry, ws::wake)
            AnimatedVisibility(pinnedId != null, enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
                PinnedBar(
                    pinned?.let { splitAttachments(it.text).text } ?: "Pinned message",
                    onOpen = { pinnedId?.let { id -> focus = id to (focus?.second ?: 0) + 1 } },
                    onUnpin = if (online) { { haptic(Haptic.TAP); ws.pin(bot?.id, roomId, threadId, null) } } else null,
                )
            }
        }

        val away by remember { derivedStateOf { list.firstVisibleItemIndex > 3 } }
        AnimatedVisibility(
            away, Modifier.align(Alignment.BottomCenter).padding(bottom = with(density) { composerHeight.toDp() } + 8.dp),
            enter = fadeIn() + scaleIn(initialScale = 0.6f), exit = fadeOut() + scaleOut(targetScale = 0.6f),
        ) {
            GlassIconButton(Icons.Rounded.KeyboardArrowDown, "Jump to latest", { scope.launch { list.animateScrollToItem(0) } }, size = 40)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().onSizeChanged { composerHeight = it.height }.navigationBarsPadding()) {
            Composer(
                composer, ws, model.settings, bot?.id, if (bot == null) roomIdOf(state, threadId) else null, threadId,
                working = working, online = state.link.takesMessages,
                placeholder = bot?.let { "Message ${it.name}" } ?: "Message ${roomName ?: "the room"}",
                onSent = { scope.launch { list.animateScrollToItem(0) } },
                members = memberBots,
                model = bot?.model,
                onModel = if (bot != null) ({ modelOpen = true }) else null,
            )
        }

        held?.let { (message, at) ->
            val split = remember(message.text) { splitAttachments(message.text) }
            val full = split.text + split.pastes.joinToString("") { "\n\n```\n$it\n```" }
            val local = message.id.startsWith(Workspace.LOCAL)
            val lastBotText = remember(messages) { messages?.lastOrNull { !it.isUser && it.kind == "text" && it.text.isNotBlank() }?.id }
            val acts = actsFor(message, split.text, botChat = bot != null, lastBotText = lastBotText, busy = working, pinnedId = pinnedId, online = online)
            fun copy(text: String, what: String) { clipboard.setText(AnnotatedString(text)); scope.launch { snackbar.showSnackbar("$what copied") } }
            fun run(act: Act) {
                when (act) {
                    Act.Reply -> { composer.replyTo = message; composer.editing = null }
                    Act.Copy -> copy(split.text, "Message")
                    Act.Select -> selecting = full
                    Act.Share -> shareText(context, split.text)
                    Act.ReadAloud -> reader.toggle(message)
                    Act.Regenerate -> if (bot != null) lastUserBefore(messages.orEmpty(), message)?.let { ws.regenerate(bot.id, threadId, it) }
                    Act.Edit -> composer.startEdit(message)
                    Act.DeleteDown -> deleting = message
                    Act.Pin -> { ws.pin(bot?.id, roomId, threadId, message.id); scope.launch { snackbar.showSnackbar("Pinned") } }
                    Act.Unpin -> ws.pin(bot?.id, roomId, threadId, null)
                    Act.Report -> {
                        val (to, subject, body) = reportMail(message, split.text)
                        val uri = Uri.parse("mailto:$to?subject=${Uri.encode(subject)}&body=${Uri.encode(body)}")
                        runCatching { context.startActivity(Intent(Intent.ACTION_SENDTO, uri)) }.onFailure { scope.launch { snackbar.showSnackbar("No email app to send the report") } }
                    }
                }
            }
            val links = remember(full) { linksIn(full) }
            val code = remember(full) { codeIn(full) }
            val contextual = buildList {
                links.take(3).forEach { link ->
                    val host = Uri.parse(link).host?.removePrefix("www.") ?: "link"
                    add(MenuItem("Open $host", MenuIcons.open, "link.open") { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link))) } })
                }
                if (links.size == 1) {
                    add(MenuItem("Copy link", MenuIcons.link, "link.copy") { copy(links[0], "Link") })
                    add(MenuItem("Share link", Icons.Rounded.Share, "link.share") { shareText(context, links[0]) })
                } else if (links.size > 1) add(MenuItem("Copy links", MenuIcons.link, "link.copy") { copy(links.joinToString("\n"), "Links") })
                if (code.isNotEmpty()) add(MenuItem(if (code.size == 1) "Copy code" else "Copy all code", MenuIcons.code, "code.copy") { copy(code.joinToString("\n\n"), "Code") })
                split.images.take(2).forEach { image -> add(MenuItem("Open image", Icons.Rounded.Image, "image.open") { viewing = image.path }) }
                if (!local) split.files.take(3).forEach { file -> add(MenuItem("Save ${file.name}", MenuIcons.save, "file.save") { pending = Pending(message, file); save.launch(file.name) }) }
            }
            val reading = reader.speaking == message.id
            fun item(act: Act) = MenuItem(if (act == Act.ReadAloud && reading) "Stop reading" else act.label, act.icon(reading), act.name, act == Act.DeleteDown || act == Act.Report) { run(act) }
            MessageMenu(
                Held(message.id, at),
                mine = message.isUser,
                reactions = if (online && !local) message.mine else null,
                groups = listOf(contextual, acts.filter { it != Act.DeleteDown && it != Act.Report }.map(::item), acts.filter { it == Act.DeleteDown || it == Act.Report }.map(::item)),
                onReact = { emoji -> ws.react(threadId, message, emoji) },
                onDismiss = { held = null },
            ) {
                if (full.isNotBlank()) BubbleBody(full, message.isUser, false)
                else FileChip(split.files.firstOrNull()?.name ?: split.images.firstOrNull()?.name ?: "Attachment", null)
            }
        }

        viewing?.let { path -> ImageViewer(ws, path) { viewing = null } }
        selecting?.let { text -> SelectTextPage(text) { selecting = null } }
        if (computerOpen && bot != null) ComputerSheet(bot, cloudHome, onDismiss = { computerOpen = false }, watchBrowser = { openBrowser(threadId) })
        if (tasksOpen && bot != null) TasksSheet(ws, bot, onDismiss = { tasksOpen = false })
        if (modelOpen && bot != null) ModelSheet(ws, bot, threadId, onDismiss = { modelOpen = false })
        val room = if (bot == null) state.rooms.firstOrNull { it.threadId == threadId } else null
        if (roomOpen && room != null) RoomSheet(ws, room, memberBots, canEdit = ws.saved.place.admin, onDismiss = { roomOpen = false })
    }

    deleting?.let { message ->
        GlassDialog(
            "Delete from here down?",
            "This message and everything after it leave the chat, and the bot won't see them when it next replies.",
            onDismiss = { deleting = null },
            confirm = DialogAction("Delete", "delete.confirm", destructive = true) { bot?.let { ws.truncate(it.id, threadId, message) }; haptic(Haptic.CONFIRM); deleting = null },
            dismiss = DialogAction("Cancel") { deleting = null },
            tag = "delete",
        )
    }

}

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.listMotion(scope: LazyItemScope, still: Boolean): Modifier = with(scope) {
    if (still) this@listMotion
    else animateItem(
        fadeInSpec = tween(240),
        placementSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold),
        fadeOutSpec = tween(160),
    )
}

/**
 * Messages that arrived live while the chat is open: after the last one it opened with, and sent within the last minute.
 * Older history that loads later, or a backlog fetched after a reconnect, is shown as it is.
 */
internal fun arrivals(messages: List<Message>?, initial: Set<String>?, openedAt: Long, now: Long = System.currentTimeMillis()): Set<String> {
    if (messages == null || initial == null) return emptySet()
    val last = messages.indexOfLast { it.id in initial }
    val since = minOf(openedAt, now) - 60_000
    return messages.subList(last + 1, messages.size).filter { it.id !in initial && (it.at <= 0L || it.at >= since) }.mapTo(HashSet()) { it.id }
}

/** The conversation as plain text, each message under its speaker's name; tool steps and hidden runs are left out. */
internal fun transcript(messages: List<Message>, botName: String?, members: List<Bot>): String =
    messages.filter { !it.hidden && it.kind != "activity" && it.tool == null && it.text.isNotBlank() }.joinToString("\n\n") { m ->
        val who = when {
            m.isUser -> "You"
            else -> members.firstOrNull { it.id == m.from }?.name ?: botName ?: "Bot"
        }
        "$who:\n${m.text.trim()}"
    }

private fun shareText(context: android.content.Context, text: String) {
    context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null))
}

private fun roomIdOf(state: WorkspaceState, threadId: String) = state.rooms.firstOrNull { it.threadId == threadId }?.id

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun TasksSheet(ws: Workspace, bot: Bot, onDismiss: () -> Unit) {
    var renaming by remember { mutableStateOf<Task?>(null) }
    var deleting by remember { mutableStateOf<Task?>(null) }
    val tasks = remember(bot.tasks) { bot.tasks.filter { !it.hidden && !it.archived }.sortedWith(compareByDescending<Task> { it.pinned }.thenByDescending { it.updatedAt }) }
    GlassSheet(onDismiss, tag = "tasks") { sheet ->
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Conversations", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = { sheet.close { ws.newTask(bot.id) } }) { Icon(Icons.Rounded.Add, null); Spacer(Modifier.width(6.dp)); Text("New") }
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f, fill = false).padding(bottom = 16.dp)) {
            items(tasks, key = { it.threadId }) { task ->
                val current = task.threadId == bot.threadId
                ListItem(
                    headlineContent = { Text(task.title.ifBlank { "Untitled conversation" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(listOfNotNull(if (task.busy) "Working" else null, if (task.unread) "Unread" else null, whenText(task.updatedAt)).joinToString(" · ")) },
                    trailingContent = {
                        Row {
                            Icon(Icons.Rounded.Edit, "Rename", Modifier.clip(CircleShape).clickable { renaming = task }.padding(8.dp))
                            Icon(Icons.Rounded.Delete, "Delete", Modifier.clip(CircleShape).clickable { deleting = task }.padding(8.dp))
                        }
                    },
                    colors = ListItemDefaults.colors(containerColor = if (current) MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f) else Color.Transparent),
                    modifier = Modifier.padding(horizontal = 8.dp).clip(RoundedCornerShape(20.dp)).clickable { sheet.close { if (!current) ws.loadThread(bot.id, task.threadId) } }.testTag("task"),
                )
            }
        }
    }
    renaming?.let { task ->
        var title by remember(task.threadId) { mutableStateOf(task.title) }
        val rename = {
            val name = title.trim()
            if (name.isNotEmpty()) {
                ws.act { it.renameTask(bot.id, task.threadId, name) }
                renaming = null
            }
        }
        GlassDialog(
            "Rename conversation",
            onDismiss = { renaming = null },
            confirm = DialogAction("Rename", "task.rename.confirm", enabled = title.isNotBlank()) { rename() },
            dismiss = DialogAction("Cancel") { renaming = null },
            tag = "task.rename",
        ) {
            DialogField(title, { title = it }, "Conversation name", onDone = rename)
        }
    }
    deleting?.let { task ->
        GlassDialog(
            "Delete this conversation?",
            "“${task.title.ifBlank { "Untitled conversation" }}” and its messages are removed from ${bot.name} on the computer too.",
            onDismiss = { deleting = null },
            confirm = DialogAction("Delete", "task.delete.confirm", destructive = true) { ws.act { it.deleteTask(bot.id, task.threadId) }; deleting = null },
            dismiss = DialogAction("Cancel") { deleting = null },
            tag = "task.delete",
        )
    }
}

@Composable
private fun ImageViewer(ws: Workspace, path: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    val image by produceState<ImageBitmap?>(null, path) { value = runCatching { Images.load(ws, path, maxSide = 2880) }.getOrNull() }
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(androidx.compose.ui.geometry.Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 6f)
        offset = if (scale == 1f) androidx.compose.ui.geometry.Offset.Zero else offset + pan
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).transformable(transform)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { scale = if (scale > 1f) 1f else 2.5f; offset = androidx.compose.ui.geometry.Offset.Zero }) }
            .testTag("image.viewer"),
        contentAlignment = Alignment.Center,
    ) {
        val loaded = image
        if (loaded == null) LoadingIndicator()
        else Image(
            loaded, null, contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        )
        Box(Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp)) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.16f)).clickable(role = Role.Button, onClickLabel = "Close", onClick = onClose), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Close", tint = Color.White)
            }
        }
    }
}
