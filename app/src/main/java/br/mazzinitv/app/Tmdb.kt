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

    /** A chave do Top 10 oficial. Trocar refaz as listas. */
    fun salvaOficial(c: String): String? = oficial.salva(c).also { if (it == null) { esperaTop = 0; espera = 0; achadosEm = 0 } }
    fun comOficial(o: JSONObject): JSONObject = o.put("oficial", oficial.tem()).put("oficialErro", oficial.erro)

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
        val agora = System.currentTimeMillis(); val hoje = dia.format(Date(agora)); val marca = "4|${oficial.tem()}|$tipos|$ids"
        val cache = try { JSONObject(topArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < esperaTop)) return cache
        try {
            val quais = quais(ids)
            val filas = JSONArray(); val alta = tipos.associateWith { emAlta(it) }; val novo = dia.format(Date(agora - 3 * 365 * 86_400_000L))
            cada(quais.flatMap { q -> tipos.map { t -> JSONObject().put("s", q.s.id).put("t", t) } }) { x ->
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
        val marca = "4|${oficial.tem()}|$filmes|$series|$ids"
        val cache = try { JSONObject(cacheArq.readText()) } catch (e: Exception) { JSONObject() }
        val serve = cache.optString("marca") == marca
        if (serve && (agora < cache.optLong("ate") && cache.optString("dia") == hoje || agora < espera)) return cache
        try {
            val itens = ArrayList<List<JSONObject>>()
            val quais = quais(ids)
            for (t in listOf("movie", "tv")) if (if (t == "tv") series else filmes) {
                val l = chegaram(t, quais) + noStreaming(t, novosTmdb(t, quais.filter { !oficial.cobre(it.s.id) }, 30), quais)
                itens.add(l.distinctBy { it.getInt("id") }.sortedByDescending { it.optDouble("p", 0.0) }.take(20))
            }
            // Só se não houver nada em 30 dias, para a tela não ficar vazia.
            if (itens.all { it.isEmpty() }) for (t in listOf("movie", "tv")) if (if (t == "tv") series else filmes) itens.add(noStreaming(t, novosTmdb(t, quais, 90), quais))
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
            val o = JSONArray(); quais.filter { it.s.id in n.onde }.take(3).forEach { o.put(JSONObject().put("nome", it.s.nome).put("logo", it.logo)) }
            item(t, y).put("onde", o)
        }
    }

    /** O mesmo pelo TMDB, que não sabe a data em que o título entrou no streaming: vale o lançamento digital no Brasil, a estreia ou o episódio novo. */
    private fun novosTmdb(t: String, lista: List<Achado>, dias: Int): List<JSONObject> {
        val quais = lista.filter { it.ids.isNotEmpty() }
        if (quais.isEmpty()) return emptyList()
        val agora = System.currentTimeMillis(); val de = dia.format(Date(agora - dias * 86_400_000L)); val ate = dia.format(Date(agora)); val onde = onde(quais.flatMap { it.ids })
        val b = "language=pt-BR&include_adult=false&sort_by=popularity.desc$onde"
        // Fora: telejornal, reality, novela e programa de entrevistas, que têm episódio todo dia.
        val l = if (t == "tv") achados("discover/tv?$b&air_date.gte=$de&air_date.lte=$ate&without_genres=10763%7C10764%7C10766%7C10767")
            else achados("discover/movie?$b&region=BR&with_release_type=4&release_date.gte=$de&release_date.lte=$ate") + achados("discover/movie?$b&primary_release_date.gte=$de&primary_release_date.lte=$ate")
        return l.distinctBy { it.getInt("id") }.sortedByDescending { it.optDouble("popularity", 0.0) }.take(20)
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

    /** Página de detalhes de um título, em português, com onde assistir no Brasil. */
    fun detalhe(tipo: String, id: Int): JSONObject {
        val t = if (tipo == "tv") "tv" else "movie"
        if (!tem()) return JSONObject().put("erro", "Cadastre a chave do TMDB no painel do celular.")
        try {
            val x = pede("$t/$id?language=pt-BR&append_to_response=watch/providers,translations")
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
            return JSONObject().put("t", x.optString(if (t == "tv") "name" else "title")).put("ano", x.optString(if (t == "tv") "first_air_date" else "release_date").take(4))
                .put("generos", JSONArray(lista(x.optJSONArray("genres")).map { g -> g.optString("name").let { generos[it] ?: it } }.take(4)))
                .put("texto", texto.lines().first().trim()).put("capa", if (x.isNull("poster_path")) "" else "https://image.tmdb.org/t/p/w500" + x.optString("poster_path")).put("onde", onde(planos)).put("compra", onde(listOf("rent", "buy")))
        } catch (e: Throwable) { return JSONObject().put("erro", motivo(e)) }
    }

    private fun cartaz(t: String, y: JSONObject) = JSONObject().put("id", y.getInt("id")).put("t", y.optString(if (t == "tv") "name" else "title"))
        .put("img", "https://image.tmdb.org/t/p/w342" + y.getString("poster_path")).put("l", "https://www.themoviedb.org/$t/${y.getInt("id")}?language=pt-BR")

    private fun item(tipo: String, x: JSONObject) = JSONObject().put("id", x.getInt("id")).put("tipo", tipo).put("p", x.optDouble("popularity", 0.0))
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
