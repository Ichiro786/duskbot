package bot.dusk.nativeapp.ui.computer

import bot.dusk.nativeapp.ui.common.GlassSheet
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Monitor
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.BrowserSession
import bot.dusk.nativeapp.data.LiveStatus
import bot.dusk.nativeapp.data.LiveView
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.BrowserInput
import bot.dusk.nativeapp.protocol.Controller
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.avatar.PixelSprite
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.theme.BotColors
import kotlinx.coroutines.launch
import kotlin.math.hypot

/** src/mobile/PhoneBrowserTakeover.tsx opensBrowserTakeoverDirectly: whether the computer button goes straight to the bot's browser. */
fun opensBrowserDirectly(bot: Bot, cloudHome: Boolean): Boolean {
    if (!bot.hasBrowser) return false
    val computer = bot.computer
    if (computer == "off") return false
    val ownScreen = computer == "vm" || (cloudHome && computer != "browser")
    return !ownScreen
}

/**
 * The bot's browser, full screen and live. Tap clicks, a double tap double-clicks, one finger scrolls the page, two
 * fingers zoom the view. The phone takes control when it opens and hands it back on leaving, as the phone app does.
 */
@Composable
fun BrowserScreen(model: AppModel, botId: String, threadId: String?, onBack: () -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val state by ws.state.collectAsStateWithLifecycle()
    val bot = state.bots.firstOrNull { it.id == botId }
    val scope = rememberCoroutineScope()
    val session = remember(ws, botId) { BrowserSession(scope, ws, botId, threadId) }
    val view by session.view.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val clipboard = LocalClipboardManager.current
    val haptic = rememberHaptic()
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(session, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> session.start()
                Lifecycle.Event.ON_STOP -> session.stop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); session.stop() }
    }
    LaunchedEffect(session) { session.notices.collect { snackbar.showSnackbar(it) } }
    LaunchedEffect(session) {
        session.clipboard.collect { text ->
            clipboard.setText(AnnotatedString(text))
            snackbar.showSnackbar("Copied from the page")
        }
    }
    fun leave() { session.stop(); onBack() }
    BackHandler(onBack = ::leave)

    var typing by remember { mutableStateOf(false) }
    var addressOpen by remember { mutableStateOf(false) }
    val busy = bot != null && (bot.busy || bot.threadId in state.working)

    Box(Modifier.fillMaxSize().background(Color.Black).testTag("browser")) {
        Column(Modifier.fillMaxSize()) {
            TopBar(bot, view, onBack = ::leave, session = session, openAddress = { addressOpen = true })
            Box(Modifier.weight(1f).fillMaxWidth()) {
                Screen(view, session, haptic)
                StatusCover(view, bot?.name ?: "The bot", retry = { session.start() }, Modifier.align(Alignment.Center))
            }
            ControlBar(
                view, busy,
                paste = {
                    val text = clipboard.getText()?.text
                    if (text.isNullOrEmpty()) scope.launch { snackbar.showSnackbar("Nothing to paste on this phone") }
                    else {
                        session.inputs(BrowserInput.text(text))
                        haptic(Haptic.CONFIRM)
                        scope.launch { snackbar.showSnackbar("Pasted into the page") }
                    }
                },
                keyboard = { typing = !typing },
                take = { haptic(Haptic.CONFIRM); session.take() },
                handBack = { haptic(Haptic.CONFIRM); session.handBack() },
                stop = { bot?.let { b -> haptic(Haptic.REJECT); ws.act { it.interrupt(b.id, null, b.threadId) } } },
            )
            AnimatedVisibility(typing, enter = slideInVertically { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut()) {
                KeyLine(session, onClose = { typing = false })
            }
        }
    }

    view.dialog?.let { dialog ->
        var answer by remember(dialog) { mutableStateOf(dialog.defaultValue) }
        AlertDialog(
            onDismissRequest = {},
            title = { Text(when (dialog.type) { "confirm" -> "The page asks"; "prompt" -> "The page asks for an answer"; "beforeunload" -> "Leave this page?"; else -> "The page says" }) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(dialog.message)
                    if (dialog.type == "prompt") OutlinedTextField(answer, { answer = it }, singleLine = true)
                }
            },
            confirmButton = { TextButton(onClick = { session.input(BrowserInput.dialog(true, if (dialog.type == "prompt") answer else null)) }) { Text("OK") } },
            dismissButton = { if (dialog.type != "alert") TextButton(onClick = { session.input(BrowserInput.dialog(false, null)) }) { Text("Cancel") } },
        )
    }
    if (addressOpen) {
        var address by remember { mutableStateOf(view.url) }
        AlertDialog(
            onDismissRequest = { addressOpen = false },
            title = { Text("Open an address") },
            text = { OutlinedTextField(address, { address = it }, singleLine = true, placeholder = { Text("example.com") }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go), modifier = Modifier.testTag("browser.address")) },
            confirmButton = {
                TextButton(enabled = address.isNotBlank(), onClick = {
                    val target = address.trim().let { if ("://" in it) it else "https://$it" }
                    session.input(BrowserInput.navigate(target)); addressOpen = false
                }) { Text("Open") }
            },
            dismissButton = { TextButton(onClick = { addressOpen = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun TopBar(bot: Bot?, view: LiveView, onBack: () -> Unit, session: BrowserSession, openAddress: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().background(Color.Black).statusBarsPadding().padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoundIcon(Icons.AutoMirrored.Rounded.ArrowBack, "Leave the browser", onBack, Modifier.testTag("browser.back"))
        Spacer(Modifier.width(8.dp))
        if (bot != null) PixelSprite(bot.body, BotColors.of(bot.color), Modifier.size(28.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(bot?.name ?: "Browser", style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val live = view.status == LiveStatus.Live
                Box(Modifier.size(7.dp).background(if (live) Color(0xFF34C759) else Color.White.copy(alpha = 0.4f), CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        !live -> statusLine(view.status)
                        view.controller == Controller.You -> "You're in control"
                        view.controller == Controller.Agent -> "${bot?.name ?: "The bot"} is driving"
                        view.controller == Controller.AnotherViewer -> "Someone else is in control"
                        else -> view.url.removePrefix("https://").removePrefix("http://").ifEmpty { "Live" }
                    },
                    style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("browser.status"),
                )
            }
        }
        Box {
            RoundIcon(Icons.Rounded.MoreVert, "Browser menu", { menu = true }, Modifier.testTag("browser.menu"))
            DropdownMenu(menu, { menu = false }, shape = RoundedCornerShape(20.dp)) {
                DropdownMenuItem({ Text("Back") }, { session.input(BrowserInput.simple("back")); menu = false }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowBack, null) })
                DropdownMenuItem({ Text("Forward") }, { session.input(BrowserInput.simple("forward")); menu = false }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.ArrowForward, null) })
                DropdownMenuItem({ Text("Reload") }, { session.input(BrowserInput.simple("reload")); menu = false }, leadingIcon = { Icon(Icons.Rounded.Refresh, null) })
                DropdownMenuItem({ Text("Open an address…") }, { menu = false; openAddress() }, leadingIcon = { Icon(Icons.Rounded.Monitor, null) })
                DropdownMenuItem({ Text("Copy the page's selection") }, { session.input(BrowserInput.simple("copy")); menu = false })
                if (view.tabs.size > 1) {
                    HorizontalDivider()
                    view.tabs.forEach { tab ->
                        DropdownMenuItem(
                            { Text(tab.title.ifBlank { tab.url }.ifBlank { "Tab" }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            { session.input(BrowserInput.tab("tab-select", tab.id)); menu = false },
                            trailingIcon = { if (tab.active) Box(Modifier.size(8.dp).background(MaterialTheme.colorScheme.primary, CircleShape)) },
                        )
                    }
                }
                HorizontalDivider()
                DropdownMenuItem({ Text("Restart the browser") }, { session.input(BrowserInput.simple("restart")); menu = false })
            }
        }
    }
}

private fun statusLine(status: LiveStatus) = when (status) {
    LiveStatus.Connecting -> "Connecting…"
    LiveStatus.Starting -> "Starting the browser…"
    LiveStatus.Live -> "Live"
    is LiveStatus.Retrying -> "Reconnecting in ${status.inSeconds} s"
    LiveStatus.Asleep -> "The computer is asleep"
    is LiveStatus.Stopped -> "Disconnected"
}

/** The page, fitted and zoomable; touches map back to page pixels before they leave the phone. */
@Composable
private fun Screen(view: LiveView, session: BrowserSession, haptic: (Int) -> Unit) {
    val frame = view.frame
    var zoom by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize().clip(RoundedCornerShape(0.dp)), contentAlignment = Alignment.Center) {
        val boxW = constraints.maxWidth.toFloat()
        val boxH = constraints.maxHeight.toFloat()
        val (pageW, pageH) = view.page
        val fit = minOf(boxW / pageW, boxH / pageH)
        val shownW = pageW * fit
        val shownH = pageH * fit
        val left = (boxW - shownW) / 2f
        val top = (boxH - shownH) / 2f
        fun toPage(at: Offset): Offset {
            val center = Offset(boxW / 2f, boxH / 2f)
            val unzoomed = (at - center - pan) / zoom + center
            return Offset(((unzoomed.x - left) / fit).coerceIn(0f, pageW.toFloat()), ((unzoomed.y - top) / fit).coerceIn(0f, pageH.toFloat()))
        }
        val slop = with(density) { 8.dp.toPx() }
        Box(
            Modifier.fillMaxSize()
                .pointerInput(view.page, boxW, boxH) {
                    var lastTapAt = 0L
                    var lastTap = Offset.Zero
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        var moved = 0f
                        var scrolling = false
                        var pinched = false
                        var last = down.position
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            if (pressed.size > 1) {
                                pinched = true
                                val nextZoom = (zoom * event.calculateZoom()).coerceIn(1f, 4f)
                                pan = if (nextZoom == 1f) Offset.Zero else pan + event.calculatePan()
                                zoom = nextZoom
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            val change = pressed.first()
                            val delta = change.positionChange()
                            moved += hypot(delta.x, delta.y)
                            if (!pinched && moved > slop) {
                                scrolling = true
                                val at = toPage(change.position)
                                session.input(BrowserInput.wheel(at.x, at.y, -delta.x / fit / zoom, -delta.y / fit / zoom))
                                change.consume()
                            }
                            last = change.position
                        }
                        if (!scrolling && !pinched) {
                            val at = toPage(last)
                            val now = System.currentTimeMillis()
                            val double = now - lastTapAt < 400 && (last - lastTap).getDistance() < with(density) { 16.dp.toPx() }
                            val clicks = if (double) 2 else 1
                            haptic(Haptic.TAP)
                            session.inputs(listOf(
                                BrowserInput.mouse("mouseMoved", at.x, at.y),
                                BrowserInput.mouse("mousePressed", at.x, at.y, clicks),
                                BrowserInput.mouse("mouseReleased", at.x, at.y, clicks),
                            ))
                            lastTapAt = if (double) 0L else now
                            lastTap = last
                        }
                    }
                }
                .testTag("browser.screen"),
        ) {
            if (frame != null) Image(
                frame, "The page in the bot's browser", contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = pan.x; translationY = pan.y },
            )
        }
    }
}

