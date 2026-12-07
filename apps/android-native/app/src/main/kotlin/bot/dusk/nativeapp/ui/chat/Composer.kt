package bot.dusk.nativeapp.ui.chat

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import bot.dusk.nativeapp.data.Preset
import androidx.compose.ui.graphics.Color
import bot.dusk.nativeapp.ui.theme.Surface
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.protocol.mentioned
import bot.dusk.nativeapp.protocol.Bot
import androidx.compose.foundation.layout.PaddingValues
import bot.dusk.nativeapp.ui.theme.Cookie9
import bot.dusk.nativeapp.ui.theme.Cookie4
import bot.dusk.nativeapp.ui.theme.LocalDusk
import bot.dusk.nativeapp.ui.common.pressScale
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.material.icons.rounded.ArrowUpward
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Reply
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import bot.dusk.nativeapp.data.Settings
import bot.dusk.nativeapp.data.Upload
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.protocol.Message
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.theme.glass
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

object ComposerTags {
    const val FIELD = "composer.field"
    const val PLUS = "composer.plus"
    const val PICKER = "composer.picker"
    const val SEND = "composer.send"
    const val STOP = "composer.stop"
}

const val MAX_UPLOAD_BYTES = 50L * 1024 * 1024

@Stable
class ComposerState {
    var text by mutableStateOf(TextFieldValue(""))
    val uploads = mutableStateListOf<Upload>()
    var replyTo by mutableStateOf<Message?>(null)
    var editing by mutableStateOf<Message?>(null)
    var picker by mutableStateOf(false)

    val busyUploading get() = uploads.any { it.path == null && it.failed == null }
    val canSend get() = !busyUploading && (text.text.isNotBlank() || uploads.any { it.path != null })

    fun insert(addition: String) {
        val current = text.text
        val glue = if (current.isEmpty() || current.endsWith(" ") || current.endsWith("\n")) "" else " "
        val next = current + glue + addition
        text = TextFieldValue(next, TextRange(next.length))
    }

    /** What follows an @ the cursor is in, while a name is being typed; null when it isn't. */
    fun mentionQuery(): String? {
        val before = text.text.substring(0, text.selection.end.coerceIn(0, text.text.length))
        val at = before.lastIndexOf('@')
        if (at < 0 || (at > 0 && !before[at - 1].isWhitespace())) return null
        val query = before.substring(at + 1)
        return query.takeIf { it.length <= 30 && '\n' !in it && query.count { c -> c == ' ' } <= 2 }
    }

    /** Puts [name] in place of the @ being typed, with a space after it. */
    fun completeMention(name: String) {
        val end = text.selection.end.coerceIn(0, text.text.length)
        val at = text.text.substring(0, end).lastIndexOf('@')
        if (at < 0) return
        val next = text.text.substring(0, at) + "@" + name + " " + text.text.substring(end)
        text = TextFieldValue(next, TextRange(at + name.length + 2))
    }

    fun startEdit(message: Message) {
        editing = message
        replyTo = null
        uploads.clear()
        val shown = splitAttachments(message.text).text
        text = TextFieldValue(shown, TextRange(shown.length))
    }

    fun clear() {
        text = TextFieldValue("")
        uploads.clear()
        replyTo = null
        editing = null
    }

    /** The message text this composer sends: what was typed, then one line per finished upload. */
    fun outgoing(): String = composeMessage(
        text.text,
        uploads.filter { it.image && it.path != null }.map { FileRef(it.path!!, it.name) },
        uploads.filter { !it.image && it.path != null }.map { FileRef(it.path!!, it.name) },
    )
}

