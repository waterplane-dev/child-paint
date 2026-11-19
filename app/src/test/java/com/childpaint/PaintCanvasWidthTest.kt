package com.childpaint

import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

/**
 * The paper can change width without a recreate (split-screen, freeform, fold).
 * The saved ops must keep the width they were drawn at, or a kill in the narrow
 * window makes the next full-width launch refuse them.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaintCanvasWidthTest {

    private lateinit var view: PaintCanvasView

    @Before
    fun create() {
        view = PaintCanvasView(ApplicationProvider.getApplicationContext())
    }

    private fun layOut(w: Int, h: Int = 600) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        view.layout(0, 0, w, h)
    }

    private fun touch(action: Int, t0: Long, x: Float, y: Float) {
        val e = MotionEvent.obtain(t0, SystemClock.uptimeMillis(), action, x, y, 0)
        view.onTouchEvent(e)
        e.recycle()
    }

    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float) {
        val t0 = SystemClock.uptimeMillis()
        touch(MotionEvent.ACTION_DOWN, t0, x0, y0)
        for (i in 1..10) touch(MotionEvent.ACTION_MOVE, t0, x0 + (x1 - x0) * i / 10, y0 + (y1 - y0) * i / 10)
        touch(MotionEvent.ACTION_UP, t0, x1, y1)
    }

    @Test
    fun aNarrowerWindowDoesNotRestampTheOpsWidth() {
        layOut(400)
        drag(300f, 100f, 380f, 200f)
        layOut(300)
        assertEquals(400, view.saveSession()!!.session.width)
        layOut(400)
        assertEquals(400, view.saveSession()!!.session.width)
    }

    @Test
    fun anEmptyPaperFollowsTheWindow() {
        layOut(400)
        layOut(300)
        assertEquals(300, view.saveSession()!!.session.width)
        drag(10f, 100f, 100f, 200f)
        assertEquals(300, view.saveSession()!!.session.width)
    }

    @Test
    fun aSessionSavedInANarrowWindowStillFitsTheFullPaper() {
        layOut(400)
        drag(300f, 100f, 380f, 200f)
        layOut(300)
        val saved = view.saveSession()!!

        val fresh = PaintCanvasView(ApplicationProvider.getApplicationContext())
        fresh.restoreSession(saved.session, saved.paper, null)
        fresh.measure(
            View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY)
        )
        fresh.layout(0, 0, 400, 600)
        // Installed, not parked: saving works again and carries the ops.
        val again = fresh.saveSession()
        assertNotNull(again)
        assertTrue(again!!.session.ops.isNotEmpty())
        assertEquals(400, again.session.width)
    }
}
