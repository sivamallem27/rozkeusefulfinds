# Stereo Swap

Android app (Android 10 or newer) that swaps the LEFT and RIGHT audio channels, so earphones
wired the wrong way round sound correct. You turn it on and off with a **"Swap L/R" tile** in the
quick settings panel.

## Download

Every push builds the app automatically. Get the newest APK from
**Releases → "Stereo Swap (latest build)" → StereoSwap.apk**:
https://github.com/sivamallem27/StereoSwap/releases/latest

## Build it yourself (no computer needed: GitHub builds it for you)

1. Create a free account at github.com and make a new **public** repository (for example `StereoSwap`).
2. Upload every file from this folder, **keeping the folders** (`app/...`, `.github/workflows/build.yml`).
   Uploading is easiest from a desktop browser: drag the whole folder onto the "uploading an existing file" page.
3. Open the **Actions** tab. The "Build APK" job starts automatically and takes about 3 minutes.
4. Open the finished run and download **StereoSwap-apk** (a zip with `app-debug.apk` inside).
5. Unzip it on your phone and install the APK (allow "install unknown apps" when asked).

Using Android Studio instead? Open this folder and press Run.

## Use

1. Open Stereo Swap once and allow the permissions.
2. Swipe down twice from the top, tap the pencil (edit) icon, and drag **Swap L/R** into your tiles.
3. Tap the tile. Allow the "start recording/casting" prompt and choose **Entire screen**.
   Nothing is recorded or saved: the app only reads the sound, swaps it and plays it back.
4. To turn it off, tap the tile again or use **Stop** in the notification.

## Muting the original sound (important)

Android plays the app's original sound as well, so the app has to mute it:

- **Music players that announce their audio** (Spotify and many others) are muted automatically.
- **Every other app (YouTube, Chrome, Instagram, ...)** works once you grant one permission, one time:

  ```
  adb shell pm grant com.stereoswap android.permission.DUMP
  ```

  Run it from a PC with ADB, or on the phone itself with **LADB** or **Shizuku + a terminal app** over
  Wireless debugging. Without it, those apps play both versions together and sound "centred" instead of swapped.

## Limits

- Adds a small delay (about 50 to 100 ms). Fine for music and videos, but noticeable in fast games.
- Apps that block audio capture (some DRM video or banking apps) can't be swapped.
- Android asks for the capture permission each time you turn the swap on. That's a system rule.
