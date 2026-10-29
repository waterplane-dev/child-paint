---
name: kid-mode
description: "Rules for the unattended-child session and the parent's extras: kid-mode lock and unlock, the unlock lockout, the expiry alarm, holding the lock for the extras, photo paper (PhotoPaper, useBlankPaper, clearing over a photo), and edge-to-edge/cutout. Load before editing KidModeState.kt, KidModeDialogs.kt, ParentSettings.kt, PhotoPaper.kt, the lock, timer or photo code in MainActivity.kt, or the values-v27/v31 themes."
---

# Kid mode and the parent extras

Moved out of CLAUDE.md. Two kid-mode rules stay always-on there: kid mode lives
on disk (a force-stop re-enters it), and `startLockTask()` is best-effort, so
never claim the app is escape-proof.

- Clearing does **not** get rid of a photo: `ClearOp` paints the paper colour
  over it, but `basePicture` stays installed and undo walks back onto it. That is
  right for the clear button and wrong for "done with this photo", which is what
  `useBlankPaper()` is for — it drops `basePicture` and the history with it. The
  photo button offers it as "Plain paper"; without that there was no way out of a
  photo at all, which is exactly how it shipped the first time.
- `PhotoPaper` returns a bitmap that is exactly canvas-sized, letterboxed on the
  paper colour. It has to: `replayAll()` draws a
  same-width `basePicture` 1:1 from the top-left and only *fits* any other width,
  so a photo of another shape would not line up with the ops drawn over it.
- The extras are reached by **holding** the lock in parent mode, where a tap
  starts kid mode. In kid mode that hold is the unlock instead, which is what
  keeps a child out of the photo picker — the gate is the mode, not a barrier.
- The expiry alert is fired from the one-second tick and guarded by a persisted
  `KEY_ALERTED`. Without the flag it re-fires every second while the overlay is
  up; without *persisting* it, a relaunch after time is up sets it off again.
  The ringtone is held so unlock can silence it, and it stops itself after
  `ALARM_MS` regardless.
- The window is edge-to-edge (`setDecorFitsSystemWindows(false)` plus inset
  padding on the root, and `windowLayoutInDisplayCutoutMode=shortEdges` in
  `values-v27` and `values-v31`). Both parts are needed: without the cutout mode the notch strip
  stays black once kid mode hides the system bars.
- The unlock lockout (`KidModeState.registerFailedUnlock`) is deliberately
  charged only to the **last** step of the unlock — the PIN when one is set. If a
  wrong sum counted, a child jabbing at the maths question would lock the parent
  out for five minutes at a time, which is a denial of service against the person
  the feature exists to serve.
- The lockout deadline is a persisted wall-clock instant, so killing the app
  does not reset it (`KidModeStateTest.wrongAnswersLockOutOnlyAfterTheLimit`).
