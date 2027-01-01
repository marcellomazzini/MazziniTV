package br.mazzinitv.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Listas de um addon de catálogo, no formato aberto que o Nuvio e o Stremio usam: /manifest.json diz quais listas existem e
 * /catalog/tipo/lista.json traz os títulos. Pensado para o TOP Streaming (top-streaming.stream), que tem o Top 10 de cada streaming
 * por país. Só lê as listas de títulos; nada de vídeo. O link é da pessoa e fica só nesta TV.
 */
class Addon(ctx: Context) {
    private val linkArq = File(ctx.filesDir, "addon.txt")
    private val arq = File(ctx.filesDir, "addon.json")
    private var dados = try { JSONObject(arq.readText()) } catch (e: Exception) { JSONObject() }
    private var espera = 0L
    @Volatile var erro = ""; private set

    class Falha(val code: Int) : Exception()
    class Recusa(m: String) : Exception(m)
    /** tipo: "movie", "tv" ou vazio, se a lista mistura os dois. */
    class Titulo(val id: String, val tipo: String, val nome: String, val ano: String)
    class Lista(val nome: String, val tipo: String, val top: Boolean, val itens: List<Titulo>)

    private fun link() = try { linkArq.readText().trim() } catch (e: Exception) { "" }
    fun tem() = link().isNotEmpty()
    val marca get() = link().hashCode().toString()
    fun estado(): JSONObject = JSONObject().put("nome", dados.optString("nome")).put("listas", dados.optJSONArray("listas")?.length() ?: 0).put("erro", erro)

    private fun pede(u: String): JSONObject {
        val h = URL(u).openConnection() as HttpURLConnection
        h.connectTimeout = 10000; h.readTimeout = 20000; h.setRequestProperty("Accept", "application/json"); h.setRequestProperty("User-Agent", "MazziniTV")
        try { if (h.responseCode !in 200..299) throw Falha(h.responseCode); return JSONObject(h.inputStream.bufferedReader().use { it.readText() }) } finally { h.disconnect() }
    }

    private fun motivo(e: Throwable) = when (e) {
        is Recusa -> e.message ?: ""
        is Falha -> "O addon respondeu com erro (código ${e.code})."
        is java.net.UnknownHostException -> "Não foi possível achar o endereço do addon."
        is org.json.JSONException -> "Este endereço não é de um addon de listas."
        else -> "Não foi possível falar com o addon agora."
    }

    /** O link copiado do site, com stremio:// ou https://, até o manifest.json. */
    private fun arruma(c: String): String? {
        var x = c.trim().replace(Regex("^stremio://", RegexOption.IGNORE_CASE), "https://").substringBefore('#')
        if (!Regex("https://[^\\s/]+\\.[^\\s/]+(/\\S*)?", RegexOption.IGNORE_CASE).matches(x)) return null
        if (!x.substringBefore('?').endsWith("/manifest.json")) x = x.substringBefore('?').removeSuffix("/configure").trimEnd('/') + "/manifest.json"
        return x
    }

    @Synchronized fun salva(c: String): String? {
        if (c.isBlank()) { linkArq.delete(); arq.delete(); dados = JSONObject(); erro = ""; return null }
        val x = arruma(c) ?: return "Cole o link inteiro do addon."
        val novo = try { le(x) } catch (e: Throwable) { return motivo(e) }
        linkArq.writeText(x); dados = novo; guarda(); erro = ""; espera = 0
        return null
    }

    private fun guarda() { try { arq.writeText(dados.toString()) } catch (e: Exception) { } }

    private fun le(x: String): JSONObject {
        val m = pede(x); val cs = m.optJSONArray("catalogs") ?: throw Recusa("Este endereço não é de um addon de listas.")
        if (m.optJSONObject("behaviorHints")?.optBoolean("configurationRequired") == true) throw Recusa("Este link ainda não tem listas. Escolha os streamings no site do addon e copie o link de novo.")
        val base = x.substringBefore("/manifest.json"); val query = x.substringAfter('?', "").let { if (it.isEmpty()) "" else "?$it" }
        val top = (m.optString("id") + m.optString("name")).lowercase().replace(Regex("[^a-z]"), "").contains("topstreaming")
        val pedidos = (0 until cs.length()).map { cs.getJSONObject(it) }.filter { k -> val ex = k.optJSONArray("extra")
            // Fora: busca e listas que exigem escolher algo antes.
            k.optString("id").isNotEmpty() && (0 until (ex?.length() ?: 0)).none { ex!!.optJSONObject(it)?.optBoolean("isRequired") == true } && (k.optJSONArray("extraRequired")?.length() ?: 0) == 0 }.take(30)
        if (pedidos.isEmpty()) throw Recusa("Este addon não tem listas de filmes ou séries.")
        val l = JSONArray(); var falha: Throwable? = null
        for (k in pedidos) try {
            val r = pede("$base/catalog/${URLEncoder.encode(k.optString("type"), "UTF-8")}/${URLEncoder.encode(k.getString("id"), "UTF-8").replace("+", "%20")}.json$query").optJSONArray("metas") ?: continue
            val t = JSONArray()
            for (i in 0 until minOf(20, r.length())) { val y = r.getJSONObject(i)
                t.put(JSONObject().put("id", y.optString("imdb_id").ifEmpty { y.optString("id") }).put("tipo", tipo(y.optString("type").ifEmpty { k.optString("type") })).put("t", y.optString("name")).put("ano", Regex("\\d{4}").find(y.optString("releaseInfo").ifEmpty { y.optString("year") })?.value ?: "")) }
            val nome = k.optString("name").trim()
            if (t.length() > 0) l.put(JSONObject().put("nome", nome).put("tipo", tipo(k.optString("type"))).put("top", top || Regex("\\btop\\b", RegexOption.IGNORE_CASE).containsMatchIn(nome)).put("itens", t))
        } catch (e: Throwable) { falha = e }
        if (l.length() == 0) throw falha ?: Recusa("As listas deste addon estão vazias agora.")
        return JSONObject().put("em", System.currentTimeMillis()).put("nome", m.optString("name")).put("listas", l)
    }

    private fun tipo(s: String) = when (s.lowercase()) { "movie" -> "movie"; "series", "tv" -> "tv"; else -> "" }

    /** As listas, renovadas de seis em seis horas. Se o addon sair do ar, as últimas valem por três dias. */
    @Synchronized fun listas(): List<Lista> {
        if (!tem()) return emptyList()
        val agora = System.currentTimeMillis()
        if (agora - dados.optLong("em") !in 0..6 * 3600_000L && agora >= espera) try { dados = le(link()); guarda(); erro = "" } catch (e: Throwable) { erro = motivo(e); espera = agora + 30 * 60_000L }
        if (agora - dados.optLong("em") > 3 * 86_400_000L) return emptyList()
        val a = dados.optJSONArray("listas") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.map { x -> val t = x.getJSONArray("itens")
            Lista(x.getString("nome"), x.getString("tipo"), x.getBoolean("top"), (0 until t.length()).map { t.getJSONObject(it) }.map { Titulo(it.getString("id"), it.getString("tipo"), it.getString("t"), it.getString("ano")) }) }
    }
}
