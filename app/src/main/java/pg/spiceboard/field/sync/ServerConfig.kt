package pg.spiceboard.field.sync

import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Where this phone uploads to, and the token the server gave it when it was enrolled. */
data class ServerConfig(val baseUrl: String, val deviceToken: String, val deviceLabel: String)

/**
 * Keeps [ServerConfig] in SharedPreferences, with the token encrypted by its own Android
 * Keystore key (same scheme as the database passphrase). Losing it is harmless: the phone
 * is simply enrolled again with a new code.
 */
class ServerConfigStore(private val prefs: SharedPreferences) {

    fun get(): ServerConfig? {
        val url = prefs.getString(KEY_URL, null) ?: return null
        val enc = prefs.getString(KEY_TOKEN, null) ?: return null
        val token = runCatching { decrypt(enc) }.getOrNull() ?: return null
        return ServerConfig(url, token, prefs.getString(KEY_LABEL, null).orEmpty())
    }

    /** Cheap check (no decryption) for the home screen. */
    fun isConfigured(): Boolean = prefs.contains(KEY_URL) && prefs.contains(KEY_TOKEN)

    fun save(config: ServerConfig) {
        prefs.edit()
            .putString(KEY_URL, config.baseUrl)
            .putString(KEY_TOKEN, encrypt(config.deviceToken))
            .putString(KEY_LABEL, config.deviceLabel)
            .apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_URL).remove(KEY_TOKEN).remove(KEY_LABEL).apply()
    }

    private fun key(): SecretKey {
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

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val enc = Base64.getEncoder()
        return enc.encodeToString(cipher.iv) + ":" + enc.encodeToString(cipher.doFinal(plain.toByteArray()))
    }

    private fun decrypt(stored: String): String {
        val (iv, data) = stored.split(":").map { Base64.getDecoder().decode(it) }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(data))
    }

    private companion object {
        const val KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "spiceboard_server_token_key"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_URL = "server_url"
        const val KEY_TOKEN = "server_token_enc"
        const val KEY_LABEL = "server_device_label"
    }
}

/** Pure helpers, unit-tested. */
object ServerUrls {
    /**
     * Tidies what the officer typed into a base URL, or returns null if it is unusable.
     * "spice.example.pg/" -> "https://spice.example.pg". Plain http is only allowed in debug
     * builds (for testing against a laptop on the office Wi-Fi).
     */
    fun normalise(raw: String, allowHttp: Boolean): String? {
        var s = raw.trim().trimEnd('/')
        if (s.isEmpty() || s.any { it.isWhitespace() }) return null
        if (!s.contains("://")) s = "https://$s"
        val scheme = s.substringBefore("://").lowercase()
        if (scheme != "https" && !(allowHttp && scheme == "http")) return null
        val rest = s.substringAfter("://")
        val host = rest.substringBefore('/').substringBefore(':')
        if (host.isEmpty() || !host.contains('.') && host != "localhost") return null
        return "$scheme://$rest"
    }
}
