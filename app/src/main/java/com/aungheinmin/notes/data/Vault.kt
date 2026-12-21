package com.aungheinmin.notes.data

import android.app.KeyguardManager
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.MGF1ParameterSpec
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.OAEPParameterSpec
import javax.crypto.spec.PSource
import javax.crypto.spec.SecretKeySpec

const val PIN_LENGTH = 4
const val PIN_TRIES = 5

sealed interface PinCheck {
    data object Right : PinCheck
    data class Wrong(val triesLeft: Int) : PinCheck
    /** Every try is used up; only Forgot PIN gets past this. */
    data object OutOfTries : PinCheck
}

/**
 * A second copy of the vault's unlock key that only the phone's own lock (fingerprint or screen lock) can open.
 * [unwrap] returns null unless that lock was passed moments ago.
 */
interface DeviceLock {
    val available: Boolean
    fun wrap(secret: ByteArray): ByteArray?
    fun unwrap(wrapped: ByteArray): ByteArray?
}

/**
 * The keys behind locked notes. Each locked note is sealed with its own random AES key, and that key with the
 * vault's public key, so a note can be locked from any list without the PIN. Opening needs the private key, which
 * is stored encrypted under an unlock key; the unlock key is kept twice: under the PIN (through a MAC keyed inside
 * the Android Keystore, so the 10,000 PINs can't be tried off the phone) and under [device], the phone's own lock.
 * The phone's lock only ever lets a new PIN be set while a PIN exists; with no PIN it is what opens the vault.
 *
 * Only titles and text are sealed; folder, color, pin, labels and dates stay readable, which lists need.
 */