@Composable
private fun StatusCover(view: LiveView, name: String, retry: () -> Unit, modifier: Modifier) {
    val status = view.status
    val shown = view.frame == null || status !is LiveStatus.Live && status !is LiveStatus.Connecting && status !is LiveStatus.Starting
    AnimatedVisibility(shown, modifier, enter = fadeIn(), exit = fadeOut()) {
        Column(
            Modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xE6161618)).padding(horizontal = 28.dp, vertical = 24.dp).testTag("browser.cover"),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AnimatedContent(status, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "status") { current ->
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    when (current) {
                        LiveStatus.Connecting, LiveStatus.Starting, LiveStatus.Live, is LiveStatus.Retrying -> CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                        else -> Icon(Icons.Rounded.LinkOff, null, tint = Color.White, modifier = Modifier.size(36.dp))
                    }
                    Text(
                        when (current) {
                            LiveStatus.Connecting, LiveStatus.Live -> "Connecting to $name's browser…"
                            LiveStatus.Starting -> "Starting $name's browser…"
                            is LiveStatus.Retrying -> "${current.reason?.trimEnd('.') ?: "Lost the connection"}. Trying again in ${current.inSeconds} s"
                            LiveStatus.Asleep -> "The computer is asleep. Wake it, then try again."
                            is LiveStatus.Stopped -> current.reason
                        },
                        style = MaterialTheme.typography.bodyLarge, color = Color.White,
                    )
                    if (current is LiveStatus.Stopped || current == LiveStatus.Asleep) Button(onClick = retry, Modifier.testTag("browser.retry")) { Text("Try again") }
                }
            }
        }
    }
}

