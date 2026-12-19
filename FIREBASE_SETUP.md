# M BOX — Firebase, Google Sign-In, App Check & Security Setup Guide

Project ID detected from your `google-services.json`: **`mrghost-53f84`**  
Realtime Database URL: **`https://mrghost-53f84-default-rtdb.asia-southeast1.firebasedatabase.app`**  
Android Package Name: **`com.mbox.app`**

> **Important Note on Your Current `google-services.json`:**  
> In your uploaded `google-services.json`, `"oauth_client": []` is currently empty. Google Sign-In on Android requires adding your **SHA-1** and **SHA-256** signing fingerprints in Firebase Console, enabling **Google** as a Sign-in provider, and downloading the updated `google-services.json` into `app/google-services.json`.

---

## 1. Obtain Debug & Release SHA-1 / SHA-256 Fingerprints

SHA-1 and SHA-256 fingerprints publicly identify your app's APK signing certificate so Google Play Services can issue OAuth tokens for `com.mbox.app`. They are **not** passwords or secret login tokens.

### Option A — Using Gradle Signing Report (inside project root)
```powershell
.\gradlew signingReport
```
*(Or using the locally installed Gradle 9.5.0: `gradle signingReport`)*

### Option B — Using `keytool` directly

**Debug keystore (Windows):**
```powershell
keytool -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
```

**Create & inspect a Release keystore (for Play Store / production APK):**
```powershell
keytool -genkeypair -v -keystore release-keystore.jks -keyalg RSA -keysize 2048 -validity 10000 -alias mbox_release
keytool -list -v -keystore release-keystore.jks -alias mbox_release
```
Copy `keystore.properties.example` to `keystore.properties` (gitignored) and fill in your release keystore credentials. Never commit `.jks`, `.keystore`, or `keystore.properties`.

---

## 2. Register Fingerprints & Enable Providers in Firebase

1. Open **Firebase Console** -> Project **`mrghost-53f84`** -> **Project Settings** -> **Your apps** -> **`com.mbox.app`**.
2. Click **Add fingerprint** and paste:
   - Debug **SHA-1** and **SHA-256**
   - Release **SHA-1** and **SHA-256** (and Google Play App Signing SHA-1/SHA-256 if publishing to Play Store).
3. Go to **Authentication** -> **Sign-in method** -> enable:
   - **Google** (set Project Support Email and save)
   - **Email/Password** (used by authorized administrators in `admin.html`)
4. Re-download `google-services.json` via Firebase CLI and save it to `app/google-services.json`:
   ```powershell
   npx -y firebase-tools@latest apps:sdkconfig ANDROID 1:577800510502:android:9a5012f1f1bc5bfb331ae7 --project mrghost-53f84 > app\google-services.json
   ```
   Verify that the new `app/google-services.json` now contains a non-empty `"oauth_client"` array (including `client_type: 3` Web Client ID).

---

## 3. Firebase App Check & APK Hardening ("Anti-Hack Protection")

M BOX implements multi-layer protection so unauthorized scripts or tampered clients cannot abuse your database or backend:

1. **Realtime Database Security Rules (`backend/database.rules.json`)**:
   - Root `.read: false`, `.write: false`.
   - Every user record (`/users/$uid`) is readable only by that UID or verified admins (`auth.token.admin === true`).
   - `/usernames` and `/adminLogs` are completely locked from client reads/writes (`false`) and accessed only inside Cloud Functions.
   - Banned users (`banned_users/$uid` or `accountStatus === 'banned'`) are blocked from reading `/channels`, `/movies`, `/playlists`, `/categories`, `/banners`, `/notices`, and writing presence/favorites at the **database rule level**.
   - Existing `mrghost-53f84` nodes (`activations`, `codes`, `banned_devices`, `banned_ips`, `ip_usage`, `registered_ips`, `saved_xtream_servers`, `stats`) are locked to `auth.token.admin === true` only.
