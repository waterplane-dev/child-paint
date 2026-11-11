package com.childpaint

import android.app.Activity
import android.app.Dialog
import android.content.DialogInterface
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.chip.Chip
import com.google.android.material.textfield.TextInputLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowDialog

/**
 * The parent's dialogs, driven the way a parent drives them: tick the boxes, type
 * into the fields, press the buttons. What they leave behind is read back from a
 * fresh [KidModeState] or [ParentSettings], since that is what the activity reads.
 */
@RunWith(RobolectricTestRunner::class)
class KidModeDialogsTest {

    private lateinit var activity: Activity

    @Before
    fun setUp() {
        activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        activity.setTheme(R.style.Theme_ChildPaint)
    }

    private fun state() = KidModeState(activity)
    private fun settings() = ParentSettings(activity)

    private fun startedSession(requirePin: Boolean, requireMath: Boolean) =
        state().start(10, pin = "1234", requirePin = requirePin, requireMath = requireMath, alertVibrate = true, alertSound = false)

    // --- driving a dialog -------------------------------------------------------

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun latest(): AlertDialog = ShadowDialog.getLatestDialog() as AlertDialog

    private inline fun <reified T : View> Dialog.views(): List<T> =
        descendants(window!!.decorView).filterIsInstance<T>()

