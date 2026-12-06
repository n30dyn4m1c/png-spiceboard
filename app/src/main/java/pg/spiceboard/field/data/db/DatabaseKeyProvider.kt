package pg.spiceboard.field.data.db

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Supplies the SQLCipher passphrase.
 *
 * A random 256-bit passphrase is generated once, encrypted with an AES key that lives in
 * the Android Keystore (hardware-backed on most phones) and stored in SharedPreferences.
 * The key is tied to this install, NOT to an officer's PIN, so:
 *  - forgetting a PIN never loses data (a supervisor can reset it), but
 *  - the DB cannot be restored onto another phone from a backup. Backups are therefore
 *    disabled in the manifest; the server sync is the real backup.
 */
class DatabaseKeyProvider(private val prefs: SharedPreferences) {

    fun getOrCreatePassphrase(): ByteArray {
        prefs.getString(PREF_KEY, null)?.let { return decrypt(it) }
        val passphrase = ByteArray(32).also { SecureRandom().nextBytes(it) }
        // commit(), not apply(): the DB is created right after this and must match the stored key.
        prefs.edit().putString(PREF_KEY, encrypt(passphrase)).commit()
        return passphrase
    }

    private fun keystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey())
        val enc = Base64.getEncoder()
        return enc.encodeToString(cipher.iv) + ":" + enc.encodeToString(cipher.doFinal(plain))
    }

    private fun decrypt(stored: String): ByteArray {
        val (iv, data) = stored.split(":").map { Base64.getDecoder().decode(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keystoreKey(), GCMParameterSpec(128, iv))
        return cipher.doFinal(data)
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "spiceboard_db_key"
        const val PREF_KEY = "db_passphrase_enc"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
