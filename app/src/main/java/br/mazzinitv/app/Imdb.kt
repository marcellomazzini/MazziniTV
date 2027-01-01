package br.mazzinitv.app

import android.content.Context
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * A nota do IMDb. Ele publica todo dia um arquivo com as notas (datasets.imdbws.com), de graça para uso pessoal e não comercial.
 * A TV baixa uma vez por semana e guarda só o número do título e a nota, em ordem, para achar sem abrir tudo.
 */
class Imdb(ctx: Context) {
    private val arq = File(ctx.filesDir, "imdb.bin")
    @Volatile private var baixando = false
    private var espera = 0L

    /** Se as notas já estão na TV. Sem elas, ou com elas velhas, começa a baixar por trás. */
    @Synchronized fun pronto(): Boolean {
        val agora = System.currentTimeMillis(); val velho = !arq.exists() || agora - arq.lastModified() > 7 * 86_400_000L
        if (velho && !baixando && agora > espera) {
            baixando = true
            Thread {
                try {
                    val h = URL("https://datasets.imdbws.com/title.ratings.tsv.gz").openConnection() as HttpURLConnection
                    h.connectTimeout = 15000; h.readTimeout = 30000
                    try { if (h.responseCode in 200..299) monta(h.inputStream) else throw Exception() } finally { h.disconnect() }
                } catch (e: Throwable) { espera = System.currentTimeMillis() + 30 * 60_000L }
                baixando = false
            }.apply { priority = Thread.MIN_PRIORITY }.start()
        }
        return arq.exists()
    }

    fun monta(i: InputStream) {
        var l = LongArray(200_000); var n = 0
        GZIPInputStream(i, 65536).bufferedReader().useLines { x -> x.forEach { s ->
            // tt0111161 <tab> 9.3 <tab> 3000000. Com menos de 50 votos, a nota não diz nada.
            val a = s.indexOf('\t'); val b = s.indexOf('\t', a + 1)
            if (a > 2 && b > 0 && s.startsWith("tt")) {
                val id = s.substring(2, a).toLongOrNull(); val nota = s.substring(a + 1, b).toFloatOrNull(); val votos = s.substring(b + 1).trim().toIntOrNull() ?: 0
                if (id != null && nota != null && votos >= 50) { if (n == l.size) l = l.copyOf(n * 2); l[n++] = id * 256 + Math.round(nota * 10) }
            } } }
        if (n == 0) throw Exception()
        java.util.Arrays.sort(l, 0, n)
        val t = File(arq.path + ".novo")
        t.outputStream().buffered(65536).use { o -> for (k in 0 until n) { val v = l[k]; for (d in 32 downTo 0 step 8) o.write((v shr d).toInt() and 255) } }
        t.renameTo(arq)
    }

    /** De 1 a 10, ou nada se o título não tem nota. */
    fun nota(tt: String): Double? {
        val id = tt.removePrefix("tt").toLongOrNull() ?: return null
        if (!pronto()) return null
        return try { RandomAccessFile(arq, "r").use { f ->
            var a = 0L; var b = f.length() / 5 - 1; val x = ByteArray(5)
            while (a <= b) {
                val m = (a + b) / 2; f.seek(m * 5); f.readFully(x)
                val v = x.fold(0L) { s, y -> (s shl 8) or (y.toLong() and 255) }; val k = v shr 8
                if (k == id) return (v and 255) / 10.0
                if (k < id) a = m + 1 else b = m - 1
            }
            null } } catch (e: Exception) { null }
    }
}