class Vault(
    private val prefs: SharedPreferences,
    private val pinMac: (ByteArray) -> ByteArray,
    private val device: DeviceLock,
) {
    private val _hasPin = MutableStateFlow(prefs.contains(KEY_PIN_WRAP))
    val hasPin: StateFlow<Boolean> = _hasPin.asStateFlow()

    // Read from the list's background flow as well as the main thread.
    @Volatile private var unlockKey: ByteArray? = null
    @Volatile private var privateKey: PrivateKey? = null
    private val noteKeys = ConcurrentHashMap<String, SecretKey>()

    /** Whether anything can be locked yet; the first lock sets up a PIN, which creates the keys. */
    val exists: Boolean get() = prefs.contains(KEY_PUBLIC)
    val isOpen: Boolean get() = privateKey != null
    val phoneLockAvailable: Boolean get() = device.available
    val triesLeft: Int get() = (PIN_TRIES - prefs.getInt(KEY_FAILED, 0)).coerceAtLeast(0)

    /** Checks the PIN and, when it is right, opens the vault. */
    fun unlockWithPin(pin: String): PinCheck {
        val wrap = prefs.getString(KEY_PIN_WRAP, null) ?: return PinCheck.Wrong(triesLeft)
        if (triesLeft == 0) return PinCheck.OutOfTries
        val salt = decode(prefs.getString(KEY_PIN_SALT, null)!!)
        val key = runCatching { aesOpen(SecretKeySpec(pinMac(salt + pin.toByteArray()), "AES"), decode(wrap)) }.getOrNull()
        if (key == null) {
            prefs.edit().putInt(KEY_FAILED, prefs.getInt(KEY_FAILED, 0) + 1).apply()
            return if (triesLeft == 0) PinCheck.OutOfTries else PinCheck.Wrong(triesLeft)
        }
        prefs.edit().putInt(KEY_FAILED, 0).apply()
        openWith(key)
        return PinCheck.Right
    }

    /** After the phone's lock was passed. False when no phone-lock copy exists or the check has expired. */
    fun unlockWithPhone(): Boolean {
        val wrapped = prefs.getString(KEY_DEVICE_WRAP, null) ?: return false
        val key = device.unwrap(decode(wrapped)) ?: return false
        return runCatching { openWith(key) }.isSuccess
    }

    /**
     * Sets [pin]. The first time this makes the keys; after that the vault must be open, from the current PIN or
     * the phone's lock, because the unlock key is needed to store it under the new PIN.
     */
    fun savePin(pin: String) {
        require(pin.length == PIN_LENGTH && pin.all { it in '0'..'9' })
        if (!exists) create()
        val key = checkNotNull(unlockKey) { "The vault must be open to change its PIN" }
        val salt = random(16)
        prefs.edit()
            .putString(KEY_PIN_SALT, encode(salt))
            .putString(KEY_PIN_WRAP, encode(aesSeal(SecretKeySpec(pinMac(salt + pin.toByteArray()), "AES"), key)))
            .putInt(KEY_FAILED, 0)
            .apply()
        addPhoneCopy(key)
        _hasPin.value = true
    }

    /**
     * Drops only the PIN; locked notes stay sealed and the phone's lock opens them. Refused (false) when there is
     * no phone-lock copy to fall back on, since the notes could then never be opened again.
     */
    fun removePin(): Boolean {
        val key = unlockKey ?: return false
        addPhoneCopy(key)
        if (!prefs.contains(KEY_DEVICE_WRAP)) return false
        prefs.edit().remove(KEY_PIN_SALT).remove(KEY_PIN_WRAP).remove(KEY_FAILED).apply()
        _hasPin.value = false
        return true
    }

    fun close() {
        unlockKey?.fill(0)
        unlockKey = null
        privateKey = null
        noteKeys.clear()
    }

    /** Seals a note's text with the public key; works while the vault is closed. */
    fun seal(body: String, doc: String?): Sealed {
        val public = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(decode(prefs.getString(KEY_PUBLIC, null)!!)))
        val noteKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        val wrappedKey = encode(rsa(Cipher.ENCRYPT_MODE, public).doFinal(noteKey.encoded))
        return Sealed(
            body = SEALED_PREFIX + wrappedKey + "." + encode(aesSeal(noteKey, body.toByteArray())),
            doc = doc?.let { encode(aesSeal(noteKey, it.toByteArray())) },
        )
    }

    /** The note's text, or null while the vault is closed or the text isn't sealed by this vault. */
    fun open(body: String, doc: String?): Pair<String, String?>? {
        if (!isSealed(body)) return body to doc
        val private = privateKey ?: return null
        val (wrappedKey, text) = body.removePrefix(SEALED_PREFIX).split('.', limit = 2).takeIf { it.size == 2 } ?: return null
        return runCatching {
            val noteKey = noteKeys.getOrPut(wrappedKey) {
                SecretKeySpec(rsa(Cipher.DECRYPT_MODE, private).doFinal(decode(wrappedKey)), "AES")
            }
            String(aesOpen(noteKey, decode(text))) to doc?.let { String(aesOpen(noteKey, decode(it))) }
        }.getOrNull()
    }

    data class Sealed(val body: String, val doc: String?)

    private fun create() {
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val key = random(32)
        prefs.edit()
            .putString(KEY_PUBLIC, encode(pair.public.encoded))
            .putString(KEY_PRIVATE, encode(aesSeal(SecretKeySpec(key, "AES"), pair.private.encoded)))
            .apply()
        openWith(key)
    }

    private fun openWith(key: ByteArray) {
        val encoded = aesOpen(SecretKeySpec(key, "AES"), decode(prefs.getString(KEY_PRIVATE, null)!!))
        privateKey = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(encoded))
        unlockKey = key.copyOf()
    }

    /** A phone that had no screen lock when the vault was made gets its copy once it has one. */
    private fun addPhoneCopy(key: ByteArray) {
        if (prefs.contains(KEY_DEVICE_WRAP) || !device.available) return
        device.wrap(key)?.let { prefs.edit().putString(KEY_DEVICE_WRAP, encode(it)).apply() }
    }

    companion object {
        private const val PREFS = "vault"
        private const val KEY_PUBLIC = "public_key"
        private const val KEY_PRIVATE = "private_key"
        private const val KEY_PIN_SALT = "pin_salt"
        private const val KEY_PIN_WRAP = "pin_wrap"
        private const val KEY_DEVICE_WRAP = "device_wrap"
        private const val KEY_FAILED = "pin_failed"
        private const val PIN_MAC_ALIAS = "notes_pin_mac"
        const val SEALED_PREFIX = "sealed1:"

        fun isSealed(body: String) = body.startsWith(SEALED_PREFIX)

        fun create(context: Context): Vault =
            Vault(context.getSharedPreferences(PREFS, Context.MODE_PRIVATE), ::keystoreMac, KeystoreDeviceLock(context))

        private fun keystoreMac(data: ByteArray): ByteArray {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = store.getKey(PIN_MAC_ALIAS, null) as? SecretKey
                ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_HMAC_SHA256, "AndroidKeyStore").run {
                    init(KeyGenParameterSpec.Builder(PIN_MAC_ALIAS, KeyProperties.PURPOSE_SIGN).build())
                    generateKey()
                }
            return Mac.getInstance("HmacSHA256").run {
                init(key)
                doFinal(data)
            }
        }
    }
}

