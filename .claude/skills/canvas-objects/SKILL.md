---
name: canvas-objects
description: "Rules for things that float above the paper before they settle: live shapes, the hand (Tool.SELECT, ObjectPicker, RelocateOp/GroupOp/MoveOp), the selection rectangle, the five knobs, the text tool and its keyboard, shape styles and dress-up shapes, the tool drawer, and how undo, redo and checkpoints treat them. Load before editing PaintCanvasView.kt, ObjectPicker.kt, History.kt, DrawOps.kt, the tool or text code in MainActivity.kt, or PaintCanvasViewTest."
---

# Canvas objects

Moved out of CLAUDE.md's "Things that will bite you"; the always-on rules there
(a finished shape stays out of the bitmap, ops are canvas pixels, autosave)
still apply. Test names in backticks are in `PaintCanvasViewTest` unless
prefixed with their class.

- The hand's rectangle (`Tool.SELECT` dragged on empty paper) lifts pixels but
  **cuts nothing** until the selection settles: the pixels stay in the bitmap and the
  floating copy is painted over a paper-coloured hole at draw time. That is why
  undoing a selection is free — `discardLive()` drops it and the picture is
  already correct — and why `drawLive()` has to paint the hole in the export
  copy too, or an autosave taken mid-drag stores the piece twice.
- `MoveOp` stores no pixels. It re-reads them out of the bitmap it is handed,
  which during a replay is exactly the state it saw when committed, so the move
  reproduces itself; keeping a copy would hang a bitmap off every drag. It also
  guards `Bitmap.createBitmap` returning the *source* for a whole-bitmap subset,
  which would mean erasing and recycling the live paper.
- The second pointer is still ignored everywhere except on a live shape. That
  rejection is deliberate (it is the palm of the hand holding the phone); pinch
  and twist are the one place it is wanted, gated on `adjusting`.
- Undo drops a live shape and `canUndo` counts it; an undone `MoveOp` or
  `TextOp` comes back live; an untouched restored selection is dropped and the
  same press goes on — `undoDropsALiveShapeWithoutWalkingHistoryBack`,
  `canUndoCountsALiveShapeWhenHistoryIsEmpty`,
  `undoingAMoveGivesBackTheSelectionLive`,
  `undoingATextGivesBackTheCaptionLiveAsItWas`,
  `undoPastAnUntouchedRestoredSelectionAlsoUndoesTheOpBeforeIt`.
- The toolbar is nine tools plus a **"..." drawer**, which is exactly two rows of
  five; the drawer itself is a grid of `MORE_TOOLS` shapes, `MORE_PER_ROW` to a row. It was eleven tools and a lonely orphan row, and the answer to "there are
  too many shapes to aim at" is not a third row. `TOOLS` is what a child reaches
  for without thinking; `MORE_TOOLS` (and the dress-up extras) live in the
  drawer, and the drawer button *wears the icon of whatever was picked out of it*
  — otherwise the toolbar shows no selected tool at all while one is active.
- A selection is grown to a **two-centimetre minimum** (`MIN_SELECTION_MM`,
  measured in real millimetres via `COMPLEX_UNIT_MM`, clamped because some
  devices report a nonsense `xdpi`) and slid back inside the paper, and a plain
  tap grabs a box that size. Short drags used to be rejected outright, which is
  why selecting felt like it did nothing: a small child's drag is a smudge.
- The marquee is two strokes — a pale solid halo under dark dashes. One
  translucent grey box disappeared into a dark scribble, which is precisely the
  picture someone is most likely to be moving something around on.
- Text is a box, and the **font size is an output**. The child draws the
  rectangle; `LiveText.reflow()` sets the size to the largest at which the words
  fit it (`fitTextSize`: wrapped to the width, inside the height, no word broken)
  and `drawTextBox` centres the block in it. So typing more makes letters
  smaller, the size knob and a pinch resize the box and the words follow, and the
  size slider does not touch text. `TextOp` still stores the size it was fitted
  at, so replay never refits.
