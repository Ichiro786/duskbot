package bot.dusk.nativeapp

import android.app.Application
import android.net.ConnectivityManager
import android.net.Network
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import android.os.Build
import android.provider.Settings.Global
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import bot.dusk.nativeapp.data.AccountState
import bot.dusk.nativeapp.data.Accounts
import bot.dusk.nativeapp.data.Appearance
import bot.dusk.nativeapp.data.SavedPlace
import bot.dusk.nativeapp.data.SealedPlaceStore
import bot.dusk.nativeapp.protocol.InstaBoxClient
import bot.dusk.nativeapp.protocol.InstaBoxLink
import bot.dusk.nativeapp.data.Settings
import bot.dusk.nativeapp.data.Vault
import bot.dusk.nativeapp.data.VaultContents
import bot.dusk.nativeapp.data.Workspace
import bot.dusk.nativeapp.protocol.AccountClient
import bot.dusk.nativeapp.protocol.HomeLayout
import bot.dusk.nativeapp.protocol.AccountDevice
import bot.dusk.nativeapp.protocol.Codec
import bot.dusk.nativeapp.protocol.DeviceInfo
import bot.dusk.nativeapp.protocol.LinkPayload
import bot.dusk.nativeapp.protocol.Links
import bot.dusk.nativeapp.protocol.PairException
import bot.dusk.nativeapp.protocol.PairFailure
import bot.dusk.nativeapp.protocol.Pairing
import bot.dusk.nativeapp.protocol.Route
import bot.dusk.nativeapp.protocol.Scanned
import kotlinx.coroutines.Job
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface PairState {
    data object Idle : PairState
    data class Working(val label: String) : PairState
    data class Failed(val failure: PairFailure) : PairState
}

data class OpenTarget(val botId: String?, val roomId: String?, val threadId: String?)

@OptIn(ExperimentalCoroutinesApi::class)
class AppModel(application: Application) : AndroidViewModel(application) {
    private val vault = Vault(application)
    val settings = Settings(application)

    val appearance: StateFlow<Appearance?> = settings.appearance.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _vault = MutableStateFlow<VaultContents?>(null)
    val places: StateFlow<VaultContents?> = _vault

    private val accounts = Accounts(viewModelScope, vault, AccountClient(AccountClient.PRODUCTION, AccountDevice(deviceName(), BuildConfig.VERSION_NAME)))
    val account: StateFlow<AccountState> = accounts.state

    val instabox = InstaBoxClient()

    private val _workspace = MutableStateFlow<Workspace?>(null)
    val workspace: StateFlow<Workspace?> = _workspace

    private val _pair = MutableStateFlow<PairState>(PairState.Idle)
    val pair: StateFlow<PairState> = _pair
    private var pairing: Job? = null
    private val attemptKeys = mutableMapOf<String, bot.dusk.nativeapp.protocol.RelaySecrets>()

    private val _open = MutableSharedFlow<OpenTarget>(replay = 1, extraBufferCapacity = 4)
    val open = _open.asSharedFlow()

    private val _shared = MutableStateFlow<String?>(null)
    val shared: StateFlow<String?> = _shared

    fun share(text: String) { _shared.value = text.take(20_000) }
    fun takeShared(): String? = _shared.value.also { _shared.value = null }
    fun opened() { _open.resetReplayCache() }

    private val connectivity = application.getSystemService(ConnectivityManager::class.java)
    private val network = object : ConnectivityManager.NetworkCallback() {
        private var current: Network? = null

        override fun onAvailable(network: Network) {
            val changed = current != null && current != network
            current = network
            _workspace.value?.nudge(networkChanged = changed)
        }

        override fun onLost(network: Network) {
            if (current == network) current = null
        }
    }
    @Volatile private var inFront = ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    private val foreground = object : DefaultLifecycleObserver {
        override fun onStart(owner: LifecycleOwner) {
            inFront = true
            _workspace.value?.nudge(networkChanged = false)
        }

        override fun onStop(owner: LifecycleOwner) { inFront = false }
    }

    private val _wakeOnOpen = MutableStateFlow(true)
    /** Whether opening dusk bot wakes the current place when it's a sleeping Cloud. */
    val wakeOnOpen: StateFlow<Boolean> = _wakeOnOpen
    private var wakeSetting: Job? = null

    fun setWakeOnOpen(on: Boolean) {
        val id = _workspace.value?.saved?.place?.id ?: return
        viewModelScope.launch { settings.setWakeOnOpen(id, on) }
    }

    /** How this workspace's home is arranged on this phone. */
    fun homeLayout(placeId: String): Flow<HomeLayout> = settings.homeLayout(placeId)
    fun saveHomeLayout(placeId: String, layout: HomeLayout) {
        viewModelScope.launch { settings.setHomeLayout(placeId, layout) }
    }

