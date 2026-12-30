package com.coredj.dl

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import org.json.JSONArray
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlin.reflect.KProperty

enum class Theme(val label: String) { Dark("Dark"), Light("Light"), System("Match phone") }
enum class Duplicate(val label: String) { Ask("Ask me"), KeepBoth("Keep both"), Skip("Skip"), Replace("Replace") }

/** Settings, saved as they change and readable from Compose. Use on the main thread. */
class Prefs(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private inner class Saved<T>(val key: String, first: T, val write: (T) -> String) {
        private var state by mutableStateOf(first)
        operator fun getValue(o: Any?, k: KProperty<*>): T = state
        operator fun setValue(o: Any?, k: KProperty<*>, v: T) {
            state = v
            p.edit { putString(key, write(v)) }
        }
    }

    private fun flag(key: String, default: Boolean) = Saved(key, p.getString(key, null)?.toBoolean() ?: default) { it.toString() }
    private fun number(key: String, default: Int) = Saved(key, p.getString(key, null)?.toIntOrNull() ?: default) { it.toString() }
    private fun list(key: String): Saved<List<String>> {
        val a = JSONArray(p.getString(key, null) ?: "[]")
        return Saved(key, List(a.length()) { a.getString(it) }) { JSONArray(it).toString() }
    }

    /** The folder downloads go to, or empty for Music/DJ Downloads. */
    var destination by Saved("destination", p.getString("destination", "")!!) { it }
    /** The folder shared with other people, or empty for none. */
    var shareFolder by Saved("share", p.getString("share", "")!!) { it }
    var mp3 by flag("mp3", true)
    var flac by flag("flac", true)
    var aiff by flag("aiff", true)
    var minBitrate by number("minBitrate", 0)
    var parallel by number("parallel", 3)
    var wifiOnly by flag("wifiOnly", false)
    var duplicate by Saved("duplicate", Duplicate.entries.find { it.name == p.getString("duplicate", "") } ?: Duplicate.Ask) { it.name }
    var theme by Saved("theme", Theme.entries.find { it.name == p.getString("theme", "") } ?: Theme.Dark) { it.name }
    var recent by list("recent")
    var wishes by list("wishes")
    var nextId by number("nextId", 1)

    fun remember(query: String) { recent = (listOf(query) + recent.filter { !it.equals(query, true) }).take(12) }
}

class Account(val user: String, val password: String)

/** The Soulseek login, encrypted with a key that never leaves the phone's keystore. */
class Vault(context: Context) {
    private val p = context.getSharedPreferences("account", Context.MODE_PRIVATE)

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            generateKey()
        }
    }

    fun load(): Account? {
        val user = p.getString("user", null) ?: return null
        return try {
            val iv = Base64.decode(p.getString("iv", ""), Base64.NO_WRAP)
            val data = Base64.decode(p.getString("password", ""), Base64.NO_WRAP)
            val c = Cipher.getInstance(MODE).apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv)) }
            Account(user, String(c.doFinal(data)))
        } catch (e: GeneralSecurityException) {
            // The key is gone, for example after a restore to another phone. Ask for the login again.
            clear()
            null
        } catch (e: IllegalArgumentException) {
            clear()
            null
        }
    }

    fun save(a: Account) {
        val c = Cipher.getInstance(MODE).apply { init(Cipher.ENCRYPT_MODE, key()) }
        val data = c.doFinal(a.password.toByteArray())
        p.edit {
            putString("user", a.user)
            putString("iv", Base64.encodeToString(c.iv, Base64.NO_WRAP))
            putString("password", Base64.encodeToString(data, Base64.NO_WRAP))
        }
    }

    fun clear() = p.edit { clear() }

    private companion object {
        const val ALIAS = "soulseek"
        const val MODE = "AES/GCM/NoPadding"
    }
}
