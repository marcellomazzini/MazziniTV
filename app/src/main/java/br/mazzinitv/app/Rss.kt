package br.mazzinitv.app

import android.content.Context
import android.text.Html
import android.util.Xml
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Locale

/** Notícias por RSS. Ficam guardadas na TV e só são pedidas de novo depois de 15 minutos. */
class Rss(private val ctx: Context) {
    private val rssEspera = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val rssVez = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private fun rssArq(key: String) = File(ctx.filesDir, "rss-" + Integer.toHexString(key.hashCode()) + ".json")

    private fun read(f: File): JSONObject = try { JSONObject(f.readText()) } catch (e: Throwable) { JSONObject() }

    // ------------------------------------------------------------- notícias
    /** titulo: cada assunto em palavras; quando vem, só ficam as notícias com algum assunto inteiro no título. */
    fun rss(urls: List<String>, titulo: List<List<String>> = emptyList()): JSONObject {
        if (urls.isEmpty()) return JSONObject().put("itens", JSONArray())
        val key = urls.joinToString("|") + if (titulo.isEmpty()) "" else "|t:" + titulo.joinToString(";") { it.joinToString(" ") }
        // Cada fonte espera só por ela mesma: uma lenta não segura as outras.
        val nova = Any()
        return synchronized(rssVez.putIfAbsent(key, nova) ?: nova) { rssDe(urls, key, titulo) }
    }
    private fun noTitulo(l: JSONArray, titulo: List<List<String>>): JSONArray {
        if (titulo.isEmpty()) return l
        val o = JSONArray()
        for (i in 0 until l.length()) { val t = " " + simples(l.getJSONObject(i).optString("t")) + " "; if (titulo.any { a -> a.all { t.contains(" $it ") || t.contains(" ${it}s ") } }) o.put(l.getJSONObject(i)) }
        return o
    }

