# Design system

How the app's chrome looks and why. Moved out of `CLAUDE.md`, which is loaded
into every session; read this before changing any toolbar icon, colour, font,
button, sheet or dialog.

## Look and feel

The chrome is one design system, and all of it is built from the tokens in
`res/values/colors.xml`: a cream tray, warm near-black ink, one orange accent.
Nothing in the UI uses a literal colour that is not one of those (the canvas
palette and the knobs are drawing colours, not chrome).

- `KidChrome.kt` is the one button. A control is a *face on a lip* — a rounded
  face standing on a 4 dp darker band, like a key on a toy keyboard. Pressing
  sinks the face onto the lip (`state_pressed` in the `StateListDrawable`) and
  `squishOnPress()` scales the view down and springs it back with overshoot,
  ticking the haptics on the way down. The selected tool wears the accent face
  with a white glyph (`setSelectedLook`). Do not add a second button style.
- A colour swatch is a `SwatchDrawable`: the colour on its own darker lip, with a
  gloss, and a double ring (ink outside, white inside, so it reads on the black
  swatch and the white one) when chosen. The chosen one also rests at 1.2× and
  one dp higher in Z, so it overlaps its neighbours rather than the other way
  round. That is why every row is `clipChildren = false`.
- The size control is `BrushSizeSlider`, not a `SeekBar`: a wedge from thin to
  fat in the colour that will come out of the brush, with a thumb that shows
  the size as a dot. The wedge is painted in the eraser's pink when the eraser
  is the tool. The quadratic dot size matches `progressToWidth`.
- Hints go through `toast()` in the activity, which is no longer a system toast
  but a dark pill (`hintPill`) that drops in at the top of the paper and fades.
  One at a time; a new one replaces whatever is up. Keep calling `toast()`.
- The drawer and My pictures are `BottomSheetDialog`s built by `kidSheet()`:
  a title, a close button, the content, opened fully (`STATE_EXPANDED`,
  `skipCollapsed`) so a tall grid never arrives half-hidden behind a peek.
- Dialogs are `MaterialAlertDialogBuilder`, themed in `values/themes.xml`: the
  positive button is a filled accent pill, the rest plain text, so the one to
  press is the one that looks like a button. The parent's dialogs use Material
  chips, check boxes and outlined text fields; the error shows under the field.
- The typeface is Fredoka (`res/font/`, OFL — notice in `docs/fonts/`), applied
  through the theme to every text and, via `captionTypeface` in `DrawOps.kt`,
  to the text tool. The canvas installs it once in its `init`. **Changing the
  font changes how a saved `TextOp` wraps**: the op stores the size it was
  fitted at, in the old font's metrics, so an old caption may wrap differently.
  That was accepted once, for this font; do not change the font casually.
- The launcher icon is a vector (`ic_launcher_foreground` + `_monochrome`) and
  the Android 12+ splash takes the same sky from `values-v31/themes.xml`. The
  three theme files (`values`, `-v27`, `-v31`) share `Base.Theme.ChildPaint`;
  each per-API file repeats the attributes of the one below it, because a
  qualifier replaces the style, it does not extend it.

## Toolbar glyphs

Every toolbar glyph is a vector drawable in `res/drawable/ic_*.xml`, tinted with
one colour. They used to be emoji, which rendered as a mix of full-colour glyphs
(bucket, sponge, floppy) and monochrome symbols (□ ○ △) — the set never read as
one toolbar. Do not reintroduce emoji here. Strokes are 2.5 units on a 24 grid:
the 2-unit originals read as hairlines once the buttons got chunky.
