package bot.dusk.nativeapp.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.MarkChatRead
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.data.WorkspaceState
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.theme.glass
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.math.roundToInt

/** What the home list is doing besides listing: chats picked for one action, the pinned bots being reordered, a room being made. */
@Stable
class HomeControl {
    var selected by mutableStateOf(setOf<String>())
        private set
    var reordering by mutableStateOf(false)
    var newRoom by mutableStateOf<Set<String>?>(null)
    val selecting get() = selected.isNotEmpty()

    fun toggle(key: String) {
        selected = if (key in selected) selected - key else selected + key
    }

    fun clear() {
        selected = emptySet()
    }
}

val LocalHome = staticCompositionLocalOf { HomeControl() }

/** The round mark at a row's end while chats are being picked. */
@Composable
fun SelectMark(picked: Boolean) {
    val scheme = MaterialTheme.colorScheme
    Spacer(Modifier.width(10.dp))
    Box(
        Modifier.size(24.dp)
            .background(if (picked) scheme.primary else Color.Transparent, CircleShape)
            .border(2.dp, if (picked) scheme.primary else scheme.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) { if (picked) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = scheme.onPrimary) }
}

/** The pinned bots as a list whose rows are dragged by their handles; the order is saved when a drag ends. */
@Composable
fun PinnedReorder(pinned: List<Bot>, onOrder: (List<String>) -> Unit, onDone: () -> Unit) {
    val haptic = rememberHaptic()
    val scheme = MaterialTheme.colorScheme
    val rowPx = with(LocalDensity.current) { 64.dp.toPx() }
    var order by remember(pinned.map { it.id }) { mutableStateOf(pinned.map { it.id }) }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val byId = pinned.associateBy { it.id }
    fun move(id: String, by: Int): Int {
        val from = order.indexOf(id)
        val to = (from + by).coerceIn(0, order.lastIndex)
        if (from < 0 || to == from) return 0
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        return to - from
    }
    Column(
        Modifier.padding(horizontal = 12.dp, vertical = 6.dp).fillMaxWidth()
            .background(scheme.surfaceContainerHigh, RoundedCornerShape(28.dp)).padding(vertical = 6.dp).testTag("home.reorder"),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Drag to reorder pinned", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            TextButton(onClick = onDone, modifier = Modifier.testTag("home.reorder.done")) { Text("Done") }
        }
        order.forEach { id ->
            val bot = byId[id] ?: return@forEach
            key(id) {
                val lifted = dragging == id
                Row(
                    Modifier.fillMaxWidth().height(64.dp).zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationY = if (lifted) offset else 0f
                            val grow = if (lifted) 1.03f else 1f
                            scaleX = grow
                            scaleY = grow
                        }
                        .padding(horizontal = 8.dp)
                        .background(if (lifted) scheme.surfaceContainerHighest else Color.Transparent, RoundedCornerShape(20.dp))
                        .semantics {
                            customActions = listOf(
                                CustomAccessibilityAction("Move up") { (move(id, -1) != 0).also { if (it) onOrder(order) } },
                                CustomAccessibilityAction("Move down") { (move(id, 1) != 0).also { if (it) onOrder(order) } },
                            )
                        }
                        .testTag("reorder.${bot.name}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Spacer(Modifier.width(12.dp))
                    BotAvatar(bot.name, bot.body, bot.color, 44.dp)
                    Spacer(Modifier.width(14.dp))
                    Text(bot.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Icon(
                        Icons.Rounded.DragHandle, "Drag ${bot.name}",
                        Modifier.size(56.dp).pointerInput(id) {
                            detectDragGestures(
                                onDragStart = { dragging = id; offset = 0f; haptic(Haptic.LONG) },
                                onDrag = { change, delta ->
                                    change.consume()
                                    offset += delta.y
                                    val moved = move(id, (offset / rowPx).roundToInt())
                                    if (moved != 0) { offset -= moved * rowPx; haptic(Haptic.TAP) }
                                },
                                onDragEnd = { dragging = null; offset = 0f; onOrder(order) },
                                onDragCancel = { dragging = null; offset = 0f; onOrder(order) },
                            )
                        }.padding(16.dp).testTag("reorder.handle.${bot.name}"),
                        tint = scheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/** Takes the place of the search bar while chats are picked: what can be done to all of them at once. */
@Composable
fun SelectionBar(ws: Workspace, state: WorkspaceState, control: HomeControl, modifier: Modifier = Modifier) {
    val haptic = rememberHaptic()
    val bots = state.bots.filter { it.id in control.selected }
    val rooms = state.rooms.filter { "room-${it.id}" in control.selected }
    val allPinned = bots.isNotEmpty() && bots.all { it.pinned }
    Box(modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().height(60.dp).glass(RoundedCornerShape(30.dp)).padding(start = 6.dp, end = 6.dp).testTag("select.bar"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { control.clear() }, modifier = Modifier.testTag("select.close")) { Icon(Icons.Rounded.Close, "Stop picking") }
            Text("${control.selected.size} selected", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f).testTag("select.count"))
            IconButton(enabled = bots.isNotEmpty(), onClick = {
                haptic(Haptic.CONFIRM)
                bots.forEach { ws.patchBot(it.id, buildJsonObject { put("pinned", JsonPrimitive(!allPinned)) }) }
                control.clear()
            }, modifier = Modifier.testTag("select.pin")) { Icon(Icons.Rounded.PushPin, if (allPinned) "Unpin" else "Pin to the top") }
            IconButton(onClick = {
                haptic(Haptic.CONFIRM)
                bots.forEach { bot -> ws.act { it.markRead(bot.id, null, bot.threadId) } }
                rooms.forEach { room -> ws.act { it.markRead(null, room.id, room.threadId) } }
                control.clear()
            }, modifier = Modifier.testTag("select.read")) { Icon(Icons.Rounded.MarkChatRead, "Mark as read") }
            IconButton(enabled = bots.isNotEmpty() && rooms.isEmpty(), onClick = {
                control.newRoom = bots.map { it.id }.toSet()
                control.clear()
            }, modifier = Modifier.testTag("select.room")) { Icon(Icons.Rounded.GroupAdd, "New room with these") }
        }
    }
}
