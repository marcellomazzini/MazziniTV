package br.mazzinitv.app

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.widget.Toast

object Actions {
    private fun first(ctx: Context, vararg list: Intent): Boolean {
        for (i in list) {
            try {
                // Aberta pela nossa tela, a configuração fica por cima do launcher e o botão Voltar retorna para ele.
                if (ctx !is android.app.Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                ctx.startActivity(i)
                return true
            } catch (e: Exception) { }
        }
        return false
    }

    private fun tv(cls: String) = Intent().setComponent(ComponentName("com.android.tv.settings", cls))
    private fun amz(cls: String) = Intent().setComponent(ComponentName("com.amazon.tv.launcher", cls))
    private fun amzSettings(cls: String) = Intent().setComponent(ComponentName("com.amazon.tv.settings.v2", cls))
    private fun amzOld(cls: String) = Intent().setComponent(ComponentName("com.amazon.tv.settings", cls))

    /** Abre a escolha da tela inicial do Android (Apps padrão). */
    fun homeSettings(ctx: Context) {
        val ok = first(
            ctx,
            Intent(Settings.ACTION_HOME_SETTINGS),
            Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        )
        if (!ok) toast(ctx, "Abra Configurações, Apps, Apps padrão e Tela inicial")
    }

    /** Pede ao Android para tornar este launcher o padrão. */
    fun setDefault(ctx: Context) {
        if (Musica.fire) { toast(ctx, "A Fire TV não permite trocar o launcher. No painel, veja Ajustes, Botão Home e ligar a TV"); return }
        val a = MainActivity.inst
        if (a != null) a.runOnUiThread { a.requestHome() } else homeSettings(ctx)
    }

    /** Volta ao launcher de fábrica: libera a escolha e abre a tela de seleção do Android. */
    @Suppress("DEPRECATION")
    fun factory(ctx: Context) {
        try { ctx.packageManager.clearPackagePreferredActivities(ctx.packageName) } catch (e: Exception) { }
        homeSettings(MainActivity.inst ?: ctx)
        toast(ctx, "Escolha o launcher original da TV na lista. Se não abrir: Configurações, Apps, Apps padrão e Tela inicial")
    }

    fun toast(ctx: Context, msg: String) {
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_LONG).show()
        }
    }

    /** O YouTube da Fire TV é outro aplicativo, feito para a Amazon. */
    fun equivale(pkg: String): String = if (Musica.fire && pkg.startsWith("com.google.android.youtube")) "com.amazon.firetv.youtube" else pkg

    /** O app do ícone não está instalado: abre o equivalente do Android ou a loja. */
    fun semApp(ctx: Context, pkg: String) {
        fun ver(u: String) = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))
        val ok = if (pkg == "@unitv") false else if (Musica.fire && pkg != "@tv") first(ctx, ver(if (pkg == "@arquivos") "amzn://apps/android?s=file%20manager" else "amzn://apps/android?p=" + equivale(pkg)))
        else when (pkg) {
            "@tv" -> first(ctx, Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.Channels.CONTENT_URI))
            "@arquivos" -> first(ctx, Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("content://com.android.externalstorage.documents/root/primary"), "vnd.android.document/root"),
                ver("market://search?q=gerenciador%20de%20arquivos&c=apps"))
            else -> first(ctx, ver("market://details?id=$pkg"), ver("https://play.google.com/store/apps/details?id=$pkg"))
        }
        toast(ctx, when {
            pkg == "@tv" && !ok -> "Esta TV não tem app de TV ao vivo. Use o botão de entrada do controle"
            ok && pkg.startsWith("@") -> return
            ok -> "App não instalado. Instale pela loja"
            else -> "App não instalado nesta TV. Instale ou troque no painel, em Apps"
        })
    }

    fun wifi(ctx: Context) {
        if (Musica.fire && first(ctx, amzSettings("com.amazon.tv.settings.v2.tv.network.NetworkActivity"), amzOld("com.amazon.tv.settings.tv.network.NetworkActivity"))) return
        if (!first(ctx, Intent(Settings.ACTION_WIFI_SETTINGS),
                tv("com.android.tv.settings.connectivity.NetworkActivity"),
                amzSettings("com.amazon.tv.settings.v2.tv.network.NetworkActivity"),
                amzOld("com.amazon.tv.settings.tv.network.NetworkActivity"),
                Intent(Settings.ACTION_SETTINGS)))
            toast(ctx, "Não foi possível abrir o Wi-Fi")
    }

    fun bluetooth(ctx: Context) {
        // Na Fire TV, o atalho comum do Android existe mas não abre nada: ela tem os dela.
        if (Musica.fire) {
            val tela = "tv.controllers_bluetooth_devices.ControllersAndBluetoothActivity"
            if (first(ctx, Intent("com.amazon.device.settings.action.INPUT_DEVICES"), amzSettings("com.amazon.tv.settings.v2.$tela"),
                    Intent("com.amazon.device.settings.action.HURLEY"), amzOld("com.amazon.tv.settings.$tela"))) return
            first(ctx, Intent(Settings.ACTION_SETTINGS))
            toast(ctx, "Abra Configurações, Controles e dispositivos Bluetooth, Outros dispositivos Bluetooth")
            return
        }
        if (!first(ctx, Intent(Settings.ACTION_BLUETOOTH_SETTINGS),
                tv("com.android.tv.settings.accessories.AddAccessoryActivity"),
                tv("com.android.tv.settings.accessories.BluetoothAccessoryActivity"),
                Intent(Settings.ACTION_SETTINGS)))
            toast(ctx, "Não foi possível abrir o Bluetooth")
    }

    fun android(ctx: Context) {
        if (!first(ctx, Intent(Settings.ACTION_SETTINGS), tv("com.android.tv.settings.MainSettings"),
                amzSettings("com.amazon.tv.settings.v2.tv.MainSettingsActivity"),
                amzOld("com.amazon.tv.settings.tv.TvSettingsActivity"),
                Intent("android.settings.SETTINGS")))
            toast(ctx, "Esta TV não deixa abrir as configurações por aqui. Use o botão de configurações do controle")
    }

    /** A tela inicial original da TV (Google TV, Fire TV ou a da marca). */
    fun casaDaTv(ctx: Context) {
        Casa.regra.libera()
        val pm = ctx.packageManager; val h = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        for (r in pm.queryIntentActivities(h, 0)) {
            val a = r.activityInfo
            // A tela "vazia" que o Android usa enquanto liga também se declara como inicial.
            if (a.packageName == ctx.packageName || a.packageName.endsWith(".settings") || a.name.contains("Fallback")) continue
            if (first(ctx, Intent(h).setComponent(ComponentName(a.packageName, a.name)))) return
        }
        toast(ctx, "Não achei outra tela inicial nesta TV")
    }

    /** As entradas HDMI da TV. TV Box e Fire TV Stick não têm nenhuma: eles é que ficam ligados em uma. */
    fun hdmis(ctx: Context): org.json.JSONArray {
        val o = org.json.JSONArray()
        try {
            val m = ctx.getSystemService(Context.TV_INPUT_SERVICE) as? android.media.tv.TvInputManager ?: return o
            // Nem toda marca declara o tipo certo: vale também o nome.
            val l = m.tvInputList.filter { i -> i.isPassthroughInput && i.parentId == null &&
                (i.type == android.media.tv.TvInputInfo.TYPE_HDMI || i.id.contains("hdmi", true) || (i.loadLabel(ctx)?.contains("hdmi", true) ?: false)) }
            for (i in l) o.put(org.json.JSONObject().put("id", i.id).put("nome", nomeHdmi(ctx, i))
                .put("on", try { m.getInputState(i.id) == android.media.tv.TvInputManager.INPUT_STATE_CONNECTED } catch (e: Exception) { false }))
        } catch (e: Throwable) { }
        return o
    }
    private fun nomeHdmi(ctx: Context, i: android.media.tv.TvInputInfo): String {
        val n = i.loadLabel(ctx)?.toString() ?: ""; val c = try { i.loadCustomLabel(ctx)?.toString() ?: "" } catch (e: Throwable) { "" }
        return (if (c.isNotBlank() && c != n) "$n, $c" else n).ifBlank { "HDMI" }
    }

    /** Apps de TV que trocam de entrada quando chamados pelo nome. Sem o nome, algumas marcas ignoram o pedido. */
    private val telasDeTv = listOf("org.droidtv.playtv" to "org.droidtv.playtv.PlayTvActivity",
        "org.droidtv.zapster" to "org.droidtv.zapster.playtv.activity.PlayTvActivity",
        "com.mediatek.wwtv.tvcenter" to "com.mediatek.wwtv.tvcenter.nav.TurnkeyUiMainActivity")

    /** modo: "app" mostra a entrada dentro do Mazzini TV; o resto pede à TV e só usa o próprio app se ela não tiver como. */
    fun hdmi(ctx: Context, id: String, modo: String) {
        if (id.isEmpty()) { toast(ctx, "Este aparelho não tem entrada HDMI. Troque pela entrada no controle da TV"); return }
        val aqui = Intent(ctx, HdmiActivity::class.java).putExtra("id", id)
        if (modo == "app") { first(ctx, aqui); return }
        val u = android.media.tv.TvContract.buildChannelUriForPassthroughInput(id)
        fun ver() = Intent(Intent.ACTION_VIEW, u).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (first(ctx, *telasDeTv.map { ver().setComponent(ComponentName(it.first, it.second)) }.toTypedArray())) return
        if (first(ctx, ver())) return
        first(ctx, aqui)
    }

    /** A loja de apps da TV: Amazon Appstore ou Play Store. */
    fun loja(ctx: Context) {
        val pm = ctx.packageManager
        val l = (if (Musica.fire) listOf("com.amazon.venezia", "com.amazon.appstore") else listOf("com.android.vending"))
            .mapNotNull { pm.getLeanbackLaunchIntentForPackage(it) ?: pm.getLaunchIntentForPackage(it) }
        if (first(ctx, *l.toTypedArray())) return
        if (!first(ctx, Intent(Intent.ACTION_VIEW, android.net.Uri.parse(if (Musica.fire) "amzn://apps/android?s=tv" else "market://search?q=tv&c=apps"))))
            toast(ctx, "Não achei a loja de apps. Escolha outra no painel, em Apps, Topo")
    }

    /** As funções da TV que podem não existir neste aparelho: TV ao vivo e Arquivos. */
    fun tem(ctx: Context): org.json.JSONObject {
        fun abre(i: Intent) = try { ctx.packageManager.queryIntentActivities(i, 0).isNotEmpty() } catch (e: Exception) { false }
        return org.json.JSONObject().put("@tv", abre(Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.Channels.CONTENT_URI)))
            .put("@arquivos", abre(Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse("content://com.android.externalstorage.documents/root/primary"), "vnd.android.document/root")))
    }

    /** Navegadores desta TV: os que abrem qualquer site e os feitos para TV. "padrao" é o escolhido no Android. */
    fun navegadores(ctx: Context): org.json.JSONArray {
        val pm = ctx.packageManager; val o = org.json.JSONArray()
        val site = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://www.example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        val padrao = try { pm.resolveActivity(site, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName } catch (e: Exception) { null }
        val l = try { pm.queryIntentActivities(site, android.content.pm.PackageManager.MATCH_ALL).map { it.activityInfo.packageName } } catch (e: Exception) { emptyList<String>() }
        (l + listOf("com.amazon.cloud9", "com.phlox.tvwebbrowser")).distinct().filter { it != ctx.packageName && it != "android" && abreNav(ctx, it) != null }.forEach {
            o.put(org.json.JSONObject().put("pkg", it).put("nome", try { pm.getApplicationLabel(pm.getApplicationInfo(it, 0)).toString() } catch (e: Exception) { it }).put("padrao", it == padrao)) }
        return o
    }
    private fun abreNav(ctx: Context, p: String): Intent? = ctx.packageManager.let { it.getLeanbackLaunchIntentForPackage(p) ?: it.getLaunchIntentForPackage(p) }

    /** Abre o navegador escolhido; sem escolha, o padrão do Android e depois o primeiro que houver. */
    fun navegador(ctx: Context, pkg: String) {
        val a = navegadores(ctx); val l = (0 until a.length()).map { a.getJSONObject(it) }.sortedByDescending { (if (it.getString("pkg") == pkg) 2 else 0) + (if (it.getBoolean("padrao")) 1 else 0) }
        if (first(ctx, *l.mapNotNull { abreNav(ctx, it.getString("pkg")) }.toTypedArray())) return
        fun ver(u: String) = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(u))
        val ok = if (Musica.fire) first(ctx, ver("amzn://apps/android?p=com.amazon.cloud9")) else first(ctx, ver("market://details?id=com.phlox.tvwebbrowser"))
        toast(ctx, if (ok) "Esta TV não tem navegador. Instale este pela loja" else "Esta TV não tem navegador. Instale um, como o TV Bro")
    }
}