@Composable
private fun ControlBar(view: LiveView, busy: Boolean, paste: () -> Unit, keyboard: () -> Unit, take: () -> Unit, handBack: () -> Unit, stop: () -> Unit) {
    val live = view.status == LiveStatus.Live
    Row(
        Modifier.fillMaxWidth().background(Color.Black).navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RoundIcon(Icons.Rounded.ContentPaste, "Paste from this phone", paste, Modifier.testTag("browser.paste"), enabled = live && view.controller == Controller.You)
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            val mine = view.controller == Controller.You
            Pill(
                when { mine -> "Hand back"; view.controller == Controller.AnotherViewer -> "In use elsewhere"; else -> "Take control" },
                enabled = live && view.controller != Controller.AnotherViewer,
                strong = !mine,
                onClick = if (mine) handBack else take,
                modifier = Modifier.testTag("browser.control"),
            )
        }
        if (busy) RoundIcon(Icons.Rounded.Stop, "Stop the bot", stop, Modifier.testTag("browser.stop"), tint = Color(0xFFFF6B6B))
        RoundIcon(Icons.Rounded.Keyboard, "Type on the page", keyboard, Modifier.testTag("browser.keyboard"), enabled = live && view.controller == Controller.You)
    }
}

/** What the person types, sent as it is typed: letters as text, the delete and return keys as keys. */
@Composable
private fun KeyLine(session: BrowserSession, onClose: () -> Unit) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val sentinel = " "
    var value by remember { mutableStateOf(TextFieldValue(sentinel, TextRange(1))) }
    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF161618)).imePadding().padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("Typing into the page", style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.7f), modifier = Modifier.weight(1f))
        BasicTextField(
            value,
            onValueChange = { next ->
                val text = next.text
                when {
                    text.isEmpty() -> session.inputs(BrowserInput.key(BrowserInput.Key.Backspace))
                    text.length > 1 -> {
                        val typed = text.drop(1)
                        typed.split('\n').forEachIndexed { index, part ->
                            if (index > 0) session.inputs(BrowserInput.key(BrowserInput.Key.Enter))
                            if (part.isNotEmpty()) session.inputs(BrowserInput.text(part))
                        }
                    }
                }
                value = TextFieldValue(sentinel, TextRange(1))
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSend = { session.inputs(BrowserInput.key(BrowserInput.Key.Enter)) }),
            modifier = Modifier.size(1.dp).focusRequester(focus).testTag("browser.typing"),
        )
        RoundIcon(Icons.Rounded.Close, "Stop typing", { keyboard?.hide(); onClose() })
    }
}

