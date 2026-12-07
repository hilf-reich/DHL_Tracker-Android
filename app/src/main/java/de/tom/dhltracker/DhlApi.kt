package de.tom.dhltracker

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class TrackResult(
    val status: String,
    val description: String,
    val time: String,
    val events: List<String>,
    val delivered: Boolean
)

object DhlApi {

    fun track(number: String, apiKey: String): Result<TrackResult> = runCatching {
        val q = URLEncoder.encode(number, "UTF-8")
        val url = URL("https://api-eu.dhl.com/track/shipments?trackingNumber=$q&language=de")
        val conn = url.openConnection() as HttpURLConnection
        conn.setRequestProperty("DHL-API-Key", apiKey)
        conn.setRequestProperty("Accept", "application/json")
        conn.connectTimeout = 10_000
        conn.readTimeout = 10_000

        try {
            when (val http = conn.responseCode) {
                200 -> parse(conn.inputStream.bufferedReader().readText())
                401 -> error("API-Key ungültig")
                404 -> error("Keine Sendung zu dieser Nummer gefunden")
                429 -> error("Zu viele Anfragen, bitte später erneut versuchen")
                else -> error("DHL-Fehler (HTTP $http)")
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parse(body: String): TrackResult {
        val s = JSONObject(body).getJSONArray("shipments").getJSONObject(0)
        val st = s.optJSONObject("status")
        val ev = s.optJSONArray("events")
        val events = mutableListOf<String>()
        if (ev != null) {
            for (i in 0 until ev.length()) {
                val e = ev.getJSONObject(i)
                val place = e.optJSONObject("location")
                    ?.optJSONObject("address")
                    ?.optString("addressLocality", "") ?: ""
                val text = e.optString("description", e.optString("status", ""))
                val line = "${fmt(e.optString("timestamp"))}  $text" +
                    if (place.isNotBlank()) " ($place)" else ""
                events += line
            }
        }
        return TrackResult(
            status = st?.optString("status", "Unbekannt") ?: "Unbekannt",
            description = st?.optString("description", "") ?: "",
            time = fmt(st?.optString("timestamp", "") ?: ""),
            events = events,
            delivered = st?.optString("statusCode", "") == "delivered"
        )
    }

    private fun fmt(ts: String) = ts.replace("T", " ").take(16)
}
