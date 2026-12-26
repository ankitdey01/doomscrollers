package app.doomscrollers

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class SettingsDeviceTest {
    @org.junit.Before fun prepareModel() = awaitTiny()

    @get:Rule val ui = createAndroidComposeRule<MainActivity>()

    @Test
    fun gainSwitchIsTheOnlyAudioProcessingChoice() {
        val session = ui.activity.app.session
        ui.waitUntil(10_000) { ui.activity.app.preferences.settings.value?.getOrNull() != null }
        ui.onNodeWithContentDescription("Settings").performClick()
        ui.onNodeWithText("Speech").performScrollTo().performClick()
        val prefs = ui.activity.app.preferences
        fun gainOff() = prefs.settings.value?.getOrThrow()?.speech?.disableGain
        val original = checkNotNull(gainOff())
        try {
            session.audio.value = MicStatus()
            ui.onNodeWithText("Microphone profile").assertDoesNotExist()
            ui.onNodeWithText("Echo cancellation").assertDoesNotExist()
            val toggle = ui.onNodeWithText("Disable automatic gain").performScrollTo()
            if (original) toggle.assertIsOn() else toggle.assertIsOff()
            toggle.performClick()
            ui.waitUntil(5000) { gainOff() == !original }
            if (original) toggle.assertIsOff() else toggle.assertIsOn()
        } finally {
            runBlocking { prefs.disableGain(original) }
            session.audio.value = null
        }
    }

    @Test
    fun singleSheetPersistsAndRestoresSettings() {
        val preferences = ui.activity.app.preferences
        fun saved() = preferences.settings.value?.getOrNull()
        ui.waitUntil(10_000) { saved() != null }
        val old = checkNotNull(saved())
        fun click(text: String) = ui.onNodeWithText(text).performScrollTo().performClick()
        fun slider(label: String, value: Float) {
            ui.onNodeWithContentDescription(label).performScrollTo()
                .performSemanticsAction(SemanticsActions.SetProgress) { it(value) }
        }
        try {
            ui.onNodeWithContentDescription("Settings").performClick()
            for (name in listOf("Pet", "System", "Commands", "Speech", "Jev")) {
                ui.onNodeWithText(name).assertHasClickAction()
            }
            click("Speech")
            ui.onNodeWithText("Tiny · Downloaded").assertExists()
            slider("Voice sensitivity", 65f)
            ui.waitUntil(5000) { saved()?.speech?.threshold == .35f }
            click("Speech")
            click("Commands")
            click("Require “Buddy” first")
            click("Gesture settings")
            slider("Hold limit", 8f)
            click("Enabled actions")
            click("Swipe left")
            click("Phrases")
            click("next")
            ui.onNode(hasText("Swipe right") and hasAnyAncestor(isPopup())).performScrollTo().performClick()
            click("Commands")
            click("Pet")
            slider("Overlay width", 88f)
            click("Reduce motion")
            ui.waitUntil(5000) { saved()?.reduceMotion != old.reduceMotion }
            click("Pet")
            click("System")
            ui.onNodeWithText("Privacy").performScrollTo().assertIsDisplayed()
            click("System")
            click("Jev")
            if (old.jev.sealedKey == null) {
                click("Add personal key")
                ui.onNodeWithText("Save key").assertIsNotEnabled()
                ui.onNodeWithText("Cancel").performClick()
            }
            ui.onNodeWithContentDescription("Close settings").performClick()
            ui.activityRule.scenario.recreate()
            ui.onNodeWithContentDescription("Settings").performClick()
            click("Pet")
            ui.onNodeWithContentDescription("Overlay width").assert(
                SemanticsMatcher.expectValue(androidx.compose.ui.semantics.SemanticsProperties.StateDescription, "88 dp"))
            if (old.reduceMotion) ui.onNodeWithText("Reduce motion").assertIsOff()
            else ui.onNodeWithText("Reduce motion").assertIsOn()
            click("Pet")
            click("Commands")
            if (old.commands.wake) ui.onNodeWithText("Require “Buddy” first").assertIsOff()
            else ui.onNodeWithText("Require “Buddy” first").assertIsOn()
            val result = checkNotNull(saved())
            assertEquals(88, result.widthDp)
            assertEquals(Action.RIGHT, result.commands.actionFor(Phrase.NEXT))
            assertEquals(Action.LEFT !in old.commands.disabled, Action.LEFT in result.commands.disabled)
            assertEquals(8, result.commands.gestures.holdSeconds)
        } finally {
            runBlocking {
                preferences.sensitivity(100 - (old.speech.threshold * 100).toInt())
                preferences.wake(old.commands.wake)
                preferences.gesture(GestureSetting.Hold, old.commands.gestures.holdSeconds)
                preferences.enable(Action.LEFT, Action.LEFT !in old.commands.disabled)
                preferences.mapPhrase(Phrase.NEXT, old.commands.actionFor(Phrase.NEXT))
                preferences.resize(old.widthDp)
                if (saved()?.reduceMotion != old.reduceMotion) preferences.toggleReduceMotion()
            }
        }
    }
}
