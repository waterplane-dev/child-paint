# CLAUDE.md

Guidance for Claude Code (claude.ai/code) working in **child-paint**.

## What this is

An Android drawing app for a small child on a phone: freehand brush, shape
stamps (line, rectangle, oval, triangle, star, heart), a paint-bucket fill, and
a text tool. The one design choice that explains the rest: **everything is
composited into a single opaque `Bitmap`, and history is a replayable list of
`DrawOp`s layered on top of it.** The bitmap exists because the paint bucket
needs real pixels to flood into; the op list exists because keeping bitmap
snapshots for undo would cost ~8 MB per step. Undo therefore means "clear the
paper, replay every op", which costs a few milliseconds and no memory.

The UI is deliberately flat and scroll-free — every colour, tool, and action is
on screen at once, because a child should never have to discover a hidden
control.

## Commands

```
./gradlew assembleDebug          # debug APK -> app/build/outputs/apk/debug/
./gradlew testDebugUnitTest      # JVM unit tests (Robolectric: OpCodec, History, KidModeState, FloodFill,
                                 #   PictureStore, PaintCanvasView, KidModeDialogs, ParentSettings)
./gradlew installDebug           # build + install on the attached device
./gradlew bundleRelease          # AAB for Play -> app/build/outputs/bundle/release/
```

Builds need JDK 17+ and Android SDK platform 36. A JDK that is *too new* for the
Android Gradle Plugin fails the build, so pin one explicitly if the JDK on PATH
is a recent release.

Release builds are signed from an untracked `keystore.properties` (template:
`keystore.properties.example`). Without it the release build is left **unsigned**
on purpose — falling back to the debug key would produce an artifact that looks
shippable and that Play rejects. See `docs/release-checklist.md`.

## Layout

- `PaintCanvasView.kt` — the paper: bitmap, checkpoints, touch handling, live
  preview of the gesture in flight.
- `History.kt` — the op list and redo stack, which ops are hidden (relocated or
  held), and whether a snapshot is still a usable replay start. No View, no
  bitmaps, so it is unit-tested; new history rules go here, not in the view.
- `DrawOps.kt` — `Tool`/`ShapeKind`/`ShapeStyle` enums and the `DrawOp` types,
  plus the shape path maths (star, heart, triangle, and the opt-in dress-up
  shapes).
- `ObjectPicker.kt` — the hand tool's brain: which op is under a finger, and
  what later ops sit on it and have to come along when it is picked up.
- `OpCodec.kt` — the op list to JSON and back, so objects survive a restart.
  The file outlives the code that wrote it: read its compatibility rules before
  changing an op. An op it cannot read becomes an `UnknownOp` that keeps its
  slot (`RelocateOp.hidden` is positional) and is written back verbatim.
- `AtomicWrite.kt` — every file the app keeps goes through `writeAtomically`
  (temp file, fsync, rename). A kill is the normal exit from kid mode.
- `PictureStore.kt` — "My pictures": saved drawings kept in `filesDir/pictures/`
  as op lists, so an old picture opens with its things still pickable.
- `FloodFill.kt` — scanline paint bucket. Matches within a colour tolerance on
  purpose: strokes are anti-aliased, so an exact-match fill would stop at the
  first blended pixel and leave a halo.
- `KidModeState.kt` — the unattended-child session, persisted in SharedPreferences.
- `ParentSettings.kt` — the two opt-in extras (photo paper, dress-up shapes),
  persisted the same way and off by default.
- `PhotoPaper.kt` — decodes a picked photo and letterboxes it into a
  canvas-sized bitmap.
- `KidModeDialogs.kt` — the parent's setup dialog and the guarded unlock flow.
- `BrushSizeSlider.kt` — the brush-size control: a wedge in the current colour
  whose thumb dot shows the size; the whole wedge is the tap target.
- `KidChrome.kt` — the one button style and chrome helpers (see Look and feel).
- `SquareView.kt` — a view that is as tall as it is wide. The colour swatches are
  weight-laid-out, so a fixed height made them ellipses on most screen widths.
- `MainActivity.kt` — builds the toolbar in code (weighted grid rows, so it fits
  any screen width), owns colour/tool selection, the keyboard for text, autosave, and
  save-to-gallery.

## Look and feel

The chrome is one design system built from the tokens in
`res/values/colors.xml`, with one button style (`KidChrome.kt`) and vector
toolbar glyphs, never emoji. **Read `docs/design-system.md` before changing any
chrome, colour, icon, font, button, sheet or dialog.** One rule from it matters
beyond the UI: changing the font changes how a saved `TextOp` wraps (it stores
the size it was fitted at), so do not change the font casually.

## Things that will bite you

Area rules live in skills, loaded when you edit that area: **`canvas-objects`**
(live shapes, the hand, selection, knobs, the text tool, shapes, the tool drawer,
and how undo treats them — the rules `PaintCanvasViewTest` pins) and
**`kid-mode`** (lock and unlock, the timer alarm, the parent extras and photo
paper, edge-to-edge). The rules below apply to any change.

- The activity is **locked to portrait**. Op coordinates are stored in canvas
  pixels, so a size change would misplace every replayed op. Unlocking rotation
  means normalising those coordinates first. The same rule is why the keyboard
  must never resize the paper and why the toolbar is reparented, not hidden.
