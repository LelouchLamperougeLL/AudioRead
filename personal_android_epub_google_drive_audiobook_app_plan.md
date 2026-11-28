# Personal Android EPUB + Google Drive Streaming Audiobook App
## Complete Implementation Plan (Option A: Native Kotlin + Jetpack Compose)

This blueprint details how to build a personal, self-signed Android application that merges a **Readest-style EPUB reader** (powered by `foliate-js`) with a **zero-download Google Drive audiobook player** (powered by Jetpack Media3 / ExoPlayer), built and signed automatically via **GitHub Actions**.

---

## 1. Architecture Overview

Instead of trying to embed separate installed apps (which Android isolates for security), this app combines both engines inside a single Compose screen:

```text
+-------------------------------------------------------------------+
|                   GITHUB ACTIONS & KEYSTORE CI                    |
|  [.jks in GitHub Secrets] -> Gradle Release Build -> Signed APK   |
+-------------------------------------------------------------------+
                                  |
                                  v
+-------------------------------------------------------------------+
|                     PERSONAL ANDROID APP                          |
|  +-----------------------------+  +----------------------------+  |
|  |   Foliate EPUB Engine       |  |  Jetpack Media3 Service    |  |
|  |  (foliate-kmp / WebView)    |  |  (ExoPlayer + MediaSession)|  |
|  |  - Pagination & Themes      |  |  - HTTP Range Streaming    |  |
|  |  - TOC & CFI Tracking       |  |  - M4B & MP3 Chapters      |  |
|  |  - Reads local cached EPUB  |  |  - 0.5x-3.0x Speed & Timer |  |
|  +--------------+--------------+  +-------------+--------------+  |
|                 |                               |                 |
|                 +---------------+---------------+                 |
|                                 v                                 |
|  +-------------------------------------------------------------+  |
|  |         Unified Jetpack Compose Reader Screen               |  |
|  |  - Full-screen EPUB canvas + Docked Collapsible Mini-Player |  |
|  |  - Chapter Pairing & Progress Sync (Room Database)          |  |
|  +------------------------------+------------------------------+  |
+---------------------------------|---------------------------------+
                                  |
            +---------------------+---------------------+
            | Small EPUB Download                       | HTTP Range 206 Stream
            | (1-5 MB, Cached Locally)                  | (Authorization: Bearer)
            v                                           v
+-------------------------------------------------------------------+
|                       GOOGLE DRIVE API v3                         |
|   /Books/{Book Title}/book.epub  +  audiobook.m4b (or .mp3 list)  |
+-------------------------------------------------------------------+
```

### Core Tech Stack
| Layer | Technology | Purpose |
| :--- | :--- | :--- |
| **Language & UI** | Kotlin + Jetpack Compose (Material 3) | Modern native UI, bottom sheets, docked audio bar |
| **EPUB Renderer** | `foliate-kmp-core` (or bundled `foliate-js` in `WebView`) | Same open-source EPUB engine Readest uses |
| **Audio Engine** | Jetpack Media3 (`media3-exoplayer`, `media3-session`) | Direct HTTP byte-range streaming, speed, Bluetooth/lock-screen controls |
| **Google Auth** | Google Play Services `AuthorizationClient` (`play-services-auth`) | Modern Android OAuth 2.0 access token API for Google Drive |
| **Networking** | OkHttp 4 / Ktor Client + Kotlinx Serialization | Drive API v3 queries and token-injected streaming `DataSource` |
| **Local Storage** | Room Database + DataStore | Book library, paired chapter maps, saved CFI & audio timestamps |
| **CI/CD & Signing** | GitHub Actions + GitHub Secrets | Automated release builds signed with your personal keystore |

---

## 2. Phase 1: Signing Certificate & GitHub Actions Setup

GitHub does not issue Android certificates—Android apps are **self-signed** with a `.jks` keystore you generate once. You store that keystore securely in **GitHub Secrets** so GitHub Actions builds and signs every APK release for you.

