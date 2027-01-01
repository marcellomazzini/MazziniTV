package br.mazzinitv.app

/** Tira o fundo da imagem de um app e deixa só o desenho, em branco, para todos combinarem na tela Todos os apps. */
object Branco {
    private fun dist(a: Int, b: Int): Int {
        val r = (a shr 16 and 255) - (b shr 16 and 255); val g = (a shr 8 and 255) - (b shr 8 and 255); val z = (a and 255) - (b and 255)
        return Math.sqrt((r * r * 2 + g * g * 4 + z * z * 3) / 3.0).toInt()
    }
    /** A cor que mais aparece e a parte que ela ocupa. */
    private fun comum(px: IntArray, quais: (Int) -> Boolean): Pair<Int, Double> {
        val n = HashMap<Int, IntArray>(); var t = 0
        for (i in px.indices) if (quais(i)) { val p = px[i]; t++; val k = (p shr 20 and 15 shl 8) or (p shr 12 and 15 shl 4) or (p shr 4 and 15)
            val s = n.getOrPut(k) { IntArray(4) }; s[0]++; s[1] += p shr 16 and 255; s[2] += p shr 8 and 255; s[3] += p and 255 }
        val m = n.values.maxByOrNull { it[0] } ?: return 0 to 0.0
        val c = (m[1] / m[0] shl 16) or (m[2] / m[0] shl 8) or (m[3] / m[0]); var perto = 0
        for (i in px.indices) if (quais(i) && dist(px[i], c) < 40) perto++
        return c to perto / t.toDouble()
    }

    /** Os pontos em branco, com a transparência certa, ou nada se não der para separar o desenho do fundo (foto, degradê forte). */
    fun extrai(px: IntArray, w: Int, h: Int): IntArray? {
        val cheio = { i: Int -> px[i] ushr 24 > 200 }; var nc = 0; for (i in px.indices) if (cheio(i)) nc++
        if (nc < px.size / 60) return null
        val borda = Math.max(2, h / 16); val naBorda = { i: Int -> val x = i % w; val y = i / w; x < borda || y < borda || x >= w - borda || y >= h - borda }
        val vazado = nc < px.size * .88
        // Com transparência, pode ser um desenho solto ou uma plaquinha de cor com o desenho dentro.
        val (fundo, parte) = if (vazado) comum(px, cheio) else comum(px) { naBorda(it) }
        val placa = !vazado || (parte > .45 && nc > px.size * .4)
        if (!vazado && parte < .7) return null
        val o = IntArray(px.size); var soma = 0L
        for (i in px.indices) { val a = px[i] ushr 24
            val v = if (placa) a * ((dist(px[i], fundo) - 34).coerceIn(0, 90)) / 90 else a
            o[i] = (v shl 24) or 0xFFFFFF; soma += v }
        val cobre = soma / 255.0 / px.size
        return if (cobre < .008 || cobre > .62) null else o
    }

    /** O retângulo que o desenho ocupa: esquerda, topo, direita e base. */
    fun caixa(o: IntArray, w: Int): IntArray {
        var x0 = w; var y0 = o.size / w; var x1 = 0; var y1 = 0
        for (i in o.indices) if (o[i] ushr 24 > 40) { val x = i % w; val y = i / w; if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y }
        return intArrayOf(x0, y0, x1 + 1, y1 + 1)
    }
}
