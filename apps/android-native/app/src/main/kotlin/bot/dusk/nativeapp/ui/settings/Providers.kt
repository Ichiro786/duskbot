package bot.dusk.nativeapp.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.Provider
import bot.dusk.nativeapp.protocol.ProviderRefusal
import bot.dusk.nativeapp.protocol.SignIn
import bot.dusk.nativeapp.protocol.SignInFlow
import bot.dusk.nativeapp.protocol.cancelSignIn
import bot.dusk.nativeapp.protocol.checkProvider
import bot.dusk.nativeapp.protocol.finishSignIn
import bot.dusk.nativeapp.protocol.installProgress
import bot.dusk.nativeapp.protocol.installProvider
import bot.dusk.nativeapp.protocol.providers
import bot.dusk.nativeapp.protocol.refreshProviderModels
import bot.dusk.nativeapp.protocol.signInStatus
import bot.dusk.nativeapp.protocol.signOutProvider
import bot.dusk.nativeapp.protocol.startSignIn
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.common.DialogAction
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassDialog
import bot.dusk.nativeapp.ui.common.GlassSheet
import bot.dusk.nativeapp.ui.common.GlassTopBar
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.SectionLabel
import bot.dusk.nativeapp.ui.common.SettingRow
import bot.dusk.nativeapp.ui.common.rememberHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private fun said(e: Exception): String = when (e) {
    is ProviderRefusal -> e.message
    is HttpError -> (e.answer as? kotlinx.serialization.json.JsonObject)?.get("error")
        ?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }?.take(200) ?: "The workspace answered ${e.status}"
    else -> "Couldn't reach the workspace"
}

internal fun providerStatus(p: Provider): String = when {
    p.ready -> listOfNotNull("Ready", p.version, if (p.models > 0) "${p.models} models" else null).joinToString(" · ")
    p.keyed -> "Needs an API key"
    p.missing -> if (p.installable) "Not installed · can install" else "Not installed on the computer"
    p.signedIn == false -> "Not signed in"
    else -> p.reason ?: "Not ready"
}

/**
 * Every AI provider the workspace knows, ready ones first. From here a provider can be installed on the workspace,
 * signed in or out, checked with a real one-line message, and its model list refreshed.
 */
