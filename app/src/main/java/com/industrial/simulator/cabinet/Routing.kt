package com.industrial.simulator.cabinet

import kotlin.math.hypot

data class P(val x: Float, val y: Float)

private fun Item.start() = if (vertical) P(x + w / 2f, y.toFloat()) else P(x.toFloat(), y + h / 2f)
private fun Item.end() = if (vertical) P(x + w / 2f, (y + h).toFloat()) else P((x + w).toFloat(), y + h / 2f)

/**
 * Wire path from device [a] to [b]: a short lead leaving each device at right angles to its rail (never
 * crossing another rail), then duct centre lines only. [fa], [fb] place the terminal along the device.
 */
fun Cabinet.route(a: Int, at: String, b: Int, bt: String): List<P>? {
    val ducts = items.filter { it.kind == Kind.DUCT }
    val on = ducts.map { mutableListOf(it.start(), it.end()) }
    fun enter(id: Int, name: String): Pair<P, P>? {
        val d = item(id) ?: return null
        val pin = point(id, name) ?: return null
        val t = if (d.vertical) pin.y else pin.x
        val mid = if (d.vertical) pin.x else pin.y
        var best: Triple<Int, P, P>? = null
        var dist = Float.MAX_VALUE
        ducts.forEachIndexed { i, u ->
            if (u.vertical != d.vertical) return@forEachIndexed
            // upper screws always leave through the duct above, lower screws through the duct below
            if (d.kind.terminals.isNotEmpty() && d.kind != Kind.NBAR && d.kind != Kind.EBAR && (u.start().y < pin.y) != (pin.y < d.y + d.h / 2f)) return@forEachIndexed
            val s = u.start()
            val e = u.end()
            if (if (d.vertical) t !in s.y..e.y else t !in s.x..e.x) return@forEachIndexed
            val line = if (d.vertical) s.x else s.y
            val edge = mid
            val lo = minOf(line, edge)
            val hi = maxOf(line, edge)
            val blocked = items.any { o ->
                o.kind == Kind.RAIL && o.id != d.rail && o.id != item(d.host)?.rail &&
                    if (d.vertical) t > o.y && t < o.y + o.h && lo < o.x + o.w && hi > o.x
                    else t > o.x && t < o.x + o.w && lo < o.y + o.h && hi > o.y
            }
            val l = kotlin.math.abs(line - mid)
            if (!blocked && l < dist) {
                dist = l
                best = if (d.vertical) Triple(i, P(edge, t), P(line, t)) else Triple(i, P(t, edge), P(t, line))
            }
        }
        val (i, from, q) = best ?: return null
        on[i].add(q)
        return from to q
    }
    val (ca, qa) = enter(a, at) ?: return null
    val (cb, qb) = enter(b, bt) ?: return null
    // ducts of the same direction joined end to end
    ducts.forEachIndexed { i, m ->
        ducts.forEachIndexed { j, n ->
            if (i != j && m.vertical == n.vertical && m.near(n, 5) && m.start().let { s -> if (m.vertical) s.x == n.start().x else s.y == n.start().y }) {
                on[i].add(n.start())
                on[j].add(n.start())
            }
        }
    }
    // junctions between horizontal and vertical ducts that touch each other
    ducts.forEachIndexed { i, h ->
        ducts.forEachIndexed { j, v ->
            if (!h.vertical && v.vertical && h.near(v, 5)) {
                val p = P(v.x + v.w / 2f, h.y + h.h / 2f)
                on[i].add(p)
                on[j].add(p)
            }
        }
    }
    val edges = HashMap<P, MutableList<P>>()
    on.forEach { pts ->
        pts.sortedWith(compareBy({ it.x }, { it.y })).zipWithNext().forEach { (m, n) ->
            edges.getOrPut(m) { mutableListOf() }.add(n)
            edges.getOrPut(n) { mutableListOf() }.add(m)
        }
    }
    // Dijkstra
    val cost = hashMapOf(qa to 0f)
    val from = HashMap<P, P>()
    val done = HashSet<P>()
    while (true) {
        val u = cost.keys.filter { it !in done }.minByOrNull { cost.getValue(it) } ?: return null
        if (u == qb) break
        done.add(u)
        edges[u]?.forEach { v ->
            val c = cost.getValue(u) + hypot(v.x - u.x, v.y - u.y)
            if (c < (cost[v] ?: Float.MAX_VALUE)) { cost[v] = c; from[v] = u }
        }
    }
    val path = generateSequence(qb) { from[it] }.toList().reversed()
    return listOf(ca) + path + cb
}

/** Drops repeated points and the middle of straight runs. */
private fun simplify(path: List<P>): List<P> {
    val out = mutableListOf<P>()
    for (p in path) {
        if (out.lastOrNull() == p) continue
        if (out.size > 1) {
            val m = out[out.size - 2]
            val n = out.last()
            if ((m.x == n.x && n.x == p.x) || (m.y == n.y && n.y == p.y)) out.removeAt(out.size - 1)
        }
        out.add(p)
    }
    return out
}