2. **Firebase App Check (`MBoxApplication.kt`)**:
   - Release builds use **Play Integrity** (`PlayIntegrityAppCheckProviderFactory`).
   - Debug builds use `DebugAppCheckProviderFactory` (check Logcat for `DebugAppCheckProvider` secret token and register it under **Firebase Console -> App Check -> Apps -> Manage debug tokens**).
   - Once registered, turn on **Enforce** for **Realtime Database** and **Cloud Functions** in Firebase Console -> App Check, and set `ENFORCE_APP_CHECK=true` in `backend/functions/.env` before redeploying functions.
3. **R8 Code Obfuscation & Shrinking (`app/build.gradle.kts`, `proguard-rules.pro`)**:
   - Release builds enable `isMinifyEnabled = true`, `isShrinkResources = true`, class repackaging, and strip `Log.v/d/i` calls.
4. **Encrypted Local Storage (`CryptoPrefs.kt`)**:
   - Uses `EncryptedSharedPreferences` with Android Keystore `AES256_GCM` master keys; `allowBackup="false"` prevents ADB backup extraction.

---

## 4. Deploy Realtime Database Rules, Cloud Functions & Admin Panel

```powershell
cd "d:\M box app\backend"

# 1. Authenticate Firebase CLI
npx -y firebase-tools@latest login

# 2. Install Cloud Functions dependencies
cd functions
npm install
cd ..

# 3. Deploy RTDB Security Rules
npx -y firebase-tools@latest deploy --only database --project mrghost-53f84

# 4. Deploy Cloud Functions (asia-southeast1)
npx -y firebase-tools@latest deploy --only functions --project mrghost-53f84
```

### Testing RTDB Rules Locally with Firebase Emulator
```powershell
cd "d:\M box app\backend"
npx -y firebase-tools@latest emulators:start --only database,auth,functions
```

---

## 5. Create an Admin Account (Custom Claim `admin: true`)

1. Create the admin's Email/Password account in **Firebase Console -> Authentication -> Users**.
2. Download a Service Account JSON locally (keep it **outside** this repository and never commit or ship it).
3. Run the local admin claim script:
   ```powershell
   cd "d:\M box app\backend\scripts"
   $env:GOOGLE_APPLICATION_CREDENTIALS="C:\secure\mrghost-service-account.json"
   node set-admin.js your-admin@example.com true
   ```
4. Sign out and sign back in on `admin.html` so the fresh ID token includes `admin: true`.

---

## 6. Configure & Deploy the Separate HTML Admin Panel (`admin-panel/`)

1. Register a Firebase Web App if you haven't already:
   ```powershell
   npx -y firebase-tools@latest apps:create WEB "M BOX Admin" --project mrghost-53f84
   npx -y firebase-tools@latest apps:sdkconfig WEB <WEB_APP_ID> --project mrghost-53f84
   ```
2. Update `apiKey` and `appId` in `admin-panel/js/firebase-config.js`.
3. Add your hosting domain (or `localhost` for local testing) in **Firebase Console -> Authentication -> Settings -> Authorized domains**.
4. Deploy to Firebase Hosting:
   ```powershell
   cd "d:\M box app\backend"
   npx -y firebase-tools@latest deploy --only hosting --project mrghost-53f84
   ```

---

## 7. Base64 Profile Picture Trade-offs & Scalable Alternative

- M BOX resizes and center-crops profile photos to `256x256` JPEG and enforces a strict encoded limit (`<= 165,000` Base64 chars, `~115 KB` binary) in both the Android client (`ImageUtils.kt`) and Cloud Functions (`completeUserProfile` / `updateUserProfile`), verifying JPEG/PNG/WebP magic bytes.
- **Database Trade-off:** Storing Base64 inside Realtime Database increases bandwidth when listing `/users`. The Admin Panel paginates users (15/page) and the Android app never downloads other users' profiles. For apps growing beyond ~10,000 active users with photos, migrating avatars to **Firebase Cloud Storage** (`mrghost-53f84.firebasestorage.app`) and storing only `photoUrl` in `/users/{uid}` is recommended.
