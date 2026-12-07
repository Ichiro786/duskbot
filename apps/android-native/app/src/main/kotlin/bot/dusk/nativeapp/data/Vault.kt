package bot.dusk.nativeapp.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import bot.dusk.nativeapp.protocol.AccountGrant
import bot.dusk.nativeapp.protocol.Codec
import bot.dusk.nativeapp.protocol.InstaBoxLink
import bot.dusk.nativeapp.protocol.PendingSignIn
import bot.dusk.nativeapp.protocol.Place
import bot.dusk.nativeapp.protocol.RelaySecrets
import bot.dusk.nativeapp.protocol.WireJson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * [name]: what the person calls this workspace on this phone; its identity and address stay the workspace's own.
 * [instabox]: the owner's InstaBox machine this workspace runs on, and the key that resumes it.
 */
@Serializable
data class SavedPlace(val place: Place, val token: String, val relay: RelaySecrets? = null, val name: String? = null, val instabox: InstaBoxLink? = null) {
    val shown: String get() = name?.trim()?.takeIf { it.isNotEmpty() } ?: place.label
}

@Serializable
data class VaultContents(
    val install: String,
    val places: List<SavedPlace> = emptyList(),
    val active: String? = null,
    val account: AccountGrant? = null,
    val pendingSignIn: PendingSignIn? = null,
)

/** Session tokens and relay private keys, sealed with an AES key that never leaves the Android Keystore. */
class Vault(context: Context) {
    private val file = File(context.noBackupFilesDir, "vault.bin")
    private val lock = Mutex()

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun seal(plain: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        return cipher.iv + cipher.doFinal(plain)
    }

    private fun open(raw: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, raw, 0, 12))
        return cipher.doFinal(raw, 12, raw.size - 12)
    }

    /** Empty when there is no vault yet, or when it cannot be opened now (the app then starts unpaired). */
    suspend fun read(): VaultContents = lock.withLock { readLocked() ?: VaultContents(install = UUID.randomUUID().toString()) }

    /** Null when a vault exists but cannot be opened, so nothing is ever written over the pairings it holds. */
    private suspend fun readLocked(): VaultContents? = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext VaultContents(install = UUID.randomUUID().toString())
        runCatching { WireJson.decodeFromString(VaultContents.serializer(), String(open(file.readBytes()))) }.getOrNull()
    }

    /** Throws when the vault exists but cannot be opened: a change is never written over pairings it could not read. */
    suspend fun update(change: (VaultContents) -> VaultContents): VaultContents = lock.withLock {
        val next = change(readLocked() ?: throw java.io.IOException("the vault cannot be opened"))
        withContext(Dispatchers.IO) {
            val temp = File(file.parentFile, "vault.tmp")
            temp.writeBytes(seal(WireJson.encodeToString(VaultContents.serializer(), next).toByteArray()))
            if (!temp.renameTo(file)) { file.delete(); temp.renameTo(file) }
        }
        next
    }

    companion object {
        private const val ALIAS = "dusk.vault.v1"
        fun newRelaySecrets(): RelaySecrets = Codec.createRelaySecrets()
    }
}
