package com.industrial.simulator.cabinet

import kotlinx.serialization.Serializable

/** Sizes in mm. Typical teaching values, not a specific manufacturer's data. */
enum class Kind(val title: String, val w: Int, val h: Int) {
    RAIL("ریل DIN", 300, 35), DUCT("داکت", 300, 40),
    MCB1("مینیاتوری ۱پل", 30, 85), MCB3("مینیاتوری ۳پل", 80, 85),
    CONTACTOR("کنتاکتور", 62, 80), THERMAL("بی‌متال", 90, 65),
    TIMER("تایمر", 74, 80), TERMINAL("ترمینال", 20, 45);
    val isDevice get() = this != RAIL && this != DUCT
}

@Serializable
data class Item(val id: Int, val kind: Kind, val x: Int, val y: Int, val length: Int = kind.w, val vertical: Boolean = false,
    val rail: Int? = null, val flipped: Boolean = false) {
    private val span get() = if (kind.isDevice) kind.w else length
    val w get() = if (vertical) kind.h else span
    val h get() = if (vertical) span else kind.h
    /** True when the two rectangles are closer than [gap] mm. */
    fun near(o: Item, gap: Int) = x < o.x + o.w + gap && o.x < x + w + gap && y < o.y + o.h + gap && o.y < y + h + gap
}

@Serializable
data class Link(val a: Int, val b: Int)

@Serializable
data class Cabinet(
    val width: Int = 400, val height: Int = 500,
    val deviceGap: Int = 0, val ductGap: Int = 20,
    val items: List<Item> = emptyList(),
    val wires: List<Link> = emptyList(),
) {
    fun outside() = items.filter { it.x < 0 || it.y < 0 || it.x + it.w > width || it.y + it.h > height }.map { it.id }.toSet()

    /** Devices that overlap or are too close to another device or a duct. */
    fun conflicts(): Set<Int> {
        val bad = mutableSetOf<Int>()
        for (a in items.filter { it.kind.isDevice }) for (b in items) {
            if (a.id == b.id || b.kind == Kind.RAIL) continue
            if (a.near(b, if (b.kind == Kind.DUCT) 0 else deviceGap)) { bad += a.id; bad += b.id }
        }
        return bad
    }

    /** Share of the mounting plate covered by devices and ducts (percent). */
    fun occupancy() = items.filter { it.kind != Kind.RAIL }.sumOf { it.w * it.h } * 100 / (width * height)

    fun item(id: Int?) = items.firstOrNull { it.id == id }

    /** Centres a device on [r] at position [along] (its left/top edge), kept within the rail. */
    private fun mount(d: Item, r: Item, along: Int): Item {
        val m = d.copy(vertical = r.vertical, rail = r.id)
        return if (r.vertical) m.copy(x = r.x + r.w / 2 - m.w / 2, y = along.coerceIn(r.y, maxOf(r.y, r.y + r.h - m.h)))
        else m.copy(x = along.coerceIn(r.x, maxOf(r.x, r.x + r.w - m.w)), y = r.y + r.h / 2 - m.h / 2)
    }

    /** Devices can only be added onto a rail; returns this unchanged when no rail has room. */
    fun add(kind: Kind, preferred: Int? = null): Cabinet {
        val id = (items.maxOfOrNull { it.id } ?: 0) + 1
        if (!kind.isDevice) {
            val y = 40 + 120 * items.count { it.kind == kind }
            return copy(items = items + Item(id, kind, 30, y, minOf(kind.w, width - 60)))
        }
        for (r in items.filter { it.kind == Kind.RAIL }.sortedBy { it.id != preferred }) {
            val start = if (r.vertical) r.y else r.x
            for (p in start..(start + r.length - kind.w)) {
                val d = mount(Item(id, kind, 0, 0), r, p)
                if (items.none { it.rail == r.id && d.near(it, deviceGap) }) return copy(items = items + d)
            }
        }
        return this
    }

    /** Moves an item to (x, y). A device slides along its rail and jumps to another rail only within 30 mm of it. */
    fun move(id: Int, x: Int, y: Int): Cabinet {
        val i = item(id) ?: return this
        if (i.kind.isDevice) {
            val cx = x + i.w / 2
            val cy = y + i.h / 2
            val r = items.firstOrNull {
                it.kind == Kind.RAIL && it.id != i.rail && cx in it.x - 30..it.x + it.w + 30 && cy in it.y - 12..it.y + it.h + 12
            } ?: item(i.rail) ?: return this
            val m = mount(i, r, if (r.vertical) y else x)
            return copy(items = items.map { if (it.id == id) m else it })
        }
        return replace(i.copy(x = x, y = y))
    }

    /** Replaces a rail or duct; devices mounted on a rail follow it. */
    private fun replace(n: Item): Cabinet {
        val old = item(n.id) ?: return this
        return copy(items = items.map {
            when {
                it.id == n.id -> n
                it.rail == n.id -> mount(it, n, if (n.vertical) n.y + (if (old.vertical) it.y - old.y else it.x - old.x)
                    else n.x + (if (old.vertical) it.y - old.y else it.x - old.x))
                else -> it
            }
        })
    }

    fun rotate(id: Int): Cabinet {
        val i = item(id) ?: return this
        return if (i.kind.isDevice) copy(items = items.map { if (it.id == id) it.copy(flipped = !it.flipped) else it })
        else replace(i.copy(vertical = !i.vertical))
    }

    fun resize(id: Int, delta: Int): Cabinet {
        val i = item(id) ?: return this
        return replace(i.copy(length = (i.length + delta).coerceIn(50, 2000)))
    }

    fun remove(id: Int) = copy(
        items = items.filter { it.id != id && it.rail != id },
    ).let { c -> c.copy(wires = c.wires.filter { c.item(it.a) != null && c.item(it.b) != null }) }
}
