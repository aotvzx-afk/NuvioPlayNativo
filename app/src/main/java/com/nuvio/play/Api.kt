package com.nuvio.play

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

/**
 * Cliente da API ja existente do Nuvio Play (Cloudflare).
 * Mesma ativacao por MAC, mesmo catalogo, mesmos servidores.
 * Nenhuma credencial de lista e guardada no aparelho: o catalogo
 * entrega referencia opaca e a URL direta so vive em memoria
 * durante a reproducao.
 */
object Api {
    const val BASE = "https://nuvio-play.aotvzx.workers.dev"
    @Volatile var token: String = ""

    fun get(path: String, cb: (JSONObject?) -> Unit) = request("GET", path, null, cb)
    fun post(path: String, body: JSONObject, cb: (JSONObject?) -> Unit) =
        request("POST", path, body, cb)

    /** Gerar o teste pode demorar (painel + catalogo): espera mais. */
    fun postLong(path: String, body: JSONObject,
                 cb: (JSONObject?) -> Unit) =
        request("POST", path, body, cb, readTimeoutMs = 60000)

    /** POST direto num endereco absoluto (desafio Cap do painel
     *  Force Play: o servidor e barrado pela protecao Cloudflare
     *  do painel, o aparelho busca o desafio direto). */
    fun postAbsolute(url: String, body: JSONObject,
                     cb: (JSONObject?) -> Unit) =
        request("POST", url, body, cb, readTimeoutMs = 15000,
            absolute = true)

    private fun request(method: String, path: String, body: JSONObject?,
                        cb: (JSONObject?) -> Unit,
                        readTimeoutMs: Int = 15000,
                        absolute: Boolean = false) {
        thread(isDaemon = true) {
            var result: JSONObject? = null
            try {
                val conn = URL(if (absolute) path else BASE + path)
                    .openConnection() as HttpURLConnection
                conn.requestMethod = method
                conn.connectTimeout = 8000
                conn.readTimeout = readTimeoutMs
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("User-Agent", "NuvioPlayNativo/2.0.10 Android")
                if (!absolute && token.isNotEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer $token")
                }
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use { it.write(body.toString().toByteArray()) }
                }
                val stream = if (conn.responseCode in 200..299) conn.inputStream
                             else conn.errorStream
                if (stream != null) {
                    val text = BufferedReader(InputStreamReader(stream)).readText()
                    if (text.isNotBlank()) result = JSONObject(text)
                }
                conn.disconnect()
            } catch (e: Exception) {
                result = null
            }
            cb(result)
        }
    }

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")
}

data class Item(
    val id: String,
    val name: String,
    val cover: String,
    val ref: String,
    val categoryName: String,
    val genre: String,
    val kind: String
) {
    val adult: Boolean get() = isAdultText(categoryName) || isAdultText(name) ||
        isAdultText(genre)
}

data class Category(val id: String, val name: String, val count: Int)

fun isAdultText(s: String): Boolean {
    val t = s.lowercase()
    return listOf("adulto", "adultos", "adult", "+18", "18+", "xxx", "porn",
        "erotico", "erótico", "sexy", "playboy").any { t.contains(it) }
}

fun parseItems(json: JSONObject?, kind: String): List<Item> {
    if (json == null || !json.optBoolean("ok")) return emptyList()
    val arr = json.optJSONArray("items") ?: return emptyList()
    val out = ArrayList<Item>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val name = o.optString("name").ifBlank { o.optString("title") }
        if (name.isBlank()) continue
        out.add(Item(
            id = o.optString("id"),
            name = name,
            cover = o.optString("cover").ifBlank { o.optString("logo") },
            ref = o.optString("url"),
            categoryName = o.optString("categoryName"),
            genre = o.optString("genre"),
            kind = o.optString("kind").ifBlank { kind }
        ))
    }
    return out
}

fun parseCategories(json: JSONObject?): List<Category> {
    if (json == null || !json.optBoolean("ok")) return emptyList()
    val arr = json.optJSONArray("categories") ?: return emptyList()
    val out = ArrayList<Category>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val name = o.optString("name")
        if (name.isBlank()) continue
        out.add(Category(o.optString("id"), name,
            o.optInt("total").takeIf { it > 0 } ?: o.optInt("count")))
    }
    return out
}