    private val testes = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private val dia = Regex("<(?:pubDate|published|updated|dc:date)[^>]*>(?:<!\\[CDATA\\[)?\\s*(?:[^<\\d]*(\\d{1,2}) ([A-Za-z]{3})[a-z]* (\\d{4})|(\\d{4})-(\\d{2})-(\\d{2}))", RegexOption.IGNORE_CASE)
    private val meses = listOf("jan", "feb|fev", "mar", "apr|abr", "may|mai", "jun", "jul", "aug|ago", "sep|set", "oct|out", "nov", "dec|dez")
    /** Alguns jornais fecham e deixam a lista antiga no ar. Vale se houver notícia dos últimos 7 dias, ou se a fonte não traz data. */
    private fun recente(b: ByteArray): Boolean {
        val s = String(b, Charsets.ISO_8859_1); val i = Regex("<(?:item|entry)[\\s>]").find(s)?.range?.first ?: return true
        val c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")); var tem = false; val corte = System.currentTimeMillis() - 8 * 86_400_000L
        for (m in dia.findAll(s, i)) {
            val g = m.groupValues
            val mes = if (g[4].isEmpty()) meses.indexOfFirst { g[2].lowercase() in it.split('|') } else g[5].toInt() - 1
            if (mes !in 0..11) continue
            tem = true; c.clear(); c.set((g[3] + g[4]).toInt(), mes, (g[1] + g[6]).toInt()); if (c.timeInMillis > corte) return true
        }
        return !tem
    }
    /** A fonte abre e traz notícias? Vale por 6 horas; se falhou, tenta de novo depois de 5 minutos. */
    /** Devolve "" se a fonte serve, ou o motivo da falha. */
    fun testa(urls: List<String>): String {
        val key = urls.joinToString("|"); val now = System.currentTimeMillis()
        testes[key]?.let { if (now < it.second) return it.first }
        var r = "Nenhuma notícia nesse link"; var ok = false
        for (u in urls) try {
            val b = get(u).body
            if (parse(b, u).length() == 0) r = "O site mandou uma lista vazia ou em outro formato." else if (!recente(b)) r = "O site não atualiza essa lista há mais de 7 dias."
            else { r = ""; ok = true; break }
        } catch (e: Throwable) { r = motivo(e, u) }
        testes[key] = r to now + if (ok) 6 * 3600_000L else 5 * 60_000L
        return r
    }
    /** Diz por que a fonte não abriu, em vez de um erro só para tudo. */
    private fun motivo(e: Throwable, u: String): String {
        val g = u.startsWith("https://news.google.com/"); val cod = Regex("^HTTP (\\d+)").find(e.message ?: "")?.groupValues?.get(1)
        return when {
            cod != null && g && cod in listOf("403", "429", "503") -> "O Google recusou a busca desta TV (código $cod). Ele limita acessos automáticos. Espere um pouco e tente de novo."
            cod != null -> (if (g) "O Google" else "O site") + " respondeu com erro (código $cod)."
            e is java.net.UnknownHostException -> "A TV está sem internet ou não achou o endereço."
            e is javax.net.ssl.SSLException -> "A conexão segura falhou. Confira a data e a hora da TV."
            e is java.net.SocketTimeoutException -> (if (g) "O Google" else "O site") + " demorou demais para responder."
            e is OutOfMemoryError -> "Faltou memória na TV para ler as notícias."
            e is org.xmlpull.v1.XmlPullParserException -> (if (g) "O Google" else "O site") + " não mandou uma lista de notícias, e sim outra página."
            else -> "Não foi possível ler a fonte (" + e.javaClass.simpleName + (e.message?.let { ": " + it.take(80) } ?: "") + ")."
        }
    }
    fun denovo() { rssEspera.clear() }
    private fun rssDe(urls: List<String>, key: String, titulo: List<List<String>>): JSONObject {
        val now = System.currentTimeMillis()
        val cache = read(rssArq(key))
        val same = cache.optString("fonte") == key
        if (same && now < cache.optLong("ate")) return cache
        if (same && now < (rssEspera[key] ?: 0L)) return cache
        var err = "Não foi possível ler o RSS"
        for (u in urls) {
            try {
                val itens = noTitulo(parse(get(u).body, u), titulo)
                if (itens.length() == 0) { err = "Nenhuma notícia nesse link"; continue }
                val o = JSONObject().put("fonte", key).put("ate", now + 15 * 60_000).put("itens", itens)
                rssArq(key).writeText(o.toString())
                return o
            } catch (e: Throwable) { err = motivo(e, u) }
        }
        rssEspera[key] = now + 2 * 60_000
        return if (same) cache else JSONObject().put("itens", JSONArray()).put("erro", err)
    }

    @Suppress("DEPRECATION")
    private fun texto(s: String): String = Html.fromHtml(s).toString().replace(Regex("\\s+"), " ").trim()

    private fun quando(s: String): Long {
        for (f in listOf("EEE, dd MMM yyyy HH:mm:ss zzz", "EEE, dd MMM yyyy HH:mm:ss Z", "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX"))
            try { return SimpleDateFormat(f, Locale.US).parse(s)?.time ?: 0L } catch (e: Exception) { }
        return 0L
    }

