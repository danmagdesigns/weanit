package com.example.weanit

import org.json.JSONArray
import org.json.JSONObject

private fun JSONObject.number(key: String) = optDouble(key).takeIf { it.isFinite() }
private fun JSONObject.integer(key: String) = optInt(key, -1).takeIf { it >= 0 }
private fun JSONObject.long(key: String) = optLong(key, -1).takeIf { it >= 0 }
private fun JSONObject.string(key: String) = optString(key, "").takeIf { it.isNotBlank() && !isNull(key) }
private fun <T> JSONObject.items(key: String, read: (JSONObject) -> T): List<T> {
    val array = optJSONArray(key) ?: return emptyList()
    return List(array.length()) { read(array.getJSONObject(it)) }
}

internal fun VapeSetup.toJson() = JSONObject()
    .put("supply", supply.name).put("device", device).put("typicalPuffs", typicalPuffs)
    .put("usualSpend", usualSpend).put("selected", selected)
    .put("minimumGap", minimumGap).put("freeFrom", freeFrom).put("freeTo", freeTo)
    .put("purchases", JSONArray(purchases.map { JSONObject().put("date", it.date).put("price", it.price) }))
    .put("products", JSONArray(products.map { p ->
        JSONObject().put("name", p.name).put("flavour", p.flavour).put("mg", p.mg).put("ml", p.ml)
            .put("usualDays", p.usualDays).put("spares", p.spares).put("opened", p.opened)
            .put("packCount", p.packCount).put("packPrice", p.packPrice).put("openingDateKnown", p.openingDateKnown).put("openedMinute", p.openedMinute)
            .put("cycles", JSONArray(p.cycles.map { JSONObject().put("opened", it.opened).put("finished", it.finished)
                .put("sessions", it.sessions).put("puffs", it.puffs).put("finishedMinute", it.finishedMinute)
                .put("productLabel", it.productLabel).put("openingKnown", it.openingKnown) }))
    }))

internal fun JSONObject.readVapeSetup() = VapeSetup(
    VapeSupply.valueOf(getString("supply")), optString("device"), integer("typicalPuffs"), number("usualSpend"),
    items("products") { p ->
        VapeProduct(p.getString("name"), p.optString("flavour"), p.number("mg"), p.number("ml"),
            p.number("usualDays"), p.integer("spares"), p.string("opened"),
            p.items("cycles") { VapeCycle(it.getString("opened"), it.getString("finished"), it.integer("sessions"), it.long("puffs"), it.integer("finishedMinute"), it.string("productLabel"), it.optBoolean("openingKnown", true)) },
            p.integer("packCount"), p.number("packPrice"), p.optBoolean("openingDateKnown", true), p.integer("openedMinute"))
    }, optInt("selected"),
    items("purchases") { VapePurchase(it.getString("date"), it.getDouble("price")) },
    integer("minimumGap"), integer("freeFrom"), integer("freeTo")
)

internal fun VapeDay.toJson() = JSONObject()
    .put("roughSessions", roughSessions).put("roughPuffs", roughPuffs).put("counter", counterPuffs)
    .put("within", withinPlan).put("liquidMl", liquidMl).put("planned", planned)
    .put("entries", JSONArray(entries.map {
        JSONObject().put("start", it.start).put("end", it.end).put("sessions", it.sessions)
            .put("puffs", it.puffs).put("label", it.productLabel).put("estimated", it.estimated).put("fromCounter", it.fromCounter).put("productIndex", it.productIndex)
    }))

internal fun JSONObject.readVapeDay() = VapeDay(
    items("entries") {
        VapeEntry(it.getInt("start"), it.getInt("end"), it.getInt("sessions"), it.long("puffs"),
            it.string("label"), it.optBoolean("estimated"), it.optBoolean("fromCounter"), it.integer("productIndex"))
    },
    integer("roughSessions"), long("roughPuffs"), long("counter"),
    if (isNull("within")) null else optBoolean("within"), number("liquidMl"), optBoolean("planned")
)
