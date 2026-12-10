package com.industrial.simulator.cabinet

import kotlinx.serialization.Serializable

/** Sizes in mm. Typical teaching values, not a specific manufacturer's data. */
enum class Kind(val title: String, val w: Int, val h: Int) {
    RAIL("ریل DIN", 300, 35), DUCT("داکت", 300, 40),
    MCB1("مینیاتوری ۱پل", 18, 85), MCB3("مینیاتوری ۳پل", 54, 85),
    CONTACTOR("کنتاکتور", 45, 80), THERMAL("بی‌متال", 45, 70),
    TIMER("تایمر", 18, 90), TERMINAL("ترمینال", 6, 45);
    val isDevice get() = this != RAIL && this != DUCT
}

@Serializable
data class Item(val id: Int, val kind: Kind, val x: Int, val y: Int, val length: Int = kind.w, val vertical: Boolean = false) {
    val w get() = if (vertical) kind.h else length
    val h get() = if (vertical) length else kind.h
    /** True when the two rectangles are closer than [gap] mm. */
    fun near(o: Item, gap: Int) = x < o.x + o.w + gap && o.x < x + w + gap && y < o.y + o.h + gap && o.y < y + h + gap
}

@Serializable
data class Cabinet(
    val width: Int = 400, val height: Int = 500,
    val deviceGap: Int = 0, val ductGap: Int = 20,
    val items: List<Item> = emptyList(),
) {
    fun outside() = items.filter { it.x < 0 || it.y < 0 || it.x + it.w > width || it.y + it.h > height }.map { it.id }.toSet()

    /** Devices that overlap or are too close to another device or a duct. */
    fun conflicts(): Set<Int> {
        val bad = mutableSetOf<Int>()
        for (a in items.filter { it.kind.isDevice }) for (b in items) {
            if (a.id == b.id || b.kind == Kind.RAIL) continue
            if (a.near(b, if (b.kind == Kind.DUCT) ductGap else deviceGap)) { bad += a.id; bad += b.id }
        }
        return bad
    }

    /** Share of the mounting plate covered by devices and ducts (percent). */
    fun occupancy() = items.filter { it.kind != Kind.RAIL }.sumOf { it.w * it.h } * 100 / (width * height)

    fun add(kind: Kind): Cabinet {
        val len = if (kind.isDevice) kind.w else minOf(kind.w, width - 20)
        return copy(items = items + Item((items.maxOfOrNull { it.id } ?: 0) + 1, kind, 10, 10, len))
    }

    fun change(id: Int, f: (Item) -> Item) = copy(items = items.map { if (it.id == id) f(it) else it })
}
