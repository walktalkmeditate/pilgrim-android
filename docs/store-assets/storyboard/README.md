# Google Play storyboard

Eight screenshots that make one picture scroll: one walk, from moonset at dawn to lanterns at night. It is the App Store storyboard of pilgrim-ios (`docs/app-store/storyboard`) in Google Play's 9:16 shape, with the Android app's own screens.

```bash
./make.sh         # paints everything and writes eight 1440x2560 JPEGs here
./make.sh board   # keeps the painted landscape, for new screens or words
```

It needs Chrome, ImageMagick, and an up-to-date pilgrim-ios checkout beside this repository, which holds the Emaki brush and the fonts. If yours is elsewhere, set `PILGRIM_IOS`.

- `paint.js` is the landscape. A page is 1,000 wide, and things that cross two pictures stand on the thousands.
- `board.html` holds the words and the phones.
- `screens/` holds the app screens at 1280x2856, all of made-up walks. Pictures 1 to 6 are light and 7 and 8 are dark.
- `make_walks.py` writes those walks from the iOS demo data into a `.pilgrim` file to import in the app. Never use real walks here: this repository is public.

To retake the screens, use an emulator with a 1280x2856 display, import the made-up walks, and turn on Android's demo mode for a clean status bar. `adb emu geo fix` can lead a live walk along a route from open-pilgrimages.

Google Play takes two to eight phone screenshots, without transparency, and asks for 9:16 to feature an app.
