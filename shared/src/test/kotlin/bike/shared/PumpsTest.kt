package bike.shared

import org.junit.Assert.*
import org.junit.Test

class PumpsTest {
    @Test fun names() {
        assertEquals("Shell", Pumps.name("Shell"))
        assertEquals("Lakeside petrol pump", Pumps.name("\ren\bLakeside petrol pump"))
        assertEquals("शेल", Pumps.name("शेल\ren\bShell"))
        assertNull(Pumps.name(null)); assertNull(Pumps.name(""))
    }

    @Test fun onlyPetrol() {
        for (n in listOf("MGL", "Corner CNG station", "City Gas", "Hill CNG Pump")) assertFalse(n, Pumps.petrol(n))
        for (n in listOf(null, "Shell", "CNG PETROL PUMP", "Indian Oil Petrol CNG Pump", "Bridge Petrol Pump", "HP")) assertTrue("$n", Pumps.petrol(n))
    }

    @Test fun shortNames() {
        assertEquals("Corner", Pumps.short("Corner Petrol Pump (HP)")); assertEquals("Shell", Pumps.short("Shell Petrol Pump"))
        assertEquals("Petrol pump", Pumps.short("Petrol Pump")); assertEquals("Petrol pump", Pumps.short(null)); assertEquals("HP", Pumps.short("HP"))
    }
}
