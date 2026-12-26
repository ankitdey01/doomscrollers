package app.doomscrollers

import android.view.KeyEvent
import android.view.ViewGroup
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.core.view.descendants
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class HomeTest {
    @org.junit.Before fun prepareModel() = awaitTiny()

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    private fun select(pet: Pet) {
        val option = ui.onNodeWithContentDescription(pet.name)
        option.performScrollTo().performClick()
        awaitSelection(pet)
    }

    private fun awaitSelection(pet: Pet) {
        ui.waitUntil(4_000) {
            ui.onAllNodes(hasContentDescription(pet.name) and isSelected()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun sixPetsSwipeWrapAndSettings() {
        ui.waitUntil(4_000) { ui.onAllNodesWithContentDescription("Settings").fetchSemanticsNodes().isNotEmpty() }
        for (pet in Pet.entries) select(pet)
        ui.onNodeWithContentDescription("Boo preview").performTouchInput { swipeLeft() }
        awaitSelection(Pet.Doomcat)
        ui.onNodeWithContentDescription("Doomcat preview").performTouchInput { swipeRight() }
        awaitSelection(Pet.Boo)
        ui.onNodeWithContentDescription("Boo preview").performTouchInput { swipeRight() }
        awaitSelection(Pet.Ember)
        ui.activityRule.scenario.recreate()
        awaitSelection(Pet.Ember)
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithContentDescription("Close settings").assertIsDisplayed()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        ui.waitUntil(4_000) { ui.onAllNodesWithContentDescription("Close settings").fetchSemanticsNodes().isEmpty() }
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithContentDescription("Close settings").assertIsDisplayed().performClick()
        ui.onNodeWithText("Start listening").assertExists()
        select(Pet.Doomcat)
    }

    @Test
    fun tapAndHoldOnlyReact() {
        ui.waitUntil(4_000) { ui.onAllNodesWithContentDescription("Mochi").fetchSemanticsNodes().isNotEmpty() }
        select(Pet.Mochi)
        val view = ui.runOnIdle {
            (ui.activity.window.decorView as ViewGroup).descendants.filterIsInstance<PetView>().first()
        }
        val preview = ui.onNodeWithContentDescription("Mochi preview")
        ui.mainClock.advanceTimeBy(800)
        preview.performTouchInput { click() }
        ui.runOnIdle { assertEquals(Pose.HAPPY, view.frame) }
        ui.mainClock.advanceTimeBy(800)
        preview.performTouchInput { down(center) }
        ui.mainClock.advanceTimeBy(700)
        ui.runOnIdle { assertEquals(Pose.PRESSED, view.frame) }
        preview.performTouchInput { advanceEventTime(700); up() }
        ui.runOnIdle { assertEquals(Pose.IDLE, view.frame) }
        ui.onNodeWithContentDescription("Mochi").assertIsSelected()
        ui.onNodeWithText("Start listening").assertExists()
        select(Pet.Doomcat)
    }
}
