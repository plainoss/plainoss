package app.plainoss.babymonitor.platform

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Plain settings (SharedPreferences). Commits synchronously so a killed process doesn't lose state. */
class PrefsStore(context: Context, name: String) : KeyValueStore {
    private val prefs: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)

    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String) = prefs.edit(commit = true) { putString(key, value) }
    override fun remove(key: String) = prefs.edit(commit = true) { remove(key) }
}

/**
 * Values encrypted with AES-256-GCM under a non-exportable Android Keystore key. The key name is bound to each
 * value as associated data, so values can't be swapped between keys. A value that no longer decrypts (the
 * Keystore key was lost, e.g. after a device restore) reads as missing and is dropped.
 */
class EncryptedStore(context: Context, name: String, private val alias: String = "bm-store-key") : KeyValueStore {
    private val prefs: SharedPreferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val lock = Any()

    override fun get(key: String): String? = synchronized(lock) {
        val stored = prefs.getString(key, null) ?: return null
        try {
            val blob = Base64.decode(stored, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, existingKey() ?: error("no key"), GCMParameterSpec(128, blob, 0, IV_BYTES))
            cipher.updateAAD(key.encodeToByteArray())
            cipher.doFinal(blob, IV_BYTES, blob.size - IV_BYTES).decodeToString()
        } catch (e: Exception) {
            Log.w(TAG, "dropping unreadable value for $key", e)
            prefs.edit(commit = true) { remove(key) }
            null
        }
    }

    override fun put(key: String, value: String) = synchronized(lock) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, existingKey() ?: createKey()) // the Keystore picks a random IV
        cipher.updateAAD(key.encodeToByteArray())
        val sealed = cipher.iv + cipher.doFinal(value.encodeToByteArray())
        prefs.edit(commit = true) { putString(key, Base64.encodeToString(sealed, Base64.NO_WRAP)) }
    }

    override fun remove(key: String) = synchronized(lock) { prefs.edit(commit = true) { remove(key) } }

    private fun keyStore() = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

    private fun existingKey(): SecretKey? = (keyStore().getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey

    private fun createKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
        init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        generateKey()
    }

    private companion object {
        const val TAG = "EncryptedStore"
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