@Composable
fun ProvidersScreen(model: AppModel, onBack: () -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    var reload by remember { mutableIntStateOf(0) }
    var fresh by remember { mutableStateOf(false) }
    var list by remember { mutableStateOf<List<Provider>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(reload, ws.client) {
        problem = null
        try {
            list = (ws.client ?: throw IllegalStateException()).providers(fresh)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            problem = if (ws.client == null) "${ws.saved.shown} isn't connected" else said(e)
        }
        fresh = false
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("providers")) {
        GlassTopBar("Providers", onBack, subtitle = ws.saved.shown) {
            IconButton(onClick = { fresh = true; reload++ }, modifier = Modifier.testTag("providers.refresh")) { Icon(Icons.Rounded.Refresh, "Check again") }
        }
        val all = list
        when {
            all == null && problem != null -> Empty("Providers unavailable", problem!!, Modifier.fillMaxWidth()) { TextButton(onClick = { reload++ }) { Text("Try again") } }
            all == null -> Loading(Modifier.fillMaxWidth().padding(32.dp))
            else -> LazyColumn(Modifier.weight(1f)) {
                val ready = all.filter { it.ready }
                val setup = all.filter { !it.ready && !it.keyed }
                val keyed = all.filter { !it.ready && it.keyed }
                listOf("Ready" to ready, "Set up" to setup, "API key" to keyed).forEach { (title, group) ->
                    if (group.isNotEmpty()) {
                        item(key = "h.$title") { SectionLabel(title) }
                        items(group, key = { it.id }) { p -> ProviderRow(p) { open = p.id } }
                    }
                }
            }
        }
    }
    val chosen = list?.firstOrNull { it.id == open }
    if (chosen != null) ProviderSheet(ws, chosen, onDismiss = { open = null }, changed = { reload++ })
}

@Composable
private fun ProviderRow(p: Provider, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp)
            .testTag("provider.${p.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(if (p.ready) scheme.primaryContainer else scheme.surfaceContainerHighest), contentAlignment = Alignment.Center) {
            Text(p.name.take(1).uppercase(), style = MaterialTheme.typography.titleMedium, color = if (p.ready) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
        }
        Spacer(Modifier.size(14.dp))
        Column(Modifier.weight(1f)) {
            Text(p.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(providerStatus(p), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box(Modifier.size(10.dp).clip(CircleShape).background(if (p.ready) scheme.primary else scheme.outline))
    }
}

@Composable
private fun ProviderSheet(ws: Workspace, p: Provider, onDismiss: () -> Unit, changed: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val snackbar = LocalSnackbar.current
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    var flow by remember { mutableStateOf<SignInFlow?>(null) }
    var code by remember { mutableStateOf("") }
    var progress by remember { mutableStateOf<Float?>(null) }
    var signingOut by remember { mutableStateOf(false) }
    fun openPage(url: String) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } }
    fun run(label: String, work: suspend () -> String?) {
        if (busy != null) return
        busy = label
        note = null
        scope.launch {
            try { note = work() } catch (e: CancellationException) { throw e } catch (e: Exception) { note = said(e) } finally { busy = null }
        }
    }
    val client = ws.client
    LaunchedEffect(flow?.flowId, flow?.waiting) {
        val f = flow ?: return@LaunchedEffect
        if (!f.waiting || p.signIn != SignIn.DeviceCode || f.flowId == null) return@LaunchedEffect
        while (true) {
            delay(3_000)
            val next = runCatching { client?.signInStatus(p.id, f.flowId!!) }.getOrNull() ?: continue
            if (!next.waiting) {
                flow = null
                if (next.done) { haptic(Haptic.CONFIRM); snackbar.showSnackbar("${p.name} is signed in"); changed() } else note = next.message ?: "The sign-in ${next.phase}"
                break
            }
        }
    }
    GlassSheet(onDismiss = {
        flow?.flowId?.let { id -> if (flow?.waiting == true) scope.launch { runCatching { client?.cancelSignIn(p.id, id) } } }
        onDismiss()
    }, tag = "provider.sheet") { _ ->
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(p.name, style = MaterialTheme.typography.headlineSmall)
            Text(providerStatus(p), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!p.ready && p.reason != null && !p.keyed) Text(p.reason!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            p.update?.let { Text("$it is available on the computer.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary) }
            if (client == null) Text("Connect to ${ws.saved.shown} to change its providers.", style = MaterialTheme.typography.bodyMedium)
            else if (p.readOnly) Text("This provider is managed for you and can't be changed here.", style = MaterialTheme.typography.bodyMedium)
            else when {
                p.keyed && !p.ready -> {
                    Text(
                        "Add its API key in dusk bot on the computer, in Settings, API keys. A key must be sealed for the workspace before it leaves a device, and this phone can't seal one yet.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    p.docsUrl?.let { url -> FilledTonalButton(onClick = { openPage(url) }) { Text("Get a key") } }
                }
                p.missing && p.installable -> {
                    progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().testTag("provider.progress")) }
                    Button(enabled = busy == null, onClick = {
                        run("install") { coroutineScope {
                            val watch = launch {
                                while (true) {
                                    delay(1_000)
                                    val (_, got) = runCatching { client.installProgress(p.id) }.getOrNull() ?: continue
                                    progress = got?.total?.takeIf { it > 0 }?.let { (got.received.toFloat() / it).coerceIn(0f, 1f) } ?: if (got?.settingUp == true) 1f else progress
                                }
                            }
                            try { client.installProvider(p.id) } finally { watch.cancel(); progress = null }
                            changed()
                            "${p.name} is installed"
                        } }
                    }, modifier = Modifier.testTag("provider.install")) { Text(if (busy == "install") "Installing…" else "Install on ${ws.saved.shown}") }
                }
                p.missing -> Text("Install ${p.name} on the computer first; the workspace can't install it by itself.", style = MaterialTheme.typography.bodyMedium)
                p.signIn == SignIn.OnComputer && !p.ready -> Text(
                    "Sign in to ${p.name} in dusk bot on the computer. Its sign-in page returns to the computer itself, so it can't finish on a phone.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            val f = flow
            if (f != null && f.waiting) {
                when (p.signIn) {
                    SignIn.DeviceCode -> {
                        Text("Open the sign-in page and enter this code:", style = MaterialTheme.typography.bodyMedium)
                        f.userCode?.let { userCode ->
                            Text(userCode, style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace, modifier = Modifier.testTag("provider.userCode"))
                            TextButton(onClick = { clipboard.setText(AnnotatedString(userCode)) }) { Text("Copy code") }
                        }
                        f.url?.let { url -> FilledTonalButton(onClick = { openPage(url) }) { Text("Open sign-in page") } }
                        Text("This finishes by itself once you approve it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    SignIn.PasteCode -> {
                        f.url?.let { url -> FilledTonalButton(onClick = { openPage(url) }) { Text("Open sign-in page") } }
                        Text("Sign in there, then paste the code it shows.", style = MaterialTheme.typography.bodyMedium)
                        OutlinedTextField(
                            code, { code = it.take(600) }, singleLine = true, placeholder = { Text("Code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().testTag("provider.code"),
                        )
                        Button(enabled = code.isNotBlank() && busy == null, onClick = {
                            val id = f.flowId ?: return@Button
                            run("finish") { client!!.finishSignIn(p.id, id, code); code = ""; flow = null; changed(); "${p.name} is signed in" }
                        }) { Text("Finish sign-in") }
                    }
                    else -> Unit
                }
                TextButton(onClick = { f.flowId?.let { id -> scope.launch { runCatching { client?.cancelSignIn(p.id, id) } } }; flow = null }) { Text("Cancel sign-in") }
            } else if (client != null && !p.readOnly && !p.keyed && !p.missing && (p.signIn == SignIn.PasteCode || p.signIn == SignIn.DeviceCode) && p.signedIn != true) {
                Button(enabled = busy == null, onClick = {
                    run("signin") {
                        val started = client.startSignIn(p.id) ?: return@run "The workspace didn't start a sign-in"
                        if (started.done) { changed(); "${p.name} is signed in" } else { flow = started; started.url?.let(::openPage); null }
                    }
                }, modifier = Modifier.testTag("provider.signIn")) { Text("Sign in") }
            }
            if (client != null && p.ready) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = busy == null, onClick = {
                        run("check") {
                            if (client.checkProvider(p.id).getOrThrow() == true) "${p.name} answered" else "${p.name} has no quick check; it's ready"
                        }
                    }, modifier = Modifier.testTag("provider.check")) { Text(if (busy == "check") "Checking…" else "Check") }
                    TextButton(enabled = busy == null, onClick = { run("models") { client.refreshProviderModels(p.id); changed(); "Models refreshed" } }) { Text("Refresh models") }
                }
                if (p.canSignOut && !p.readOnly) TextButton(enabled = busy == null, onClick = { signingOut = true }) { Text("Sign out", color = MaterialTheme.colorScheme.error) }
            }
            note?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("provider.note")) }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (signingOut) GlassDialog(
        "Sign out of ${p.name}?",
        "Bots using ${p.name} stop answering until it's signed in again.",
        onDismiss = { signingOut = false },
        confirm = DialogAction("Sign out", "provider.signOut.confirm", destructive = true) {
            signingOut = false
            run("signout") { client?.signOutProvider(p.id); changed(); "Signed out of ${p.name}" }
        },
        dismiss = DialogAction("Cancel") { signingOut = false },
    )
}
