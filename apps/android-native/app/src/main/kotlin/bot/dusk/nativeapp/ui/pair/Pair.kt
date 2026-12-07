package bot.dusk.nativeapp.ui.pair

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.PairState
import bot.dusk.nativeapp.protocol.PairFailure
import bot.dusk.nativeapp.ui.avatar.PixelSprite
import bot.dusk.nativeapp.ui.common.GlassIconButton
import bot.dusk.nativeapp.ui.theme.BotColors
import bot.dusk.nativeapp.ui.theme.DuskType
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.Executors

fun failureText(failure: PairFailure): Pair<String, String> = when (failure) {
    PairFailure.Expired -> "That code has expired" to "Codes last ten minutes. Make a new one on the computer and scan it again."
    PairFailure.Unknown -> "No workspace has that code" to "Check the twelve characters, or make a new code on the computer."
    PairFailure.StoreQr -> "That's the download QR" to "Open Phone on the computer and scan the code it shows there."
    PairFailure.Used -> "That code was already used" to "Each code joins one phone. Make a new one on the computer."
    PairFailure.SignIn -> "Sign in on this workspace instead" to "This workspace adds phones by signing in, not by code. Use the dusk bot web app to sign in."
    PairFailure.Limited -> "Too many tries" to "Wait a minute, then try again."
    PairFailure.Unreachable -> "Couldn't reach the workspace" to "Check that the computer is awake and on the same network, or that the workspace is online."
    PairFailure.Mismatch -> "That's a different workspace" to "The address answered for another workspace than the code was made for."
    PairFailure.Refused -> "The workspace said no" to "It refused this phone. Make a new code and try again."
    PairFailure.Invalid -> "That isn't a dusk bot code" to "Scan the QR from Phone on the computer, or type its twelve-character code."
    PairFailure.Unsupported -> "This route needs a newer app" to "Try another way to connect, or update the app."
}

