package bot.dusk.nativeapp.ui.chat

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.toSize
import bot.dusk.nativeapp.protocol.tally
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.unit.em
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.RepeatMode
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.SideEffect
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import bot.dusk.nativeapp.data.Preset
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.protocol.CardReply
import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.protocol.bool
import bot.dusk.nativeapp.protocol.str
import bot.dusk.nativeapp.ui.avatar.Mood
import bot.dusk.nativeapp.ui.avatar.PixelSprite
import bot.dusk.nativeapp.ui.theme.BotColors
import bot.dusk.nativeapp.ui.theme.DuskType
import bot.dusk.nativeapp.ui.theme.LocalDusk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

object Images {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    suspend fun load(workspace: Workspace, path: String, maxSide: Int = 1440): ImageBitmap? {
        cache.get(path)?.let { return it }
        val bytes = workspace.client?.attachmentBytes(path) ?: return null
        return decode(bytes, maxSide)?.also { cache.put(path, it) }
    }

    suspend fun decode(bytes: ByteArray, maxSide: Int): ImageBitmap? = withContext(Dispatchers.Default) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
    }
}

@Composable
fun AttachmentImage(workspace: Workspace, path: String, name: String, modifier: Modifier = Modifier, onOpen: (String) -> Unit) {
    val image by produceState<ImageBitmap?>(null, path, workspace.client) { value = runCatching { Images.load(workspace, path) }.getOrNull() }
    Box(
        modifier.sizeIn(maxWidth = 260.dp, maxHeight = 320.dp).clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable { onOpen(path) },
        contentAlignment = Alignment.Center,
    ) {
        val loaded = image
        if (loaded != null) Image(loaded, name, contentScale = ContentScale.Crop, modifier = Modifier.widthIn(max = 260.dp).heightIn(max = 320.dp))
        else Box(Modifier.size(200.dp, 150.dp))
    }
}

@Composable
fun FileChip(name: String, onClick: (() -> Unit)?) {
    Row(
        Modifier.clip(RoundedCornerShape(16.dp)).background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Rounded.Description, null, Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
    }
}

@Composable
fun inline(text: String, base: Color): AnnotatedString {
    val codeBg = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
    val link = MaterialTheme.colorScheme.primary
    return remember(text, base, codeBg, link) {
        buildAnnotatedString {
            for (span in Markdown.spans(text)) when (span) {
                is Span.Text -> withStyle(SpanStyle(
                    fontWeight = if (span.bold) FontWeight.SemiBold else null,
                    fontStyle = if (span.italic) FontStyle.Italic else null,
                    textDecoration = if (span.strike) TextDecoration.LineThrough else null,
                )) { append(span.text) }
                is Span.Code -> withStyle(SpanStyle(fontFamily = DuskType.mono, background = codeBg)) { append(" ${span.text} ") }
                is Span.Link -> withLink(LinkAnnotation.Url(span.url, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) { append(span.text) }
            }
        }
    }
}

@Composable
fun MarkdownText(text: String, color: Color, modifier: Modifier = Modifier, cursor: Boolean = false) {
    val cut = Markdown.settled(text)
    val head = remember(text.substring(0, cut)) { Markdown.blocks(text.substring(0, cut)) }
    val blocks = remember(head, text) { head + Markdown.blocks(text.substring(cut)) }
    val type = MaterialTheme.typography
    val endsInText = blocks.lastOrNull() is Block.Paragraph
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((index, block) in blocks.withIndex()) key(index) { when (block) {
            is Block.Paragraph -> if (cursor && index == blocks.lastIndex) {
                Text(
                    buildAnnotatedString { append(inlineOf(block.text, color)); append(" "); appendInlineContent(CURSOR, "●") },
                    style = type.bodyLarge, color = color, inlineContent = mapOf(CURSOR to cursorContent(color)),
                )
            } else Text(inlineOf(block.text, color), style = type.bodyLarge, color = color)
            is Block.Heading -> Text(inlineOf(block.text, color), color = color, style = when (block.level) { 1 -> type.headlineSmall; 2 -> type.titleLarge; else -> type.titleMedium })
            is Block.Quote -> Row(Modifier.padding(vertical = 2.dp)) {
                Box(Modifier.width(3.dp).height(20.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)))
                Spacer(Modifier.width(10.dp))
                Text(inlineOf(block.text, color), style = type.bodyLarge, color = color.copy(alpha = 0.8f))
            }
            is Block.Item -> Row(Modifier.padding(start = (block.depth * 16).dp)) {
                val bullet = when {
                    block.checked == true -> "☑"
                    block.checked == false -> "☐"
                    block.ordered -> "${block.number}."
                    else -> "•"
                }
                Text(bullet, style = type.bodyLarge, color = color.copy(alpha = 0.7f), modifier = Modifier.widthIn(min = 22.dp))
                Text(inlineOf(block.text, color), style = type.bodyLarge, color = color)
            }
            is Block.Code -> CodeBlock(block.language, block.code)
            is Block.Table -> TableBlock(block, color)
            Block.Rule -> Box(Modifier.fillMaxWidth().height(1.dp).background(MaterialTheme.colorScheme.outlineVariant))
        } }
        if (cursor && !endsInText) PulseDot(color)
    }
}

