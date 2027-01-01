package br.mazzinitv.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

/**
 * Conversa com o app Nuvio, se ele estiver instalado.
 * Abrir um título: o Nuvio atende links nuvio://tmdb/movie/ID e nuvio://tmdb/series/ID.
 * Continuar assistindo: o Nuvio publica a lista no provedor de TV do Android (canal da tela inicial). Para um app comum ler
 * o que outro publicou, a pessoa precisa permitir READ_TV_LISTINGS. Nada é gravado lá.
 */
object Nuvio {
    const val PERMISSAO = "android.permission.READ_TV_LISTINGS"
    private val pacotes = listOf("com.nuvio.tv", "com.nuvio.app")

    fun pacote(c: Context): String? = pacotes.firstOrNull { p -> c.packageManager.let { it.getLeanbackLaunchIntentForPackage(p) ?: it.getLaunchIntentForPackage(p) } != null }
    fun pode(c: Context) = c.checkSelfPermission(PERMISSAO) == PackageManager.PERMISSION_GRANTED

    fun titulo(c: Context, tipo: String, id: Int): Intent? {
        val p = pacote(c) ?: return null
        return Intent(Intent.ACTION_VIEW, Uri.parse("nuvio://tmdb/" + (if (tipo == "tv") "series" else "movie") + "/$id")).setPackage(p).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** O link que o próprio Nuvio publicou. Só vale se for para o Nuvio. */
    fun continua(c: Context, link: String): Intent? {
        val p = pacote(c) ?: return null
        val i = try { Intent.parseUri(link, Intent.URI_INTENT_SCHEME) } catch (e: Exception) { return null }
        val k = i.component
        if (k == null || k.packageName != p) return null
        i.selector = null
        i.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        return i
    }

    fun estado(c: Context): JSONObject {
        val p = pacote(c)
        val o = JSONObject().put("tem", p != null).put("pode", pode(c)).put("itens", JSONArray())
            // O Nuvio só publica a lista em aparelhos que se apresentam como Android TV; algumas TV Box não fazem isso.
            .put("tv", c.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK))
        if (p == null) return o
        val v = try { c.packageManager.getPackageInfo(p, 0).versionName ?: "" } catch (e: Exception) { "" }
        // Até a 1.1, o Nuvio podia fechar antes de mandar a lista para a TV. A 1.2 manda assim que ela muda.
        val n = Regex("^(\\d+)\\.(\\d+)").find(v)?.groupValues?.drop(1)?.map { it.toIntOrNull() ?: 0 }
        o.put("v", v).put("velho", n != null && (n[0] < 1 || n[0] == 1 && n[1] < 2))
        if (!pode(c)) return o
        // Sem este provedor, não existe lista para ler.
        if (c.packageManager.resolveContentProvider("android.media.tv", 0) == null) return o.put("erro", "SemListaDeTV")
        // Primeiro o canal do app; se ele não existir, a fileira "Assistir a seguir" do Android.
        for (t in listOf("preview_program", "watch_next_program")) {
            val l = try { le(c, t, p, o) } catch (e: Exception) { android.util.Log.w("MazziniTV", "Nuvio: $t", e); o.put("erro", e.javaClass.simpleName); emptyList<JSONObject>() }
            if (l.isNotEmpty()) { o.remove("erro"); return o.put("itens", JSONArray(l)) }
        }
        return o
    }

    private fun le(c: Context, tabela: String, p: String, o: JSONObject): List<JSONObject> {
        val l = ArrayList<Pair<Long, JSONObject>>()
        // Sem filtro na consulta: o Android recusa filtros de quem não é app do sistema.
        c.contentResolver.query(Uri.parse("content://android.media.tv/$tabela"), null, null, null, null).let { it ?: throw IllegalStateException("sem resposta") }.use { q ->
            while (q.moveToNext()) {
                val link = q.s("intent_uri")
                // "vistos": quantas linhas a TV entregou, de qualquer app. Ajuda a saber se ela esconde as dos outros.
                o.put("vistos", o.optInt("vistos") + 1)
                if (q.s("package_name") == p || link.contains("component=$p/")) o.put("dele", o.optInt("dele") + 1)
                // Alguns aparelhos não dizem de quem é a linha; o link dela diz.
                if (q.s("package_name") != p && !link.contains("component=$p/") || q.s("title").isEmpty() || link.isEmpty()) continue
                val tam = q.n("duration_millis"); val pos = q.n("last_playback_position_millis")
                l.add((if (tabela == "preview_program") q.n("weight") else q.n("last_engagement_time_utc_millis")) to JSONObject()
                    .put("k", q.s("internal_provider_id").ifEmpty { q.s("_id") }).put("t", q.s("title")).put("img", q.s("poster_art_uri").ifEmpty { q.s("thumbnail_uri") })
                    .put("temp", q.s("season_display_number")).put("ep", q.s("episode_display_number")).put("ept", q.s("episode_title"))
                    .put("pct", if (tam > 0) (pos * 100 / tam).coerceIn(0, 100) else 0)
                    // 100000 é a duração de mentira que o Nuvio usa quando só sabe a porcentagem.
                    .put("falta", if (tam > 0 && tam != 100_000L) ((tam - pos) / 60_000).coerceAtLeast(0) else 0).put("link", link)
                    // Qual é o título: vem dentro do link que o Nuvio publicou.
                    .put("cid", extra(link, "contentId")).put("ctipo", extra(link, "contentType")))
            }
        }
        return l.sortedByDescending { it.first }.map { it.second }.distinctBy { it.getString("k") }.take(20)
    }

    private fun extra(link: String, nome: String) = Regex("[;]S\\.$nome=([^;]*)").find(link)?.let { Uri.decode(it.groupValues[1]) } ?: ""
    private fun Cursor.s(n: String): String { val i = getColumnIndex(n); return if (i < 0 || isNull(i)) "" else getString(i) ?: "" }
    private fun Cursor.n(n: String): Long { val i = getColumnIndex(n); return if (i < 0 || isNull(i)) 0 else getLong(i) }
}
