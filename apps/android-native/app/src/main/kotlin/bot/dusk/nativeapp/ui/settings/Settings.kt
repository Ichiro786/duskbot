package bot.dusk.nativeapp.ui.settings

import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.GenericShape
import bot.dusk.nativeapp.ui.theme.BotColors
import bot.dusk.nativeapp.ui.theme.mix
import bot.dusk.nativeapp.ui.common.rememberHaptic
import bot.dusk.nativeapp.ui.common.Haptic
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import bot.dusk.nativeapp.ui.common.DialogAction
import bot.dusk.nativeapp.ui.common.GlassDialog
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.BuildConfig
import bot.dusk.nativeapp.data.Appearance
import bot.dusk.nativeapp.data.Preset
import bot.dusk.nativeapp.data.ThemeMode
import bot.dusk.nativeapp.protocol.Device
import bot.dusk.nativeapp.protocol.HttpError
import bot.dusk.nativeapp.protocol.Routine
import bot.dusk.nativeapp.ui.LocalSnackbar
import bot.dusk.nativeapp.ui.Routes
import bot.dusk.nativeapp.ui.avatar.BotAvatar
import bot.dusk.nativeapp.ui.common.Empty
import bot.dusk.nativeapp.ui.common.GlassTopBar
import bot.dusk.nativeapp.ui.common.Loading
import bot.dusk.nativeapp.ui.common.DialogField
import bot.dusk.nativeapp.ui.common.SectionLabel
import bot.dusk.nativeapp.ui.common.SettingRow
import bot.dusk.nativeapp.ui.common.whenText
import bot.dusk.nativeapp.ui.theme.Skins
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(model: AppModel, onBack: () -> Unit, open: (String) -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val places by model.places.collectAsStateWithLifecycle()
    val appearance by model.appearance.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(notificationsGranted(context)) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().testTag("settings")) {
        GlassTopBar("Settings", onBack)
        val account by model.account.collectAsStateWithLifecycle()
        val profile = account.profile
        SettingRow(
            profile?.name ?: profile?.email ?: "Sign in to dusk",
            if (profile != null) profile.email.takeIf { profile.name != null } ?: "Your dusk account" else "Your photo, and waking your Cloud from anywhere",
            Icons.Rounded.AccountCircle,
            onClick = { open(Routes.ACCOUNT) },
        )
        SettingRow("Appearance", appearance?.let { "${it.theme.label} · ${it.mode.label}" }, Icons.Rounded.Palette, onClick = { open(Routes.APPEARANCE) })
        SettingRow("Workspaces", workspace?.saved?.shown?.let { "Using $it · ${places?.places?.size ?: 0} paired" }, Icons.Rounded.Computer, onClick = { open(Routes.PLACES) })
        if (workspace != null) {
            SettingRow("Providers", "The AIs your bots use: install, sign in, check", Icons.Rounded.Hub, onClick = { open(Routes.PROVIDERS) })
            SettingRow("Routines", "Scheduled work your bots do", Icons.Rounded.Schedule, onClick = { open(Routes.routines()) })
            SettingRow("Paired phones", "Phones that can reach ${workspace?.saved?.shown}", Icons.Rounded.PhoneAndroid, onClick = { open(Routes.PHONES) })
        }
        SettingRow(
            "Notifications",
            if (granted) "On while the app is open in the background" else "Off: allow them to hear when a bot needs you",
            Icons.Rounded.Notifications,
            onClick = {
                if (!granted && Build.VERSION.SDK_INT >= 33) {
                    scope.launch { model.settings.markNotificationsAsked() }
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    context.startActivity(Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName))
                }
            },
        )
        SettingRow("About", "Version ${BuildConfig.VERSION_NAME} · licences", Icons.Rounded.Info, onClick = { open(Routes.ABOUT) })
    }
}

private fun notificationsGranted(context: android.content.Context) =
    Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