// MGF1 stays on SHA-1 because the Android Keystore's RSA keys only take that with OAEP.
private val OAEP = OAEPParameterSpec("SHA-256", "MGF1", MGF1ParameterSpec.SHA1, PSource.PSpecified.DEFAULT)

private fun rsa(mode: Int, key: java.security.Key): Cipher =
    Cipher.getInstance("RSA/ECB/OAEPWithSHA-256AndMGF1Padding").apply { init(mode, key, OAEP) }

private const val IV_BYTES = 12

private fun aesSeal(key: SecretKey, plain: ByteArray): ByteArray {
    val iv = random(IV_BYTES)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv)) }
    return iv + cipher.doFinal(plain)
}

private fun aesOpen(key: SecretKey, sealed: ByteArray): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
        init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, sealed, 0, IV_BYTES))
    }
    return cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES)
}

private fun random(size: Int) = ByteArray(size).also { SecureRandom().nextBytes(it) }
private fun encode(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
private fun decode(text: String): ByteArray = Base64.getDecoder().decode(text)

/**
 * An RSA key pair in the Android Keystore whose private half only works for a short while after the phone's
 * fingerprint or screen lock was passed. Its public half wraps without asking, so the copy can be made any time.
 */
class KeystoreDeviceLock(context: Context) : DeviceLock {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    override val available: Boolean get() = keyguard?.isDeviceSecure == true

    override fun wrap(secret: ByteArray): ByteArray? = runCatching {
        val certificate = keyStore().getCertificate(ALIAS) ?: generate().let { keyStore().getCertificate(ALIAS) }
        // Encrypting with the Keystore's own copy of a public key can reject OAEP digests, so use a plain copy.
        val public: PublicKey = KeyFactory.getInstance("RSA").generatePublic(X509EncodedKeySpec(certificate.publicKey.encoded))
        rsa(Cipher.ENCRYPT_MODE, public).doFinal(secret)
    }.getOrNull()

    override fun unwrap(wrapped: ByteArray): ByteArray? = runCatching {
        val private = keyStore().getKey(ALIAS, null) as PrivateKey
        rsa(Cipher.DECRYPT_MODE, private).doFinal(wrapped)
    }.getOrNull()

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    private fun generate() {
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setKeySize(2048)
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_RSA_OAEP)
            .setUserAuthenticationRequired(true)
            // Adding a fingerprint later must not throw away the only other way into locked notes.
            .setInvalidatedByBiometricEnrollment(false)
            .apply {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    setUserAuthenticationParameters(AUTH_SECONDS, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL)
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(AUTH_SECONDS)
                }
            }
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, "AndroidKeyStore").apply { initialize(spec) }.generateKeyPair()
    }

    private companion object {
        const val ALIAS = "notes_vault_phone"
        const val AUTH_SECONDS = 30
    }
}
