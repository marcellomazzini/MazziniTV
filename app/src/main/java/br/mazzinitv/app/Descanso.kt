package br.mazzinitv.app

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.dreams.DreamService
import android.webkit.WebView

/**
 * O descanso de tela do Mazzini TV como descanso do próprio Android, para valer também com outro app aberto.
 * Dentro da tela inicial, quem mostra é a própria página (tv.html), sem precisar disto.
 */
class Descanso : DreamService() {
    private var web: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // Algum app está tocando filme ou música: o descanso não entra por cima. Segura a tela acesa por 10 minutos antes de sair,
        // porque o Android desligaria a TV ao ver o descanso terminar sozinho. Depois disso ele tenta de novo.
        val som = getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager
        if (som?.isMusicActive == true) {
            @Suppress("DEPRECATION")
            try { (getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).newWakeLock(android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK or android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP or android.os.PowerManager.ON_AFTER_RELEASE, "mazzini:filme").acquire(600_000L) } catch (e: Exception) { }
            finish(); return
        }
        isInteractive = false; isFullscreen = true
        web = try { WebView(this).apply {
            setBackgroundColor(0xFF000000.toInt()); isFocusable = false
            settings.javaScriptEnabled = true; settings.domStorageEnabled = true; settings.mediaPlaybackRequiresUserGesture = false; settings.textZoom = 100
            loadUrl("http://127.0.0.1:${Server.PORTA}/descanso")
        } } catch (e: Exception) { null }
        web?.let { setContentView(it) } ?: finish()
    }

    override fun onDetachedFromWindow() { web?.let { it.loadUrl("about:blank"); it.destroy() }; web = null; super.onDetachedFromWindow() }

    companion object {
        private fun nome(c: Context) = ComponentName(c, Descanso::class.java).flattenToShortString()
        private fun pode(c: Context) = c.checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS") == PackageManager.PERMISSION_GRANTED
        fun ativo(c: Context) = try { (Settings.Secure.getString(c.contentResolver, "screensaver_components") ?: "").contains(c.packageName + "/") } catch (e: Exception) { false }

        /** O descanso que a TV usava antes deste, para o painel ensinar a voltar. */
        fun antes(c: Context): String {
            val p = c.getSharedPreferences("descanso", Context.MODE_PRIVATE)
            val v = try { Settings.Secure.getString(c.contentResolver, "screensaver_components") ?: "" } catch (e: Exception) { "" }
            if (Regex("[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+").matches(v) && !v.startsWith(c.packageName + "/") && v != p.getString("antes", "")) p.edit().putString("antes", v).apply()
            return p.getString("antes", "") ?: ""
        }

        /** Com a permissão dada por ADB, liga sozinho. Sem ela, abre a escolha de descanso de tela do Android. */
        fun ativa(c: Context): Boolean {
            if (pode(c)) try {
                for (k in listOf("screensaver_components", "screensaver_default_component")) Settings.Secure.putString(c.contentResolver, k, nome(c))
                Settings.Secure.putInt(c.contentResolver, "screensaver_enabled", 1)
                if (ativo(c)) { Actions.toast(c, "Descanso de tela do Mazzini TV ligado"); return true }
            } catch (e: Exception) { }
            if (!Musica.fire) for (a in listOf(Settings.ACTION_DREAM_SETTINGS, Settings.ACTION_DISPLAY_SETTINGS)) try { c.startActivity(Intent(a).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true } catch (e: Exception) { }
            Actions.toast(c, "Esta TV não deixa escolher por aqui. Veja o passo a passo no painel"); return false
        }
    }
}
