package com.qcenaman.nassavergo

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.qcenaman.nassavergo.core.Go
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The login and the TV's addresses. The password is kept encrypted with a key that never leaves this phone. */
class Account(ctx: Context) {
    private val prefs = ctx.applicationContext.getSharedPreferences("account", Context.MODE_PRIVATE)

    var user: String
        get() = prefs.getString("user", "").orEmpty()
        set(v) = prefs.edit().putString("user", v).apply()

    var addresses: List<String>
        get() = prefs.getString("addresses", null)?.split('\n')?.filter { it.isNotBlank() } ?: Go.DEFAULT_ADDRESSES
        set(v) = prefs.edit().putString("addresses", v.joinToString("\n")).apply()

    /** The address that answered last time; tried first. */
    var current: String?
        get() = prefs.getString("current", null)
        set(v) = prefs.edit().putString("current", v).apply()

    var password: String?
        get() = prefs.getString("password", null)?.let(::decrypt)
        set(v) = prefs.edit().putString("password", v?.let(::encrypt)).apply()

    val ready get() = user.isNotEmpty() && password != null

    fun auth(): String = Go.basicAuth(user, password.orEmpty())

    fun client() = Client(listOfNotNull(current) + addresses, auth())

    /** Finds the address that answers now (and remembers it): a client and that address. */
    fun reach(): Pair<Client, String> {
        val c = client()
        val base = c.base()
        current = base
        return c to base
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build(),
        )
        return gen.generateKey()
    }

    private fun encrypt(s: String): String {
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.ENCRYPT_MODE, key()) }
        return b64(c.iv) + ":" + b64(c.doFinal(s.toByteArray(Charsets.UTF_8)))
    }

    private fun decrypt(s: String): String? = runCatching {
        val (iv, data) = s.split(':').map { Base64.decode(it, Base64.NO_WRAP) }
        val c = Cipher.getInstance(CIPHER).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, iv)) }
        String(c.doFinal(data), Charsets.UTF_8)
    }.getOrNull()

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)

    companion object {
        private const val KEYSTORE = "AndroidKeyStore"
        private const val ALIAS = "nassavergo-login"
        private const val CIPHER = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}
