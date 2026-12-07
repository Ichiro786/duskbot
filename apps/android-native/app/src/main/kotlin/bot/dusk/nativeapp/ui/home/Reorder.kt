package bot.dusk.nativeapp.ui.home

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import bot.dusk.nativeapp.data.WorkspaceState
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.avatar.RoomAvatar
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.theme.LocalDusk
import kotlin.math.roundToInt

private val RowHeight = 64.dp

/** One group being reordered: the order so far, and the row under the finger with how far it has travelled. */
@Stable
class ReorderState(keys: List<String>) {
    var order by mutableStateOf(keys)
        private set
    var lifted by mutableStateOf<String?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set

    fun move(key: String, by: Int): Int {
        val from = order.indexOf(key)
        val to = (from + by).coerceIn(0, order.lastIndex)
        if (from < 0 || to == from) return 0
        order = order.toMutableList().apply { add(to, removeAt(from)) }
        return to - from
    }

    fun lift(key: String) { lifted = key; offset = 0f }

    /** Follows the finger and returns how many places the row moved. */
    fun drag(key: String, dy: Float, rowPx: Float): Int {
        offset += dy
        val moved = move(key, (offset / rowPx).roundToInt())
        if (moved != 0) offset -= moved * rowPx
        return moved
    }

    fun drop() { lifted = null; offset = 0f }
}

/**
 * The group's rows, in place of its tiles or list, each picked up by a long press anywhere on it or straight away by its
 * handle; the others spring aside and the order is saved when the row is let go.
 */
fun LazyListScope.reorderRows(
    title: String,
    entries: List<ChatEntry>,
    state: WorkspaceState,
    reorder: ReorderState,
    onOrder: (List<String>) -> Unit,
    onDone: () -> Unit,
) {
    item(key = "reorder-head") {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 6.dp).testTag("home.reorder"), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = onDone, modifier = Modifier.testTag("home.reorder.done")) { Text("Done") }
        }
    }
    val byKey = entries.associateBy { it.key }
    items(reorder.order.filter { it in byKey }, key = { "reorder/$it" }) { key ->
        val still = LocalDusk.current.reducedMotion
        val placement = if (reorder.lifted == key || still) null else spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow, IntOffset.VisibilityThreshold)
        ReorderRow(byKey.getValue(key), state, reorder, onOrder, Modifier.animateItem(fadeInSpec = null, placementSpec = placement, fadeOutSpec = null))
    }
}

@Composable
private fun ReorderRow(entry: ChatEntry, state: WorkspaceState, reorder: ReorderState, onOrder: (List<String>) -> Unit, modifier: Modifier) {
    val haptic = rememberHaptic()
    val scheme = MaterialTheme.colorScheme
    val still = LocalDusk.current.reducedMotion
    val rowPx = with(LocalDensity.current) { RowHeight.toPx() }
    val key = entry.key
    val lifted = reorder.lifted == key
    val grow by animateFloatAsState(if (lifted && !still) 1.04f else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "lift")
    val raise by animateDpAsState(if (lifted) 10.dp else 0.dp, spring(stiffness = Spring.StiffnessMedium), label = "raise")
    val name = when (entry) {
        is ChatEntry.OfBot -> entry.bot.name
        is ChatEntry.OfRoom -> entry.room.name.ifBlank { "Room" }
    }
    val rowShape = RoundedCornerShape(22.dp)

    suspend fun PointerInputScope.follow(afterLongPress: Boolean) {
        val start = { _: Offset -> reorder.lift(key); haptic(Haptic.LONG) }
        val end = { reorder.drop(); haptic(Haptic.CONFIRM); onOrder(reorder.order) }
        val step = { change: PointerInputChange, delta: Offset ->
            change.consume()
            if (reorder.drag(key, delta.y, rowPx) != 0) haptic(Haptic.TAP)
        }
        if (afterLongPress) detectDragGesturesAfterLongPress(start, end, end, step)
        else detectDragGestures(start, end, end, step)
    }

    Row(
        modifier.fillMaxWidth().height(RowHeight).zIndex(if (lifted) 1f else 0f)
            .padding(horizontal = 12.dp)
            .graphicsLayer {
                translationY = if (lifted) reorder.offset else 0f
                scaleX = grow
                scaleY = grow
                shadowElevation = raise.toPx()
                shape = rowShape
                clip = lifted
            }
            .background(if (lifted) scheme.surfaceContainerHighest else Color.Transparent, rowShape)
            .pointerInput(key) { follow(afterLongPress = true) }
            .semantics {
                customActions = listOf(
                    CustomAccessibilityAction("Move up") { (reorder.move(key, -1) != 0).also { if (it) onOrder(reorder.order) } },
                    CustomAccessibilityAction("Move down") { (reorder.move(key, 1) != 0).also { if (it) onOrder(reorder.order) } },
                )
            }
            .testTag("reorder.$name"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.width(12.dp))
        when (entry) {
            is ChatEntry.OfBot -> BotAvatar(entry.bot.name, entry.bot.body, entry.bot.color, 44.dp)
            is ChatEntry.OfRoom -> RoomAvatar(entry.room.memberIds.mapNotNull { id -> state.bots.firstOrNull { it.id == id } }, 44.dp)
        }
        Spacer(Modifier.width(14.dp))
        Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Icon(
            Icons.Rounded.DragHandle, "Drag $name",
            Modifier.size(56.dp).pointerInput(key) { follow(afterLongPress = false) }.padding(16.dp).testTag("reorder.handle.$name"),
            tint = scheme.onSurfaceVariant,
        )
    }
}
