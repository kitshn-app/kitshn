package de.kitshn.settings

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import co.touchlab.kermit.Logger
import de.kitshn.api.tandoor.TandoorCredentials
import de.kitshn.util.json
import de.kitshn.util.maybeDecodeFromString
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.koin.mp.KoinPlatform.getKoin
import java.io.IOException
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.ProviderException

private const val TAG = "SecureCredentialStore"
private const val ANDROID_KEYSTORE = "AndroidKeyStore"
private const val PREFS_FILE = CREDENTIALS_STORE_NAME
private const val KEY_CREDENTIALS = "credentials"

actual class SecureCredentialStore actual constructor() {
    private val credentialsFlow = MutableStateFlow<TandoorCredentials?>(null)
    private val prefsLock = Any()
    private var cachedPrefs: SharedPreferences? = null

    init {
        credentialsFlow.value = readCredentials()
    }

    private fun getPrefs(): SharedPreferences = synchronized(prefsLock) {
        cachedPrefs ?: openOrRecoverPrefs(getKoin().get()).also { cachedPrefs = it }
    }

    private fun resetPrefs(): SharedPreferences = synchronized(prefsLock) {
        cachedPrefs = null
        recreateEncryptedPrefs(getKoin().get()).also { cachedPrefs = it }
    }

    private fun openOrRecoverPrefs(context: Context): SharedPreferences {
        return try {
            createEncryptedPrefs(context)
        } catch(e: Exception) {
            if(!isRecoverableCryptoError(e)) throw e

            Logger.w(e, tag = TAG) {
                "Encrypted credential store could not be opened; resetting stored preferences"
            }
            recreateEncryptedPrefs(context)
        }
    }

    private fun recreateEncryptedPrefs(context: Context): SharedPreferences {
        clearAndDeletePrefs(context)

        return try {
            createEncryptedPrefs(context)
        } catch(e: Exception) {
            if(!isRecoverableCryptoError(e)) throw e

            Logger.w(e, tag = TAG) {
                "Encrypted credential store still unreadable after prefs reset; resetting master key"
            }
            deleteMasterKey()
            clearAndDeletePrefs(context)
            createEncryptedPrefs(context)
        }
    }

    private fun createEncryptedPrefs(context: Context): SharedPreferences {
        val masterKey = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()

        return EncryptedSharedPreferences.create(
            context,
            PREFS_FILE,
            masterKey,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    private fun clearAndDeletePrefs(context: Context) {
        try {
            context.getSharedPreferences(PREFS_FILE, Context.MODE_PRIVATE)
                .edit()
                .clear()
                .commit()
        } catch(e: Exception) {
            Logger.w(e, tag = TAG) { "Failed to clear corrupted credential preferences" }
        }
        try {
            context.deleteSharedPreferences(PREFS_FILE)
        } catch(e: Exception) {
            Logger.w(e, tag = TAG) { "Failed to delete corrupted credential preferences file" }
        }
    }

    private fun deleteMasterKey() {
        try {
            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE)
            keyStore.load(null)
            if(keyStore.containsAlias(MasterKey.DEFAULT_MASTER_KEY_ALIAS)) {
                keyStore.deleteEntry(MasterKey.DEFAULT_MASTER_KEY_ALIAS)
            }
        } catch(e: Exception) {
            Logger.w(e, tag = TAG) { "Failed to delete Android Keystore master key" }
        }
    }

    private fun isRecoverableCryptoError(e: Throwable): Boolean =
        generateSequence(e) { cur -> cur.cause?.takeIf { it !== cur } }.any { cause ->
            cause is GeneralSecurityException ||
                cause is IOException ||
                cause is SecurityException ||
                cause is ProviderException ||
                cause is IllegalArgumentException
        }

    private fun readCredentials(): TandoorCredentials? {
        return try {
            val jsonStr = getPrefs().getString(KEY_CREDENTIALS, null) ?: return null
            json.maybeDecodeFromString<TandoorCredentials>(jsonStr)
        } catch(e: Exception) {
            if(isRecoverableCryptoError(e)) {
                Logger.w(e, tag = TAG) {
                    "Failed to decrypt stored credentials; resetting credential store"
                }
                try {
                    resetPrefs()
                } catch(resetError: Exception) {
                    Logger.w(resetError, tag = TAG) { "Failed to reset credential store" }
                }
            }
            null
        }
    }

    actual fun getCredentials(): Flow<TandoorCredentials?> = credentialsFlow

    actual fun saveCredentials(credentials: TandoorCredentials?) {
        val write: (SharedPreferences) -> Unit = { prefs ->
            if(credentials == null) {
                prefs.edit().remove(KEY_CREDENTIALS).apply()
            } else {
                prefs.edit().putString(KEY_CREDENTIALS, json.encodeToString(credentials)).apply()
            }
        }

        try {
            write(getPrefs())
        } catch(e: Exception) {
            if(!isRecoverableCryptoError(e)) throw e

            Logger.w(e, tag = TAG) {
                "Failed to save credentials to encrypted store; resetting store and retrying"
            }
            write(resetPrefs())
        }

        credentialsFlow.value = credentials
    }
}
