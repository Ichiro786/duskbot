package bot.dusk.nativeapp.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.SearchHit
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassIconButton
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.whenText
import bot.dusk.nativeapp.ui.theme.glass
import kotlinx.coroutines.delay

private sealed interface Results {
    data object Idle : Results
    data object Searching : Results
    data class Found(val query: String, val hits: List<SearchHit>) : Results
    data class Failed(val reason: String) : Results
}

@Composable
fun SearchScreen(model: AppModel, onBack: () -> Unit, open: (SearchHit) -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val state by ws.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<Results>(Results.Idle) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) { results = Results.Idle; return@LaunchedEffect }
        delay(280)
        results = Results.Searching
        results = try {
            val client = ws.client ?: throw IllegalStateException("${ws.saved.place.label} isn't connected")
            Results.Found(q, client.search(q))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: HttpError) {
            Results.Failed("Search isn't available here (${e.status})")
        } catch (e: Exception) {
            Results.Failed(e.message ?: "Search failed")
        }
    }

    Column(Modifier.fillMaxSize().imePadding().testTag("search")) {
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.testTag("back"))
            Spacer(Modifier.width(8.dp))
            Box(Modifier.weight(1f).heightIn(min = 48.dp).glass(RoundedCornerShape(24.dp)).padding(horizontal = 18.dp, vertical = 13.dp)) {
                if (query.isEmpty()) Text("Search every conversation", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                BasicTextField(
                    query, { query = it }, singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("search.field"),
                )
            }
        }
        when (val r = results) {
            Results.Idle -> Empty("Search", "Find any message you or your bots wrote.", Modifier.fillMaxWidth())
            Results.Searching -> Loading(Modifier.fillMaxWidth().padding(32.dp))
            is Results.Failed -> Empty("Couldn't search", r.reason, Modifier.fillMaxWidth())
            is Results.Found -> if (r.hits.isEmpty()) Empty("Nothing found", "No message mentions “${r.query}”.", Modifier.fillMaxWidth())
            else LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
                items(r.hits, key = { "${it.threadId}/${it.messageId}" }) { hit ->
                    val bot = hit.botId?.let { id -> state.bots.firstOrNull { it.id == id } }
                    Row(
                        Modifier.fillMaxWidth().clickable { open(hit) }.padding(horizontal = 20.dp, vertical = 12.dp).testTag("search.hit"),
                        verticalAlignment = Alignment.Top,
                    ) {
                        if (bot != null) BotAvatar(bot.name, bot.body, bot.color, 40.dp)
                        else Icon(Icons.Rounded.Forum, null, Modifier.padding(8.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Row {
                                Text(hit.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(whenText(hit.at), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            hit.raw["task"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.takeIf { it.isNotBlank() && it != "null" }?.let {
                                Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Text(hit.snippet, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
