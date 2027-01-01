package br.mazzinitv.app

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Botão Home na Fire TV. Ela não aceita outro launcher como padrão, então um serviço de acessibilidade percebe
 * quando a tela inicial da Amazon aparece e põe o Mazzini TV por cima.
 *
 * O caminho principal é o app Home Redirect (github.com/Home-Redirect/firetv-home-redirect, licença MIT), que pega o botão
 * antes da Fire TV. Com ele instalado, o serviço daqui se desliga, para os dois não disputarem o botão.
 */
object Casa {
    private const val PERMISSAO = "android.permission.WRITE_SECURE_SETTINGS"
    val regra = Regra()
    /** O serviço está rodando de verdade. Há Fire TV que só o inicia depois de reiniciar, mesmo já estando na lista. */
    @Volatile var rodando = false

    private fun nome(c: Context) = ComponentName(c, CasaServico::class.java)
    private fun lista(c: Context): List<String> =
        (Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: "").split(':').filter { it.isNotBlank() }
    private fun ehNosso(c: Context, s: String) = ComponentName.unflattenFromString(s) == nome(c)

    const val REDIRECT = "app.homeredirect.tv"
    /** 0: o Home Redirect não está instalado. 1: instalado, mas desligado. 2: ligado. */
    fun redirect(c: Context): Int = try {
        c.packageManager.getPackageInfo(REDIRECT, 0)
        if (lista(c).any { it.startsWith("$REDIRECT/") }) 2 else 1
    } catch (e: Exception) { 0 }

    fun pode(c: Context) = c.checkSelfPermission(PERMISSAO) == PackageManager.PERMISSION_GRANTED
    fun ligado(c: Context): Boolean = try { lista(c).any { ehNosso(c, it) } } catch (e: Exception) { false }

    /** Liga ou desliga conforme o painel, sem mexer nos outros serviços (como o VoiceView). Precisa da permissão dada uma vez por ADB. */
    @Synchronized fun acerta(c: Context) {
        if (!Musica.fire || !pode(c)) return
        try {
            val quer = Ligou.opcao(c, "casa") && redirect(c) == 0; val l = lista(c)
            if (quer == l.any { ehNosso(c, it) }) return
            val nova = l.filter { !ehNosso(c, it) } + (if (quer) listOf(nome(c).flattenToString()) else emptyList())
            Settings.Secure.putString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, nova.joinToString(":"))
            if (nova.isNotEmpty()) Settings.Secure.putInt(c.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
        } catch (e: Exception) { }
    }

    /**
     * Quando abrir por cima. Separada do Android para poder ser testada.
     * A Fire OS abre as Configurações mostrando antes a tela inicial dela. Por isso, vindo do Mazzini TV ou das Configurações,
     * é preciso esperar um pouco e desistir se outra tela da Amazon aparecer. Vindo de um app, não há o que esperar.
     */
    class Regra {
        private var podeSerAjuste = true
        private var livre = false
        private var calado = 0L
        private val vezes = ArrayDeque<Long>()

        /** A pessoa pediu a tela da Amazon (ícone Home): fica nela até voltar ao Mazzini TV ou a TV acordar de novo. */
        fun libera() { livre = true }
        fun voltou() { livre = false; podeSerAjuste = true }
        /** Um app comum foi aberto por aqui: o próximo Home pode voltar na hora. */
        fun abriuApp() { podeSerAjuste = false }
        /** Outra tela da Amazon (configurações, busca, detalhes) veio para a frente. */
        fun outraTela() { podeSerAjuste = true }

        /** A tela inicial da Amazon apareceu: quantos milissegundos esperar para abrir por cima, ou -1 para não abrir. */
        fun casa(agora: Long): Long = if (livre || agora < calado) -1 else if (podeSerAjuste) ESPERA else 0

        /** Trava de segurança: se abrir muitas vezes seguidas, deixa a tela da Amazon em paz por um minuto. */
        fun abriu(agora: Long) {
            vezes.addLast(agora)
            while (vezes.isNotEmpty() && agora - vezes.first() > 10_000) vezes.removeFirst()
            if (vezes.size >= 6) { calado = agora + 60_000; vezes.clear() }
        }
    }
    const val ESPERA = 550L
}

/** Recebe só o nome da tela que abriu, e só das telas da Amazon. Não lê o conteúdo de nenhuma. */
class CasaServico : AccessibilityService() {
    private val h = Handler(Looper.getMainLooper())
    private var esperando = false
    private val launcher = "com.amazon.tv.launcher"
    private val abre = Runnable {
        esperando = false
        if (MainActivity.inst?.naFrente == true) return@Runnable
        Casa.regra.abriu(SystemClock.elapsedRealtime())
        try { startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION)) } catch (e: Exception) { }
    }

    override fun onServiceConnected() {
        Casa.rodando = true
        serviceInfo = serviceInfo.apply { packageNames = arrayOf(launcher, "com.amazon.tv.settings", "com.amazon.tv.settings.v2", "com.android.tv.settings") }
    }

    override fun onAccessibilityEvent(e: AccessibilityEvent) {
        if (!Musica.fire || e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = e.packageName?.toString() ?: return; val tela = e.className?.toString() ?: ""
        // O nome completo muda entre versões da Fire OS (HomeActivity, HomeActivity_vNext...).
        if (p != launcher || !tela.startsWith("$launcher.ui.HomeActivity")) { desiste(); Casa.regra.outraTela(); return }
        if (esperando || !Ligou.opcao(this, "casa") || Casa.redirect(this) != 0) return
        val t = Casa.regra.casa(SystemClock.elapsedRealtime())
        if (t >= 0) { esperando = true; h.postDelayed(abre, t) }
    }

    private fun desiste() { esperando = false; h.removeCallbacks(abre) }
    override fun onInterrupt() { desiste() }
    override fun onUnbind(i: Intent?): Boolean { Casa.rodando = false; return super.onUnbind(i) }
    override fun onDestroy() { Casa.rodando = false; desiste(); super.onDestroy() }
}
