package com.aungheinmin.notes.data

import org.json.JSONException
import org.json.JSONObject
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * The code that opens locked notes on another phone. It is random rather than chosen, because the key file it
 * locks sits in Google Drive where guesses can't be limited the way the PIN's are on the phone: 24 characters of
 * 32 kinds is 120 bits, far beyond guessing. Letters that read like digits are left out, and typed ones are
 * taken as those digits.
 */
object RecoveryKey {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val LENGTH = 24

    fun generate(random: SecureRandom = SecureRandom()): String =
        (1..LENGTH).map { ALPHABET[random.nextInt(ALPHABET.length)] }.chunked(4).joinToString("-") { it.joinToString("") }

    /** The code without dashes or spaces, in capitals, or null when it can't be a recovery key. */
    fun normalize(input: String): String? {
        val code = input.uppercase()
            .filterNot { it == '-' || it.isWhitespace() }
            .map { when (it) { 'O' -> '0'; 'I', 'L' -> '1'; else -> it } }
            .joinToString("")
        return code.takeIf { it.length == LENGTH && it.all { c -> c in ALPHABET } }
    }
}

class VaultKeyFileException(message: String) : Exception(message)

/**
 * `vault-key.json` in Google Drive: the vault's public key, and its private key encrypted with a key stretched
 * from the recovery key. The public key is bound into that encryption, so it can't be swapped without the private
 * key failing to open. The recovery key itself is never stored.
 */
class VaultKeyFile private constructor(
    val publicKey: String,
    private val salt: ByteArray,
    private val iterations: Int,
    private val sealedPrivate: ByteArray,
) {
    val keyId: String get() = Vault.keyIdOf(publicKey)

    /** Null when [recoveryKey] is wrong. */
    fun openPrivateKey(recoveryKey: String): ByteArray? {
        val code = RecoveryKey.normalize(recoveryKey) ?: return null
        return runCatching { aesOpen(stretch(code, salt, iterations), sealedPrivate, publicKey.toByteArray()) }.getOrNull()
    }

    fun toJson(): String = JSONObject()
        .put("format", FORMAT)
        .put("publicKey", publicKey)
        .put("kdf", KDF)
        .put("iterations", iterations)
        .put("salt", encode(salt))
        .put("privateKey", encode(sealedPrivate))
        .toString()

    companion object {
        const val NAME = "vault-key.json"
        // Format 1, from test builds, didn't bind the public key and is refused; a new recovery key replaces it.
        private const val FORMAT = 2
        private const val KDF = "PBKDF2WithHmacSHA256"
        private const val ITERATIONS = 100_000

        fun create(publicKey: String, privateKey: ByteArray, recoveryKey: String): String {
            val code = requireNotNull(RecoveryKey.normalize(recoveryKey)) { "Not a recovery key" }
            val salt = random(16)
            val sealed = aesSeal(stretch(code, salt, ITERATIONS), privateKey, publicKey.toByteArray())
            return VaultKeyFile(publicKey, salt, ITERATIONS, sealed).toJson()
        }

        /** False for a key file made by a test build before the public key was bound in; it can't be trusted. */
        fun isCurrent(json: String): Boolean = try {
            JSONObject(json).getInt("format") >= FORMAT
        } catch (e: JSONException) {
            true
        }

        fun parse(json: String): VaultKeyFile = try {
            val o = JSONObject(json)
            if (o.getInt("format") != FORMAT) throw VaultKeyFileException("Unknown key file format ${o.getInt("format")}")
            if (o.getString("kdf") != KDF) throw VaultKeyFileException("Unknown key stretching ${o.getString("kdf")}")
            VaultKeyFile(o.getString("publicKey"), decode(o.getString("salt")), o.getInt("iterations"), decode(o.getString("privateKey")))
        } catch (e: JSONException) {
            throw VaultKeyFileException("Not a key file: ${e.message}")
        } catch (e: IllegalArgumentException) {
            throw VaultKeyFileException("Not a key file: ${e.message}")
        }

        private fun stretch(code: String, salt: ByteArray, iterations: Int): SecretKeySpec {
            val spec = PBEKeySpec(code.toCharArray(), salt, iterations, 256)
            try {
                return SecretKeySpec(SecretKeyFactory.getInstance(KDF).generateSecret(spec).encoded, "AES")
            } finally {
                spec.clearPassword()
            }
        }
    }
}
