# Colora (Android)

[<img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="60">](https://apps.obtainium.imranr.dev/redirect?r=obtainium://add/https://github.com/wuttttta/coloring-app)

Tap the badge on your phone to add the app to [Obtainium](https://obtainium.imranr.dev/); it then
updates itself from this repo's [releases](https://github.com/wuttttta/coloring-app/releases). You can
also install the APK by hand from the
[latest release](https://github.com/wuttttta/coloring-app/releases/latest).

A coloring book for small children: pick a picture, pick a color, tap or paint. No ads, no
purchases, no accounts, no internet, no permissions, and no text to read.

## What it does

- **21 pictures** to color (cat, fish, butterfly, rocket, dinosaur, robot, ...) plus a **blank page**
  for free drawing.
- **Your own drawings**: the "+" card takes a picture from the phone (a photo of a drawing on paper,
  a scan, any image), turns it into lines and adds it as a page to color. Hold such a page to delete it.
- **Bucket**: tap an area and it fills, spreading out from the finger.
- **Magic brush**: paints with the finger or a pen but **stays inside the lines** of the area where
  the stroke started.
- **Marker**: paints anywhere. **Eraser**. Three sizes.
- **20 colors and a rainbow** (the rainbow changes color along the stroke, or fills with a gradient).
- **Undo** for everything, including the bin (which wipes the page), so nothing a child taps is final.
- The lines always stay on top: scribbling can't ruin the drawing.
- **Two fingers zoom and move** the page; the magnifier goes back to the whole page.
- **Pen support**: pressure changes the line width, the pen's eraser end or side button erases, and
  while the pen is on the screen fingers and the resting hand are ignored.
- Every page **keeps its colors** when you leave it; the gallery shows each page as it was left.
- The **camera** button puts a copy of the picture in the phone's gallery (`Pictures/Colora`).
- **Confetti** when a whole page is colored, and when a picture is saved.
- Full screen and landscape only, so the system buttons are out of the way of small hands.

## Why it is built this way

Before writing it I looked at what exists (December 2026). The short version:

- The category leader on Android, RV AppStudios' "Coloring Games", has 100M+ installs and is
  free with **no ads and no in-app purchases**; its listing leads with tap-to-fill, plus brushes,
  glow pens and stickers. Most other kids' coloring apps are free with ads, or lock most pages
  behind a subscription (around $7 a month or $30 a year).
- What parents complain about in reviews is, first, **ads** (about a third of 1-star reviews in the
  kids category in one analysis) and then **paywalls** that leave the free version nearly empty.
  Common Sense Media's reviews make the same points: children tap ads by accident while choosing a
  drawing, and locked content is a bad model for them.
- Design guidance for young children (Google's "Building for kids", Nielsen Norman Group): very big
  touch targets, simple gestures (tap, drag), pictures instead of text, nothing a child can't undo,
  and expect accidental touches near the screen edges.

So: everything is free and offline, there is nothing to tap that leaves the app, the controls are
icons sized from the screen height, tap-to-fill is the default tool, and every action can be undone.

## Written and verified

| | State |
|---|---|
| Region finder (which pixels belong to which area) | Unit-tested in CI against all 22 shipped pages |
| Drawings | Rendered and checked by eye; every area is closed (the generator counts them) |
| Builds, signs, publishes a release | See the [Actions tab](https://github.com/wuttttta/coloring-app/actions) |
| Everything on screen: gallery, painting, fill, zoom, undo, saving | **Written, not yet run on a phone** |
| Turning a picture into lines | Unit-tested on a synthetic drawing; **not yet tried on real photos** |
| Pen pressure, pen eraser, palm rejection | **Written, not tested with a pen** |

There is no Android emulator where this was written, so the first real run is on a phone
(a Galaxy A34, Android 14). This table is updated as things are confirmed there.

## The drawings

All pictures and icons are original and are generated from code in this repo:

    python3 tools/make_pages.py     # needs chromium, Pillow, numpy
    python3 tools/make_icons.py

`make_pages.py` holds each page as SVG, renders it to `app/src/main/assets/pages/`, and writes
`regions.txt` (the number of fillable areas per page), which the unit test compares with what the
app's own code finds. To add a page, add an entry to `PAGES` and run it.

## Signing

`signing/release.p12` is committed. It's a throwaway key that only identifies this sideloaded app
to itself (so updates install in place), not a secret; same pattern as this account's other
Obtainium-distributed apps.

## Build

    ./gradlew testDebugUnitTest assembleRelease

Needs Android 10 or newer.
