package io.github.idea90.cordial.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/** An account saved on this phone, for switching between accounts. */
data class SavedAccount(val id: String, val name: String, val avatar: String?, val token: String)

/** Keeps Discord sign-in tokens encrypted with a key from the phone's keystore. */
class TokenStore(context: Context) {
    private val prefs: SharedPreferences = run {
        val key = MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
        EncryptedSharedPreferences.create(
            context,
            "cordial_secure",
            key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    /** The account in use right now. */
    var token: String?
        get() = prefs.getString("token", null)
        set(value) {
            prefs.edit().apply { if (value == null) remove("token") else putString("token", value) }.apply()
        }

    var accounts: List<SavedAccount>
        get() = runCatching {
            val a = JSONArray(prefs.getString("accounts", "[]"))
            (0 until a.length()).map { i ->
                val o = a.getJSONObject(i)
                SavedAccount(o.getString("id"), o.optString("name"), o.optString("avatar").ifBlank { null }, o.getString("token"))
            }
        }.getOrDefault(emptyList())
        set(value) {
            val a = JSONArray()
            value.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar ?: "").put("token", it.token)) }
            prefs.edit().putString("accounts", a.toString()).apply()
        }
}
