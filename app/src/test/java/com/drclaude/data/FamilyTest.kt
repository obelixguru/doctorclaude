package com.drclaude.data

import org.junit.Assert.*
import org.junit.Test

class FamilyTest {
    private val place = Place(48.858370, 2.294481, 18, 64, 1_765_000_000_000L)

    @Test fun `a place opens with the same person only`() {
        val box = PlaceBox.seal(place, "person-a")
        assertEquals(place, PlaceBox.open(box, "person-a"))
        assertNull(PlaceBox.open(box, "person-b"))
        assertNull(PlaceBox.open("not a box", "person-a"))
    }

    @Test fun `the same place never looks the same twice, and shows nothing`() {
        val one = PlaceBox.seal(place, "person-a")
        assertNotEquals(one, PlaceBox.seal(place, "person-a"))
        assertFalse(String(java.util.Base64.getDecoder().decode(one), Charsets.ISO_8859_1).contains("48.85"))
    }

    @Test fun `a relative needs a name and a number that can be called`() {
        assertEquals(Relative("Maman", "+34600000000"), Relatives.of(" Maman ", "+34 600 00 00 00"))
        assertNull(Relatives.of("", "600000000"))
        assertNull(Relatives.of("Maman", "12"))
        assertNull(Relatives.of("Maman", "600+000"))
    }

    @Test fun `relatives come back as they were kept`() {
        val list = listOf(Relative("Maman", "600000001"), Relative("École", "+34960000000"))
        assertEquals(list, Relatives.decode(Relatives.encode(list)))
        assertEquals(emptyList<Relative>(), Relatives.decode(""))
    }

    @Test fun `every emergency number can be dialled`() {
        for (c in listOf("es", "FR")) {
            val lines = EmergencyNumbers.of(c)
            assertTrue(lines.isNotEmpty())
            assertTrue(lines.all { l -> l.number.all { it.isDigit() } })
        }
        assertTrue(EmergencyNumbers.of("").isEmpty())
    }
}