@Composable
private fun PairStatus(model: AppModel) {
    val state by model.pair.collectAsStateWithLifecycle()
    when (val s = state) {
        is PairState.Working -> Row(Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("pair.working"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            LoadingIndicator(Modifier.size(36.dp))
            Spacer(Modifier.size(12.dp))
            Text(s.label, style = MaterialTheme.typography.titleMedium)
        }
        is PairState.Failed -> {
            val (title, body) = failureText(s.failure)
            Column(
                Modifier.fillMaxWidth().padding(vertical = 8.dp)
                    .background(MaterialTheme.colorScheme.errorContainer, RoundedCornerShape(24.dp))
                    .padding(18.dp)
                    .testTag("pair.error"),
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                TextButton(onClick = model::resetPairing, modifier = Modifier.align(Alignment.End)) { Text("OK") }
            }
        }
        PairState.Idle -> Unit
    }
}

@Composable
fun PairLanding(model: AppModel, onScan: () -> Unit, onCode: () -> Unit, onBack: (() -> Unit)?) {
    val context = LocalContext.current
    var pasteFailed by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .testTag("pair.landing"),
    ) {
        if (onBack != null) GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(if (onBack != null) 24.dp else 64.dp))
        Hero()
        Spacer(Modifier.height(36.dp))
        Text("Your bots,\nin your pocket", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(12.dp))
        Text(
            "Open Phone on the computer or server running dusk bot, then scan its code. The phone talks to your workspace directly or through its encrypted relay.",
            style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(28.dp))
        PairStatus(model)
        Button(
            onClick = onScan,
            modifier = Modifier.fillMaxWidth().height(64.dp).testTag("pair.scan"),
            shape = RoundedCornerShape(32.dp),
            contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
        ) {
            Icon(Icons.Rounded.QrCodeScanner, null)
            Spacer(Modifier.size(10.dp))
            Text("Scan the code", style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilledTonalButton(onClick = onCode, modifier = Modifier.weight(1f).height(56.dp).testTag("pair.code"), shape = RoundedCornerShape(28.dp)) {
                Icon(Icons.Rounded.Keyboard, null)
                Spacer(Modifier.size(8.dp))
                Text("Type a code")
            }
            FilledTonalButton(
                onClick = {
                    val clip = (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).primaryClip
                    val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                    pasteFailed = !model.handleLink(text)
                },
                modifier = Modifier.weight(1f).height(56.dp),
                shape = RoundedCornerShape(28.dp),
            ) {
                Icon(Icons.Rounded.ContentPaste, null)
                Spacer(Modifier.size(8.dp))
                Text("Paste link")
            }
        }
        if (pasteFailed) Text(
            "The clipboard doesn't hold a dusk bot link or code.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 10.dp),
        )
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun Hero() {
    val faces = listOf("kit" to "orange", "drip" to "purple", "loaf" to "green", "boxo" to "blue", "hearty" to "pink")
    Box(Modifier.fillMaxWidth().height(132.dp)) {
        faces.forEachIndexed { index, (body, color) ->
            val size = if (index == 0) 112.dp else 64.dp
            val x = listOf(0, 120, 190, 132, 236)[index].dp
            val y = listOf(10, 0, 30, 70, 74)[index].dp
            Box(
                Modifier.offset(x, y).size(size)
                    .background(BotColors.of(color).copy(alpha = 0.18f), bot.dusk.nativeapp.ui.theme.Cookie9),
                contentAlignment = Alignment.Center,
            ) { PixelSprite(body, BotColors.of(color), Modifier.size(size * 0.62f)) }
        }
    }
}

@Composable
fun CodeScreen(model: AppModel, onBack: () -> Unit) {
    var code by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val clean = code.filter { it.isLetterOrDigit() }.uppercase().take(12)
    val state by model.pair.collectAsStateWithLifecycle()
    val submit = {
        val text = if (host.isBlank()) clean else "${host.trim()} $clean"
        if (clean.length == 12) model.handleLink(text)
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars).imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .testTag("pair.manual"),
    ) {
        GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack, Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(28.dp))
        Text("Type the code", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text("It's the twelve characters under the QR on the computer.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(28.dp))
        OutlinedTextField(
            value = clean.chunked(4).joinToString(" – "),
            onValueChange = { code = it.filter(Char::isLetterOrDigit).uppercase().take(12) },
            modifier = Modifier.fillMaxWidth().focusRequester(focus).testTag("pair.codeField"),
            textStyle = MaterialTheme.typography.headlineSmall.copy(fontFamily = DuskType.mono, textAlign = TextAlign.Center, letterSpacing = 2.sp),
            placeholder = { Text("XXXX – XXXX – XXXX", style = MaterialTheme.typography.headlineSmall.copy(fontFamily = DuskType.mono, letterSpacing = 2.sp), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
            singleLine = true,
            shape = RoundedCornerShape(24.dp),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false, keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = host,
            onValueChange = { host = it.trim() },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("Server address (only for a server's own code)") },
            singleLine = true,
            shape = RoundedCornerShape(20.dp),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submit() }),
        )
        Spacer(Modifier.height(20.dp))
        PairStatus(model)
        Button(
            onClick = submit,
            enabled = clean.length == 12 && state !is PairState.Working,
            modifier = Modifier.fillMaxWidth().height(60.dp).testTag("pair.submit"),
            shape = RoundedCornerShape(30.dp),
        ) { Text("Connect", style = MaterialTheme.typography.titleMedium) }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun ScannerScreen(model: AppModel, onBack: () -> Unit, onCode: () -> Unit) {
    val context = LocalContext.current
    var granted by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) }
    var asked by rememberSaveable { mutableStateOf(false) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it; asked = true }
    LaunchedEffect(Unit) { if (!granted && !asked) ask.launch(Manifest.permission.CAMERA) }
    var unreadable by remember { mutableStateOf(false) }
    val state by model.pair.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize().background(Color.Black).testTag("pair.scanner")) {
        if (granted) CameraScan(onRead = { text ->
            if (model.pair.value is PairState.Working) return@CameraScan
            unreadable = !model.handleLink(text)
        })
        Viewfinder(Modifier.fillMaxSize())
        Row(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            GlassIconButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", onBack)
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val message = when {
                !granted && asked -> "Allow the camera to scan, or type the code instead."
                unreadable -> "That QR isn't from dusk bot. Scan the one in Phone on the computer."
                else -> "Point at the code in Phone on the computer"
            }
            if (state !is PairState.Idle) PairStatus(model)
            else Text(message, color = Color.White, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            FilledTonalButton(onClick = onCode, shape = RoundedCornerShape(28.dp), modifier = Modifier.height(56.dp)) {
                Icon(Icons.Rounded.Keyboard, null)
                Spacer(Modifier.size(8.dp))
                Text("Type the code instead")
            }
        }
    }
}

@Composable
private fun Viewfinder(modifier: Modifier) {
    val accent = MaterialTheme.colorScheme.primary
    Canvas(modifier.graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)) {
        val side = size.minDimension * 0.68f
        val topLeft = Offset((size.width - side) / 2, (size.height - side) / 2.4f)
        drawRect(Color.Black.copy(alpha = 0.55f))
        drawRoundRect(Color.Transparent, topLeft, Size(side, side), CornerRadius(48f, 48f), blendMode = BlendMode.Clear)
        drawRoundRect(accent, topLeft, Size(side, side), CornerRadius(48f, 48f), style = Stroke(width = 6f))
    }
}

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun CameraScan(onRead: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val scanner: BarcodeScanner = remember {
        BarcodeScanning.getClient(BarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build())
    }
    var last by remember { mutableStateOf("") }
    DisposableEffect(Unit) { onDispose { scanner.close(); executor.shutdown() } }
    AndroidView(
        factory = { ctx ->
            val view = PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val future = ProcessCameraProvider.getInstance(ctx)
            future.addListener({
                val provider = future.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                analysis.setAnalyzer(executor) { proxy ->
                    val image = proxy.image
                    if (image == null) { proxy.close(); return@setAnalyzer }
                    scanner.process(InputImage.fromMediaImage(image, proxy.imageInfo.rotationDegrees))
                        .addOnSuccessListener { codes ->
                            val text = codes.firstNotNullOfOrNull { it.rawValue } ?: return@addOnSuccessListener
                            if (text != last) { last = text; ContextCompat.getMainExecutor(context).execute { onRead(text) } }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                runCatching {
                    provider.unbindAll()
                    provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
                }
            }, ContextCompat.getMainExecutor(ctx))
            view
        },
        modifier = Modifier.fillMaxSize(),
    )
}
