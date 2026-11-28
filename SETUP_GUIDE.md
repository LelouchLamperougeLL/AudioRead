# AudioRead Setup Guide (Keystore, Google Cloud OAuth, GitHub CI & Phone Install)

This guide walks through setting up signing, Google Drive OAuth, and automated APK releases for **AudioRead** (`applicationId = com.audioread.app`).

---

## 1. Local Toolchain Paths Already Installed on This PC
- **Portable JDK 17 (`keytool`, `java`):** `C:\Users\sabiq\AppData\Local\Programs\Temurin-17\bin`
- **Android SDK & `adb`:** `C:\Users\sabiq\AppData\Local\Android\Sdk\platform-tools\adb.exe`
- **Your Google Drive Target Shortcut ID:** `1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr` (`The Vault`)

---

## 2. Generate Your Personal Signing Keystore (Run Once in PowerShell)
Keep your keystore outside the Git repository (never commit `.jks` files to Git!).

```powershell
$keytool = "C:\Users\sabiq\AppData\Local\Programs\Temurin-17\bin\keytool.exe"
$keystorePath = "$env:USERPROFILE\personal-audioread.jks"

& $keytool -genkeypair -v `
  -keystore $keystorePath `
  -keyalg RSA -keysize 2048 -validity 10000 `
  -alias readerkey
```

Save the keystore password and key password in your password manager, and back up `personal-audioread.jks` offline.

### Extract SHA-1 Fingerprints (Release + Debug)
Run this to get your **Release SHA-1**:
```powershell
& "C:\Users\sabiq\AppData\Local\Programs\Temurin-17\bin\keytool.exe" `
  -list -v -keystore "$env:USERPROFILE\personal-audioread.jks" -alias readerkey
```
Copy the `SHA1:` line (e.g., `AA:BB:CC:...`).

If you also want to run local **debug** builds (`app-debug.apk`) against Google Drive OAuth, extract your debug keystore's SHA-1 too (Android creates `~/.android/debug.keystore` automatically on the first debug build, password `android`):
```powershell
& "C:\Users\sabiq\AppData\Local\Programs\Temurin-17\bin\keytool.exe" `
  -list -v -keystore "$env:USERPROFILE\.android\debug.keystore" -alias androiddebugkey -storepass android -keypass android
```

---

## 3. Configure Google Cloud Console & Drive OAuth (Free for Personal Use)
1. Open [Google Cloud Console](https://console.cloud.google.com/) and create a project (e.g., `AudioReadPersonal`).
2. Go to **APIs & Services -> Library**, search for **Google Drive API**, and click **Enable**.
3. Go to **Google Auth Platform -> Audience** (or **OAuth consent screen**):
   - Choose **External**.
   - Keep publishing status in **Testing** (no Google app verification needed).
   - Under **Test users**, add the Google/Gmail account that owns or has access to `The Vault`.
4. Under **Data Access (Scopes)**, add:
   - `https://www.googleapis.com/auth/drive.readonly`
5. Go to **Clients -> Create Client -> Android**:
   - **Package name:** `com.audioread.app`
   - **SHA-1 certificate fingerprint:** paste your **Release SHA-1**.
6. *(Recommended for testing `app-debug.apk` directly over USB)* Create a second **Android** OAuth Client ID with:
   - **Package name:** `com.audioread.app`
   - **SHA-1 certificate fingerprint:** paste your **Debug SHA-1**.

> **7-Day Testing Mode Note:** Google Cloud projects in Testing mode expire OAuth grants roughly every 7 days. AudioRead automatically detects `401 Unauthorized` responses and displays a one-tap **Re-authorize** banner if your token needs renewal.

---

## 4. Configure GitHub Actions Release Signing
Encode your `.jks` into a single Base64 string in PowerShell:
```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("$env:USERPROFILE\personal-audioread.jks")) | Set-Clipboard
```

In your GitHub repository, open **Settings -> Secrets and variables -> Actions -> New repository secret** and add:
1. `SIGNING_KEY` — paste the Base64 text from your clipboard.
2. `KEY_ALIAS` — `readerkey`
3. `KEYSTORE_PASSWORD` — your keystore password.
4. `KEY_PASSWORD` — your key password.

Push a version tag to build and publish a signed release APK automatically:
```bash
git tag v1.0.0
git push origin v1.0.0
```
The signed APK will appear under **GitHub -> Releases** (and workflow **Artifacts**).

---

## 5. Build & Install Locally via USB (`adb`)
### Build a Debug APK locally:
```powershell
$env:JAVA_HOME = "C:\Users\sabiq\AppData\Local\Programs\Temurin-17"
$env:ANDROID_HOME = "C:\Users\sabiq\AppData\Local\Android\Sdk"
.\gradlew.bat assembleDebug
```

### Install onto your phone over USB Debugging:
```powershell
& "C:\Users\sabiq\AppData\Local\Android\Sdk\platform-tools\adb.exe" install -r app\build\outputs\apk\debug\app-debug.apk
```
*(Installing via `adb install` bypasses Android's tap-to-install sideload verification blocks.)*

---

## 6. First Launch in AudioRead
1. Tap **Connect Google Drive** and approve read-only Drive access.
2. In **Choose Audiobooks Folder**, either:
   - Open the **Shared** tab and browse **The Vault -> Audiobooks**, OR
   - Open the **Link / ID** tab and paste `1lwYch5MDCpCj4uQYJq4hZpAoc44uq1Wr`, open **The Vault -> Audiobooks**, and tap **Select "Audiobooks"**.
3. AudioRead automatically scans your 50 book folders, groups multi-level series (*The Realm of the Elderlings*, *Mother of Learning*, etc.), pairs `.txt` chapter timestamps, and starts streaming `.m4b` audiobooks on demand.

---

## 7. Enabling In-App Auto-Updates (Private vs Public GitHub Repo)
AudioRead automatically checks `LelouchLamperougeLL/AudioRead` Releases on GitHub when launched (and manually via **Settings → App Updates → Check for Updates**), prompts you with release notes, downloads the new signed `.apk`, and opens the Android installer.

- **If your GitHub repository is Public:** Auto-updates work out of the box with zero extra configuration.
- **If your GitHub repository is Private (default):** GitHub blocks unauthenticated Release API calls with HTTP 404. Pick one of these two options:
  1. **Bake a read-only token into your builds (recommended):**
     - On GitHub, go to **Settings (Account) → Developer settings → Personal access tokens → Fine-grained tokens → Generate new token**.
     - Limit **Repository access** to **Only select repositories → `AudioRead`**, and under **Repository permissions** set **Contents: Read-only** (leave everything else *No access*).
     - Add that token to your repo's **Settings → Secrets and variables → Actions → New repository secret** named **`UPDATE_TOKEN`**, OR paste it once inside the app at **Settings → App Updates → GitHub Update Token**.
  2. **Or make the repo Public:** Keep your personal library private on Google Drive (the codebase has no secrets or personal keys—`release.jks` and `local.properties` are gitignored).
