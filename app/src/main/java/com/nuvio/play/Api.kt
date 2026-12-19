package com.nuvio.play

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.zip.GZIPInputStream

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

    // Pool fixo em vez de uma thread nova por pedido: as
    // paginas do catalogo progressivo nao disputam a tela.
    private val pool = Executors.newFixedThreadPool(4)

    // Cache de leitura do catalogo (10 min, por MAC+servidor):
    // voltar numa aba nao espera a rede de novo e relogar nao
    // apaga a grade ja lida. Trocar de servidor troca o escopo.
    @Volatile var cacheScope: String = ""
    private val getCache =
        ConcurrentHashMap<String, Pair<Long, JSONObject>>()
    private val getInflight =
        ConcurrentHashMap<String, MutableList<(JSONObject?) -> Unit>>()

    fun get(path: String, cb: (JSONObject?) -> Unit) {
        if (path.startsWith("/api/catalog")) {
            val key = cacheScope + "|" + path
            val hit = getCache[key]
            if (hit != null &&
                System.currentTimeMillis() - hit.first < 600000) {
                pool.execute { cb(hit.second) }
                return
            }
            // Pedido igual ja em voo (pre-busca + clique na aba)
            // compartilha a mesma leitura: nada de duas grades
            // disputando rede/CPU e travando a abertura.
            val waiters = getInflight.putIfAbsent(
                key, mutableListOf(cb))
            if (waiters != null) {
                synchronized(waiters) { waiters.add(cb) }
                return
            }
            request("GET", path, null) { result ->
                val done = getInflight.remove(key)
                val callbacks = if (done == null) listOf(cb)
                    else synchronized(done) { done.toList() }
                callbacks.forEach { it(result) }
            }
            return
        }
        request("GET", path, null, cb)
    }

    fun post(path: String, body: JSONObject, cb: (JSONObject?) -> Unit) =
        request("POST", path, body, cb)

    private fun request(method: String, path: String, body: JSONObject?,
                        cb: (JSONObject?) -> Unit) {
        pool.execute {
            var result: JSONObject? = null
            try {
                val conn = URL(BASE + path)
                    .openConnection() as HttpURLConnection
                conn.requestMethod = method
                conn.connectTimeout = 4000
                conn.readTimeout = 9000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Accept-Encoding", "gzip")
                conn.setRequestProperty("User-Agent",
                    "NuvioPlayNativo/2.0.14 Android")
                if (token.isNotEmpty()) {
                    conn.setRequestProperty("Authorization", "Bearer $token")
                }
                if (body != null) {
                    conn.doOutput = true
                    conn.outputStream.use {
                        it.write(body.toString().toByteArray())
                    }
                }
                val raw = if (conn.responseCode in 200..299) {
                    conn.inputStream
                } else conn.errorStream
                if (raw != null) {
                    val stream = if (conn.contentEncoding
                            ?.contains("gzip", true) == true) {
                        GZIPInputStream(raw)
                    } else raw
                    val text = BufferedReader(
                        InputStreamReader(stream)).readText()
                    if (text.isNotBlank()) result = JSONObject(text)
                }
                conn.disconnect()
            } catch (e: Exception) {
                result = null
            }
            if (method == "GET" && result != null &&
                path.startsWith("/api/catalog")) {
                if (getCache.size > 40) getCache.clear()
                getCache[cacheScope + "|" + path] =
                    System.currentTimeMillis() to result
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
