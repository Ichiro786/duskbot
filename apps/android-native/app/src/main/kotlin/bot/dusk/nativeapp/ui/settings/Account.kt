package bot.dusk.nativeapp.ui.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Mail
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import bot.dusk.nativeapp.ui.common.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import bot.dusk.nativeapp.AppModel
import bot.dusk.nativeapp.data.AccountState
import bot.dusk.nativeapp.data.SignInStep
import bot.dusk.nativeapp.ui.common.DialogAction
import bot.dusk.nativeapp.ui.common.GlassDialog
import bot.dusk.nativeapp.ui.common.GlassTopBar
import bot.dusk.nativeapp.ui.common.SectionLabel
import bot.dusk.nativeapp.ui.common.SettingRow

@Composable
fun AccountScreen(model: AppModel, onBack: () -> Unit) {
    val account by model.account.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { model.refreshAccount() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().imePadding().testTag("account")) {
        GlassTopBar("Account", onBack)
        AnimatedContent(
            account.profile != null,
            transitionSpec = { (fadeIn(spring(stiffness = Spring.StiffnessMediumLow)) + slideInVertically(spring(stiffness = Spring.StiffnessMediumLow)) { it / 12 }) togetherWith fadeOut() },
            label = "account",
        ) { signedIn ->
            if (signedIn) SignedIn(model, account) else SignIn(model, account)
        }
    }
}

@Composable
private fun SignedIn(model: AppModel, account: AccountState) {
    val profile = account.profile ?: return
    var leaving by remember { mutableStateOf(false) }
    Column {
        Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(96.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                val photo = account.photo
                if (photo != null) Image(photo, null, Modifier.size(96.dp), contentScale = ContentScale.Crop)
                else Icon(Icons.Rounded.Person, null, Modifier.size(44.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(14.dp))
            Text(profile.name ?: profile.email.substringBefore('@'), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.testTag("account.name"))
            Text(profile.email, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (account.clouds.isNotEmpty()) {
            SectionLabel("Your dusk clouds")
            account.clouds.forEach { cloud ->
                SettingRow(
                    cloud.name,
                    listOfNotNull(
                        when {
                            cloud.asleep -> "Asleep · wakes when you open dusk bot or message a bot"
                            cloud.status == "ready" -> "Awake"
                            else -> cloud.status.replaceFirstChar { it.uppercase() }
                        },
                        cloud.origin?.removePrefix("https://"),
                    ).joinToString(" · "),
                    Icons.Rounded.Cloud,
                )
            }
        }
        SectionLabel("This phone")
        SettingRow("Sign out", "Your paired workspaces stay on this phone", Icons.AutoMirrored.Rounded.Logout, onClick = { leaving = true })
    }
    if (leaving) {
        GlassDialog(
            "Sign out of ${profile.email}?",
            "This phone stops using your dusk account: it can no longer wake your Cloud from the account, and your photo goes. Paired workspaces and their chats stay.",
            onDismiss = { leaving = false },
            confirm = DialogAction("Sign out", "account.signOut.confirm", destructive = true) { model.signOut(); leaving = false },
            dismiss = DialogAction("Cancel") { leaving = false },
            tag = "account.signOut",
        )
    }
}

@Composable
private fun SignIn(model: AppModel, account: AccountState) {
    val uri = LocalUriHandler.current
    var email by rememberSaveable { mutableStateOf("") }
    var code by rememberSaveable { mutableStateOf("") }
    var phoneCode by rememberSaveable { mutableStateOf("") }
    var usePhoneCode by rememberSaveable { mutableStateOf(false) }
    val step = account.step
    Column(Modifier.padding(horizontal = 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Spacer(Modifier.height(8.dp))
        Text("Sign in to dusk", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Your account puts your photo here and lets this phone wake your dusk cloud from the account, whichever network it is on.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (step is SignInStep.Failed) {
            Text(step.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("account.error"))
        }
        when {
            step is SignInStep.Working -> Box(Modifier.fillMaxWidth().height(96.dp), contentAlignment = Alignment.Center) { LoadingIndicator() }
            step is SignInStep.Browser -> {
                Text("Finish signing in in the browser. dusk bot opens again by itself.", style = MaterialTheme.typography.bodyLarge)
                TextButton(onClick = model::dismissSignIn) { Text("Cancel") }
            }
            step is SignInStep.Code -> {
                Text("We sent an 8-digit code to ${step.attempt.email}.", style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(
                    code, { code = it.filter(Char::isDigit).take(8) }, Modifier.fillMaxWidth().testTag("account.code"),
                    label = { Text("Code") }, singleLine = true, shape = RoundedCornerShape(18.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                    supportingText = if (step.triesLeft < 5) ({ Text("That code isn't right. ${step.triesLeft} tries left.") }) else null,
                    isError = step.triesLeft < 5,
                )
                Button(onClick = { model.signInCode(code) }, enabled = code.length == 8, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("account.verify")) { Text("Sign in") }
                TextButton(onClick = { code = ""; model.dismissSignIn() }) { Text("Use another email") }
            }
            usePhoneCode -> {
                Text("On your computer, open dusk bot's Settings and choose to sign in a phone. Type the code it shows.", style = MaterialTheme.typography.bodyLarge)
                OutlinedTextField(
                    phoneCode, { phoneCode = it.filter(Char::isLetter).uppercase().take(8) }, Modifier.fillMaxWidth().testTag("account.phoneCode"),
                    label = { Text("Code from your computer") }, singleLine = true, shape = RoundedCornerShape(18.dp),
                )
                Button(onClick = { model.signInPhoneCode(phoneCode) }, enabled = phoneCode.length == 8, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Sign in") }
                TextButton(onClick = { usePhoneCode = false; model.dismissSignIn() }) { Text("Sign in another way") }
            }
            else -> {
                if ("google" in account.providers) {
                    FilledTonalButton(
                        onClick = { model.signInWith("google") { uri.openUri(it) } },
                        modifier = Modifier.fillMaxWidth().height(52.dp).testTag("account.google"),
                    ) { Text("Continue with Google") }
                }
                OutlinedTextField(
                    email, { email = it.trim().take(254) }, Modifier.fillMaxWidth().testTag("account.email"),
                    label = { Text("Email") }, singleLine = true, shape = RoundedCornerShape(18.dp),
                    leadingIcon = { Icon(Icons.Rounded.Mail, null) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Send),
                )
                Button(onClick = { model.signInEmail(email) }, enabled = '@' in email, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("account.sendCode")) { Text("Email me a code") }
                SettingRow("Use a code from your computer", "When dusk bot on your computer is signed in", Icons.Rounded.Computer, onClick = { usePhoneCode = true; model.dismissSignIn() })
            }
        }
        Text(
            "Signing in never changes how this phone reaches your workspaces: pairing stays as it is.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Start,
        )
        Spacer(Modifier.height(24.dp))
    }
}