- There is **no text dialog**. Typing goes to an invisible `textInput` field in
  the activity layout, and every change is handed to `typeText()`, which refits
  the live box on the paper; the done key is `finishTyping()`. `live`'s setter
  puts the keyboard away (`onTextEditEnded`) whenever the box stops being live
  (`anEmptyFreshTextBoxLeavesNoOpWhenSettled`). The keyboard must never resize
  the paper (op coordinates are canvas pixels): on API 30+ the window is
  `adjustResize` under edge-to-edge, which does not resize but reports the IME
  inset, and `keepTypingInView()` *translates* the paper column up so the box
  clears it; below 30 it is `adjustNothing`.
- Every live thing has **five knobs on strings**, whatever its size: move
  (below), size (off the corner), turn (above, purple, so green means only
  "done"), a red bin and a green tick (the other two corners). Bin and tick act
  on lift, only if the finger is still on them; the tick just settles
  (`commitLive()`) for a child who wants the knobs gone. Binning:
  `binningAFreshThingRecordsItThenRelocatesItToNowhere`; a selection is binned
  as an `EraseOp` of the pixels it lifted. The knobs duplicate body-drag and
  pinch on purpose — a four-year-old's fingertip covers a small shape
  (R-positioning-001); do not remove them as redundant. Knobs work off finger
  *deltas*, so one pulled back onto the paper at an edge, or swung round another
  (`knobPlaces`), still moves the thing exactly as far as the finger moved.
- Dragging out a shape, text box or selection hangs the pulled corner a
  string's length **above** the finger (`dragCorner`), easing in over the first
  few millimetres so it does not jump on touch-down. A plain tap with a shape
  tool stamps a 3 cm shape.
- The hand (`Tool.SELECT`) picks up what is already placed. `ObjectPicker`
  finds the topmost op under the finger and carries every later op mostly inside
  it; a later bucket fill is carried only if, re-run on the transparent carry
  layer, it stays off the layer's edge — one that escapes was a background fill.
  Several things travel as one `GroupOp` (a rendered layer, so a carried fill
  cannot flood into what it lands on); one brush line goes back as a remapped
  `StrokeOp`, one shape or text as itself. A later `MoveOp` over it, or a
  `ClearOp`, makes it unpickable — the hand then falls back to the rectangle.
  A tap on empty paper that puts a held thing down does only that.
- A pick-up deletes nothing: settling records a `RelocateOp(hidden, content)`
  that replay skips, and undo brings the originals back
  (`undoPutsAPickedUpThingBackWhereItWas`). Hence checkpoints go through
  `checkpointUsable()` before replay
  (`HistoryTest.aSnapshotIsUnusableOnceALaterRelocationReachesIntoIt`), and
  `checkpointDuringReplay()` takes no snapshot while something is held and measures
  its interval from the last *usable* snapshot — measured from a dead one, every
  undo after moving something old replayed from the first op. A pick-up nobody
  moved records nothing.
- Tapping a live text without moving brings the keyboard back — there is nowhere
  else a child would find "edit this". An empty box is thrown away on settle or
  done (`anEmptyFreshTextBoxLeavesNoOpWhenSettled`), recorded as a deletion if
  the hand had picked it up; undo on an empty fresh box just removes it.
- `Live.toOp()` may return null: a selection made and never moved leaves no op
  (`aSelectionThatNeverMovedLeavesNoOpWhenSettled`).
- `ShapeStyle` defaults to `FILLED`, not `OUTLINE`. `FILLED_OUTLINE` derives its
  rim from the fill (`shapeOutlineColor`) rather than taking a second colour, and
  strokes it at half the brush width: at the fat end of the size slider a
  full-width rim is wider than most shapes are tall and swallows the shape.
- Dress-up shapes are drawn from the same drag rectangle as the other shapes.
  Glasses and umbrella draw in two passes, because their wire parts (the bridge,
  the handle) are zero-area paths that vanish under `Paint.Style.FILL`.
