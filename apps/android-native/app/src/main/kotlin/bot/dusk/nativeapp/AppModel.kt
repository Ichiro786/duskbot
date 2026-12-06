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
import bot.dusk.nativeapp.data.Appearance
import bot.dusk.nativeapp.data.SavedPlace
import bot.dusk.nativeapp.data.SealedPlaceStore
import bot.dusk.nativeapp.data.Settings
import bot.dusk.nativeapp.data.Vault
import bot.dusk.nativeapp.data.VaultContents
import bot.dusk.nativeapp.data.Workspace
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.first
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

    init {
        runCatching { connectivity?.registerDefaultNetworkCallback(network) }
        ProcessLifecycleOwner.get().lifecycle.addObserver(foreground)
        viewModelScope.launch {
            val contents = vault.read()
            _vault.value = contents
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
        ) { updated ->
            _vault.value = vault.update { v -> v.copy(places = v.places.map { if (it.place.id == updated.place.id) updated else it }) }
        }
        _workspace.value = workspace
        wakeSetting = viewModelScope.launch {
            val setting = settings.wakeOnOpen(id)
            _wakeOnOpen.value = setting.first()
            workspace.start()
            setting.collect { _wakeOnOpen.value = it }
        }
        viewModelScope.launch { _vault.value = vault.update { it.copy(active = saved.place.id) } }
    }

    fun switchTo(placeId: String) {
        val saved = _vault.value?.places?.firstOrNull { it.place.id == placeId } ?: return
        if (_workspace.value?.saved?.place?.id == placeId) return
        activate(saved)
    }

    fun handleLink(text: String): Boolean {
        Links.parseOpenLink(text)?.let { target ->
            _open.tryEmit(OpenTarget(target["bot"], target["group"], target["thread"]))
            return true
        }
        val scanned = Links.readScanned(text) ?: return false
        when (scanned) {
            is Scanned.Pair -> redeem(scanned.payload)
            is Scanned.Code -> if (scanned.origin != null) redeemCode(scanned.origin!!, scanned.code) else resolveCode(scanned.code)
            Scanned.Store -> _pair.value = PairState.Failed(PairFailure.StoreQr)
            Scanned.SignIn -> _pair.value = PairState.Failed(PairFailure.SignIn)
        }
        return true
    }

    fun resetPairing() {
        pairing?.cancel()
        _pair.value = PairState.Idle
    }

    private fun device(install: String) = DeviceInfo(
        name = Global.getString(getApplication<Application>().contentResolver, Global.DEVICE_NAME) ?: "${Build.MANUFACTURER} ${Build.MODEL}",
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
                _vault.value = vault.update { v ->
                    val others = v.places.filterNot { it.place.environmentId == saved.place.environmentId || it.place.id == saved.place.id }
                    v.copy(places = others + saved, active = saved.place.id)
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
            val next = vault.update { v -> v.copy(places = v.places.filterNot { it.place.id == placeId }, active = if (v.active == placeId) null else v.active) }
            _vault.value = next
            if (_workspace.value == null) next.places.firstOrNull()?.let(::activate)
        }
    }

    override fun onCleared() {
        runCatching { connectivity?.unregisterNetworkCallback(network) }
        ProcessLifecycleOwner.get().lifecycle.removeObserver(foreground)
        _workspace.value?.stop()
    }
}
