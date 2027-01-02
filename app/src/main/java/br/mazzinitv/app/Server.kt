package br.mazzinitv.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import fi.iki.elonen.NanoHTTPD
import fi.iki.elonen.NanoHTTPD.IHTTPSession
import fi.iki.elonen.NanoHTTPD.Method
import fi.iki.elonen.NanoHTTPD.Response
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream

/** Serve a tela da TV e o painel do celular, no mesmo Wi-Fi. Tudo fica guardado na própria TV. */
class Server(private val ctx: Context) : NanoHTTPD(PORTA) {
    companion object {
        const val PORTA = 8095
        @Volatile var inst: Server? = null
        private val VIDEOS = setOf("mp4", "mov", "m4v", "webm", "mkv")
        private val ARQ = Regex("[a-z0-9]+-\\d+-\\d+\\.[a-z0-9]{1,5}")
        /** Fontes prontas. A mesma lista, com os nomes, está em comum.js. */
        val FONTES = linkedMapOf(
            "estacaonerd" to "https://estacaonerd.com/feed/",
            "legiao" to "https://www.legiaodosherois.com.br/feed",
            "poltrona" to "https://poltronanerd.com.br/feed",
            "cineset" to "https://www.cineset.com.br/feed/",
            "mixseries" to "https://mixdeseries.com.br/feed/",
            "papelpop" to "https://www.papelpop.com/feed/",
            "rollingstone" to "https://rollingstone.com.br/feed/",
            "cinepop" to "https://cinepop.com.br/feed/",
            "g1pop" to "https://g1.globo.com/rss/g1/pop-arte/",
            "ilustrada" to "https://feeds.folha.uol.com.br/ilustrada/rss091.xml")
    }

    private val cfgFile = File(ctx.filesDir, "config.json")
    private val media = File(ctx.filesDir, "media").also { it.mkdirs() }
    private val rss = Rss(ctx)
    private val tmdb = Tmdb(ctx)
    private val clima = Clima(ctx)
    @Volatile var musica = "{}"
    /** Quantas vezes o painel foi aberto em um celular: a TV fecha a tela do QR code quando muda. */
    @Volatile private var visto = 0

    init { inst = this }

    private fun daTv(s: IHTTPSession) = (s.remoteIpAddress ?: "").removePrefix("::ffff:") in setOf("127.0.0.1", "::1", "0:0:0:0:0:0:0:1")
    private fun cfg(): JSONObject = try { JSONObject(cfgFile.readText()) } catch (e: Exception) { JSONObject() }
    private fun rev(): String = if (cfgFile.exists()) java.util.zip.CRC32().apply { update(cfgFile.readBytes()) }.value.toString(16) else "0"
    private fun body(s: IHTTPSession): JSONObject { val f = HashMap<String, String>(); s.parseBody(f); return JSONObject(f["postData"] ?: "{}") }
    /** Um site aberto no celular não pode mandar comandos para a TV: só a própria página do painel. */
    private fun mesmaOrigem(s: IHTTPSession): Boolean { val o = s.headers["origin"] ?: return true; return o.substringAfter("://") == s.headers["host"] }

