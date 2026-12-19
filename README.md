# M BOX — Android OTT Streaming Platform

Complete production-oriented Kotlin Android application (`com.mbox.app`), separate HTML Admin Console (`admin-panel/admin.html`), and Firebase Backend (`backend/`).

## Project Structure

- `app/` — Android Kotlin application (Android 8.0+ / SDK 36, Media3 ExoPlayer 1.11.1, Firebase BoM 35.2.0, Credential Manager Google Sign-In, App Check, EncryptedSharedPreferences, R8 obfuscation)
- `admin-panel/` — Standalone dark-themed HTML5/CSS3/JS Admin Console (Channels, Movies, Playlists/M3U, Users & Live Presence, Ban/Unban/Warn, Notices, Adsterra SmartLink, Player/Watermark, FCM Broadcasts, App Updates, Banners/Categories)
- `backend/` — Firebase Realtime Database security rules (`database.rules.json`), Cloud Functions v2 (`functions/index.js`), Firebase config (`firebase.json`, `.firebaserc`), and local admin claim script (`scripts/set-admin.js`)
- `FIREBASE_SETUP.md` — Step-by-step instructions for SHA-1/SHA-256 fingerprints, Google Sign-In, App Check, RTDB rules deployment, and signed release builds.

## Building Signed Release APK / AAB

1. Copy `keystore.properties.example` to `keystore.properties` and configure your release keystore.
2. Ensure `app/google-services.json` is up to date with your SHA fingerprints.
3. Build from Android Studio or CLI:
   ```powershell
   gradle assembleRelease
   ```
   Output APK: `app/build/outputs/apk/release/app-release.apk`