@Composable
private fun RoundIcon(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, tint: Color = Color.White) {
    Box(
        modifier.size(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f))
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, tint = tint, modifier = Modifier.size(22.dp)) }
}

@Composable
private fun Pill(label: String, enabled: Boolean, strong: Boolean, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.height(46.dp).clip(CircleShape).background(if (strong) Color.White else Color.White.copy(alpha = 0.14f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.titleSmall, color = if (strong) Color.Black else Color.White) }
}

/** For a bot whose computer has its own screen (a VM, or a Cloud's own desktop): what it is, and its browser when it has one. */
@Composable
fun ComputerSheet(bot: Bot, cloudHome: Boolean, onDismiss: () -> Unit, watchBrowser: () -> Unit) {
    GlassSheet(onDismiss, tag = "computer.sheet") { sheet ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                PixelSprite(bot.body, BotColors.of(bot.color), Modifier.size(36.dp))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("${bot.name}'s computer", style = MaterialTheme.typography.titleLarge)
                    Text(
                        when {
                            bot.computer == "off" -> "Its computer is switched off"
                            bot.computer == "vm" -> "Works on its own virtual computer"
                            cloudHome -> "Works on this Cloud's own screen"
                            else -> "Works on this computer"
                        },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            Text(
                "Watching a computer's whole desktop isn't in the Android app yet. Open dusk bot on the computer, or in a browser, to see it.",
                style = MaterialTheme.typography.bodyMedium,
            )
            if (bot.hasBrowser) Button(onClick = { sheet.close(watchBrowser) }, Modifier.fillMaxWidth().height(52.dp).testTag("computer.browser")) {
                Icon(Icons.Rounded.Monitor, null)
                Spacer(Modifier.width(8.dp))
                Text("Watch its browser")
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