### Step 1.1: Generate Your Personal Keystore (Run Once on PC)
```bash
keytool -genkeypair -v \
  -keystore personal-reader.jks \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -alias readerkey
```
Save your keystore password and key password in a password manager. **Never commit `personal-reader.jks` to Git.**

### Step 1.2: Extract Your SHA-1 Fingerprint (Needed for Google Drive OAuth)
```bash
keytool -list -v -keystore personal-reader.jks -alias readerkey
```
Copy the `SHA1` line (e.g., `AA:BB:CC:...`). You will paste this into Google Cloud Console in Phase 2.

### Step 1.3: Base64-Encode and Add to GitHub Secrets
Encode your keystore into a single text line:
* **macOS / Linux:** `base64 -i personal-reader.jks | tr -d '\n' > keystore.b64`
* **Windows (PowerShell):** `[Convert]::ToBase64String([IO.File]::ReadAllBytes("personal-reader.jks")) | Out-File keystore.b64`

In your GitHub repository, go to **Settings -> Secrets and variables -> Actions -> New repository secret** and add:
1. `SIGNING_KEY` — contents of `keystore.b64`
2. `KEY_ALIAS` — `readerkey`
3. `KEYSTORE_PASSWORD` — your keystore password
4. `KEY_PASSWORD` — your key password

Delete `keystore.b64` after uploading it to GitHub Secrets, and back up `personal-reader.jks` offline.

### Step 1.4: GitHub Actions Build & Release Workflow
Create `.github/workflows/build-release.yml` in your repository:

```yaml
name: Build and Sign Personal APK

on:
  push:
    tags:
      - 'v*'
  workflow_dispatch:

permissions:
  contents: write

jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - name: Checkout Code
        uses: actions/checkout@v4

      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'

      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v4

      - name: Decode Keystore
        run: |
          echo "${{ secrets.SIGNING_KEY }}" | base64 --decode > app/release.jks

      - name: Build Signed Release APK
        env:
          KEY_ALIAS: ${{ secrets.KEY_ALIAS }}
          KEYSTORE_PASSWORD: ${{ secrets.KEYSTORE_PASSWORD }}
          KEY_PASSWORD: ${{ secrets.KEY_PASSWORD }}
        run: ./gradlew assembleRelease

      - name: Clean up Keystore
        if: always()
        run: rm -f app/release.jks

      - name: Publish Signed APK to GitHub Releases
        uses: softprops/action-gh-release@v2
        if: startsWith(github.ref, 'refs/tags/v')
        with:
          files: app/build/outputs/apk/release/*.apk
```

In `app/build.gradle.kts`, wire up the signing config to read those environment variables:

```kotlin
android {
    signingConfigs {
        create("release") {
            storeFile = file("release.jks")
            storePassword = System.getenv("KEYSTORE_PASSWORD")
            keyAlias = System.getenv("KEY_ALIAS")
            keyPassword = System.getenv("KEY_PASSWORD")
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
}
```

### Step 1.5: Sideloading on Android (2026 Verification Notes)
Because Google's Android Developer Verification restricts unverified APKs from standard tap-to-install flows:
* **Recommended (Zero Cost):** Register your personal keystore under Google's free **Limited Distribution Account** in the Android Developer Console (supports up to 20 personal devices with no fee).
* **Alternative 1:** Install updates from your PC via `adb install -r app-release.apk` (exempt from verification blocks).
* **Alternative 2:** Enable Android's Advanced Flow in Developer Options on your personal phone.

---

## 3. Phase 2: Google Cloud Console & Drive OAuth Setup

