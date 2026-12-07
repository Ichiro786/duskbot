package bot.dusk.nativeapp.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.NewReleases
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sell
import androidx.compose.material.icons.rounded.Terminal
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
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
import bot.dusk.nativeapp.ui.common.DialogAction
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassDialog
import bot.dusk.nativeapp.ui.common.GlassTopBar
import bot.dusk.nativeapp.ui.common.Haptic
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import bot.dusk.nativeapp.ui.common.SectionLabel
import bot.dusk.nativeapp.ui.common.SettingRow
import bot.dusk.nativeapp.ui.common.contentPadding
import bot.dusk.nativeapp.ui.common.rememberHaptic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private fun said(e: Exception): String = when (e) {
    is ProviderRefusal -> e.message
    is HttpError -> ((e.answer as? JsonObject)?.get("error") as? JsonPrimitive)?.content?.take(200) ?: "The workspace answered ${e.status}"
    else -> "Couldn't reach the workspace"
}

/** What stands between a provider and being usable, in the order the list groups them. */
internal enum class Need(val heading: String, val action: String?) {
    None("Ready", null),
    SignIn("Needs sign-in", "Sign in"),
    Install("Not installed", "Install"),
    Key("API key", "Add key"),
    Other("Unavailable", null),
}

internal fun Provider.need(): Need = when {
    ready -> Need.None
    keyed -> Need.Key
    missing -> Need.Install
    signedIn == false -> Need.SignIn
    else -> Need.Other
}

internal fun providerStatus(p: Provider): String = when (p.need()) {
    Need.None -> listOfNotNull("Ready", p.version, if (p.models > 0) "${p.models} models" else null).joinToString(" · ")
    Need.Key -> "Runs on an API key"
    Need.Install -> if (p.installable) "Not installed · the workspace can install it" else "Not installed on the computer"
    Need.SignIn -> "Installed · not signed in"
    Need.Other -> p.reason ?: "Not ready"
}

private fun Provider.icon(): ImageVector = if (keyed) Icons.Rounded.Key else Icons.Rounded.Terminal

private class Loaded(val list: List<Provider>?, val problem: String?)

@Composable
private fun rememberProviders(ws: Workspace, reload: Int, fresh: () -> Boolean): Loaded {
    var loaded by remember { mutableStateOf(Loaded(null, null)) }
    LaunchedEffect(reload, ws.client) {
        loaded = try {
            Loaded((ws.client ?: throw IllegalStateException()).providers(fresh()), null)
        } catch (e: CancellationException) { throw e } catch (e: Exception) {
            Loaded(loaded.list, if (ws.client == null) "${ws.saved.shown} isn't connected" else said(e))
        }
    }
    return loaded
}

