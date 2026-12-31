package br.mazzinitv.app

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import java.io.FileInputStream

/**
 * Player de vídeo do próprio Android, atrás da página: o vídeo vai direto para o chip da TV, em qualidade total,
 * e abre mais formatos do que a página abriria. A tela inicial continua por cima.
 * Sempre mudo, e fora do canal de música: assim o app sabe se é o Spotify que está tocando.
 */
class Video(private val act: MainActivity, private val raiz: FrameLayout) {
    private val h = Handler(Looper.getMainLooper())
    private val area = FrameLayout(act).apply { visibility = View.GONE }
    private var tela: View? = null
    private var superficie: Surface? = null
    @Volatile private var mp: MediaPlayer? = null
    private var n = 0
    private var preparado = false
    private var preparando = false
    private var pronto = false
    private var quer = false
    private var vw = 0
    private var vh = 0
    private var ult = -1
    private var par = 0

    init { raiz.addView(area, FrameLayout.LayoutParams(0, 0)); raiz.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) h.post { arruma() } } }

    private fun avisa(e: String, id: Int = n) = act.js("if(window.videoEv)videoEv($id,'$e')")

    fun abre(id: Int, nome: String) {
        larga()
        n = id; quer = true
        preparado = false; preparando = false; pronto = false; vw = 0; vh = 0; ult = -1; par = 0
        val f = Server.inst?.arquivo(nome)
        if (f == null) { avisa("erro"); return }
        if (tela == null) troca()
        area.visibility = View.VISIBLE
        arruma()
        val m = MediaPlayer(); mp = m
        try {
            m.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
            m.setOnPreparedListener { if (it === mp) {
                preparado = true; vw = it.videoWidth; vh = it.videoHeight; arruma(); it.setVolume(0f, 0f)
                if (quer) try { it.start() } catch (e: Exception) { }
            } }
            m.setOnVideoSizeChangedListener { p, w, a -> if (p === mp && w > 0 && a > 0) { vw = w; vh = a; arruma() } }
            m.setOnInfoListener { p, o, _ -> if (p === mp && o == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START) mostrou(); false }
            m.setOnCompletionListener { if (it === mp && preparado) { par = 0; if (vw > 0) avisa("fim") else avisa("erro") } }
            m.setOnErrorListener { p, _, _ -> if (p === mp) { val i = n; larga(); avisa("erro", i) }; true }
            FileInputStream(f).use { m.setDataSource(it.fd) }
            comeca()
        } catch (e: Exception) { larga(); avisa("erro", id); return }
        h.removeCallbacks(olho); h.postDelayed(olho, 500)
    }

    private fun mostrou() { if (!pronto) { pronto = true; avisa("pronto") } }

    /** O vídeo só começa a ser lido quando a tela dele existe. */
    private fun comeca() {
        val m = mp ?: return; val s = superficie ?: return
        try { m.setSurface(s); if (!preparando) { preparando = true; m.prepareAsync() } } catch (e: Exception) { val i = n; larga(); avisa("erro", i) }
    }

    /** Travou? 15 segundos sem abrir ou 10 parado no mesmo ponto: a página pula para o próximo. */
    private val olho = object : Runnable {
        override fun run() {
            val m = mp ?: return
            if (quer) {
                val p = if (preparado) try { m.currentPosition } catch (e: Exception) { -1 } else -1
                if (preparado && !pronto && vw > 0 && p > 400) mostrou()
                if (preparado && vw == 0 && p > 3000) { val i = n; larga(); avisa("erro", i); return } // só o som abriu
                if (p == ult) par++ else { par = 0; ult = p }
                if (par >= if (preparado) 20 else 30) { val i = n; larga(); avisa("erro", i); return }
            }
            h.postDelayed(this, 500)
        }
    }

    private fun troca() {
        area.removeAllViews(); superficie = null
        val v = SurfaceView(act).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(q: SurfaceHolder) { superficie = q.surface; comeca() }
                override fun surfaceChanged(q: SurfaceHolder, f: Int, w: Int, a: Int) { }
                override fun surfaceDestroyed(q: SurfaceHolder) { superficie = null; perdeu() }
            })
        }
        tela = v
        area.addView(v, FrameLayout.LayoutParams(-1, -1, Gravity.CENTER))
    }

    /** Outro app passou na frente e o Android tirou a tela do vídeo: a página abre de novo na volta. */
    private fun perdeu() { if (mp != null) { val i = n; larga(); avisa("perdeu", i) } }

    /** Cobre a tela toda, sem deformar. */
    private fun arruma() {
        val w = raiz.width; val a = raiz.height; if (w == 0 || a == 0) return
        area.layoutParams = FrameLayout.LayoutParams(w, a)
        val s = if (vw == 0 || vh == 0) 0.0 else maxOf(w.toDouble() / vw, a.toDouble() / vh)
        tela?.layoutParams = if (s == 0.0) FrameLayout.LayoutParams(w, a, Gravity.CENTER)
            else FrameLayout.LayoutParams(Math.round(vw * s).toInt(), Math.round(vh * s).toInt(), Gravity.CENTER)
    }

    fun pausa() { quer = false; try { mp?.let { if (preparado && it.isPlaying) it.pause() } } catch (e: Exception) { } }
    fun toca() { quer = true; par = 0; try { mp?.let { if (preparado) it.start() } } catch (e: Exception) { } }
    fun deNovo() { quer = true; par = 0; try { mp?.let { if (preparado) { it.seekTo(0); it.start() } } } catch (e: Exception) { val i = n; larga(); avisa("perdeu", i) } }
    val vivo get() = mp != null

    private fun larga() { val m = mp; mp = null; preparado = false; if (m != null) try { m.release() } catch (e: Exception) { } }

    fun para(id: Int) { if (id != 0 && id != n) return; larga(); h.removeCallbacks(olho); area.visibility = View.GONE }
}
