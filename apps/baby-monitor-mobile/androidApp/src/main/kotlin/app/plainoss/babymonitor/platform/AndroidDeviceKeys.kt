package app.plainoss.babymonitor.platform

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import app.plainoss.babymonitor.core.b64u
import app.plainoss.babymonitor.pairing.DeviceKey
import app.plainoss.babymonitor.pairing.derToP1363
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * The install's ECDSA P-256 signing key in the Android Keystore. The private key never leaves the secure
 * hardware; the server learns the public key as a raw uncompressed point and checks P1363 signatures.
 */
class AndroidDeviceKeys(private val alias: String = "bm-device-key") : DeviceKeyStore {
    private val lock = Any()

    override fun getOrCreate(): DeviceKey = synchronized(lock) {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = ks.getEntry(alias, null) as? KeyStore.PrivateKeyEntry
        if (entry != null) {
            KeystoreDeviceKey(entry.privateKey, entry.certificate.publicKey.encoded)
        } else {
            val pair = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEYSTORE).run {
                initialize(
                    KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                        .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                        .setDigests(KeyProperties.DIGEST_SHA256)
                        .build(),
                )
                generateKeyPair()
            }
            KeystoreDeviceKey(pair.private, pair.public.encoded)
        }
    }

    override fun delete() = synchronized(lock) {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (ks.containsAlias(alias)) ks.deleteEntry(alias)
    }

    private class KeystoreDeviceKey(private val privateKey: PrivateKey, spki: ByteArray) : DeviceKey {
        override val publicKey: String = EcKeys.uncompressedPointFromSpki(spki).b64u()

        override fun sign(message: String): String {
            val der = Signature.getInstance("SHA256withECDSA").run {
                initSign(privateKey)
                update(message.encodeToByteArray())
                sign()
            }
            return derToP1363(der).b64u()
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
    }
}