private const val CURSOR = "cursor"

@Composable
private fun inlineOf(text: String, color: Color): AnnotatedString = remember(text, color) { inline(text, color) }

private fun cursorContent(color: Color) = InlineTextContent(Placeholder(0.6.em, 0.6.em, PlaceholderVerticalAlign.Center)) { PulseDot(color, Modifier.fillMaxSize()) }

@Composable
private fun PulseDot(color: Color, modifier: Modifier = Modifier.size(10.dp)) {
    val still = LocalDusk.current.reducedMotion
    val pulse = if (still) null else rememberInfiniteTransition(label = "cursor").animateFloat(
        0.55f, 1f, infiniteRepeatable(tween(560, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "cursor",
    )
    Box(
        modifier.testTag("bubble.cursor").graphicsLayer {
            val p = pulse?.value ?: 1f
            scaleX = p; scaleY = p; alpha = 0.5f + 0.5f * p
        }.background(color, CircleShape),
    )
}

@Composable
private fun CodeBlock(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    val scheme = MaterialTheme.colorScheme
    val highlighted = remember(code, scheme) {
        buildAnnotatedString {
            for ((token, part) in Highlight.tokens(code)) {
                val color = when (token) {
                    Token.Keyword -> scheme.primary
                    Token.Text -> scheme.tertiary
                    Token.Comment -> scheme.onSurfaceVariant.copy(alpha = 0.7f)
                    Token.Number -> scheme.secondary
                    Token.Plain -> scheme.onSurface
                }
                withStyle(SpanStyle(color = color, fontStyle = if (token == Token.Comment) FontStyle.Italic else null)) { append(part) }
            }
        }
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerLowest).border(1.dp, scheme.outlineVariant, RoundedCornerShape(18.dp))) {
        Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(language.ifEmpty { "code" }, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
            TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }, colors = ButtonDefaults.textButtonColors(contentColor = scheme.onSurfaceVariant)) {
                Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Copy", style = MaterialTheme.typography.labelLarge)
            }
        }
        SelectionContainer {
            Text(
                highlighted, style = TextStyle(fontFamily = DuskType.mono, fontSize = MaterialTheme.typography.bodySmall.fontSize, lineHeight = MaterialTheme.typography.bodySmall.lineHeight),
                softWrap = false, modifier = Modifier.horizontalScroll(rememberScrollState()).padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
            )
        }
    }
}

@Composable
private fun TableBlock(table: Block.Table, color: Color) {
    Column(Modifier.horizontalScroll(rememberScrollState()).clip(RoundedCornerShape(14.dp)).border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))) {
        (listOf(table.header) + table.rows).forEachIndexed { index, row ->
            Row(Modifier.background(if (index == 0) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent)) {
                row.forEach { cell ->
                    Text(inline(cell, color), style = if (index == 0) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium, color = color,
                        modifier = Modifier.width(140.dp).padding(horizontal = 10.dp, vertical = 8.dp))
                }
            }
        }
    }
}

