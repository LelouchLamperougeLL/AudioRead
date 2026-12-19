# AudioRead 2 roadmap: flaws, fixes, UI improvements and new features

**Status:** Approved by the owner on 2026-12-13, with the answers and new problems in "Your answers (2026-12-13)" below. Drafted 2026-12-12.

## Summary

- **Main:** commit f71bbea holds Phase 1 (the Google Drive Vault library, sign-in and allowlist gate) and the finished part of Phase 2 (Drive narration, sentence-synced read-along, and Sound pieces that nothing calls yet). Release v2.0.4 (run 49004467045) passed every job and was published as Latest on 2026-12-12.
- **Reviews:** six reviews produced 130 findings. After duplicates are merged that is 112 entries: 1 critical and 4 high issues; the rest are medium or low issues, plus feature ideas (three of them high value: FEAT-01, FEAT-02, FEAT-12). One more finding was checked and dropped.
- **Two data-loss bugs are live today:**
  - Pressing Disconnect deletes Drive data, and Disconnect is currently the only way back from an expired sign-in.
  - A release whose allowlist does not contain your address wipes all Drive data without asking.
- **Other headline problems:**
  - An expired Google sign-in shows a raw error and there is no Reconnect button.
  - Drive narration fails on Android.
  - Every push goes straight to both devices, with no way back.
- **Phases:**
  1. Stabilize: data safety, sign-in recovery, phone narration, release safety, device tests and removing 1.x.
  2. Sound.
  3. Progress sync between laptop and phone.
  4. Cleanup of Readest leftovers.
  5. Library and listening extras.
  - Later: the Player UI makeover (FEAT-17 and UI-19); you decide when.
- **Decisions needed from you:** approve this design, PLAT-25 on the park list, deleting the 1.x GitHub releases and tags, the phone's current version, the "Needs your OK" UI items, how releases are promoted, and which APKs to build. The full list is in section 11.

## Before you do anything

1. **Don't press Disconnect in Settings > Google Drive.** Today it is the only way to recover from the expired sign-in, because the app never recognises an expired token (VAULT-01) and offers no Reconnect (VAULT-02). It also deletes every downloaded Vault book copy with its highlights and notes, plus every audiobook resume position (VAULT-03). If you can live without Drive for a few days, wait for the Phase 1 fix.
2. **Before installing the new release (v2.0.4), make sure the VAULT_ALLOWLIST secret contains the Google address you sign in with.** If it doesn't, the app silently deletes the same data the next time you open the library (VAULT-M1). GitHub can't show you what a secret holds. If you are not sure, set the secret again with your address and each member's, then run the release workflow before you install.

Fixing these data-loss bugs (VAULT-03, VAULT-M1, VAULT-01, VAULT-02, UI-01) is the first task of Phase 1.

## Your answers (2026-12-13)

You answered the four main questions on 2026-12-13. Here is what changes.

- **This design:** you chose "Approve, plan Phase 1". Phase 1 gets its implementation plan next.
- **1.x on GitHub:** you chose "Keep them for now". The 1.x releases and tags stay, and the deletion step in section 8 waits.
- **The phone:** you chose "AudioRead 2.0.x".
  - The release workflow's 1.5.x updater shim (LEFT-20) can come out now, so it moves into Phase 1.
  - The 1.x files left in the app's storage still need Clear storage or the one-time cleanup routine (LEFT-21).
- **The park list.** In your words: "The signing and builds can wait that is not the priority. the priority is the apps functional ability and smoothness - The local M4b/mp3 library and multi-file narration."
  - **Parked:** Windows code signing (PLAT-17), MSIX or Microsoft Store, and the macOS, Linux and iOS builds.
  - **Kept, as priorities:** the local M4B/MP3 library (FEAT-14) and synced multi-file narration (FEAT-11). They come after Phase 1's fixes, in Phase 5 unless you move them up.
  - **Still open:** translations, Android Auto (FEAT-13), the waveform player (FEAT-17), the Drive changes list (FEAT-19), the daily goal (FEAT-20), the in-app aligner (FEAT-21), the HTTP limits (PLAT-25) and the player touch targets (UI-19). You asked for a plain explanation of each before choosing. Your answers came later the same day (below).

### Problems you reported on 2026-12-13 (all join Phase 1)

1. "the app dont scan googledrive on start automatically."
   - The library only scans on start when the last scan is more than 12 hours old.
   - While the Google sign-in is expired, that scan also fails without any message (VAULT-01).
   - New item **OWNER-1**: check both causes on Windows and the phone. Then decide what "scan on start" should do, for example a quick check on every start without the 12-hour wait, and show a clear notice when it fails.
2. "if i change files (such as folder cover) on google drive with same name it keep showing the older ones."
   - This is **VAULT-19** (covers are fetched once and never refreshed). It is raised from low to medium and moved into Phase 1.
   - The fix keys the cached cover on the Drive file's ID and modified date, not its name. It should also cover any other file the scan caches by name.
3. "synced narration is not working in android version v2.0.4 but working in windows version. android app can still play narration only and read only."
   - This matches **AUDIO-01** (high, already in Phase 1). On the phone, narration inside the reader starts the mini player, and the player vanishes because Android's native player can't stream the Drive file.
   - Your report confirms it on v2.0.4. Audiobook-only playback and reading alone still work.

### Later the same day

You answered the open items and reported one more problem. Your words are quoted exactly.

1. **The Drive changes list (FEAT-19) joins Phase 1:** "Drive changes list: this is important".
   - It goes next to OWNER-1 (the scan on every start), so that scan costs little: the app asks Drive only what changed since the changes token it stored.
   - The full scan stays the fallback when Drive rejects the stored token.
2. **New problem, OWNER-2 (Phase 1, smoothness):** "one more thing the paragraph reading and narration, it works well and sync with audio but when i pause the audio it take time to play where in normal play , it dont take that much time".
   - Read-along stays in sync, but pressing play after a pause takes noticeably longer to start than normal play.
   - You saw it on Windows. Read-along doesn't play on Android yet (AUDIO-01).
   - The code is read before a fix is planned, and nothing changes until you approve it. What the reading found is under "On 2026-12-14" below.
3. **Parked:**
   - Translations: "for now Translations are not important all my books are in English, can do this later."
   - Android Auto (FEAT-13): "also can wait."
4. **The daily goal (FEAT-20):** "good feature can added it when app start working smoothly." It stays after Phase 1, in Phase 5.
5. **A new later workstream, "Player UI makeover"** (section 9), not in Phase 1:
   - The waveform player (FEAT-17): "Waveform player: include this with complete makeover of audio Player UI with UI skills, plugins and connectors, after brainstorm with superpowers."
   - The player touch targets (UI-19): "Player touch targets: this only be done after you make multiple UI change version and show them together how they will look after brainstorming with superpowers and UI skills, plugins and connectors."
   - Until that brainstorm and your pick, Phase 1 keeps the rule that the native player UI doesn't change without your OK.
   - Sound (Phase 2) also changes the player, so the brainstorm fits best before Phase 2 or together with it. You decide the timing.
6. **Still undecided:** the in-app aligner (FEAT-21) and the HTTP limits (PLAT-25). You asked for explanations first, and both stay parked until you decide. You chose the aligner's path on 2026-12-14 (below), and on 2026-12-17 you put the overnight aligner into Phase 1. On 2026-12-18 you dropped its night runner: you align by hand after editing a book.

### On 2026-12-14

