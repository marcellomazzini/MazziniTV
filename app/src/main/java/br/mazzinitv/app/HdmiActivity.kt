package br.mazzinitv.app

import android.app.Activity
import android.media.tv.TvContract
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout

/** Mostra uma entrada HDMI em tela cheia, sem o app de TV da marca. Voltar fecha. */
class HdmiActivity : Activity() {
    private var tv: TvView? = null

    @Suppress("DEPRECATION")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
        val v = TvView(this); tv = v
        v.setCallback(object : TvView.TvInputCallback() {
            override fun onConnectionFailed(id: String?) = falha("Esta TV não deixa outro app mostrar a HDMI. No painel, volte para “Pela TV”")
            override fun onDisconnected(id: String?) = falha("A HDMI foi desconectada")
            override fun onVideoUnavailable(id: String?, motivo: Int) {
                if (motivo == TvInputManager.VIDEO_UNAVAILABLE_REASON_UNKNOWN) Actions.toast(this@HdmiActivity, "Sem imagem nesta HDMI. Confira se o aparelho está ligado")
            }
        })
        setContentView(FrameLayout(this).apply { setBackgroundColor(android.graphics.Color.BLACK); addView(v, FrameLayout.LayoutParams(-1, -1)) })
    }

    private fun falha(m: String) { Actions.toast(this, m); finish() }

    override fun onStart() {
        super.onStart()
        val id = intent.getStringExtra("id") ?: run { finish(); return }
        try { tv?.tune(id, TvContract.buildChannelUriForPassthroughInput(id)) } catch (e: Exception) { falha("Não foi possível abrir esta HDMI") }
    }
    override fun onStop() { try { tv?.reset() } catch (e: Exception) { }; super.onStop() }
}
