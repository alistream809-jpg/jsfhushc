package com.naai.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** A persisted setting that is also Compose state. */
class Pref<T : Any>(private val sp: SharedPreferences, private val key: String, private val def: T) {
    private val s = mutableStateOf(read())
    var value: T
        get() = s.value
        set(v) {
            s.value = v
            write(v)
        }

    @Suppress("UNCHECKED_CAST")
    private fun read(): T = when (def) {
        is String -> sp.getString(key, def) as T
        is Boolean -> sp.getBoolean(key, def) as T
        is Int -> sp.getInt(key, def) as T
        is Float -> sp.getFloat(key, def) as T
        else -> def
    }

    private fun write(v: T) {
        val e = sp.edit()
        when (v) {
            is String -> e.putString(key, v)
            is Boolean -> e.putBoolean(key, v)
            is Int -> e.putInt(key, v)
            is Float -> e.putFloat(key, v)
            else -> Unit
        }
        e.apply()
    }

    fun reset() {
        s.value = def
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("naai_prefs", Context.MODE_PRIVATE)
    private val all = mutableListOf<Pref<*>>()
    private fun <T : Any> p(key: String, def: T): Pref<T> = Pref(sp, key, def).also { all.add(it) }

    val lang = p("lang", "en")
    val theme = p("theme", "neon")
    val ios = p("ios", false)
    val glass = p("glass", true)
    val panels = p("panels", true)
    val floatOn = p("floatOn", false)
    val floatSize = p("floatSize", 56)
    val floatOpacity = p("floatOpacity", 0.95f)
    val floatX = p("floatX", -1)
    val floatY = p("floatY", -1)
    val iconPack = p("iconPack", "orb")
    val animSpeed = p("animSpeed", 1f)
    val blur = p("blur", 24)
    val transition = p("transition", "fade")

    // On-device AI (no cloud, no API key)
    val modelPath = p("modelPath", "")
    val template = p("template", "gemma")
    val ctxTokens = p("ctxTokens", 1536)
    val instr = p("instr", "")
    val maxChars = p("maxChars", 6000)
    val memOn = p("memOn", false)
    val saveHist = p("saveHist", true)

    // Optional Hugging Face token (only for downloading gated models), stored encrypted.
    private val secure: SharedPreferences? = try {
        EncryptedSharedPreferences.create(
            ctx, "naai_secure",
            MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    } catch (e: Exception) {
        null
    }
    private val tokState = mutableStateOf(secure?.getString("hf_token", "") ?: "")
    var hfToken: String
        get() = tokState.value
        set(v) {
            tokState.value = v
            secure?.edit()?.putString("hf_token", v)?.apply()
        }

    fun clearAll() {
        sp.edit().clear().apply()
        all.forEach { it.reset() }
        secure?.edit()?.clear()?.apply()
        tokState.value = ""
    }
}