### Step 2.1: Google Cloud Configuration (Free for Personal Use)
1. Go to [Google Cloud Console](https://console.cloud.google.com/) and create a project (e.g., `PersonalBookReader`).
2. Navigate to **APIs & Services -> Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **Google Auth Platform -> Branding / Audience**:
   * Select **External**.
   * Keep publishing status in **Testing** (you do *not* need to submit for Google app verification).
   * Add your own Gmail address under **Test Users**.
4. Under **Data Access (Scopes)**, add:
   * `https://www.googleapis.com/auth/drive.readonly` (sufficient for reading EPUBs and streaming audio; change to `drive.file` only if you later want to upload bookmark backups to Drive).
5. Under **Clients -> Create Client -> Android**:
   * **Package name:** e.g., `com.yourname.personalreader` (must match `applicationId` in `build.gradle.kts`).
   * **SHA-1 certificate fingerprint:** paste the SHA-1 from Step 1.2.
   * *(Tip: Create a second Android OAuth Client ID with your local Android Studio `debug.keystore` SHA-1 so debug builds also work during development.)*

### Step 2.2: Obtaining Access Tokens on Android (`AuthorizationClient`)
Google separates Sign-In (Credential Manager) from Drive API authorization (`AuthorizationClient`). Use `Identity.getAuthorizationClient(context)` to fetch fresh OAuth 2.0 Bearer tokens:

```kotlin
val requestedScopes = listOf(Scope("https://www.googleapis.com/auth/drive.readonly"))

val authRequest = AuthorizationRequest.builder()
    .setRequestedScopes(requestedScopes)
    .build()

Identity.getAuthorizationClient(activity)
    .authorize(authRequest)
    .addOnSuccessListener { authResult ->
        if (authResult.hasResolution()) {
            // Launch system consent screen once via ActivityResultLauncher
            val intentSenderRequest = IntentSenderRequest.Builder(
                authResult.pendingIntent!!.intentSender
            ).build()
            authLauncher.launch(intentSenderRequest)
        } else {
            val accessToken = authResult.accessToken // Use in Bearer header
        }
    }
```

> **Note on OAuth Testing Mode:** Tokens in Testing mode require re-authorization roughly every 7 days. Wrap `authorize()` in a `TokenProvider` class so whenever Drive returns HTTP `401 Unauthorized`, the app automatically calls `authorize()` to fetch a fresh token silently (or prompts with a single tap if consent expired).

---

## 4. Phase 3: Google Drive Library & File Organization

### Recommended Google Drive Folder Structure
Keep a single dedicated root folder in your Google Drive so scanning is fast and clean:

```text
My Drive/
└── PersonalLibrary/
    ├── Dune/
    │   ├── dune.epub
    │   └── dune.m4b                  <-- Single-file audiobook with chapters
    └── Project Hail Mary/
        ├── project_hail_mary.epub
        ├── 01_Chapter_1.mp3          <-- Or multi-file chapter folder
        ├── 02_Chapter_2.mp3
        └── ...
```

### Drive API v3 Endpoints Used
1. **Find root folder (`PersonalLibrary`):**
   `GET https://www.googleapis.com/drive/v3/files?q=name='PersonalLibrary' and mimeType='application/vnd.google-apps.folder' and trashed=false&fields=files(id,name)`
2. **List book subfolders & contents:**
   `GET https://www.googleapis.com/drive/v3/files?q='{FOLDER_ID}' in parents and trashed=false&fields=files(id,name,mimeType,size)&orderBy=name`
3. **Download EPUB (once) OR Stream Audio (on-demand):**
   `GET https://www.googleapis.com/drive/v3/files/{FILE_ID}?alt=media`

### Local Caching Policy
* **EPUBs (1–5 MB):** Download once to `context.filesDir/epubs/{fileId}.epub` when the user opens a book. Opening the book afterward is instant and works offline.
* **Audiobooks (200 MB – 2 GB):** **Never downloaded in full.** Only store the Drive `fileId` (or ordered list of `fileId`s for multi-file books) in Room and stream directly via Media3.

### Room Database Schema
```kotlin
@Entity(tableName = "books")
data class BookEntity(
    @PrimaryKey val bookId: String,          // Drive folder ID
    val title: String,
    val epubDriveFileId: String?,
    val epubLocalPath: String?,
    val audioType: String,                   // "M4B_SINGLE" or "MULTI_FILE"
    val audioDriveFileIdsJson: String,       // JSON list of {fileId, name, sizeBytes}
    val lastEpubCfi: String? = null,         // Exact Foliate reading location
    val lastAudioTrackIndex: Int = 0,        // 0 for single M4B, index for multi-MP3
    val lastAudioPositionMs: Long = 0L,      // Exact millisecond bookmark
    val playbackSpeed: Float = 1.0f,
    val lastOpenedEpochMs: Long = 0L
)

@Entity(tableName = "chapter_links")
data class ChapterLinkEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: String,
    val epubChapterHref: String,             // EPUB TOC href
    val epubChapterTitle: String,
    val audioChapterIndex: Int,
    val audioStartMs: Long,
    val audioEndMs: Long
)
```

---

## 5. Phase 4: Direct Google Drive Streaming (Jetpack Media3)

Google Drive natively honors standard HTTP `Range: bytes=start-end` requests and responds with `206 Partial Content`. Jetpack Media3's `ExoPlayer` uses this automatically when playing remote media—so seeking to hour 12 only fetches bytes around hour 12.

### Step 4.1: Manifest Requirement for Long Audiobooks
In `AndroidManifest.xml`, include `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_MEDIA_PLAYBACK`, and **`android:largeHeap="true"`**:

```xml
<application
    android:largeHeap="true"
    ...>
```
> **Why `largeHeap="true"` matters:** Single-file `.m4b` audiobooks longer than 40 hours contain millions of AAC sample entries in their MP4 `stbl` sample table, which can exceed Android's default Java heap limit during ExoPlayer preparation unless `largeHeap` is enabled.

### Step 4.2: Authenticated HTTP `DataSource.Factory`
Inject your Google OAuth Bearer token into every HTTP Range request made by ExoPlayer:

```kotlin
class DriveAuthDataSourceFactory(
    private val tokenProvider: suspend () -> String
) : DataSource.Factory {

    private val baseFactory = DefaultHttpDataSource.Factory()
        .setConnectTimeoutMs(15_000)
        .setReadTimeoutMs(30_000)
        .setAllowCrossProtocolRedirects(true)

    override fun createDataSource(): DataSource {
        val httpDataSource = baseFactory.createDataSource()
        return object : DataSource by httpDataSource {
            override fun open(dataSpec: DataSpec): Long {
                val token = runBlocking { tokenProvider() }
                val authedSpec = dataSpec.buildUpon()
                    .setHttpRequestHeaders(
                        dataSpec.httpRequestHeaders + mapOf("Authorization" to "Bearer $token")
                    )
                    .build()
                return httpDataSource.open(authedSpec)
            }
        }
    }
}
```
*(Production enhancement: Wrap `open()` in a retry block that catches `HttpDataSource.InvalidResponseCodeException` when `responseCode == 401`, forces a token refresh, and retries once.)*

### Step 4.3: Building the Media3 Player & Background Service
Extend `MediaSessionService` so audio continues seamlessly with the screen off, integrates with Bluetooth earbuds, and appears in Android's media notification:

```kotlin
class AudiobookPlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        val mediaSourceFactory = DefaultMediaSourceFactory(
            DriveAuthDataSourceFactory { TokenManager.getFreshToken() }
        )

        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_SPEECH)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true) // Auto-pause if headphones disconnect
            .setSeekBackIncrementMs(15_000L)
            .setSeekForwardIncrementMs(30_000L)
            .build()

        mediaSession = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = mediaSession

    override fun onDestroy() {
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        super.onDestroy()
    }
}
```

### Step 4.4: Extracting Audiobook Chapters (`.m4b` and Multi-File `.mp3`)
1. **Multi-File Audiobooks (`.mp3` / `.m4a` folders):**
   * Add every Drive file URL (`https://www.googleapis.com/drive/v3/files/{id}?alt=media`) as a `MediaItem` in the ExoPlayer playlist.
   * Each `MediaItem` represents a chapter, using the filename (cleaned up) as the chapter title.
2. **Single-File `.m4b` Audiobooks:**
   * `.m4b` files store chapters inside the MP4 `moov` container using either:
     * **Nero chapters (`udta -> chpl` atom)** — timestamp + title pairs.
     * **Apple/QuickTime chapters (`chap` text track)** — timed text samples referenced by `tref/chap`.
   * **How to read them without downloading the full file:**
     * Write a lightweight ~120-line Kotlin `Mp4ChapterParser` that reads top-level MP4 box headers (`ftyp`, `mdat`, `moov`) via small HTTP `Range` requests (`bytes=0-1024`, then jump directly to the `moov` byte offset).
     * Parse `chpl` or `chap` track sample tables into a `List<AudioChapter(title, startMs, endMs)>` and cache the list in Room so you never even re-parse it on future opens.
   * **Pro-Tip for Your Library:** If you ever remux your `.m4b` files on PC beforehand, run `ffmpeg -i in.m4b -c copy -movflags +faststart out.m4b`. Moving `moov` to the start of the file cuts initial streaming startup time to under 1 second.

### Step 4.5: Speed & Sleep Timer Controls
* **Pitch-Preserved Speed:** `player.setPlaybackParameters(PlaybackParameters(speed))` where `speed` ranges from `0.5f` to `3.0f` in `0.05f` steps.
* **Sleep Timer:** Run a coroutine countdown inside `AudiobookPlaybackService` (supporting presets: `15 min`, `30 min`, `45 min`, `End of Current Chapter`) that smoothly fades volume over the last 5 seconds before pausing.

---

## 6. Phase 5: Readest-Style EPUB Reader Engine

You have two clean ways to render EPUBs with **Foliate** (the exact engine Readest uses):

### Sub-Option A1: `foliate-kmp-core` (Fastest Setup)
Add the Foliate Kotlin Multiplatform engine to `app/build.gradle.kts` (`minSdk = 26`):
```kotlin
dependencies {
    implementation("io.github.asadullah012:foliate-kmp-core:0.1.0-beta01")
}
```
Using `foliate-kmp-core` (headless) instead of `foliate-kmp-compose` gives you full control over your Compose layout so you can dock your audiobook mini-player seamlessly at the bottom while getting:
* Discrete horizontal pagination or continuous scroll
* Exact EPUB CFI saving & restoration
* Table of Contents (TOC) extraction
* Light / Sepia / Dark themes, custom font sizes, margins, and line heights
* Highlights, bookmarks, and in-book search

### Sub-Option A2: Self-Bundled `foliate-js` + Android `WebViewAssetLoader` (Maximum Control)
If you want zero third-party beta dependencies and complete control over the JS layer (just like Readest):
1. Copy the latest `foliate-js` ES modules (`view.js`, `epub.js`, `paginator.js`, `epubcfi.js`) into `app/src/main/assets/foliate/`.
2. Serve both `assets/foliate/` and your cached local `.epub` file securely over a virtual HTTPS domain (`https://appassets.androidplatform.net/`) using `androidx.webkit.WebViewAssetLoader`.
3. Communicate between Kotlin and `foliate-js` via `@JavascriptInterface`:
   * **Kotlin -> JS:** `openBook(url, lastCfi)`, `goTo(hrefOrCfi)`, `nextPage()`, `prevPage()`, `setTheme(bg, fg, fontSize)`.
   * **JS -> Kotlin:** `onRelocate(cfi, fraction, chapterHref, chapterLabel)`, `onTocLoaded(tocJson)`, `onTapCenter()` (toggles top toolbar + audio mini-player visibility).

---

## 7. Phase 6: Merging the EPUB Reader & Audio Player UI

### Screen Layout (Jetpack Compose)
```text
+--------------------------------------------------+
| [<]  Dune                              [TOC] [Aa]|  <- Auto-hides on tap
+--------------------------------------------------+
|                                                  |
|   "A beginning is the time for taking the most   