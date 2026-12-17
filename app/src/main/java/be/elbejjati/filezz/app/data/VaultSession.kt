package be.elbejjati.filezz.app.data

import be.elbejjati.filezz.app.util.tr

import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Le coffre ouvert, pour toute l'app : une seule instance déverrouillée, refermée une minute après que Filezz
 * passe en arrière-plan (jamais pendant un chiffrement), et les copies déchiffrées pour l'affichage effacées avec elle.
 */
object VaultSession {
    const val AUTO_LOCK_MS = 60_000L

    val dir: File get() = File(Storage.internalRoot, VaultStore.DIR)

    private val _store = MutableStateFlow<VaultStore?>(null)
    val store: StateFlow<VaultStore?> = _store.asStateFlow()

    /** Change à chaque modification du contenu : l'accueil et l'écran du coffre se relisent. */
    private val _changes = MutableStateFlow(0)
    val changes: StateFlow<Int> = _changes.asStateFlow()

    private val mutex = Mutex()
    private val busy = AtomicInteger(0)
    private val handler by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var appContext: Context? = null

    fun exists(): Boolean = runCatching { VaultStore.exists(dir) }.getOrDefault(false)
    val isOpen: Boolean get() = _store.value != null

    fun create(context: Context, password: String): VaultStore {
        appContext = context.applicationContext
        val s = VaultStore.create(dir, password)
        VaultBiometric.disable(context) // un nouveau coffre a une nouvelle clé
        _store.value = s
        changed()
        return s
    }

    fun unlock(context: Context, password: String): VaultStore {
        appContext = context.applicationContext
        return VaultStore.unlock(dir, password).also { _store.value = it; changed() }
    }

    fun unlockWithKey(context: Context, key: ByteArray): VaultStore {
        appContext = context.applicationContext
        return VaultStore.unlockWithKey(dir, key).also { _store.value = it; changed() }
    }

    /** Opération sur le coffre ouvert, une à la fois ; le verrouillage automatique attend qu'elle soit finie. */
    suspend fun <T> withStore(block: suspend (VaultStore) -> T): T {
        busy.incrementAndGet()
        try {
            return mutex.withLock {
                val s = _store.value ?: throw IOException(tr("Le coffre est verrouillé"))
                block(s)
            }
        } finally {
            busy.decrementAndGet()
            changed()
        }
    }

    /** Referme le coffre tout de suite (attend la fin d'une opération en cours). */
    suspend fun lockNow(context: Context) {
        mutex.withLock { lockLocked(context) }
    }

    private fun lockLocked(context: Context) {
        handler.removeCallbacks(autoLock)
        _store.value?.lock()
        _store.value = null
        openCache(context).deleteRecursively()
        changed()
    }

    fun onBackground(context: Context) {
        appContext = context.applicationContext
        handler.removeCallbacks(autoLock)
        if (isOpen) handler.postDelayed(autoLock, AUTO_LOCK_MS)
    }

    fun onForeground() {
        handler.removeCallbacks(autoLock)
    }

    private val autoLock = object : Runnable {
        override fun run() {
            val c = appContext ?: return
            if (busy.get() > 0 || !mutex.tryLock()) {
                handler.postDelayed(this, 10_000)
                return
            }
            try { lockLocked(c) } finally { mutex.unlock() }
        }
    }

    /** Copies déchiffrées pour l'affichage (visionneuses, « Ouvrir avec », « Partager »). */
    fun openCache(context: Context) = File(context.cacheDir, "vault-open")

    fun changed() { _changes.value = _changes.value + 1 }
}

/**
 * Ouverture du coffre par l'empreinte : la clé maître est chiffrée par une clé de l'Android Keystore qui ne sert
 * qu'après une authentification biométrique forte. Une nouvelle empreinte enregistrée invalide cette clé :
 * le mot de passe redevient nécessaire, puis on peut réactiver l'empreinte.
 */
object VaultBiometric {
    private const val ALIAS = "filezz-vault"
    private const val PREFS = "filezz-vault"
    private const val KEY = "bio"

    fun available(context: Context): Boolean =
        runCatching { BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS }.getOrDefault(false)

    /** Pourquoi l'empreinte n'est pas proposée (null : elle l'est). */
    fun unavailableReason(context: Context): String? = when (runCatching { BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) }.getOrNull()) {
        BiometricManager.BIOMETRIC_SUCCESS -> null
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> tr("Aucune empreinte enregistrée sur cet appareil")
        else -> tr("Pas de lecteur d’empreinte sur cet appareil")
    }

    fun enabled(context: Context): Boolean = sp(context).getString(KEY, null) != null

    fun disable(context: Context) {
        sp(context).edit().remove(KEY).apply()
        runCatching { keyStore().deleteEntry(ALIAS) }
    }

    /** Active l'empreinte : une authentification, puis la clé maître est gardée chiffrée. */
    fun enable(activity: FragmentActivity, masterKey: ByteArray, done: (error: String?) -> Unit) {
        val cipher = try {
            runCatching { keyStore().deleteEntry(ALIAS) }
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, newKey()) }
        } catch (e: Exception) {
            done(tr("Empreinte indisponible : %1\$s", e.message))
            return
        }
        prompt(activity, tr("Ouvrir le coffre avec l’empreinte"), cipher, onError = done) { c ->
            val data = c.doFinal(masterKey)
            val json = JSONObject().put("iv", Base64.getEncoder().encodeToString(c.iv)).put("data", Base64.getEncoder().encodeToString(data))
            sp(activity).edit().putString(KEY, json.toString()).apply()
            done(null)
        }
    }

    /** Rend la clé maître après l'empreinte. [onError] reçoit null si l'utilisateur a choisi le mot de passe. */
    fun unlock(activity: FragmentActivity, onKey: (ByteArray) -> Unit, onError: (String?) -> Unit) {
        val stored = sp(activity).getString(KEY, null)?.let { JSONObject(it) } ?: return onError(tr("Empreinte non activée"))
        val iv = Base64.getDecoder().decode(stored.getString("iv"))
        val data = Base64.getDecoder().decode(stored.getString("data"))
        val cipher = try {
            val key = keyStore().getKey(ALIAS, null) as? SecretKey ?: throw KeyPermanentlyInvalidatedException()
            Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv)) }
        } catch (e: KeyPermanentlyInvalidatedException) {
            disable(activity)
            return onError(tr("Les empreintes de l’appareil ont changé : ouvre avec le mot de passe, puis réactive l’empreinte"))
        } catch (e: Exception) {
            return onError(tr("Empreinte indisponible : %1\$s", e.message))
        }
        prompt(activity, tr("Ouvrir le coffre"), cipher, onError = onError) { c -> onKey(c.doFinal(data)) }
    }

    private fun prompt(activity: FragmentActivity, title: String, cipher: Cipher, onError: (String?) -> Unit, onOk: (Cipher) -> Unit) {
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle("Filezz")
            .setNegativeButtonText(tr("Utiliser le mot de passe"))
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .build()
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                val c = result.cryptoObject?.cipher ?: return onError(tr("Empreinte refusée"))
                try { onOk(c) } catch (e: Exception) { onError(tr("Empreinte refusée : %1\$s", e.message)) }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                val cancelled = errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON || errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                    errorCode == BiometricPrompt.ERROR_CANCELED
                onError(if (cancelled) null else errString.toString())
            }
        })
        prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
    }

    private fun newKey(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .apply { if (Build.VERSION.SDK_INT >= 30) setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG) }
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply { init(spec) }.generateKey()
    }

    private fun keyStore(): KeyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun sp(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