    private fun json(s: String, st: Response.Status = Response.Status.OK): Response =
        newFixedLengthResponse(st, "application/json; charset=utf-8", s).apply { addHeader("Cache-Control", "no-store") }
    private fun ok() = json("{\"ok\":true}")
    private fun erro(m: String) = json(JSONObject().put("error", m).toString(), Response.Status.BAD_REQUEST).apply { closeConnection(true) }
    private fun nada() = newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "404").apply { closeConnection(true) }

    private fun arquivo(nome: String, mime: String, cache: String): Response = try {
        if (nome.contains("..") || nome.contains("\\")) nada()
        else newChunkedResponse(Response.Status.OK, mime, ctx.assets.open(nome)).apply { addHeader("Cache-Control", cache) }
    } catch (e: Exception) { nada() }
    private fun mime(n: String) = when (n.substringAfterLast('.').lowercase()) { "png" -> "image/png"; "webp" -> "image/webp"; "svg" -> "image/svg+xml"; else -> "image/jpeg" }

    override fun serve(session: IHTTPSession): Response {
        val u = session.uri; val post = session.method == Method.POST
        return try {
            when {
                post && !mesmaOrigem(session) -> newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "403").apply { closeConnection(true) }
                u == "/tv" -> arquivo("tv.html", "text/html; charset=utf-8", "no-store")
                u == "/" || u == "/panel" -> { if (!daTv(session)) visto++; arquivo("panel.html", "text/html; charset=utf-8", "no-store") }
                u == "/descanso" -> arquivo("descanso.html", "text/html; charset=utf-8", "no-store")
                u == "/comum.js" || u == "/qrcode.js" -> arquivo(u.drop(1), "application/javascript; charset=utf-8", "no-cache")
                u.startsWith("/fonts/") -> arquivo(u.drop(1), "font/woff2", "max-age=86400")
                u.startsWith("/lib/") -> arquivo(u.drop(1), mime(u), "max-age=3600")
                u.startsWith("/media/") -> media(u.removePrefix("/media/"), session.headers["range"])
                u == "/api/config" && !post -> synchronized(this) { json(if (cfgFile.exists()) cfgFile.readText() else "{}").apply { addHeader("X-Rev", rev()) } }
                u == "/api/config" -> salva(session)
                u == "/api/status" -> { Casa.acerta(ctx); json(JSONObject().put("visto", visto).put("rev", synchronized(this) { rev() }).put("fire", Musica.fire)
                    .put("sdk", android.os.Build.VERSION.SDK_INT).put("cobre", Musica.podeCobrir(ctx)).put("v", Atualiza.versao(ctx))
                    .put("modelo", android.os.Build.MODEL).put("casa", Casa.ligado(ctx)).put("casaRoda", Casa.rodando).put("redir", if (Musica.fire) Casa.redirect(ctx) else 0).put("hdmi", Actions.hdmis(ctx)).put("tem", Actions.tem(ctx)).put("descanso", Descanso.ativo(ctx)).put("descAntes", Descanso.antes(ctx)).toString()) }
                u == "/api/noticias" -> { if (session.parms["denovo"] == "1") rss.denovo(); json(noticias().toString()) }
                u == "/api/noticias/teste" -> json(testa().toString())
                u == "/api/clima" -> json(clima.clima(cfg().optString("cidade")).toString())
                u == "/api/navegadores" -> json(Actions.navegadores(ctx).toString())
                u == "/api/nuvio" -> json(Nuvio.estado(ctx).toString())
                u == "/api/espaco" -> json(JSONObject().put("livre", media.usableSpace).toString())
                u == "/api/filmes" -> {
                    val c = cfg(); val g = c.optJSONObject("gosto") ?: JSONObject()
                    val v = if (g.optString("mix") != "novos" && g.optBoolean("nuvio", true)) Nuvio.estado(ctx).getJSONArray("itens") else JSONArray()
                    json(tmdb.comOficial(tmdb.lista(c.optJSONObject("filmes") ?: JSONObject(), Gosto(g, c.optJSONArray("favoritos") ?: JSONArray(), (0 until minOf(5, v.length())).map { v.getJSONObject(it) }))).toString())
                }
                u == "/api/tops" -> json(tmdb.tops(cfg().optJSONObject("top") ?: JSONObject()).toString())
                u == "/api/titulo" -> json(tmdb.detalhe(session.parms["tipo"] ?: "", session.parms["id"]?.toIntOrNull() ?: 0).toString())
                u == "/api/filmes/servicos" -> json((if (tmdb.tem()) tmdb.servicos() else JSONArray()).toString())
                u == "/api/filmes/addon" && post -> tmdb.salvaAddon(body(session).optString("link")).let { if (it == null) { MainActivity.inst?.js("if(window.leTops)leTops()"); ok() } else erro(it) }
                u == "/api/filmes/oficial" && post -> tmdb.salvaOficial(body(session).optString("chave")).let { if (it == null) { MainActivity.inst?.js("if(window.leFilmes){leFilmes();leTops()}"); ok() } else erro(it) }
                u == "/api/filmes/chave" && post -> tmdb.salva(body(session).optString("chave")).let { if (it == null) { MainActivity.inst?.js("if(window.leFilmes)leFilmes()"); ok() } else erro(it) }
                u == "/api/upload" && post -> upload(session)
                u == "/api/apps" -> json(apps().toString())
                u == "/api/appicon" -> if (session.parms["branco"] != null) branco(session.parms["pkg"] ?: "", session.parms["branco"] == "faixa") else if (session.parms["faixa"] == "1") faixa(session.parms["pkg"] ?: "") else icone(session.parms["pkg"] ?: "")
                u == "/api/radio" -> Links.radio(session.parms["l"] ?: "").let { som ->
                    if (som.isEmpty()) nada() else newFixedLengthResponse(Response.Status.TEMPORARY_REDIRECT, "text/plain", "")
                        .apply { addHeader("Location", som); addHeader("Cache-Control", "no-store") } }
                u == "/api/musica" && !post -> json(Musica.estado(ctx, musica))
                u == "/api/musica" -> mandaMusica(body(session).optString("cmd"))
                u == "/api/musica/link" && post -> json(JSONObject().put("link", Musica.linkInteiro(body(session).optString("link"))).toString())
                u == "/api/som" -> json(Status.json(ctx))
                u == "/api/atualiza" && !post -> json((if (session.parms["so"] == "1") Atualiza.estado(ctx) else Atualiza.verifica(ctx, session.parms["forca"] == "1", session.parms["entrou"] == "1")).toString())
                u == "/api/atualiza" -> { session.parseBody(HashMap()); Atualiza.instala(ctx); ok() }
                u == "/api/tv" && post -> {
                    val c = MainActivity.inst ?: ctx
                    when (body(session).optString("faz")) {
                        "padrao" -> Actions.setDefault(ctx)
                        "fabrica" -> Actions.factory(ctx)
                        "bluetooth" -> Actions.bluetooth(c)
                        "cobrir" -> Musica.permite(c)
                        "descanso" -> MainActivity.inst?.js("if(window.descansa)descansa(1)")
                        "descansoTv" -> Descanso.ativa(c)
                        "nuvio" -> MainActivity.inst?.pedeNuvio()
                        "redirect" -> c.packageManager.let { it.getLeanbackLaunchIntentForPackage(Casa.REDIRECT) ?: it.getLaunchIntentForPackage(Casa.REDIRECT) }
                            ?.let { c.startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    ok()
                }
                else -> nada()
            }
        } catch (e: Throwable) { newFixedLengthResponse(Response.Status.INTERNAL_ERROR, "text/plain", e.toString()) }
    }

    /** O painel manda a versão em que se baseou. Se outro celular salvou no meio, ele recarrega antes de passar por cima. */
    private fun salva(s: IHTTPSession): Response {
        val novo = body(s)
        val r = synchronized(this) {
            val base = s.headers["x-rev"]
            if (base != null && base != rev()) return json("{\"error\":\"rev\"}", Response.Status.CONFLICT)
            val t = File(ctx.filesDir, "config.tmp"); t.writeText(novo.toString())
            if (!t.renameTo(cfgFile)) { cfgFile.writeText(novo.toString()); t.delete() }
            faxina(novo.toString()); rev()
        }
        Casa.acerta(ctx)
        MainActivity.inst?.js("if(window.carrega)carrega()")
        return json(JSONObject().put("ok", true).put("rev", r).toString())
    }

    /** Fotos e vídeos tirados do painel saem da TV. Os recém-enviados têm uma hora para entrar na configuração. */
    private fun faxina(texto: String) {
        media.listFiles()?.forEach { if (!texto.contains(it.name) && System.currentTimeMillis() - it.lastModified() > 3600_000) it.delete() }
    }

    fun arquivo(n: String): File? = if (ARQ.matches(n)) File(media, n).takeIf { it.isFile } else null

    private fun media(n: String, faixa: String?): Response {
        val f = arquivo(n) ?: return nada()
        val ext = n.substringAfterLast('.'); val len = f.length()
        val tipo = when (ext) { "webm" -> "video/webm"; "mkv" -> "video/x-matroska"; in VIDEOS -> "video/mp4"; else -> mime(n) }
        val m = Regex("bytes=(\\d+)-(\\d*)").find(faixa ?: "")
        if (m != null) {
            val de = m.groupValues[1].toLong(); val ate = (m.groupValues[2].toLongOrNull() ?: (len - 1)).coerceAtMost(len - 1)
            if (de > ate) return newFixedLengthResponse(Response.Status.RANGE_NOT_SATISFIABLE, "text/plain", "").apply { addHeader("Content-Range", "bytes */$len") }
            val e = FileInputStream(f); e.channel.position(de)
            return newFixedLengthResponse(Response.Status.PARTIAL_CONTENT, tipo, e.buffered(262144), ate - de + 1)
                .apply { addHeader("Content-Range", "bytes $de-$ate/$len"); addHeader("Accept-Ranges", "bytes") }
        }
        return newFixedLengthResponse(Response.Status.OK, tipo, f.inputStream().buffered(262144), len)
            .apply { addHeader("Accept-Ranges", "bytes"); addHeader("Cache-Control", "max-age=86400") }
    }

    /** Recebe o arquivo puro no corpo do pedido e grava direto, sem usar memória. */
    private fun upload(s: IHTTPSession): Response {
        val len = s.headers["content-length"]?.toLongOrNull() ?: 0L
        val slot = (s.parms["slot"] ?: "").replace(Regex("[^a-z0-9]"), "").take(12).ifEmpty { "img" }
        val ext = (s.parms["ext"] ?: "").lowercase()
        if (len <= 0) return erro("Arquivo vazio.")
        if (ext !in VIDEOS && ext !in listOf("png", "jpg")) return erro("Este formato não toca na TV. Envie MP4 ou MOV.")
        if (ext !in VIDEOS && len > 15_000_000) return erro("Imagem grande demais.")
        if (len > media.usableSpace - 300_000_000) return erro("A TV não tem espaço para este arquivo.")
        val nome = "$slot-${System.currentTimeMillis()}-${(100..999).random()}.$ext"; val f = File(media, "$nome.part")
        try {
            f.outputStream().use { o ->
                val b = ByteArray(65536); var falta = len
                while (falta > 0) { val n = s.inputStream.read(b, 0, minOf(b.size.toLong(), falta).toInt()); if (n < 0) throw Exception(); o.write(b, 0, n); falta -= n }
            }
            if (!f.renameTo(File(media, nome))) throw Exception()
        } catch (e: Exception) { f.delete(); return erro("O envio foi interrompido.") }
        return json(JSONObject().put("url", "/media/$nome").toString())
    }

    private fun mandaMusica(c: String): Response {
        val abre = Regex("(tocar|abrir):\\d{1,16}").matches(c)
        if (!abre && c !in listOf("play", "pause", "proxima", "anterior")) return nada()
        val m = MainActivity.inst
        if (m == null || !m.naFrente) return erro("Deixe a tela inicial do Mazzini TV aberta na TV e toque de novo.")
        m.js("if(window.musicaCmd)musicaCmd('$c')")
        return ok()
    }

    // ------------------------------------------------------------- notícias
    private fun lista(s: String) = s.split(',', ';', '\n').map { it.replace(Regex("[\"“”()]"), " ").replace(Regex("\\s+"), " ").trim().trimStart('-') }.filter { it.isNotEmpty() }.take(15)

    /** Busca do Google Notícias dos últimos 7 dias. */
    private fun busca(q: String): String {
        val l = lista(q); if (l.isEmpty()) return ""
        val t = if (l.size == 1) l[0] else l.joinToString(" OR ", "(", ")") { if (it.contains(' ')) "\"$it\"" else it }
        return "https://news.google.com/rss/search?q=" + java.net.URLEncoder.encode("$t when:7d", "UTF-8") + "&hl=pt-BR&gl=BR&ceid=BR:pt-419"
    }

    private fun endereco(f: JSONObject): String = when (val r = f.optString("r")) {
        "busca" -> busca(f.optString("q"))
        "outro" -> f.optString("link").trim().let { if (it.isEmpty() || it.startsWith("http://") || it.startsWith("https://")) it else "https://$it" }
        else -> FONTES[r] ?: ""
    }

    /** Todas as fontes ligadas, lidas ao mesmo tempo. Cada notícia leva em "o" o número da sua fonte. */
    private fun noticias(): JSONObject {
        val a = cfg().optJSONObject("noticias")?.optJSONArray("fontes")
        // Antes do primeiro acesso ao painel, valem as mesmas fontes que comum.js liga sozinho.
        val fontes = if (a == null) listOf("estacaonerd", "legiao", "mixseries", "cineset").mapIndexed { i, r -> JSONObject().put("id", i + 1).put("r", r) }
            else (0 until a.length()).map { a.getJSONObject(it) }.filter { it.optBoolean("on", true) }.take(10)
        val lidas = java.util.concurrent.ConcurrentHashMap<Int, JSONObject>()
        fontes.mapIndexed { i, f -> Thread { try { endereco(f).let { if (it.isNotEmpty()) lidas[i] = rss.rss(listOf(it)) } } catch (e: Throwable) { } }.apply { start() } }.forEach { it.join() }
        val itens = JSONArray(); val estado = JSONArray()
        for ((i, f) in fontes.withIndex()) {
            val r = lidas[i] ?: continue; val l = r.optJSONArray("itens") ?: JSONArray()
            for (k in 0 until l.length()) itens.put(JSONObject(l.getJSONObject(k).toString()).put("o", f.opt("id")))
            estado.put(JSONObject().put("id", f.opt("id")).put("n", l.length()).put("erro", if (l.length() == 0) r.optString("erro", "Nenhuma notícia recente.") else ""))
        }
        return JSONObject().put("itens", itens).put("fontes", estado)
    }

    /** Quais fontes prontas abrem nesta TV, de quatro em quatro: todas de uma vez pesa em TVs simples. "" = funciona. */
    private fun testa(): JSONObject {
        val o = java.util.concurrent.ConcurrentHashMap<String, String>(); val fila = java.util.concurrent.ConcurrentLinkedQueue(FONTES.keys)
        (1..4).map { Thread { while (true) { val k = fila.poll() ?: break; o[k] = try { rss.testa(listOf(FONTES[k]!!)) } catch (e: Throwable) { "Não foi possível testar." } } }.apply { start() } }.forEach { it.join() }
        return JSONObject(o as Map<*, *>)
    }

    // ------------------------------------------------------------- apps
    private fun apps(): JSONArray {
        val pm = ctx.packageManager; val vistos = HashSet<String>(); val out = ArrayList<JSONObject>()
        for (cat in listOf(Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER))
            for (r in pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                val p = r.activityInfo.packageName
                if (p != ctx.packageName && vistos.add(p)) out.add(JSONObject().put("pkg", p).put("name", r.loadLabel(pm).toString()).put("faixa", temFaixa(r))
                    .put("ins", try { pm.getPackageInfo(p, 0).firstInstallTime } catch (e: Exception) { 0L }))
            }
        return JSONArray(out.sortedBy { it.getString("name").lowercase() })
    }

    private fun temFaixa(r: android.content.pm.ResolveInfo) = r.activityInfo.banner != 0 || r.activityInfo.applicationInfo.banner != 0

    private fun png(b: Bitmap): Response {
        val o = ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o); val x = o.toByteArray()
        return newFixedLengthResponse(Response.Status.OK, "image/png", x.inputStream(), x.size.toLong()).apply { addHeader("Cache-Control", "max-age=3600") }
    }

    /** Imagem deitada do app: a que ele traz para TVs ou, sem ela, o ícone sobre a cor dele. */
    private fun faixa(pkg: String): Response {
        val pm = ctx.packageManager; val w = 480; val a = 278
        val bmp = Bitmap.createBitmap(w, a, Bitmap.Config.ARGB_8888); val c = Canvas(bmp)
        val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
        val b = try { i?.let { pm.getActivityBanner(it) } ?: pm.getApplicationBanner(pkg) } catch (e: Exception) { null }
        if (b != null) { b.setBounds(0, 0, w, a); b.draw(c); return png(bmp) }
        val d = try { pm.getApplicationIcon(pkg) } catch (e: Exception) { return nada() }
        val m = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888); d.setBounds(0, 0, 24, 24); d.draw(Canvas(m))
        var r = 0; var g = 0; var z = 0; var n = 1
        for (y in 0 until 24) for (x in 0 until 24) { val p = m.getPixel(x, y); if (android.graphics.Color.alpha(p) > 200) { r += android.graphics.Color.red(p); g += android.graphics.Color.green(p); z += android.graphics.Color.blue(p); n++ } }
        // Escurecida, para o ícone aparecer sobre a própria cor.
        c.drawColor(android.graphics.Color.rgb(r / n * 45 / 100 + 14, g / n * 45 / 100 + 14, z / n * 45 / 100 + 14))
        val t = 156; d.setBounds((w - t) / 2, (a - t) / 2, (w + t) / 2, (a + t) / 2); d.draw(c)
        return png(bmp)
    }

    /** O desenho do app em branco, sem fundo: o da imagem para TVs ou o do ícone. */
    private fun branco(pkg: String, faixa: Boolean): Response {
        val pm = ctx.packageManager
        if (faixa) {
            val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLaunchIntentForPackage(pkg)
            val b = try { i?.let { pm.getActivityBanner(it) } ?: pm.getApplicationBanner(pkg) } catch (e: Exception) { null } ?: return nada()
            val w = 480; val a = 270; val m = Bitmap.createBitmap(w, a, Bitmap.Config.ARGB_8888); b.setBounds(0, 0, w, a); b.draw(Canvas(m))
            val px = IntArray(w * a); m.getPixels(px, 0, w, 0, 0, w, a)
            val o = Branco.extrai(px, w, a) ?: return nada(); m.setPixels(o, 0, w, 0, 0, w, a); return png(m)
        }
        val d = try { pm.getApplicationIcon(pkg) } catch (e: Exception) { return nada() }
        val t = 216; val m = Bitmap.createBitmap(t, t, Bitmap.Config.ARGB_8888); val c = Canvas(m)
        // Ícone em camadas: sem o recorte redondo, o fundo fica inteiro e fácil de tirar. A borda de 1/6 é sobra do formato.
        if (android.os.Build.VERSION.SDK_INT >= 26 && d is android.graphics.drawable.AdaptiveIconDrawable) { val s = t / 4; for (x in listOf(d.background, d.foreground)) { x?.setBounds(-s, -s, t + s, t + s); x?.draw(c) } }
        else { d.setBounds(0, 0, t, t); d.draw(c) }
        val px = IntArray(t * t); m.getPixels(px, 0, t, 0, 0, t, t)
        val o = Branco.extrai(px, t, t)
        if (o == null) { // Não deu para separar: o ícone inteiro, em tons de cinza.
            for (i in px.indices) { val p = px[i]; val l = ((p shr 16 and 255) * 30 + (p shr 8 and 255) * 59 + (p and 255) * 11) / 100; px[i] = (p and (255 shl 24)) or (l shl 16) or (l shl 8) or l }
            m.setPixels(px, 0, t, 0, 0, t, t); return png(m)
        }
        m.setPixels(o, 0, t, 0, 0, t, t); val q = Branco.caixa(o, t)
        return png(Bitmap.createBitmap(m, q[0], q[1], q[2] - q[0], q[3] - q[1]))
    }

    private fun icone(pkg: String): Response {
        val d = try { ctx.packageManager.getApplicationIcon(pkg) } catch (e: Exception) { return nada() }
        val bmp = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888); d.setBounds(0, 0, 256, 256); d.draw(Canvas(bmp))
        val o = ByteArrayOutputStream(); bmp.compress(Bitmap.CompressFormat.PNG, 100, o); val b = o.toByteArray()
        return newFixedLengthResponse(Response.Status.OK, "image/png", b.inputStream(), b.size.toLong()).apply { addHeader("Cache-Control", "max-age=3600") }
    }
}
