package com.industrial.simulator.cabinet

import com.industrial.simulator.model.Component
import com.industrial.simulator.model.Project
import com.industrial.simulator.model.TerminalRef
import com.industrial.simulator.model.Wire

/** Builds the circuit that the existing simulation engine solves. Wire ids are "w<index in allWires>". */
fun Cabinet.toProject(stopped: Set<Int> = emptySet(), ignore: Set<Int> = emptySet()): Project {
    val comps = LinkedHashMap<String, Component>()
    fun comp(cid: String, ref: String, type: String, props: Map<String, String> = emptyMap()) =
        comps.getOrPut(cid) { Component(cid, ref, type, 0f, 0f, properties = props) }.id
    fun timer(i: Item) = mapOf("preset" to (i.setting * (if (minutes(i.id)) 60 else 1)).toString())
    fun end(id: Int, n: String): TerminalRef? {
        val i = item(id) ?: return null
        val k = "K$id"
        return when (i.kind) {
            Kind.CONTACTOR -> when (n) {
                "A1", "A2" -> TerminalRef(comp("${id}c", k, "coil"), n)
                "13", "14" -> TerminalRef(comp("${id}n", k, "contact_no"), n)
                else -> TerminalRef(comp("${id}p", k, "contactor3"), n)
            }
            Kind.AUX -> {
                val pole = n.take(1)
                val no = n.take(1) == "1" || n.take(1) == "3"
                val first = n.endsWith("3") && pole == "1" || n.endsWith("1") || n == "33"
                TerminalRef(comp("${id}a$pole", "K${i.host}", if (no) "contact_no" else "contact_nc"),
                    if (no) (if (first) "13" else "14") else (if (first) "21" else "22"))
            }
            // a held STOP button separates terminal 96 from the relay's closed contact
            Kind.THERMAL -> if (n == "96" && id in stopped) TerminalRef(comp("x$id", "X$id", "terminal"), "1") else TerminalRef(comp("$id", "F$id", "thermal_unit"), n)
            Kind.MOTOR -> TerminalRef(comp("$id", "M$id", "motor3"), n)
            Kind.TIMER -> when (n) {
                "N" -> TerminalRef(comp("$id", "T$id", "timer_unit", timer(i)), "A2")
                "PH" -> TerminalRef(comp("$id", "T$id", "timer_unit", timer(i)), "A1")
                "SEL" -> TerminalRef(comp("${id}s", "TS$id", "terminal"), "1")
                else -> TerminalRef(comp("$id", "T$id", "timer_unit", timer(i)), n)
            }
            Kind.BLAMP -> TerminalRef(comp("${id}l${n.drop(1)}", "H$id", "coil"), if (n.startsWith("L")) "A1" else "A2")
            Kind.BSTOP, Kind.BSS, Kind.BSTART -> {
                val st = n.take(1).toInt() - 1
                val stop = i.kind == Kind.BSTOP || (i.kind == Kind.BSS && n.takeLast(1).toInt() <= 2)
                if (stop) TerminalRef(comp("${id}s$st", "S$id.$st", "pb_nc"), "1${n.takeLast(1)}")
                else TerminalRef(comp("${id}g$st", "S$id.$st", "pb_no"), "1${n.takeLast(1)}")
            }
            Kind.MCB1 -> TerminalRef(comp("$id", "Q$id", "mcb1"), n)
            Kind.MCB3 -> TerminalRef(comp("$id", "Q$id", "mcb3"), n)
            Kind.MCCB -> TerminalRef(comp("$id", "Q$id", "mcb3"), n)
            Kind.RCD -> if (n.startsWith("N")) TerminalRef(comp("${id}n", "QN$id", "mcb1"), if (n == "N") "1" else "2")
                else TerminalRef(comp("$id", "Q$id", "mcb1"), n)
            // lamp and voltmeter load the circuit like a 220 V coil
            Kind.LAMP -> TerminalRef(comp("$id", "H$id", "coil"), if (n == "x1") "A1" else "A2")
            Kind.VOLT -> TerminalRef(comp("$id", "V$id", "coil"), if (n == "L") "A1" else "A2")
            Kind.TERMINAL -> TerminalRef(comp("$id", "X$id", "terminal"), if (n == "a") "1" else "2")
            Kind.NBAR, Kind.EBAR -> TerminalRef(comp("$id", "B$id", "terminal"), "1")
            Kind.START -> TerminalRef(comp("$id", "S$id", "pb_no"), n)
            Kind.STOP -> TerminalRef(comp("$id", "S$id", "pb_nc"), n)
            Kind.GLAND -> TerminalRef(comp("$id", "G$id", if (i.cable == 3) "ac3" else "ac1"), "$n:0")
            else -> null
        }
    }
    val wires = allWires().mapIndexedNotNull { n, l ->
        if (l.broken || item(l.a)?.dead == true || item(l.b)?.dead == true || l.a in ignore || l.b in ignore) return@mapIndexedNotNull null
        Wire("w$n", end(l.a, l.at) ?: return@mapIndexedNotNull null, end(l.b, l.bt) ?: return@mapIndexedNotNull null)
    }.toMutableList()
    // the thermal relay's blades sit inside contactor terminals 2, 4, 6
    for (t in items.filter { it.kind == Kind.THERMAL && it.host != null }) for ((a, b) in listOf("2" to "1", "4" to "3", "6" to "5"))
        wires += Wire("p${t.id}$a", end(t.host!!, a)!!, end(t.id, b)!!)
    // a contactor needs its coil even before the coil is wired
    items.filter { it.kind == Kind.CONTACTOR }.forEach { comp("${it.id}c", "K${it.id}", "coil") }
    return Project(components = comps.values.toList(), wires = wires)
}

/** SELECT tied to PH switches the timer dial from seconds to minutes. */
fun Cabinet.minutes(id: Int) = wires.any { it.a == id && it.b == id && setOf(it.at, it.bt) == setOf("SEL", "PH") }

/** Parts with marked phase and neutral pins only work when the right voltage reaches the right pin. */
fun Cabinet.reversed(r: com.industrial.simulator.simulation.SimResult): Set<Int> {
    val links = allWires()
    fun labels(id: Int, pin: String) = links.indices.filter { n ->
        (links[n].a == id && links[n].at == pin) || (links[n].b == id && links[n].bt == pin)
    }.flatMap { r.wireLabels["w$it"].orEmpty() }
    return items.filter { it.kind == Kind.TIMER || it.kind == Kind.VOLT }.filter { i ->
        val phase = labels(i.id, if (i.kind == Kind.TIMER) "PH" else "L")
        val neutral = labels(i.id, "N")
        (phase.isNotEmpty() || neutral.isNotEmpty()) && !(phase.any { it.startsWith("L") } && neutral.any { it == "N" })
    }.map { it.id }.toSet()
}