1. **The Phase 1 plan** (`docs/superpowers/plans/2026-12-13-phase1-stabilize.md`): you approved it, built by subagents. FEAT-19 and OWNER-2 were added to it afterwards, and each waits for your OK before it starts. You OK'd FEAT-19 on 2026-12-19 and withdrew OWNER-2 on 2026-12-20.
2. **The pause delay (OWNER-2):** the code was read. On Windows the reader's own code adds no step between your Play press and the sound, so the wait comes from further down: the WebView's media player, the Drive download (through the app's small local relay), or the audio output. Which one isn't confirmed yet. Your stopwatch timings and a timing log decide which fix is built (plan Tasks 3.7 and 5.9), and the fix waits for your OK. You can do the timings now: the plan's Task 3.7, Step 1 lists them. **Withdrawn on 2026-12-20:** you wrote "It was my mistake. There is no lag, no need to do 3.7", so the timing log and the fix are dropped.
3. **The aligner (FEAT-21):** you chose automatic aligning on the laptop, timing one book first. FEAT-21 becomes "align automatically on the laptop", and no code goes into the app for it. The research is in `D:\@Projects\AudioRead-notes\aligner-research-2026-12-13.md`, outside the repo. The timing run is done separately, with no app code. **Later, on 2026-12-17:** the timing run is done, and your own aligner script turned out to do the work already. Asked "Build the overnight runner, using an @ToAlign queue folder plus the Vault?", you answered "include this in phase one". It is Batch A of the Phase 1 plan. **Later, on 2026-12-18:** told what the night runner would do, you answered "dont run it, i like doing it by hand after i edit audiobook and epubs", then "Drop it". The runner is dropped. Your script's new version, 3.1, stays, and you run it by hand.
4. **Still undecided:** the HTTP limits (PLAT-25), which stay parked.

## 1. What you asked for

On 2026-12-12 you wrote:

1. "Can you merge all the branches into main, commit and push? Then, with superpowers, brainstorm all the remaining work in multiple phases and create a brilliant implementation plan. From now on, don't create any extra branches; remove all branches except main. We will edit the main, commit and push."
2. "Release on every push because I'm the only one installing the app on my Windows laptop and Android phone. Remove AudioRead Test including all its files and storage. Also tell me how to set VAULT_ALLOWLIST. VAULT_ALLOWLIST should be editable so I can add or remove members as needed."
3. "Tell me, in detail, after brainstorm with superpowers what flaws and issues we need to resolve and what new features we can add, ui improvements. also remove Audioread 1.x related fileas and data."

## 2. Decisions so far

**From your own words:**

- **Main only.** "From now on, don't create any extra branches; remove all branches except main. We will edit the main, commit and push." Done: all other branches were deleted.
- **Release on every push.** "Release on every push because I'm the only one installing the app on my Windows laptop and Android phone." PLAT-05 suggests a change to this, and it needs your decision.
- **Remove AudioRead Test.** "Remove AudioRead Test including all its files and storage." The Windows app and its data were removed on 2026-12-12. It is unknown whether the test APK (com.audioread.app.test) is on the phone.
- **Editable member list.** "VAULT_ALLOWLIST should be editable so I can add or remove members as needed."
- **No plain addresses anywhere public.** "Plain addresses must never go into the public repo or the app; compile only salted hashes, keep the list in a GitHub secret." A salted hash is a one-way scramble of an address mixed with a random value, so the app can check an address without storing it.
- **Readest's player stays as it is.** "without affecting the UI of the native Readest Player", with one new button (Sound). In this document every change to the native player is marked "Needs your OK".
- **Remove 1.x.** "also remove Audioread 1.x related fileas and data". See section 8.

**From options you picked on 2026-12-12:**

- **You chose "Stabilize first (Recommended)".** The order of work is:
  1. Verify what just merged: publish the Google app, test Drive and narration on Windows and the phone, and fix what breaks.
  2. Finish Sound.
  3. Laptop-phone progress sync.
  4. Remove Readest leftovers.
  5. Library and listening extras.
- **You chose "Keep the secret list (Recommended)".** Publish the Google app so sign-ins stop expiring. A member change means: edit the VAULT_ALLOWLIST secret, then run the release workflow.
- Note from the review (PLAT-16): a new member also needs the Vault folder shared with them in Drive, because Drive sharing, not the list, controls access.
- **You chose "AudioRead folder in Drive (Recommended)".** Small progress files go in My Drive > AudioRead. They are created with the limited drive.file access the app already has. drive.file is a Google permission that lets an app see only the files it created itself.
- **What to park:** you answered on 2026-12-13 and 2026-12-14, except PLAT-25 (section 10).

## 3. Approaches considered

**Order of work**

| Option | What it gains | What it costs | Result |
|---|---|---|---|
| Stabilize first | Data-loss and sign-in bugs are fixed before anything else is built on them. The phone gets tested. | New features wait one phase. | **Chosen** |
| Features first | Sound and sync arrive sooner. | They would sit on Drive code that has never run on the phone and has two live data-loss paths. Later bugs are harder to place: new code or old? | Rejected |
| Cleanup first | A leaner codebase for agents and builds. | No gain you can feel. Deleting about 25,000 lines and tightening security settings before the main flows are tested makes any breakage hard to trace. | Rejected |

**Vault membership**

| Option | What it gains | What it costs | Result |
|---|---|---|---|
| Keep the secret list | No server to run. Addresses exist only as salted hashes inside the app. | A member change takes one release (1-2 hours). While the Google app is unverified, at most 100 users can use the full Drive read permission. The list is a gate in the app, not access control (PLAT-16). | **Chosen** |
| Build a small Vault server | Instant member changes and no 100-user cap. It uses a Cloudflare Worker (a small hosted script) and a Google service account (a robot Google account). | A few days of work, plus a server to look after. | Rejected |

**Where progress sync lives**

| Option | What it gains | What it costs | Result |
|---|---|---|---|
| AudioRead folder in Drive | Uses the drive.file access the app already has. You can see and delete the files yourself. | drive.file visibility is per Google Cloud project. If you ever switch the Windows app to your own client ID, it starts a separate AudioRead folder (VAULT-07). | **Chosen** |
| Hidden app storage | Files never clutter My Drive. | Drive's hidden app area can't be inspected or cleaned by hand, and it needs an extra Google permission. | Rejected |
| Only when Drive sync is on | No new channel to build. | Vault progress would depend on a separate setting being switched on. | Rejected |

## 4. Where things stand (2026-12-12)

**Main and releases**

- Main is at f71bbea: merge commit aa818a5 plus a fix to the build scripts that copy the pdf.js files.
- Main contains Phase 1 (Vault library, Google sign-in, allowlist gate) and the finished part of Phase 2:
  - Drive narration.
  - stalign sentence sync. stalign is a set of files made on the laptop, in the book's Sync/ folder, that let the highlight follow the narrator: manifest.json, a .marked.epub with sentence marks, and a .gnp navigation file.
  - The sound-effects engine, which is not attached to any player yet.
  - Auto-rewind targets, which nothing calls yet.
  - A settings bridge, which nothing calls yet.
- Release run 48969693324 failed in the Windows build, because the runner moved to Node 24.23.0. A runner is the GitHub machine that builds each release.
- Release run 49004467045 (commit f71bbea) passed every job, including the Android legacy build and Publish. It is published as **v2.0.4, marked Latest**. This was checked after the orchestrator's brief, which still listed two jobs as running.
- The VAULT_ALLOWLIST secret is set; the release's prepare job passed.

**Google sign-in**

- The Google OAuth app (the app registration that lets AudioRead ask for Google sign-in) is still in Testing. In Testing, refresh tokens (the long-lived keys the app uses to get fresh Drive access) expire after 7 days. You saw the raw "invalid_grant" message.
- After you publish the app, sign in once more to get a token that doesn't expire. Until VAULT-02 ships, that sign-in needs Disconnect, which deletes data. So publish now, and reconnect with the new Reconnect button after step 1a ships.

**Devices**

- Windows runs AudioRead 2.0.0 (a Phase 1 test build). It will be offered v2.0.4.
- The phone's version is unknown (1.5.2 or 2.0.x), and no phone was connected over USB. If it runs 1.5.2, its old updater will see v2.0.4 as the latest release and offer the arm64 APK.
- The separate "AudioRead Test" Windows app and its data were removed on 2026-12-12.

**Never tried on the phone yet:** Google sign-in in a Custom Tab (Android's in-app browser sheet), Vault scan, audio streaming, EPUB download, and 10 minutes of playback with the screen off.

**Project facts (from the notes, not decisions in your own words)**

- AudioRead 2 keeps the package id com.audioread.app, so it must keep signing with the 1.x keystore.
- The current Vault sign-in has two browser steps, an explain-and-retry screen when the Drive box is left unticked, and starts only from Import > Google Drive (the Phase 1 design).

**Terms used below**

- **Stub:** the library entry for a Vault book.
- **Edition:** one EPUB or audiobook version of that book.
- **Copy:** a downloaded EPUB edition.
- **Copy stamp:** the Drive date and checksum saved with a downloaded copy, used to tell whether it is still current.
- **/player:** the full-screen audiobook player page.
- **Mini player:** the small now-playing bar shown while the reader narrates.
- **WebView:** the built-in browser engine the app runs in.
- **Media proxy:** a small local web server inside the app (address 127.0.0.1) that streams Drive files to the player using your access token.
- **ExoPlayer:** Android's built-in media player.
- **Web Audio:** the browser's audio-processing system, which the Sound effects need.
- **CI:** the GitHub release pipeline.
- **CSP:** Content Security Policy, the app's list of web hosts it may contact.
- **Rule R11:** a Vault book you delete stays deleted after later scans.
- **Reading an entry:** "known" means the item was already on the team's list before this review. "Verdict" is what a second reviewer concluded: confirmed, partly (the corrected version is written here), unsure, or found by verifier.
- **Effort (rough):** S is about a session, M is a day or two, L is several days.
- **Paths:** `src/…` and `src-tauri/…` are under apps/readest-app/.
- **IDs:** VAULT, AUDIO, PLAT (platform), LEFT (leftovers), UI and FEAT are the reviewers' own IDs. VAULT-M1 is a verifier addition (MISSED-01 in the Vault review).

## 5. Flaws and issues to resolve

### 5.1 Google Drive Vault and sign-in

| ID | Severity | Title | Phase | Effort |
|---|---|---|---|---|
| VAULT-03 | critical | Disconnect deletes downloaded Vault books' notes and every audiobook position | 1 | S |
| VAULT-M1 | high | A release whose allowlist lacks your address silently deletes all Drive data | 1 | S |
| VAULT-01 + UI-01 | high | An expired Google sign-in is never recognised: raw error, endless refresh attempts | 1 | M |
| VAULT-02 | high | No Reconnect on Windows or Android | 1 | S |
| VAULT-05 + UI-02 | medium | A refused Vault sign-in silently opens the developer Client ID page | 1 | S |
| VAULT-06 | medium | Drive state files are rewritten in place; a cut-off write resets every position | 1 | S |
| VAULT-04 | low | The Vault's Audiobooks folder is fixed at sign-in; moving it needs Disconnect | 1 | S |
| VAULT-08 | low | "Sync with Google Drive was kept" when sync was never on | 1 | S |
| VAULT-09 | low | Shortcut files use the shortcut's size and dates, so replaced files aren't re-downloaded | 1 | S |
| VAULT-10 | low | A token failure mid-scan is recorded as failed folders | 1 | S |
| VAULT-11 | low | A failed Sync/ listing silently drops read-along for 12 hours | 1 | S |
| VAULT-12 | low | An offline EPUB copy can't open after a rescan sees a newer version | 1 | S |
| VAULT-13 | low | EPUB download has no stall timeout or retry and is held twice in memory | 1 | S |
| VAULT-14 | low | The proxy refresh timer keeps running after playback stops | 1 | S |
| VAULT-15 | low | Every sign-in failure says "Sign-in did not finish. Try again." | 1 | S |
| VAULT-16 | low | A rate-limited Vault check during reconnect revokes the member's sign-in | 1 | S |
| VAULT-17 + PLAT-04 | low | A release doesn't fail when the Vault folder or client ID variable is missing | 1 | S |
| VAULT-18 | low | An old saved built-in client ID hides the Gmail field | 1 | S |
| VAULT-07 | low | Progress-sync design input (per-project Drive view, clock deleted on Disconnect) | 3 | M |
| VAULT-19 | medium | Drive covers are fetched once and never refreshed | 1 | S |

**VAULT-03: Disconnect deletes downloaded Vault books' notes and every audiobook position** (critical, confirmed)
- What goes wrong: Disconnect asks for no confirmation. It deletes each downloaded Vault EPUB's folder, which holds the reading position, highlights and notes. It also deletes drive-library/state.json (every audiobook position and the last edition used) and scan.json. Drive copies are never file-synced, so nothing can restore them. Because Disconnect is today's only fix for an expired sign-in, this happens weekly while the Google app is in Testing.
- Where: `src/services/driveLibrary/library.ts:428-435`; `src/components/settings/integrations/GoogleDriveForm.tsx:139-150`; the sync skips at `src/app/reader/hooks/useFileSync.ts:325/376/427/461`.
- Fix: separate "forget the account" from "delete Drive data".
  - Disconnect hides the Drive shelf and keeps the copies' config.json and state.json (or moves them to drive-library/archive/<account>). Reconnecting to the same account restores them.
  - Add a separate, confirmed "Remove downloaded Drive books and progress" action.
  - Until this ships, warn in the confirmation that notes and positions will be deleted.
- Phase 1 (step 1a), effort S.

**VAULT-M1: A release whose allowlist lacks your address silently deletes all Drive data** (high, found by verifier)
- What goes wrong: every time the library opens, the app checks Vault membership, and it does so before the 12-hour scan limit applies. If the compiled list is valid but doesn't contain the signed-in address, the app removes, without asking:
  - every Drive book;
  - every downloaded copy, with its notes;
  - state.json and scan.json.
  This happens if an edit drops or mistypes your address, or changes the salt without recomputing. The automatic scan shows nothing; only a manual scan shows a "no longer has access" toast. A missing or malformed list is safe; only a valid list without your address is dangerous.
- Where: `src/services/driveLibrary/library.ts:290-292` (the limit check is at :296); `src/app/library/page.tsx` around 400-417; `src/services/sync/providers/gdrive/googleConnection.ts:591-597`.
- Fix: on "not a member", hide the Drive shelf and show "This account is not on this build's Vault list" with Reconnect, keeping all files. Delete only from an explicit, confirmed action. Optionally, have the release's prepare step check that the secret parses, and report the number of addresses (never the addresses).
- Phase 1 (step 1a), effort S.

**VAULT-01 + UI-01: An expired Google sign-in is never recognised** (high, confirmed by both reviews)
- What goes wrong: when the refresh token dies, every Drive action fails with Google's raw English text, "OAuth token refresh failed with HTTP 400… invalid_grant". This happens every 7 days in Testing, and also after a revoke or a password change.
  - Settings shows "Last scan failed: <raw text>".
  - The player says "Could not open this audiobook from Google Drive".
  - The automatic scan on library open fails silently.
  - The dead token stays in memory, so every call sends Google another refresh request.
  - Drive file sync files the error as UNKNOWN, so its "session expired" hint never fires.
  - Other Drive errors can reach the screen as up to 300 characters of raw JSON.
- Where: `src/services/sync/providers/oauth/tokenEndpoint.ts:188-192`; `persistedOAuth.ts:93-101` (no catch); `src/services/driveLibrary/library.ts:311-317`; `src/components/settings/integrations/driveLibraryActions.ts:76-79`; `GoogleDriveForm.tsx:203-204`; `GoogleDriveProvider.ts:186-219`; `driveApi.ts:40-44`; `openDriveAudiobook.ts:362-368`.
- Fix:
  - In PersistedOAuth.refresh, treat 400/401 with invalid_grant, invalid_client or unauthorized_client as "needs reconnect": stop refreshing, save a needsReauth flag and raise AUTH_FAILED.
  - Add a "needs reconnect" scan result with "Google sign-in expired. Reconnect Google Drive." and a Reconnect action, and use it in the picker and player toasts.
  - Store a short reason instead of the raw text.
  - HardcoverClient.ts:214-217 already does this and can be copied.
- Phase 1 (step 1a), effort M.

**VAULT-02: No Reconnect on Windows or Android** (high, confirmed)
- What goes wrong: the app decides "connected" from the saved account name, not from a working token.
  - With a dead token, Settings shows the account and only Disconnect. The Reconnect swap exists only in the web build.
  - Import > Google Drive goes straight to the failing scan.
  - The edition picker hides its Connect row.
  - So Disconnect, which deletes data (VAULT-03), is the only way to sign in again.
  - The reverse also happens: restoring a settings backup on a device with no token shows "connected".
- Where: `src/components/settings/integrations/GoogleDriveForm.tsx:78`, `:96`, `:242-252`; `src/app/library/page.tsx:709-715`; `src/app/library/components/DriveEditionPicker.tsx:114`, `:272-274`; `backupService.ts:83-91`.
- Fix: base the account row on the real connection state plus VAULT-01's needsReauth flag. Show Reconnect, which opens the sign-in dialog with your address filled in, in Settings, the picker and Import > Google Drive.
- Phase 1 (step 1a), effort S.

**VAULT-05 + UI-02: A refused Vault sign-in silently opens the developer Client ID page** (medium; VAULT-05 confirmed, UI-02 partly)
- What goes wrong: four different situations end the same way:
  - an address not on the allowlist;
  - a different account picked in Google's chooser;
  - a Vault folder not yet shared with the member;
  - a renamed Audiobooks folder.
  In each case the dialog closes and Settings opens on "Google OAuth Client ID", a page meant for people with their own Google Cloud project, with no message. On Android that page's fields are disabled; it shows a tip, but not the cause. This affects sign-in from Import > Google Drive and the picker. An unlisted address signing in for sync only gets sync-only access instead.
- Context: this is the documented Phase 1 design, so changing it is a design change. Releases fail without the secret, so family members are the main people affected.
- Where: `src/components/settings/integrations/GoogleAccountDialog.tsx:116-119`; `src/services/sync/providers/gdrive/googleConnection.ts:336`, `:347`, `:437`, `:440`; `GoogleClientIdPage.tsx:51`. The Vault check already returns a reason (vault.ts), and it is thrown away.
- Fix: pass the reason back (not on the list, other account chosen, Vault not shared, Audiobooks folder missing). Show it in the dialog with a next step and "Try another account". Open the Client ID page only on request, and never on Android.
- Phase 1 (step 1c, so the phone test can tell causes apart), effort S.

**VAULT-06: Drive state files are rewritten in place; a cut-off write resets every audiobook position** (medium, confirmed)
- What goes wrong: the player saves the audio position every 15 seconds by rewriting state.json in place.
  - If Android kills the app mid-write, the file is cut off. The next read treats it as empty and the next save overwrites it, so all Vault resume positions, last editions and copy stamps are lost without warning.
  - A corrupt scan.json reapplies manual regroups and makes the picker say "not in the last scan" until a rescan.
  - This is rare, but possible on Android.
- Where: `src/services/driveLibrary/state.ts:38-64` (the review's line numbers were wrong); `scanCache.ts:36`. The app already has a backup helper for library.json in `src/services/persistence.ts:34-70`.
- Fix: write to a temporary file and rename it over the old one, or keep a .bak first. On a parse failure, read the .bak. Never save over a file that failed to parse without first keeping a copy.
- Phase 1 (step 1a), effort S.

**VAULT-04: The Vault's Audiobooks folder is fixed at sign-in** (low, partly)
- What goes wrong: the folder is located once, at sign-in. If you recreate or move it:
  - every scan fails with "Drive metadata failed (404)";
  - Rescan never looks for it again;
  - members can't paste a new folder.
  The only way out is Disconnect, which loses data (VAULT-03). It is unlikely, because you control the Vault.
- Where: `googleConnection.ts:532-535`; `library.ts:294-295`; `GoogleDriveForm.tsx:263`.
- Fix: on a 404 or 403 at the root, run the Vault check again with the current token, save the new folder and retry once. Add "Find the Vault again" next to Rescan.
- Phase 1 (step 1d), effort S.

**VAULT-08: "Sync with Google Drive was kept" when sync was never on** (low, confirmed)
- What goes wrong: a member signs in for the first time from Import > Google Drive and unticks "See and download all your Google Drive files". The notice says sync was kept, but sync was never switched on.
- Where: `googleConnection.ts:343-344`; `GoogleAccountDialog.tsx:78`, `:190-191`.
- Fix: say "Your Google account is connected for sync only", and show the sync line only when sync is on.
- Phase 1 (step 1d), effort S.

**VAULT-09: Shortcut files use the shortcut's size and dates** (low, partly)
- What goes wrong:
  - When a Vault file is a Drive shortcut, its size, date and checksum come from the shortcut, not from the file it points to.
  - Effect: the picker shows no size, and when you replace the target file, the old EPUB copy and old chapter data stay in use. The download bar still gets a total from the download itself.
  - Uncertain: how much this matters depends on how many Vault files are shortcuts, which was not checked.
- Where: `src/services/driveLibrary/scanner.ts:63-70`; `types.ts:38`; `editions.ts:63`; `scanCache.ts:39`.
- Fix: for shortcuts, fetch the target's details (cached, a few at a time) and use its size, date and checksum.
- Phase 1 (step 1d), effort S.

**VAULT-10: A token failure mid-scan is recorded as failed folders** (low, confirmed)
- What goes wrong: if the token fails partway through a scan (revoked, or a network blip during refresh), each remaining folder makes its own refresh attempt and is marked failed. The scan then ends "ok" with "Some folders could not be read" instead of asking you to reconnect. Nothing is deleted. It is rare.
- Where: `scanner.ts:262-268`; `driveApi.ts:221-224`.
- Fix: rethrow anything that isn't a Drive API error (or is the new AUTH_FAILED), so the scan stops with one clear result.
- Phase 1 (step 1a, same code as VAULT-01), effort S.

**VAULT-11: A failed Sync/ listing silently drops read-along for 12 hours** (low, confirmed)
- What goes wrong: if listing a book's Sync/ folder fails, the book is saved without its read-along files and the scan reports success. Narration quietly loses sentence sync until a manual Rescan or the next automatic scan 12 hours later.
- Where: `scanner.ts:284-287`; `library.ts:69`.
- Fix: keep the previous scan's sync files for that book, record the failure, and show the usual warning.
- Phase 1 (step 1d), effort S.

**VAULT-12: An offline EPUB copy can't open after a rescan sees a newer version** (low, confirmed)
- What goes wrong: once a rescan sees a newer EPUB on Drive, the downloaded copy counts as stale, so opening the book always downloads. Offline, or with a dead token, you get "Download failed. Tap to try again." although the older copy and its notes are on disk. The Offline badge also disappears.
- Where: `editions.ts:63-65`; `openDriveEpub.ts` around 42-71.
- Fix: if the download fails and an older copy exists, open it and say a newer version is on Drive. Show "Update available" instead of hiding Offline.
- Phase 1 (step 1d), effort S.

**VAULT-13: EPUB download has no stall timeout or retry** (low, confirmed)
- What goes wrong: on a weak connection the row can sit at "Downloading… N%" forever. One dropped connection restarts the download from zero. Large EPUBs are held twice in memory.
- Where: `driveApi.ts:182-206`; `openDriveEpub.ts:335-340`.
- Fix: abort after about 30 seconds without data and retry once. Optionally stream to a temporary file and rename it when done.
- Phase 1 (step 1d), effort S.

**VAULT-14: The proxy refresh timer keeps running after playback stops** (low, partly)
- What goes wrong: a 5-minute timer keeps the media proxy's access fresh, but it stops only when a book plays to its very end. After pause, close, or a switch to a non-Drive book, it runs until the app quits. It refreshes the token only near expiry (about hourly), and timers don't pile up. With a dead token (VAULT-01), though, it sends Google a refresh request every 5 minutes.
- Where: `src/services/driveLibrary/openDriveAudiobook.ts:323`, `:329-332`.
- Fix: stop the timer when the player session ends or is released.
- Phase 1 (step 1a), effort S.

**VAULT-15: Every sign-in failure says "Sign-in did not finish. Try again."** (low, confirmed)
- What goes wrong: a missing client ID in the build, no secure storage on the phone, a redirect mismatch, a token error, the 15-minute deadline and a user cancel all show the same line. During the pending Android sign-in test, you can't tell a setup problem from a closed tab.
- Where: `GoogleAccountDialog.tsx:102-108`, `:202`; `googleConnection.ts:472`, `:492`.
- Fix: sort the error into cancelled, timed out, not configured, no secure storage, or a Google error code. Show a short reason, with the raw text behind a "Details" toggle.
- Phase 1 (step 1c, before the phone test), effort S.

**VAULT-16: A rate-limited Vault check during reconnect revokes the member's sign-in** (low, confirmed)
- What goes wrong: if Google rate-limits the Vault check during a reconnect for longer than 4 retries, the app counts it as "Vault unreachable". The gate then revokes the grant and clears the stored token and settings, leaving Drive books on the shelf that can no longer open. It needs a sustained rate limit, so it is rare.
- Where: `src/services/driveLibrary/vault.ts:42-44`; `driveApi.ts:249-255`; `googleConnection.ts:328-331`, `:536-539`.
- Fix: treat a rate-limit 403 as temporary and keep the grant. When a gate does clear the token, hide the Drive shelf without deleting data.
- Phase 1 (step 1a), effort S.

**VAULT-17 + PLAT-04: A release doesn't fail when the Vault folder or client ID variable is missing** (low, confirmed by both)
- What goes wrong: the release checks six secrets. It never checks the DEFAULT_VAULT_FOLDER_ID repository variable, and only warns when AUDIOREAD_GDRIVE_CLIENT_ID is missing. If either is deleted or renamed, the release still builds and publishes as Latest:
  - without the folder ID, every member passes sign-in, is revoked, and lands on the Client ID page. It looks like an allowlist problem.
  - without the client ID, Drive sign-in is gone and a placeholder link scheme ships.
- Where: `.github/workflows/release.yml:92`, `:107-113`, `:132`, `:179-186`, `:246`; `src/services/driveLibrary/vault.ts:22-23`, `:29-30`.
- Fix: fail the prepare job (error and exit 1) when either variable is empty.
- Phase 1 (step 1b), effort S.

**VAULT-18: An old saved built-in client ID hides the Gmail field** (low, partly)
- What goes wrong: the sign-in dialog treats any saved custom client ID as custom, even one equal to the built-in ID. It then hides the Gmail field and the member can't reach the Vault. Only a value saved by an older build can cause this: the Client ID page now refuses the built-in ID, and backups skip it.
- Where: `GoogleAccountDialog.tsx:51`, `:100`; `googleConnection.ts:463`; `GoogleDriveForm.tsx:81-83`.
- Fix: use `!!customClientId && !isBuiltInGoogleClientId(customClientId)` in the dialog and in GoogleDriveForm.
- Phase 1 (step 1d), effort S.

**VAULT-07: Progress-sync design input** (low, partly, known)
- What goes wrong: most of this repeats drive-progress-sync-design.md. Two points are new:
  - drive.file visibility is per Google Cloud project. The built-in client and your optional Windows custom client would each see their own AudioRead folder and split your progress.
  - The planned catch-up clock lives in state.json, which Disconnect deletes, so changes not yet pushed would be lost.
- Where: `src/services/sync/providers/gdrive/GoogleDriveProvider.ts:7-10`; `src/app/reader/hooks/useFileSync.ts:325/376/427/461`; `buildGoogleDriveProvider.ts:60`.
- Fix: give the Drive channel its own provider that works whether or not sync is on. Name remote files by edition. Test that a Drive copy never writes under books/. Keep the clock in a file Disconnect doesn't delete. Document that switching Google projects starts a new progress folder.
- Phase 3, effort M.

**VAULT-19: Drive covers are fetched once and never refreshed** (medium, confirmed)
- What goes wrong: a cover you replace or add in the Vault never reaches the shelf, unless you Disconnect (data loss) or delete the book.
- Where: `src/services/driveLibrary/library.ts:149`, `:249`.
- Fix: store the cover file's ID and date in the scan cache, and fetch again when either changes.
- Phase 1 (moved, and raised from low, by your report of 2026-12-13), effort S.

### 5.2 Audio, narration and read-along

| ID | Severity | Title | Phase | Effort |
|---|---|---|---|---|
| AUDIO-01 | high | Drive narration fails on Android: the native player throws instead of streaming | 1 | S |
| AUDIO-02 | medium | No network timeouts for narration data or /player opening (known) | 1 | S |
| AUDIO-03 + UI-12 | medium | One failed sync download hides the narrator until restart, silently | 1 | S |
| AUDIO-04 | medium | Narration errors end silently; a mid-play proxy 401 isn't retried | 1 | M |
| AUDIO-05 | medium | A paused Drive audiobook on Android gets no keep-alive tone | 1 | S |
| AUDIO-06 | medium | Pauses from calls or other apps leave /player showing "playing" | 1 | S |
| AUDIO-07 | medium | Effects engine not attached; the planned attach skips Drive books and can play silence (known) | 2 | M |
| AUDIO-08 | medium | Reader narration has no effects attach point (known) | 2 | M |
| AUDIO-11 | medium | Auto-rewind has no callers; naive wiring desyncs the highlight (known) | 2 | M |
| AUDIO-13 | medium | Android offline audio and narration still use ExoPlayer; what moving breaks (known) | 2 | L |
| AUDIO-14 + FEAT-12 | medium | Unsynced and multi-file Vault editions never narrate (known) | 2 | M |
| AUDIO-09 | low | One effects chain per Edge TTS player would leak (known) | 2 | S |
| AUDIO-10 + UI-10 | low | Sound panel not built; settings bridge not installed; saves on every slider move (known) | 2 | M |
| AUDIO-12 | low | Narrator switch race; a failed switch is silent | 1 | S |
| AUDIO-15 | low | Sync data lives only in memory: re-downloaded every launch, no offline narration | 5 | M |
| AUDIO-16 | low | Highlight leads or lags on unmapped sentences | 5 | S |
| AUDIO-17 | low | Alignment never re-anchors after a long text insertion | 5 | S |
| AUDIO-18 | low | M4B chapters are read only from the Nero chapter list | 5 | M |

**AUDIO-01: Drive narration fails on Android** (high, confirmed)
- What goes wrong: on the phone, pressing the headphones on a Drive copy starts the mini player, which then vanishes with no message.
  - The Android narration player (ExoPlayer) asks the Drive source for the whole file. The Drive source can only stream, so it throws.
  - The error skips the streaming path and the session ends. The toast only shows for detached sessions.
  - Windows is unaffected. The tests mock no native player.
- Where: `src/services/tts/mediaOverlay/MediaOverlayClient.ts:209`, `:370-378`; `NativeNarrationPlayer.ts:76-78`, `:305-351`; `src/services/tts/TTSController.ts:752-777`; `TTSSessionManager.ts:191`.
- Fix: give the Drive source a resolveTracks that returns the proxied URL. Android then streams it through ExoPlayer, as Audiobookshelf pairings already do (ExoPlayer streams http, NativeTTSPlugin.kt:855). Falling back to the HTML audio path instead would also need ownsAudioFocus:false, or Android pauses playback about 15 ms after it starts.
- Phase 1 (step 1c), effort S.

**AUDIO-02: No network timeouts for narration data or /player opening** (medium, confirmed, known)
- What goes wrong: on a stalled connection (the phone switching networks, captive Wi-Fi), the manifest, .gnp and marked-EPUB downloads wait forever.
  - The mini player shows "playing" while nothing plays.
  - /player can spin forever, and leaving the page doesn't cancel it.
  - Durations and chapters usually come from the scan cache, so it bites only when the connection stalls.
- Where: `src/services/driveLibrary/narration.ts:150-166`, `:220-221`; `driveApi.ts:155-207`; `client.ts:10-19`; `src/app/reader/hooks/useTTSControl.ts:1067-1099`; `TTSController.ts:660`; `openDriveAudiobook.ts:234`, `:272`, `:282`, `:302`.
- Fix: add timeouts in the Drive client: about 15 seconds for the manifest and range reads, 60 seconds for sync files. Pass the /player cancel signal through. Fall back to TTS on a timeout. Show "Preparing narration" while sync data loads.
- Phase 1 (step 1c), effort S.

**AUDIO-03 + UI-12: One failed sync download hides the narrator until restart, silently** (medium; AUDIO-03 partly, UI-12 confirmed)
- What goes wrong: a single failed download or parse of a narrator's sync files (slow phone connection, expired token) marks that narrator failed for the whole app session.
  - The narrator disappears from the voice list, and play reads with a synthetic voice.
  - There is no message, and no retry short of restarting the app.
  - If your preferred narrator fails, another synced narrator isn't tried.
  - A failed manifest read is also remembered as "none" for the session.
- Correction: the review said a code comment contradicts this. It doesn't; the behaviour is intended, just too sticky for network errors.
- Where: `narration.ts:157-165`, `:200-202`, `:237`; `TTSController.ts:717-735`, `:762-763`; `driveNarration.ts:20`, `:33-44`.
- Fix:
  - Mark a narrator failed only for corrupt data. For network errors, retry after about 60 seconds or on the next press. Try the next synced narrator before falling back to TTS.
  - Show the toast "Couldn't load the narration from Google Drive. Using a synthetic voice." with Retry.
  - Needs your OK (this changes the voice list in the native player sheet): list the narrator as "unavailable – tap to retry" instead of removing it.
- Phase 1 (step 1c), effort S.

**AUDIO-04: Narration errors end silently; a mid-play proxy 401 isn't retried** (medium, partly)
- What goes wrong: when a Drive narration session fails mid-play, it ends silently. The mini player disappears and no toast appears while the reader is open.
  - The main case is a 401 from the media proxy mid-play: its access expired, for example because the 5-minute refresh was throttled in the background, or because you signed out after the sync data loaded.
  - /player retries after renewing access (`driveAudioClock.ts:28-37`); reader narration doesn't.
  - Errors also lose their cause and read "Drive audio streams only".
  - An expired sign-in on the first press doesn't end the session. It falls back to TTS silently (AUDIO-03).
- Where: `MediaOverlayClient.ts:393`, `:425`, `:728-731`; `TTSController.ts:2164-2178`; `TTSSessionManager.ts:191`.
- Fix: let the Drive source report its own error. When a narration session ends with an error while the reader is open, show a toast with "Sign in to Google Drive again". On a playback error, retry once after renewing access, as /player does.
- Phase 1 (step 1c), effort M.

**AUDIO-05: A paused Drive audiobook on Android gets no keep-alive tone** (medium, confirmed)
- What goes wrong: in /player on Android, a paused Drive audiobook gets no keep-alive tone (an inaudible sound that stops Android freezing the page). With the screen off, a Bluetooth or lock-screen Play may only flip the notification; the book doesn't resume until you open the app. The gap is inherited from Readest, hasn't been seen on the phone yet, and playing from the app works.
- Where: `src/services/tts/WebAudioPlayer.ts:149-153`; `TTSController.ts:470-486` (the only caller).
- Fix: for audiobooks too, start the keep-alive on pause (for up to 10 minutes) and stop it on play or stop. Or move this logic into TTSSessionManager so every player gets it.
- Phase 1 (step 1c), effort S.

**AUDIO-06: Pauses from calls or other apps leave /player showing "playing"** (medium, confirmed)
- What goes wrong: on Android, the WebView pauses a Drive audiobook by itself on a call or when another app takes the audio. Nothing listens for that pause, so:
  - /player and the notification stay on "playing";
  - you need two taps to resume;
  - progress keeps saving the same spot.
  The gap is inherited.
- Where: `src/services/audiobook/AudiobookClock.ts:6`; `AudiobookController.ts:168-170`; `openDriveAudiobook.ts:343`; `MediaPlaybackService.kt:376-390`.
- Fix: pass the audio element's pause and play events on, and treat a pause the controller didn't ask for as an outside pause.
- Phase 1 (step 1c), effort S.

**AUDIO-07: Effects engine not attached; the planned attach skips Drive books and can play silence** (medium, partly, known)
- What goes wrong: the effects engine (EQ, boost, leveler) exists but is attached to nothing. Wired as SPEC-sound-ui.md describes:
  - Drive audiobooks in /player would never get effects, because the spec's "CORS-safe" test is false for them. CORS is the browser rule that decides whether Web Audio may read a stream.
  - An element already routed through Web Audio plays silence if the audio engine can't start within 500 ms (for example, after a lock-screen Play), or if a later track isn't CORS-safe.
  - On Android this adds a fourth audio engine.
- Correction: the spec already combines speed with the effects correctly.
- Where: `src/services/soundFx/mediaFx.ts:136`, `:162-167`, `:311`; `driveAudioClock.ts:45`; `AudiobookClock.ts:59-94`; SPEC-sound-ui.md:75.
- Fix: attach in HtmlAudioClock and decide CORS-safety for each load from the URL (app-served proxy, blob or same-origin). Route only when every URL is safe. If a routed element's engine isn't running, retry from the next tap and say so, rather than playing silence.
- Phase 2, effort M.

**AUDIO-08: Reader narration has no effects attach point** (medium, confirmed, known)
- What goes wrong: reader narration (Drive and EPUB read-along) plays through a bare audio element per file inside MediaOverlayClient, not through HtmlAudioClock. So the planned attach misses it, and the Sound spec forbids editing MediaOverlayClient. The Sound button would change Edge TTS but not the Drive narrator. On Android, narration runs in ExoPlayer, which Web Audio can't reach at all.
- Where: `MediaOverlayClient.ts:420-431`, around 452-466; SPEC-sound-ui.md:89.
- Fix: attach right after the element is created, wait for the engine before playing, and detach on release. This needs your OK to lift the spec's "don't edit MediaOverlayClient.ts" rule (decision 9). Android needs AUDIO-13 first.
- Phase 2, effort M.

**AUDIO-11: Auto-rewind has no callers; naive wiring desyncs the highlight** (medium, confirmed, known)
- What goes wrong: auto-rewind targets exist, but nothing calls them.
  - Resume comes from many places: the player button, the reader controls, the now-playing bar, the headset and the lock screen. So the rewind has to live inside the players' controllers.
  - In the reader, seeking back past the current sentence without restarting from there leaves the wrong sentence highlighted.
  - Pause times must be recorded from every real pause, but not from internal handover pauses or seeks.
- Where: `src/services/playback/autoRewind.ts:32-33`; `TTSController.ts:2431-2435`; `MediaOverlayClient.ts:543-555`, `:759-762`; `AudiobookController.ts:185-223`; `soundFx/settings.ts:102-103`.
- Fix: record the pause time in the controllers. In /player, seek to the auto-rewind target on resume. In the reader, go back to the start of the sentence after a short pause, and restart from the paragraph's first sentence after a long one.
- Phase 2, effort M.

**AUDIO-13: Android offline audio and narration still use ExoPlayer** (medium, confirmed, known)
- What goes wrong: on Android, offline audiobooks and reader narration bypass Web Audio, so effects can't reach them. Moving them to HTML audio:
  - loses the next file starting with no gap while the screen is locked (Readest issue #7193), the built-in repeat-a-section loop, and playing files straight from storage without copying them;
  - needs local file addresses the player can jump around in, for offline files;
  - means reader narration must stop claiming audio focus, or Android pauses it about 15 ms after it starts.
  Notification and headset controls stay, because they come from the media service. Paused sessions still need the keep-alive (AUDIO-05).
- Where: `src/services/audiobook/openAudiobook.ts:203`, `:230`, `:264`; `MediaOverlayClient.ts:209`; `NativeNarrationPlayer.ts:71-78`; `NativeTTSPlugin.kt:182-183`; `ttsMediaBridge.ts:195`.
- Fix: only after the 10-minute screen-off test passes. Drop the Android native cases, resolve local URLs for each track in advance, pass ownsAudioFocus:false for element-based narration, and keep the keep-alive running while paused.
- Phase 2, effort L.

**AUDIO-14 + FEAT-12: Unsynced and multi-file Vault editions never narrate** (medium; both confirmed; known; FEAT-12 is high value)
- What goes wrong:
  - A Drive copy whose audiobook has no Sync/ files reads with a synthetic voice, although the recording is in the Vault. Most Vault books will lack Sync/.
  - Multi-file editions (one MP3 per chapter) are dropped even when they are synced.
  - Part 5 of the narration spec, chapter-by-chapter narration without sentence highlight, isn't built.
- Where: `TTSController.ts:698-704`; `narration.ts:73-74`; `driveNarration.ts:185-196`.
- Fix: build chapters from the chapter .txt or the M4B's chapter list, reusing /player's cached data. Map them with buildSequentialAudiobookMappings, or by chapter title as 1.x's ChapterMatcher.kt did, with a manual override in the pairing dialog. Attach with textHighlight:false. The existing chapter-level pairing code lowers the cost.
- 1.x had chapter matching. Phase 2, effort M.

**AUDIO-09: One effects chain per Edge TTS player would leak** (low, confirmed, known)
- What goes wrong: this is a warning about unbuilt work. A new Edge TTS player is created for every read-aloud session, on one shared audio engine that is never closed.
  - One effects chain per player, as the spec says, would leave about 20 audio nodes and a listener behind each session.
  - It would also put effects on the word pronouncer.
  - The effects code must keep its own engine, because pausing Edge TTS suspends the shared one.
- Where: `WebAudioPlayer.ts:11-15`, `:275`; `BufferedTTSClient.ts:148`; `wordPronouncer.ts:48`.
- Fix: one shared chain with a single settings subscription, connected only for players created without their own engine.
- Phase 2, effort S.

**AUDIO-10 + UI-10: Sound panel not built; settings bridge not installed; saves on every slider move** (low; AUDIO-10 confirmed, UI-10 partly; known)
- What goes wrong:
  - The settings bridge isn't installed at app start, so saved EQ settings would be ignored until the panel is opened once.
  - Each slider move writes the whole settings file. Readest's other sliders do the same, so the risk of stutter is speculative, but one drag still causes many writes.
- Where: `src/services/soundFx/settingsBridge.ts:15`, `:32-54`; `src/types/settings.ts:724`; SPEC-sound-ui.md:23, :62.
- Fix: install the bridge at app start. Update the live sound on every move and save about 300 ms after the last move, and again when the panel closes. Build the Sound tile in TTSPlayerSheet and PlayerView per the spec (PlayerView's tile row needs to compact for a fifth tile on small screens). Add a test that one drag gives one save.
- Phase 2, effort M.

**AUDIO-12: Narrator switch race; a failed switch is silent** (low, confirmed)
- What goes wrong: if you pick narrator B, then narrator C while B's sync files are still downloading, the app can attach C before C's data exists, or reset to the first narrator. When a switch fails, the old narrator keeps playing, but the sheet shows and saves the new one, with no message. It is rare.
- Where: `TTSController.ts:2635-2642`, `:2672-2675`; `useTTSControl.ts:1437-1470`; `TTSPlayerSheet.tsx:376-388`.
- Fix: run switches one at a time, using a counter to ignore stale ones. On failure, return a result that reverts the sheet and shows a toast.
- Phase 1 (step 1c), effort S.

**AUDIO-15: Sync data lives only in memory** (low, confirmed)
- What goes wrong:
  - Every app start downloads the .gnp and the whole marked EPUB again before the first sentence, costing mobile data and time.
  - Offline, even a downloaded Drive copy can't be narrated.
  - If you re-run stalign, the new data is picked up only after a restart.
- Where: `src/services/tts/driveNarration.ts:19`; `narration.ts:203-245`.
- Fix: cache the sync files in app data, keyed by file ID plus the date or checksum from the scan cache.
- Phase 5 (pairs with offline audio, FEAT-01), effort M.

**AUDIO-16: Highlight leads or lags on unmapped sentences** (low, confirmed)
- What goes wrong:
  - Audio-only lead-ins (chapter titles, credits) highlight the first sentence too early.
  - Unmapped sentences keep the previous sentence highlighted.
  - When nothing maps, the whole chapter is highlighted.
  This mostly affects edited or different editions.
- Where: `driveNarration.ts:108-113`, `:124`, `:132-149`.
- Fix: start each sentence at run.textBegin, give unmapped audio no highlight, and skip highlighting in "approximate" sections.
- Phase 5, effort S.

**AUDIO-17: Alignment never re-anchors after a long text insertion** (low, confirmed)
- What goes wrong: if your EPUB has more than about 1,500 extra characters before the first matching sentence (an added epigraph, for example), alignment never finds its place. The whole section falls back to a chapter-wide highlight. Identical copies are unaffected.
- Where: `src/services/stalign/align.ts:52-54`, `:58`, `:69`.
- Fix: after several misses, run one unlimited search to find the place again.
- Phase 5, effort S.

**AUDIO-18: M4B chapters are read only from the Nero chapter list** (low, confirmed)
- What goes wrong: M4B files can store chapters in two formats; the app reads only the common one (the "Nero" list) and ignores the other (a QuickTime chapter track). So an M4B that stores its chapters only as a QuickTime chapter track opens in /player as one long chapter, unless the folder has a chapter .txt.
- Where: `src/services/driveLibrary/mp4.ts:85-95`; `openDriveAudiobook.ts:303-313`.
- Fix: read the QuickTime chapter track by downloading only the needed part of the file, and cache it like the Nero list.
- Phase 5, effort M.

### 5.3 Platform, security and releases

| ID | Severity | Title | Phase | Effort |
|---|---|---|---|---|
| PLAT-02 | medium | Signing keys have no offline backup; the certificate pin is optional (known) | 1 | S |
| PLAT-05 | medium | Every push goes straight to "latest" with no promotion step or rollback | 1 | M |
| PLAT-07 | medium | Rust tests never run | 1 | S |
| PLAT-09 + LEFT-11 | medium | Drive token in a credential slot shared with Readest and dev builds | 4 | S-M |
| PLAT-01 | low | Android in-app update skips the signature check and may install early | 1 | S |
| PLAT-03 | low | VAULT_ALLOWLIST gate works; the secret appears to be set (known) | 1 | S |
| PLAT-06 | low | Toolchains not pinned; this already broke a release | 1 | S |
| PLAT-10 | low | Any build's launch takes over the sign-in link handlers | 1 | S |
| PLAT-12 | low | Android backup includes the encrypted token file | 1 | S |
| PLAT-16 | low | Folder ID and client ID are public; the allowlist only hides addresses | 1 | S |
| PLAT-23 | low | Tests fail on this PC's Node 26 without a typed flag | 1 | S |
| PLAT-19 + LEFT-19 | low | Two APKs nobody installs can block every release | 1 (end) | S |
| PLAT-18 | low | No battery-optimisation handling | 2 | S |
| PLAT-08 | low | Windows-only Rust test failure; one cause found (known) | 4 | S |
| PLAT-11 | low | LocalSend is on by default and broadcasts the PC's name | 4 | S |
| PLAT-13 | low | File access allows any folder named AudioRead, including the source checkout | 4 | M |
| PLAT-15 | low | Sign-in browser helper passes the URL unchecked; profile kept in %TEMP% | 4 | S |
| PLAT-22 | low | audioread://clip links fetch any URL without asking | 4 | S |
| PLAT-17 | low | Windows installer unsigned (known) | Parked | M |
| PLAT-25 | low | Plain HTTP allowed to every host | Parked | S |

**PLAT-02: Signing keys have no offline backup** (medium, partly, known)
- What goes wrong:
  - Updater key: signs Windows updates; lose it and Windows stops accepting updates.
  - Android keystore: signs the APK; lose it and the phone can move to a new key only by uninstalling (data lost).
  - Where the copies are: besides the GitHub secrets, the updater key is at ~/.tauri/audioread.key, and the keystore (personal-audioread.jks) has two copies in your user folder.
  - Both are on this laptop's disk only, with no offline backup.
  - The certificate pin ANDROID_CERT_SHA256, which fails a release signed with the wrong key, is optional, and whether it is set can't be read from the repo.
  - The keystore comes from 1.x and must be kept.
- Where: `.github/workflows/release.yml:18-20`, `:25-26`, `:355-360`.
- Fix (your action): back up the .key file and its password, and the .jks with its passwords, offline in two places. Set the repository variable ANDROID_CERT_SHA256 to the fingerprint the build prints at release.yml:360.
- Phase 1 (do it now), effort S.

**PLAT-05: Every push goes straight to "latest" with no promotion step or rollback** (medium, confirmed)
- What goes wrong: each push becomes the Latest release for both devices at once. The only gates are unit tests and a link check.
  - A build that crashes at start or breaks Drive reaches the phone.
  - Android refuses to go back to an older version, so the only fix is another push and a 1-2 hour pipeline.
  - Both updaters ask before installing, so you can decline.
- Where: `release.yml:3`, `:485-486`, `:553`, `:571-575`.
- Fix: publish each run as a prerelease, which the updaters ignore, and promote it with a one-click workflow after you've tried the Windows build. Or require your approval on the publish job. Either way this changes "release on every push", so it is your decision (decision 6).
- Phase 1 (step 1b), effort M.

**PLAT-07: Rust tests never run** (medium, confirmed)
- What goes wrong: about 270 Rust tests (media proxy, path checks, parsers) run only by hand, never in CI or before a push. The media proxy gained about 300 changed lines for Web Audio, and a regression there would show up as silent Drive audio on the phone.
- Where: `release.yml:457-486`; `.husky/pre-push`; `apps/readest-app/package.json:53`.
- Fix: add `cargo test -p Readest --lib` to CI and gate publishing on it. Run it on Ubuntu until PLAT-08's Windows failures are fixed. Add biome lint (the code style checker) to CI, since CI skips the local pre-push hook.
- Phase 1 (step 1b), effort S.

**PLAT-09 + LEFT-11: Drive token in a credential slot shared with Readest and dev builds** (medium; PLAT-09 confirmed, LEFT-11 unsure)
- What goes wrong: the Drive refresh token, sync passphrase and device anchor are stored in Windows Credential Manager under "Readest Safe Storage", and on Android in preference files named readest_*. An installed upstream Readest, a dev build, or the now-removed AudioRead Test all use the same slot. Signing in from one overwrites the others' token, which then looks exactly like the Testing-mode expiry. A plain rename would sign you out and lose the passphrase.
- Where: `src-tauri/plugins/tauri-plugin-native-bridge/src/desktop.rs:678-702`; `NativeBridgePlugin.kt:1792`, `:1876`; `src/services/sync/providers/gdrive/driveTokenStore.ts:8`.
- Fix: use new names ("AudioRead Safe Storage" and new preference file names) with a one-time migration: read the old value, write the new one, read it back, then delete the old one. Keep the old value decoder. Do this on its own, never together with a Drive change.
- Phase 4, moved from the platform review's Phase 1: AudioRead Test, which made the clash likely, was removed on 2026-12-12, and LEFT-11 warns against mixing this with Drive fixes. Effort S-M.

**PLAT-01: Android in-app update skips the signature check and may install early** (low, partly)
- What goes wrong: the Android in-app updater has three gaps.
  - It never checks the .sig file (a signature proving the APK came from this pipeline) that CI makes for each APK, although the workflow comment says it does.
  - It treats the download as finished when a progress tick reaches the total plus one second, not when the download actually ends.
  - It downloads "undefined" if the phone's entry is missing.
  The real risk is small: Android refuses an APK signed with another key, and GitHub sends file sizes. Without a size, the dialog hangs.
- Where: `src/components/UpdaterWindow.tsx:137-195` (the check exists only on the nightly path at :347); `release.yml:435-448`.
- Fix: wait for the download to finish, check the signature before installing, stop if the entry is missing, and fix the workflow comment.
- Phase 1 (step 1b), effort S.

**PLAT-03: VAULT_ALLOWLIST gate works; the secret appears to be set** (low, confirmed, known)
- What goes wrong: nothing, today. An empty secret fails the release, and a secret with no valid address fails at the compile step. Run 49004467045 passed the prepare step, so the secret is set; this is an inference, because secrets can't be read. Addresses are compared in lower case, and for Gmail, dots and +tags are ignored.
- Where: `release.yml:86-98`; `apps/readest-app/scripts/vault-allowlist.mjs:28-41`, `:65-69`.
- Fix (your action): confirm that the secret holds every member's address (see "Before you do anything"). Check that the next run's "Compile the Vault allowlist" step says it compiled.
- Phase 1 (do it now), effort S.

**PLAT-06: Toolchains not pinned; this already broke a release** (low, confirmed)
- What goes wrong: Node 24.x, the runner images and Rust "stable" change underneath the pipeline. A Node update on the runner broke the Windows release on 2026-12-12. Because every push releases, you find out only after pushing. The result is a missed release, not a broken one.
- Where: `release.yml:74`, `:127`, `:150-154`, `:257`, `:475`, `:507`; there is no rust-toolchain.toml.
- Fix: pin an exact Node version, the runner labels (windows-2025, ubuntu-24.04) and a Rust toolchain file. Bump them on purpose, in their own commits.
- Phase 1 (step 1b), effort S.

**PLAT-10: Any build's launch takes over the sign-in link handlers** (low, partly)
- What goes wrong: every Windows start of any build, including dev builds, registers itself as the handler for audioread:// links and Google's sign-in return link. If a dev build ran while the release was still open, the release's next Google sign-in opens the dev program (or a deleted path) and hangs until the 15-minute deadline. The release registers again when it starts, so restarting it fixes the problem. This is less likely now that AudioRead Test is gone.
- Where: `src-tauri/src/lib.rs:874-878`; `src/services/sync/providers/oauth/oauthDesktop.ts:49`.
- Fix: register only in release builds with the id com.audioread.app. Before a Google sign-in, check that the handler points at the running program, and register again if not.
- Phase 1 (step 1d), effort S.

**PLAT-12: Android backup includes the encrypted token file** (low, confirmed)
- What goes wrong: Android backup is on by default. The library, settings and the encrypted token file go to Google backup and to device-to-device transfer. After a restore the token can't be decrypted, because the decryption key isn't copied, so Drive reads as disconnected and secure storage can fail to open. 1.x also had backup on, so a restore could bring 1.x leftovers back too.
- Where: `src-tauri/gen/android/app/src/main/AndroidManifest.xml:20-29`; `NativeBridgePlugin.kt:1879-1888`.
- Fix: set allowBackup to false, or add backup rules that exclude the two secure preference files.
- Phase 1 (step 1b), effort S.

**PLAT-16: Folder ID and client ID are public; the allowlist only hides addresses** (low, confirmed)
- What goes wrong:
  - The Vault folder ID and the Google client ID are built into every public installer and APK, and probably show in the public run logs, because repository variables aren't masked. The folder ID grants nothing unless the folder is shared "anyone with the link".
  - The allowlist's salt ships in the app, so someone who guesses a family address can confirm it offline, at 100,000 hashing rounds per guess.
  - The allowlist hides addresses; it doesn't enforce access. Drive sharing does.
- Where: `release.yml:131-132`, `:245-246`; `vault-allowlist.mjs:24`, `:53-60`.
- Fix (your action): check that the Vault and its files are shared only with named accounts, never by link. Treat the folder ID as non-secret, or move it from a variable to a secret: it stays in the app, but leaves the logs (decision 12).
- Phase 1 (do it now), effort S.

**PLAT-23: Tests fail on this PC's Node 26 without a typed flag** (low, confirmed)
- What goes wrong: a plain `pnpm test` on this PC fails about 180 test files with localStorage errors unless NODE_OPTIONS=--no-experimental-webstorage is typed. It looks like a code regression, and it has already cost a session. CI uses Node 24 and is unaffected.
- Where: `apps/readest-app/package.json:28`; `vitest.config.mts`; `.husky/pre-push:6`.
- Fix: put the flag in the test script, or remove Node's own localStorage at the top of vitest.setup.ts.
- Phase 1 (step 1b), moved from Phase 4 because every Phase 1 fix runs the tests on this PC. Effort S.

**PLAT-19 + LEFT-19: Two APKs nobody installs can block every release** (low; PLAT-19 confirmed, LEFT-19 unsure)
- What goes wrong: every push builds three Android APKs: arm64, armv7, and x86 (which Readest calls "legacy"; it has nothing to do with 1.x). Publish needs all three, so a flaky armv7 or x86 build blocks both the Windows and the phone update. Each extra build adds up to an hour of runner time. Only arm64 is installed.
- Where: `release.yml:224-241`, `:490`, `:628`; `scripts/release/make-latest-json.mjs:36-40`, `:79-81`.
- Fix: build only arm64, plus armv7 if family phones need it. Update releaseAssets, the latest.json check, release.test.mjs and getAndroidPlatformKey together, right after LEFT-20, which edits the same files.
- Phase 1 (step 1e), moved from Phase 4 because it shares files with LEFT-20. Needs your decision (decision 7). Effort S.

**PLAT-18: No battery-optimisation handling** (low, partly)
- What goes wrong: phones like Redmi (MIUI) freeze or kill background apps unless autostart and "No restrictions" are set. The planned Web Audio path relies on timers that Android slows with the screen off. This is speculative until the screen-off test. It adds one check: does the media foreground service (the notification that keeps playback alive) also run during Web Audio playback?
- Where: `AndroidManifest.xml:9-11`, `:290-297`.
- Fix: if playback dies in the test, ask once for "ignore battery optimisation" when audio first plays, and add a short MIUI note.
- Phase 2 (with the screen-off test), effort S.

**PLAT-08: Windows-only Rust test failure; one cause found** (low, confirmed by reading, known)
- What goes wrong: one test builds an expected path with mixed slashes, so it fails only on Windows; the app code is right. A second Windows-only failure is still unidentified.
- Where: `src-tauri/src/dir_scanner.rs:91-99`, `:131`, `:144`.
- Fix: build the expected path with join("nested").join("book.epub"). Run `cargo test -p Readest --lib` on Windows once to name the other failure.
- Phase 4, effort S.

**PLAT-11: LocalSend is on by default and broadcasts the PC's name** (low, partly)
- What goes wrong: LocalSend (Readest's file transfer over the local network) starts on first launch on both devices. It runs a listener and announces the PC's name on every network, including café Wi-Fi, and PRIVACY.md doesn't mention it. Unknown senders get a confirmation dialog, so files are not accepted silently.
- Where: `src/services/localsend/devicePrefs.ts:27`; `src/components/localsend/LocalSendManager.tsx:136-160`; `AndroidManifest.xml:5-8`.
- Fix: turn it off by default, use the neutral name "AudioRead", and list it in PRIVACY.md. Or remove the feature (decision 14).
- Phase 4, effort S.

**PLAT-13: File access allows any folder named AudioRead, including the source checkout** (low, confirmed)
- What goes wrong: to support a custom data location, the app may read, write and delete inside any folder named AudioRead or Readest anywhere on disk. That includes the source checkout and its .env files. A script that gets into the app (a malicious EPUB, for example) could reach them. This is a second line of defence, not an open door.
- Where: `src-tauri/capabilities/default.json:16`, `:21`, `:59-75`; `src-tauri/tauri.conf.json:35-36`.
- Fix: limit access to the data folder you actually chose. At minimum, deny `**/.git/**` and `**/.env*`.
- Phase 4, effort M.

**PLAT-15: Sign-in browser helper passes the URL unchecked; profile kept in %TEMP%** (low, confirmed)
- What goes wrong: the helper that opens a fresh browser for Google sign-in passes any value to Chromium, and a value starting with "--" would be read as a switch. Only the app itself can call it. The helper keeps its browser profile in %TEMP%\readest-oauth-browser, which cleanup tools empty, forcing a full Google sign-in in that window. That this already happened on this PC is unverified.
- Where: `src-tauri/src/spawn_fresh_browser.rs:31`, `:111-129`.
- Fix: accept only https://accounts.google.com/ URLs, put "--" before the URL, and move the profile into app data as audioread-oauth-browser.
- Phase 4, effort S.

**PLAT-22: audioread://clip links fetch any URL without asking** (low, confirmed)
- What goes wrong: an audioread://clip?url=… link from any web page makes the app fetch that http(s) address with the app's own network access, which ignores browser rules and can reach your home network. It then imports the page with only an info toast. The page is only imported locally, so the impact is limited. The readest:// form isn't registered in shipped builds.
- Where: `src/hooks/useClipUrlIngress.ts:212-241`; `AndroidManifest.xml:166`.
- Fix: ask before clipping, showing the URL. Refuse home-network and local addresses unless you confirm. Drop "readest" from the pattern.
- Phase 4, effort S.

**PLAT-17: Windows installer unsigned** (low, partly, known)
- What goes wrong: there is no Windows code-signing step (SignPath is the free signing service that was applied for). Installers downloaded by the in-app updater normally don't trigger SmartScreen (Windows' warning for downloaded programs), but Smart App Control, where it is on, can block them. When signing is added, the updater's signature must be made after Windows signing, or the release check fails.
- Where: `release.yml:188-210`; `README.md:36-37`.
- Fix: split the Windows job: build, sign with SignPath, then make the updater signature from the signed file.
- Parked, effort M.

**PLAT-25: Plain HTTP allowed to every host** (low, confirmed)
- What goes wrong: the release APK allows unencrypted http to any host. The same flag lets the WebView reach the 127.0.0.1 media proxy, so it can't simply be switched off.
- Where: `src-tauri/gen/android/app/build.gradle.kts:31-35`; `AndroidManifest.xml:29`.
- Fix: add a network security config that blocks plain http except for 127.0.0.1 and localhost. Keep the global flag only if you use a home Audiobookshelf server.
- Parked until you decide, effort S.

### 5.4 Readest leftovers

| ID | Severity | Title | Phase | Effort |
|---|---|---|---|---|
| LEFT-01 + PLAT-24 | medium | Readest's agent rules tell agents to use worktrees and PRs (known) | 1 | S |
| LEFT-04 | medium | Readest's server, account, payment and sharing code is still in the tree (known) | 4 | L |
| LEFT-05 | medium | Reader fonts load from storage.readest.com (known) | 4 | M |
| LEFT-06 | medium | WordLens packs download from cdn.readest.com (known) | 4 | M |
| LEFT-16 | medium | Builds depend on repositories owned by Readest | 4 | M |
| LEFT-02 | low | SECURITY, CODE_OF_CONDUCT, CONTRIBUTING and PRIVACY point at Readest | 4 | S |
| LEFT-03 | low | readest.com is still the default API address (known) | 4 | M |
| LEFT-07 + PLAT-14 | low | App permissions still allow unused Readest services | 4 | M |
| LEFT-08 | low | Sentry and PostHog compiled in but inert | 4 | M |
| LEFT-09 | low | Premium-gate machinery remains (known) | 4 | S |
| LEFT-10 | low | "Upload Book" in book menus (known) | 4 | S |
| LEFT-12 | low | Readest identity in Discord, user agent, Cargo and Notion | 4 | S |
| LEFT-13 | low | Readest's Stripe publishable keys in .env | 4 | S |
| LEFT-14 | low | Play Billing permission | 4 | S |
| LEFT-15 + PLAT-21 | low | "What's New" never appears | 4 | S |
| LEFT-17 | low | Packaging for platforms AudioRead doesn't build | 4 | M |
| LEFT-18 | low | Readest maintainers' memory files, skills, plans and scripts (known) | 4 | M |

**LEFT-01 + PLAT-24: Readest's agent rules tell agents to use worktrees and PRs** (medium, confirmed, known)
- What goes wrong: the only agent instructions in the repo are Readest's: apps/readest-app/AGENTS.md, the LESSONS.md it imports, .claude/rules, and 837 tracked files under apps/readest-app/.claude. They tell agents to:
  - create worktrees with pnpm worktree:new;
  - open PRs and wait for CodeRabbit;
  - run maintenance loops.
  That is the opposite of your main-only rule. On this Windows checkout, CLAUDE.md is a one-line file reading "AGENTS.md" (a symlink Git can't create here), so Claude Code doesn't load it automatically. Other agents, or a Linux checkout, do.
- Where: `apps/readest-app/AGENTS.md:63`, `:90`, `:96`, `:142-146`, `:156-175`; `apps/readest-app/.claude/rules/acceptance.md:23`; `apps/readest-app/CLAUDE.md`.
- Fix: replace AGENTS.md and CLAUDE.md with a short AudioRead version:
  - main only; commit and push; every non-Markdown push releases;
  - the secret-handling rules;
  - the Windows build and test commands;
  - the i18n, e-ink and safe-area rules that still apply.
  Stop importing LESSONS.md, move the PR rules out of acceptance.md, and add an AGENTS.md at the repo root. Deleting the bulk memory files is LEFT-18.
- Phase 1 (first item of step 1b, because every later session reads these files), effort S.

**LEFT-04: Readest's server, account, payment and sharing code is still in the tree** (medium, confirmed, known)
- What goes wrong:
  - What is left: about 25,000 lines across app/api, pages/api, libs/payment, app/user, app/auth, app/s, app/send, app/link, app/o, libs/readestVoice, services/send and workers/, plus the Stripe, Supabase, AWS and Cloudflare dependencies. The code was switched off, not deleted.
  - What ships: API routes and workers don't, but the account and sharing pages still compile into the app. "Upload Book", premium and "Sign in" strings remain in 35 locale files.
  - What it costs: build and test time, and it hides AudioRead's own code from agents.
- Where: `src/services/sync/cloudSyncProvider.ts:100-104`; `src/utils/nav.ts:133`, `:141`; `next.config.mjs:39`.
- Fix: delete one area per commit, running lint and tests each time; then remove the dependencies, locale strings and tests. Keep app/gdrive-callback and services/sync/providers/gdrive.
- Phase 4, effort L.

**LEFT-05: Reader fonts load from storage.readest.com** (medium, confirmed, known)
- What goes wrong:
  - The Readest host: four Chinese/Japanese/Korean fonts load from Readest's storage. That tells a third party your IP and font choice, and it breaks if Readest moves the files; per the code comment, Readest's server only serves readest.com pages.
  - The other font hosts: the same file also uses Google Fonts, jsDelivr, cdnjs and onlinewebfonts, none of which PRIVACY.md lists.
  - Not traced: whether this happens for every book or only for those fonts.
- Where: `src/styles/fonts.ts:41-50`; `src/services/runtimeConfig.ts:76-77`; `src-tauri/tauri.conf.json:22-23`.
- Fix: drop those four fonts, or host them yourself (as a GitHub release) through NEXT_PUBLIC_FONT_BASE_URL. Remove the host from the CSP. List the other font hosts in PRIVACY.md, or bundle the fonts (decision 15).
- Phase 4, effort M.

**LEFT-06: WordLens packs download from cdn.readest.com** (medium, confirmed, known)
- What goes wrong: opening WordLens settings contacts Readest's server, and every gloss pack downloads from it, although all 15 packs (about 23 MB) are already in the repo. If Readest changes its server, a fresh install shows no packs.
- Where: `src/services/wordlens/glossPacks.ts:9`, `:151`, `:187`; `src/components/settings/WordLensPanel.tsx:82`; `apps/readest-app/data/wordlens/`; `scripts/sync-wordlens-r2.mjs`.
- Fix: publish the packs and their manifest as files of a fixed GitHub release and point WORDLENS_CDN_BASE there. Keep the checksum check, delete the upload script and update PRIVACY.md.
- Phase 4, effort M.

**LEFT-16: Builds depend on repositories owned by Readest** (medium, confirmed)
- What goes wrong: every release downloads six submodules from github.com/readest (foliate-js, tauri, simplecc-wasm, tauri-plugin-turso, js-mdict, tauri-plugin-webview-upgrade) and one Rust dependency (readest/localsend). If Readest deletes one, makes it private or rewrites its history, every release fails.
- Where: `.gitmodules`; `release.yml:141`, `:251`; `src-tauri/Cargo.toml:2`, `:109`.
- Fix: fork or mirror them under your GitHub account at the pinned commits, and point .gitmodules and Cargo at the copies. Keep the commits identical. Creating public forks needs your OK (decision 13).
- Phase 4, effort M.

**LEFT-02: SECURITY, CODE_OF_CONDUCT, CONTRIBUTING and PRIVACY point at Readest** (low, confirmed)
- What goes wrong: a security report that follows SECURITY.md goes to Readest's advisory form, and the file describes a cloud service AudioRead doesn't have. The code of conduct and CONTRIBUTING send people to Readest. PRIVACY.md names Readest's servers and omits the other font hosts. None of this affects the running app.
- Where: `SECURITY.md:7`, `:83`; `CODE_OF_CONDUCT.md:5`, `:67-68`; `CONTRIBUTING.md:1`, `:16`, `:40`; `PRIVACY.md:19-20`.
- Fix: point SECURITY.md at this repo and describe AudioRead as a local reader with a Drive Vault. Delete or rewrite CODE_OF_CONDUCT and CONTRIBUTING, and fix the README link. Update PRIVACY.md after LEFT-05 and LEFT-06.
- Phase 4, effort S.

**LEFT-03: readest.com is still the default API address** (low, confirmed, known)
- What goes wrong: about 27 cloud clients still default to web.readest.com or node.readest.com. Nothing reaches Readest today: authenticated calls stop with "Not authenticated" before sending, and the proxies are web-only. The Edge TTS http fallback therefore just fails. A few helpers call without authentication (`codeSignIn.ts:30`, `gift/client.ts:49`), so one stray caller would start sending requests to Readest.
- Where: `src/services/constants.ts:1000-1001`; `src/services/environment.ts:18-22`; `src/utils/fetch.ts:16-17`; `src/libs/edgeTTS.ts:448`.
- Fix: short term, point the defaults at a ".invalid" address that can never resolve. Properly, delete the clients with LEFT-04. Make the Edge TTS http branch an explicit error.
- Phase 4, effort M.

**LEFT-07 + PLAT-14: App permissions still allow unused Readest services** (low; LEFT-07 confirmed, PLAT-14 partly)
- What goes wrong: the app's permissions still allow services it never uses:
  - CSP entries for Sentry, PostHog, Supabase and Stripe, including third-party script hosts with 'unsafe-eval';
  - native web access to *.readest.com and github.com/readest/*;
  - an Alipay link opener, start-readest, the Sentry plugin and the nightly-installer command;
  - the Play Billing permission and the Sentry manifest entry;
  - the audioread://auth-callback link, which opens Readest's sign-in page;
  - the upload-sourcemaps build step.
  connect-src also allows any host, so per-host entries there restrict nothing anyway.
- Correction: keep the oauth plugin, because Google Drive's Windows sign-in uses it. sign-in-with-apple is iOS-only and inert.
- Where: `src-tauri/tauri.conf.json:11`, `:19-26`; `src-tauri/capabilities/default.json:97`, `:100`, `:162-164`, `:170`, `:178`, `:223`, `:264`; `AndroidManifest.xml:12`, `:52`, `:140`.
- Fix: remove these entries after LEFT-04, 05, 06 and 08. Then test sign-in, Drive, OPDS catalogues and update downloads on both devices. Tighten connect-src if you want to.
- Phase 4, effort M.

**LEFT-08: Sentry and PostHog compiled in but inert** (low, partly)
- What goes wrong: Sentry (crash reporting) and PostHog (usage analytics) are built in, but no keys are set, so nothing is sent, and PRIVACY.md's "no analytics, no crash reporting" holds. The risk is in the future: setting SENTRY_DSN or NEXT_PUBLIC_POSTHOG_KEY in CI would switch them on without any notice in the app. They also add build weight. The verifier did not open these files, though the finding matches the cited code.
- Where: `src-tauri/Cargo.toml:162-189`; `src-tauri/src/lib.rs:568`, `:828-829`; `src-tauri/src/sentry_config.rs:5`; `src/context/PHContext.tsx:11-12`; `src/utils/telemetry.ts:3-4`.
- Fix: remove the crates, packages, scripts and the sourcemap build step, and keep a one-line statement in PRIVACY.md.
- Phase 4, effort M.

**LEFT-09: Premium-gate machinery remains** (low, confirmed, known)
- What goes wrong: Readest's premium gates are open only because .env.tauri sets NEXT_PUBLIC_SELF_HOSTED=true. A build that misses that file would show Premium badges and "upgrade" buttons that do nothing. A stale comment still describes a premium model.
- Where: `src/utils/access.ts:192-203`; `src/utils/nav.ts:133`, `:141`; `src/components/settings/IntegrationsPanel.tsx:151-154`.
- Fix: make isSelfHosted() always return true, or delete the gates. Remove the empty sign-in and profile navigation, fix the comment, and add a test that no free-plan gate can be reached.
- Phase 4, effort S.

**LEFT-10: "Upload Book" in book menus** (low, unsure, known)
- What goes wrong: every downloaded book offers "Upload Book", because Readest Cloud no longer marks books as uploaded. With no sync provider on, it only shows a toast. With WebDAV, S3 or Drive sync on, it does upload.
- Where: `src/app/library/utils/libraryUtils.ts:1401`; `BookshelfItem.tsx:259-263`; `useBookTransferActions.ts:94-142`.
- Fix: show it only when a file-sync provider is on, and rename it "Upload to Cloud Sync".
- Phase 4, effort S.

**LEFT-12: Readest identity in Discord, user agent, Cargo and Notion** (low, unsure)
- What goes wrong: Readest's name still shows up in a few places:
  - Discord presence (off by default) would appear as Readest;
  - OPDS and Audiobookshelf requests identify as "Readest/1.0";
  - the Cargo metadata names Readest and its company;
  - Notion export writes dead web.readest.com links.
  Keep the AGPL credit in About; the licence requires it.
- Where: `src-tauri/src/discord_rpc.rs:6`; `src/services/constants.ts:264`, `:1047`; `src-tauri/Cargo.toml:2-6`, `:41-43`; `src/services/notion/NotionClient.ts:385`.
- Fix: remove Discord presence (or register an AudioRead Discord app), use the user agent "AudioRead/2", rename the Cargo fields, drop the Notion link, and translate "Based on Readest".
- Phase 4, effort S.

**LEFT-13: Readest's Stripe publishable keys in .env** (low, confirmed)
- What goes wrong: two publishable keys from Readest's Stripe account sit in `apps/readest-app/.env:10-11` and are baked into every build. Publishable keys are public by design, so this is a pointless link to a third party's payment account rather than a leak.
- Fix: delete the two lines, and the Stripe code with LEFT-04.
- Phase 4, effort S.

**LEFT-14: Play Billing permission** (low, confirmed)
- What goes wrong: the APK asks for Google Play's billing permission, a leftover from Readest's subscriptions. It has no use in AudioRead.
- Where: `AndroidManifest.xml:12`.
- Fix: remove it together with the in-app purchase plugin and libs/payment, then check the APK's permissions with aapt2 (Android's tool that lists an APK's permissions).
- Phase 4, effort S.

**LEFT-15 + PLAT-21: "What's New" never appears** (low, confirmed by both)
- What goes wrong: after each update the app fetches release-notes.json from the latest release. It is never published, so the What's New window never shows and the update dialog's changelog is empty. latest.json carries only the last commit's subject. The repo's release-notes.json is Readest's changelog, and the update window links Readest's App Store and Play Store pages.
- Where: `src/services/constants.ts:1030`; `src/helpers/updater.ts:230-246`; `src/components/UpdaterWindow.tsx:419-438`, `:629-648`; `scripts/release/make-latest-json.mjs:141`; `release.yml:522`.
- Fix: have the release write release-notes.json from the commit subjects since the previous release and attach it. Drop the store links, and delete Readest's file and store scripts. Or remove the notes window.
- Phase 4, effort S.

**LEFT-17: Packaging for platforms AudioRead doesn't build** (low, unsure)
- What goes wrong: the repo still holds Readest's store listings (fastlane, 218 files), Docker and Nix setups, Flathub metadata, the KOReader, Calibre and CrossPoint plugins, the send-to-readest browser extension, Cloudflare files and macOS menu links to readest.com. None of it ships, but it confuses searches and agents.
- Fix: delete these in one commit. Keep the iOS and macOS folders until you decide on those platforms (park list).
- Phase 4, moved from "Parked": your chosen order includes removing Readest leftovers, and the deletion has no effect on the app. Effort M.

**LEFT-18: Readest maintainers' memory files, skills, plans and scripts** (low, confirmed, known)
- What goes wrong: about 5 MB of upstream material: 806 memory files, 21 skills, 6 plans, apps/readest-app/docs/superpowers (Readest's, not the root docs/superpowers where this document lives), LESSONS.md, TODOS.md, PRODUCT.md, bench/, e2e/, the worktree scripts, the nightly harness with nightly_update.rs, and skills-lock.json. Agents search all of it.
- Fix: delete them. Keep DESIGN.md, which is the UI rulebook, and docs/{architecture, code-layout, testing, i18n, read-along-narration, safe-area-insets}.md after a quick edit.
- Phase 4, effort M.

### 5.5 AudioRead 1.x leftovers

The plan for these, with exact paths and what needs your yes, is in section 8.

| ID | Severity | Title | Phase | Effort |
|---|---|---|---|---|
| LEFT-20 + PLAT-20 | medium | The 1.5.x updater shim in the release pipeline | 1 (end) | S |
| LEFT-22 | medium | 1.x settings may hold a GitHub token or TTS key in plain text | 1 (end) | S |
| LEFT-21 + PLAT-20 | low | 1.x files stay on the phone after an in-place upgrade | 1 (end) | S |
| LEFT-23 | low | Google still lists the 1.x Drive read-only grant | 1 (end) | S |
| LEFT-24 + PLAT-20 | low | 1.x tags and releases | 1 (end) | S |
| LEFT-25 | low | Code comments point at 1.x files that no longer exist | 1 (end) | S |

The reviews placed these in Phase 4. They move to the end of Phase 1 because you asked on 2026-12-12 to remove 1.x, your chosen step 4 names Readest leftovers rather than 1.x, and the removal depends only on the phone reaching 2.x, which happens during Phase 1's phone test.

**LEFT-20 + PLAT-20: The 1.5.x updater shim in the release pipeline** (medium per the review, low-medium per the verifier; confirmed)
- What goes wrong: the pipeline is shaped so a phone still on 1.5.x can update in place to 2.x:
  - the arm64 APK must be named …arm64-release.apk, and no other APK may contain "release";
  - the version code must exceed 1.5.2's 10502;
  - the asset order is checked.
  Nothing in 2.x needs any of this. Removing it while a phone is still on 1.5.x would make that phone pick the armv7 APK and fail to install.
- Where: `release.yml:8-11`, `:229-234`, `:244`, `:403-406`, `:612-619`; `scripts/release/make-latest-json.mjs:12-14`, `:37`, `:42-60`; `scripts/release/release.test.mjs:123`, `:133-139`.
- Fix: once the phone runs 2.x, or has been freshly reinstalled, do it in one commit: rename the asset to "arm64", delete the 10502 and asset-order checks (keep the package, version and signer checks), and remove legacyUpdaterPick, assertLegacyUpdaterRule and their tests.
- Phase 1 (step 1e), effort S.

**LEFT-22: 1.x settings may hold a GitHub token or TTS key in plain text** (medium per the review, possibly low; unsure)
- What goes wrong: if you ever entered a GitHub token (for update checks) or an OpenAI-compatible TTS key in 1.x, it is still on the phone, unencrypted, in 1.x's settings file. 2.x never removes that file. Only the app can read it on an unrooted phone, but the keys stay valid until revoked.
- Where: v1.5.2 `UserPreferencesRepository.kt:345`, `:383`.
- Fix: wipe the 1.x data (LEFT-21), and revoke or rotate any such token or key.
- Phase 1 (step 1e, your action), effort S.

**LEFT-21 + PLAT-20: 1.x files stay on the phone after an in-place upgrade** (low; LEFT-21 unsure, PLAT-20's verifier confirmed the paths in v1.5.2)
- What goes wrong: 2.x installs over 1.x but never reads or deletes 1.x's data: its database, settings file, EPUB, cover and sync copies, a TTS cache of up to 200 MB, and downloaded update APKs. That can be several hundred MB. No 2.x location clashes with them. Windows has nothing, because 1.x was Android-only.
- Where: v1.5.2 `AudioReadDatabase.kt:36-39`; `UserPreferencesRepository.kt:21`; `LibraryRepository.kt:118-120`, `:514`; `TtsEngines.kt:23`; `TtsReadAloudPlayer.kt:140`; `AppUpdateManager.kt:45`; `AudioReadApp.kt:77-80`.
- Fix: see section 8.
- Phase 1 (step 1e), effort S.

**LEFT-23: Google still lists the 1.x Drive read-only grant** (low, unsure)
- What goes wrong: 1.x used its own Google client with read-only Drive access and never wrote to Drive, so there is nothing to clean in Drive. The Sync/ folders are stalign data that 2.x uses; keep them. Your Google account still lists the 1.x permission.
- Where: v1.5.2 `GoogleAuthManager.kt:33`, `:182`; `DriveApiClient.kt:95-140`.
- Fix (your action): remove the 1.x entry at myaccount.google.com/permissions, checking the client name. Delete the old Android OAuth client in Google Cloud Console once the phone runs 2.x.
- Phase 1 (step 1e), effort S.

**LEFT-24 + PLAT-20: 1.x tags and releases** (low, unsure)
- What goes wrong: the 1.x source left main's tree in commit 85e0dca. What remains:
  - 11 tags (v1.0.0 to v1.5.2);
  - the 1.x GitHub releases, whose APKs are signed with the shared key, so anyone could still install an old 1.x.
  Tag v1.5.2 (commit ac62017) is the only named pointer to the 1.x Kotlin code that the ported code refers to.
- Fix: keep tag v1.5.2; a tag is not a branch. After the phone is on 2.x, delete the other 1.x releases and tags, which needs your yes (decision 3).
- Phase 1 (step 1e), effort S.

**LEFT-25: Code comments point at 1.x files that no longer exist** (low, unsure)
- What goes wrong: comments in the sound and Drive code say "ported from AudioRead 1.x" and point at a VoiceEqConfig.kt path that doesn't exist at HEAD. The keystore comment in build.gradle.kts:75-77 is accurate; keep it.
- Where: `src/services/soundFx/settings.ts:59`; `chainParams.ts:47`; the headers of `src/services/driveLibrary/{driveApi,metadata,scanner,mp4,types}.ts`.
- Fix: rewrite the pointer as `git show v1.5.2:app/src/main/java/com/audioread/app/playback/VoiceEqConfig.kt`.
- Phase 1 (step 1e), effort S.

### 5.6 Not settled by the reviews

These are checks for the device tests or later. None of them is a finding yet.

**Sign-in and Drive**
- On Windows, the sign-in return check relies on the plugin adding a trailing slash (`oauthLoopback.ts:148`).
- Large or shared-drive files might redirect, and the media proxy doesn't follow redirects.
- "Remove from device only" on a Drive book deletes its EPUB copies and their notes but keeps the book (`page.tsx:1294-1296`). This is another notes-loss path, to fold into the VAULT-03 and UI-07 work.
- The first open of a 50+ track MP3 edition probes each track's length one after another.
- Covers are fetched without a token first, which wastes one request.
- Members sign in through two browser trips. Google shows the Drive consent text in the account's language, which may not match the app's.

**Playback and narration**
- Does Android pause a Drive audiobook on focus loss (AUDIO-06)? The phone test will tell.
- Can the audio engine start outside a tap on Tauri?
- Are MP3 duration estimates accurate enough for multi-file editions?
- Can a .gnp file name an audio file that differs from the edition?
- Does DeviceMotion work with the screen off (FEAT-09)?
- Do Bluetooth unplug and calls behave correctly after a Web Audio move?

**Platform**
- The second Windows-only Rust test failure (PLAT-08).
- Android share-intent file paths (MainActivity.kt) might let another app make AudioRead import its private files. This is upstream behaviour, not traced.
- Do the CJK font links load for every book (LEFT-05)?
- Could an Android backup restore 1.x leftovers?
- Edge TTS uses a built-in browser-extension token (a terms-of-service question).
- GoogleAccountDialog and the edition picker use 32 px buttons.

## 6. UI improvements

This document reads your Phase 2 rule ("without affecting the UI of the native Readest Player") as covering the /player page, the reader's narration sheet and the mini player; tell us if you meant less or more. Items that change those start with **Needs your OK**. The library, Settings and AudioRead's own dialogs (the edition picker, the Google account dialog) are outside that rule.

These UI items have their full entry elsewhere:
- UI-01 with VAULT-01;
- UI-02 with VAULT-05;
- UI-10 with AUDIO-10;
- UI-12 with AUDIO-03 (its voice-list part needs your OK);
- UI-06 with FEAT-03;
- UI-16 with FEAT-01;
- UI-18 with FEAT-06.

| ID | Severity | Title | Phase | Effort |
|---|---|---|---|---|
| UI-07 | medium | Deleting a Drive book hides it forever | 1 | M |
| UI-09 | medium | The Sound panel would show controls that do nothing on some playback paths (known) | 2 | S |
| UI-04 + FEAT-04 | medium | Vault books look like plain ebooks on the shelf | 5 | S-M |
| UI-05 | medium | Every Vault book opens through the edition picker | 5 | S |
| UI-08 | low | File-book actions that fail on Vault books | 1 | S |
| UI-13 | low | Scan progress invisible in the library | 1 | S |
| UI-15 | low | Player loading screen has no Back or message | 1 | S |
| UI-11 | low | Sound panel spec gaps (known) | 2 | S |
| UI-14 | low | Drive toasts stay English | 4 | S |
| UI-17 | low | The picker hides read-along; download errors give no reason | 5 | S |
| UI-19 | low | Player touch targets under 44 px | Player UI makeover | S |

**UI-07: Deleting a Drive book hides it forever** (medium, confirmed)
- What goes wrong: a downloaded Vault EPUB has no "Remove download", so the natural way to free space is Delete. Delete removes the copies, with their notes, and marks the book deleted. Later scans never bring it back (Vault rule R11), so the only remedy is removing the whole Drive library. The delete dialog doesn't warn about any of this.
- Where: `src/services/driveLibrary/library.ts:110-111`; `src/app/library/page.tsx:1294-1301`; `libraryUtils.ts:283-284`.
- Fix:
  - Add "Remove offline copy" (in the picker row and the context menu) that removes only the copy.
  - For Delete on a Drive book, say "Hide from library".
  - Add a "Hidden Vault books" list in Settings > Google Drive that brings books back.
- Phase 1 (step 1a, with VAULT-03, because both decide what "remove" means for Drive data), effort M.

**UI-09: The Sound panel would show controls that do nothing on some playback paths** (medium, confirmed, known)
- What goes wrong: as specified, the panel shows live EQ, boost and leveler controls even where effects don't apply: Android narration and offline audiobooks (which use ExoPlayer), and streams that aren't CORS-safe. There is no note, so you'd conclude the feature is broken.
- Where: SPEC-sound-ui.md:67-68, :84-86, :93; `MediaOverlayClient.ts:209`; `openAudiobook.ts:203`; `mediaFx.ts:162`.
- Fix: have the engine report whether effects are attached to the current playback. When they aren't, show "Sound effects don't apply to this playback yet" and disable the effect controls; auto-rewind stays available.
- Phase 2, effort S.

**UI-04 + FEAT-04: Vault books look like plain ebooks on the shelf** (medium, confirmed by both)
- What goes wrong: a Vault book with an audiobook, read-along narration or an offline copy looks like a plain local EPUB. It gets no headphones badge, no Offline badge and no time-left label, and the library's Audiobook and Media-type filters never match Vault books. Audio progress shows as a percentage.
- Where: `src/app/library/components/BookItem.tsx:110-125`, `:248`, `:307-324`; `src/utils/audiobook.ts:13-19`; `src/services/bookshelves/fields.ts:32`, `:146-160`; `src/services/driveLibrary/library.ts:117-135`, `:397-403`.
- Fix:
  - During the scan, save small flags on the book: has audio, has synced narration, has an offline copy, the narrators and the total length.
  - Show the existing headphones and offline icons.
  - Teach the filters about Vault audio.
  - Show time left when the last edition used was audio.
- Phase 5, moved from the UI review's Phase 1: nothing is broken, and your chosen order puts library extras last. Effort S-M.

**UI-05: Every Vault book opens through the edition picker** (medium, confirmed)
- What goes wrong: tapping a Vault book always opens "Choose an Edition", waits for it to load, and needs a second tap, even for a book with one edition or with a Continue choice. You switch between reading and listening many times a day. This was a deliberate Phase 1 design.
- Where: `src/app/library/hooks/useOpenBook.ts:38-43`; `DriveEditionPicker.tsx:103-121`, `:250`, `:306-325`.
- Fix: open the book directly when it has one edition, or when the last edition used still exists. Put "Choose edition…" in the context menu and on long-press. Also add "Switch edition" to the reader and player menus; **Needs your OK** for the player-menu part.
- Phase 5, effort S.

**UI-08: File-book actions that fail on Vault books** (low, confirmed)
- What goes wrong: a Vault book's menu offers actions that don't fit it:
  - "Send to Nearby Device", with no file to send. It appears because LocalSend is on by default (PLAT-11); the review called LocalSend opt-in, which is wrong.
  - "Show in Explorer", which opens a folder holding only the cover.
  - Book details show the format "GDRIVE".
  - Title and author edits are overwritten by the next scan.
- Where: `libraryUtils.ts:1396`, `:1404`; `BookshelfItem.tsx:240-245`, `:300-302`; `BookDetailView.tsx:333`; `library.ts:117-144`.
- Fix: hide those two actions for Vault books, show "Google Drive" as the format, and either lock title and author for Vault books or keep edits in an override the scan respects.
- Phase 1 (step 1d), effort S.

**UI-13: Scan progress invisible in the library** (low, confirmed)
- What goes wrong: Import > Google Drive starts a full scan. The "Scanning Google Drive…" toast disappears after 4 seconds and the library shows nothing more, although a big Vault takes longer. The live folder count appears only in Settings.
- Where: `src/components/settings/integrations/driveLibraryActions.ts:38-39`, `:93`; `GoogleDriveForm.tsx:201-202`.
- Fix: show a slim banner in the library while scanning ("Scanning Google Drive… 42 folders", with Cancel), as DESIGN.md's Banner rule says, and drop the timed toast.
- Phase 1 (step 1d), effort S.

**UI-15: Player loading screen has no Back or message** (low, confirmed)
- **Needs your OK.**
- What goes wrong: while a Drive audiobook opens, the player shows only a centred spinner. On Windows the main window has no frame, so there is no Back, close or drag until it finishes or fails. With no timeout (AUDIO-02), it can last forever.
- Where: `src/app/player/page.tsx:450-452`; `PlayerHeader.tsx:8`, `:24`, `:47`; `src-tauri/src/lib.rs:1021-1026`; `openDriveAudiobook.ts:206-207`.
- Fix: show the player header (title, Back, window buttons) above the spinner, and after about 5 seconds add "Connecting to Google Drive…".
- Phase 1 (step 1d), effort S.

**UI-11: Sound panel spec gaps** (low, partly, known)
- What goes wrong:
  - The spec points at an old worktree path on C:.
  - The sliders have no spoken values, so a screen reader says "7" instead of "+3.5 dB".
  - The chosen icon, MdGraphicEq, already means "Now playing" in the player.
  - There is no master switch to compare the sound before and after.
  The spec already requires 44 px targets and scrolling inside the sheet.
- Where: SPEC-sound-ui.md:3, :42-55; `PlayerView.tsx:392`, `:432-435`.
- Fix: fix the path, add spoken slider values, and pick another icon (MdTune or PiSlidersHorizontal). **Needs your OK**, because it goes beyond your panel list: collapsible Volume, EQ and Playback sections, and an "Effects on" master switch.
- Phase 2, effort S.

**UI-14: Drive toasts stay English** (low, confirmed)
- What goes wrong: the Drive player helpers use a stand-in translator that returns the English text, and the toast shows it as given, so these messages stay English in every language. It is an inherited Readest pattern.
- Where: `openDriveAudiobook.ts:23`, `:65-67`; `src/utils/misc.ts:105-107`; `src/components/Toast.tsx:106-107`.
- Fix: translate when the toast is shown, or pass a translator in.
- Phase 4, effort S.

**UI-17: The picker hides read-along; download errors give no reason** (low, confirmed)
- What goes wrong: the picker doesn't say which audiobook highlights along with the EPUB, or which EPUB has narration. Download errors give no reason (offline, signed out, storage full), and "Tap" is the wrong word on Windows.
- Where: `DriveEditionPicker.tsx:42-54`, `:224`, `:267`.
- Fix: add a "Read-along" badge on synced audio rows and a "With narration" hint on EPUB rows. Give short error reasons, with signed-out leading to Reconnect. Say "Try again".
- Phase 5, effort S.

**UI-19: Player touch targets under 44 px** (low, partly)
- **Needs your OK.**
- What goes wrong: the player's Back button is 36 px and the sleep-timer rows are about 40 px, below DESIGN.md's 44 px rule on mobile for taps that leave the screen.
- Where: `PlayerHeader.tsx:38`; `PlayerView.tsx:405`; `DESIGN.md:787-789`.
- Fix: add the existing touch-target class, which enlarges the tap area without changing the look, and use taller rows on mobile.
- Moved to the Player UI makeover (section 9) by your answer of 2026-12-13, effort S.

## 7. New features

**Ranking:** value high means daily use, medium means weekly, low means nice to have.

FEAT-12 (chapter-by-chapter narration, high value) has its full entry with AUDIO-14 in Phase 2. FEAT-04 (shelf badges) has its full entry with UI-04.

| ID | Value | Title | Phase | Effort | 1.x had it |
|---|---|---|---|---|---|
| FEAT-02 | high | Remember playback speed | 5 | S | yes |
| FEAT-01 + UI-16 + VAULT-20 | high | Download Vault audiobooks for offline listening | 5 | L | no |
| FEAT-03 + UI-06 + AUDIO-19 | medium | Carry your place between reading and listening | 5 | M-L | no |
| FEAT-05 | medium | Mark audiobooks finished; next in series | 5 | S | no |
| FEAT-08 | medium | Custom skip sizes | 5 | S-M | yes |
| FEAT-07 | medium | Undo jump (seek history) | 5 | S | yes |
| FEAT-09 | medium | Sleep timer fade-out and shake to extend | 5 | M-L | yes |
| FEAT-10 | medium | Count audiobook listening in statistics | 5 | M | no |
| FEAT-14 | medium | Local M4B/MP3 audiobook library | 5 (park candidate) | L | yes |
| FEAT-06 + UI-18 | low | Audio bookmarks and "open in reader here" | 5 | M | no |
| AUDIO-20 | low | Sentence skip-back and read-along text in /player | 5 | M | no |
| FEAT-11 | low | Narrate multi-file editions | 2 (chapter part) / park | M-L | partly |
| FEAT-15 | low | Per-book sound settings | 5 | S | no |
| FEAT-16 | low | Player keyboard shortcuts on Windows | 5 | S | no |
| FEAT-18 | low | Time left at the current speed | 5 | S | yes |
| FEAT-13 | low | Android Auto with Vault books | Parked | L | no |
| FEAT-17 | low | Waveform and cover-colour player | Player UI makeover | M | yes |
| FEAT-19 | high | Faster rescans with Drive's changes list | 1 | M | no |
| FEAT-20 | low | Daily reading/listening goal | 5 | S-M | no |
| FEAT-21 | low | Align books on the laptop (the automatic runner was dropped on 2026-12-18) | 1 (added 2026-12-17; the script's changes only, laptop, no app code) | S-M | no |

**FEAT-02: Remember playback speed** (high value, confirmed; 1.x had this)
- What's missing: the speed you pick in /player is never saved. Every Vault audiobook opens at 1.0x, and different narrators can't keep different speeds.
- Where: `src/services/audiobook/AudiobookController.ts:181-183`, `:251-253`; `src/app/player/components/PlayerView.tsx:204-206`; `player/page.tsx:385-387` (carries over only between episodes).
- Fix: save the speed for each audio edition in the Drive book state (state.ts), with a global default. Apply it right after the audio loads, and save it when you change it.
- Depends on: nothing. Phase 5, effort S.

**FEAT-01 + UI-16 + VAULT-20: Download Vault audiobooks for offline listening** (high value, confirmed by all three)
- What's missing:
  - Vault EPUBs can be kept offline, but audio editions and Drive narration only stream. On a flight, in a tunnel, on metered data or with a dead token, a Vault audiobook won't play, and the picker gives no warning.
  - There is no list of downloaded Drive copies.
  - There is no way to bring back a removed Drive book.
- Where: `src/services/driveLibrary/editions.ts:24-41`; `DriveEditionPicker.tsx:227`, `:331-339`; `openDriveAudiobook.ts:6-8`, `:207-213`; `TTSController.ts:774-776`.
- Fix:
  - Add "Download for offline" per audio edition, in the picker and the context menu. Save the tracks to Books/<book>/audio/ with progress, resume and a Wi-Fi-only option, and play local files first.
  - Show an Offline badge on the edition and on the shelf.
  - Add a Drive "Downloads" page listing copies and audio with sizes, delete buttons and "Show removed Drive books".
  - Show sizes in the Cache manager.
  - Reusing the Audiobookshelf offline store needs care, because on Android it uses the native player path.
- Depends on: the AUDIO-13 decision, VAULT-01 (clear sign-in errors), UI-07 (the hidden-books list), and AUDIO-15 for offline narration. Phase 5, effort L.

**FEAT-03 + UI-06 + AUDIO-19: Carry your place between reading and listening** (medium value; FEAT-03 partly, UI-06 and AUDIO-19 confirmed)
- What's missing: read chapter 12 in the EPUB, then open the audiobook in /player, and it resumes where that audio last stopped, perhaps chapter 3. The reverse happens too. Each edition keeps its own position. Synced editions already have the sentence-to-time map. Reader narration of a synced copy already moves the EPUB position, so the gap is mainly between /player and the EPUB.
- Where: `src/services/driveLibrary/state.ts:20-37`; `openDriveAudiobook.ts:132-136`, `:318`; `src/services/stalign/types.ts:111-118`; drive-progress-sync-design.md ("Positions never cross editions").
- Fix: when the other mode is newer, offer "Continue where you listened (Ch 7, 1:12)" or "…where you read" as a Continue row in the picker. Map between time and sentence through the timeline for synced editions, and use chapter plus fraction otherwise.
- Depends on: AUDIO-14 for chapter maps; optionally on Phase 3's position files.
- Phase 5, moved from UI-06's suggested Phase 3: Phase 3 is the device-to-device sync you chose, and this handoff is a separate feature that can reuse its files. Effort M-L.

**FEAT-05: Mark audiobooks finished; next in series** (medium value, confirmed)
- What's missing: when a Vault audiobook ends, the shelf still says Reading, so the Finished filter never lists it. Playback stops, although the next book in the series is known.
- Where: `openDriveAudiobook.ts:157-178`, `:329-332`; `library.ts` around 385-405; `AudiobookController.ts:390-404`.
- Fix: set Finished, with a finished date, at the end, and reset it if you move back. Add a setting to auto-start the next book in the series; **Needs your OK** if it shows a prompt in the player.
- Depends on: nothing. Phase 5, effort S.

**FEAT-08: Custom skip sizes** (medium value, confirmed, known; 1.x had this)
- What's missing: skips are fixed at 15 seconds back and 30 forward, on the lock screen too. 1.x let you choose from 5 to 60 seconds.
- Where: `src/services/playback/playbackSource.ts:42-43`; `AudiobookController.ts:235`, `:245`; `TTSController.ts:2466`, `:2504`; `PlayerView.tsx:15`, `:304`, `:321`.
- Fix: add skip-back and skip-forward settings and read them in the players. **Needs your OK:** the player's skip icons and labels change.
- Depends on: nothing. Phase 5, effort S-M.

**FEAT-07: Undo jump (seek history)** (medium value, confirmed, known; 1.x had this)
- What's missing: a mis-tap on the scrubber or a chapter skip loses your place with no way back. 1.x kept the last 15 jumps.
- Where: 1.x SeekHistoryTracker.kt (v1.5.2); in 2.x, JumpReturn.tsx:10 exists in the reader only.
- Fix: keep a small jump history in the audiobook controller (before a scrub, a chapter jump, or any skip over 3 seconds). **Needs your OK:** a "Go back" chip and a history list appear in the player.
- Depends on: nothing. Phase 5, effort S.

**FEAT-09: Sleep timer fade-out and shake to extend** (medium value, confirmed, known; 1.x had this)
- What's missing: the sleep timer stops abruptly mid-sentence and can't be extended without unlocking the phone. 1.x faded out over the last 45 seconds and added 10 minutes on a gentle shake.
- Where: `src/services/tts/TTSSessionManager.ts:279-285`; 1.x ShakeSleepDetector.kt and SettingsScreen.kt:548.
- Fix: lower the volume over the last 30-45 seconds, then stop. During the fade, accept a shake or a "+10 min" button in the notification. Put the settings in the Sound panel. Shake detection with the screen off is doubtful inside the WebView and may need native code. Until the Sound engine is wired, the fade works only on HTML-audio paths, not on ExoPlayer.
- Depends on: Phase 2 (the volume control) and AUDIO-13. Phase 5, effort M-L.

**FEAT-10: Count audiobook listening in statistics** (medium value, confirmed)
- What's missing: listening in /player adds nothing to statistics, streaks or per-book time. TTS and narration do count.
- Where: `src/services/tts/TTSSessionManager.ts:347-350`.
- Fix: add a small recorder for audiobook sessions, or a listening table that the statistics view merges in. Count either real time or playback time, as a setting.
- Depends on: nothing. Phase 5, effort M.

**FEAT-14: Local M4B/MP3 audiobook library** (medium per the review, generous per the verifier; confirmed, known; 1.x had this)
- What's missing: audiobooks outside the Vault (a bought M4B, a folder of MP3s) can only be attached to an EPUB, not added as their own library item. 1.x scanned local folders for both.
- Where: `src/hooks/useFileSelector.ts:241-244`; `AudiobookPairingDialog.tsx`; 1.x LocalLibraryScanner.kt.
- Fix: add an audiobook import (a file or a watched folder) that creates a book with chapters from mp4.ts or chapterTxt.ts, uses the picker's edition model, and opens in /player or in the reader.
- Depends on: nothing. Phase 5, or park, because your audiobooks live in the Vault. Effort L.

**FEAT-06 + UI-18: Audio bookmarks and "open in reader here"** (low value; FEAT-06 partly, UI-18 confirmed)
- **Needs your OK:** this changes the native player.
- What's missing: in /player you can't drop a bookmark with a note, or jump to the matching page in the EPUB. 1.x had a bookmark table but never shipped bookmarks in its UI, so this is new, not a regression.
- Where: `PlayerView.tsx:330-386`; nothing named "bookmark" exists in app/player, services/audiobook or services/driveLibrary.
- Fix: a Bookmark action that saves the edition, time, chapter and an optional note into the Drive book state, so Phase 3 sync carries it. Add a list with tap-to-jump, export with your notes, and "Open in reader here" for synced editions. Place both in one "More" tile or in the Sound sheet's overflow.
- Depends on: Phase 3 (sync) and FEAT-03 ("open in reader here"). Phase 5, effort M.

**AUDIO-20: Sentence skip-back and read-along text in /player** (low value, confirmed)
- **Needs your OK:** this changes the native player.
- What's missing: /player ignores a synced edition's sync data. Skip back is a fixed step, and you can't see the sentence being read.
- Where: `AudiobookController.ts:243-246`; `narration.ts:203` (loadDriveSync is called only by the reader).
- Fix: load the sync data for synced single-file editions in /player. Add "back one sentence", feed it to auto-rewind, and show the current sentence.
- Depends on: AUDIO-11 and AUDIO-15. Phase 5, effort M.

**FEAT-11: Narrate multi-file editions** (low value, partly; 1.x's code supported it, but nothing shows it was ever used)
- What's missing: a Vault book whose audiobook is a folder of MP3s plays in /player but can't narrate the EPUB. This is mostly a sub-case of AUDIO-14/FEAT-12 plus aligner support, because today's aligner writes only single-file sync data.
- Where: `narration.ts:64`, `:74`; `src/services/stalign/types.ts:14`. MultiTrackNarrationClock.ts already exists.
- Fix: let narration include multi-file editions through the track-list path. Extend the timeline with a track number per clip once the aligner can produce one.
- Depends on: AUDIO-14. The chapter-level part ships with AUDIO-14 in Phase 2; synced multi-file is a park candidate. Effort M-L.

**FEAT-15: Per-book sound settings** (low value, confirmed, known)
- What's missing: one narrator may need Voice Clarity and a boost, another none. With only global settings, you re-pick whenever the book changes.
- Where: `src/types/settings.ts:724`.
- Fix: add "Use for this book", which stores an override with the book, plus a way to clear it.
- Depends on: Phase 2 (the Sound panel). Phase 5, effort S.

**FEAT-16: Player keyboard shortcuts on Windows** (low value, confirmed)
- What's missing: /player reacts only to Escape and the media keys.
- Where: `src/app/player/page.tsx:341`; `useBookShortcuts.ts:587`.
- Fix: register space, the arrow keys, up/down for speed and N/P for chapters through the existing shortcut store, and list them in the shortcuts help. Nothing visible changes.
- Depends on: nothing. Phase 5, effort S.

**FEAT-18: Time left at the current speed** (low value, confirmed; 1.x had this)
- **Needs your OK:** the native player's scrubber label changes.
- What's missing: at 1.5x, a "6 h left" label really takes 4 hours.
- Where: `src/app/reader/components/tts/TTSScrubber.tsx:88-90`; `BookItem.tsx:110-125`.
- Fix: add a setting that divides the time left by the speed, and say "at 1.5x" for screen readers.
- Depends on: UI-04 for the shelf label on Vault books. Phase 5, effort S.

**FEAT-13: Android Auto with Vault books** (low value, confirmed, known)
- What's missing: Android Auto shows only 10 recent local books and excludes every Vault book.
- Where: `src/components/CarMediaLibraryBridge.tsx:25`, `:57-58`.
- Fix: publish Vault audio editions to the car's browse list, play them through /player's Drive path, raise the cap, and test with Google's Desktop Head Unit.
- Parked by your answer of 2026-12-13, effort L.

**FEAT-17: Waveform and cover-colour player** (low value, confirmed, known; 1.x had this)
- **Needs your OK:** this changes the native player.
- What's missing: a live waveform and a background tinted from the cover. It is polish only.
- Fix: draw the waveform from the effects chain's output, and tint from the cover's main colour. Switch both off for e-ink and reduced motion.
- Depends on: Phase 2. Moved to the Player UI makeover (section 9) by your answer of 2026-12-13, effort M.

**FEAT-19: Faster rescans with Drive's changes list** (high value, raised from low by your answer of 2026-12-13; confirmed, known)
- What's missing: every rescan walks the whole Vault.
- Where: `src/services/driveLibrary/driveApi.ts:122-139`.
- Fix (first idea): store Drive's changes token, apply only what changed, and do a full scan when the token is rejected. The plan does it more simply: see "How the plan does it" below.
- In Phase 1 by your answer of 2026-12-13 ("Drive changes list: this is important"), next to OWNER-1, so the scan on every start costs little. Effort M.
- How the plan does it (Task 3.6): before each automatic scan, the app asks Drive whether anything in the Vault changed. If nothing did, it skips the scan. If anything in the Vault changed, the full scan runs, as now, so the full scan stays the only code that changes your shelf. A full scan still runs at least once a day, and whenever you press Rescan. A member's device, and any device when the Vault is in a shared drive, still scans at every start, unless the member test in the plan (Task 3.6, Step 1) passes.

**FEAT-20: Daily reading/listening goal** (low value, partly)
- What's missing: streaks already exist (`src/services/statistics/readingStats.ts` getStreaks; `ReadingStatsDialog.tsx:325-328`). Only a minutes-per-day goal is missing.
- Depends on: FEAT-10. In Phase 5 by your answer of 2026-12-13, effort S-M.

**FEAT-21: Align books on the laptop** (low value, partly; the automatic runner was dropped on 2026-12-18)
- What's missing: read-along exists only for books you aligned on the laptop. `apps/readest-app/docs/read-along-narration.md` already explains the Storyteller process. Aligning (forced alignment) is easier than speech recognition: the text is known, so the tool only finds where each sentence sits in the audio. The research estimates 20-60 minutes per 12-hour book on the laptop, not yet measured.
- Cheap part: a "Not synced – how to add" hint in the narrator list. It is optional app code, so it needs your OK.
- Decided on 2026-12-14: you chose automatic aligning on the laptop, timing one book first. No code goes into the app for it. The steps, from the aligner research (outside the repo):
  1. Time one 10-15 hour book with your usual command, once on the laptop's GPU and once on its CPU, and note memory use and heat.
  2. A scheduled task on the laptop finds Vault books without `Sync/` files, aligns them overnight at low priority, and saves the results into the Vault.
  3. An "Align this book" button on Windows stays possible later, if you want one.
- To confirm first, from the research: the exact stalign command you use, whether Google Drive for desktop syncs the Vault folder on the laptop, and whether the laptop can stay on overnight.
- Effort S-M, on the laptop.
- **Decided on 2026-12-17:** you answered "include this in phase one". The timing run showed that a book takes about 14 minutes (the median of your own runs), and your script `D:\align-library.mjs` already aligns, checks and saves. So Phase 1 adds a nightly wrapper, Batch A of the Phase 1 plan:
  - it runs from 01:00 to 06:45 over a new queue folder, `D:\Audiobooks\@ToAlign`, and the Vault;
  - the script skips a folder whose EPUBs and audiobooks don't all name the same book, and reports it as needing sorting;
  - this is step 2 above. Nothing goes into the app, and nothing publishes a release.
  The design is `D:\@Projects\AudioRead-notes\vault-aligner-design-2026-12-17.md`, outside the repo.
- **Dropped on 2026-12-18:** told what the nightly wrapper would do, you answered "dont run it, i like doing it by hand after i edit audiobook and epubs", then "Drop it". So nothing aligns on its own:
  - your script's new version, 3.1, stays (now 3.3, with the review's fixes). It skips a folder that mixes books, cleans up after a stopped run, and writes `<Vault>` in its log in place of the Vault's real path;
  - you run it by hand after editing a book, for example by dragging the book's folder onto `Align sync files.cmd`. At your request, the script and everything it writes moved into its own folder, `D:\@Projects\align-library\`, on 2026-12-18 (version 3.3; its guide is the folder's `README.md`). The exception is each book's `Sync` folder, which stays in the book folder because the app reads it there;
  - the nightly wrapper, its morning note, the `@ToAlign` queue folder and the scheduled tasks are dropped, and step 2 above with them.

## 8. Removing AudioRead 1.x

**Already done**
- The 1.x Kotlin source left main's tree in commit 85e0dca.
- local.properties (Android Studio's SDK path file from 1.x) is in the Recycle Bin (2026-12-12).
- The empty .kotlin folder and the four stale .git/info/exclude lines (/app/, /.gradle/, /.kotlin/, /local.properties) are gone (checked 2026-12-12).

**In the repo**
- The release shim for the 1.5.x updater (LEFT-20).
- Stale comments (LEFT-25).
- The 1.x commits stay in main's history either way. Rewriting main to drop them would need a force-push and is not recommended.

**On GitHub** (LEFT-24; needs your yes, because it is public and can't be undone)
- 11 tags, v1.0.0 to v1.5.2.
- The 9 1.x releases (v1.0.0, v1.0.1, v1.0.2, v1.1.0, v1.2.0, v1.3.0, v1.4.0, v1.5.1, v1.5.2), per gh release list on 2026-12-12. Tags v1.4.1 and v1.5.0 have no release. The brief's count of 10 could not be matched.
- Recommendation:
  - delete all the 1.x releases and their APKs, so nobody installs an old 1.x signed with your key;
  - delete the tags v1.0.0 to v1.5.1;
  - keep tag v1.5.2 (commit ac62017) as the pointer to the 1.x code;
  - do this after the phone runs 2.x.

**In Google (your actions)**
- Delete the old Android-type OAuth client used by 1.5.2 in Google Cloud Console once the phone runs 2.x.
- Remove the 1.x entry at myaccount.google.com/permissions (LEFT-23).
- Nothing in Drive needs cleaning: 1.x only read Drive. Keep the Sync/ folders, which 2.x uses.

**Keep, don't remove**
- The release keystore (personal-audioread.jks, two copies in your user folder) and its passwords. AudioRead 2 signs with it because it keeps the package id com.audioread.app. Back both up offline (PLAT-02).
- Tag v1.5.2.

**Secrets you may have typed into 1.x** (LEFT-22): revoke or rotate any GitHub token or TTS key you ever entered there.

**On the phone** (LEFT-21). 1.x's files are inside the app's private storage, /data/user/0/com.audioread.app/:

| 1.x item | Path |
|---|---|
| Library database (books, highlights, bookmarks, vocabulary) | databases/audioread.db, audioread.db-wal, audioread.db-shm, audioread.db-journal |
| Settings (may hold a token or key, LEFT-22) | files/datastore/audioread_prefs.preferences_pb |
| Downloaded EPUBs, covers, Drive sync files | files/epubs/, files/covers/, files/sync/ |
| Edge voice list | files/tts/ |
| TTS audio cache (up to 200 MB) | cache/tts/ |
| Downloaded update APKs | cache/updates/ |
| Image cache (Coil's default location; unsure) | cache/image_cache/ |

2.x uses these locations, which must never be touched: files/AudioRead/, files/localsend/, cache/tts-cache/, cache/cover-thumbnails/, cache/browser-downloads/, cache/tts_cover_*.png, and shared_prefs/readest_*.

**What to do depends on the phone's version (decision 4)**

- **Phone on 1.5.2:**
  1. Write down anything you want from 1.x: 2.x can't read 1.x's highlights or vocabulary.
  2. Uninstall AudioRead 1.x.
  3. Install the 2.x arm64 APK fresh from the latest release. The same package id and key make that fine.
  This removes every item above, plus 1.x's folder permissions, with no code. Afterwards nothing needs the 1.5.x shim.
- **Phone on 2.0.x:** don't use "Clear storage". It deletes 2.x's data too: Drive copies with notes, positions and settings. Unless that data is disposable, ship the one-time cleanup below instead.
- **Either way:** if "AudioRead Test" (com.audioread.app.test) is on the phone, uninstall it, as you asked on 2026-12-12.

**The safe code change** (Phase 1, step 1e; only if the phone already ran 2.x over 1.x)
- Add a one-time Kotlin routine in tauri-plugin-native-bridge (or MainActivity.onCreate).
- It runs once, guarded by a marker (a SharedPreferences flag or a marker file), and only if databases/audioread.db or files/datastore/audioread_prefs.preferences_pb exists.
- It deletes only the exact names in the table above: no wildcards and no prefix matching. That way cache/tts never matches cache/tts-cache.
- It runs off the main thread and logs what it removed.
- A unit test builds a temporary folder holding both 1.x and 2.x names and checks that every 2.x name survives.
- 1.x's folder permissions disappear only with an uninstall; they are harmless.

**Then, in the repo** (step 1e, after the phone is on 2.x)
- Remove the shim (LEFT-20).
- Optionally drop the extra APKs (PLAT-19).
- Fix the comment pointers (LEFT-25).

## 9. The phases

### Phase 1: Stabilize

**Goal:** the merged code works on both devices. No code path deletes your data without asking. An expired sign-in recovers with one tap. A bad release can't strand the phone. 1.x is gone.

The reviews suggested other phases for a few items; the changes are explained in their entries:
- moved into Phase 1: PLAT-23, PLAT-19, and the 1.x items;
- moved out of Phase 1: UI-04 to Phase 5, and PLAT-09 to Phase 4;
- added on 2026-12-13 from your reports and answers: OWNER-1, VAULT-19 and FEAT-19 (library freshness), and OWNER-2 (the delay when narration resumes after a pause);
- added on 2026-12-17 at your word, "include this in phase one": FEAT-21, the overnight aligner on the laptop. It needs no app code and publishes no release. On 2026-12-18 you dropped its night runner ("Drop it"), so Phase 1 keeps only your script's changes, version 3.1, which you run by hand.

**Your actions now, before any code**
1. Don't press Disconnect.
2. Back up the updater key and the keystore with their passwords, and set ANDROID_CERT_SHA256 (PLAT-02).
3. If you're unsure what VAULT_ALLOWLIST holds, set it again with your address and each member's before installing v2.0.4 (VAULT-M1, PLAT-03). Check that the repository variables AUDIOREAD_GDRIVE_CLIENT_ID and DEFAULT_VAULT_FOLDER_ID exist (VAULT-17).
4. Publish the Google OAuth app (Testing to In production). Unverified apps show a warning screen at sign-in, and restricted Drive access is capped at 100 users. Reconnect once step 1a ships.
5. Check that the Vault folder is shared only with named accounts (PLAT-16).
6. Tell us the phone's AudioRead version, and whether AudioRead Test is installed.

**Step 1a: data safety and sign-in recovery** (the first release)
- VAULT-03
- VAULT-M1
- UI-07
- VAULT-01 + UI-01
- VAULT-02
- VAULT-10
- VAULT-14
- VAULT-16
- VAULT-06

**Library freshness** (added on 2026-12-13; it ships after step 1a)
- OWNER-1
- VAULT-19
- FEAT-19 (you OK'd it on 2026-12-19)
- OWNER-2, part 1: a timing log that helps find the cause (dropped on 2026-12-20: there is no lag)

**Step 1b: repo and release safety**
- LEFT-01 + PLAT-24
- PLAT-23
- VAULT-17 + PLAT-04
- PLAT-06
- PLAT-07
- PLAT-05 (only if you approve the release change, decision 6)
- PLAT-01
- PLAT-12

**Step 1c: narration and playback on the phone**
- VAULT-15
- VAULT-05 + UI-02
- AUDIO-01
- AUDIO-02
- AUDIO-03 + UI-12
- AUDIO-04
- AUDIO-05
- AUDIO-06
- AUDIO-12
- OWNER-2, part 2: the fix that your timings and the log confirm (dropped on 2026-12-20: there is no lag)

**Device test, on Windows and the phone**
- Google sign-in (a Custom Tab on Android).
- Scan the Vault.
- Download an EPUB and reopen it offline.
- Stream an audiobook in /player.
- Narrate a synced Drive copy in the reader.
- If the OWNER-2 fix changed code: on Windows, with the speakers or headphones where the wait showed, pause that narration for 2 minutes, then press play. Time the wait to the first word with a phone stopwatch, and time a 5-second pause the same way. It passes if the 2-minute wait is within half a second of the 5-second one, or under the limit you set when you OK the fix.
- With the screen off: pause, then resume from the headset and the lock screen.
- Revoke access at myaccount.google.com/permissions, then recover with Reconnect, with nothing lost.
- Update from the previous release, on both the Windows updater and the Android updater.

**Step 1d: clearer messages and smaller Drive fixes.** These can move to Phase 4 if Phase 1 runs long.
- VAULT-08
- VAULT-18
- VAULT-04
- VAULT-09
- VAULT-11
- VAULT-12
- VAULT-13
- UI-08
- UI-13
- UI-15 (if you OK it)
- PLAT-10

**Step 1e: remove AudioRead 1.x** (once the phone runs 2.x)
- LEFT-21 + PLAT-20 (phone cleanup, per section 8)
- LEFT-22
- LEFT-23
- delete the old OAuth client
- LEFT-20 + PLAT-20
- PLAT-19 + LEFT-19 (if approved)
- LEFT-24 + PLAT-20 (if approved)
- LEFT-25

**Exit criteria** (all must be true before Phase 2)
- Steps 1a to 1c are released, and the unit and Rust tests run green in CI.
- Tests prove that Disconnect and "not a member" keep the Drive copies and state.json.
- An expired or revoked sign-in shows Reconnect on both devices and recovers without data loss.
- The Google app is published, the keys are backed up, and the certificate pin is set.
- The phone runs 2.x, and the device test passed on both devices.
- The 1.x removal is done as far as you approved it.
- The agent docs describe AudioRead.
- If you OK them: a start with no Vault change shows no scan banner (FEAT-19); and, if the OWNER-2 fix changed code, narration resumes after a 2-minute pause within half a second of a 5-second pause, or under the limit you set (OWNER-2).

### Phase 2: Sound

**Goal:** the Sound button changes what you hear wherever audio plays. Where it can't, it says so. Auto-rewind works from every pause. Vault books without Sync/ files narrate chapter by chapter.

**Order of work**
1. The 10-minute screen-off test on the phone. It decides AUDIO-13 and checks PLAT-18.
2. AUDIO-10 + UI-10.
3. AUDIO-09.
4. AUDIO-07.
5. AUDIO-08 (needs the spec exception, decision 9).
6. AUDIO-13 and PLAT-18 (only if the test passed).
7. UI-09.
8. UI-11.
9. AUDIO-11.
10. AUDIO-14 + FEAT-12, with FEAT-11's chapter-level part.

**Your actions:** run the screen-off test; decide the MediaOverlayClient exception and UI-11's master switch.

**Player UI makeover:** Sound also changes the player, so the makeover brainstorm (FEAT-17 and UI-19, under "Later workstream: Player UI makeover" below) fits best before Phase 2 or together with it. You decide the timing.

**Exit criteria**
- Effects audibly change Edge TTS, Drive /player audio and Drive narration on Windows (only if you approve decision 9; otherwise Drive narration shows the "Sound effects don't apply to this playback yet" note), and every attached path on the phone. Unattached paths show the note.
- Resuming after a short or long pause rewinds correctly in the reader and in /player.
- An unsynced single-file Vault edition narrates by chapter.
- One slider drag gives one save.

### Phase 3: Progress sync

**Goal:** reading and listening positions, plus the notes on Vault books, move between the laptop and the phone through My Drive > AudioRead.

**Order of work**
1. VAULT-07's design inputs:
   - a separate provider that runs with sync off;
   - the "never under books/" test;
   - a clock that survives Disconnect;
   - a note about separate Google projects.
2. Build per drive-progress-sync-design.md.
3. Design choice for you: when a pulled position jumps far, show "Continue from phone at 3:12:05?" with Undo, instead of switching silently (from the UI review's notes).

**Your actions:** read on one device and continue on the other, both ways.

**Exit criteria**
- A position saved on one device appears on the other at the next open.
- A highlight or note added to a Vault book on one device appears on the other at the next open, both ways.
- No Drive copy writes under books/.
- Disconnect and Reconnect keep changes that weren't pushed yet.

### Phase 4: Cleanup (Readest leftovers)

**Goal:** remove Readest's leftovers and close the remaining low-risk platform items, without breaking sign-in, Drive, OPDS or updates.

**Order of work** (lowest runtime risk first)
- LEFT-18
- LEFT-17
- LEFT-02
- LEFT-16
- LEFT-05
- LEFT-06
- LEFT-04 (one area per commit)
- LEFT-03
- LEFT-08
- LEFT-13
- LEFT-14
- LEFT-09
- LEFT-10
- LEFT-12
- LEFT-07 + PLAT-14 (after 04, 05, 06 and 08; keep the oauth plugin)
- LEFT-15 + PLAT-21
- PLAT-11
- PLAT-13
- PLAT-15
- PLAT-22
- PLAT-08
- UI-14
- PLAT-09 + LEFT-11 (last, on its own, with its migration)
- Plus any step 1d items that slipped.

**Your actions:** approve the forks (LEFT-16), the LocalSend choice and the font choice. After the permission changes, test sign-in, Drive and updates.

**Exit criteria**
- Shipped builds make no request to readest.com (checked in a network log).
- Releases no longer download Readest-owned repositories.
- Unit and Rust tests pass on Windows.
- The Readest memory files, skills, plans and worktree or nightly scripts are gone from the repo (LEFT-18).

### Phase 5: Library and listening

**Goal:** daily-use improvements, highest value first. Each item ships on its own.

**Order of work**
- FEAT-02
- FEAT-01 + UI-16 + VAULT-20
- AUDIO-15
- UI-05
- UI-04 + FEAT-04
- FEAT-05
- FEAT-03 + UI-06 + AUDIO-19
- FEAT-08
- FEAT-07
- FEAT-09
- FEAT-10
- FEAT-20
- FEAT-06 + UI-18
- UI-17
- VAULT-19 (moved to Phase 1 on 2026-12-13)
- AUDIO-16
- AUDIO-17
- AUDIO-18
- AUDIO-20
- FEAT-15
- FEAT-16
- FEAT-18
- FEAT-14 (unless parked)

**Your actions:** OK or reject each "Needs your OK" item before it is built.

**Exit criteria:** Each item is done when it is released, has a unit test for its logic, and has been tried on the laptop and the phone (for "Needs your OK" items, after your OK). The phase ends when every item not parked is done or moved to the park list by you.

### Later workstream: Player UI makeover

Not part of any phase yet. You set it up on 2026-12-13 (see "Later the same day" at the top).

- **What it holds:** the waveform player (FEAT-17) and the player touch targets (UI-19), inside a complete makeover of the audio player's UI.
- **How it runs:**
  1. A brainstorm with superpowers and the UI skills, plugins and connectors.
  2. Several versions of the changed UI, shown together so you can see how each would look.
  3. You pick one, and only that one is built.
- **When:** Sound (Phase 2) also changes the player, so the brainstorm fits best before Phase 2 or together with it. You decide the timing.
- **Until then:** the native player UI doesn't change without your OK.

## 10. Proposed to park

You decide. Each line says what parking costs. Lines your answers of 2026-12-13 settled say so (see "Your answers (2026-12-13)" at the top).

- **Windows code signing (PLAT-17):** Smart App Control, where it is on, may block manual installs. In-app updates normally pass.
- **MSIX or Microsoft Store:** nothing, for one laptop.
- **macOS, Linux and iOS builds:** nothing for your devices. Their folders stay in the repo until you decide.
- **Translating AudioRead's new strings into the 35 languages** (about 74 untranslated; UI-14 touches this): family members who use another language see English for the new parts. **Parked** by your answer.
- **Android Auto (FEAT-13):** no Vault books in the car. **Parked** by your answer.
- **Waveform and cover-colour player (FEAT-17):** moved to the Player UI makeover (section 9).
- **Drive changes list (FEAT-19):** moved into Phase 1.
- **Daily goal (FEAT-20):** moved to Phase 5.
- **In-app aligner (FEAT-21):** read-along only for books you align on the laptop. The "how to add" hint in the narrator list is optional app code and needs your OK. **Decided on 2026-12-14:** no in-app aligner; the laptop aligns new books automatically (see FEAT-21). On 2026-12-17 you put that overnight aligner into Phase 1. On 2026-12-18 you dropped its automatic runner: you align new books by hand.
- **Plain-HTTP limits on Android (PLAT-25):** http requests stay allowed, a small risk. **Still undecided:** parked until you decide.
- **Player touch targets (UI-19):** moved to the Player UI makeover (section 9).
- **Local M4B/MP3 library (FEAT-14), candidate:** audiobooks outside the Vault can only be attached to an EPUB.
- **Synced multi-file narration (FEAT-11, beyond chapter level), candidate:** per-chapter-MP3 books narrate only by chapter.

## 11. Decisions needed from you

1. **This design.** Approve it, or tell us what to change.
2. **The park list** (section 10). Which items to park, and whether to park the two candidates. Answered on 2026-12-13 and 2026-12-14, except PLAT-25.
3. **1.x on GitHub.** Delete the 1.x GitHub releases and tags v1.0.0 to v1.5.1, keeping tag v1.5.2? This is public and can't be undone.
4. **The phone.** Its current AudioRead version (1.5.2 or 2.0.x), and whether AudioRead Test is installed. This decides the phone cleanup in section 8.
5. **Data on Disconnect and "not a member"** (VAULT-03, VAULT-M1, UI-07). Approve the rule "Drive data is never deleted without an explicit, confirmed action". Disconnect and "not a member" hide the Drive shelf and keep the data; Delete on a Vault book becomes "Hide from library".
6. **Releases** (PLAT-05). Keep "every push goes to Latest", or publish each push as a prerelease and promote it with one click after you've tried it on Windows.
7. **APKs** (PLAT-19 + LEFT-19). Build only arm64? Keep armv7 if any family member installs the app on an older phone.
8. **"Needs your OK" items that change the native player:**
   - UI-15 (loading header);
   - AUDIO-03 + UI-12 (narrator shown as "unavailable – tap to retry");
   - UI-05 ("Switch edition" in the player menu);
   - UI-11 (master switch and sections in the Sound panel);
   - FEAT-05 (end-of-book prompt);
   - FEAT-07 (Go back chip and history);
   - FEAT-08 (skip icons and labels);
   - FEAT-06 + UI-18 (Bookmark and "Open in reader here");
   - AUDIO-20 (sentence view);
   - FEAT-18 (speed-adjusted time);
   - UI-19 and FEAT-17 (the Player UI makeover: you pick after the brainstorm).
9. **Sound spec exception** (AUDIO-08). Allow a small edit to MediaOverlayClient.ts so the Drive narrator gets Sound effects on Windows.
10. **Android Web Audio move** (AUDIO-13). Decided after the screen-off test. Approve "move only if the test passes".
11. **Phone cleanup method** (LEFT-21). Uninstall and reinstall, or the one-time cleanup routine.
12. **Vault folder ID** (PLAT-16). Treat it as non-secret, or move it from a repository variable to a secret.
13. **Forks** (LEFT-16). Create public mirrors of Readest's repositories under your GitHub account?
14. **LocalSend** (PLAT-11). Default it to off, or remove it.
15. **Readest fonts** (LEFT-05). Drop the four CJK fonts, or host them yourself.
16. **Your checks:**
    - Is ANDROID_CERT_SHA256 set (PLAT-02)?
    - Are DEFAULT_VAULT_FOLDER_ID and AUDIOREAD_GDRIVE_CLIENT_ID set (VAULT-17)?
    - Did you ever enter a GitHub token or TTS key in 1.x (LEFT-22)?
    - Are many Vault files Drive shortcuts (VAULT-09)?

## 12. Next step

After you approve:
1. Write an implementation plan for each phase with superpowers writing-plans, Phase 1 first, saved under docs/superpowers/plans/. Done for Phase 1: `docs/superpowers/plans/2026-12-13-phase1-stabilize.md`, which you approved on 2026-12-14 with subagent-driven execution.
2. The Phase 1 plan starts with step 1a (the data-loss and sign-in fixes) as its own release, with tests that prove no Drive data is deleted without a confirmed action.
3. Plans for later phases are written when each phase starts, so they reflect what Phase 1 changed.

## Appendix: Checked and dropped

- **UI-03:** "'Choose a library folder in Settings' points to a page with no folder control for the built-in client". Dropped because no reachable path leads there. A sync-only connection stops earlier with "needs Drive access" (library.ts:289). Every built-in connection with full Drive read access either gets a Vault folder saved at googleConnection.ts:534, or fails the gate and is revoked. The "Folder: Not set" you saw came from that sync-only state.
