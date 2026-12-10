package com.industrial.simulator.cabinet

import kotlin.math.hypot

data class P(val x: Float, val y: Float)

private fun Item.start() = if (vertical) P(x + w / 2f, y.toFloat()) else P(x.toFloat(), y + h / 2f)
private fun Item.end() = if (vertical) P(x + w / 2f, (y + h).toFloat()) else P((x + w).toFloat(), y + h / 2f)

/**
 * Wire path from device [a] to [b]: a short lead leaving each device at right angles to its rail (never
 * crossing another rail), then duct centre lines only. [fa], [fb] place the terminal along the device.
 */
fun Cabinet.route(a: Int, b: Int, fa: Float = 0.5f, fb: Float = 0.5f): List<P>? {
    val ducts = items.filter { it.kind == Kind.DUCT }
    val on = ducts.map { mutableListOf(it.start(), it.end()) }
    fun enter(id: Int, f: Float): Pair<P, P>? {
        val d = item(id) ?: return null
        val t = if (d.vertical) d.y + d.h * f else d.x + d.w * f
        val mid = if (d.vertical) d.x + d.w / 2f else d.y + d.h / 2f
        var best: Triple<Int, P, P>? = null
        var dist = Float.MAX_VALUE
        ducts.forEachIndexed { i, u ->
            if (u.vertical != d.vertical) return@forEachIndexed
            val s = u.start()
            val e = u.end()
            if (if (d.vertical) t !in s.y..e.y else t !in s.x..e.x) return@forEachIndexed
            val line = if (d.vertical) s.x else s.y
            val edge = if (d.vertical) (if (line < mid) d.x else d.x + d.w) else (if (line < mid) d.y else d.y + d.h)
            val lo = minOf(line, edge.toFloat())
            val hi = maxOf(line, edge.toFloat())
            val blocked = items.any { o ->
                o.kind == Kind.RAIL && o.id != d.rail &&
                    if (d.vertical) t > o.y && t < o.y + o.h && lo < o.x + o.w && hi > o.x
                    else t > o.x && t < o.x + o.w && lo < o.y + o.h && hi > o.y
            }
            val l = kotlin.math.abs(line - mid)
            if (!blocked && l < dist) {
                dist = l
                best = if (d.vertical) Triple(i, P(edge.toFloat(), t), P(line, t)) else Triple(i, P(t, edge.toFloat()), P(t, line))
            }
        }
        val (i, from, q) = best ?: return null
        on[i].add(q)
        return from to q
    }
    val (ca, qa) = enter(a, fa) ?: return null
    val (cb, qb) = enter(b, fb) ?: return null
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
    val used = HashMap<Int, Int>()
    fun terminal(id: Int): Float {
        val k = used.getOrDefault(id, 0)
        used[id] = k + 1
        return (k + 1f) / (wires.count { it.a == id || it.b == id } + 1)
    }
    val paths = wires.map { w -> route(w.a, w.b, terminal(w.a), terminal(w.b))?.let { simplify(it) } }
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
