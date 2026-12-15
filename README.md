# GPS Stamp Camera (Android)

Take a photo and the app burns the GPS coordinates into the **bottom-left corner** of the image:

```
Lat: 35.227085° N
Lon: 80.843124° W
Alt: 229 m   ±4 m
2026-12-14 10:42:07 EST
```

White text on a translucent dark box, sized to the photo, so it reads on bright or dark scenes.
Stamped photos are saved to **Pictures/GPSStamp** in the phone's gallery. The same coordinates
are also written to the photo's EXIF GPS tags, so mapping tools can read them.

## How it works
- **Location:** Android's built-in `LocationManager`, GPS plus network providers. The best fix
  is shown live at the top of the screen. No Google Play Services needed.
- **Camera:** opens the phone's own camera app (`ACTION_IMAGE_CAPTURE`) for full-quality photos.
- **Stamping:** corrects the photo's rotation, draws the label, saves a JPEG (quality 92). Photos
  larger than 4096 px on the long edge are scaled down to that size.
- If there is no GPS fix yet, the photo is stamped "Location unavailable". Wait for the
  coordinates to appear on screen before shooting.

Requires Android 7.0 (API 24) or newer. Asks for location permission on first launch, and for
storage permission only on Android 9 and older.

## Build
**Android Studio:** File → Open → this folder, then press Run with a phone connected (USB
debugging on). Android Studio downloads the SDK and dependencies itself.

**Command line** (with the Android SDK installed and `ANDROID_HOME` set):
```bash
./gradlew assembleDebug
```
The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

**GitHub:** push this folder to a GitHub repo. The included workflow
(`.github/workflows/build-apk.yml`) builds the APK and attaches it to the run as a downloadable artifact.

## Files
- `app/src/main/java/.../MainActivity.kt`: screen, permissions, camera launch
- `app/src/main/java/.../LocationTracker.kt`: GPS listener that keeps the best fix
- `app/src/main/java/.../PhotoStamper.kt`: rotation, drawing the label, EXIF, saving to the gallery
