package com.industrial.simulator.cabinet

import kotlin.math.hypot

data class P(val x: Float, val y: Float)

private fun Item.start() = if (vertical) P(x + w / 2f, y.toFloat()) else P(x.toFloat(), y + h / 2f)
private fun Item.end() = if (vertical) P(x + w / 2f, (y + h).toFloat()) else P((x + w).toFloat(), y + h / 2f)

/**
 * Path from device [a] to device [b] that travels only along duct centre lines
 * (plus the short lead from each device to its nearest duct). Null when the ducts are not joined.
 */
fun Cabinet.route(a: Int, b: Int): List<P>? {
    val ducts = items.filter { it.kind == Kind.DUCT }
    if (ducts.isEmpty()) return null
    val on = ducts.map { mutableListOf(it.start(), it.end()) }
    fun enter(id: Int): Pair<P, P>? {
        val d = item(id) ?: return null
        val c = P(d.x + d.w / 2f, d.y + d.h / 2f)
        var best = 0
        var q = c
        var dist = Float.MAX_VALUE
        ducts.forEachIndexed { i, u ->
            val s = u.start()
            val e = u.end()
            val p = P(c.x.coerceIn(s.x, e.x), c.y.coerceIn(s.y, e.y))
            val l = hypot(p.x - c.x, p.y - c.y)
            if (l < dist) { dist = l; q = p; best = i }
        }
        on[best].add(q)
        return c to q
    }
    val (ca, qa) = enter(a) ?: return null
    val (cb, qb) = enter(b) ?: return null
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
