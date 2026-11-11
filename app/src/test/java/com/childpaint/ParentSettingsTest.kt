package com.childpaint

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The grown-up's extras. Read back through a fresh [ParentSettings], because a
 * switch that forgot itself on the next launch would be no switch at all.
 */
@RunWith(RobolectricTestRunner::class)
class ParentSettingsTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
    }

    private fun fresh() = ParentSettings(context)

    /** Photo paper opens the system picker, so a fresh install must not offer it. */
    // pins R-photo-001
    @Test
    fun everyExtraIsOffOnAFreshInstall() {
        val settings = fresh()
        assertFalse(settings.photoPaper)
        assertFalse(settings.funShapes)
        assertFalse(settings.hideToolbar)
    }

    @Test
    fun eachExtraSurvivesARestartOnItsOwn() {
        fresh().photoPaper = true
        assertTrue(fresh().photoPaper)
        assertFalse(fresh().funShapes)
        assertFalse(fresh().hideToolbar)

        fresh().funShapes = true
        fresh().hideToolbar = true
        fresh().photoPaper = false
        val settings = fresh()
        assertFalse(settings.photoPaper)
        assertTrue(settings.funShapes)
        assertTrue(settings.hideToolbar)
    }

    /** The extras sit next to the kid-mode session, not in it: stopping one leaves the other. */
    @Test
    fun stoppingKidModeLeavesTheExtrasAlone() {
        fresh().photoPaper = true
        KidModeState(context).start(10, pin = "1234", requirePin = true, requireMath = true, alertVibrate = true, alertSound = false)
        KidModeState(context).stop()
        assertTrue(fresh().photoPaper)
    }
}
