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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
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
        SettingRow("Appearance", appearance?.let { "${it.preset.label} · ${it.mode.label}" }, Icons.Rounded.Palette, onClick = { open(Routes.APPEARANCE) })
        SettingRow("Workspaces", workspace?.saved?.place?.label?.let { "Using $it · ${places?.places?.size ?: 0} paired" }, Icons.Rounded.Computer, onClick = { open(Routes.PLACES) })
        if (workspace != null) {
            SettingRow("Routines", "Scheduled work your bots do", Icons.Rounded.Schedule, onClick = { open(Routes.routines()) })
            SettingRow("Paired phones", "Phones that can reach ${workspace?.saved?.place?.label}", Icons.Rounded.PhoneAndroid, onClick = { open(Routes.PHONES) })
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
fun AppearanceScreen(model: AppModel, onBack: () -> Unit) {
    val appearance by model.appearance.collectAsStateWithLifecycle()
    val a = appearance ?: return Loading(Modifier.fillMaxSize())
    val scope = rememberCoroutineScope()
    val s = model.settings
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().testTag("appearance")) {
        GlassTopBar("Appearance", onBack)
        SectionLabel("Layout and style")
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Preset.entries.forEach { preset ->
                PresetCard(preset, preset == a.preset, Modifier.weight(1f)) { scope.launch { s.setPreset(preset) } }
            }
        }
        SectionLabel("Colours")
        Text(
            "Every style works in each of these. Black uses true #000 surfaces, for OLED screens.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeMode.entries.forEach { mode ->
                ModeCard(mode, a.mode == mode, Modifier.weight(1f)) { scope.launch { s.setMode(mode) } }
            }
        }
        if (Build.VERSION.SDK_INT >= 31) {
            SettingRow("Material You", if (a.skin != null) "A skin is chosen, so its colours win" else "Colours from your wallpaper", trailing = {
                Switch(a.materialYou, { v -> scope.launch { s.setMaterialYou(v) } })
            })
        }
        SectionLabel("Skin")
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            item { SkinChip("None", null, a.skin == null) { scope.launch { s.setSkin(null) } } }
            items(Skins.all, key = { it.id }) { skin -> SkinChip(skin.name, skin, a.skin == skin.id) { scope.launch { s.setSkin(skin.id) } } }
        }
        SectionLabel("Text size")
        var scale by remember(a.textScale) { mutableFloatStateOf(a.textScale) }
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("A", style = MaterialTheme.typography.bodySmall)
            Slider(scale, { scale = it }, Modifier.weight(1f).padding(horizontal = 12.dp), valueRange = 0.85f..1.3f, steps = 8, onValueChangeFinished = { scope.launch { s.setTextScale(scale) } })
            Text("A", style = MaterialTheme.typography.titleLarge)
        }
        Text("The quick reply reads like this.", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(horizontal = 24.dp))
        SectionLabel("Feel")
        SettingRow("Haptics", "A light tap on sends and choices", trailing = { Switch(a.haptics, { v -> scope.launch { s.setHaptics(v) } }) })
        SettingRow("Reduce motion", "Shorter transitions and still indicators", trailing = { Switch(a.reducedMotion, { v -> scope.launch { s.setReducedMotion(v) } }) })
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun PresetCard(preset: Preset, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val (ground, bubble, mine) = when (preset) {
        Preset.Amoled -> Triple(Color.Black, Color(0xFF1C1C1E), Color(0xFF3B5BDB))
        Preset.Tonal -> Triple(Color(0xFF1B1B21), Color(0xFF2E2F42), Color(0xFFBAC3FF))
        Preset.Ink -> Triple(Color(0xFFF7F5F0), Color(0x00000000), Color(0xFFE6E1D6))
    }
    val line = if (preset == Preset.Ink) Color(0xFF1C1B1A) else Color.White
    Column(
        modifier.clip(RoundedCornerShape(22.dp))
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(22.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag("preset.${preset.name}"),
    ) {
        Box {
        Column(Modifier.fillMaxWidth().height(112.dp).background(ground).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.width(64.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(bubble.takeIf { it.alpha > 0f } ?: line.copy(alpha = 0.12f)))
            Box(Modifier.align(Alignment.End).width(52.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(mine))
            Box(Modifier.width(72.dp).height(14.dp).clip(RoundedCornerShape(7.dp)).background(bubble.takeIf { it.alpha > 0f } ?: line.copy(alpha = 0.12f)))
        }
        if (selected) Box(
            Modifier.align(Alignment.BottomEnd).padding(8.dp).size(24.dp).background(MaterialTheme.colorScheme.primary, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Check, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.onPrimary) }
        }
        BasicText(
            preset.label, Modifier.fillMaxWidth().padding(10.dp), maxLines = 2,
            style = MaterialTheme.typography.labelLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp),
        )
    }
}

@Composable
private fun ModeCard(mode: ThemeMode, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val light = MiniPhone(Color(0xFFEEF0F6), Color.White, Color(0xFF3A3B40))
    val dark = MiniPhone(Color(0xFF1E1F23), Color(0xFF0F1013), Color(0xFFC4C6CC))
    val black = MiniPhone(Color.Black, Color(0xFF1B1C20), Color(0xFFC4C6CC))
    val haptic = rememberHaptic()
    Column(
        modifier.clip(RoundedCornerShape(24.dp)).selectable(selected, role = Role.RadioButton) { haptic(Haptic.TAP); onClick() }.testTag("mode.${mode.name}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        val shape = RoundedCornerShape(22.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(0.56f)
                .border(if (selected) 3.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, shape)
                .padding(if (selected) 3.dp else 1.dp).clip(shape),
        ) {
            when (mode) {
                ThemeMode.Light -> MiniScreen(light)
                ThemeMode.Dark -> MiniScreen(dark)
                ThemeMode.Black -> MiniScreen(black)
                ThemeMode.System -> {
                    MiniScreen(dark)
                    Box(Modifier.fillMaxSize().clip(Diagonal)) { MiniScreen(light) }
                }
            }
        }
        Row(Modifier.padding(top = 8.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (selected) {
                Box(Modifier.size(18.dp).background(scheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Check, null, Modifier.size(13.dp), tint = scheme.onPrimary)
                }
                Spacer(Modifier.width(4.dp))
            }
            BasicText(mode.label, maxLines = 1, style = MaterialTheme.typography.labelLarge.copy(color = scheme.onSurface), autoSize = TextAutoSize.StepBased(minFontSize = 9.sp, maxFontSize = 14.sp))
        }
    }
}

private data class MiniPhone(val ground: Color, val row: Color, val bar: Color)

private val Diagonal = GenericShape { size, _ ->
    moveTo(0f, 0f); lineTo(size.width * 0.78f, 0f); lineTo(size.width * 0.22f, size.height); lineTo(0f, size.height); close()
}

@Composable
private fun MiniScreen(phone: MiniPhone) {
    val sprites = listOf(BotColors.of("blue"), BotColors.of("pink"), BotColors.of("green"))
    Column(Modifier.fillMaxSize().background(phone.ground).padding(7.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.fillMaxWidth(0.42f).height(6.dp).clip(CircleShape).background(phone.bar))
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            sprites.forEach { tint -> Box(Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(5.dp)).background(mix(tint, phone.ground, 0.3f))) }
        }
        repeat(3) { Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(5.dp)).background(phone.row)) }
    }
}