    private fun parse(body: ByteArray, base: String): JSONArray {
        val out = JSONArray()
        val p = Xml.newPullParser()
        try { p.setFeature(Xml.FEATURE_RELAXED, true) } catch (e: Throwable) { }
        try { p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false) } catch (e: Throwable) { }
        p.setInput(ByteArrayInputStream(body), null)
        var dentro = false; var titulo = ""; var tag = ""; var lk = ""; var de = ""; var data = ""
        try {
            while (out.length() < 40) {
                when (p.next()) {
                    XmlPullParser.END_DOCUMENT -> return out
                    XmlPullParser.START_TAG -> {
                        val n = p.name.lowercase()
                        if (n == "item" || n == "entry") { dentro = true; titulo = ""; lk = ""; de = ""; data = "" }
                        else if (dentro) {
                            tag = n
                            if (n == "link" && lk.isEmpty() && (p.getAttributeValue(null, "rel") ?: "alternate") == "alternate") lk = p.getAttributeValue(null, "href") ?: ""
                        }
                    }
                    XmlPullParser.TEXT -> if (dentro) {
                        val x = p.text ?: ""
                        when (tag) {
                            "title" -> titulo += x
                            "source" -> de += x
                            "pubdate", "published", "updated", "dc:date" -> if (data.isBlank()) data = x
                            "link" -> if (x.isNotBlank()) lk = x.trim()
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        val n = p.name.lowercase()
                        if (n == "item" || n == "entry") {
                            dentro = false
                            // Google Notícias: o título termina com o nome do site, que vai para a linha da fonte.
                            de = if (lk.startsWith("https://news.google.com/")) texto(de) else ""
                            val t = texto(titulo).let { if (de.isNotEmpty()) (if (it == "- $de") "" else it.removeSuffix(" - $de")) else it }
                            lk = try { URL(URL(base), lk.replace("&amp;", "&")).toString().takeIf { lk.isNotEmpty() } ?: "" } catch (e: Throwable) { "" }
                            // Sites parados e buscas do Google trazem notícia de meses atrás: valem as dos últimos 15 dias.
                            val em = quando(data.trim())
                            val velha = em > 0 && System.currentTimeMillis() - em > 15 * 86_400_000L
                            if (t.isNotEmpty() && !velha) out.put(JSONObject().put("t", t).put("l", lk).put("d", em).apply { if (de.isNotEmpty()) put("s", de) })
                        }
                        tag = ""
                    }
                }
            }
        } catch (e: Throwable) { if (out.length() == 0) throw e }
        return out
    }

    companion object {
        private val ua = "MazziniTV/1.0 (+https://github.com/marcellomazzini/MazziniTV)"
        class Resp(val code: Int, val body: ByteArray, val expires: Long)

        /** Alguns sites redirecionam com acento sem codificar, o que quebra o pedido seguinte. */
        private fun limpo(l: String) = buildString {
            val b = l.toByteArray(if (l.all { it.code < 256 }) Charsets.ISO_8859_1 else Charsets.UTF_8)
            for (x in b) { val v = x.toInt() and 255; if (v in 33..126) append(v.toChar()) else append("%%%02X".format(v)) }
        }
        fun get(url: String, max: Int = 4_000_000): Resp {
            var u = URL(url)
            for (i in 0..5) {
                if (u.protocol != "http" && u.protocol != "https") throw Exception("endereço inválido")
                val c = u.openConnection() as HttpURLConnection
                c.connectTimeout = 10000; c.readTimeout = 15000; c.instanceFollowRedirects = false
                c.setRequestProperty("User-Agent", ua)
                // Alguns sites recusam quem não diz o que aceita receber.
                c.setRequestProperty("Accept", "application/rss+xml, application/xml, text/xml, application/json, */*;q=0.8"); c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9")
                try {
                    val code = c.responseCode
                    if (code in 300..399 && code != 304) {
                        u = URL(u, limpo(c.getHeaderField("Location") ?: throw Exception("redirecionamento")))
                        continue
                    }
                    if (code !in 200..299) throw Exception("HTTP $code")
                    val out = java.io.ByteArrayOutputStream()
                    val buf = ByteArray(16384)
                    c.inputStream.use { s ->
                        while (true) {
                            val n = s.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            if (out.size() > max) throw Exception("resposta grande demais")
                        }
                    }
                    return Resp(code, out.toByteArray(), c.expiration)
                } finally { c.disconnect() }
            }
            throw Exception("muitos redirecionamentos")
        }

        fun semAcento(s: String): String = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        /** Sem acento, em minúsculas e só com letras e números. */
        fun simples(s: String): String = semAcento(s).lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
    }
}
