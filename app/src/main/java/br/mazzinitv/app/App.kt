package br.mazzinitv.app

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        try { Server(this).start(30_000, false) } catch (e: Exception) { e.printStackTrace() }
        try { Casa.acerta(this) } catch (e: Exception) { }
        try { Ligou.vigia(this) } catch (e: Exception) { }
        android.os.Handler(mainLooper).postDelayed({ Icone.renova(this) }, 15_000)
    }
}