@Composable
private fun SkinChip(name: String, skin: bot.dusk.nativeapp.ui.theme.Skin?, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.width(84.dp).clip(RoundedCornerShape(18.dp))
            .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
            .clickable(role = Role.RadioButton, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(Modifier.clip(CircleShape)) {
            val colors = skin?.let { listOf(it.scheme.background, it.scheme.surfaceContainerHigh, it.scheme.primary) } ?: listOf(MaterialTheme.colorScheme.background, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.primary)
            colors.forEach { Box(Modifier.size(18.dp, 36.dp).background(it)) }
        }
        Spacer(Modifier.height(6.dp))
        Text(name, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun PlacesScreen(model: AppModel, onBack: () -> Unit, addPlace: () -> Unit) {
    val places by model.places.collectAsStateWithLifecycle()
    val workspace by model.workspace.collectAsStateWithLifecycle()
    var forgetting by remember { mutableStateOf<String?>(null) }
    val list = places?.places.orEmpty()
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("places")) {
        GlassTopBar("Workspaces", onBack)
        LazyColumn(Modifier.weight(1f)) {
            items(list, key = { it.place.id }) { saved ->
                val place = saved.place
                val active = workspace?.saved?.place?.id == place.id
                SettingRow(
                    place.label,
                    listOfNotNull(
                        if (active) "In use" else null,
                        when (place.transport) { "relay" -> "Through the dusk relay"; "companion" -> "On your network"; else -> place.origin?.removePrefix("https://") },
                        "paired ${whenText(place.addedAt)}",
                    ).joinToString(" · "),
                    Icons.Rounded.Computer,
                    onClick = { model.switchTo(place.id) },
                    trailing = { TextButton(onClick = { forgetting = place.id }) { Text("Forget") } },
                )
            }
        }
        Button(onClick = addPlace, modifier = Modifier.fillMaxWidth().padding(20.dp)) { Text("Pair another workspace") }
    }
    forgetting?.let { id ->
        val label = list.firstOrNull { it.place.id == id }?.place?.label ?: "this workspace"
        AlertDialog(
            onDismissRequest = { forgetting = null },
            title = { Text("Forget $label?") },
            text = { Text("This phone stops reaching $label and removes itself from its paired phones when it can. Pair again to come back.") },
            confirmButton = { TextButton(onClick = { model.forget(id); forgetting = null }) { Text("Forget", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { forgetting = null }) { Text("Cancel") } },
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
            Load.Ready((ws.client ?: throw IllegalStateException("${ws.saved.place.label} isn't connected")).routines().filter { botId == null || it.botId == botId })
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
            Load.Ready((ws.client ?: throw IllegalStateException("${ws.saved.place.label} isn't connected")).devices())
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { Load.Failed(reason(e, "Paired phones")) }
    }
    Column(Modifier.fillMaxSize().navigationBarsPadding().testTag("phones")) {
        GlassTopBar("Paired phones", onBack, subtitle = ws.saved.place.label)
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
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove ${device.name.ifBlank { "this phone" }}?") },
            text = { Text("It can no longer reach ${ws.saved.place.label} until it is paired again.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    scope.launch {
                        try { ws.client?.forgetDevice(device.id); reload++ }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { snackbar.showSnackbar(reason(e, "Paired phones")) }
                    }
                }) { Text("Remove", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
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