/** Every AI provider the workspace knows, grouped by what each still needs. */
@Composable
fun ProvidersScreen(model: AppModel, onBack: () -> Unit, open: (String) -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    var reload by remember { mutableIntStateOf(0) }
    var fresh by remember { mutableStateOf(false) }
    var resumed by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        if (resumed++ > 0) reload++
        onPauseOrDispose {}
    }
    val loaded = rememberProviders(ws, reload) { fresh.also { fresh = false } }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("providers")) {
        GlassTopBar("Providers", onBack, subtitle = ws.saved.shown) {
            IconButton(onClick = { fresh = true; reload++ }, modifier = Modifier.testTag("providers.refresh")) { Icon(Icons.Rounded.Refresh, "Check again") }
        }
        val all = loaded.list
        when {
            all == null && loaded.problem != null -> Empty("Providers unavailable", loaded.problem, Modifier.fillMaxWidth()) { TextButton(onClick = { reload++ }) { Text("Try again") } }
            all == null -> Loading(Modifier.fillMaxWidth().padding(32.dp))
            all.isEmpty() -> Empty("No providers", "${ws.saved.shown} doesn't list any AI providers.", Modifier.fillMaxWidth())
            else -> LazyColumn(Modifier.weight(1f), contentPadding = contentPadding) {
                item(key = "summary") { Summary(all) }
                Need.entries.forEach { need ->
                    val group = all.filter { it.need() == need }
                    if (group.isNotEmpty()) {
                        item(key = "h.${need.name}") { SectionLabel(need.heading) }
                        items(group, key = { it.id }) { p ->
                            SettingRow(p.name, providerStatus(p), p.icon(), onClick = { open(p.id) }, modifier = Modifier.testTag("provider.${p.id}")) {
                                when {
                                    p.ready -> Icon(Icons.Rounded.CheckCircle, "Ready", tint = MaterialTheme.colorScheme.primary)
                                    need.action != null && !p.readOnly -> Text(need.action, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Summary(all: List<Provider>) {
    val ready = all.count { it.ready }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp).testTag("providers.summary")) {
        Text(
            when (ready) { 0 -> "None ready yet"; all.size -> "All ${all.size} ready"; else -> "$ready of ${all.size} ready" },
            style = MaterialTheme.typography.headlineSmall,
        )
        Text(
            "Your bots answer through these. Open one to install it on the workspace, sign in, or send it a test message.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

private class Note(val text: String, val ok: Boolean)

/** One provider: its state, and what can be done about it from this phone. */
@Composable
fun ProviderScreen(model: AppModel, id: String, onBack: () -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    var reload by remember { mutableIntStateOf(0) }
    val loaded = rememberProviders(ws, reload) { false }
    val p = loaded.list?.firstOrNull { it.id == id }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("provider.detail")) {
        GlassTopBar(p?.name ?: "Provider", onBack, subtitle = ws.saved.shown)
        when {
            p != null -> ProviderBody(model, ws, p, changed = { reload++ })
            loaded.problem != null -> Empty("Provider unavailable", loaded.problem, Modifier.fillMaxWidth()) { TextButton(onClick = { reload++ }) { Text("Try again") } }
            loaded.list != null -> Empty("Not found", "${ws.saved.shown} no longer lists this provider.", Modifier.fillMaxWidth())
            else -> Loading(Modifier.fillMaxWidth().padding(32.dp))
        }
    }
}

@Composable
private fun ProviderBody(model: AppModel, ws: Workspace, p: Provider, changed: () -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val haptic = rememberHaptic()
    val scope = rememberCoroutineScope()
    val client = ws.client
    var busy by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<Note?>(null) }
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
            try {
                work()?.let { haptic(Haptic.CONFIRM); note = Note(it, ok = true) }
            } catch (e: CancellationException) { throw e } catch (e: Exception) {
                haptic(Haptic.REJECT); note = Note(said(e), ok = false)
            } finally { busy = null }
        }
    }
    LaunchedEffect(flow?.flowId, flow?.waiting) {
        val f = flow ?: return@LaunchedEffect
        val flowId = f.flowId ?: return@LaunchedEffect
        if (!f.waiting || p.signIn != SignIn.DeviceCode) return@LaunchedEffect
        while (true) {
            delay(3_000)
            val next = runCatching { client?.signInStatus(p.id, flowId) }.getOrNull() ?: continue
            if (!next.waiting) {
                flow = null
                if (next.done) { haptic(Haptic.CONFIRM); note = Note("${p.name} is signed in", ok = true); changed() }
                else note = Note(next.message ?: "The sign-in ${next.phase}", ok = false)
                break
            }
        }
    }
    DisposableEffect(Unit) {
        onDispose { flow?.takeIf { it.waiting }?.flowId?.let { fid -> model.viewModelScope.launch { runCatching { client?.cancelSignIn(p.id, fid) } } } }
    }
    val editable = client != null && !p.readOnly
    val canSignIn = editable && !p.keyed && !p.missing && p.signedIn != true && (p.signIn == SignIn.PasteCode || p.signIn == SignIn.DeviceCode)
    fun busyMark(label: String): @Composable () -> Unit = { if (busy == label) LoadingIndicator(Modifier.size(28.dp)) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header(p)
        AnimatedVisibility(note != null) {
            note?.let { NoteCard(it) }
        }
        explanation(ws, p, client != null)?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        }

        val f = flow
        if (f != null && f.waiting) {
            SectionLabel("Sign in")
            Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when (p.signIn) {
                    SignIn.DeviceCode -> {
                        Text("Open the sign-in page and enter this code. It finishes by itself once you approve it.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        f.userCode?.let { userCode ->
                            Row(
                                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerHigh, RoundedCornerShape(20.dp)).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(userCode, style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f).testTag("provider.userCode"))
                                TextButton(onClick = { clipboard.setText(AnnotatedString(userCode)); haptic(Haptic.TAP) }) { Text("Copy") }
                            }
                        }
                        f.url?.let { url -> Button(onClick = { openPage(url) }, modifier = Modifier.fillMaxWidth()) { Text("Open sign-in page") } }
                    }
                    SignIn.PasteCode -> {
                        Text("Sign in on the page that opened, then paste the code it shows.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        f.url?.let { url -> FilledTonalButton(onClick = { openPage(url) }, modifier = Modifier.fillMaxWidth()) { Text("Open sign-in page again") } }
                        OutlinedTextField(
                            code, { code = it.take(600) }, singleLine = true, placeholder = { Text("Code") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false),
                            shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().testTag("provider.code"),
                        )
                        Button(enabled = code.isNotBlank() && busy == null, modifier = Modifier.fillMaxWidth(), onClick = {
                            val flowId = f.flowId ?: return@Button
                            run("finish") { client!!.finishSignIn(p.id, flowId, code); code = ""; flow = null; changed(); "${p.name} is signed in" }
                        }) { Text(if (busy == "finish") "Signing in…" else "Finish sign-in") }
                    }
                    else -> Unit
                }
                TextButton(onClick = { f.flowId?.let { fid -> scope.launch { runCatching { client?.cancelSignIn(p.id, fid) } } }; flow = null }, modifier = Modifier.align(Alignment.End)) { Text("Cancel sign-in") }
            }
        }

        SectionLabel("Details")
        SettingRow("Status", p.reason?.takeIf { !p.ready } ?: if (p.ready) "Ready for your bots" else "Not ready", if (p.ready) Icons.Rounded.CheckCircle else Icons.Rounded.Info)
        p.version?.let { SettingRow("Version", it, Icons.Rounded.Sell) }
        p.update?.let { SettingRow("Update available", "$it · update it on the computer", Icons.Rounded.NewReleases) }
        if (p.models > 0) SettingRow("Models", if (p.models == 1) "1 model" else "${p.models} models", Icons.AutoMirrored.Rounded.ViewList)
        p.signedIn?.let { SettingRow("Account", if (it) "Signed in" else "Not signed in", Icons.Rounded.Person) }

        val actions = editable || p.docsUrl != null
        if (actions) SectionLabel("Actions")
        if (editable && p.missing && p.installable) {
            SettingRow(
                if (busy == "install") "Installing…" else "Install",
                "Download and set up ${p.name} on ${ws.saved.shown}",
                Icons.Rounded.Download,
                onClick = {
                    run("install") { coroutineScope {
                        val watch = launch {
                            while (true) {
                                delay(1_000)
                                val (_, got) = runCatching { client!!.installProgress(p.id) }.getOrNull() ?: continue
                                progress = got?.total?.takeIf { it > 0 }?.let { (got.received.toFloat() / it).coerceIn(0f, 1f) } ?: if (got?.settingUp == true) 1f else progress
                            }
                        }
                        try { client!!.installProvider(p.id) } finally { watch.cancel(); progress = null }
                        changed()
                        "${p.name} is installed"
                    } }
                },
                modifier = Modifier.testTag("provider.install"),
                trailing = busyMark("install"),
            )
            progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth().padding(start = 76.dp, end = 20.dp, bottom = 8.dp).testTag("provider.progress")) }
        }
        if (canSignIn && flow == null) SettingRow(
            "Sign in",
            if (p.signIn == SignIn.DeviceCode) "Approve this workspace with a code" else "Sign in on the provider's page, then paste its code",
            Icons.AutoMirrored.Rounded.Login,
            onClick = {
                run("signin") {
                    val started = client!!.startSignIn(p.id) ?: throw IllegalStateException()
                    if (started.done) { changed(); "${p.name} is signed in" } else { flow = started; started.url?.let(::openPage); null }
                }
            },
            modifier = Modifier.testTag("provider.signIn"),
            trailing = busyMark("signin"),
        )
        if (client != null && p.ready) {
            SettingRow(
                if (busy == "check") "Checking…" else "Check connection",
                "Send ${p.name} a one-line test message",
                Icons.Rounded.NetworkCheck,
                onClick = { run("check") { if (client.checkProvider(p.id).getOrThrow() == true) "${p.name} answered" else "${p.name} has no quick check, but it's ready" } },
                modifier = Modifier.testTag("provider.check"),
                trailing = busyMark("check"),
            )
            SettingRow(
                "Refresh models",
                "Ask ${p.name} for its current model list",
                Icons.Rounded.Refresh,
                onClick = { run("models") { client.refreshProviderModels(p.id); changed(); "Models refreshed" } },
                modifier = Modifier.testTag("provider.models"),
                trailing = busyMark("models"),
            )
        }
        p.docsUrl?.let { url ->
            SettingRow(
                if (p.keyed) "Get an API key" else "Documentation",
                Uri.parse(url).host ?: url,
                if (p.keyed) Icons.Rounded.Key else Icons.Rounded.Info,
                onClick = { openPage(url) },
                modifier = Modifier.testTag("provider.docs"),
            ) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        if (editable && p.ready && p.canSignOut) SettingRow(
            "Sign out",
            "Bots using ${p.name} stop answering until it's signed in again",
            Icons.AutoMirrored.Rounded.Logout,
            onClick = { if (busy == null) signingOut = true },
            modifier = Modifier.testTag("provider.signOut"),
            trailing = busyMark("signout"),
        )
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

private fun explanation(ws: Workspace, p: Provider, connected: Boolean): String? = when {
    !connected -> "Connect to ${ws.saved.shown} to change its providers."
    p.readOnly -> "This provider is managed for you and can't be changed here."
    p.keyed && !p.ready -> "Add its API key in dusk bot on the computer, in Settings, API keys. A key has to be sealed for the workspace before it leaves a device, and this phone can't seal one yet."
    p.missing && !p.installable -> "Install ${p.name} on the computer first; the workspace can't install it by itself."
    p.signIn == SignIn.OnComputer && !p.ready -> "Sign in to ${p.name} in dusk bot on the computer. Its sign-in page returns to the computer itself, so it can't finish on a phone."
    else -> null
}

@Composable
private fun Header(p: Provider) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(72.dp).background(if (p.ready) scheme.primaryContainer else scheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(p.icon(), null, Modifier.size(34.dp), tint = if (p.ready) scheme.onPrimaryContainer else scheme.onSecondaryContainer)
        }
        Spacer(Modifier.height(12.dp))
        Text(p.name, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.background(if (p.ready) scheme.primaryContainer else scheme.surfaceContainerHigh, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(if (p.ready) scheme.primary else scheme.outline, CircleShape))
            Spacer(Modifier.width(8.dp))
            Text(p.need().heading, style = MaterialTheme.typography.labelLarge, color = if (p.ready) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun NoteCard(note: Note) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
            .background(if (note.ok) scheme.secondaryContainer else scheme.errorContainer, RoundedCornerShape(20.dp))
            .padding(16.dp)
            .testTag("provider.note"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (note.ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline, null, tint = if (note.ok) scheme.onSecondaryContainer else scheme.onErrorContainer)
        Spacer(Modifier.width(12.dp))
        Text(note.text, style = MaterialTheme.typography.bodyMedium, color = if (note.ok) scheme.onSecondaryContainer else scheme.onErrorContainer)
    }
}
