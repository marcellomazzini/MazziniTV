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
    private val topArq = File(ctx.filesDir, "tops.json")
    private var espera = 0L
    private var esperaTop = 0L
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
        cacheArq.delete(); topArq.delete(); achadosEm = 0; espera = 0; esperaTop = 0
        if (x.isEmpty()) { chaveArq.delete(); return null }
        if (!Regex("[A-Za-z0-9._-]{32,600}").matches(x)) return "Cole o Token de Leitura da API inteiro."
        try { pede("configuration", x) } catch (e: Throwable) { return motivo(e) }
        chaveArq.writeText(x)
        return null
    }

    /** Os streamings do Mazzini TV, nesta ordem e com estes nomes. O TMDB escreve alguns de outro jeito: cada um é achado pelo nome de lá. */
    private class Servico(val id: String, val nome: String, busca: String) { val busca = Regex(busca, RegexOption.IGNORE_CASE) }
    private val todos = listOf(
        Servico("netflix", "Netflix", "^netflix"), Servico("prime", "Amazon Prime Video", "^(amazon )?prime video"),
        Servico("disney", "Disney+", "^disney"), Servico("apple", "Apple TV+", "^apple tv(\\+| plus)?( amazon channel)?$"),
        Servico("hbo", "HBO Max", "^(hbo|max\\b)"), Servico("paramount", "Paramount+", "^paramount"),
        Servico("globoplay", "Globoplay", "^globo ?play"), Servico("telecine", "Telecine", "^telecine"),
        Servico("pluto", "Pluto TV", "^pluto"), Servico("netmovies", "Netmovies", "^net ?movies"),
        Servico("looke", "Looke", "^looke"), Servico("claro", "Claro TV+", "^claro"), Servico("vivo", "Vivo Play", "^vivo"),
        Servico("sky", "Sky+", "^sky ?(\\+|plus|play)?$"), Servico("playplus", "PlayPlus", "^play ?plus"))
    private class Achado(val s: Servico, val ids: List<Int>, val logo: String)
    private var achadosEm = 0L
    private var listaAchada: List<Achado> = emptyList()

    /** Em que número do TMDB está cada streaming no Brasil. Vale por um dia. */
    @Synchronized private fun daqui(): List<Achado> {
        val agora = System.currentTimeMillis()
        if (listaAchada.isNotEmpty() && agora - achadosEm < 86_400_000L) return listaAchada
        val l = ArrayList<JSONObject>(); val vistos = HashSet<Int>()
        for (t in listOf("movie", "tv")) pede("watch/providers/$t?language=pt-BR&watch_region=BR").getJSONArray("results").let { r ->
            for (i in 0 until r.length()) r.getJSONObject(i).let { if (vistos.add(it.getInt("provider_id"))) l.add(it) } }
        listaAchada = todos.mapNotNull { s ->
            val a = l.filter { s.busca.containsMatchIn(it.optString("provider_name").trim()) }
            // "Paramount+ Amazon Channel" é o mesmo catálogo vendido por outro app: só serve se não houver o próprio.
            val b = a.filter { !it.optString("provider_name").contains("Channel", true) }.ifEmpty { a }
            if (b.isEmpty()) null else Achado(s, b.map { it.getInt("provider_id") }, "https://image.tmdb.org/t/p/w92" + b[0].optString("logo_path"))
        }
        achadosEm = agora
        return listaAchada
    }

    /** Todos, na ordem. "tem": o TMDB tem o catálogo dele no Brasil. */
    fun servicos(): JSONArray {
        val a = daqui(); val o = JSONArray()
        for (s in todos) { val x = a.firstOrNull { it.s === s }; o.put(JSONObject().put("id", s.id).put("nome", s.nome).put("logo", x?.logo ?: "").put("tem", x != null)) }
        return o
    }

    private fun escolhidos(f: JSONObject): List<String> { val a = f.optJSONArray("servicos") ?: JSONArray(); return (0 until a.length()).map { a.optString(it) }.filter { id -> todos.any { it.id == id } }.sorted() }
    /** Por assinatura ou de graça (Pluto TV e Netmovies vivem de anúncios); aluguel e compra ficam de fora. */
    private val planos = listOf("flatrate", "free", "ads")
    private fun onde(ids: List<Int>) = "&watch_region=BR&with_watch_monetization_types=" + planos.joinToString("%7C") + "&with_watch_providers=" + ids.joinToString("%7C")

    /**
     * Os 10 títulos em alta de cada streaming no Brasil, pela popularidade do dia no TMDB.
     * Não é a lista oficial de cada serviço, que eles não oferecem para outros apps.
     */
    fun tops(f: JSONObject): JSONObject = synchronized(topArq) {
        val vazio = JSONObject().put("tem", tem()).put("filas", JSONArray())
        if (!tem() || !f.optBoolean("on", true)) return vazio
        val tipos = listOf("filmes" to "movie", "series" to "tv").filter { f.optBoolean(it.first, true) }.map { it.second }
        val ids = escolhidos(f)
        val agora = System.currentTimeMillis(); val hoje = dia.format(Date(agora)); val marca = "2|$tipos|$ids"
        val cache = try { JSONObject(topArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < esperaTop)) return cache
        try {
            val quais = daqui().filter { ids.isEmpty() || it.s.id in ids }
            val filas = JSONArray()
            cada(quais.flatMap { q -> tipos.map { t -> JSONObject().put("s", q.s.id).put("t", t) } }) { x ->
                val q = quais.first { it.s.id == x.getString("s") }; val t = x.getString("t")
                val r = pede("discover/$t?language=pt-BR&include_adult=false&sort_by=popularity.desc" + onde(q.ids)).getJSONArray("results")
                val itens = JSONArray()
                (0 until r.length()).map { r.getJSONObject(it) }.filter { !it.isNull("poster_path") }.take(10).forEach { y ->
                    itens.put(JSONObject().put("id", y.getInt("id")).put("t", y.optString(if (t == "tv") "name" else "title"))
                        .put("img", "https://image.tmdb.org/t/p/w342" + y.getString("poster_path")).put("l", "https://www.themoviedb.org/$t/${y.getInt("id")}?language=pt-BR"))
                }
                if (itens.length() == 0) null else JSONObject().put("id", q.s.id).put("nome", q.s.nome).put("logo", q.logo).put("tipo", t).put("itens", itens)
            }.forEach { filas.put(it) }
            if (filas.length() == 0) throw Exception()
            val o = JSONObject().put("tem", true).put("marca", marca).put("dia", hoje).put("ate", agora + 3 * 3600_000L).put("filas", filas)
            topArq.writeText(o.toString())
            return o
        } catch (e: Throwable) {
            esperaTop = agora + 5 * 60_000L
            return if (serve) cache else vazio.put("erro", motivo(e))
        }
    }

    @Synchronized fun lista(f: JSONObject): JSONObject {
        if (!tem()) return JSONObject().put("tem", false).put("itens", JSONArray())
        val filmes = f.optBoolean("filmes", true); val series = f.optBoolean("series", true)
        val ids = escolhidos(f)
        val agora = System.currentTimeMillis(); val hoje = dia.format(Date(agora))
        val marca = "2|$filmes|$series|$ids"
        val cache = try { JSONObject(cacheArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < espera)) return cache
        try {
            val itens = ArrayList<List<JSONObject>>()
            val quais = daqui().filter { ids.isEmpty() || it.s.id in ids }
            val onde = onde(quais.flatMap { it.ids })
            val desde = dia.format(Date(agora - 540 * 86_400_000L))
            if (filmes) itens.add(noStreaming("movie", "discover/movie?language=pt-BR&region=BR&include_adult=false&sort_by=popularity.desc&primary_release_date.gte=$desde$onde", quais))
            if (series) itens.add(noStreaming("tv", "discover/tv?language=pt-BR&include_adult=false&sort_by=popularity.desc&air_date.gte=$desde$onde", quais))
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
    private fun noStreaming(tipo: String, caminho: String, quais: List<Achado>): List<JSONObject> = cada(achados(caminho, 20)) { x ->
        val br = pede("$tipo/${x.getInt("id")}/watch/providers").getJSONObject("results").optJSONObject("BR") ?: return@cada null
        val aqui = planos.flatMap { p -> br.optJSONArray(p).let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it).getInt("provider_id") } } }
        val nomes = JSONArray()
        quais.filter { q -> q.ids.any { it in aqui } }.take(3).forEach { nomes.put(JSONObject().put("nome", it.s.nome).put("logo", it.logo)) }
        if (nomes.length() == 0) null else item(tipo, x).put("onde", nomes)
    }
}
