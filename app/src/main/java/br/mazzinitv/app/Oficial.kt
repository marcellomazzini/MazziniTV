package br.mazzinitv.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Top 10 definido por cada streaming e o que entrou neles nos últimos 30 dias, no Brasil.
 * Fonte: Streaming Availability API, da Movie of the Night. A chave é da pessoa, colada no painel, e fica só nesta TV.
 * O plano grátis tem 1.000 consultas por mês: cada lista é pedida uma vez por dia e guardada.
 */
class Oficial(ctx: Context) {
    private val chaveArq = File(ctx.filesDir, "oficial.txt")
    private val arq = File(ctx.filesDir, "oficial.json")
    private var dados = try { JSONObject(arq.readText()) } catch (e: Exception) { JSONObject() }
    private var espera = 0L
    @Volatile var erro = ""; private set

    /** O nome de cada streaming lá. Só os cinco primeiros têm Top 10. */
    private val nomes = linkedMapOf("netflix" to "netflix", "prime" to "prime", "disney" to "disney", "hbo" to "hbo", "apple" to "apple", "paramount" to "paramount", "pluto" to "plutotv")
    private val comTop = setOf("netflix", "prime", "disney", "hbo", "apple")

    class Falha(val code: Int) : Exception()
    class Novo(val id: String, val quando: Long, val onde: Set<String>, val ano: Int)

    private fun chave() = try { chaveArq.readText().trim() } catch (e: Exception) { "" }
    fun tem() = chave().isNotEmpty()
    /** Se as novidades deste streaming vêm daqui. Parado há mais de três dias (site fora do ar, chave vencida), deixa de cobrir e o TMDB assume. */
    @Synchronized fun cobre(id: String) = tem() && id in nomes && System.currentTimeMillis() - (dados.optJSONObject("novos")?.optLong("em") ?: 0L) in 0..3 * 86_400_000L
    fun temTop(id: String) = id in comTop

    private fun pede(caminho: String, c: String = chave()): String {
        val h = URL("https://api.movieofthenight.com/v4/$caminho").openConnection() as HttpURLConnection
        h.connectTimeout = 10000; h.readTimeout = 20000
        h.setRequestProperty("Accept", "application/json"); h.setRequestProperty("X-API-Key", c)
        try {
            if (h.responseCode !in 200..299) throw Falha(h.responseCode)
            return h.inputStream.bufferedReader().use { it.readText() }
        } finally { h.disconnect() }
    }

    private fun motivo(e: Throwable) = when {
        e is Falha && (e.code == 401 || e.code == 403) -> "A chave do Top 10 oficial foi recusada. Copie de novo."
        e is Falha && e.code == 429 -> "As consultas grátis do Top 10 oficial acabaram por agora."
        e is Falha -> "O serviço do Top 10 oficial respondeu com erro (código ${e.code})."
        e is java.net.UnknownHostException -> "A TV está sem internet."
        else -> "Não foi possível falar com o serviço do Top 10 oficial agora."
    }

    @Synchronized fun salva(c: String): String? {
        val x = c.trim()
        if (x.isEmpty()) { chaveArq.delete(); arq.delete(); dados = JSONObject(); erro = ""; return null }
        if (!Regex("[A-Za-z0-9._-]{16,400}").matches(x)) return "Cole a chave inteira."
        try { pede("countries/br", x) } catch (e: Throwable) { return motivo(e) }
        chaveArq.writeText(x); espera = 0; erro = ""
        return null
    }

    private fun guarda() { try { arq.writeText(dados.toString()) } catch (e: Exception) { } }

    private fun falhou(e: Throwable, agora: Long) {
        erro = motivo(e)
        espera = agora + (if (e is Falha) 6 * 3600_000L else 10 * 60_000L)
    }

