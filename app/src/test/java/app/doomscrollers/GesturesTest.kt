package app.doomscrollers

import org.junit.Assert.*
import org.junit.Test

class GesturesTest {
    private val area = Area(20, 50, 1020, 2050)
    private val options = GestureOptions()
    private fun stroke(action: Action) = area.strokes(action, options).single()

    @Test
    fun physicalDirectionsAreCenteredInsideInsets() {
        assertEquals(Stroke(520f, 1550f, 520f, 550f, 280), stroke(Action.UP))
        assertEquals(Stroke(520f, 550f, 520f, 1550f, 280), stroke(Action.DOWN))
        assertEquals(Stroke(770f, 1050f, 270f, 1050f, 280), stroke(Action.LEFT))
        assertEquals(Stroke(270f, 1050f, 770f, 1050f, 280), stroke(Action.RIGHT))
        assertEquals(Stroke(520f, 1050f), stroke(Action.TAP))
        assertEquals(920f, stroke(Action.HOLD).x)
    }

    @Test
    fun onlyExplicitDoubleTapCreatesTwoTouches() {
        val tap = stroke(Action.TAP)
        assertEquals(listOf(tap, tap.copy(start = 150)), area.strokes(Action.DOUBLE_TAP, options))
        assertTrue(area.strokes(Action.RELEASE, options).isEmpty())
        assertTrue(area.strokes(Action.MUTE, options).isEmpty())
    }

    @Test
    fun invalidSettingsNeverReachEdges() {
        val extreme = GestureOptions(-200, 50000, tapX = 150, tapY = -5)
        assertEquals(Stroke(920f, 250f), area.strokes(Action.TAP, extreme).single())
        assertEquals(800L, area.strokes(Action.LEFT, extreme).single().duration)
        assertTrue(Area(1, 1, 0, 0).strokes(Action.TAP, options).isEmpty())
    }

    @Test
    fun blockUnknownPermissionAndSystemSurfaces() {
        listOf(null, "", "android", "com.android.settings", "com.android.systemui",
            "com.android.packageinstaller", "com.google.android.permissioncontroller", "app.doomscrollers")
            .forEach { assertTrue(isProtectedWindow(it, "Activity")) }
        assertTrue(isProtectedWindow("ordinary", null))
        assertTrue(isProtectedWindow("other", "vendor.GrantPermissionsActivity"))
        assertFalse(isProtectedWindow("ordinary", "Player"))
    }
}
