package app.doomscrollers

import org.junit.Assert.assertEquals
import org.junit.Test

class PlacementTest {
    @Test
    fun clampsSnapsAndPreservesHeightAfterRotation() {
        val layout = Placement(Area(10, 40, 410, 900), 60)
        assertEquals(Position(350, 40), layout.clamp(800, -25))
        assertEquals(Position(10, 840), layout.clamp(-30, 950))
        val left = layout.nearest(Position(126, 440))
        assertEquals(Anchor(false, 0.5f), left)
        assertEquals(Position(10, 440), layout.position(left))
        val landscape = Placement(Area(40, 10, 900, 410), 80)
        assertEquals(Position(40, 170), landscape.position(left))
        assertEquals(Position(820, 170), landscape.position(left.copy(right = true)))
    }

    @Test
    fun quickControlsStayInsideEdges() {
        val layout = Placement(Area(10, 40, 410, 900), 60)
        assertEquals(Position(80, 40), layout.menu(Position(10, 40), 170, 70, 10))
        assertEquals(Position(170, 830), layout.menu(Position(350, 840), 170, 70, 10))
        assertEquals(Position(0, 0), Placement(Area(0, 0, 50, 50), 60).position(Anchor()))
    }
}
