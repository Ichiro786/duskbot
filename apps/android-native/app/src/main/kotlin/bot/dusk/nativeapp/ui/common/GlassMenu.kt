package bot.dusk.nativeapp.ui.common

import bot.dusk.nativeapp.ui.theme.Surface
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.theme.glass
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface MenuEntry

data class MenuAction(
    val label: String,
    val icon: ImageVector?,
    val tag: String,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val onClick: () -> Unit,
) : MenuEntry

data class MenuHeader(val label: String) : MenuEntry

data object MenuDivider : MenuEntry

internal data class OpenMenu(val anchor: Rect, val entries: List<MenuEntry>, val tag: String, val id: Long)

/** The app's one menu layer: [show] opens a frosted menu by the given anchor, drawn in the window so it blurs what is behind it. */
@Stable
class Menus {
    private var counter = 0L
    internal var open by mutableStateOf<OpenMenu?>(null)
        private set

    fun show(anchor: Rect, entries: List<MenuEntry>, tag: String = "menu.glass") {
        open = OpenMenu(anchor, entries, tag, ++counter)
    }

    internal fun clear(id: Long) {
        if (open?.id == id) open = null
    }
}

val LocalMenus = staticCompositionLocalOf { Menus() }

/** Remembers where this element sits on screen, for a menu to open beside it. */
fun Modifier.menuAnchor(onBounds: (Rect) -> Unit): Modifier = onGloballyPositioned { onBounds(it.boundsInRoot()) }

/**
 * A frosted menu beside the element this is placed in, opened each time [expanded] turns true. The menu layer owns it from
 * then, so [onDismiss] runs as it opens.
 */
@Composable
fun GlassDropdown(expanded: Boolean, onDismiss: () -> Unit, tag: String = "menu.glass", entries: () -> List<MenuEntry>) {
    val menus = LocalMenus.current
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Spacer(Modifier.size(0.dp).onGloballyPositioned { bounds = (it.parentLayoutCoordinates ?: it).boundsInRoot() })
    LaunchedEffect(expanded) {
        if (expanded) {
            menus.show(bounds, entries(), tag)
            onDismiss()
        }
    }
}

@Composable
fun MenuLayer(menus: Menus) {
    val open = menus.open ?: return
    val still = LocalDusk.current.reducedMotion
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    val shown = remember(open.id) { Animatable(0f) }
    var closing by remember(open.id) { mutableStateOf(false) }
    LaunchedEffect(open.id) {
        haptic(Haptic.TAP)
        if (still) shown.snapTo(1f) else shown.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 650f))
    }
    fun close(then: () -> Unit = {}) {
        if (closing) return
        closing = true
        scope.launch {
            if (!still) shown.animateTo(0f, spring(dampingRatio = 1f, stiffness = 1_400f))
            menus.clear(open.id)
            then()
        }
    }
    BackHandler { close() }
    val density = LocalDensity.current
    val margin = with(density) { 12.dp.toPx() }
    val gap = with(density) { 6.dp.toPx() }
    val anchor = open.anchor
    var origin by remember(open.id) { mutableStateOf(TransformOrigin(1f, 0f)) }
    Box(Modifier.fillMaxSize().pointerInput(open.id) { detectTapGestures { close() } }.testTag("menu.scrim")) {
        Layout(
            content = {
                Column(
                    Modifier.width(264.dp).heightIn(max = 520.dp)
                        .graphicsLayer {
                            val p = shown.value
                            alpha = p.coerceIn(0f, 1f)
                            scaleX = 0.82f + 0.18f * p
                            scaleY = 0.72f + 0.28f * p
                            transformOrigin = origin
                        }
                        .glass(RoundedCornerShape(28.dp), surface = Surface.Overlay)
                        .pointerInput(Unit) { detectTapGestures {} }
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 8.dp)
                        .testTag(open.tag),
                ) {
                    open.entries.forEachIndexed { index, entry ->
                        val enter = (shown.value * 1.4f - index * 0.05f).coerceIn(0f, 1f)
                        when (entry) {
                            is MenuAction -> MenuRow(entry, Modifier.graphicsLayer { alpha = if (still) 1f else enter; translationY = if (still) 0f else (1f - enter) * 18f }) {
                                haptic(Haptic.TAP)
                                close(entry.onClick)
                            }
                            is MenuHeader -> Text(
                                entry.label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 4.dp),
                            )
                            MenuDivider -> Box(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).height(1.dp)
                                    .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)),
                            )
                        }
                    }
                }
            },
        ) { measurables, constraints ->
            val card = measurables.first().measure(Constraints(maxWidth = constraints.maxWidth, maxHeight = (constraints.maxHeight - 2 * margin).roundToInt().coerceAtLeast(0)))
            val rightSide = anchor.center.x > constraints.maxWidth / 2f
            val x = (if (rightSide) anchor.right - card.width else anchor.left).coerceIn(margin, constraints.maxWidth - card.width - margin)
            val below = anchor.bottom + gap
            val fitsBelow = below + card.height <= constraints.maxHeight - margin
            val y = if (fitsBelow) below else (anchor.top - gap - card.height).coerceAtLeast(margin)
            origin = TransformOrigin(if (rightSide) 1f else 0f, if (fitsBelow) 0f else 1f)
            layout(constraints.maxWidth, constraints.maxHeight) { card.place(x.roundToInt(), y.roundToInt()) }
        }
    }
}

@Composable
private fun MenuRow(entry: MenuAction, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val tint = when {
        !entry.enabled -> scheme.onSurface.copy(alpha = 0.38f)
        entry.destructive -> scheme.error
        else -> scheme.onSurface
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 8.dp).height(52.dp)
            .background(if (entry.selected) scheme.secondaryContainer.copy(alpha = 0.55f) else androidx.compose.ui.graphics.Color.Transparent, RoundedCornerShape(18.dp))
            .clickable(enabled = entry.enabled, role = Role.Button, onClick = onClick)
            .semantics { selected = entry.selected }
            .padding(horizontal = 14.dp)
            .testTag(entry.tag),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        if (entry.icon != null) {
            Icon(entry.icon, null, Modifier.size(22.dp), tint = if (entry.destructive || !entry.enabled) tint else scheme.onSurfaceVariant)
            Spacer(Modifier.width(16.dp))
        }
        Text(entry.label, style = MaterialTheme.typography.bodyLarge, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (entry.selected) Icon(Icons.Rounded.Check, null, Modifier.size(20.dp), tint = scheme.primary)
    }
}