@Composable
fun PlacesScreen(model: AppModel, onBack: () -> Unit, addPlace: () -> Unit, openInstaBox: (String) -> Unit, openLog: () -> Unit) {
    val places by model.places.collectAsStateWithLifecycle()
    val workspace by model.workspace.collectAsStateWithLifecycle()
    var forgetting by remember { mutableStateOf<String?>(null) }
    var renaming by remember { mutableStateOf<String?>(null) }
    val list = places?.places.orEmpty()
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("places")) {
        GlassTopBar("Workspaces", onBack)
        val wakeOnOpen by model.wakeOnOpen.collectAsStateWithLifecycle()
        LazyColumn(Modifier.weight(1f)) {
            if (workspace != null) item(key = "wake") {
                SettingRow(
                    "Wake when you open dusk bot",
                    if (wakeOnOpen) "A sleeping Cloud starts as soon as you open the app" else "A sleeping Cloud starts when you send a message or tap Wake now",
                    Icons.Rounded.Bedtime,
                    onClick = { model.setWakeOnOpen(!wakeOnOpen) },
                    trailing = { Switch(wakeOnOpen, model::setWakeOnOpen, Modifier.testTag("places.wakeOnOpen")) },
                )
            }
            workspace?.let { ws ->
                item(key = "instabox") {
                    val link = list.firstOrNull { it.place.id == ws.saved.place.id }?.instabox
                    SettingRow(
                        "InstaBox wake",
                        if (link != null) "Starts ${link.machineName.ifBlank { "its machine" }} when it is asleep" else "Runs on a free InstaBox machine? Let this phone start it",
                        Icons.Rounded.PowerSettingsNew,
                        onClick = { openInstaBox(ws.saved.place.id) },
                        trailing = { if (link != null) Icon(Icons.Rounded.Check, "Linked", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(end = 12.dp)) },
                    )
                }
                item(key = "log") { SettingRow("Connection log", "What this phone did to reach ${ws.saved.shown}", Icons.Rounded.Info, onClick = openLog) }
            }
            items(list, key = { it.place.id }) { saved ->
                val place = saved.place
                val active = workspace?.saved?.place?.id == place.id
                SettingRow(
                    saved.shown,
                    listOfNotNull(
                        if (active) "In use" else null,
                        saved.name?.let { "${place.label} on the workspace" },
                        when (place.transport) { "relay" -> "Through the dusk relay"; "companion" -> "On your network"; else -> place.origin?.removePrefix("https://") },
                        "paired ${whenText(place.addedAt)}",
                    ).joinToString(" · "),
                    Icons.Rounded.Computer,
                    onClick = { model.switchTo(place.id) },
                    trailing = {
                        IconButton(onClick = { renaming = place.id }, Modifier.testTag("places.rename.${place.id}")) { Icon(Icons.Rounded.Edit, "Rename ${saved.shown}") }
                        TextButton(onClick = { forgetting = place.id }) { Text("Forget") }
                    },
                )
            }
        }
        Button(onClick = addPlace, modifier = Modifier.fillMaxWidth().padding(20.dp)) { Text("Pair another workspace") }
    }
    renaming?.let { id ->
        val saved = list.firstOrNull { it.place.id == id } ?: return@let
        var text by remember(id) { mutableStateOf(saved.name ?: saved.place.label) }
        GlassDialog(
            "Name on this phone",
            onDismiss = { renaming = null },
            confirm = DialogAction("Save", "places.rename.save") { model.rename(id, text); renaming = null },
            dismiss = DialogAction("Use ${saved.place.label}") { model.rename(id, ""); renaming = null },
            tag = "places.rename",
        ) {
            Text("Only this phone sees it. The workspace keeps its own name and address.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            DialogField(text, { text = it.take(40) }, saved.place.label, Modifier.testTag("places.rename.field"), onDone = { model.rename(id, text); renaming = null })
        }
    }
    forgetting?.let { id ->
        val label = list.firstOrNull { it.place.id == id }?.shown ?: "this workspace"
        GlassDialog(
            "Forget $label?",
            "This phone stops reaching $label and removes itself from its paired phones when it can. Its kept chats and unsent messages are erased. Pair again to come back.",
            onDismiss = { forgetting = null },
            confirm = DialogAction("Forget", "places.forget.confirm", destructive = true) { model.forget(id); forgetting = null },
            dismiss = DialogAction("Cancel") { forgetting = null },
            tag = "places.forget",
        )
    }
}

private sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val reason: String) : Load<Nothing>
}

private fun reason(e: Exception, what: String) = when {
    e is HttpError && (e.status == 403 || e.status == 404) -> "$what can't be managed over this connection. Open it on the computer, or reach it through the relay or https."
    e is HttpError -> "The workspace answered ${e.status}"
    else -> e.message ?: "Couldn't load $what"
}

@Composable
fun RoutinesScreen(model: AppModel, botId: String?, onBack: () -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val state by ws.state.collectAsStateWithLifecycle()
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var routines by remember { mutableStateOf<Load<List<Routine>>>(Load.Loading) }
    LaunchedEffect(reload, ws.client) {
        routines = try {
            Load.Ready((ws.client ?: throw IllegalStateException("${ws.saved.shown} isn't connected")).routines().filter { botId == null || it.botId == botId })
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Load.Failed(reason(e, "Routines")) }
    }
    val bot = botId?.let { id -> state.bots.firstOrNull { it.id == id } }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("routines")) {
        GlassTopBar(bot?.let { "${it.name}'s routines" } ?: "Routines", onBack)
        when (val r = routines) {
            Load.Loading -> Loading(Modifier.fillMaxWidth().padding(32.dp))
            is Load.Failed -> Empty("Routines unavailable", r.reason, Modifier.fillMaxWidth()) { TextButton(onClick = { reload++ }) { Text("Try again") } }
            is Load.Ready -> if (r.value.isEmpty()) Empty("No routines", "Routines are set up on the computer. They show here once they exist.", Modifier.fillMaxWidth())
            else LazyColumn {
                items(r.value, key = { it.id }) { routine ->
                    val owner = state.bots.firstOrNull { it.id == routine.botId }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (owner != null) BotAvatar(owner.name, owner.body, owner.color, 40.dp)
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(routine.name.ifBlank { "Routine" }, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(owner?.name, routine.prompt.takeIf { it.isNotBlank() }).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        IconButton(onClick = {
                            scope.launch {
                                try { ws.client?.runRoutine(routine.id); snackbar.showSnackbar("Started ${routine.name}") }
                                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(reason(e, "This routine")) }
                            }
                        }) { Icon(Icons.Rounded.PlayArrow, "Run ${routine.name} now") }
                        Switch(routine.enabled, { on ->
                            scope.launch {
                                try {
                                    val updated = ws.client?.setRoutineEnabled(routine.id, on)
                                    val current = routines
                                    if (current is Load.Ready) routines = Load.Ready(current.value.map { if (it.id == routine.id) updated ?: it.copy(enabled = on) else it })
                                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(reason(e, "This routine")) }
                            }
                        }, modifier = Modifier.testTag("routine.toggle"))
                    }
                }
            }
        }
    }
}

