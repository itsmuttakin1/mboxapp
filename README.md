# M BOX — Android App (v2.0)

Kotlin native Android app (`com.mbox.app`, Android 8.0+ / minSdk 26, Media3
ExoPlayer, Material 3, ViewBinding, Firebase RTDB `mrghost-53f84`,
Google Sign-In via Credential Manager + Firebase Auth).

## v2.0 highlights

- New dark + red UI: **Home / Explore / Vault / Me** floating pill navigation
  - Home: M BOX logo + search, category chips, auto-sliding Featured banner
    with dots, featured cards, Continue Watching (progress + resume),
    Live TV row, New Releases (NEW + language badges), Trending Movies with
    genre chips, Anime row, Recommended.
  - Explore: search, Recommended For You, Trending Searches (numbered),
    Movie / Series / Anime / Drama / Live TV ranked lists.
  - Vault: My List (favorites), Playlists (M3U import), Offline Downloads.
  - Me: app card + version, My List / Watched / Vault stats, Watch History,
    Release Reminders, Offline Downloads, Official Download Page,
    Settings & Playback.
- Player: quality badge, PiP, lock, settings, ±10s, seekbar + time, CC,
  fullscreen, title + rating/year/genre, Wishlist / Share / Download,
  Resources (audio / season / quality / CC selectors), episode number
  buttons for anime/series, More Like This. Watermark stays admin-controlled.
- New M BOX logo (adaptive icon + all densities + in-app header/Me).

## Data sources

- **Movies** (`movies` + `movies_series_db`) and **Anime** (`anime`) read
  directly from Firebase RTDB, as before.
- **Live TV** comes from the **M BOX API**
  (`https://mbox.itsmuttakin.workers.dev/api/channels` + `/api/categories`),
  playing the token `playUrl`. Requests send `x-api-key` +
  `x-mbox-app: com.mbox.app` (also on player/stream requests, incl. HLS
  segments; no Origin/Referer). The API key is **not** in the code: the app
  reads it from Firebase RTDB **`settings/mboxApiKey`** — set it in the
  admin panel (App Settings → "M BOX App API Key"). If the key is missing,
  Live TV shows a clear message instead of a blank screen.
  API `MAINTENANCE` shows a maintenance message with retry;
  `PAUSED`/`EXPIRED` shows "Contact itsmuttakinofficial.pages.dev".

## Admin panel link (unchanged nodes)

Update popup `app` + `app_update`, app settings/maintenance `app`,
notices `notices/{id}`, notifications `notifications/{id}` + FCM topic
`mbox_all` + `users/{uid}/fcmToken`, startup ads `ads`, player/watermark
`player`, `categories`, `banners`, ban/warn `users/{uid}`,
`banned_users/{uid}`, `warnings/{uid}`.

Presence: foreground writes `presence/{uid}/sessions/{sessionId}` +
`presence/{uid}/lastSeen` and `users/{uid}/presence.state="online"` with a
60s heartbeat; `onDisconnect` removes the session and stamps lastSeen /
offline; background and logout go offline immediately.

## Build & release

GitHub Actions builds the release APK on every push to `main` / tag and
publishes it to the **v2.0** GitHub Release as `M-BOX-v2.0.apk`.

> One-time setup (the GitHub App used for pushes cannot write workflow
> files): in this repo on github.com, **Add file → Create new file**, name
> it `.github/workflows/build-release.yml`, paste the contents of
> [`docs/github-actions-build-release.yml`](docs/github-actions-build-release.yml),
> and commit. The workflow then runs automatically on that commit.

Locally: `./gradlew assembleRelease` (JDK 17, Android SDK 36). The wrapper
jar, launcher PNGs and the stable signing keystore are stored
base64-encoded in the repo (`gradle/wrapper/gradle-wrapper.jar.b64`,
`icons/mipmaps.tar.b64`, `signing/mbox-release.keystore.b64`) and decoded
by `gradlew` / CI before building, so every release APK is signed with the
same key and installs as an update over the previous one.

> Signing note: because the keystore (base64) is in this public repo,
> anyone could sign an APK with the same key. To harden later, add the
> same keystore as the `MBOX_KEYSTORE_B64` Actions secret (CI prefers it)
> and delete `signing/mbox-release.keystore.b64` from the repo — the SHA-1
> stays the same, so Google Sign-In and update installs keep working.
> A local `keystore.properties` (see `keystore.properties.example`) still
> overrides signing for private builds.

## Firebase setup

See `FIREBASE_SETUP.md` (SHA fingerprints, Google Sign-In, App Check,
RTDB rules in `backend/database.rules.json`, admin claims).
