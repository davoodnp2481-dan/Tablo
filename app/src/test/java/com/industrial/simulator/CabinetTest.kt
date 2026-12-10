package com.industrial.simulator

import com.industrial.simulator.cabinet.*
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class CabinetTest {
    private fun two(x2: Int, gap: Int = 0) = Cabinet(deviceGap = gap, items = listOf(
        Item(1, Kind.CONTACTOR, 100, 100), Item(2, Kind.CONTACTOR, x2, 100)))

    @Test fun overlapAndGap() {
        assertEquals(setOf(1, 2), two(120).conflicts())
        assertTrue(two(145).conflicts().isEmpty())
        assertEquals(setOf(1, 2), two(150, gap = 10).conflicts())
    }

    @Test fun boundsRotationAndOccupancy() {
        val c = Cabinet(items = listOf(Item(1, Kind.CONTACTOR, 360, 0)))
        assertEquals(setOf(1), c.outside())
        assertEquals(80, c.change(1) { it.copy(vertical = true) }.items[0].w)
        assertEquals(1, c.occupancy())
    }

    @Test fun saveAndLoad() {
        val c = Cabinet().add(Kind.RAIL).add(Kind.MCB3)
        assertEquals(c, Json.decodeFromString<Cabinet>(Json.encodeToString(c)))
    }
}
