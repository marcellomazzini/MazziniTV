package br.mazzinitv.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Filmes e séries pelo TMDB: só o que está agora nos streamings do Brasil (dados do JustWatch).
 * A chave é colada no painel e fica só nesta TV. Ela nunca volta para o painel nem vai para o código.
 */
class Tmdb(ctx: Context) {
    private val chaveArq = File(ctx.filesDir, "tmdb.txt")
    private val cacheArq = File(ctx.filesDir, "tmdb.json")
    private var espera = 0L
    private val dia = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private class Falha(val code: Int) : Exception()

    private fun chave(): String = try { chaveArq.readText().trim() } catch (e: Exception) { "" }
    fun tem() = chave().isNotEmpty()

    private fun pede(caminho: String, c: String = chave()): JSONObject {
        val curta = Regex("[0-9a-f]{32}").matches(c)
        val u = "https://api.themoviedb.org/3/$caminho" + (if (!curta) "" else (if (caminho.contains('?')) "&" else "?") + "api_key=$c")
        val h = URL(u).openConnection() as HttpURLConnection
        h.connectTimeout = 10000; h.readTimeout = 15000
        h.setRequestProperty("Accept", "application/json")
        if (!curta) h.setRequestProperty("Authorization", "Bearer $c")
        try {
            if (h.responseCode !in 200..299) throw Falha(h.responseCode)
            return JSONObject(h.inputStream.bufferedReader().use { it.readText() })
        } finally { h.disconnect() }
    }

    private fun motivo(e: Throwable) = when {
        e is Falha && e.code == 401 -> "O TMDB recusou a chave. Copie de novo o Token de Leitura da API."
        e is Falha -> "O TMDB respondeu com erro (código ${e.code})."
        e is java.net.UnknownHostException -> "A TV está sem internet."
        else -> "Não foi possível falar com o TMDB agora."
    }

    /** Confere com o TMDB antes de guardar. Devolve o motivo se não serviu. */
    @Synchronized fun salva(c: String): String? {
        val x = c.trim()
        cacheArq.delete(); espera = 0
        if (x.isEmpty()) { chaveArq.delete(); return null }
        if (!Regex("[A-Za-z0-9._-]{32,600}").matches(x)) return "Cole o Token de Leitura da API inteiro."
        try { pede("configuration", x) } catch (e: Throwable) { return motivo(e) }
        chaveArq.writeText(x)
        return null
    }

    /** Os streamings que existem no Brasil, dos mais conhecidos para os menos. */
    fun servicos(): JSONArray {
        val o = JSONArray()
        val l = pede("watch/providers/movie?language=pt-BR&watch_region=BR").getJSONArray("results")
        (0 until l.length()).map { l.getJSONObject(it) }
            .sortedBy { it.optJSONObject("display_priorities")?.optInt("BR", 999) ?: it.optInt("display_priority", 999) }
            .take(18).forEach { o.put(JSONObject().put("id", it.getInt("provider_id")).put("nome", it.getString("provider_name"))) }
        return o
    }

    @Synchronized fun lista(f: JSONObject): JSONObject {
        if (!tem()) return JSONObject().put("tem", false).put("itens", JSONArray())
        val filmes = f.optBoolean("filmes", true); val series = f.optBoolean("series", true)
        val servicos = f.optJSONArray("servicos") ?: JSONArray()
        val ids = (0 until servicos.length()).map { servicos.optInt(it) }.filter { it > 0 }.sorted()
        val agora = System.currentTimeMillis(); val hoje = dia.format(Date(agora))
        val marca = "$filmes|$series|$ids"
        val cache = try { JSONObject(cacheArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < espera)) return cache
        try {
            val itens = ArrayList<List<JSONObject>>()
            val onde = "&watch_region=BR&with_watch_monetization_types=flatrate" + (if (ids.isEmpty()) "" else "&with_watch_providers=" + ids.joinToString("%7C"))
            val desde = dia.format(Date(agora - 540 * 86_400_000L))
            if (filmes) itens.add(noStreaming("movie", "discover/movie?language=pt-BR&region=BR&include_adult=false&sort_by=popularity.desc&primary_release_date.gte=$desde$onde", ids))
            if (series) itens.add(noStreaming("tv", "discover/tv?language=pt-BR&include_adult=false&sort_by=popularity.desc&air_date.gte=$desde$onde", ids))
            // Um filme, uma série, e assim por diante.
            val out = JSONArray()
            for (i in 0 until (itens.maxOfOrNull { it.size } ?: 0)) for (l in itens) if (i < l.size) out.put(l[i])
            val o = JSONObject().put("tem", true).put("marca", marca).put("dia", hoje).put("ate", agora + 6 * 3600_000L).put("itens", out)
            cacheArq.writeText(o.toString())
            return o
        } catch (e: Throwable) {
            espera = agora + 5 * 60_000L
            return if (serve) cache else JSONObject().put("tem", true).put("itens", JSONArray()).put("erro", motivo(e))
        }
    }

    private fun achados(caminho: String, n: Int): List<JSONObject> {
        val r = pede(caminho).getJSONArray("results")
        return (0 until r.length()).map { r.getJSONObject(it) }.filter { !it.isNull("backdrop_path") && it.optString("backdrop_path").isNotEmpty() }.take(n)
    }

    /** Detalhe de cada título, de quatro em quatro, sem perder a ordem. Um que falhe só fica de fora. */
    private fun cada(l: List<JSONObject>, f: (JSONObject) -> JSONObject?): List<JSONObject> {
        val out = arrayOfNulls<JSONObject>(l.size); val vez = java.util.concurrent.atomic.AtomicInteger()
        (1..4).map { Thread { while (true) { val i = vez.getAndIncrement(); if (i >= l.size) break; try { out[i] = f(l[i]) } catch (e: Throwable) { } } }.apply { start() } }.forEach { it.join() }
        return out.filterNotNull()
    }

    private fun item(tipo: String, x: JSONObject) = JSONObject().put("id", x.getInt("id")).put("tipo", tipo)
        .put("t", x.optString(if (tipo == "tv") "name" else "title"))
        .put("img", "https://image.tmdb.org/t/p/w1280" + x.getString("backdrop_path"))
        .put("l", "https://www.themoviedb.org/$tipo/${x.getInt("id")}?language=pt-BR")

    /** Títulos que estão agora em streaming por assinatura no Brasil, com o nome de cada serviço. */
    private fun noStreaming(tipo: String, caminho: String, ids: List<Int>): List<JSONObject> = cada(achados(caminho, 20)) { x ->
        val p = pede("$tipo/${x.getInt("id")}/watch/providers").getJSONObject("results").optJSONObject("BR")?.optJSONArray("flatrate")
        val s = (0 until (p?.length() ?: 0)).map { p!!.getJSONObject(it) }.sortedBy { if (it.getInt("provider_id") in ids) 0 else 1 }
        // "Netflix" e "Netflix com anúncios" são o mesmo app: fica o primeiro.
        val nomes = JSONArray(); val vistos = HashSet<String>()
        for (y in s) {
            val n = y.getString("provider_name").replace(Regex("\\s+(Standard )?(with Ads|com anúncios|Amazon Channel|Apple TV Channel)\\s*$", RegexOption.IGNORE_CASE), "").trim()
            if (vistos.add(n.lowercase()) && nomes.length() < 3) nomes.put(JSONObject().put("nome", n).put("logo", "https://image.tmdb.org/t/p/w92" + y.optString("logo_path")))
        }
        if (nomes.length() == 0) null else item(tipo, x).put("onde", nomes)
    }
}