@Composable
fun ToolLine(message: Message) {
    val tool = message.tool
    val name = tool?.str("spoken") ?: tool?.str("summary") ?: tool?.str("name") ?: "Used a tool"
    val failed = tool?.bool("ok") == false
    Row(Modifier.padding(horizontal = 20.dp, vertical = 2.dp).testTag("tool"), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (failed) Icons.Rounded.ErrorOutline else Icons.Rounded.Build, null, Modifier.size(14.dp), tint = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun CardView(message: Message, workspace: Workspace, botId: String?, threadId: String) {
    val card = message.card ?: return
    val title = card.str("title").orEmpty()
    val subtitle = card.str("subtitle").orEmpty()
    val options = card["options"]?.let { it as? kotlinx.serialization.json.JsonArray }?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty()
    val answered = card.str("answeredText") ?: card.str("answered")
    val closed = card.bool("expired") == true || card.bool("stopped") == true || card.bool("dismissed") == true
    val permission = card.str("tool") != null || card.str("requestType") == "permission"
    var reply by rememberSaveable(message.id) { mutableStateOf("") }
    var sent by remember(message.id) { mutableStateOf<String?>(null) }
    val scheme = MaterialTheme.colorScheme
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 6.dp).fillMaxWidth()
            .clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainerHigh).padding(18.dp).testTag("card"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(36.dp).background(if (permission) scheme.tertiaryContainer else scheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                Icon(if (permission) Icons.Rounded.Lock else Icons.Rounded.HelpOutline, null, tint = if (permission) scheme.onTertiaryContainer else scheme.onPrimaryContainer, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        }
        if (subtitle.isNotBlank()) MarkdownText(subtitle, scheme.onSurfaceVariant)
        val settled = answered ?: sent
        when {
            settled != null -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, tint = scheme.primary, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(settled, style = MaterialTheme.typography.labelLarge, color = scheme.primary)
            }
            closed -> Text(if (card.bool("expired") == true) "This request expired" else if (card.bool("dismissed") == true) "Dismissed" else "Stopped before it was answered", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            botId == null -> Text("Answer this on the computer", style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            else -> {
                options.forEachIndexed { index, option ->
                    val choose = { sent = option; workspace.answer(botId, threadId, message, CardReply.Choose(option)) }
                    val deny = option.equals("Deny", true) || option.equals("No", true)
                    when {
                        index == 0 && !deny -> Button(onClick = choose, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("card.option")) { Text(option) }
                        deny -> OutlinedButton(onClick = choose, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("card.option")) { Text(option) }
                        else -> FilledTonalButton(onClick = choose, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("card.option")) { Text(option) }
                    }
                }
                if (!permission) {
                    OutlinedTextField(
                        reply, { reply = it }, Modifier.fillMaxWidth(), placeholder = { Text("Or answer in your own words") },
                        shape = RoundedCornerShape(20.dp), maxLines = 4,
                    )
                    if (reply.isNotBlank()) Button(onClick = { sent = reply; workspace.answer(botId, threadId, message, CardReply.Answer(reply.trim())) }, modifier = Modifier.align(Alignment.End)) { Text("Send answer") }
                }
                TextButton(onClick = { sent = "Dismissed"; workspace.answer(botId, threadId, message, CardReply.Dismiss) }, modifier = Modifier.align(Alignment.End)) { Text("Dismiss") }
            }
        }
    }
}

@Composable
fun TypingDots(color: Color, dot: Int = 8) {
    val transition = rememberInfiniteTransition(label = "typing")
    val still = LocalDusk.current.reducedMotion
    Row(horizontalArrangement = Arrangement.spacedBy((dot * 0.6f).dp), modifier = Modifier.padding(vertical = (dot * 0.75f).dp)) {
        repeat(3) { index ->
            val lift by transition.animateFloat(
                0f, 0f,
                infiniteRepeatable(keyframes {
                    durationMillis = 1_150
                    0f at index * 150 using FastOutSlowInEasing
                    1f at index * 150 + 260 using FastOutSlowInEasing
                    0f at index * 150 + 560
                }),
                label = "dot$index",
            )
            Box(
                Modifier.size(dot.dp)
                    .graphicsLayer { translationY = if (still) 0f else -lift * dot.dp.toPx() * 0.75f }
                    .background(color.copy(alpha = if (still) 0.6f else 0.4f + 0.6f * lift), CircleShape),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bubble(
    message: Message,
    workspace: Workspace,
    botId: String?,
    threadId: String,
    speaker: Triple<String, String?, String?>?,
    failed: Boolean,
    onLong: (Message, Rect) -> Unit,
    onOpenImage: (String) -> Unit,
    onDownload: (Message, FileRef) -> Unit,
    onRetry: (Message) -> Unit,
    onDiscard: (Message) -> Unit,
    highlighted: Boolean,
    revealFrom: Int? = null,
    held: Boolean = false,
    onReact: ((String) -> Unit)? = null,
    places: MutableMap<String, LayoutCoordinates>? = null,
) {
    val dusk = LocalDusk.current
    val scheme = MaterialTheme.colorScheme
    val split = remember(message.text) { splitAttachments(message.text) }
    val mine = message.isUser
    val pending = message.raw.bool("pending") == true
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).testTag(if (mine) "bubble.user" else "bubble.bot"),
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start,
    ) {
        if (speaker != null && !mine) Row(Modifier.padding(start = 6.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PixelSprite(speaker.second, BotColors.of(speaker.third), Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(speaker.first, style = MaterialTheme.typography.labelMedium, color = BotColors.of(speaker.third))
        }
        split.images.forEach { AttachmentImage(workspace, it.path, it.name, Modifier.padding(bottom = 4.dp), onOpenImage) }
        if (split.files.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(bottom = 4.dp)) {
            split.files.forEach { file -> FileChip(file.name) { onDownload(message, file) } }
        }
        val full = split.text + split.pastes.joinToString("") { "\n\n```\n$it\n```" }
        val text = if (revealFrom != null) rememberReveal(full, revealFrom) else full
        if (full.isNotBlank()) {
            val sending by animateFloatAsState(if (pending && !failed) 1f else 0f, tween(240), label = "sending")
            val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
            fun bounds() = boundsOf(placed[0])
            var pressed by remember { mutableStateOf(false) }
            val sink by animateFloatAsState(if (pressed && !dusk.reducedMotion) 0.96f else 1f, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMedium), label = "sink")
            Row(verticalAlignment = Alignment.Bottom) {
                if (mine && sending > 0f) Icon(
                    Icons.Rounded.Schedule, "Sending…",
                    Modifier.padding(end = 6.dp, bottom = 6.dp).size(14.dp).graphicsLayer { alpha = sending * 0.7f }.testTag("bubble.sending"),
                    tint = scheme.onSurfaceVariant,
                )
                BubbleBody(
                    text, mine, highlighted,
                    Modifier
                        .onPlaced { placed[0] = it; places?.put(message.id, it) }
                        .graphicsLayer { scaleX = sink; scaleY = sink; alpha = if (held) 0f else 1f }
                        .semantics { onLongClick("Message actions") { onLong(message, bounds()); true } }
                        .pointerInput(message.id) {
                            detectTapGestures(
                                onPress = { pressed = true; tryAwaitRelease(); pressed = false },
                                onLongPress = { onLong(message, bounds()) },
                            )
                        },
                )
            }
        }
        val tally = message.reactions.tally()
        ReactionChips(tally, alignEnd = mine, enabled = onReact != null) { emoji -> onReact?.invoke(emoji) }
        if (pending && failed) Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Not sent", style = MaterialTheme.typography.labelMedium, color = scheme.error)
            TextButton(onClick = { onRetry(message) }) { Text("Retry") }
            TextButton(onClick = { onDiscard(message) }) { Text("Discard") }
        }
    }
}

/** A message's bubble in the conversation's style, so the hold menu can lift an exact copy of it. */
@Composable
fun BubbleBody(text: String, mine: Boolean, highlighted: Boolean, modifier: Modifier = Modifier) {
    val dusk = LocalDusk.current
    val scheme = MaterialTheme.colorScheme
    val flat = dusk.chat == Preset.Tonal && !mine
    val background = when {
        highlighted -> scheme.tertiaryContainer
        mine -> dusk.userBubble
        flat -> Color.Transparent
        else -> dusk.botBubble
    }
    val ink = when { highlighted -> scheme.onTertiaryContainer; mine -> dusk.onUserBubble; else -> dusk.onBotBubble }
    val ground by animateColorAsState(background, tween(360), label = "bubble")
    Box(
        modifier
            .widthIn(max = if (flat) 640.dp else 320.dp)
            .clip(BubbleShape(mine))
            .background(ground)
            .padding(horizontal = if (flat) 8.dp else 16.dp, vertical = 11.dp),
    ) {
        if (mine) Text(inline(text, ink), style = MaterialTheme.typography.bodyLarge, color = ink)
        else MarkdownText(text, ink)
    }
}

fun BubbleShape(mine: Boolean) = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomStart = if (mine) 24.dp else 8.dp, bottomEnd = if (mine) 8.dp else 24.dp)

@Composable
fun LiveBubble(text: String?, body: String?, color: String?, onShown: (Int) -> Unit = {}, modifier: Modifier = Modifier) {
    val dusk = LocalDusk.current
    val shown = rememberReveal(text.orEmpty())
    SideEffect { onShown(shown.length) }
    Row(modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp).testTag("bubble.live"), verticalAlignment = Alignment.Bottom) {
        Box(
            Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(24.dp, 24.dp, 24.dp, 8.dp))
                .background(if (dusk.chat == Preset.Tonal) Color.Transparent else dusk.botBubble)
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow))
                .padding(horizontal = 16.dp, vertical = 11.dp),
        ) {
            if (shown.isBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                PixelSprite(body, BotColors.of(color), Modifier.size(20.dp), Mood.Working)
                Spacer(Modifier.width(10.dp))
                TypingDots(dusk.onBotBubble)
            } else MarkdownText(shown, dusk.onBotBubble, cursor = true)
        }
    }
}

/** Where a placed bubble is on screen now; worked out only when asked, not on every scroll frame. */
internal fun boundsOf(coordinates: LayoutCoordinates?): Rect =
    coordinates?.takeIf { it.isAttached }?.let { Rect(it.positionInRoot(), it.size.toSize()) } ?: Rect.Zero