    /** Os títulos do Top 10, na ordem do serviço, como "movie/ID" ou "tv/ID" do TMDB. Vazia se não houver. */
    @Synchronized fun top(servico: String, tipo: String): List<String> {
        if (!tem() || servico !in comTop) return emptyList()
        val agora = System.currentTimeMillis(); val k = "$servico|$tipo"
        val tops = dados.optJSONObject("top") ?: JSONObject().also { dados.put("top", it) }
        val velho = tops.optJSONObject(k); val idade = agora - (velho?.optLong("em") ?: 0L)
        if ((velho == null || idade !in 0..20 * 3600_000L) && agora >= espera) try {
            val a = JSONArray(pede("shows/top?country=br&service=${nomes[servico]}&show_type=" + (if (tipo == "tv") "series" else "movie")))
            val ids = (0 until a.length()).map { a.getJSONObject(it).optString("tmdbId") }.filter { it.startsWith("$tipo/") }.distinct().take(10)
            tops.put(k, JSONObject().put("em", agora).put("ids", JSONArray(ids))); erro = ""; guarda()
        } catch (e: Throwable) { falhou(e, agora) }
        val x = tops.optJSONObject(k) ?: return emptyList()
        // Sem conseguir atualizar, a última lista ainda vale por três dias.
        if (agora - x.optLong("em") > 3 * 86_400_000L) return emptyList()
        return x.getJSONArray("ids").let { a -> (0 until a.length()).map { a.getString(it) } }
    }

    /** O que entrou nos streamings nos últimos 30 dias, do mais novo para o mais antigo. */
    @Synchronized fun novos(): List<Novo> {
        if (!tem()) return emptyList()
        val agora = System.currentTimeMillis(); val limite = agora - 30 * 86_400_000L
        val g = dados.optJSONObject("novos") ?: JSONObject().put("itens", JSONObject()).also { dados.put("novos", it) }
        val itens = g.getJSONObject("itens"); val em = g.optLong("em")
        if (agora - em !in 0..20 * 3600_000L && agora >= espera) try {
            val primeira = em < limite
            val desde = (if (primeira) limite else em - 86_400_000L) / 1000
            val onde = nomes.values.joinToString(",") { if (it == "plutotv") "$it.free" else "$it.subscription" }
            // Filmes, séries que estrearam e temporadas novas. Na primeira vez lê mais páginas; depois, só o que mudou.
            for ((item, tipo, paginas) in listOf(Triple("show", "movie", if (primeira) 8 else 3), Triple("show", "series", if (primeira) 3 else 1), Triple("season", "series", if (primeira) 3 else 1))) {
                var cursor = ""
                for (p in 1..paginas) {
                    val r = JSONObject(pede("changes?country=br&change_type=new&item_type=$item&show_type=$tipo&order_direction=desc&from=$desde&catalogs=" + URLEncoder.encode(onde, "UTF-8") +
                        (if (cursor.isEmpty()) "" else "&cursor=" + URLEncoder.encode(cursor, "UTF-8"))))
                    val l = r.getJSONArray("changes"); val shows = r.getJSONObject("shows")
                    for (i in 0 until l.length()) {
                        val c = l.getJSONObject(i); val s = shows.optJSONObject(c.optString("showId")) ?: continue
                        val id = s.optString("tmdbId"); val sv = nomes.entries.firstOrNull { it.value == c.optJSONObject("service")?.optString("id") }?.key
                        if (!Regex("(movie|tv)/\\d+").matches(id) || sv == null) continue
                        val x = itens.optJSONObject(id) ?: JSONObject().put("s", JSONObject()).also { itens.put(id, it) }
                        x.put("d", maxOf(x.optLong("d"), c.optLong("timestamp") * 1000)).put("a", if (tipo == "movie") s.optInt("releaseYear") else s.optInt("lastAirYear", s.optInt("firstAirYear")))
                        x.getJSONObject("s").put(sv, 1)
                    }
                    cursor = r.optString("nextCursor"); if (!r.optBoolean("hasMore") || cursor.isEmpty()) break
                }
            }
            g.put("em", agora); erro = ""
            itens.keys().asSequence().toList().forEach { if (itens.getJSONObject(it).optLong("d") < limite) itens.remove(it) }
            guarda()
        } catch (e: Throwable) { falhou(e, agora) }
        return itens.keys().asSequence().map { k -> val x = itens.getJSONObject(k); Novo(k, x.optLong("d"), x.getJSONObject("s").keys().asSequence().toSet(), x.optInt("a")) }
            .filter { it.quando in limite..agora + 86_400_000L }.sortedByDescending { it.quando }.toList()
    }
}