- `restoreSession()` puts back the saved op list (`canvas-ops.json`) over its
  photo (`paper-<id>.png`), and falls back to the flat `canvas.png` as a
  `basePicture` when the ops cannot be used. Ops are canvas pixels, so they are
  only installed once the paper is laid out at the *width* they were saved at
  (`fitsPaper`; height may differ — that is just the toolbar extra); until
  then (and for good after the first touch) the flat picture stands in, and
  `saveSession()` returns null so the stand-in never overwrites the saved ops.
  Undo walks back to `basePicture`, not to a blank page — that is intended.
  `setPaperPicture()` (the photo extra) does the same but clears the op list
  first: a new page is a new picture, and replaying the old ops would stamp a
  child's drawing onto a photo they have never seen.
- A finished shape does not go into the bitmap: it stays a
  `PaintCanvasView.Live` (`LiveShape`, `LiveSelection`, `LiveText`, `LiveGroup`;
  one shared drag box, so one finger drags and two pinch and twist) until the
  child touches elsewhere, changes tool or undoes. Anything that reads or
  rewrites history settles it first —
  `settlingALiveShapeIsNewWorkAndClearsTheRedoStack`,
  `redoSettlesTheLiveShapeFirstSoThereIsNothingLeftToRedo`.
- `exportBitmap()` draws the live shape into the copy instead of committing it
  (`exportingDrawsTheLiveShapeWithoutCommittingIt`), and the copy must then be
  *mutable* — `Canvas` rejects an immutable one, which is a crash.
- The save button opens **My pictures**: "Save this picture" (gallery PNG *and*
  an editable copy) plus a tile per kept picture. Opening one first puts the
  current paper away — under its own picture, or as a new one — unless it is
  blank, so opening never costs a drawing. `currentPictureId` (persisted) makes a
  re-save update the picture it came from; clear, plain paper and a new photo
  drop it, so a new page never overwrites the one it replaced. A store save with
  no session (ops still waiting for their paper size) leaves the stored ops alone.
  Hidden in kid mode along with the save button.
- The toolbar is **reparented**, not rebuilt, when the hide-the-tools extra is
  switched on: it moves from `paperColumn` into `toolbarOverlay` and floats over
  the paper. It cannot simply be hidden in the column — that resizes the canvas,
  and a size change recreates the bitmap while op coordinates are canvas pixels,
  so the picture would shift under the child every time the tools opened.
- `replayAll()` never stretches `basePicture`. At the paper's width (the normal
  case, and the toolbar extra, which only changes height) it is drawn 1:1 from
  the top-left, where the ops drawn over it expect it; shrinking it to fit the
  new height slid the photo out from under them. Any other width is scaled to
  *fit*, because stretching would squash a face.
- Autosave hands the IO thread an unencoded `OpCodec.Session`; `OpCodec.encode`
  must not run on the UI thread (the JSON grows with every stroke point). Ops are
  immutable, which is what makes handing them across safe — keep them so.
- Autosave writes `filesDir/canvas.png` (plus `canvas-ops.json`, and the photo
  once as `paper-<id>.png`) ~1.2 s after each finished op **and** on `onStop`.
  The debounced write is not belt-and-braces: kid mode blocks Home and Back, so
  killing the app is the only exit a child can reach, and a kill never runs
  `onStop`. It is separate from the 💾 button, which exports to the gallery.
  The debounce has a 10 s ceiling (`AUTOSAVE_MAX_WAIT_MS`): a child who never
  pauses would otherwise never be saved.
- Every file read and write goes through one **process-wide** executor
  (`MainActivity.IO`), including the restore in `onCreate`. Per-activity, a
  recreated activity read `canvas-ops.json` while its predecessor's last save
  was still writing it, restored stale ops, and autosaved them over the fresh
  ones. Autosave is held off (`restored`) until the restore has landed.
- Kid mode lives on disk, deliberately: the activity re-applies it from
  `KidModeState` in `onStart`, so a force-stop re-enters kid mode instead of
  escaping it. The timer is an absolute deadline
  (`KidModeStateTest.aDeadlineInThePastHasExpired`).
- `startLockTask()` is best-effort. Without device-owner provisioning Android
  shows a confirmation prompt and lets the user unpin by swiping up and holding.
  The persisted session is what actually holds the line; pinning just raises the
  bar. Do not claim the app is escape-proof.
- `OpCodec`'s compatibility rules (header of `OpCodec.kt`) protect every saved
  picture: a new kind of op gets a new `t` and an existing op is never reshaped;
  a new field is optional with a default; `VERSION` goes up only for a change old
  readers would get *wrong*, and a file from a newer version is refused (the flat
  picture stands in). Breaking one throws away a child's kept pictures.
- The app declares no `INTERNET` permission and sets `allowBackup="false"` with
  backup and device-transfer rules that exclude every domain (`AndroidManifest.xml`,
  `res/xml/`). The privacy policy and
  Play listing say nothing leaves the phone and nothing is backed up or
  transferred; a new permission, network call or SDK, or re-enabled backup, makes
  them false — change `docs/` in the same commit.

## Publishing

`docs/` holds everything the Play submission needs: `privacy-policy.md` (served
by GitHub Pages once the repo is public — Play's Families policy makes that URL
mandatory), `store-listing.md`, and `release-checklist.md`. Claims about kid mode
in any of them must stay inside what screen pinning actually does; see the
`startLockTask()` bullet above.

## USMC conventions

This repo is driven via USMC (remote phone control of the `claude` CLI). Follow:

- **Outbox** — save screenshots / artifacts meant for the phone into
  `.claude/outbox/` (or a top-level `.outbox/`). Only these surface in the
  phone's curated gallery; anything else is buried in the broad "this repo" tab.
- **Inbox** — files sent from the phone land in `.claude/inbox/`; read uploads
  from there.
- Both inbox and outbox are gitignored — never commit their contents.
