package com.childpaint

import android.graphics.Color
import android.graphics.RectF
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import kotlin.math.cos
import kotlin.math.sin

/**
 * The view's own undo and live-object rules, driven through its touch handling
 * and public methods. [HistoryTest] covers the op list on its own; these are the
 * rules on top of it that the `canvas-objects` skill describes —
 * what undo does to a thing still floating above the paper, what settling records,
 * and what autosave must leave alone.
 *
 * Native graphics, so the paper has real pixels: some of these rules are only
 * visible as "the picture changed" or "the picture did not".
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PaintCanvasViewTest {

    private lateinit var view: PaintCanvasView
    private var downTime = 0L

    @Before
    fun layOut() {
        view = laidOutView()
    }

    private fun laidOutView() = PaintCanvasView(ApplicationProvider.getApplicationContext()).apply {
        measure(
            View.MeasureSpec.makeMeasureSpec(W, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(H, View.MeasureSpec.EXACTLY)
        )
        layout(0, 0, W, H)
    }

    // --- gestures ---------------------------------------------------------------

    private fun touch(action: Int, x: Float, y: Float) {
        val now = SystemClock.uptimeMillis()
        if (action == MotionEvent.ACTION_DOWN) downTime = now
        val event = MotionEvent.obtain(downTime, now, action, x, y, 0)
        view.onTouchEvent(event)
        event.recycle()
    }

    private fun tap(x: Float, y: Float) {
        touch(MotionEvent.ACTION_DOWN, x, y)
        touch(MotionEvent.ACTION_UP, x, y)
    }

    private fun drag(x0: Float, y0: Float, x1: Float, y1: Float) {
        touch(MotionEvent.ACTION_DOWN, x0, y0)
        for (step in 1..STEPS) {
            touch(MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * step / STEPS, y0 + (y1 - y0) * step / STEPS)
        }
        touch(MotionEvent.ACTION_UP, x1, y1)
    }

    /** Two fingers either side of ([cx], [cy]), turned [degrees] about it without changing their span. */
    private fun twist(cx: Float, cy: Float, degrees: Float) {
        val r = 60f
        fun fingers(angle: Double): Array<MotionEvent.PointerCoords> {
            val dx = (r * cos(angle)).toFloat()
            val dy = (r * sin(angle)).toFloat()
            return arrayOf(
                MotionEvent.PointerCoords().apply { x = cx - dx; y = cy - dy; pressure = 1f; size = 1f },
                MotionEvent.PointerCoords().apply { x = cx + dx; y = cy + dy; pressure = 1f; size = 1f }
            )
        }
        val props = Array(2) { i ->
            MotionEvent.PointerProperties().apply { id = i; toolType = MotionEvent.TOOL_TYPE_FINGER }
        }
        fun send(action: Int, count: Int, coords: Array<MotionEvent.PointerCoords>) {
            val event = MotionEvent.obtain(
                downTime, SystemClock.uptimeMillis(), action, count, props, coords,
                0, 0, 1f, 1f, 0, 0, 0, 0
            )
            view.onTouchEvent(event)
            event.recycle()
        }
        val start = fingers(0.0)
        touch(MotionEvent.ACTION_DOWN, start[0].x, start[0].y)
        send(MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, start)
        var end = start
        for (step in 1..STEPS) {
            end = fingers(Math.toRadians(degrees.toDouble() * step / STEPS))
            send(MotionEvent.ACTION_MOVE, 2, end)
        }
        send(MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT), 2, end)
        touch(MotionEvent.ACTION_UP, end[0].x, end[0].y)
    }

    // --- set-ups ----------------------------------------------------------------

    /** A committed brush stroke across the top of the paper. */
    private fun drawStroke() {
        view.tool = Tool.BRUSH
        view.color = Color.BLUE
        drag(100f, 200f, 900f, 200f)
    }

    /** A star stamped by a tap in the middle of the paper, still live. */
    private fun stampStar(): PaintCanvasView.LiveShape {
        view.tool = Tool.STAR
        view.color = Color.RED
        tap(CX, CY)
        return view.currentLive as PaintCanvasView.LiveShape
    }

    /** A rectangle lifted off empty paper with the hand, still live and unmoved. */
    private fun liftSelection(): PaintCanvasView.LiveSelection {
        view.tool = Tool.SELECT
        drag(300f, 1300f, 700f, 1700f)
        return view.currentLive as PaintCanvasView.LiveSelection
    }

    /** A lifted selection dragged sideways and settled: a committed [MoveOp]. */
    private fun recordMove(): MoveOp {
        val selection = liftSelection()
        val box = selection.box()
        drag(box.centerX(), box.centerY(), box.centerX() + 150f, box.centerY())
        view.commitLive()
        return view.recordedOps.last() as MoveOp
    }

    private fun pixel(x: Float, y: Float): Int = view.exportBitmap()!!.getPixel(x.toInt(), y.toInt())

    /** A horizontal line across the paper, [i] lines down, each in its own colour. */
    private fun stripe(i: Int): StrokeOp {
        val y = stripeY(i)
        return StrokeOp(floatArrayOf(100f, y, 980f, y), Color.rgb(i * 37 % 200, i * 91 % 200, i * 53 % 200), 12f)
    }

    private fun stripeY(i: Int) = 20f + 30f * i

    /** [ops] replayed from the first one on a fresh view, with no snapshot in the way. */
    private fun replayedFromScratch(ops: List<DrawOp>) = laidOutView().run {
        restoreSession(OpCodec.Session(W, H, null, ops), null, null)
        exportBitmap()!!
    }

    // --- the rules --------------------------------------------------------------

    /**
     * A shape the child has just made is still live, not recorded: undo drops it
     * rather than committing it and walking back over it.
     */
    // pins R-undo-002
    @Test
    fun undoDropsALiveShapeWithoutWalkingHistoryBack() {
        drawStroke()
        stampStar()
        assertEquals(1, view.recordedOps.size)

        view.undo()

        assertNull(view.currentLive)
        assertEquals(1, view.recordedOps.size)
        assertFalse("dropping a live shape leaves nothing to redo", view.canRedo)
    }

    /**
     * Otherwise the undo button sits dimmed while there is plainly something to undo.
     */
    @Test
    fun canUndoCountsALiveShapeWhenHistoryIsEmpty() {
        assertFalse(view.canUndo)
        stampStar()
        assertTrue(view.recordedOps.isEmpty())
        assertTrue(view.canUndo)
    }

    /**
     * Undo does not always mean "gone". A move and a caption are placed by eye, and
     * "not quite right" is the usual reason for undoing one, so both come back live:
     * the selection re-lifted from the restored bitmap, the caption re-boxed. Every
     * other op is a plain step backwards.
     */
    // pins R-undo-001, R-undo-002
    @Test
    fun undoingAMoveGivesBackTheSelectionLive() {
        val move = recordMove()
        assertNull(view.currentLive)

        view.undo()

        assertTrue(view.recordedOps.isEmpty())
        val selection = view.currentLive as? PaintCanvasView.LiveSelection
        assertNotNull("undoing a MoveOp re-lifts its pixels", selection)
        assertEquals(move.src, selection!!.src)
    }

    /**
     * See [undoingAMoveGivesBackTheSelectionLive]: a caption walked back off the op
     * list comes back live, with its words, box and turn.
     */
    // pins R-undo-002
    @Test
    fun undoingATextGivesBackTheCaptionLiveAsItWas() {
        view.tool = Tool.TEXT
        drag(200f, 800f, 800f, 1100f)
        view.typeText("cat")
        view.finishTyping()
        val box = view.currentLive!!.box()
        twist(box.centerX(), box.centerY(), 30f)
        view.commitLive()
        val text = view.recordedOps.last() as TextOp
        assertNotEquals("the twist should have turned the caption", 0f, text.angle, 0.5f)

        view.undo()

        assertTrue(view.recordedOps.isEmpty())
        val live = view.currentLive as? PaintCanvasView.LiveText
        assertNotNull("undoing a TextOp hands the caption back", live)
        assertEquals("cat", live!!.text)
        assertEquals(text.box, live.box())
        assertEquals(text.angle, live.angle, 0.001f)
    }

    // pins R-undo-003
    @Test
    fun undoPastAnUntouchedRestoredSelectionAlsoUndoesTheOpBeforeIt() {
        drawStroke()
        recordMove()
        view.undo()
        assertTrue(view.currentLive is PaintCanvasView.LiveSelection)
        assertEquals(Color.BLUE, pixel(500f, 200f))

        // One press: the restored selection records nothing if dropped, so the
        // press has to go on and take the stroke away too.
        view.undo()

        assertNull(view.currentLive)
        assertTrue(view.recordedOps.isEmpty())
        assertEquals(Color.WHITE, pixel(500f, 200f))
    }

    /**
     * Binning something just made first records it and then relocates it to
     * nowhere (`RelocateOp(…, null)`), so one undo brings it back.
     */
    // pins R-positioning-006
    @Test
    fun binningAFreshThingRecordsItThenRelocatesItToNowhere() {
        stampStar()
        val bin = view.knobCenter(PaintCanvasView.Knob.DELETE)!!
        tap(bin.x, bin.y)

        assertNull(view.currentLive)
        val ops = view.recordedOps
        assertEquals(2, ops.size)
        assertTrue(ops[0] is ShapeOp)
        val relocate = ops[1] as RelocateOp
        assertEquals(listOf(0), relocate.hidden.toList())
        assertNull(relocate.content)
        assertEquals(Color.WHITE, pixel(CX, CY))

        view.undo()

        assertEquals(1, view.recordedOps.size)
        assertTrue(view.recordedOps[0] is ShapeOp)
        assertEquals("one undo brings the star back", Color.RED, pixel(CX, CY))
    }

    /**
     * An empty box is thrown away when it settles. `live`'s setter ends the typing
     * whenever the box stops being the live thing, so no path — settle, undo, bin,
     * new page — leaves a keyboard up for a box that is gone.
     */
    // pins R-undo-004
    @Test
    fun anEmptyFreshTextBoxLeavesNoOpWhenSettled() {
        var keyboardPutAway = false
        view.onTextEditEnded = { keyboardPutAway = true }
        view.tool = Tool.TEXT
        tap(CX, CY)
        assertTrue(view.currentLive is PaintCanvasView.LiveText)

        view.commitLive()

        assertNull(view.currentLive)
        assertTrue(view.recordedOps.isEmpty())
        assertTrue("settling the box being typed into ends the typing", keyboardPutAway)
    }

    /**
     * `Live.toOp()` returns null for it; anything else would make every stray
     * marquee an undo step that changes nothing visible.
     */
    @Test
    fun aSelectionThatNeverMovedLeavesNoOpWhenSettled() {
        val selection = liftSelection()
        assertNull(selection.toOp())

        view.commitLive()

        assertNull(view.currentLive)
        assertTrue(view.recordedOps.isEmpty())
    }

    /**
     * Anything that reads or rewrites history settles the live thing first
     * (`commitLive()` from undo, redo, clearPaper, onSizeChanged and the tool setter).
     */
    // pins R-undo-005
    @Test
    fun settlingALiveShapeIsNewWorkAndClearsTheRedoStack() {
        drawStroke()
        view.undo()
        assertTrue(view.canRedo)
        stampStar()
        assertTrue("a shape still live has not been recorded yet", view.canRedo)

        view.commitLive()

        assertFalse(view.canRedo)
        assertEquals(1, view.recordedOps.size)
        assertTrue(view.recordedOps[0] is ShapeOp)
    }

    // pins R-undo-005
    @Test
    fun redoSettlesTheLiveShapeFirstSoThereIsNothingLeftToRedo() {
        drawStroke()
        view.undo()
        stampStar()

        view.redo()

        assertNull(view.currentLive)
        assertEquals(1, view.recordedOps.size)
        assertTrue("the star was settled, the stroke not redone", view.recordedOps[0] is ShapeOp)
        assertFalse(view.canRedo)
    }

    /**
     * Autosave runs off `exportBitmap()` every 1.2 s. Committing there settled every
     * shape a second after it was drawn, and the adjustable window never opened.
     */
    @Test
    fun exportingDrawsTheLiveShapeWithoutCommittingIt() {
        val star = stampStar()

        val exported = view.exportBitmap()

        assertNotNull(exported)
        assertEquals("the export shows the star", Color.RED, exported!!.getPixel(CX.toInt(), CY.toInt()))
        assertTrue(view.currentLive === star)
        assertTrue(view.recordedOps.isEmpty())
    }

    /**
     * A pick-up deletes nothing. The originals stay in the op list and the held
     * `Live` lists them in `hidden`; settling records `RelocateOp(hidden, content)`,
     * which replay honours by skipping them. Undo pops the relocation and the
     * originals reappear.
     */
    // pins R-positioning-003
    @Test
    fun undoPutsAPickedUpThingBackWhereItWas() {
        stampStar()
        view.commitLive()
        view.tool = Tool.SELECT
        // Picked up and carried off; the paper under it is bare while it is held.
        drag(CX, CY, CX, CY + 500f)
        assertTrue(view.currentLive?.lifted == true)
        assertEquals(Color.WHITE, pixel(CX, CY))

        view.undo()

        assertNull(view.currentLive)
        assertEquals(1, view.recordedOps.size)
        assertEquals("the star is back on the paper", Color.RED, pixel(CX, CY))
    }

    /**
     * A full replay of a long history lays a snapshot every CHECKPOINT_INTERVAL ops
     * but keeps only the last two. It copies only those two — not one per interval
     * that is recycled at once — and keeps the very same ones, so undo walking back
     * past them still lands on the right picture.
     */
    @Test
    fun undoAfterALongRestoredHistoryStillShowsTheRightPicture() {
        val ops = (0 until 60).map { stripe(it) }
        view.restoreSession(OpCodec.Session(W, H, null, ops), null, null)
        assertEquals(listOf(48, 60), view.checkpointCounts)
        assertEquals("only the snapshots that are kept are copied", 2, view.snapshotCopies)

        repeat(30) { view.undo() }

        assertEquals(30, view.recordedOps.size)
        // The undo to 47 ops replayed from the first op and kept 24 and 36; 36 went
        // with the undo to 35.
        assertEquals(listOf(24), view.checkpointCounts)
        assertEquals(4, view.snapshotCopies)
        assertTrue(view.exportBitmap()!!.sameAs(replayedFromScratch(ops.take(30))))
    }

    /**
     * A move of something early leaves no usable snapshot before it, so the replay's
     * snapshots wait until just after the move. Undoing past the move must bring the
     * early thing back and still find snapshots to start from.
     */
    @Test
    fun undoAcrossARelocationOfAnEarlyThingStillShowsTheRightPicture() {
        val moved = StrokeOp(floatArrayOf(100f, 1850f, 980f, 1850f), stripe(2).color, 12f)
        val ops = (0 until 40).map { stripe(it) } + RelocateOp(intArrayOf(2), moved) +
            (41 until 60).map { stripe(it) }
        view.restoreSession(OpCodec.Session(W, H, null, ops), null, null)
        assertEquals(listOf(41, 53), view.checkpointCounts)
        assertEquals(2, view.snapshotCopies)
        assertEquals("line 2 has been moved away", Color.WHITE, pixel(CX, stripeY(2)))

        repeat(20) { view.undo() }

        assertEquals(40, view.recordedOps.size)
        assertEquals("line 2 is back", stripe(2).color, pixel(CX, stripeY(2)))
        assertEquals(listOf(24, 36), view.checkpointCounts)
        assertTrue(view.exportBitmap()!!.sameAs(replayedFromScratch(ops.take(40))))

        repeat(10) { view.undo() }

        assertEquals(listOf(24), view.checkpointCounts)
        assertTrue(view.exportBitmap()!!.sameAs(replayedFromScratch(ops.take(30))))
    }

    private companion object {
        const val W = 1080
        const val H = 1920
        const val CX = 540f
        const val CY = 960f
        const val STEPS = 8
    }
}
