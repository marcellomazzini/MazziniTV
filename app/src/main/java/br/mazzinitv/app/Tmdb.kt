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
    private val oficial = Oficial(ctx)
    private val imdb = Imdb(ctx)
    private val addon = Addon(ctx)
    private val chaveArq = File(ctx.filesDir, "tmdb.txt")
    private val cacheArq = File(ctx.filesDir, "tmdb.json")
    private val topArq = File(ctx.filesDir, "tops.json")
    private var espera = 0L
    private var esperaTop = 0L
    /** Datas do TMDB. Os pedidos rodam ao mesmo tempo, e o SimpleDateFormat não aceita isso sozinho. */
    private val dia = object { private val f = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        @Synchronized fun format(d: Date): String = f.format(d)
        @Synchronized fun parse(s: String): Date = f.parse(s)!! }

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

    /** A chave do Top 10 oficial. Trocar refaz as listas. */
    fun salvaOficial(c: String): String? = oficial.salva(c).also { if (it == null) { esperaTop = 0; espera = 0; achadosEm = 0 } }
    fun comOficial(o: JSONObject): JSONObject = o.put("oficial", oficial.tem()).put("oficialErro", oficial.erro).put("addon", addon.tem()).put("addonEst", addon.estado())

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
        Servico("looke", "Looke", "^looke"), Servico("claro", "Claro TV+", "^claro"))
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
            // Fica quem tem título para mostrar: pelo TMDB ou pelo Top 10 oficial. Quem não tem em nenhum dos dois sai do painel e da TV.
            val certo = oficial.tem() && oficial.temTop(s.id)
            if (b.isEmpty()) (if (certo) Achado(s, emptyList(), "") else null)
            else b.map { it.getInt("provider_id") }.let { ids -> if (certo || temTitulo(ids)) Achado(s, ids, "https://image.tmdb.org/t/p/w92" + b[0].optString("logo_path")) else null }
        }
        achadosEm = agora
        return listaAchada
    }

    /** Se há algum título atual no catálogo. Na dúvida (sem resposta), o streaming fica. */
    private fun temTitulo(ids: List<Int>): Boolean = try { atuais("movie", ids, 1460, 1).isNotEmpty() || atuais("tv", ids, 365, 1).isNotEmpty() } catch (e: Exception) { true }

    /** Os escolhidos no painel. Se todos os escolhidos saíram do ar, valem todos. */
    private fun quais(ids: List<String>): List<Achado> { val d = daqui(); return d.filter { it.s.id in ids }.ifEmpty { d } }

    /** Todos, na ordem. "tem": há lista dele em alguma das fontes. */
    fun servicos(): JSONArray {
        val a = daqui(); val o = JSONArray()
        for (s in todos) { val x = a.firstOrNull { it.s === s }; o.put(JSONObject().put("id", s.id).put("nome", s.nome).put("logo", x?.logo ?: "").put("tem", x != null)) }
        return o
    }

    private fun escolhidos(f: JSONObject): List<String> { val a = f.optJSONArray("servicos") ?: JSONArray(); return (0 until a.length()).map { a.optString(it) }.filter { id -> todos.any { it.id == id } }.sorted() }
    /** Por assinatura ou de graça (Pluto TV e Netmovies vivem de anúncios); aluguel e compra ficam de fora. */
    private val planos = listOf("flatrate", "free", "ads")
    private fun onde(ids: List<Int>) = "&watch_region=BR&with_watch_monetization_types=" + planos.joinToString("%7C") + "&with_watch_providers=" + ids.joinToString("%7C")

    /** Posição de cada título no "em alta hoje" do TMDB (o que as pessoas estão procurando no dia, no mundo todo). */
    private fun emAlta(t: String): Map<Int, Int> {
        val m = LinkedHashMap<Int, Int>()
        cada((1..5).map { JSONObject().put("p", it) }) { pede("trending/$t/day?language=pt-BR&page=${it.getInt("p")}") }.forEach { r ->
            val a = r.getJSONArray("results"); for (i in 0 until a.length()) a.getJSONObject(i).getInt("id").let { if (it !in m) m[it] = m.size }
        }
        return m
    }

    /**
     * O que é atual em um streaming: filmes lançados e séries com episódio novo nos últimos [dias], do mais popular para o menos.
     * Sem o corte por data, a popularidade geral do TMDB enche a lista de clássicos.
     */
    private fun atuais(t: String, ids: List<Int>, dias: Int, paginas: Int): List<JSONObject> {
        val agora = System.currentTimeMillis(); val campo = if (t == "tv") "air_date" else "primary_release_date"
        // 10763 e 10767: telejornal e programa de entrevistas.
        val u = "discover/$t?language=pt-BR&include_adult=false&sort_by=popularity.desc&$campo.gte=${dia.format(Date(agora - dias * 86_400_000L))}&$campo.lte=${dia.format(Date(agora))}" +
            (if (t == "tv") "&without_genres=10763%7C10767" else "") + onde(ids)
        val l = ArrayList<JSONObject>()
        for (p in 1..paginas) { val r = pede("$u&page=$p"); val a = r.getJSONArray("results"); for (i in 0 until a.length()) l.add(a.getJSONObject(i)); if (p >= r.optInt("total_pages", 1)) break }
        return l.filter { !it.isNull("poster_path") }
    }

    /**
     * Os 10 de cada streaming do Brasil. Com a chave do Top 10 oficial, a lista do próprio serviço. Sem ela, ou onde ele não tem, os em alta hoje: primeiro os atuais que estão no "em alta hoje" do TMDB, na ordem de lá,
     * depois os lançamentos mais populares. Não é a lista oficial de cada serviço, que eles não oferecem para outros apps.
     */
    fun tops(f: JSONObject): JSONObject = synchronized(topArq) {
        val vazio = JSONObject().put("tem", tem()).put("filas", JSONArray())
        if (!tem() || !f.optBoolean("on", true)) return vazio
        val tipos = listOf("filmes" to "movie", "series" to "tv").filter { f.optBoolean(it.first, true) }.map { it.second }
        val ids = escolhidos(f)
        val agora = System.currentTimeMillis(); val hoje = dia.format(Date(agora)); val marca = "5|${oficial.tem()}|${addon.marca}|$tipos|$ids"
        val cache = try { JSONObject(topArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < esperaTop)) return cache
        try {
            val quais = quais(ids)
            val filas = JSONArray(); val alta = tipos.associateWith { emAlta(it) }; val novo = dia.format(Date(agora - 3 * 365 * 86_400_000L))
            // O addon vem antes de tudo: o que ele traz não é pedido às outras fontes.
            val (dele, soltas) = doAddon(tipos, ids)
            val outras = cada(quais.flatMap { q -> tipos.map { t -> JSONObject().put("s", q.s.id).put("t", t) } }.filter { y -> dele.none { it.getString("s") == y.getString("s") && (it.getString("tipo") == y.getString("t") || it.getString("tipo").isEmpty()) } }) { x ->
                val q = quais.first { it.s.id == x.getString("s") }; val t = x.getString("t")
                // Primeiro o Top 10 do próprio serviço, na ordem dele. Sem ele, o que está em alta no TMDB.
                val certos = oficial.top(q.s.id, t)
                if (certos.isNotEmpty()) {
                    val a = JSONArray()
                    certos.forEach { id -> try { val y = pede("$id?language=pt-BR"); if (!y.isNull("poster_path")) a.put(cartaz(t, y)) } catch (e: Exception) { } }
                    if (a.length() > 0) return@cada JSONObject().put("id", q.s.id).put("nome", q.s.nome).put("logo", q.logo).put("tipo", t).put("oficial", true).put("itens", a)
                }
                if (q.ids.isEmpty()) return@cada null
                val pos = alta[t] ?: emptyMap()
                fun ordem(l: List<JSONObject>) = l.sortedBy { y -> pos[y.getInt("id")] ?: if (t != "tv" || y.optString("first_air_date") >= novo) 1000 else 2000 }
                var l = ordem(atuais(t, q.ids, if (t == "tv") 60 else 540, 3))
                if (l.size < 10) l = l + ordem(atuais(t, q.ids, if (t == "tv") 365 else 1460, 1))
                val itens = JSONArray()
                l.distinctBy { it.getInt("id") }.take(10).forEach { itens.put(cartaz(t, it)) }
                if (itens.length() == 0) null else JSONObject().put("id", q.s.id).put("nome", q.s.nome).put("logo", q.logo).put("tipo", t).put("itens", itens)
            }
            // Cada streaming no seu lugar; as listas que não são de um streaming vão no fim, na ordem do addon.
            for (z in todos) { dele.filter { it.getString("s") == z.id }.forEach { filas.put(it) }; outras.filter { it.getString("id") == z.id }.forEach { filas.put(it) } }
            soltas.forEach { filas.put(it) }
            if (filas.length() == 0) throw Exception()
            val o = JSONObject().put("tem", true).put("marca", marca).put("dia", hoje).put("ate", agora + 3 * 3600_000L).put("filas", filas)
            topArq.writeText(o.toString())
            return o
        } catch (e: Throwable) {
            esperaTop = agora + 5 * 60_000L
            return if (serve) cache else vazio.put("erro", motivo(e))
        }
    }

    /** O plano de fundo: lançamentos dos streamings e títulos recentes do gosto da pessoa, na mistura escolhida no painel. */
    /** De qual streaming é a lista, pelo nome: "Netflix Brasil", "TOP 10 HBO Max (BR)". */
    private val porNome = listOf("netflix" to "netflix", "prime" to "prime ?video|amazon", "disney" to "disney", "apple" to "apple ?tv", "hbo" to "hbo|\\bmax\\b", "paramount" to "paramount", "globoplay" to "globo ?play",
        "telecine" to "telecine", "pluto" to "pluto", "netmovies" to "net ?movies", "looke" to "looke", "claro" to "claro").map { it.first to Regex(it.second, RegexOption.IGNORE_CASE) }
    private val doImdb = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()

    /** O título do addon no TMDB, em português. Os addons usam o número do IMDb, o do TMDB ou um próprio; neste caso, vale o nome. */
    private fun noTmdb(x: Addon.Titulo): JSONObject? {
        val k = "${x.tipo}|${x.id}"; doImdb[k]?.let { return it }
        val tt = Regex("tt\\d{5,}").find(x.id)?.value; val n = Regex("tmdb:(?:movie:|tv:|series:)?(\\d+)").find(x.id)?.groupValues?.get(1)
        var t = x.tipo; var y: JSONObject? = null
        if (tt != null) { val f = pede("find/$tt?external_source=imdb_id&language=pt-BR")
            for (q in if (t == "tv") listOf("tv", "movie") else listOf("movie", "tv")) if (y == null) f.optJSONArray("${q}_results")?.optJSONObject(0)?.let { y = it; t = q } }
        else if (n != null && t.isNotEmpty()) y = pede("$t/$n?language=pt-BR")
        else if (x.nome.isNotEmpty()) { if (t.isEmpty()) t = "movie"; val a = "search/$t?language=pt-BR&query=" + java.net.URLEncoder.encode(x.nome, "UTF-8") + (if (x.ano.isEmpty()) "" else "&${if (t == "tv") "first_air_date_year" else "year"}=${x.ano}")
            y = pede(a).optJSONArray("results")?.optJSONObject(0) }
        val z = y ?: return null
        if (z.isNull("poster_path") || z.optString("poster_path").isEmpty()) return null
        if (doImdb.size > 1500) doImdb.clear()
        return cartaz(t, z).put("tipo", t).also { doImdb[k] = it }
    }

    /** As fileiras do addon: as de um streaming conhecido e as outras. */
    private fun doAddon(tipos: List<String>, ids: List<String>): Pair<List<JSONObject>, List<JSONObject>> {
        val l = addon.listas().filter { it.tipo.isEmpty() || it.tipo in tipos }; if (l.isEmpty()) return emptyList<JSONObject>() to emptyList()
        val logos = daqui().associate { it.s.id to it.logo }; val dele = ArrayList<JSONObject>(); val soltas = ArrayList<JSONObject>()
        l.forEachIndexed { n, x ->
            val s = porNome.firstOrNull { it.second.containsMatchIn(x.nome) }?.let { p -> todos.first { it.id == p.first } }
            if (s != null && ids.isNotEmpty() && s.id !in ids) return@forEachIndexed
            // Só é Top 10 a lista de um streaming, ou a que diz isso no nome.
            val top = x.top && s != null || Regex("\\btop ?10\\b", RegexOption.IGNORE_CASE).containsMatchIn(x.nome)
            val itens = cada(x.itens.take(if (top) 10 else 20).map { JSONObject().put("i", x.itens.indexOf(it)) }) { o -> noTmdb(x.itens[o.getInt("i")])?.let { JSONObject(it.toString()).put("n", o.getInt("i") + 1) } }.filter { it.getString("tipo") in tipos }.distinctBy { it.getString("tipo") + it.getInt("id") }
            if (itens.isEmpty()) return@forEachIndexed
            val f = JSONObject().put("id", "ad$n").put("s", s?.id ?: "").put("nome", s?.nome ?: x.nome).put("logo", s?.let { logos[it.id] } ?: "").put("tipo", x.tipo).put("oficial", top).put("addon", true).put("itens", JSONArray(itens))
            (if (s != null) dele else soltas).add(f)
        }
        return dele to soltas
    }

    fun salvaAddon(c: String): String? = addon.salva(c).also { if (it == null) esperaTop = 0 }

    @Synchronized fun lista(f: JSONObject, gosto: Gosto = Gosto(JSONObject(), JSONArray(), emptyList())): JSONObject {
        if (!tem()) return JSONObject().put("tem", false).put("itens", JSONArray())
        val tipos = listOf("filmes" to "movie", "series" to "tv").filter { f.optBoolean(it.first, true) }.map { it.second }
        val ids = escolhidos(f)
        val agora = System.currentTimeMillis(); val hoje = dia.format(Date(agora))
        val base = "6|${oficial.tem()}|$tipos|$ids"; val marca = "$base|${gosto.marca}"
        val cache = try { JSONObject(cacheArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < espera)) return cache
        try {
            val quais = quais(ids)
            gosto.longe = gosto.fora.take(8).flatMap { x -> parecidos(x.optString("tipo"), x.optInt("id")).map { x.optString("tipo") + it.getInt("id") } }.toSet()
            val voce = if (gosto.mistura == "novos") emptyList() else paraVoce(tipos, quais, gosto)
            // Um filme, uma série, e assim por diante.
            fun novos(dias: Int) = alterna(tipos.map { t ->
                val l = (if (dias == 30) chegaram(t, quais) else emptyList()) +
                    noStreaming(t, novosTmdb(t, quais.filter { dias != 30 || !oficial.cobre(it.s.id) }, dias).filter { gosto.aceita(t, it) }.sortedByDescending { gosto.nota(t, it) + frescor(t, it) }.take(30), quais)
                l.filter { gosto.aceita(t, it) }.distinctBy { it.getInt("id") }.sortedByDescending { gosto.nota(t, it) + frescor(t, it) }.take(20)
                    .onEach { x -> x.put("m", (if (x.optBoolean("nt")) "Nova temporada" else "Lançamento") + (gosto.querido(t, x)?.let { " em " + it.nome } ?: "")) }
            })
            // Os lançamentos ficam de fora só se a pessoa quis só o gosto dela e há o que mostrar.
            var l = if (gosto.mistura == "voce" && voce.isNotEmpty()) emptyList() else novos(30)
            if (l.isEmpty() && voce.isEmpty()) l = novos(90)
            val jaTem = voce.map { Gosto.chave(it) }.toSet(); l = l.filter { Gosto.chave(it) !in jaTem }
            if (voce.size >= 8) l = l.take(voce.size)
            val out = JSONArray(); alterna(listOf(voce, l)).forEach { out.put(it) }
            val o = JSONObject().put("tem", true).put("base", base).put("marca", marca).put("dia", hoje).put("ate", agora + 6 * 3600_000L).put("itens", out)
            cacheArq.writeText(o.toString())
            return o
        } catch (e: Throwable) {
            espera = agora + 5 * 60_000L
            // Mudou só o gosto e a internet falhou: vale a última lista.
            return if (serve || cache.optString("base") == base) cache else JSONObject().put("tem", true).put("itens", JSONArray()).put("erro", motivo(e))
        }
    }

    private fun alterna(l: List<List<JSONObject>>): List<JSONObject> = (0 until (l.maxOfOrNull { it.size } ?: 0)).flatMap { i -> l.mapNotNull { it.getOrNull(i) } }

    private val vistos = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<JSONObject>>>()
    /** Os parecidos com um título, segundo o TMDB. Guardados por um dia. */
    private fun parecidos(t: String, id: Int): List<JSONObject> {
        if (t != "movie" && t != "tv" || id <= 0) return emptyList()
        val agora = System.currentTimeMillis(); vistos["$t$id"]?.let { if (agora - it.first < 86_400_000L) return it.second }
        val l = try { achados("$t/$id/recommendations?language=pt-BR") } catch (e: Falha) { if (e.code == 404) emptyList() else throw e }
        if (vistos.size > 80) vistos.clear()
        vistos["$t$id"] = agora to l
        return l
    }

    private val doNuvio = java.util.concurrent.ConcurrentHashMap<String, JSONObject>()
    /** O título do Nuvio no TMDB. Ele usa o número do IMDb (tt123) ou o do próprio TMDB (tmdb:123). */
    private fun doNuvio(x: JSONObject): JSONObject? {
        val c = x.optString("cid"); val serie = x.optString("ctipo").let { it == "series" || it == "tv" } || x.optString("ep").isNotEmpty(); val t = if (serie) "tv" else "movie"
        doNuvio[c]?.let { return it }
        val n = Regex("^tmdb:(\\d+)").find(c)?.groupValues?.get(1)
        val tt = Regex("^tt\\d+").find(c)?.value
        val r = if (n != null) pede("$t/$n?language=pt-BR") else if (tt != null) pede("find/$tt?external_source=imdb_id&language=pt-BR").optJSONArray(if (serie) "tv_results" else "movie_results")?.optJSONObject(0) else null
        if (r == null || r.isNull("backdrop_path") || r.optString("backdrop_path").isEmpty()) return null
        return item(t, r).also { doNuvio[c] = it }
    }

    /** O que a pessoa parou no Nuvio, os parecidos com os favoritos e com o que ela está vendo, e os gêneros de que gosta. */
    private fun paraVoce(tipos: List<String>, quais: List<Achado>, gosto: Gosto): List<JSONObject> {
        val vendo = cada(gosto.vendo.take(5)) { x -> doNuvio(x)?.let { y -> JSONObject(y.toString()).put("cont", x.optString("link")).put("onde", JSONArray())
            .put("m", "Continue assistindo" + (if (x.optString("ep").isEmpty()) "" else if (x.optString("temp").isEmpty()) ": episódio ${x.optString("ep")}" else ": T${x.optString("temp")} E${x.optString("ep")}")) } }
            .filter { it.getString("tipo") in tipos && !gosto.recusado(it.getString("tipo"), it.getInt("id")) }.distinctBy { Gosto.chave(it) }
        // Cada favorito e cada título em andamento puxa os seus parecidos; quem é puxado por vários sobe.
        val origem = gosto.favs.filter { it.optString("tipo") in tipos }.take(8).map { Triple(it.optString("tipo"), it.optInt("id"), "Porque você favoritou ${it.optString("t")}") } +
            vendo.map { Triple(it.getString("tipo"), it.getInt("id"), "Porque você está vendo ${it.getString("t")}") }
        class Pista(val x: JSONObject, val t: String, val m: String, val de: Int, var pontos: Double)
        val pistas = LinkedHashMap<String, Pista>(); val jaVe = vendo.map { Gosto.chave(it) }.toSet()
        cada(origem.indices.map { JSONObject().put("i", it) }) { o -> val (t, id, _) = origem[o.getInt("i")]; o.put("r", JSONArray(parecidos(t, id))) }.forEach { o ->
            val i = o.getInt("i"); val (t, _, m) = origem[i]; val r = o.getJSONArray("r")
            for (k in 0 until r.length()) { val x = r.getJSONObject(k); val id = x.getInt("id")
                if (x.optInt("vote_count") < 10 || !recente(t, x, 365) || gosto.favorito(t, id) || "$t$id" in jaVe || !gosto.aceita(t, x)) continue
                val v = 2.0 / (1 + k / 8.0)
                pistas["$t$id"]?.let { it.pontos += v } ?: run { pistas["$t$id"] = Pista(x, t, m, i, v + gosto.nota(t, x) * .3) } }
        }
        val porOrigem = HashMap<Int, Int>()
        val fila = pistas.values.sortedByDescending { it.pontos }.filter { p -> (porOrigem[p.de] ?: 0).let { n -> porOrigem[p.de] = n + 1; n < 8 } }.take(36)
        val porFav = alterna(tipos.map { t -> val l = fila.filter { it.t == t }; noStreaming(t, l.map { it.x }, quais).onEach { y -> y.put("m", l.first { it.x.getInt("id") == y.getInt("id") }.m) } }).take(16)
        // De cada gênero querido, os bem avaliados que estão nos streamings; a página muda com o dia, para variar.
        val comIds = quais.filter { it.ids.isNotEmpty() }; val pag = (System.currentTimeMillis() / 86_400_000L % 4 + 1).toInt()
        val porGen = if (gosto.sim.isEmpty() || comIds.isEmpty()) emptyList() else alterna(tipos.map { t ->
            val pedidos = gosto.sim.filter { it.ids(t).isNotEmpty() }
            val r = cada(pedidos.map { JSONObject().put("k", it.id) }) { o -> val g = pedidos.first { it.id == o.getString("k") }
                val u = "discover/$t?language=pt-BR&include_adult=false&sort_by=popularity.desc&vote_average.gte=6&vote_count.gte=${if (t == "tv") 15 else 40}&${if (t == "tv") "first_air_date" else "primary_release_date"}.gte=${dia.format(Date(System.currentTimeMillis() - 365 * 86_400_000L))}&${if (t == "tv") "first_air_date" else "primary_release_date"}.lte=${dia.format(Date())}&with_genres=${g.ids(t).joinToString("%7C")}" +
                    (if (g.id == "anime") "&with_original_language=ja" else "") + onde(comIds.flatMap { it.ids })
                o.put("r", JSONArray(achados("$u&page=$pag").ifEmpty { if (pag > 1) achados("$u&page=1") else emptyList() })) }
            val l = alterna(r.map { o -> val g = pedidos.first { it.id == o.getString("k") }; val a = o.getJSONArray("r")
                (0 until a.length()).map { a.getJSONObject(it) }.filter { g.tem(t, it) && recente(t, it, 365) && gosto.aceita(t, it) && !gosto.favorito(t, it.getInt("id")) && "$t${it.getInt("id")}" !in jaVe }
                    .sortedByDescending { gosto.nota(t, it) }.map { it.put("m", "Do seu gosto: ${g.nome}") } }).distinctBy { it.getInt("id") }.take(16)
            noStreaming(t, l, quais).onEach { y -> y.put("m", l.first { it.getInt("id") == y.getInt("id") }.getString("m")) }
        }).take(16)
        return (vendo.take(3) + alterna(listOf(porFav, porGen))).distinctBy { Gosto.chave(it) }.take(24)
    }

    private fun achados(caminho: String): List<JSONObject> {
        val r = pede(caminho).getJSONArray("results")
        return (0 until r.length()).map { r.getJSONObject(it) }.filter { !it.isNull("backdrop_path") && it.optString("backdrop_path").isNotEmpty() }
    }

    /** O que entrou de verdade em cada streaming nos últimos 30 dias, deixando de fora filme antigo que só trocou de serviço. */
    private fun chegaram(t: String, quais: List<Achado>): List<JSONObject> {
        val ano = dia.format(Date()).take(4).toInt()
        val l = oficial.novos().filter { n -> n.id.startsWith("$t/") && n.ano >= ano - 1 && quais.any { it.s.id in n.onde } }.take(60)
        return cada(l.map { JSONObject().put("k", it.id) }) { x ->
            val n = l.first { it.id == x.getString("k") }; val y = pede("${n.id}?language=pt-BR")
            if (y.isNull("backdrop_path") || y.optString("backdrop_path").isEmpty()) return@cada null
            // "Novo no catálogo" não basta: o filme tem de ser recente, e a série, estreia ou temporada nova.
            if (!recente(t, y, if (t == "tv") 365 else 540)) { if (t != "tv" || !temporadaNova(y)) return@cada null; y.put("nt", true) }
            val o = JSONArray(); quais.filter { it.s.id in n.onde }.take(3).forEach { o.put(JSONObject().put("nome", it.s.nome).put("logo", it.logo)) }
            item(t, y).put("onde", o)
        }
    }

    private fun estreia(t: String, x: JSONObject) = x.optString(if (t == "tv") "first_air_date" else "release_date")
    /** Há quantos dias estreou; sem data, conta como antigo. */
    private fun idade(t: String, x: JSONObject): Long = try { (System.currentTimeMillis() - dia.parse(x.optString("em").ifEmpty { estreia(t, x) }).time) / 86_400_000L } catch (e: Exception) { 99999L }
    private fun recente(t: String, x: JSONObject, dias: Int) = idade(t, x) <= dias
    /** Os mais novos aparecem antes. */
    private fun frescor(t: String, x: JSONObject) = if (x.optBoolean("nt")) 1.5 else (3 * (1 - idade(t, x) / 180.0)).coerceIn(0.0, 3.0)
    /** Se alguma temporada estreou nos últimos 45 dias (o detalhe da série traz a data de cada uma). */
    private fun temporadaNova(y: JSONObject): Boolean { val a = y.optJSONArray("seasons") ?: return false; val agora = System.currentTimeMillis()
        val de = dia.format(Date(agora - 45 * 86_400_000L)); val ate = dia.format(Date(agora))
        return (0 until a.length()).map { a.getJSONObject(it) }.any { it.optInt("season_number") > 0 && it.optString("air_date") in de..ate } }

    /** O mesmo pelo TMDB, que não sabe a data em que o título entrou no streaming: vale o lançamento digital no Brasil, a estreia ou o episódio novo. */
    private fun novosTmdb(t: String, lista: List<Achado>, dias: Int): List<JSONObject> {
        val quais = lista.filter { it.ids.isNotEmpty() }
        if (quais.isEmpty()) return emptyList()
        val agora = System.currentTimeMillis(); val de = dia.format(Date(agora - dias * 86_400_000L)); val ate = dia.format(Date(agora)); val onde = onde(quais.flatMap { it.ids })
        val b = "language=pt-BR&include_adult=false&sort_by=popularity.desc$onde"
        // Fora: telejornal, reality, novela e programa de entrevistas, que têm episódio todo dia.
        if (t == "tv") {
            val fora = "&without_genres=10763%7C10764%7C10766%7C10767"; val desde = dia.format(Date(agora - maxOf(dias, 120) * 86_400_000L))
            val estreias = achados("discover/tv?$b&first_air_date.gte=$desde&first_air_date.lte=$ate$fora").filter { recente(t, it, 200) }
            // Ter episódio novo não faz de uma série antiga um lançamento: dela só entra a temporada que acabou de estrear.
            val noAr = achados("discover/tv?$b&air_date.gte=$de&air_date.lte=$ate$fora").filter { x -> estreias.none { it.getInt("id") == x.getInt("id") } }
            val voltaram = cada(noAr) { x -> if (recente(t, x, 365) || temporadaNova(pede("tv/${x.getInt("id")}?language=pt-BR"))) x.put("nt", true) else null }
            return (estreias + voltaram).sortedByDescending { it.optDouble("popularity", 0.0) }
        }
        // O filme chega ao streaming alguns meses depois do cinema, e o TMDB não diz em que dia: vale a estreia nos últimos seis meses.
        // No lançamento digital, fora os antigos que só foram relançados.
        val desde = dia.format(Date(agora - maxOf(dias, 180) * 86_400_000L))
        val l = achados("discover/movie?$b&region=BR&with_release_type=4&release_date.gte=$de&release_date.lte=$ate&primary_release_date.gte=${dia.format(Date(agora - 540 * 86_400_000L))}").filter { recente(t, it, 540) } + achados("discover/movie?$b&primary_release_date.gte=$desde&primary_release_date.lte=$ate").filter { recente(t, it, 200) }
        return l.distinctBy { it.getInt("id") }.sortedByDescending { it.optDouble("popularity", 0.0) }
    }

    /** Detalhe de cada título, de quatro em quatro, sem perder a ordem. Um que falhe só fica de fora. */
    private fun cada(l: List<JSONObject>, f: (JSONObject) -> JSONObject?): List<JSONObject> {
        val out = arrayOfNulls<JSONObject>(l.size); val vez = java.util.concurrent.atomic.AtomicInteger()
        (1..4).map { Thread { while (true) { val i = vez.getAndIncrement(); if (i >= l.size) break; try { out[i] = f(l[i]) } catch (e: Throwable) { } } }.apply { start() } }.forEach { it.join() }
        return out.filterNotNull()
    }

    /** O TMDB deixa alguns gêneros de série em inglês. */
    private val generos = mapOf("Action & Adventure" to "Ação e aventura", "Sci-Fi & Fantasy" to "Ficção científica e fantasia", "War & Politics" to "Guerra e política",
        "Kids" to "Infantil", "News" to "Notícias", "Reality" to "Reality show", "Soap" to "Novela", "Talk" to "Entrevistas")

    // Séries e filmes de outros países muitas vezes só têm trailer na língua deles.
    private val LINGUAS = "pt,en,null,es,ko,ja,fr,de,it,hi,tr,zh,pl,sv,da,no,nl,th"
    /** Trailers do YouTube: em português antes, depois em inglês; trailer antes de teaser, oficial antes dos outros. */
    private fun trailers(x: JSONObject?): List<JSONObject> {
        val a = x?.optJSONArray("results") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optString("site") == "YouTube" && it.optString("type") in listOf("Trailer", "Teaser") && Regex("[\\w-]{11}").matches(it.optString("key")) }
            .sortedBy { (when (it.optString("iso_639_1")) { "pt" -> 0; "en" -> 4; else -> 8 }) + (if (it.optString("type") == "Trailer") 0 else 2) + (if (it.optBoolean("official")) 0 else 1) }.take(4)
    }

    /** Página de detalhes de um título, em português, com onde assistir no Brasil. */
    fun detalhe(tipo: String, id: Int): JSONObject {
        val t = if (tipo == "tv") "tv" else "movie"
        if (!tem()) return JSONObject().put("erro", "Cadastre a chave do TMDB no painel do celular.")
        try {
            val x = pede("$t/$id?language=pt-BR&append_to_response=watch/providers,translations,videos,external_ids&include_video_language=$LINGUAS")
            fun lista(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it) }
            var texto = if (x.isNull("overview")) "" else x.optString("overview").trim()
            // Sem sinopse do Brasil, a de Portugal.
            if (texto.isEmpty()) texto = lista(x.optJSONObject("translations")?.optJSONArray("translations")).filter { it.optString("iso_639_1") == "pt" }
                .map { it.optJSONObject("data")?.optString("overview")?.trim() ?: "" }.firstOrNull { it.isNotEmpty() } ?: ""
            val br = x.optJSONObject("watch/providers")?.optJSONObject("results")?.optJSONObject("BR")
            fun onde(p: List<String>): JSONArray {
                val o = JSONArray(); val vistos = HashSet<String>()
                val l = p.flatMap { lista(br?.optJSONArray(it)) }
                // Os do Mazzini TV primeiro, com o nome certo; o resto como o TMDB escreve. O mesmo catálogo vendido por outro app não repete.
                val meus = l.mapNotNull { y -> val n = y.optString("provider_name").trim(); todos.firstOrNull { it.busca.containsMatchIn(n) }?.let { s -> Triple(todos.indexOf(s), s.nome, y) } }.sortedBy { it.first }
                val outros = l.filter { y -> val n = y.optString("provider_name").trim(); !n.contains("Channel", true) && todos.none { it.busca.containsMatchIn(n) } }.map { Triple(99, it.optString("provider_name").trim(), it) }
                (meus + outros).forEach { (_, n, y) -> if (vistos.add(n) && o.length() < 6) o.put(JSONObject().put("nome", n).put("logo", "https://image.tmdb.org/t/p/w92" + y.optString("logo_path"))) }
                return o
            }
            // A nota do IMDb; enquanto ela não chega, a do TMDB, com o nome certo.
            val tt = x.optJSONObject("external_ids")?.optString("imdb_id") ?: ""; val im = if (tt.startsWith("tt")) imdb.nota(tt) else null
            val nota = im ?: if (x.optInt("vote_count") >= 20) x.optDouble("vote_average", 0.0) else 0.0
            var tr = trailers(x.optJSONObject("videos"))
            // Nas séries, o TMDB costuma guardar o trailer na temporada: a mais nova, e depois a primeira.
            if (tr.isEmpty() && t == "tv") for (n in listOf(x.optInt("number_of_seasons"), 1).filter { it > 0 }.distinct()) {
                tr = try { trailers(pede("tv/$id/season/$n/videos?language=pt-BR&include_video_language=$LINGUAS")) } catch (e: Exception) { emptyList() }
                if (tr.isNotEmpty()) break
            }
            return JSONObject().put("nota", Math.round(nota * 10) / 10.0).put("notaDe", if (im != null) "IMDb" else "TMDB").put("trailers", JSONArray(tr.map { JSONObject().put("v", it.optString("key")).put("pt", it.optString("iso_639_1") == "pt") }))
                .put("t", x.optString(if (t == "tv") "name" else "title")).put("ano", x.optString(if (t == "tv") "first_air_date" else "release_date").take(4))
                .put("generos", JSONArray(lista(x.optJSONArray("genres")).map { g -> g.optString("name").let { generos[it] ?: it } }.take(4)))
                .put("texto", texto.lines().first().trim()).put("capa", if (x.isNull("poster_path")) "" else "https://image.tmdb.org/t/p/w500" + x.optString("poster_path")).put("onde", onde(planos)).put("compra", onde(listOf("rent", "buy")))
        } catch (e: Throwable) { return JSONObject().put("erro", motivo(e)) }
    }

    private fun cartaz(t: String, y: JSONObject) = JSONObject().put("id", y.getInt("id")).put("t", y.optString(if (t == "tv") "name" else "title"))
        .put("img", "https://image.tmdb.org/t/p/w342" + y.getString("poster_path")).put("l", "https://www.themoviedb.org/$t/${y.getInt("id")}?language=pt-BR")

    private fun item(tipo: String, x: JSONObject) = JSONObject().put("id", x.getInt("id")).put("tipo", tipo).put("p", x.optDouble("popularity", 0.0))
        .put("g", JSONArray(Gosto.generosDe(x))).put("lg", x.optString("original_language")).put("em", estreia(tipo, x)).put("nt", x.optBoolean("nt"))
        .put("t", x.optString(if (tipo == "tv") "name" else "title"))
        .put("img", "https://image.tmdb.org/t/p/w1280" + x.getString("backdrop_path"))
        .put("capa", if (x.isNull("poster_path")) "" else "https://image.tmdb.org/t/p/w342" + x.optString("poster_path"))
        .put("l", "https://www.themoviedb.org/$tipo/${x.getInt("id")}?language=pt-BR")

    /** Títulos que estão agora em streaming por assinatura no Brasil, com o nome de cada serviço. */
    private fun noStreaming(tipo: String, lista: List<JSONObject>, quais: List<Achado>): List<JSONObject> = cada(lista) { x ->
        val br = pede("$tipo/${x.getInt("id")}/watch/providers").getJSONObject("results").optJSONObject("BR") ?: return@cada null
        val aqui = planos.flatMap { p -> br.optJSONArray(p).let { a -> (0 until (a?.length() ?: 0)).map { a!!.getJSONObject(it).getInt("provider_id") } } }
        val nomes = JSONArray()
        quais.filter { q -> q.ids.any { it in aqui } }.take(3).forEach { nomes.put(JSONObject().put("nome", it.s.nome).put("logo", it.logo)) }
        if (nomes.length() == 0) null else item(tipo, x).put("onde", nomes)
    }
}