    init {
        runCatching { connectivity?.registerDefaultNetworkCallback(network) }
        ProcessLifecycleOwner.get().lifecycle.addObserver(foreground)
        viewModelScope.launch {
            val contents = vault.read()
            _vault.value = contents
            accounts.restore(contents.account)
            launch { accounts.state.map { it.clouds }.distinctUntilChanged().drop(1).collect { _workspace.value?.retry() } }
            contents.places.firstOrNull { it.place.id == contents.active }?.let(::activate)
                ?: contents.places.firstOrNull()?.let(::activate)
        }
    }

    private fun activate(saved: SavedPlace) {
        _workspace.value?.stop()
        wakeSetting?.cancel()
        val id = saved.place.id
        val workspace = Workspace(
            viewModelScope,
            saved,
            store = SealedPlaceStore(getApplication(), id),
            wakeOnOpen = { _wakeOnOpen.value },
            foreground = { inFront },
            account = accounts.cloudAccount { _workspace.value?.saved?.place?.takeIf { it.id == id } ?: saved.place },
            instabox = instabox,
        ) { updated ->
            save { v -> v.copy(places = v.places.map { if (it.place.id == updated.place.id) updated else it }) }
        }
        _workspace.value = workspace
        wakeSetting = viewModelScope.launch {
            val setting = settings.wakeOnOpen(id)
            _wakeOnOpen.value = setting.first()
            workspace.start()
            setting.collect { _wakeOnOpen.value = it }
        }
        viewModelScope.launch { save { it.copy(active = saved.place.id) } }
    }

    /** A vault change; one that cannot be written is said instead of crashing the app, and the pairings stay as they were. */
    private suspend fun save(change: (VaultContents) -> VaultContents): VaultContents? =
        try { vault.update(change).also { _vault.value = it } } catch (e: java.io.IOException) { _problems.tryEmit("This phone couldn't save that. Try again."); null }

    private val _problems = MutableSharedFlow<String>(extraBufferCapacity = 4)
    /** One-line problems the app says once, in a snackbar. */
    val problems = _problems.asSharedFlow()

    fun signInEmail(email: String) = accounts.emailStart(email)
    fun signInCode(code: String) = accounts.emailVerify(code)
    fun signInPhoneCode(code: String) = accounts.phoneCode(code)
    fun dismissSignIn() = accounts.dismiss()
    fun signOut() = accounts.signOut()
    fun refreshAccount() { viewModelScope.launch { accounts.refresh() } }

    /** Opens a provider's sign-in in the browser; the deep link back ends it. */
    fun signInWith(provider: String, open: (String) -> Unit) {
        viewModelScope.launch {
            val url = try { accounts.providerStart(provider) } catch (e: java.io.IOException) { _problems.tryEmit("This phone couldn't start the sign-in."); return@launch }
            runCatching { open(url) }.onFailure { accounts.dismiss(); _problems.tryEmit("No browser could open the sign-in.") }
        }
    }

    /** What this phone calls a workspace; blank goes back to the workspace's own name. Nothing is sent to it. */
    fun rename(placeId: String, name: String) {
        val clean = name.trim().take(40).ifEmpty { null }
        viewModelScope.launch {
            _workspace.value?.takeIf { it.saved.place.id == placeId }?.renamed(clean)
            save { v -> v.copy(places = v.places.map { if (it.place.id == placeId) it.copy(name = clean) else it }) }
        }
    }

    /** Links an InstaBox machine to a workspace on this phone, or unlinks it with null; the key stays in the sealed vault. */
    fun linkInstaBox(placeId: String, link: InstaBoxLink?) {
        _workspace.value?.takeIf { it.saved.place.id == placeId }?.relink(link)
        viewModelScope.launch { save { v -> v.copy(places = v.places.map { if (it.place.id == placeId) it.copy(instabox = link) else it }) } }
    }

    fun switchTo(placeId: String) {
        val saved = _vault.value?.places?.firstOrNull { it.place.id == placeId } ?: return
        if (_workspace.value?.saved?.place?.id == placeId) return
        activate(saved)
    }

