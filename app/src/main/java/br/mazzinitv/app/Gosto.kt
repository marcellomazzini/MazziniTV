package br.mazzinitv.app

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.ln

/**
 * O gosto de quem assiste, para escolher e ordenar o plano de fundo: gêneros marcados no painel, favoritos,
 * "não tenho interesse" e o que ficou pela metade no Nuvio. Tudo fica só nesta TV.
 */
class Gosto(j: JSONObject, favoritos: JSONArray, val vendo: List<JSONObject>) {
    /** Um gênero do painel e os números dele no TMDB, que são outros para séries. */
    class Genero(val id: String, val nome: String, val filme: List<Int>, val serie: List<Int>) {
        fun ids(t: String) = if (t == "tv") serie else filme
        fun tem(t: String, x: JSONObject): Boolean {
            val g = generosDe(x); val japones = x.optString("lg", x.optString("original_language")) == "ja"
            return when (id) { "anime" -> 16 in g && japones; "animacao" -> 16 in g && !japones; else -> ids(t).any { it in g } }
        }
    }

    private fun textos(a: JSONArray?) = (0 until (a?.length() ?: 0)).map { a!!.optString(it) }
    private fun objetos(a: JSONArray?) = (0 until (a?.length() ?: 0)).mapNotNull { a!!.optJSONObject(it) }

    /** "novos": só lançamentos. "voce": só do seu gosto. "meio": metade de cada. */
    val mistura = j.optString("mix", "meio")
    val sim = textos(j.optJSONArray("sim")).mapNotNull { k -> todos.firstOrNull { it.id == k } }
    val nao = textos(j.optJSONArray("nao")).mapNotNull { k -> todos.firstOrNull { it.id == k } }.filter { it !in sim }
    val fora = objetos(j.optJSONArray("fora"))
    val favs = objetos(favoritos).filter { it.optInt("id") > 0 }
    private val foraIds = fora.map { chave(it) }.toSet()
    private val favIds = favs.map { chave(it) }.toSet()
    /** Quanto cada gênero pesa nos recusados, de 0 a 1. */
    private val peso: Map<Int, Double> = HashMap<Int, Double>().also { m ->
        fora.take(40).forEach { f -> generosDe(f).forEach { m[it] = (m[it] ?: 0.0) + 1 } }; m.keys.toList().forEach { m[it] = (m[it]!! / 6).coerceAtMost(1.0) } }
    /** Títulos parecidos com os recusados. */
    var longe: Set<String> = emptySet()

    val marca get() = "$mistura|${sim.map { it.id }}|${nao.map { it.id }}|${foraIds.sorted()}|${favs.take(8).map { chave(it) }}|${vendo.map { it.optString("cid") + it.optString("ep") }}"

    fun recusado(t: String, id: Int) = "$t$id" in foraIds
    fun favorito(t: String, id: Int) = "$t$id" in favIds

    /** Nunca: o que foi recusado e os gêneros proibidos. Nas séries, ação e aventura são um gênero só: se um deles está entre os queridos, o outro não barra. */
    fun aceita(t: String, x: JSONObject): Boolean = !recusado(t, x.getInt("id")) &&
        nao.none { n -> n.tem(t, x) && (n.id == "anime" || n.id == "animacao" || sim.none { s -> s.ids(t).any { it in n.ids(t) } && s.tem(t, x) }) }

    fun querido(t: String, x: JSONObject) = sim.firstOrNull { it.tem(t, x) }

    /** Mais alto aparece antes: gêneros queridos sobem; parecidos com os recusados descem. */
    fun nota(t: String, x: JSONObject): Double {
        val g = generosDe(x)
        return ln(1 + x.optDouble("p", x.optDouble("popularity", 0.0))) * .6 + sim.count { it.tem(t, x) }.coerceAtMost(2) * 3 -
            (if (g.isEmpty()) 0.0 else g.sumOf { peso[it] ?: 0.0 } / g.size * 3) - (if (t + x.getInt("id") in longe) 3 else 0)
    }

    companion object {
        fun chave(x: JSONObject) = x.optString("tipo") + x.optInt("id")
        fun generosDe(x: JSONObject): List<Int> {
            val a = x.optJSONArray("g") ?: x.optJSONArray("genre_ids") ?: x.optJSONArray("genres") ?: return emptyList()
            return (0 until a.length()).map { a.optJSONObject(it)?.optInt("id") ?: a.optInt(it) }
        }
        /** Os mesmos do painel (GENS, em comum.js). O TMDB não tem terror, romance, história e música como gênero de série. */
        val todos = listOf(
            Genero("acao", "Ação", listOf(28), listOf(10759)), Genero("aventura", "Aventura", listOf(12), listOf(10759)),
            Genero("comedia", "Comédia", listOf(35), listOf(35)), Genero("drama", "Drama", listOf(18), listOf(18)),
            Genero("suspense", "Suspense", listOf(53), listOf(9648)), Genero("misterio", "Mistério", listOf(9648), listOf(9648)),
            Genero("crime", "Crime", listOf(80), listOf(80)), Genero("terror", "Terror", listOf(27), emptyList()),
            Genero("ficcao", "Ficção científica", listOf(878), listOf(10765)), Genero("fantasia", "Fantasia", listOf(14), listOf(10765)),
            Genero("romance", "Romance", listOf(10749), emptyList()), Genero("familia", "Família e infantil", listOf(10751), listOf(10751, 10762)),
            Genero("animacao", "Animação", listOf(16), listOf(16)), Genero("anime", "Anime", listOf(16), listOf(16)),
            Genero("documentario", "Documentário", listOf(99), listOf(99)), Genero("guerra", "Guerra", listOf(10752), listOf(10768)),
            Genero("historia", "História", listOf(36), emptyList()), Genero("faroeste", "Faroeste", listOf(37), listOf(37)),
            Genero("musica", "Música", listOf(10402), emptyList()), Genero("reality", "Reality show", emptyList(), listOf(10764)))
    }
}
