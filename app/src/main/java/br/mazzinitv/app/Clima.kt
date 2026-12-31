package br.mazzinitv.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** Clima da cidade escolhida no painel (MET Norway, CC BY 4.0; cidade pelo OpenStreetMap). Fica guardado na TV por 3 horas ou mais. */
class Clima(ctx: Context) {
    private val climaFile = File(ctx.filesDir, "clima.json")
    private val geoFile = File(ctx.filesDir, "geo.json")
    private var climaRetry = 0L

    private fun read(f: File): JSONObject = try { JSONObject(f.readText()) } catch (e: Throwable) { JSONObject() }

    @Synchronized
    fun clima(cidade: String): JSONObject {
        val city = cidade.trim()
        if (city.isEmpty()) return JSONObject()
        val now = System.currentTimeMillis()
        var cache = read(climaFile)
        val same = cache.optString("cidade") == city
        if ((!same || !cache.has("dias") || now > cache.optLong("ate")) && now > climaRetry || (!same && climaRetry - now > 60_000)) {
            try {
                var geo = read(geoFile)
                if (geo.optString("cidade") != city) {
                    val r = JSONArray(String(Rss.get("https://nominatim.openstreetmap.org/search?format=json&limit=1&accept-language=pt-BR&q=" +
                        URLEncoder.encode(city, "UTF-8")).body, Charsets.UTF_8))
                    if (r.length() == 0) { climaRetry = now + 60_000; return JSONObject().put("erro", "Cidade não encontrada") }
                    val o = r.getJSONObject(0)
                    geo = JSONObject().put("cidade", city).put("lat", o.getString("lat")).put("lon", o.getString("lon"))
                    geoFile.writeText(geo.toString())
                }
                val f = { k: String -> String.format(Locale.US, "%.3f", geo.getString(k).toDouble()) }
                val resp = Rss.get("https://api.met.no/weatherapi/locationforecast/2.0/compact?lat=${f("lat")}&lon=${f("lon")}")
                val ts = JSONObject(String(resp.body, Charsets.UTF_8)).getJSONObject("properties").getJSONArray("timeseries")
                val horas = JSONArray()
                for (i in 0 until minOf(ts.length(), 60)) {
                    val t = ts.getJSONObject(i); val d = t.getJSONObject("data")
                    val s = (d.optJSONObject("next_1_hours") ?: d.optJSONObject("next_6_hours"))
                        ?.optJSONObject("summary")?.optString("symbol_code") ?: ""
                    horas.put(JSONObject().put("t", iso(t.getString("time")))
                        .put("g", d.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")).put("s", s))
                }
                // No mínimo 3 horas de cache, mais alguns minutos para espalhar os pedidos.
                val ate = maxOf(resp.expires, now + 3 * 3600_000L) + (Math.random() * 600_000).toLong()
                cache = JSONObject().put("cidade", city).put("ate", ate).put("horas", horas).put("dias", dias(ts))
                climaFile.writeText(cache.toString())
            } catch (e: Throwable) { climaRetry = now + 5 * 60_000 }
        }
        if (cache.optString("cidade") != city) return JSONObject().put("erro", "Sem internet")
        val hs = cache.optJSONArray("horas") ?: return JSONObject()
        var best: JSONObject? = null
        for (i in 0 until hs.length()) {
            val h = hs.getJSONObject(i)
            if (best == null || Math.abs(h.getLong("t") - now) < Math.abs(best.getLong("t") - now)) best = h
        }
        if (best == null || Math.abs(best.getLong("t") - now) > 4 * 3600_000L) return JSONObject().put("erro", "Sem internet")
        return JSONObject().put("cidade", city.substringBefore(",").trim()).put("graus", Math.round(best.getDouble("g"))).put("codigo", best.optString("s")).put("dias", proximos(cache.optJSONArray("dias"), now))
    }

    private fun dia(t: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date(t))

    /** Mínima, máxima e o tempo do meio do dia, para cada data da previsão. */
    private fun dias(ts: JSONArray): JSONArray {
        val m = LinkedHashMap<String, JSONObject>()
        val cal = java.util.Calendar.getInstance()
        for (i in 0 until ts.length()) {
            val x = ts.getJSONObject(i); val d = x.getJSONObject("data"); val t = iso(x.getString("time"))
            val g = d.getJSONObject("instant").getJSONObject("details").getDouble("air_temperature")
            val o = m.getOrPut(dia(t)) { JSONObject().put("d", dia(t)).put("min", g).put("max", g).put("n", 0).put("s", "").put("dif", 99) }
            o.put("min", minOf(o.getDouble("min"), g)).put("max", maxOf(o.getDouble("max"), g)).put("n", o.getInt("n") + 1)
            val s = (d.optJSONObject("next_6_hours") ?: d.optJSONObject("next_1_hours"))?.optJSONObject("summary")?.optString("symbol_code") ?: ""
            cal.timeInMillis = t
            val dif = Math.abs(cal.get(java.util.Calendar.HOUR_OF_DAY) - 11)
            if (s.isNotEmpty() && dif < o.getInt("dif")) o.put("dif", dif).put("s", s)
        }
        return JSONArray(m.values.filter { it.getInt("n") >= 4 })
    }

    private fun proximos(l: JSONArray?, now: Long): JSONArray {
        val r = JSONArray(); val hoje = dia(now)
        for (i in 0 until (l?.length() ?: 0)) {
            val x = l!!.getJSONObject(i)
            if (x.getString("d") > hoje && r.length() < 3) r.put(JSONObject().put("d", x.getString("d"))
                .put("min", Math.round(x.getDouble("min"))).put("max", Math.round(x.getDouble("max"))).put("s", x.getString("s").replace("_night", "_day")))
        }
        return r
    }

    private fun iso(s: String): Long {
        val f = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US)
        f.timeZone = TimeZone.getTimeZone("UTC")
        return f.parse(s)?.time ?: 0L
    }
}