    private fun descendants(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { descendants(v.getChildAt(it)) } else emptyList()

    private fun Dialog.checkBox(label: Int) =
        views<MaterialCheckBox>().single { it.text == activity.getString(label) }

    private fun Dialog.chip(label: Int) = views<Chip>().single { it.text == activity.getString(label) }

    /** The fields in the order the dialog lays them out, hidden ones included. */
    private fun Dialog.fields() = views<TextInputLayout>()

    private fun TextInputLayout.type(text: String) = editText!!.setText(text)

    private fun AlertDialog.press(which: Int) {
        getButton(which).performClick()
        idle()
    }

    private fun AlertDialog.message() = findViewById<TextView>(android.R.id.message)!!.text.toString()

    private fun AlertDialog.isOpen() = isShowing

    private fun blockedMessage(minutes: Int) =
        activity.resources.getQuantityString(R.plurals.unlock_blocked_minutes, minutes, minutes)

    /** Reads the sum off the question and answers it, right or deliberately wrong. */
    private fun AlertDialog.answerSum(right: Boolean) {
        val (a, b) = Regex("""(\d+) \+ (\d+)""").find(message())!!.destructured
        val sum = a.toInt() + b.toInt()
        fields().single().type((if (right) sum else sum + 1).toString())
        press(DialogInterface.BUTTON_POSITIVE)
    }

    private fun AlertDialog.answerPin(pin: String) {
        fields().single().type(pin)
        press(DialogInterface.BUTTON_POSITIVE)
    }

    private fun showUnlock(): Pair<AlertDialog, () -> Boolean> {
        var unlocked = false
        activity.showUnlockDialog(state()) { unlocked = true }
        idle()
        return latest() to { unlocked }
    }

    // --- setup ------------------------------------------------------------------

    // pins R-timer-001
    @Test
    fun startingWithTheDefaultsGivesAFifteenMinuteSessionGuardedByThePin() {
        var started = false
        activity.showKidModeSetup(state()) { started = true }
        val dialog = latest()
        dialog.fields()[1].type("4321")
        dialog.press(DialogInterface.BUTTON_POSITIVE)

        assertTrue(started)
        assertFalse(dialog.isOpen())
        val state = state()
        assertTrue(state.active)
        assertEquals(15 * 60, state.totalSeconds)
        assertEquals("4321", state.pin)
        assertTrue(state.requirePin)
        assertTrue(state.requireMath)
    }

    /** Overriding the button after show() is what keeps the dialog open on a bad PIN. */
    @Test
    fun aPinThatIsNotFourDigitsKeepsTheDialogOpenAndStartsNothing() {
        var started = false
        activity.showKidModeSetup(state()) { started = true }
        val dialog = latest()
        val pin = dialog.fields()[1]
        pin.type("123")
        dialog.press(DialogInterface.BUTTON_POSITIVE)

        assertTrue(dialog.isOpen())
        assertFalse(started)
        assertFalse(state().active)
        assertNotNull(pin.error)
        pin.type("1234")
        assertNull("a fresh keystroke clears the error", pin.error)
    }

    @Test
    fun aCustomLengthIsTakenOnlyWhenItIsBetweenOneMinuteAndADay() {
        activity.showKidModeSetup(state()) {}
        val dialog = latest()
        val custom = dialog.fields()[0]
        assertEquals(View.GONE, custom.visibility)
        dialog.chip(R.string.duration_custom).isChecked = true
        assertEquals(View.VISIBLE, custom.visibility)
        dialog.fields()[1].type("1234")

        for (bad in listOf("", "0", "1441")) {
            custom.type(bad)
            dialog.press(DialogInterface.BUTTON_POSITIVE)
            assertTrue("\"$bad\" was accepted", dialog.isOpen())
            assertNotNull(custom.error)
        }
        assertFalse(state().active)

        custom.type("90")
        dialog.press(DialogInterface.BUTTON_POSITIVE)
        assertEquals(90 * 60, state().totalSeconds)
    }

    @Test
    fun pickingAPresetAfterCustomIgnoresTheCustomField() {
        activity.showKidModeSetup(state()) {}
        val dialog = latest()
        dialog.chip(R.string.duration_custom).isChecked = true
        dialog.fields()[0].type("not a number")
        dialog.chip(R.string.duration_1_hour).isChecked = true
        assertEquals(View.GONE, dialog.fields()[0].visibility)
        dialog.fields()[1].type("1234")
        dialog.press(DialogInterface.BUTTON_POSITIVE)
        assertEquals(60 * 60, state().totalSeconds)
    }

    /** Switching the PIN off for one session must not throw away the one the parent set. */
    @Test
    fun turningThePinOffKeepsTheSavedPinForNextTime() {
        startedSession(requirePin = true, requireMath = true)
        state().stop()
        activity.showKidModeSetup(state()) {}
        val dialog = latest()
        assertEquals("1234", dialog.fields()[1].editText!!.text.toString())
        dialog.checkBox(R.string.kid_setup_require_pin).isChecked = false
        assertEquals(View.GONE, dialog.fields()[1].visibility)
        dialog.fields()[1].type("")
        dialog.press(DialogInterface.BUTTON_POSITIVE)

        val state = state()
        assertTrue(state.active)
        assertFalse(state.requirePin)
        assertEquals("1234", state.pin)
    }

    // --- unlock -----------------------------------------------------------------

    /** Two two-digit numbers whose digits are 1 to 4, so no column ever carries. */
    // pins R-unlock-001
    @Test
    fun theSumNeverCarries() {
        startedSession(requirePin = false, requireMath = true)
        repeat(40) {
            val (dialog, _) = showUnlock()
            val (a, b) = Regex("""(\d+) \+ (\d+)""").find(dialog.message())!!.destructured
            for (n in listOf(a, b)) {
                assertEquals(2, n.length)
                assertTrue(n, n.all { it in '1'..'4' })
            }
            dialog.press(DialogInterface.BUTTON_NEGATIVE)
        }
    }

    @Test
    fun theRightSumThenTheRightPinUnlocks() {
        startedSession(requirePin = true, requireMath = true)
        val (sum, unlocked) = showUnlock()
        sum.answerSum(right = true)
        assertFalse(sum.isOpen())
        assertFalse("the PIN is still to come", unlocked())

        val pin = latest()
        assertTrue(pin.message().isNotEmpty())
        pin.answerPin("1234")
        assertTrue(unlocked())
    }

    /**
     * Only the last barrier counts toward the lockout. A child jabbing at the sum
     * must not lock the parent out of their own phone.
     */
    // pins R-unlock-003
    @Test
    fun wrongSumsBeforeAPinNeverLockOut() {
        startedSession(requirePin = true, requireMath = true)
        val (sum, unlocked) = showUnlock()
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS * 3) { sum.answerSum(right = false) }
        assertTrue(sum.isOpen())
        assertNotNull(sum.fields().single().error)
        assertEquals(0L, state().unlockBlockedSeconds)
        assertFalse(unlocked())
    }

    // pins R-unlock-003
    @Test
    fun wrongPinsLockOutAfterTheLimit() {
        startedSession(requirePin = true, requireMath = false)
        val (pin, unlocked) = showUnlock()
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS - 1) {
            pin.answerPin("0000")
            assertTrue(pin.isOpen())
        }
        pin.answerPin("0000")

