package io.github.idea90.cordial.net

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Translates message text with Google Translate's free web endpoint (the text goes to Google). */
object Translate {
    private val http by lazy {
        OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()
    }

    /** The phone's language, as Google names it (zh-CN and zh-TW for Chinese). */
    fun target(locale: Locale = Locale.getDefault()): String = when (locale.language) {
        "zh" -> if (locale.country in setOf("TW", "HK", "MO") || locale.script == "Hant") "zh-TW" else "zh-CN"
        "iw" -> "he"
        "in" -> "id"
        else -> locale.language
    }

    /** The language's name, in the phone's language. */
    fun name(code: String): String =
        Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }
            .replaceFirstChar { it.titlecase(Locale.getDefault()) }

    /** The text in [to], and the language Google found it was in. */
    suspend fun translate(text: String, to: String = target()): Pair<String, String?> = withContext(Dispatchers.IO) {
        val body = FormBody.Builder().add("q", text).build()
        val req = Request.Builder()
            .url("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$to&dt=t")
            .post(body)
            .build()
        http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpException(r.code, r.body?.string().orEmpty())
            val a = JSONArray(r.body?.string() ?: throw IOException("Empty answer"))
            val parts = a.optJSONArray(0) ?: throw IOException("No translation")
            val out = StringBuilder()
            for (i in 0 until parts.length()) {
                val seg = parts.optJSONArray(i) ?: continue
                if (!seg.isNull(0)) out.append(seg.optString(0))
            }
            out.toString() to a.optString(2).ifBlank { null }
        }
    }
}
