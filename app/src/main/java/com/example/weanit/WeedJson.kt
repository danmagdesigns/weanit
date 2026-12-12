package com.example.weanit

import org.json.JSONArray
import org.json.JSONObject

// Unknown names (for example from a newer version) are skipped rather than crashing the load.

internal fun WeedSetup.toJson(): JSONObject = JSONObject()
    .put("mainMethod", mainMethod.name)
    .put("tracking", tracking.name)
    .put("stockCheckSkipped", stockCheckSkipped)
    .put("tobaccoOfferAnswered", tobaccoOfferAnswered)
    .put("stock", JSONArray(stock.map { event ->
        JSONObject().put("date", event.date).put("minute", event.minute).put("unit", event.unit.name)
            .put("kind", event.kind.name).put("amount", event.amount).put("price", event.price)
    }))

internal fun JSONObject.readWeedSetup(): WeedSetup {
    val events = optJSONArray("stock") ?: JSONArray()
    return WeedSetup(
        WeedMethod.entries.firstOrNull { it.name == optString("mainMethod") } ?: WeedMethod.OTHER,
        WeedTracking.entries.firstOrNull { it.name == optString("tracking") } ?: WeedTracking.SESSIONS,
        List(events.length()) { events.getJSONObject(it) }.mapNotNull { event ->
            val unit = WeedUnit.entries.firstOrNull { it.name == event.optString("unit") }
            val kind = WeedStockKind.entries.firstOrNull { it.name == event.optString("kind") }
            val amount = event.optDouble("amount").takeIf { it.isFinite() }
            val date = event.optString("date").takeIf(::validDate)
            if (unit == null || kind == null || amount == null || date == null) null
            else WeedStockEvent(date, event.optInt("minute"), unit, kind, amount, event.optDouble("price").takeIf { it.isFinite() })
        },
        optString("stockCheckSkipped").takeIf { it.isNotEmpty() },
        optBoolean("tobaccoOfferAnswered")
    )
}

internal fun WeedDay.toJson(): JSONObject = JSONObject().put("uses", JSONArray(uses.map { use ->
    JSONObject().put("method", use.method?.name).put("amount", use.amount)
}))

internal fun JSONObject.readWeedDay(): WeedDay {
    val uses = optJSONArray("uses") ?: JSONArray()
    return WeedDay(List(uses.length()) { index ->
        val use = uses.getJSONObject(index)
        WeedUse(
            WeedMethod.entries.firstOrNull { it.name == use.optString("method") },
            use.optDouble("amount").takeIf { it.isFinite() }
        )
    })
}
