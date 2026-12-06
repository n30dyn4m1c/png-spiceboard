package pg.spiceboard.field.domain

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Salted PBKDF2 hash for officer PINs, stored as "pbkdf2$iterations$salt$hash".
 *
 * A 4-6 digit PIN cannot resist an attacker who has the raw database, so the real data
 * protection is the SQLCipher-encrypted database (key held in Android Keystore). The PIN
 * only stops a casual person picking up an unlocked phone. Iterations are kept modest so
 * login stays under ~1 s on a low-end phone; the format records them so they can be raised.
 */
object PinHasher {
    private const val ITERATIONS = 20_000
    private const val KEY_BITS = 256
    private val random = SecureRandom()

    fun hash(pin: String, iterations: Int = ITERATIONS): String {
        val salt = ByteArray(16).also(random::nextBytes)
        val hash = derive(pin, salt, iterations)
        val enc = Base64.getEncoder()
        return "pbkdf2$$iterations$${enc.encodeToString(salt)}$${enc.encodeToString(hash)}"
    }

    fun verify(pin: String, stored: String): Boolean {
        val parts = stored.split("$")
        if (parts.size != 4 || parts[0] != "pbkdf2") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val dec = Base64.getDecoder()
        val salt = dec.decode(parts[2])
        val expected = dec.decode(parts[3])
        return MessageDigest.isEqual(expected, derive(pin, salt, iterations))
    }

    private fun derive(pin: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, KEY_BITS)
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