@Composable
fun PhonesScreen(model: AppModel, onBack: () -> Unit) {
    val workspace by model.workspace.collectAsStateWithLifecycle()
    val ws = workspace ?: return Loading(Modifier.fillMaxSize())
    val snackbar = LocalSnackbar.current
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var devices by remember { mutableStateOf<Load<List<Device>>>(Load.Loading) }
    var removing by remember { mutableStateOf<Device?>(null) }
    LaunchedEffect(reload, ws.client) {
        devices = try {
            Load.Ready((ws.client ?: throw IllegalStateException("${ws.saved.shown} isn't connected")).devices())
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Load.Failed(reason(e, "Paired phones")) }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("phones")) {
        GlassTopBar("Paired phones", onBack, subtitle = ws.saved.shown)
        when (val d = devices) {
            Load.Loading -> Loading(Modifier.fillMaxWidth().padding(32.dp))
            is Load.Failed -> Empty("Phones unavailable", d.reason, Modifier.fillMaxWidth()) { TextButton(onClick = { reload++ }) { Text("Try again") } }
            is Load.Ready -> LazyColumn {
                items(d.value, key = { it.id }) { device ->
                    SettingRow(
                        device.name.ifBlank { "Phone" } + if (device.current) " (this phone)" else "",
                        listOfNotNull(device.platform.ifBlank { null }, device.lastSeenAt?.let { "seen ${whenText(it)}" }).joinToString(" · "),
                        Icons.Rounded.PhoneAndroid,
                        trailing = { if (!device.current) TextButton(onClick = { removing = device }) { Text("Remove") } },
                    )
                }
            }
        }
    }
    removing?.let { device ->
        GlassDialog(
            "Remove ${device.name.ifBlank { "this phone" }}?",
            "It can no longer reach ${ws.saved.shown} until it is paired again.",
            onDismiss = { removing = null },
            confirm = DialogAction("Remove", "phones.remove.confirm", destructive = true) {
                removing = null
                scope.launch {
                    try { ws.client?.forgetDevice(device.id); reload++ }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(reason(e, "Paired phones")) }
                }
            },
            dismiss = DialogAction("Cancel") { removing = null },
            tag = "phones.remove",
        )
    }
}

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var reading by remember { mutableStateOf<String?>(null) }
    val text by produceState<String?>(null, reading) {
        value = reading?.let { name -> withContext(Dispatchers.IO) { context.assets.open("licenses/$name").bufferedReader().use { it.readText() } } }
    }
    val shown = reading
    if (shown != null) {
        Column(Modifier.fillMaxSize().navigationBarsPadding()) {
            GlassTopBar(shown, { reading = null })
            Text(text.orEmpty(), style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace), modifier = Modifier.verticalScroll(rememberScrollState()).padding(20.dp))
        }
        androidx.activity.compose.BackHandler { reading = null }
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().testTag("about")) {
        GlassTopBar("About", onBack)
        Column(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("dusk native", style = MaterialTheme.typography.headlineSmall)
            Text("Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text(REQUIRED_NOTICE, style = MaterialTheme.typography.bodyMedium)
        }
        SectionLabel("Licences")
        SettingRow("dusk bot", "PolyForm Noncommercial 1.0.0", onClick = { reading = "LICENSE" })
        SettingRow("Google Sans Flex", "SIL Open Font License 1.1", onClick = { reading = "google-sans-flex-OFL.txt" })
        SettingRow("JetBrains Mono", "SIL Open Font License 1.1", onClick = { reading = "jetbrains-mono-OFL.txt" })
        SettingRow("Open-source libraries", "AndroidX, Compose, Kotlin, OkHttp, Haze, Bouncy Castle, ML Kit", onClick = { reading = "third-party.txt" })
        SettingRow("Apache License 2.0", null, onClick = { reading = "apache-2.0.txt" })
    }
}

const val REQUIRED_NOTICE = "Required Notice: Copyright 2026 dusk bot. Commercial use requires a separate license: https://dusk.bot/license"