/** All wires, laid side by side (touching) inside the ducts they share. Null = no duct route. */
fun Cabinet.layout(): List<List<P>?> {
    // wires between two panels leave through a gland, run outside, and enter through the other gland
    fun path(w: Link): List<P>? {
        val pa = panelOf((point(w.a, w.at) ?: return null).x)
        val pb = panelOf((point(w.b, w.bt) ?: return null).x)
        if (pa == pb) return route(w.a, w.at, w.b, w.bt)
        fun gland(p: Int) = items.firstOrNull { it.kind == Kind.GLAND && panelOf(it.x.toFloat()) == p && it.y > 0 }
        val ga = gland(pa) ?: return null
        val gb = gland(pb) ?: return null
        val first = route(w.a, w.at, ga.id, "link") ?: return null
        val last = route(gb.id, "link", w.b, w.bt) ?: return null
        val low = height + 90f
        return first + P(first.last().x, low) + P(last.first().x, low) + last
    }
    // neutral and earth bars are wired directly when no duct leads there
    fun direct(w: Link): List<P>? {
        if (listOf(w.a, w.b).none { item(it)?.kind == Kind.NBAR || item(it)?.kind == Kind.EBAR }) return null
        val a = point(w.a, w.at) ?: return null
        val b = point(w.b, w.bt) ?: return null
        if (panelOf(a.x) != panelOf(b.x)) return null
        val mid = (a.y + b.y) / 2
        return listOf(a, P(a.x, mid), P(b.x, mid), b)
    }
    // terminals of two parts stacked close together are joined without going through a duct
    fun stacked(w: Link): List<P>? {
        val a = item(w.a) ?: return null
        val b = item(w.b) ?: return null
        val up = if (a.y < b.y) a else b
        val down = if (up == a) b else a
        if (a.id == b.id || down.y - (up.y + up.h) !in 0..30 || a.x >= b.x + b.w || b.x >= a.x + a.w) return null
        val pu = point(up.id, if (up == a) w.at else w.bt) ?: return null
        val pd = point(down.id, if (up == a) w.bt else w.at) ?: return null
        if (pu.y < up.y + up.h / 2f || pd.y > down.y + down.h / 2f) return null
        val mid = (up.y + up.h + down.y) / 2f
        val line = listOf(pu, P(pu.x, mid), P(pd.x, mid), pd)
        return if (up == a) line else line.reversed()
    }
    // bench wiring: leave each screw straight, run in level and plumb lines
    fun open(w: Link): List<P>? {
        val a = point(w.a, w.at) ?: return null
        val b = point(w.b, w.bt) ?: return null
        fun out(id: Int, p: P) = item(id)!!.let { if (p.y < it.y + it.h / 2f) -1 else 1 }
        val da = out(w.a, a)
        val db = out(w.b, b)
        val ya = a.y + da * 25
        val yb = b.y + db * 25
        if (da == db) {
            val y = if (da < 0) minOf(ya, yb) else maxOf(ya, yb)
            return listOf(a, P(a.x, y), P(b.x, y), b)
        }
        val x = (a.x + b.x) / 2
        return listOf(a, P(a.x, ya), P(x, ya), P(x, yb), P(b.x, yb), b)
    }
    // wires of door parts run together along the middle of the door and enter one duct
    fun door(w: Link): List<P>? {
        val a = item(w.a) ?: return null
        val b = item(w.b) ?: return null
        if (bench || (!a.kind.isDoor && !b.kind.isDoor) || items.any { it.kind == Kind.DUCT && onDoor(it.x + it.w / 2f) }) return null
        val pa = point(w.a, w.at) ?: return null
        val pb = point(w.b, w.bt) ?: return null
        val trunk = height / 2f
        if (a.kind.isDoor && b.kind.isDoor) return listOf(pa, P(pa.x, trunk), P(pb.x, trunk), pb)
        val onDoor = if (a.kind.isDoor) pa else pb
        val panel = panelOf((if (a.kind.isDoor) pb else pa).x)
        val duct = items.filter { it.kind == Kind.DUCT && !it.vertical && panelOf(it.x + it.w / 2f) == panel }
            .minByOrNull { kotlin.math.abs(it.y + it.h / 2f - trunk) } ?: return null
        val entry = Item(-1, Kind.GLAND, duct.x + duct.w - 45, duct.y + duct.h / 2 - Kind.GLAND.h / 2)
        val inside = copy(items = items + entry)
        val rest = (if (a.kind.isDoor) inside.route(-1, "link", w.b, w.bt) else inside.route(-1, "link", w.a, w.at)) ?: return null
        val x = rest.first().x
        val line = listOf(onDoor, P(onDoor.x, trunk), P(x, trunk)) + rest
        return if (a.kind.isDoor) line else line.reversed()
    }
    val paths = allWires().map { w -> (door(w) ?: stacked(w) ?: if (bench) open(w) else path(w) ?: direct(w))?.let { simplify(it) } }
    fun key(m: P, n: P) = if (m.y == n.y) true to m.y else false to m.x
    val lanes = HashMap<Pair<Boolean, Float>, MutableList<Int>>()
    paths.forEachIndexed { i, p ->
        p?.zipWithNext()?.drop(1)?.dropLast(1)?.forEach { (m, n) ->
            val users = lanes.getOrPut(key(m, n)) { mutableListOf() }
            if (i !in users) users.add(i)
        }
    }
    return paths.mapIndexed { i, p ->
        if (p == null || p.size < 4) return@mapIndexed p
        val segments = p.zipWithNext().mapIndexed { s, (m, n) ->
            val k = key(m, n)
            val users = lanes[k]
            val shift = if (s == 0 || s == p.size - 2 || users == null) 0f
                else (users.indexOf(i) - (users.size - 1) / 2f) * minOf(2.4f, 22f / maxOf(1, users.size - 1))
            k.first to k.second + shift
        }
        val corners = segments.zipWithNext().map { (m, n) -> if (m.first) P(n.second, m.second) else P(m.second, n.second) }
        listOf(p.first()) + corners + p.last()
    }
}