/** The input row with its in-window attachment panel. The + button can never take focus, so the field and its keyboard stay put while the panel opens. */
@Composable
fun ComposerBar(
    state: ComposerState,
    working: Boolean,
    enabled: Boolean,
    placeholder: String,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onPhotos: () -> Unit,
    onCamera: () -> Unit,
    onFiles: () -> Unit,
    onVoice: (() -> Unit)?,
    modifier: Modifier = Modifier,
    focus: FocusRequester = remember { FocusRequester() },
) {
    val haptic = rememberHaptic()
    val scheme = MaterialTheme.colorScheme
    Column(modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedVisibility(state.picker, enter = expandVertically(expandFrom = Alignment.Bottom) + fadeIn(), exit = shrinkVertically(shrinkTowards = Alignment.Bottom) + fadeOut()) {
            Row(
                Modifier.fillMaxWidth().glass(RoundedCornerShape(32.dp), surface = Surface.Overlay, style = LocalDusk.current.chat).padding(10.dp).testTag(ComposerTags.PICKER),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PickerOption(Icons.Rounded.PhotoLibrary, "Photos", "Photo picker", Cookie9, Modifier.weight(1f)) { state.picker = false; onPhotos() }
                PickerOption(Icons.Rounded.PhotoCamera, "Camera", "Take photo", RoundedCornerShape(22.dp), Modifier.weight(1f)) { state.picker = false; onCamera() }
                PickerOption(Icons.Rounded.Description, "Files", "Any document", Cookie4, Modifier.weight(1f)) { state.picker = false; onFiles() }
            }
        }
        val context = state.editing?.let { "Editing your message" to Icons.Rounded.Edit }
            ?: state.replyTo?.let { "Replying to: " + preview(it).removePrefix("You: ") to Icons.Rounded.Reply }
        if (context != null) Row(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp), elevated = false, style = LocalDusk.current.chat).padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(context.second, null, Modifier.size(18.dp), tint = scheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(context.first, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            SmallIcon(Icons.Rounded.Close, "Cancel") {
                if (state.editing != null) state.clear() else state.replyTo = null
            }
        }
        if (state.uploads.isNotEmpty()) LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.uploads, key = { it.id }) { upload -> UploadChip(upload) { state.uploads.remove(upload) } }
        }
        Row(verticalAlignment = Alignment.Bottom) {
            val plusLabel = if (state.picker) "Close attachments" else "Add attachment"
            val still = LocalDusk.current.reducedMotion
            val open = animateFloatAsState(if (state.picker) 1f else 0f, if (still) snap() else spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium), label = "plus")
            val corner by animateDpAsState(if (state.picker) 20.dp else 28.dp, if (still) snap() else spring(stiffness = Spring.StiffnessMedium), label = "plusShape")
            val plusShape = RoundedCornerShape(corner)
            Box(
                Modifier.size(56.dp).focusProperties { canFocus = false }
                    .glass(plusShape, style = LocalDusk.current.chat)
                    .drawBehind { drawRect(scheme.primary.copy(alpha = open.value)) }
                    .clickable(enabled = enabled && state.editing == null, role = Role.Button, onClickLabel = plusLabel) { haptic(Haptic.TAP); state.picker = !state.picker }
                    .semantics { contentDescription = plusLabel }
                    .testTag(ComposerTags.PLUS),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Add, null,
                    Modifier.graphicsLayer { rotationZ = 45f * open.value },
                    tint = lerp(scheme.onSurface, scheme.onPrimary, open.value),
                )
            }
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier.weight(1f).heightIn(min = 56.dp).glass(RoundedCornerShape(28.dp), style = LocalDusk.current.chat).padding(start = 20.dp, end = 4.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                Box(Modifier.weight(1f).align(Alignment.CenterVertically).padding(vertical = 14.dp)) {
                    if (state.text.text.isEmpty()) Text(placeholder, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1)
                    BasicTextField(
                        state.text, { state.text = it },
                        enabled = enabled,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
                        cursorBrush = SolidColor(scheme.primary),
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag(ComposerTags.FIELD),
                    )
                }
                if (onVoice != null && state.text.text.isEmpty() && !working) SmallIcon(Icons.Rounded.Mic, "Dictate", Modifier.padding(bottom = 8.dp).focusProperties { canFocus = false }, onVoice)
                val showStop = working && !state.canSend
                val lit = showStop || state.canSend
                val sendGround by animateColorAsState(
                    if (lit) scheme.primary else if (LocalDusk.current.chat == Preset.Ink) Color.Transparent else scheme.surfaceContainerHighest,
                    tween(180), label = "send",
                )
                Box(
                    Modifier.padding(vertical = 4.dp).size(width = 52.dp, height = 48.dp).focusProperties { canFocus = false }.clip(CircleShape)
                        .background(sendGround)
                        .clickable(enabled = enabled && (showStop || state.canSend), role = Role.Button) {
                            if (showStop) { haptic(Haptic.TAP); onStop() } else { haptic(Haptic.CONFIRM); onSend() }
                        }
                        .semantics { contentDescription = if (showStop) "Stop" else if (state.editing != null) "Save edit" else "Send" }
                        .testTag(if (showStop) ComposerTags.STOP else ComposerTags.SEND),
                    contentAlignment = Alignment.Center,
                ) {
                    Crossfade(showStop, animationSpec = tween(160), label = "sendIcon") { stop ->
                        Icon(if (stop) Icons.Rounded.Stop else Icons.Rounded.ArrowUpward, null, tint = if (lit) scheme.onPrimary else scheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun PickerOption(icon: ImageVector, label: String, hint: String, shape: Shape, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val press = remember { MutableInteractionSource() }
    Column(
        modifier.pressScale(press, 0.94f).clip(RoundedCornerShape(26.dp)).background(scheme.surfaceContainerLowest.copy(alpha = if (LocalDusk.current.dark) 0.55f else 0.9f))
            .focusProperties { canFocus = false }.clickable(press, LocalIndication.current, role = Role.Button, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(60.dp).clip(shape).background(scheme.primaryContainer), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = scheme.onPrimaryContainer)
        }
        Spacer(Modifier.size(10.dp))
        Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 1)
        Text(hint, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SmallIcon(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(40.dp).clip(CircleShape).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
}

@Composable
private fun UploadChip(upload: Upload, onRemove: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val thumb by produceState<ImageBitmap?>(null, upload.preview) { value = upload.preview?.let { runCatching { Images.decode(it, 256) }.getOrNull() } }
    Box(Modifier.size(72.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHighest)) {
        val image = thumb
        if (image != null) Image(image, upload.name, contentScale = ContentScale.Crop, modifier = Modifier.size(72.dp))
        else Column(Modifier.padding(8.dp)) {
            Icon(if (upload.failed != null) Icons.Rounded.ErrorOutline else Icons.Rounded.Description, null, Modifier.size(20.dp), tint = if (upload.failed != null) scheme.error else scheme.onSurfaceVariant)
            Text(upload.name, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (upload.path == null && upload.failed == null) Box(Modifier.size(72.dp).background(scheme.scrim.copy(alpha = 0.35f)), contentAlignment = Alignment.Center) {
            bot.dusk.nativeapp.ui.common.LoadingIndicator(Modifier.size(28.dp))
        }
        Box(
            Modifier.align(Alignment.TopEnd).padding(4.dp).size(22.dp).clip(CircleShape).background(scheme.scrim.copy(alpha = 0.6f))
                .clickable(role = Role.Button, onClickLabel = "Remove ${upload.name}", onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Close, "Remove", Modifier.size(14.dp), tint = scheme.inverseOnSurface) }
    }
}

private fun nameOf(context: Context, uri: Uri): Pair<String, Long> {
    var name = uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    var size = -1L
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                c.getString(0)?.let { name = it }
                if (!c.isNull(1)) size = c.getLong(1)
            }
        }
    }
    return name to size
}

/** Reads a picked document and uploads it to the workspace, updating its chip as it goes. */
private fun CoroutineScope.attach(context: Context, workspace: Workspace, state: ComposerState, uri: Uri) {
    val (name, size) = nameOf(context, uri)
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    val id = UUID.randomUUID().toString()
    val image = mime.startsWith("image/") && mime != "image/svg+xml"
    state.uploads += Upload(id, name, mime, size, image = image)
    fun update(change: (Upload) -> Upload) {
        val at = state.uploads.indexOfFirst { it.id == id }
        if (at >= 0) state.uploads[at] = change(state.uploads[at])
    }
    launch {
        try {
            if (size > MAX_UPLOAD_BYTES) { update { it.copy(failed = "Larger than 50 MB") }; return@launch }
            val bytes = withContext(Dispatchers.IO) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_UPLOAD_BYTES) return@use null
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }
            if (bytes == null) { update { it.copy(failed = "Couldn't read this file") }; return@launch }
            if (image) update { it.copy(preview = bytes) }
            val client = workspace.client ?: run { update { it.copy(failed = "Not connected") }; return@launch }
            val saved = client.upload(name, mime, bytes)
            update { it.copy(path = saved.path, name = saved.name, image = saved.image, size = saved.bytes) }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            update { it.copy(failed = (e as? bot.dusk.nativeapp.protocol.HttpError)?.let { h -> "Upload refused (${h.status})" } ?: "Upload failed") }
        }
    }
}

/** The composer wired to the device: photo picker, camera, documents, dictation, drafts, and sending to the workspace. */
@OptIn(FlowPreview::class)
@Composable
fun Composer(
    state: ComposerState,
    workspace: Workspace,
    settings: Settings,
    botId: String?,
    roomId: String?,
    threadId: String,
    working: Boolean,
    online: Boolean,
    placeholder: String,
    onSent: () -> Unit,
    modifier: Modifier = Modifier,
    members: List<Bot> = emptyList(),
    model: bot.dusk.nativeapp.protocol.ModelSelection? = null,
    onModel: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }

    LaunchedEffect(threadId) {
        val draft = settings.draft(threadId)
        if (state.text.text.isEmpty() && draft.isNotEmpty()) state.text = TextFieldValue(draft, TextRange(draft.length))
        snapshotFlow { state.text.text to state.editing }.debounce(400).collect { (text, editing) ->
            if (editing == null) settings.saveDraft(threadId, text)
        }
    }

    fun refocus() { runCatching { focus.requestFocus() } }

    val photos = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
        uris.forEach { scope.attach(context, workspace, state, it) }
        refocus()
    }
    val documents = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        uris.take(10).forEach { scope.attach(context, workspace, state, it) }
        refocus()
    }
    var shot by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = shot
        if (ok && uri != null) scope.attach(context, workspace, state, uri)
        refocus()
    }
    fun takePhoto() {
        val dir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "photo-${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        shot = uri
        camera.launch(uri)
    }
    val cameraPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) takePhoto() }
    val voice = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { state.insert(it) }
        refocus()
    }
    val voiceIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
    }
    val canDictate = remember { voiceIntent.resolveActivity(context.packageManager) != null }

    val query = if (roomId != null) state.mentionQuery() else null
    val matches = query?.let { q -> members.filter { it.name.startsWith(q, ignoreCase = true) || it.name.contains(" $q", ignoreCase = true) } }.orEmpty()
    Column(modifier) {
        AnimatedVisibility(matches.isNotEmpty(), enter = fadeIn() + expandVertically(), exit = fadeOut() + shrinkVertically()) {
            MentionChips(matches) { state.completeMention(it.name); focus.requestFocus() }
        }
        if (onModel != null) ModelChip(model, enabled = online, onClick = onModel, modifier = Modifier.padding(start = 14.dp, top = 6.dp))
        ComposerBar(
            state = state,
            working = working,
            enabled = online,
            placeholder = placeholder,
            focus = focus,
            onSend = {
                val editing = state.editing
                if (editing != null && botId != null) {
                    val text = state.text.text.trim()
                    val kept = splitAttachments(editing.text)
                    val full = composeMessage(text, kept.images, kept.files)
                    workspace.act { it.edit(botId, threadId, editing.id, full) }
                } else {
                    val outgoing = state.outgoing()
                    workspace.send(botId, roomId, threadId, outgoing, state.replyTo?.id, mentions = if (roomId != null) mentioned(outgoing, members) else emptyList())
                }
                state.clear()
                scope.launch { settings.saveDraft(threadId, "") }
                onSent()
            },
            onStop = { workspace.act { it.interrupt(botId, roomId, threadId) } },
            onPhotos = { photos.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
            onCamera = {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) takePhoto()
                else cameraPermission.launch(Manifest.permission.CAMERA)
            },
            onFiles = { runCatching { documents.launch(arrayOf("*/*")) } },
            onVoice = if (canDictate) ({ voice.launch(voiceIntent) }) else null,
        )
    }
}

@Composable
private fun MentionChips(bots: List<Bot>, onPick: (Bot) -> Unit) {
    val haptic = rememberHaptic()
    LazyRow(
        contentPadding = PaddingValues(horizontal = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).testTag("mention.list"),
    ) {
        items(bots, key = { it.id }) { bot ->
            Row(
                Modifier.clip(CircleShape).glass(CircleShape, style = LocalDusk.current.chat).clickable(role = Role.Button) { haptic(Haptic.TAP); onPick(bot) }
                    .padding(start = 4.dp, end = 14.dp, top = 4.dp, bottom = 4.dp).testTag("mention.${bot.name}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BotAvatar(bot.name, bot.body, bot.color, 30.dp)
                Spacer(Modifier.width(8.dp))
                Text("@${bot.name}", style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