    fun handleLink(text: String): Boolean {
        if (text.startsWith(AccountClient.REDIRECT)) {
            accounts.providerFinish(text)
            return true
        }
        Links.parseOpenLink(text)?.let { target ->
            _open.tryEmit(OpenTarget(target["bot"], target["group"], target["thread"]))
            return true
        }
        val scanned = Links.readScanned(text) ?: return false
        when (scanned) {
            is Scanned.Pair -> redeem(scanned.payload)
            is Scanned.Code -> if (scanned.origin != null) redeemCode(scanned.origin!!, scanned.code) else resolveCode(scanned.code)
            Scanned.Store -> _pair.value = PairState.Failed(PairFailure.StoreQr)
            is Scanned.SignIn -> if (scanned.code != null && !scanned.preview) accounts.phoneCode(scanned.code!!) else _pair.value = PairState.Failed(PairFailure.SignIn)
        }
        return true
    }

    fun resetPairing() {
        pairing?.cancel()
        _pair.value = PairState.Idle
    }

    private fun deviceName(): String =
        Global.getString(getApplication<Application>().contentResolver, Global.DEVICE_NAME) ?: "${Build.MANUFACTURER} ${Build.MODEL}"

    private fun device(install: String) = DeviceInfo(
        name = deviceName(),
        app = "native-${BuildConfig.VERSION_NAME}",
        install = install,
    )

    private fun attempt(label: String, block: suspend (VaultContents) -> SavedPlace) {
        pairing?.cancel()
        _pair.value = PairState.Working(label)
        pairing = viewModelScope.launch {
            try {
                val contents = vault.read()
                val saved = block(contents)
                save { v ->
                    val others = v.places.filterNot { it.place.environmentId == saved.place.environmentId || it.place.id == saved.place.id }
                    v.copy(places = others + saved, active = saved.place.id)
                } ?: run {
                    _pair.value = PairState.Idle
                    return@launch
                }
                activate(saved)
                _pair.value = PairState.Idle
            } catch (e: PairException) {
                _pair.value = PairState.Failed(e.failure)
            } catch (e: kotlinx.coroutines.TimeoutCancellationException) {
                _pair.value = PairState.Failed(PairFailure.Unreachable)
            } catch (e: java.io.IOException) {
                _pair.value = PairState.Failed(PairFailure.Unreachable)
            }
        }
    }

    fun redeem(payload: LinkPayload) = attempt("Joining ${payload.workspace.name}") { contents ->
        if (payload.grant.issuedAt == null && payload.grant.expiresAt < System.currentTimeMillis()) throw PairException(PairFailure.Expired)
        val attemptId = Codec.sha256hex("grant:${payload.grant.id}").take(32)
        val keys = if (payload.via.any { it is Route.Relay }) attemptKeys.getOrPut(attemptId) { Vault.newRelaySecrets() } else null
        val paired = Pairing.redeem(payload, attemptId, device(contents.install), keys)
        SavedPlace(paired.place, paired.token, paired.relay)
    }

    private fun resolveCode(code: String) = attempt("Looking up the code") { contents ->
        val payload = Pairing.resolveTypedCode(code)
        _pair.value = PairState.Working("Joining ${payload.workspace.name}")
        val attemptId = Codec.sha256hex("grant:${payload.grant.id}").take(32)
        val keys = if (payload.via.any { it is Route.Relay }) attemptKeys.getOrPut(attemptId) { Vault.newRelaySecrets() } else null
        val paired = Pairing.redeem(payload, attemptId, device(contents.install), keys)
        SavedPlace(paired.place, paired.token, paired.relay)
    }

    private fun redeemCode(origin: String, code: String) = attempt("Joining ${origin.removePrefix("https://")}") { contents ->
        val attemptId = Codec.sha256hex("$origin\u0000$code").take(32)
        val paired = Pairing.redeemCode(origin, code, attemptId, device(contents.install).name)
        SavedPlace(paired.place, paired.token, null)
    }

    /** Forgets a place on this phone, telling the workspace first when it can still be reached. */
    fun forget(placeId: String) {
        viewModelScope.launch {
            val current = _workspace.value
            if (current?.saved?.place?.id == placeId) {
                val deviceId = current.saved.place.deviceId
                runCatching { if (deviceId != null) current.client?.forgetDevice(deviceId) }
                runCatching { (current.client?.transport as? bot.dusk.nativeapp.protocol.RelayChannel)?.forget() }
                current.stop()
                _workspace.value = null
            }
            runCatching { SealedPlaceStore(getApplication(), placeId).clear() }
            runCatching { settings.forgetPlace(placeId) }
            val next = save { v -> v.copy(places = v.places.filterNot { it.place.id == placeId }, active = if (v.active == placeId) null else v.active) } ?: return@launch
            if (_workspace.value == null) next.places.firstOrNull()?.let(::activate)
        }
    }

    override fun onCleared() {
        runCatching { connectivity?.unregisterNetworkCallback(network) }
        ProcessLifecycleOwner.get().lifecycle.removeObserver(foreground)
        _workspace.value?.stop()
    }
}
