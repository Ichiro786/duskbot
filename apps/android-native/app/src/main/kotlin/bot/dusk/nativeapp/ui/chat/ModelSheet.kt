package bot.dusk.nativeapp.ui.chat

import bot.dusk.nativeapp.ui.theme.LocalDusk
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.protocol.Bot
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.Instance
import bot.dusk.nativeapp.protocol.ModelSelection
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.common.GlassSheet
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.theme.glass
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** What the composer's chip says: the model and its reasoning level, or the engine's default. */
internal fun modelLabel(selection: ModelSelection?, instances: List<Instance>? = null): String {
    val id = selection?.model ?: return "Default model"
    val label = instances?.firstNotNullOfOrNull { i -> i.models.firstOrNull { it.id == id }?.label } ?: id
    return listOfNotNull(label, selection.effort?.replaceFirstChar { it.uppercase() }).joinToString(" · ")
}

@Composable
fun ModelChip(selection: ModelSelection?, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptic = rememberHaptic()
    Row(
        modifier.clip(CircleShape).glass(CircleShape, elevated = false, style = LocalDusk.current.chat)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = "Change model") { haptic(Haptic.TAP); onClick() }
            .padding(start = 10.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
            .testTag("composer.model"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(6.dp))
        Text(modelLabel(selection), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 220.dp))
        Icon(Icons.Rounded.ExpandMore, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private sealed interface Models {
    data object Loading : Models
    data class Ready(val instances: List<Instance>) : Models
    data class Failed(val reason: String) : Models
}

/**
 * The bot's model and reasoning level for this conversation, from the engines the workspace has ready. A choice is saved
 * on the workspace at once and applies to the next message.
 */
@Composable
fun ModelSheet(ws: Workspace, bot: Bot, threadId: String, onDismiss: () -> Unit) {
    val snackbar = LocalSnackbar.current
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var models by remember { mutableStateOf<Models>(Models.Loading) }
    var chosen by remember(bot.model) { mutableStateOf(bot.model ?: ModelSelection()) }
    LaunchedEffect(reload, ws.client) {
        models = Models.Loading
        models = try {
            Models.Ready((ws.client ?: throw IllegalStateException("${ws.saved.shown} isn't connected")).instances().sortedByDescending { it.available })
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Models.Failed(if (e is HttpError) "The workspace answered ${e.status}" else e.message ?: "Couldn't load the models")
        }
    }
    fun save(next: ModelSelection) {
        haptic(Haptic.CONFIRM)
        val before = chosen
        chosen = next
        scope.launch {
            try {
                ws.client?.setModel(bot.id, threadId, next) ?: throw IllegalStateException("${ws.saved.shown} isn't connected")
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                chosen = before
                snackbar.showSnackbar(if (e is HttpError) "The workspace answered ${e.status}" else "Couldn't change the model")
            }
        }
    }
    GlassSheet(onDismiss, tag = "model.sheet") { sheet ->
        Text("Model", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        when (val m = models) {
            Models.Loading -> Row(Modifier.fillMaxWidth().padding(32.dp), horizontalArrangement = Arrangement.Center) { LoadingIndicator() }
            is Models.Failed -> Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) {
                Text(m.reason, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { reload++ }) { Text("Try again") }
            }
            is Models.Ready -> {
                val instance = m.instances.firstOrNull { it.id == chosen.instanceId }
                val option = instance?.models?.firstOrNull { it.id == chosen.model }
                val efforts = option?.efforts?.ifEmpty { null } ?: instance?.efforts.orEmpty()
                if (efforts.isNotEmpty()) {
                    Text("Reasoning", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 24.dp, top = 4.dp, bottom = 8.dp))
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp).testTag("model.efforts"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        (listOf<String?>(null) + efforts).forEach { level ->
                            val on = chosen.effort == level
                            Text(
                                level?.replaceFirstChar { it.uppercase() } ?: "Default",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.clip(CircleShape)
                                    .background(if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.6f))
                                    .selectable(on, role = Role.RadioButton) { if (!on) save(chosen.copy(effort = level)) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("model.effort.${level ?: "default"}"),
                            )
                        }
                    }
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 460.dp).padding(top = 8.dp, bottom = 12.dp)) {
                    m.instances.forEach { engine ->
                        item(key = "i.${engine.id}") {
                            Column(Modifier.padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp)) {
                                Text(engine.name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                if (!engine.available) Text(engine.reason ?: "Not ready on the computer", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        items(engine.models, key = { "m.${engine.id}.${it.id}" }) { option ->
                            val selected = chosen.instanceId == engine.id && chosen.model == option.id
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(RoundedCornerShape(20.dp))
                                    .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                                    .selectable(selected, enabled = engine.available, role = Role.RadioButton) {
                                        if (!selected) {
                                            val keep = chosen.effort?.takeIf { it in (option.efforts.ifEmpty { engine.efforts }) }
                                            save(ModelSelection(engine.id, option.id, keep))
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                                    .testTag("model.pick.${option.id}"),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(option.label, style = MaterialTheme.typography.bodyLarge, color = if (engine.available) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
                                    option.provider?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                                }
                                if (selected) Icon(Icons.Rounded.Check, null, tint = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                }
                TextButton(onClick = { sheet.close {} }, modifier = Modifier.align(Alignment.End).padding(end = 12.dp, bottom = 8.dp).testTag("model.done")) { Text("Done") }
            }
        }
    }
}
