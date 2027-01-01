package br.mazzinitv.app

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import java.net.Inet4Address
import java.net.NetworkInterface

/** A tela inicial da TV: uma página própria, servida pelo próprio app. */
class MainActivity : Activity() {
    companion object { @Volatile var inst: MainActivity? = null }

    private lateinit var web: WebView
    private lateinit var video: Video
    private var pediuBt = false
    private val home = "http://127.0.0.1:${Server.PORTA}/tv"
    @Volatile var naFrente = false
    /** O Spotify está tocando a música ambiente (quem avisa é a página). */
    @Volatile private var spotify = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        inst = this
        web = WebView(this)
        web.setBackgroundColor(Color.TRANSPARENT) // o vídeo de fundo toca atrás da página
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        // A página ocupa exatamente a tela, em HD, Full HD ou 4K, sem zoom nem fonte aumentada pelo sistema.
        web.settings.useWideViewPort = true
        web.settings.loadWithOverviewMode = false
        web.settings.textZoom = 100
        web.settings.setSupportZoom(false)
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.overScrollMode = View.OVER_SCROLL_NEVER
        web.isVerticalScrollBarEnabled = false
        web.isHorizontalScrollBarEnabled = false
        web.addJavascriptInterface(Ponte(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) v.postDelayed({ v.loadUrl(home) }, 1500)
            }
            // Sem isto, a queda do navegador interno fecha o app inteiro.
            @android.annotation.TargetApi(26)
            override fun onRenderProcessGone(v: WebView, d: android.webkit.RenderProcessGoneDetail): Boolean { caiu(); return true }
        }
        web.isFocusable = true
        web.isFocusableInTouchMode = true
        val raiz = android.widget.FrameLayout(this); raiz.setBackgroundColor(Color.BLACK)
        video = Video(this, raiz)
        raiz.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        setContentView(raiz)
        web.requestFocus()
        web.loadUrl(home)
    }

    private var caindo = false
    private fun caiu() {
        if (caindo) return
        caindo = true
        try { (web.parent as? android.view.ViewGroup)?.removeView(web); web.destroy() } catch (e: Exception) { }
        recreate()
    }

    fun js(codigo: String) = runOnUiThread { if (!caindo) web.evaluateJavascript(codigo, null) }

    fun requestHome() {
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            val rm = getSystemService(android.app.role.RoleManager::class.java)
            if (rm != null && rm.isRoleAvailable(android.app.role.RoleManager.ROLE_HOME)) {
                if (rm.isRoleHeld(android.app.role.RoleManager.ROLE_HOME)) { Actions.toast(this, "O Mazzini TV já é o launcher padrão"); return }
                try { startActivityForResult(rm.createRequestRoleIntent(android.app.role.RoleManager.ROLE_HOME), 77); return } catch (e: Exception) { }
            }
        }
        Actions.homeSettings(this)
    }

    /** Pergunta na TV se pode ler a lista "Continuar assistindo" do Nuvio. */
    private var pediuEm = 0L
    fun pedeNuvio() = runOnUiThread { if (!Nuvio.pode(this)) try { pediuEm = android.os.SystemClock.elapsedRealtime(); requestPermissions(arrayOf(Nuvio.PERMISSAO), 78) } catch (e: Exception) { } }
    override fun onRequestPermissionsResult(c: Int, p: Array<out String>, r: IntArray) {
        super.onRequestPermissionsResult(c, p, r)
        if (c != 78) return
        js("if(window.leNuvio)leNuvio()")
        // Recusada na hora, sem a pergunta aparecer: o Android não pergunta mais, e só dá para liberar nas permissões do app.
        if (r.isNotEmpty() && r[0] != android.content.pm.PackageManager.PERMISSION_GRANTED && android.os.SystemClock.elapsedRealtime() - pediuEm < 700) {
            Actions.toast(this, "Abra Permissões e libere as listas de TV para o Mazzini TV")
            try { startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:$packageName"))) } catch (e: Exception) { }
        }
    }
    private fun vai(i: android.content.Intent?) = runOnUiThread {
        if (i == null) Actions.toast(this, "O Nuvio não está instalado nesta TV")
        else { Casa.regra.abriuApp(); try { startActivity(i) } catch (e: Exception) { Actions.toast(this, "Atualize o Nuvio para abrir o título direto") } }
    }

    @Suppress("DEPRECATION")
    private fun telaCheia() {
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
    }

    override fun onResume() {
        super.onResume()
        if (caindo) return
        naFrente = true; Musica.abrindo = false; Casa.regra.voltou()
        web.onResume(); telaCheia(); web.requestFocus()
        js("if(window.aoVoltar)aoVoltar()")
    }

    override fun onPause() {
        naFrente = false
        if (!caindo) {
            // Outro app vai abrir: a música ambiente sai para não tocar por cima dele.
            if (spotify && !Musica.abrindo) {
                Musica.tecla(this, "pause")
                val app = applicationContext
                android.os.Handler(mainLooper).postDelayed({ if (!naFrente && !Musica.abrindo) Musica.tecla(app, "cala") }, 600)
            }
            video.pausa()
            web.evaluateJavascript("if(window.aoSair)aoSair()", null)
            // Um instante para a página parar o rádio antes de dormir.
            web.postDelayed({ if (!naFrente && !caindo) web.onPause() }, 300)
        }
        super.onPause()
    }

    // Botão Home do controle: volta para o começo da tela inicial.
    override fun onNewIntent(intent: android.content.Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra("volta", false) != true) js("if(window.irInicio)irInicio()")
    }

    override fun onDestroy() {
        video.para(0)
        if (!caindo) try { web.destroy() } catch (e: Exception) { }
        if (inst === this) inst = null
        super.onDestroy()
    }

    private var ultimaSeta = 0L
    /** O WebView não diz à página que uma tecla está repetindo por estar presa. O OK preso chega lá uma vez só, e as setas presas em um ritmo que a TV acompanha. */
    private fun repetida(e: KeyEvent): Boolean {
        if (e.action != KeyEvent.ACTION_DOWN || e.repeatCount == 0) return false
        when (e.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A -> return true
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                // Se a página ficou para trás, as repetições acumuladas não valem: senão o foco continua andando depois de soltar.
                if (e.eventTime - ultimaSeta < 85 || android.os.SystemClock.uptimeMillis() - e.eventTime > 200) return true
                ultimaSeta = e.eventTime
            }
        }
        return false
    }

    override fun dispatchKeyEvent(e: KeyEvent): Boolean {
        if (repetida(e)) return true
        val c = when (e.keyCode) {
            KeyEvent.KEYCODE_MENU -> "menu"
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_HEADSETHOOK -> "alterna"
            KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> "pause"
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> "proxima"
            KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_REWIND -> "anterior"
            else -> return super.dispatchKeyEvent(e)
        }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) js("if(window.tecla)tecla('$c')")
        return true
    }

    @Deprecated("Launcher: Voltar fecha o menu e nunca sai do app")
    override fun onBackPressed() { js("if(window.voltar)voltar()") }

    /** O que a página da TV pode pedir ao Android. */
    inner class Ponte {
        @JavascriptInterface fun abre(pkg: String) = runOnUiThread {
            val pm = packageManager; val eq = Actions.equivale(pkg)
            val i = pm.getLeanbackLaunchIntentForPackage(pkg) ?: pm.getLeanbackLaunchIntentForPackage(eq)
                ?: pm.getLaunchIntentForPackage(eq) ?: pm.getLaunchIntentForPackage(pkg)
            if (i == null) Actions.semApp(this@MainActivity, pkg)
            else { if (Musica.eh(pkg)) Musica.abrindo = true; Casa.regra.abriuApp(); try { startActivity(i) } catch (e: Exception) { Musica.abrindo = false } }
        }

        /** Página do título no Nuvio, e o ponto onde a pessoa parou. */
        @JavascriptInterface fun nuvio(tipo: String, id: Int) = vai(Nuvio.titulo(this@MainActivity, tipo, id))
        @JavascriptInterface fun nuvioPede() = pedeNuvio()
        /** O trailer no app do YouTube, quando ele não pode tocar aqui dentro. */
        @JavascriptInterface fun youtube(id: String) = runOnUiThread {
            if (Regex("[\\w-]{11}").matches(id)) { Casa.regra.abriuApp()
                try { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://www.youtube.com/watch?v=$id")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) }
                catch (e: Exception) { Actions.toast(this@MainActivity, "Instale o YouTube para ver este trailer") } }
        }
        /** Sem trailer no TMDB: a busca por ele no YouTube. Primeiro o app da TV, depois o que houver. */
        @JavascriptInterface fun youtubeBusca(q: String) = runOnUiThread {
            val u = android.net.Uri.parse("https://www.youtube.com/results?search_query=" + android.net.Uri.encode(q.take(150)))
            val apps = listOf("com.google.android.youtube.tv", "com.amazon.firetv.youtube", "com.google.android.youtube")
            val l = apps.map { android.content.Intent(android.content.Intent.ACTION_VIEW, u).setPackage(it) } +
                apps.map { android.content.Intent(android.content.Intent.ACTION_SEARCH).setPackage(it).putExtra("query", q.take(150)) } + android.content.Intent(android.content.Intent.ACTION_VIEW, u)
            val foi = l.any { try { startActivity(it.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (e: Exception) { false } }
            if (foi) Casa.regra.abriuApp() else Actions.toast(this@MainActivity, "Instale o YouTube para ver o trailer")
        }
        @JavascriptInterface fun nuvioContinua(link: String) = vai(Nuvio.continua(this@MainActivity, link))

        @JavascriptInterface fun ip(): String = try {
            // O QR code usa o endereço do Wi-Fi ou do cabo, nunca o de uma VPN.
            NetworkInterface.getNetworkInterfaces().toList().flatMap { it.inetAddresses.toList() }
                .filter { !it.isLoopbackAddress && it is Inet4Address }
                .sortedByDescending { it.isSiteLocalAddress }.firstOrNull()?.hostAddress ?: ""
        } catch (e: Exception) { "" }

        /** Fire TV e aparelhos com até 2 GB de memória ficam sem os efeitos de vidro desde o começo. */
        @JavascriptInterface fun fraco(): Boolean {
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            val m = android.app.ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
            return Musica.fire || am.isLowRamDevice || m.totalMem < 2_300_000_000L
        }
        @JavascriptInterface fun status(): String = Status.json(this@MainActivity)
        /** A tela só fica acesa sem ninguém mexer enquanto a música ambiente toca. */
        @JavascriptInterface fun acesa(sim: Boolean) = runOnUiThread {
            if (sim) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        @JavascriptInterface fun spotify(sim: Boolean) { spotify = sim }
        @JavascriptInterface fun musicaAbre(link: String) = runOnUiThread { Musica.abre(this@MainActivity, "spotify", link) }
        @JavascriptInterface fun musicaTroca(link: String) = runOnUiThread { Musica.troca(this@MainActivity, "spotify", link) }
        @JavascriptInterface fun musicaMostra(link: String) = runOnUiThread { Musica.mostraApp(this@MainActivity, "spotify", link) }
        @JavascriptInterface fun musicaTecla(cmd: String) = runOnUiThread { Musica.tecla(this@MainActivity, cmd) }
        @JavascriptInterface fun musicaAtiva(): Boolean = Musica.ativa(this@MainActivity)
        @JavascriptInterface fun musicaEstado(s: String) { Server.inst?.musica = s }
        @JavascriptInterface fun bluetooth() = runOnUiThread {
            if (Status.needsBtPermission(this@MainActivity) && !pediuBt) { pediuBt = true; requestPermissions(arrayOf("android.permission.BLUETOOTH_CONNECT"), 78) }
            else Actions.bluetooth(this@MainActivity)
        }
        @JavascriptInterface fun videoAbre(n: Int, url: String) = runOnUiThread { video.abre(n, url.substringAfterLast('/')) }
        @JavascriptInterface fun videoPara() = runOnUiThread { video.para(0) }
        /** false: o vídeo se perdeu e a página precisa abrir de novo. */
        @JavascriptInterface fun videoToca(): Boolean { runOnUiThread { video.toca() }; return video.vivo }
        @JavascriptInterface fun videoDeNovo() = runOnUiThread { video.deNovo() }
        @JavascriptInterface fun casa() = runOnUiThread { Actions.casaDaTv(this@MainActivity) }
        @JavascriptInterface fun hdmis(): String = Actions.hdmis(this@MainActivity).toString()
        @JavascriptInterface fun hdmi(id: String, modo: String) = runOnUiThread { Casa.regra.abriuApp(); Actions.hdmi(this@MainActivity, id, modo) }
        @JavascriptInterface fun tem(): String = Actions.tem(this@MainActivity).toString()
        @JavascriptInterface fun navegadores(): String = Actions.navegadores(this@MainActivity).toString()
        @JavascriptInterface fun navegador(pkg: String) = runOnUiThread { Casa.regra.abriuApp(); Actions.navegador(this@MainActivity, pkg) }
        @JavascriptInterface fun loja() = runOnUiThread { Casa.regra.abriuApp(); Actions.loja(this@MainActivity) }
        @JavascriptInterface fun wifi() = runOnUiThread { Actions.wifi(this@MainActivity) }
        @JavascriptInterface fun android() = runOnUiThread { Actions.android(this@MainActivity) }
        @JavascriptInterface fun padrao() = runOnUiThread { Actions.setDefault(this@MainActivity) }
    }
}