        assertFalse(pin.isOpen())
        assertTrue(state().unlockBlockedSeconds > 0)
        val blocked = latest()
        assertTrue("the lockout replaces the question", blocked !== pin && blocked.fields().isEmpty())
        assertEquals(blockedMessage(5), blocked.message())
        assertFalse(unlocked())
    }

    /** When the sum is the only barrier it is the last one, so it does count. */
    // pins R-unlock-003
    @Test
    fun wrongSumsLockOutWhenTheSumIsTheOnlyBarrier() {
        startedSession(requirePin = false, requireMath = true)
        val (sum, _) = showUnlock()
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS) { sum.answerSum(right = false) }
        assertFalse(sum.isOpen())
        assertTrue(state().unlockBlockedSeconds > 0)
    }

    /** A lockout survives the dialog: opening it again shows the wait, not a question. */
    // pins R-unlock-003
    @Test
    fun whileLockedOutTheDialogOnlySaysHowLongToWait() {
        startedSession(requirePin = true, requireMath = false)
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS) { state().registerFailedUnlock() }
        val (dialog, unlocked) = showUnlock()

        assertTrue(dialog.fields().isEmpty())
        assertEquals(blockedMessage(5), dialog.message())
        dialog.press(DialogInterface.BUTTON_POSITIVE)
        assertFalse(unlocked())
    }

    @Test
    fun unlockingClearsEarlierWrongPins() {
        startedSession(requirePin = true, requireMath = false)
        val (pin, unlocked) = showUnlock()
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS - 1) { pin.answerPin("0000") }
        pin.answerPin("1234")
        assertTrue(unlocked())

        // Next session starts with the full allowance again.
        val (again, _) = showUnlock()
        repeat(KidModeState.MAX_UNLOCK_ATTEMPTS - 1) { again.answerPin("0000") }
        assertEquals(0L, state().unlockBlockedSeconds)
    }

    @Test
    fun withNoBarrierItIsAPlainConfirmation() {
        startedSession(requirePin = false, requireMath = false)
        val (dialog, unlocked) = showUnlock()
        assertEquals(activity.getString(R.string.unlock_confirm), dialog.message())
        assertTrue(dialog.fields().isEmpty())
        dialog.press(DialogInterface.BUTTON_POSITIVE)
        assertTrue(unlocked())
    }

    /** A PIN required but never set cannot be asked for, so it falls back to the next barrier. */
    @Test
    fun aRequiredPinThatWasNeverSetIsSkipped() {
        state().start(10, pin = null, requirePin = true, requireMath = false, alertVibrate = true, alertSound = false)
        val (dialog, unlocked) = showUnlock()
        assertEquals(activity.getString(R.string.unlock_confirm), dialog.message())
        dialog.press(DialogInterface.BUTTON_POSITIVE)
        assertTrue(unlocked())
    }

    // --- extras -----------------------------------------------------------------

    // pins R-photo-001
    @Test
    fun theExtrasShowWhatIsSavedAndSaveOnlyOnOk() {
        settings().funShapes = true
        var changed = 0
        activity.showParentExtras(settings()) { changed++ }
        val dialog = latest()
        assertFalse(dialog.checkBox(R.string.extras_photo).isChecked)
        assertTrue(dialog.checkBox(R.string.extras_fun_shapes).isChecked)
        assertFalse(dialog.checkBox(R.string.extras_hide_toolbar).isChecked)

        dialog.checkBox(R.string.extras_photo).isChecked = true
        dialog.checkBox(R.string.extras_fun_shapes).isChecked = false
        dialog.checkBox(R.string.extras_hide_toolbar).isChecked = true
        dialog.press(DialogInterface.BUTTON_POSITIVE)

        assertEquals(1, changed)
        val settings = settings()
        assertTrue(settings.photoPaper)
        assertFalse(settings.funShapes)
        assertTrue(settings.hideToolbar)
    }

    @Test
    fun cancellingTheExtrasChangesNothing() {
        var changed = 0
        activity.showParentExtras(settings()) { changed++ }
        val dialog = latest()
        dialog.checkBox(R.string.extras_photo).isChecked = true
        dialog.press(DialogInterface.BUTTON_NEGATIVE)

        assertEquals(0, changed)
        assertFalse(settings().photoPaper)
    }
}
