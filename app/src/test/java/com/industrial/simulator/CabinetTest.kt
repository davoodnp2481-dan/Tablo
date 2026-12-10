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
        assertEquals(80, c.items[0].copy(vertical = true).w)
        assertEquals(1, c.occupancy())
    }

    @Test fun saveAndLoad() {
        val c = Cabinet().add(Kind.RAIL).add(Kind.MCB3)
        assertEquals(c, Json.decodeFromString<Cabinet>(Json.encodeToString(c)))
    }

    @Test fun deviceStaysCentredOnRail() {
        val c = Cabinet().add(Kind.RAIL).add(Kind.CONTACTOR)
        val rail = c.items[0]
        val d = c.move(2, 200, 400).items[1]
        assertEquals(rail.y + rail.h / 2, d.y + d.h / 2)
        assertTrue(Cabinet().add(Kind.CONTACTOR).items.isEmpty())
    }

    @Test fun wiresNeedJoinedDucts() {
        val devices = listOf(Item(1, Kind.MCB1, 50, 100), Item(2, Kind.MCB1, 300, 300))
        val top = Item(3, Kind.DUCT, 0, 40, 400)
        val low = Item(4, Kind.DUCT, 0, 400, 400)
        val side = Item(5, Kind.DUCT, 0, 40, 400, vertical = true)
        assertNull(Cabinet(items = devices + top + low).route(1, 2))
        assertNotNull(Cabinet(items = devices + top + low + side).route(1, 2))
    }
}
