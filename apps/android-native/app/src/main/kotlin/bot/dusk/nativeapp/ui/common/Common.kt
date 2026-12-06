package bot.dusk.nativeapp.ui.common

import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.runtime.mutableStateOf
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.data.Link
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.theme.glass
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

@Composable
fun rememberHaptic(): (Int) -> Unit {
    val view = LocalView.current
    val enabled = LocalDusk.current.haptics
    return remember(view, enabled) { { kind: Int -> if (enabled) view.performHapticFeedback(kind) } }
}

object Haptic {
    const val TAP = HapticFeedbackConstants.VIRTUAL_KEY
    const val CONFIRM = HapticFeedbackConstants.CONFIRM
    const val LONG = HapticFeedbackConstants.LONG_PRESS
    const val REJECT = HapticFeedbackConstants.REJECT
}

@Composable
fun GlassIconButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Int = 48) {
    val haptic = rememberHaptic()
    Box(
        modifier
            .size(size.dp)
            .glass(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label) { haptic(Haptic.TAP); onClick() },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** A floating glass bar at the top of a screen, blurring what scrolls under it. */
@Composable
fun GlassTopBar(title: String, onBack: (() -> Unit)?, modifier: Modifier = Modifier, subtitle: String? = null, actions: @Composable () -> Unit = {}) {
    Row(
        modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.statusBars)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.testTag("back"))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
        actions()
    }
}

@Composable
fun ConnectionBanner(link: Link, place: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val online = link is Link.Online
    val removed = link is Link.Removed
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(online, removed) {
        settled = false
        if (!online && !removed) delay(2_500)
        settled = true
    }
    AnimatedVisibility(!online && settled, modifier, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
        var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(link) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
        val scheme = MaterialTheme.colorScheme
        val trouble = link !is Link.Connecting
        val ground = if (trouble) scheme.errorContainer else scheme.secondaryContainer
        val ink = if (trouble) scheme.onErrorContainer else scheme.onSecondaryContainer
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .fillMaxWidth()
                .background(ground, RoundedCornerShape(28.dp))
                .padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp)
                .testTag("connection.banner"),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            when (link) {
                is Link.Removed -> Icon(Icons.Rounded.LinkOff, null, tint = ink)
                else -> CircularProgressIndicator(Modifier.size(24.dp), color = ink, trackColor = ink.copy(alpha = 0.2f), strokeWidth = 3.dp)
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                val title = when (link) {
                    is Link.Connecting -> "Reconnecting to $place"
                    is Link.Removed -> "This phone was removed from $place"
                    is Link.Offline -> link.reason
                    else -> ""
                }
                Text(title, style = MaterialTheme.typography.titleSmall, color = ink, maxLines = 2)
                if (link is Link.Offline) {
                    val seconds = ((link.retryAt - now) / 1000).coerceAtLeast(0)
                    Text(
                        if (seconds > 0) "Still linked. Trying again in ${duration(seconds)}" else "Still linked. Trying again",
                        style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.85f),
                    )
                }
                if (link is Link.Removed) Text("Pair again from the computer to keep using it", style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.85f))
            }
            if (link is Link.Offline) {
                Spacer(Modifier.width(8.dp))
                Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)) { Text("Try now") }
            }
        }
    }
}

private fun duration(seconds: Long): String = when {
    seconds < 60 -> "$seconds s"
    seconds < 3600 -> "${seconds / 60}m ${seconds % 60}s"
    else -> "${seconds / 3600}h ${(seconds % 3600) / 60}m"
}

@Composable
fun Loading(modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) { LoadingIndicator() }
}

@Composable
fun Empty(title: String, body: String, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    Column(modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (action != null) { Spacer(Modifier.height(8.dp)); action() }
    }
}

@Composable
fun SettingRow(title: String, subtitle: String? = null, icon: ImageVector? = null, onClick: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.width(16.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = modifier.padding(start = 20.dp, top = 20.dp, bottom = 6.dp))
}

val contentPadding = PaddingValues(bottom = 24.dp)

fun whenText(at: Long, now: Long = System.currentTimeMillis()): String {
    if (at <= 0) return ""
    val diff = now - at
    if (diff < 60_000) return "now"
    if (diff < 3_600_000) return "${diff / 60_000}m"
    val then = Calendar.getInstance().apply { timeInMillis = at }
    val today = Calendar.getInstance().apply { timeInMillis = now }
    if (then.get(Calendar.YEAR) == today.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)) {
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(at))
    }
    if (diff < 7 * 86_400_000L) return java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(Date(at))
    return DateFormat.getDateInstance(DateFormat.SHORT).format(Date(at))
}

/** Springs the element down a little while [source] is pressed, and back when released. */
@Composable
fun Modifier.pressScale(source: InteractionSource, pressed: Float = 0.96f): Modifier {
    val down by source.collectIsPressedAsState()
    val still = LocalDusk.current.reducedMotion
    val scale by animateFloatAsState(if (down && !still) pressed else 1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}
