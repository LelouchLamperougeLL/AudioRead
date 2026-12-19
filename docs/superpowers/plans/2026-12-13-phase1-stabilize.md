# AudioRead 2 Phase 1 (Stabilize) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the merged AudioRead 2 code safe and dependable on Windows and the phone. No code path deletes Drive data without an explicit, confirmed action. An expired Google sign-in recovers with one Reconnect. Synced narration works on Android. The library scans on start and shows replaced covers. A bad release can't strand the phone, and the 1.x leftovers go.

**Architecture:** The fixes land in the existing TypeScript services (`src/services/driveLibrary`, `src/services/sync/providers`, `src/services/tts`, `src/services/audiobook`), their React entry points, the release workflow and its scripts, and one small Kotlin class. Each release batch (R1 to R6) is one push to main. Each push publishes one release that the owner installs, so each batch must be a coherent, tested build. Every task is test-first: Vitest for TypeScript, `node --test` for the release scripts, JUnit for Kotlin.

**Tech Stack:** Next.js, React 19, Zustand, Tauri v2 (Rust), Vitest 4.1.12 (jsdom, threads pool), Node 24 in CI and Node 26 on this PC, pnpm workspaces, GitHub Actions (`.github/workflows/release.yml`), Kotlin and Gradle for the Android shell.

**Spec:** `docs/superpowers/specs/2026-12-12-audioread-roadmap-design.md`, approved 2026-12-13 at commit 3e1f269. The parts that drive this plan:
- "Before you do anything" and "Your answers (2026-12-13)";
- section 5, for the entries each task names;
- section 8, for the 1.x removal;
- section 9, "Phase 1: Stabilize";
- section 11, for open decisions 6, 7, 8, 9 and 12.

**Status:** the owner approved this plan on 2026-12-14 and chose subagent-driven execution. Tasks 3.6, 3.7 and 5.9 (FEAT-19 and OWNER-2) were added after that, at the owner's request of 2026-12-13:
- each waits for the owner's OK before it starts, and a batch ships without any of them that has no OK yet;
- Task 3.7's Step 1, the owner's stopwatch timing, needs no OK and can be done now;
- Task 5.9 also waits for the owner's OK of the fix that the evidence picks;
- on 2026-12-19, as R3 started, the owner OK'd Tasks 3.6 and 3.7, answering "Include it (Recommended)" for each, so both were set to ship in R3;
- on 2026-12-20 the owner withdrew OWNER-2: "It was my mistake. There is no lag, no need to do 3.7". So Tasks 3.7 and 5.9 are dropped, and their text stays below as a record. Task 3.6 still ships in R3.

Batch A, the overnight aligner (FEAT-21), was added on 2026-12-17. Asked "Build the overnight runner, using an @ToAlign queue folder plus the Vault?", the owner answered "include this in phase one". It touches nothing in this repo and publishes no release. **On 2026-12-18 the owner dropped the night runner** (Tasks A.9 to A.11) and keeps aligning by hand. The engine's changes (Tasks A.1 to A.8) stay. Batch A's first note says what is left.

---

## How to work on this plan

- **Main only.** No branches, no worktrees. (Batch A, the laptop aligner, works in its own local repository with no remote; see its rules.) The owner's rule: "don't create any extra branches; remove all branches except main. We will edit the main, commit and push." Work in `D:\@Projects\AudioRead` on `main`. The writing-plans default of a worktree does not apply here.
- **Every push that changes more than Markdown publishes a release.** CI publishes it as v2.0.<run number>, marked Latest, and the owner installs it on both devices. So commit after each task, but push only at the end of a batch, after the batch checks pass. A push that changes only Markdown, like Task 0.1 or this plan, publishes nothing.
- **Line numbers** in this plan are from commit 3e1f269. Re-read the lines before you edit, because earlier tasks move them.
- **Run tasks in order within a batch.** Tasks in one batch share files (`library.ts`, `googleConnection.ts`), so give them to one implementer at a time.
- **Strings the user sees** go through `_()` from `useTranslation` in components, or through the `TranslationFunc` passed into a service. Toasts fired from inside `src/services/driveLibrary` are plain English today (UI-14, Phase 4), so keep them that way. Don't run `i18n:extract`.
- **The native player UI stays as it is.** No task changes the layout of TTSPlayerSheet or /player, except an item marked "Needs your OK" after the owner says yes (decision 8).
- **Stop when a premise is false.** If a line has moved, a test helper is missing or an API differs from what a step says, report BLOCKED with what you found. Don't improvise a different design.

## Global Constraints

The owner's rules, verbatim where quoted. They apply to every task.

- "don't create any extra branches; remove all branches except main. We will edit the main, commit and push."
- "Plain addresses must never go into the public repo or the app; compile only salted hashes, keep the list in a GitHub secret."
- Never print allowlist addresses, the Vault folder ID, tokens or keys. That covers code, tests, logs, commit messages and CI output.
- Readest's native player UI stays as it is, "without affecting the UI of the native Readest Player", apart from one new Sound button (Phase 2). Any other change to the native UI needs the owner's OK.
- "the priority is the apps functional ability and smoothness".
- **The data rule** (decision 5, approved): "Drive data is never deleted without an explicit, confirmed action."
  - Disconnect and "not a member" hide the Drive shelf and keep the data.
  - Delete on a Vault book becomes "Hide from library".
  - An expired or revoked Google token becomes a "reconnect needed" state with a Reconnect action, not a raw invalid_grant toast.
- Keep the VAULT_ALLOWLIST secret; there is no server.
- Keep the 1.x GitHub releases and tags for now (LEFT-24 is deferred).
- Signing and the extra platforms are parked.
- The phone runs 2.0.x (decision 4). Its 1.x leftovers go through the one-time cleanup routine (LEFT-21, decision 11). Never use Clear storage for this: it would also wipe 2.x's data.
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Commit only the files your task changed. Never stash, reset, force-push or move a tag.

## Commands

Run these from `D:\@Projects\AudioRead` unless a step says otherwise. "Run" means it was run on this PC on 2026-12-13. NOT RUN means it wasn't, with the reason.

| What | Command | Status |
|---|---|---|
| Unit tests | `cd apps/readest-app && pnpm test run <files or folders>` | Run. Use at most about 30 test files per command. Until Task 1.1 lands, prefix the command with `NODE_OPTIONS=--no-experimental-webstorage`. |
| Baseline | The 25 files listed below this table, in one command | Run at 3e1f269: 25 files, 339 tests pass. |
| Type check and lint | `pnpm -C apps/readest-app lint` (`tsc --noEmit && biome lint .`) | NOT RUN in planning: too slow to be worth it here. |
| Format check | `pnpm -C apps/readest-app format:check` | NOT RUN in planning, same reason. |
| Release script tests | `node --test scripts/release/release.test.mjs` | Run: 18 pass at 3e1f269. |
| YAML check | `node -e "const y=require('./node_modules/.pnpm/yaml@2.9.1/node_modules/yaml');for(const f of ['.github/workflows/release.yml'])y.parse(require('fs').readFileSync(f,'utf8'));console.log('ok')"`. Add any other workflow file to the list. | Run: prints `ok` at 3e1f269. The app folder has no `yaml` of its own. |
| Rust tests | See Task 4.4 | NOT RUN: needs `CARGO_TARGET_DIR` on D:, `CARGO_BUILD_JOBS=3` and a stub `out/index.html`. rustc runs out of memory at 8 jobs on this 16 GB PC. |
| Android unit test | See Task 4.7 | NOT RUN locally: `gen/android` has no Gradle wrapper until `tauri android init` runs. CI runs it. |
| Watch CI | `gh run list --workflow release.yml --limit 1`, then `gh run watch <id> --exit-status` | On failure, read `gh run view <id> --log-failed`. |

The baseline files (all paths under `apps/readest-app`):
- `src/__tests__/services/driveLibrary` (the whole folder, 16 files);
- `src/__tests__/services/sync/providers/oauth/persistedOAuth.test.ts`;
- `src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts`;
- `src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx`;
- `src/__tests__/components/settings/GoogleAccountDialog.test.tsx`;
- `src/__tests__/components/settings/driveLibraryActions.test.ts`;
- `src/__tests__/services/tts/media-overlay-android-native.test.ts`;
- `src/__tests__/services/tts/drive-narration-controller.test.ts`;
- `src/__tests__/services/audiobook-controller.test.ts`;
- `src/__tests__/components/UpdaterWindow.test.tsx`.

## Shipping a batch

Each batch ends with a ship task that runs these steps.

1. Run the batch's test files, in groups of at most 30. Then run `pnpm -C apps/readest-app lint` and `pnpm -C apps/readest-app format:check`. Everything must pass.
2. Run `git fetch origin` and `git status -sb`.
   - If main is behind origin and the tree is clean, run `git pull --rebase origin main` and repeat step 1.
   - If the tree is not clean, stop and ask.
3. Run `git push origin main`.
4. Watch the run. If a job fails, read its log, fix forward with a new commit and push again. Never re-tag and never force-push. The publish job needs the test job (release.yml:490), so a failing test stops the release.
5. When the run publishes, tell the owner the version and the batch's device checks.

## Review Focus

Seven failure modes the tests must catch, and an eighth if Task 3.6 is built. A reviewer checks that each one has its test.

1. **Dead-grant classification is too broad** (Task 1.2). A 503, a network failure or `invalid_request` must stay retryable. Only these mean "reconnect": a 401, or a 400 with invalid_grant, invalid_client, unauthorized_client or invalid_token.
2. **A shelf filter site is missed** (Tasks 1.7 and 1.8). Every place that hides Drive copies must also hide Drive books while the shelf is hidden. Tests cover the store's `visibleLibrary`, `selectRecentShelfBooks` and the reading widget. A grep check shows `isDriveCopy(` only in `utils/drive.ts`.
3. **A scan in flight writes the shelf back after a hide** (Task 1.7). `hideDriveLibrary` must abort the running scan, as `removeDriveLibrary` does today.
4. **The state-file backups are written or read in the wrong order** (Task 1.13).
   - The `.bak` copy is written before the main file.
   - A corrupt main file is kept as `.corrupt` before anything overwrites it.
   - A missing or corrupt main file falls back to `.bak`.
5. **Delete still purges a Vault book's copies** (Task 1.14). After this plan, `purgeDriveCopies` has no caller in the library page.
6. **Windows narration changes** (Task 2.1). The element path must keep using `resolveUrl` and never call `resolvePath`. Only Android's native path uses the new `resolvePath`.
7. **The 1.x cleanup deletes a 2.x file** (Task 4.7). It deletes exact names only, so `cache/tts` must never match `cache/tts-cache`.
8. **A start that only checks misses a change** (Task 3.6, if built). The changes list only decides whether the full scan runs. A key that doesn't match, a failed check, a partial scan and the daily scan must each run it. A change to the scanner's output, or to how `applyDriveScan` builds the shelf, raises `DRIVE_SCANNER_VERSION` (Task 6.4 does).

## Batches

| Batch | What it ships | When |
|---|---|---|
| R0 | Owner actions, plus Task 0.1: the agent docs (Markdown only, no release) | Before any code |
| R1 | Drive data safety and sign-in recovery (the doc's step 1a): VAULT-03, VAULT-M1, UI-07 (Hide from library), VAULT-01 + UI-01, VAULT-02, VAULT-10, VAULT-14, VAULT-16, VAULT-06, plus PLAT-23 | First, alone |
| R2 | Synced narration on Android: AUDIO-01 | Alone, or in the same push as R1 if R1 hasn't been pushed yet |
| R3 | Library freshness: OWNER-1, UI-13, VAULT-19, VAULT-11, and UI-07's "Remove offline copy". Added on 2026-12-14, each needing your OK: FEAT-19 (OK'd on 2026-12-19), and OWNER-2's timing log (dropped on 2026-12-20) | After R1 |
| R4 | Release pipeline and 1.x removal: PLAT-05 (if decision 6 says yes), LEFT-20, VAULT-17 + PLAT-04, PLAT-06, PLAT-07, PLAT-12, PLAT-01, LEFT-21, LEFT-25, PLAT-19 + LEFT-19 (if decision 7 says yes) | Independent of R1 to R3 |
| R5 | Sign-in messages, narration and playback: VAULT-15, VAULT-05 + UI-02, AUDIO-02, AUDIO-03 + UI-12, AUDIO-04, AUDIO-05, AUDIO-06, AUDIO-12. Added on 2026-12-14: OWNER-2's fix, dropped on 2026-12-20. Then the device test on both devices | After R1 and R2 |
| R6 | Smaller Drive fixes (step 1d; these may move to Phase 4): VAULT-08, VAULT-18, VAULT-04, VAULT-09, VAULT-12, VAULT-13, UI-08, UI-15 (if decision 8 says yes), PLAT-10 | After R5 |
| A | The aligner engine (FEAT-21, added 2026-12-17): the mixed-folder rule and new options in the owner's `align-library.mjs`, which the owner runs by hand. The night wrapper (01:00 to 06:45 over `D:\Audiobooks\@ToAlign` and the Vault) was dropped on 2026-12-18. Laptop only: nothing in this repo changes, so it publishes no release | After R1's push. It ends when the engine, with the review's fixes, runs from its own folder, `D:\@Projects\align-library\`. Done on 2026-12-19 |

The order follows the roadmap's priorities:
1. the data-loss fixes (R1);
2. AUDIO-01 (R2);
3. OWNER-1, VAULT-19 and FEAT-19 (R3);
4. LEFT-20 (R4);
5. everything else.

R4 touches only CI, the release scripts, the updater dialog and the Android shell. It can ship before R3 if that helps, for example to get PLAT-05's promotion step in early.

Batch A touches nothing in this repo. It starts after R1's push and can run between the app batches, for example while the owner tests a release.

## R0: Owner actions, before any code

No task below does these; they are yours. Do items 1 to 6 before R1 ships. Do the Reconnect in item 5 after R1 installs.

1. **Don't press Disconnect** in Settings > Google Drive until R1 is installed on that device. Today Disconnect deletes the downloaded Vault copies with their notes, and every audiobook position (VAULT-03).
2. **Don't use Delete on a Vault book** until R1 is installed. Today Delete removes the downloaded copy with its notes and hides the book for good (UI-07).
3. **Check the release inputs** (VAULT-M1, PLAT-03, VAULT-17).
   - If you're not sure the VAULT_ALLOWLIST secret holds your Google address and each member's, set it again: repository Settings > Secrets and variables > Actions.
   - Check that the repository variables AUDIOREAD_GDRIVE_CLIENT_ID and DEFAULT_VAULT_FOLDER_ID exist.
   - Never paste the addresses or IDs into chat, issues or commits.
   - After the next run, check that its "Compile the Vault allowlist" step says it compiled.
4. **Back up the signing keys** (PLAT-02).
   - Back up the updater `.key` with its password, and `personal-audioread.jks` with its passwords, offline in two places.
   - Set the repository variable ANDROID_CERT_SHA256 to the certificate fingerprint that the release run prints (release.yml:360).
5. **Publish the Google OAuth app** from Testing to In production: Google Cloud Console > Google Auth Platform > Audience > Publish app.
   - In Testing, Google ends every sign-in after 7 days. That is the invalid_grant you keep hitting.
   - Unverified apps show a warning screen at sign-in, and restricted Drive access is capped at 100 users.
   - After R1 installs, press Reconnect once on each device.
6. **Check the Vault's sharing** (PLAT-16). The Vault folder and its files must be shared only with named accounts, never with "anyone with the link". Each new member also needs the folder shared with them.
7. **Tell us whether AudioRead Test is still installed** on the phone. If it is, uninstall it.
8. **Answer the open decisions.**
   - Before R4: decision 6 (PLAT-05, prerelease and promote), decision 7 (PLAT-19, build arm64 only?) and decision 12 (the Vault folder ID as a variable or a secret).
   - Before R5: decision 8 (the "Needs your OK" items in this phase: UI-15's loading header, and AUDIO-03 + UI-12's "unavailable – tap to retry" voice row) and decision 9 (Task 5.5 edits MediaOverlayClient.ts).

### Task 0.1: Agent docs describe AudioRead (LEFT-01 + PLAT-24)

Markdown only, so pushing it publishes nothing. Do it first: every later session reads these files. The roadmap puts it first in step 1b for that reason.

**Files:**
- Modify: `apps/readest-app/AGENTS.md`, replacing it with a short AudioRead version.
- Modify: `apps/readest-app/CLAUDE.md`. Git stores it as a symlink to `AGENTS.md` (mode 120000). This Windows checkout can't create symlinks, so it holds a one-line text file instead, and Claude Code doesn't load it. Make it a regular file containing `@AGENTS.md`. With `core.symlinks=false`, `git add` keeps the symlink type, so Step 5 removes the index entry first.
- Modify: `apps/readest-app/.claude/rules/acceptance.md:23`, moving the PR rules out.
- Create: `AGENTS.md` at the repo root, and `CLAUDE.md` at the repo root containing `@AGENTS.md`.
- Leave alone:
  - `apps/readest-app/LESSONS.md` (stop importing it, but keep the file);
  - the bulk memory files under `apps/readest-app/.claude/memory/` (deleting them is LEFT-18, Phase 4);
  - the `worktree:*` scripts (Phase 4).

**Steps:**

- [ ] **Step 1: Read what's there.** Read `apps/readest-app/AGENTS.md` (lines :63, :90, :96, :142-146 and :156-175 tell agents to use worktrees, PRs, CodeRabbit and maintenance loops) and `.claude/rules/acceptance.md`.
- [ ] **Step 2: Write the AudioRead AGENTS.md.** Keep it under about 80 lines, with these sections.
  - **Workflow.** Main only: no branches, worktrees or PRs. Commit and push to main. Every push that changes more than Markdown publishes a release the owner installs.
  - **Secrets.** Quote the allowlist rule verbatim, as in Global Constraints above. Never print addresses, the Vault folder ID, tokens or keys.
  - **Tests.** `pnpm test run <files>` from `apps/readest-app`, at most about 30 files per command.
  - **Windows Rust builds.** `CARGO_TARGET_DIR=D:\dev-cache\cargo-target` and `CARGO_BUILD_JOBS=3`.
  - **Rules from the old file that still apply.** Copy the i18n, e-ink and safe-area rules from the old AGENTS.md word for word.
  - **Native player UI.** It stays as it is; changes need the owner's OK.
  - **Pointer.** Name the roadmap and this plan.
- [ ] **Step 3: Write the root AGENTS.md** in about 10 lines: what the repo is, where the app lives, and a pointer to `apps/readest-app/AGENTS.md`.
- [ ] **Step 4: Check.**
  - Run `grep -rn "worktree:new\|CodeRabbit\|gh pr create" AGENTS.md apps/readest-app/AGENTS.md apps/readest-app/.claude/rules`. Expected: no output.
  - Run `git diff --stat`. Expected: only `.md` files are listed.
- [ ] **Step 5: Commit and push.** Markdown only, so the push publishes nothing: release.yml:35-36 ignores `**/*.md`.
  ```bash
  git rm --cached apps/readest-app/CLAUDE.md
  git add AGENTS.md CLAUDE.md apps/readest-app/AGENTS.md apps/readest-app/CLAUDE.md apps/readest-app/.claude/rules/acceptance.md
  git ls-files -s apps/readest-app/CLAUDE.md   # expect mode 100644, not 120000
  git commit -m "Describe AudioRead's main-only workflow in the agent docs" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
  git push origin main
  ```

---

## R1: Drive data safety and sign-in recovery

This is the doc's step 1a, and it ships alone, first. Once it is installed on a device:
- Disconnect, "not a member" and Delete on a Vault book keep all Drive data;
- an expired sign-in shows Reconnect;
- every Drive error on screen is one short line.

### Task 1.1: Tests run on this PC without a typed flag (PLAT-23)

**Files:**
- Modify: `apps/readest-app/vitest.config.mts:47-54` (the `test:` block)
- Test: `apps/readest-app/src/__tests__/services/localsend/devicePrefs.test.ts` (existing, unchanged)

**Interfaces:** none.

What was verified on 2026-12-13, Node 26:
- With no flag, `devicePrefs.test.ts` fails 4 of 4 with `TypeError: Cannot read properties of undefined (reading 'clear')`. Node 25 and later have their own `localStorage`, which shadows jsdom's.
- `dotenv -v NODE_OPTIONS=--no-experimental-webstorage` passes, but it can't be used. dotenv-cli 7.4.4 overwrites NODE_OPTIONS (`cli.js:89`), so it would drop CI's `--max-old-space-size=8192` (release.yml:465).
- Putting the flag on the main process (`node --no-experimental-webstorage <vitest>`) fails 4 of 4: the test workers don't inherit it.
- `vitest run --execArgv=--no-experimental-webstorage` passes 4 of 4 and leaves CI's NODE_OPTIONS in place. The config option below is the same setting.

- [ ] **Step 1: See the test fail on this PC**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/localsend/devicePrefs.test.ts`
Expected on Node 26: FAIL, 4 failed, `reading 'clear'`. (On Node 24 it passes; carry on anyway.)

- [ ] **Step 2: Give the workers the flag on Node 25 and later**

In the `test:` block of `vitest.config.mts`, after `pool: 'threads',` add:

```ts
    // Node 25+ turns on its own Web Storage; its localStorage shadows jsdom's
    // and about 180 files fail with "reading 'clear'". Give the workers the
    // flag only there: CI's Node 24 is unchanged, and NODE_OPTIONS (CI's
    // --max-old-space-size) is left alone.
    execArgv:
      Number(process.versions.node.split('.')[0]) >= 25 ? ['--no-experimental-webstorage'] : [],
```

- [ ] **Step 3: See it pass, then run the baseline**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/localsend/devicePrefs.test.ts`
Expected: PASS, 4 tests.
Then run the 25 baseline files (Commands), without NODE_OPTIONS.
Expected: 25 files and 339 tests pass.

- [ ] **Step 4: Commit**

```bash
git add apps/readest-app/vitest.config.mts
git commit -m "Pass --no-experimental-webstorage to test workers on Node 25+" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

Then update the auto-memory note "Vitest on Node 26" (`vitest-node26-webstorage.md`). It should now say the config passes the flag. Keep the 30-files-per-command rule in it.

### Task 1.2: A dead Google grant stops refreshing and says "reconnect" (VAULT-01)

**Files:**
- Modify: `apps/readest-app/src/services/sync/providers/oauth/tokenEndpoint.ts`: add `isDeadGrantError` after `class TokenEndpointError` (:156-164).
- Modify: `apps/readest-app/src/services/sync/providers/oauth/persistedOAuth.ts:16-27`, `:68-117`
- Test: `apps/readest-app/src/__tests__/services/sync/providers/oauth/tokenEndpoint.test.ts`, `apps/readest-app/src/__tests__/services/sync/providers/oauth/persistedOAuth.test.ts`

**Interfaces:**
- Produces: `isDeadGrantError(error: unknown): boolean` in tokenEndpoint.ts.
- Produces: `PersistedOAuthDeps.onGrantStateChange?: (state: 'dead' | 'live') => void`.
- Produces: a dead grant throws `new FileSyncError(`${providerLabel} sign-in expired; reconnect`, 'AUTH_FAILED')`. It throws on that call and on every later call to the same instance, with no network request. A new instance, as made by a reconnect or a disconnect, starts out live.

PersistedOAuth serves every OAuth provider. The new state applies to all of them, which is right: a refused refresh token never comes back.

- [ ] **Step 1: Write the failing tests**

In `tokenEndpoint.test.ts`, import `isDeadGrantError` and `TokenEndpointError`, then add:

```ts
describe('isDeadGrantError', () => {
  test.each([
    [400, 'invalid_grant', true],
    [400, 'invalid_client', true],
    [400, 'unauthorized_client', true],
    [400, 'invalid_token', true],
    [401, undefined, true],
    [400, 'invalid_request', false],
    [400, undefined, false],
    [429, undefined, false],
    [503, 'backend_error', false],
  ])('HTTP %i %s is dead: %s', (status, code, dead) => {
    expect(isDeadGrantError(new TokenEndpointError('x', status, code))).toBe(dead);
  });

  test('anything that is not a token endpoint error is not a dead grant', () => {
    expect(isDeadGrantError(new TypeError('Failed to fetch'))).toBe(false);
    expect(isDeadGrantError('invalid_grant')).toBe(false);
  });
});
```

`persistedOAuth.test.ts` already has `json(body, status = 200)`, `makePersistence(initial)`, `stubResolveAccountLabel` and `TOKEN_ENDPOINT`. Import `FileSyncError` from `@/services/sync/file/provider`, then add:

```ts
describe('PersistedOAuth dead grants', () => {
  const build = (respond: () => Promise<Response>, refreshToken: string | undefined = 'RT') => {
    const fetchFn = vi.fn(respond);
    const onGrantStateChange = vi.fn();
    const auth = new PersistedOAuth({
      clientId: 'client',
      tokenEndpoint: TOKEN_ENDPOINT,
      fetchFn,
      persistence: makePersistence(null),
      providerLabel: 'Google Drive',
      resolveAccountLabel: stubResolveAccountLabel,
      initialTokens: { accessToken: 'AT', refreshToken, expiresAt: 100 },
      now: () => 500,
      onGrantStateChange,
    });
    return { auth, fetchFn, onGrantStateChange };
  };
  const EXPIRED = { code: 'AUTH_FAILED', message: 'Google Drive sign-in expired; reconnect' };

  test.each([
    ['invalid_grant', 400],
    ['invalid_client', 401],
    ['unauthorized_client', 400],
    ['invalid_token', 400],
    ['', 401],
  ])('a refresh refused with "%s" (%i) marks the grant dead once', async (error, status) => {
    const { auth, fetchFn, onGrantStateChange } = build(async () =>
      json(error ? { error } : {}, status),
    );
    const first = await auth.getAccessToken().catch((e: unknown) => e);
    expect(first).toBeInstanceOf(FileSyncError);
    expect(first).toMatchObject(EXPIRED);
    await expect(auth.getAccessToken()).rejects.toMatchObject(EXPIRED);
    expect(fetchFn).toHaveBeenCalledTimes(1);
    expect(onGrantStateChange.mock.calls).toEqual([['dead']]);
  });

  test.each([
    ['a 503', async () => json({ error: 'backend_error' }, 503)],
    ['an invalid_request 400', async () => json({ error: 'invalid_request' }, 400)],
    [
      'a network failure',
      async (): Promise<Response> => {
        throw new TypeError('Failed to fetch');
      },
    ],
  ])('%s stays retryable and reports nothing', async (_name, respond) => {
    const { auth, fetchFn, onGrantStateChange } = build(respond);
    for (let i = 0; i < 2; i++) {
      const error = await auth.getAccessToken().catch((e: unknown) => e);
      expect(error).not.toBeInstanceOf(FileSyncError);
    }
    expect(fetchFn).toHaveBeenCalledTimes(2);
    expect(onGrantStateChange).not.toHaveBeenCalled();
  });

  test('a stored token without a refresh token is dead without a request', async () => {
    const { auth, fetchFn, onGrantStateChange } = build(async () => json({}), undefined);
    await expect(auth.getAccessToken()).rejects.toMatchObject(EXPIRED);
    expect(fetchFn).not.toHaveBeenCalled();
    expect(onGrantStateChange.mock.calls).toEqual([['dead']]);
  });

  test('a superseded source reports nothing', async () => {
    const { auth, onGrantStateChange } = build(async () => json({ error: 'invalid_grant' }, 400));
    auth.supersede();
    await expect(auth.getAccessToken()).rejects.toMatchObject(EXPIRED);
    expect(onGrantStateChange).not.toHaveBeenCalled();
  });

  test('a successful refresh reports the grant live', async () => {
    const { auth, onGrantStateChange } = build(async () =>
      json({ access_token: 'AT2', expires_in: 3600 }),
    );
    await expect(auth.getAccessToken()).resolves.toBe('AT2');
    expect(onGrantStateChange.mock.calls).toEqual([['live']]);
  });
});
```

- [ ] **Step 2: Run them and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/sync/providers/oauth`
Expected: FAIL. `isDeadGrantError` is not exported. The dead-grant cases call fetch on every call and reject with `TokenEndpointError`.

- [ ] **Step 3: Implement**

In `tokenEndpoint.ts`, after the class:

```ts
const DEAD_GRANT_CODES = new Set([
  'invalid_grant',
  'invalid_client',
  'unauthorized_client',
  'invalid_token',
]);

/**
 * A refresh refusal that no retry can fix: the grant was revoked or expired,
 * or the client is gone. Anything else (5xx, 429, invalid_request, a network
 * failure) stays retryable.
 */
export const isDeadGrantError = (error: unknown): boolean =>
  error instanceof TokenEndpointError &&
  (error.status === 401 || (error.status === 400 && DEAD_GRANT_CODES.has(error.code ?? '')));
```

In `persistedOAuth.ts`:
1. Add the dep:
   ```ts
     /**
      * Told when the grant dies (a refresh was refused for good) and after each
      * successful refresh. Never called on a superseded source.
      */
     onGrantStateChange?: (state: 'dead' | 'live') => void;
   ```
2. Add a field, `private dead = false;`, and two helpers:
   ```ts
     private deadGrant(): FileSyncError {
       return new FileSyncError(
         `${this.deps.providerLabel} sign-in expired; reconnect`,
         'AUTH_FAILED',
       );
     }

     private markDead(): FileSyncError {
       if (!this.dead && !this.superseded) this.deps.onGrantStateChange?.('dead');
       this.dead = true;
       return this.deadGrant();
     }
   ```
3. In `ensureValidTokens`, right after the "is not connected" throw, add `if (this.dead) throw this.deadGrant();`.
4. In `refresh`:
   - Replace the "session expired; reconnect" throw with `throw this.markDead();`.
   - Wrap the `refreshAccessToken(...)` call: `try { refreshed = await refreshAccessToken(...); } catch (e) { if (isDeadGrantError(e)) throw this.markDead(); throw e; }`.
   - After `if (!this.superseded) await this.deps.persistence.save(merged);`, add `if (!this.superseded) this.deps.onGrantStateChange?.('live');`.
5. Check: `grep -rn "session expired; reconnect" apps/readest-app/src` should match only `WebDriveAuth.ts` and its test, which carry the web build's own message. Update any other test that asserted the old text.

- [ ] **Step 4: Run and see them pass**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/sync/providers/oauth src/__tests__/services/sync/providers/gdrive src/__tests__/services/sync/file/engine-auth-abort.test.ts`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/sync/providers/oauth/tokenEndpoint.ts apps/readest-app/src/services/sync/providers/oauth/persistedOAuth.ts apps/readest-app/src/__tests__/services/sync/providers/oauth/tokenEndpoint.test.ts apps/readest-app/src/__tests__/services/sync/providers/oauth/persistedOAuth.test.ts
git commit -m "Stop refreshing a dead OAuth grant and report it once" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.3: The Google connection remembers "reconnect needed" (VAULT-01)

**Files:**
- Modify: `apps/readest-app/src/types/settings.ts:316-341`: add two device-local fields to `GoogleDriveSettings`, and add them to the comment that lists device-local fields.
- Modify: `apps/readest-app/src/services/backupService.ts:85-87`: backups skip the two new fields.
- Modify: `apps/readest-app/src/services/sync/providers/gdrive/googleDriveAuth.ts:19-33`: pass `onGrantStateChange` through.
- Modify: `apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts`:
  - `:122-129`, getGoogleAuth;
  - `:446-455`, export `saveGoogleDriveSettings`;
  - `:516-535`, a successful connect clears both flags;
  - `:545-556`, disconnect clears `needsReconnect`;
  - `:558-584`, the state reports `needsReconnect`.
- Test: `apps/readest-app/src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts`

**Interfaces:**
- Produces:
  - `GoogleDriveSettings.needsReconnect?: boolean`;
  - `GoogleDriveSettings.libraryHidden?: 'disconnected' | 'not-member'`, which Task 1.7 uses;
  - `GoogleConnectionState.needsReconnect: boolean`, true only when a grant is stored and the flag is set;
  - `export const saveGoogleDriveSettings(patch: Partial<GoogleDriveSettings>): Promise<void>`.
- Consumes: `onGrantStateChange` (Task 1.2).

- [ ] **Step 1: Write the failing tests**

In the `runGoogleConnect and disconnectGoogle (real wiring)` describe (:856), add:

```ts
  test('a refused refresh marks the connection as needing a reconnect; Disconnect clears it', async () => {
    await disconnectGoogle(); // a fresh token source for this test
    stored = {
      accessToken: 'AT-OLD',
      refreshToken: 'RT-DEAD',
      expiresAt: 0,
      clientId: CLIENT_ID,
      scope: GRANTED_ALL,
    };
    h.settings = { googleDrive: { enabled: true, accountLabel: MEMBER } };
    const drive = makeFetch();
    h.tauriFetch.mockImplementation(async (url: string, init?: RequestInit) =>
      url === TOKEN_URL ? json({ error: 'invalid_grant' }, 400) : drive(url, init),
    );

    await expect(getGoogleAuth().getAccessToken()).rejects.toMatchObject({ code: 'AUTH_FAILED' });
    await vi.waitFor(() => expect(h.settings.googleDrive['needsReconnect']).toBe(true));
    expect(await getGoogleConnectionState()).toMatchObject({
      connected: true,
      needsReconnect: true,
    });

    await disconnectGoogle();
    expect(h.settings.googleDrive['needsReconnect']).toBeUndefined();
  });
```

Then change two existing tests:
- `getGoogleConnectionState reads the stored grant and its client` (:552) uses `toEqual`. Add `needsReconnect: false` to the expected object.
- In `a member reconnect replaces the library folder with the Vault result`, seed `needsReconnect: true` and `libraryHidden: 'disconnected'` into `h.settings.googleDrive` before connecting. After connecting, assert that both are `undefined`.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts`
Expected: FAIL. `needsReconnect` is never set, and the state has no such field.

- [ ] **Step 3: Implement**

1. In `types/settings.ts`, in `GoogleDriveSettings`, add:
   ```ts
     /** Google refused the stored grant; the UI offers Reconnect. Device-local. */
     needsReconnect?: boolean;
     /** Why the Drive shelf is hidden on this device. The Drive data is kept. Device-local. */
     libraryHidden?: 'disconnected' | 'not-member';
   ```
   Also add both names to the device-local list in the comment above the interface (:320).
2. In `backupService.ts`, after `'googleDrive.library',`, add `'googleDrive.needsReconnect',` and `'googleDrive.libraryHidden',`.
3. In `googleDriveAuth.ts`, add `onGrantStateChange?: PersistedOAuthDeps['onGrantStateChange']` to the deps type and pass it to `new PersistedOAuth({...})`.
4. In `googleConnection.ts`, in `getGoogleAuth`, pass this hook. It writes only when the value changes, so a successful refresh every hour writes nothing.
   ```ts
         onGrantStateChange: (state) => {
           void (async () => {
             const needsReconnect = state === 'dead';
             const current = (await loadSettingsStore()).getState().settings.googleDrive
               ?.needsReconnect;
             if (!!current === needsReconnect) return;
             await saveGoogleDriveSettings({ needsReconnect: needsReconnect || undefined });
           })().catch((e) => console.warn('[gdrive] could not save the reconnect state', e));
         },
   ```
5. Export `saveGoogleDriveSettings`.
6. In the success branch of `runGoogleConnect` (:516-535), add `needsReconnect: undefined, libraryHidden: undefined` to the saved patch. The next scan checks membership again and hides the shelf again if it needs to (Task 1.8).
7. In `disconnectGoogle`, add `needsReconnect: undefined` to the patch it saves.
8. Add `needsReconnect: boolean` to `GoogleConnectionState`. In `getGoogleConnectionState`, return `needsReconnect: !!stored && !!settings?.needsReconnect`.

- [ ] **Step 4: Run and see them pass**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/sync/providers/gdrive src/__tests__/services/sync/providers/oauth`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/types/settings.ts apps/readest-app/src/services/backupService.ts apps/readest-app/src/services/sync/providers/gdrive/googleDriveAuth.ts apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts apps/readest-app/src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts
git commit -m "Remember when Google needs a reconnect and report it in the connection state" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.4: Drive errors carry a kind, and their message stays short (UI-01)

**Files:**
- Create: `apps/readest-app/src/services/driveLibrary/errors.ts`
- Modify: `apps/readest-app/src/services/driveLibrary/driveApi.ts:14-22` (DriveApiError) and `:40-44` (`toError`). Move `RATE_LIMIT_REASONS` and `isRateLimitBody` (:62-77) above `toError`.
- Test: Create `apps/readest-app/src/__tests__/services/driveLibrary/errors.test.ts`. Modify `driveApi.test.ts:170`.

**Interfaces:**
- Produces, in errors.ts:
  - `type DriveErrorKind = 'needs-reconnect' | 'offline' | 'rate-limited' | 'drive-error' | 'unknown'`;
  - `type DriveScanError = DriveErrorKind | 'partial'`, which is what `library.lastScanError` will hold;
  - `classifyDriveError(error: unknown): DriveErrorKind`;
  - `driveScanErrorMessage(_: TranslationFunc, error: string | undefined): string`. An unknown string, such as raw text an older build saved, gets the generic line.
- Produces: `DriveApiError` gains `readonly detail?: string` (the response body, at most 300 characters, for logs only) and `readonly rateLimited: boolean`. Its message becomes `${prefix} (${status})`, with no body.

- [ ] **Step 1: Write the failing tests**

Create `errors.test.ts`:

```ts
import { describe, expect, test } from 'vitest';
import type { TranslationFunc } from '@/hooks/useTranslation';
import { DriveApiError } from '@/services/driveLibrary/driveApi';
import { classifyDriveError, driveScanErrorMessage } from '@/services/driveLibrary/errors';
import { FileSyncError } from '@/services/sync/file/provider';
import { TokenEndpointError } from '@/services/sync/providers/oauth/tokenEndpoint';

const _ = ((key: string) => key) as TranslationFunc;

describe('classifyDriveError', () => {
  test.each([
    [new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED'), 'needs-reconnect'],
    [new DriveApiError(401, 'Drive list failed (401)'), 'needs-reconnect'],
    [new DriveApiError(403, 'Drive list failed (403)', { rateLimited: true }), 'rate-limited'],
    [new DriveApiError(429, 'Drive list failed (429)'), 'rate-limited'],
    [new DriveApiError(403, 'Drive list failed (403)'), 'drive-error'],
    [new DriveApiError(404, 'Drive metadata failed (404)'), 'drive-error'],
    [new TokenEndpointError('token refresh failed', 503, 'backend_error'), 'drive-error'],
    [new TypeError('Failed to fetch'), 'offline'],
    ['error sending request for url', 'offline'],
    [new Error('Connection timed out'), 'offline'],
    [new TypeError("Cannot read properties of undefined (reading 'id')"), 'unknown'],
    [new Error('boom'), 'unknown'],
  ])('%s is %s', (error, kind) => {
    expect(classifyDriveError(error)).toBe(kind);
  });
});

describe('driveScanErrorMessage', () => {
  test.each([
    ['needs-reconnect', 'Google sign-in expired. Reconnect Google Drive.'],
    ['offline', 'Could not reach Google Drive. Check your connection and try again.'],
    ['rate-limited', 'Google Drive is busy. Try again in a few minutes.'],
    ['partial', 'Some Google Drive folders could not be read.'],
    ['drive-error', 'Google Drive scan failed. Try again later.'],
    ['unknown', 'Google Drive scan failed. Try again later.'],
    ['OAuth token refresh failed with HTTP 400: {"error":"invalid_grant"}', 'Google Drive scan failed. Try again later.'],
  ])('%s', (error, message) => {
    expect(driveScanErrorMessage(_, error)).toBe(message);
  });
});
```

In `driveApi.test.ts`, replace `includes at most 300 characters of the error body` (:170) with two tests built the same way:
- `keeps the body out of the message, in detail, at most 300 characters`: the message equals `<prefix> (<status>)`, and `detail` has length 300.
- `marks a rate-limited 403 and a 429 as rate-limited`: a 403 whose body has `reason: 'rateLimitExceeded'`, once retries are exhausted, has `rateLimited === true`. Do the same for a 429. A plain 403 has `rateLimited === false`.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/errors.test.ts src/__tests__/services/driveLibrary/driveApi.test.ts`
Expected: FAIL. `errors.ts` does not exist, and the message still carries the body.

- [ ] **Step 3: Implement**

In `driveApi.ts`:

```ts
export class DriveApiError extends Error {
  readonly status: number;
  /** The response body, at most 300 characters: for logs, never for the screen. */
  readonly detail?: string;
  /** Google refused for quota or rate reasons; the same request can work later. */
  readonly rateLimited: boolean;

  constructor(
    status: number,
    message: string,
    extra: { detail?: string; rateLimited?: boolean } = {},
  ) {
    super(message);
    this.name = 'DriveApiError';
    this.status = status;
    this.detail = extra.detail;
    this.rateLimited = !!extra.rateLimited;
  }
}

const toError = async (res: Response, prefix: string, body?: string) => {
  const text = body ?? (await res.text().catch(() => ''));
  return new DriveApiError(res.status, `${prefix} (${res.status})`, {
    detail: text.slice(0, 300) || undefined,
    rateLimited: res.status === 429 || (res.status === 403 && isRateLimitBody(text)),
  });
};
```

Create `errors.ts`:

```ts
/** Sorts Drive and Google failures into a few kinds, each with one short line. */
import type { TranslationFunc } from '@/hooks/useTranslation';
import { FileSyncError } from '@/services/sync/file/provider';
import { TokenEndpointError } from '@/services/sync/providers/oauth/tokenEndpoint';
import { DriveApiError } from './driveApi';

export type DriveErrorKind =
  | 'needs-reconnect'
  | 'offline'
  | 'rate-limited'
  | 'drive-error'
  | 'unknown';
/** What `library.lastScanError` holds: an error kind, or 'partial' when some folders failed. */
export type DriveScanError = DriveErrorKind | 'partial';

// fetch rejects with a TypeError, a string or a plain Error depending on the transport.
const OFFLINE =
  /failed to fetch|load failed|network|connection|timed? ?out|dns|error sending request|offline/i;

export const classifyDriveError = (error: unknown): DriveErrorKind => {
  if (error instanceof FileSyncError && error.code === 'AUTH_FAILED') return 'needs-reconnect';
  if (error instanceof DriveApiError) {
    if (error.status === 401) return 'needs-reconnect';
    if (error.rateLimited || error.status === 429) return 'rate-limited';
    return 'drive-error';
  }
  if (error instanceof TokenEndpointError) return 'drive-error';
  const message = error instanceof Error ? error.message : typeof error === 'string' ? error : '';
  return OFFLINE.test(message) ? 'offline' : 'unknown';
};

export const driveScanErrorMessage = (_: TranslationFunc, error: string | undefined): string => {
  switch (error) {
    case 'needs-reconnect':
      return _('Google sign-in expired. Reconnect Google Drive.');
    case 'offline':
      return _('Could not reach Google Drive. Check your connection and try again.');
    case 'rate-limited':
      return _('Google Drive is busy. Try again in a few minutes.');
    case 'partial':
      return _('Some Google Drive folders could not be read.');
    default:
      return _('Google Drive scan failed. Try again later.');
  }
};
```

Then run the whole `src/__tests__/services/driveLibrary` folder. Update any assertion that expected a body inside a DriveApiError message. Leave the `scanner.test.ts` assertions alone: they build plain `Error`s (Task 1.6 changes them).

- [ ] **Step 4: Run and see them pass**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/errors.ts apps/readest-app/src/services/driveLibrary/driveApi.ts apps/readest-app/src/__tests__/services/driveLibrary/errors.test.ts apps/readest-app/src/__tests__/services/driveLibrary/driveApi.test.ts
git commit -m "Give Drive errors a kind and keep raw bodies off the screen" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.5: Scans report "needs reconnect" and save a short reason (VAULT-01, UI-01)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts`:
  - `:45-60`, `DriveSyncOutcome`;
  - `:287-289`, a new gate;
  - `:312-318`, the scan catch;
  - `:340-345`, saves 'partial';
  - `:348-351`, the outer catch.
- Modify: `apps/readest-app/src/types/settings.ts:341`: the doc comment on `lastScanError`.
- Modify: `apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts:42-105`
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx:201-207`, `scanStatus`.
- Modify: `apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts:359-366`, the toast text by kind.
- Test: `library.test.ts`, `driveLibraryActions.test.ts`, `openDriveAudiobook.test.ts`

**Interfaces:**
- Consumes: `classifyDriveError` and `driveScanErrorMessage` (Task 1.4), and `GoogleConnectionState.needsReconnect` (Task 1.3).
- Produces: `DriveSyncOutcome` replaces `{ status: 'error'; message: string }` with `{ status: 'error'; kind: DriveErrorKind }`, and adds `{ status: 'needs-reconnect' }`.
- Produces: `library.lastScanError` holds a `DriveScanError`, never raw text.

- [ ] **Step 1: Write the failing tests**

In `library.test.ts`, inside the describe that holds `a removed member loses the Drive shelf (not-member)`, using its helpers:

```ts
  test('an expired sign-in during the scan ends as needs-reconnect with a short reason', async () => {
    vi.mocked(scanDriveLibrary).mockRejectedValue(
      new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED'),
    );
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'needs-reconnect' });
    expect(libraryState()['lastScanError']).toBe('needs-reconnect');
  });

  test('a connection already marked needs-reconnect does not scan', async () => {
    vi.mocked(getGoogleConnectionState).mockResolvedValue({ ...CONNECTED, needsReconnect: true });
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'needs-reconnect' });
    expect(scanDriveLibrary).not.toHaveBeenCalled();
  });

  test('a Drive error saves its kind, never the response body', async () => {
    vi.mocked(scanDriveLibrary).mockRejectedValue(
      new DriveApiError(404, 'Drive metadata failed (404)', { detail: '{"error":{"code":404}}' }),
    );
    const outcome = await syncDriveLibrary(fake.appService, { force: true });
    expect(outcome).toEqual({ status: 'error', kind: 'drive-error' });
    expect(libraryState()['lastScanError']).toBe('drive-error');
  });

  test('a scan with failed folders saves "partial"', async () => {
    vi.mocked(scanDriveLibrary).mockResolvedValue({
      ...scanOf([coveredBook()]),
      failedFolderIds: ['bad'],
      errorMessages: ['Drive list failed (403)'],
    });
    await syncDriveLibrary(fake.appService, { force: true });
    expect(libraryState()['lastScanError']).toBe('partial');
  });
```

The `CONNECTED` fixture needs `needsReconnect: false`. Update every existing `{ status: 'error', message }` expectation (`grep -n "status: 'error'" src/__tests__`) to `{ status: 'error', kind }`.

In `driveLibraryActions.test.ts`:
- `describeDriveSyncOutcome` for `{ status: 'needs-reconnect' }` returns `{ type: 'warning', message: 'Google sign-in expired. Reconnect Google Drive.' }`.
- `{ status: 'error', kind: 'offline' }` returns the offline line with type `'error'`.
- `runDriveLibrarySync`, when `syncDriveLibrary` rejects with `new TypeError('Failed to fetch')`, toasts the offline line.

In `openDriveAudiobook.test.ts`, next to `returns null with a toast instead of rejecting when Google or Drive fails` (:664), add a test built the same way. Make the token read reject with `new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED')`. The toast message must equal `'Google sign-in expired. Reconnect Google Drive.'`.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/library.test.ts src/__tests__/components/settings/driveLibraryActions.test.ts src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts`
Expected: FAIL.

- [ ] **Step 3: Implement**

In `library.ts`:
1. Change the 'error' variant of `DriveSyncOutcome` to `{ status: 'error'; kind: DriveErrorKind }`, and add `{ status: 'needs-reconnect' }`.
2. Add a gate right after the `not-connected` one: `if (connection.needsReconnect) return finish({ status: 'needs-reconnect' });`.
3. Add this helper and use it in the scan catch (:312-318), after `signal.throwIfAborted()` and a `console.warn('[drive-library] scan failed', error)`:
   ```ts
   /** Saves the failure's kind and turns it into an outcome. */
   const scanFailed = async (error: unknown): Promise<DriveSyncOutcome> => {
     const kind = classifyDriveError(error);
     await saveLibrarySettings({ lastScanError: kind });
     return kind === 'needs-reconnect' ? { status: 'needs-reconnect' } : { status: 'error', kind };
   };
   ```
4. On success, save `lastScanError: hadErrors ? 'partial' : undefined`.
5. The outer catch keeps its `cancelled` branch. Otherwise it returns `{ status: 'error', kind: classifyDriveError(error) }` and saves nothing, as today. Drop the `errorMessage` import if it is now unused.

In `driveLibraryActions.ts`:
1. Add the case `'needs-reconnect': { type: 'warning', message: driveScanErrorMessage(_, 'needs-reconnect') }`.
2. Make the `'error'` case `{ type: 'error', message: driveScanErrorMessage(_, outcome.kind) }`.
3. In `runDriveLibrarySync`'s catch, set `outcome = { status: 'error', kind: classifyDriveError(e) }`.

In `GoogleDriveForm.tsx`, in `scanStatus`, replace the `Last scan failed: {{error}}` branch with `driveScanErrorMessage(_, library.lastScanError)`.

In `openDriveAudiobook.ts`'s catch, show `'Google sign-in expired. Reconnect Google Drive.'` when `classifyDriveError(error) === 'needs-reconnect'`. Otherwise keep `'Could not open this audiobook from Google Drive'`. Both stay plain English (UI-14).

In `types/settings.ts`, document `lastScanError` as "a DriveScanError kind; older builds saved raw text, which shows as the generic line".

- [ ] **Step 4: Run and see them pass**

Run the same files as Step 2, then all of `src/__tests__/services/driveLibrary`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/types/settings.ts apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts apps/readest-app/src/__tests__/components/settings/driveLibraryActions.test.ts apps/readest-app/src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts
git commit -m "Report an expired Google sign-in as needs-reconnect and keep scan errors short" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.6: A sign-in or connection failure mid-scan stops the scan (VAULT-10)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/scanner.ts:262-268`
- Test: `apps/readest-app/src/__tests__/services/driveLibrary/scanner.test.ts`

**Interfaces:** `scanDriveLibrary` now rejects when one folder's listing throws anything that isn't a `DriveApiError`, or throws a 401. Only other Drive refusals (403, 404, 5xx after the API's own retries) are recorded as failed folders.

- [ ] **Step 1: Write the failing tests**

```ts
  it('stops the whole scan when the sign-in fails in a subfolder', async () => {
    const expired = new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED');
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      {
        root: [
          folder('good_book', '[Author One] Healthy Book'),
          folder('bad_folder', 'Broken Subfolder'),
        ],
        good_book: [file('g_epub', 'Healthy.epub', 1_000_000)],
      },
      { failing: { bad_folder: expired } },
    );
    await expect(scanDriveLibrary(api, 'root')).rejects.toBe(expired);
  });

  it('stops the whole scan when the connection drops in a subfolder', async () => {
    const api = fakeApi(
      { root: folder('root', 'Audiobooks') },
      { root: [folder('bad_folder', 'Broken Subfolder')] },
      { failing: { bad_folder: new TypeError('Failed to fetch') } },
    );
    await expect(scanDriveLibrary(api, 'root')).rejects.toThrow('Failed to fetch');
  });
```

In the existing `records a 403 folder as failed and keeps the healthy books` (:142), fail the folder with `new DriveApiError(403, 'Drive list failed (403)')`. Then expect `errorMessages` to be `['Drive list failed (403)']`. A plain `Error` will now stop the scan.

- [ ] **Step 2: Run and see the new tests fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/scanner.test.ts`
Expected: the two new tests FAIL: the scan resolves with the folder marked failed.

- [ ] **Step 3: Implement**

```ts
      const isRoot = ancestors.length === 0 && id === resolvedRootId;
      // Only Drive refusing this one folder is a per-folder failure. A sign-in
      // failure, a 401 or a lost connection stops the whole scan.
      if (isRoot || !(e instanceof DriveApiError) || e.status === 401) throw e;
```

- [ ] **Step 4: Run and see them pass**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/scanner.ts apps/readest-app/src/__tests__/services/driveLibrary/scanner.test.ts
git commit -m "Stop a Drive scan on a sign-in or connection failure instead of failing folders" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.7: The Drive shelf can be hidden without deleting anything

This is the shared piece behind VAULT-M1 (Task 1.8), VAULT-03 (Task 1.9) and VAULT-16 (Task 1.10).

**Files:**
- Modify: `apps/readest-app/src/utils/drive.ts`: add `isOffShelfDriveRecord`.
- Modify: `apps/readest-app/src/store/libraryStore.ts`:
  - `:8-10`, `isShelfVisible` takes the flag;
  - `:12-45`, state and setter;
  - `:124`, `:163`, `:183`, `:207`, `:215`, the `visibleLibrary` filters.
- Modify: `apps/readest-app/src/app/library/utils/libraryUtils.ts:749-755`: `selectRecentShelfBooks` gets a third parameter.
- Modify: `apps/readest-app/src/services/widget/readingWidget.ts:97`
- Modify these filter sites:
  - `apps/readest-app/src/app/library/components/Bookshelf.tsx:306`;
  - `apps/readest-app/src/app/library/components/BookshelvesDialog.tsx:391`;
  - `apps/readest-app/src/app/library/page.tsx:942` and `:1382`.
- Create: `apps/readest-app/src/services/driveLibrary/shelfVisibility.ts`
- Modify: `apps/readest-app/src/components/Providers.tsx:141`: install the sync next to `initSettingsSync(settings)`.
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts`: export `hideDriveLibrary` and `showDriveLibrary`.
- Test: create `apps/readest-app/src/__tests__/store/libraryStoreDriveShelf.test.ts` and `apps/readest-app/src/__tests__/services/driveLibrary/shelfVisibility.test.ts`. Modify `src/__tests__/app/library/recent-shelf.test.ts`, `src/__tests__/services/readingWidget.test.ts` and `src/__tests__/services/driveLibrary/library.test.ts`.

**Interfaces:**
- Produces: `isOffShelfDriveRecord(book: Book, driveShelfHidden: boolean): boolean`. It is true for a hidden EPUB copy always, and for a Drive book (a GDRIVE stub) while the shelf is hidden.
- Produces: the libraryStore gets `driveShelfHidden: boolean` (default `false`) and `setDriveShelfHidden(hidden: boolean): void`. The setter recomputes `visibleLibrary`.
- Produces: `selectRecentShelfBooks(books: Book[], count: number, driveShelfHidden = false): Book[]`.
- Produces: `installDriveShelfSync(): () => void`. It applies `settings.googleDrive.libraryHidden` now and keeps following it. Calling it twice is safe.
- Produces: `hideDriveLibrary(reason: 'disconnected' | 'not-member'): Promise<void>`.
  - It aborts a running scan by starting a new generation, as `removeDriveLibrary` does.
  - It stops an active Drive session.
  - It saves `googleDrive.libraryHidden = reason` through `saveGoogleDriveSettings` and sets the store flag.
  - It deletes nothing.
- Produces: `showDriveLibrary(): Promise<void>`. It clears both, and does nothing when the shelf isn't hidden.

- [ ] **Step 1: Write the failing tests**

Create `libraryStoreDriveShelf.test.ts`. Import `book` from `../services/driveLibrary/driveTestUtils`. If `setLibrary` needs environment mocks, copy them from `libraryStoreLaunchGate.test.ts`.

```ts
const local = book('n1');
const stubBook = book(driveBookHash('f0'), { format: 'GDRIVE', filePath: 'gdrive://f0' });
const copy = book('c1', { driveBook: driveBookHash('f0') });
const visible = () => useLibraryStore.getState().visibleLibrary.map((b) => b.hash);

test('a hidden Drive shelf keeps Drive books and copies off visibleLibrary, across reloads', () => {
  useLibraryStore.getState().setDriveShelfHidden(false);
  useLibraryStore.getState().setLibrary([local, stubBook, copy]);
  expect(visible()).toEqual(['n1', stubBook.hash]);

  useLibraryStore.getState().setDriveShelfHidden(true);
  expect(visible()).toEqual(['n1']);
  useLibraryStore.getState().setLibrary([local, stubBook, copy]);
  expect(visible()).toEqual(['n1']);
  expect(useLibraryStore.getState().library).toHaveLength(3);

  useLibraryStore.getState().setDriveShelfHidden(false);
  expect(visible()).toEqual(['n1', stubBook.hash]);
});
```

In `recent-shelf.test.ts`, add a case: an in-progress Drive stub is returned with `driveShelfHidden` false, and not with `true`.

In `readingWidget.test.ts`, add a case next to the existing ones. The most recent in-progress book is a Drive stub, and `useLibraryStore` has `driveShelfHidden: true`. The widget must publish the next local book, or nothing if there is none.

Create `shelfVisibility.test.ts`:
1. Set settings with `googleDrive.libraryHidden: 'disconnected'`, then call `installDriveShelfSync()`. Expect `driveShelfHidden` to be `true`.
2. `setSettings` without the field. Expect `false`.
3. Call `installDriveShelfSync()` again, then change the settings once. The setter runs once (no double subscription).

In `library.test.ts`:
1. Add `saveGoogleDriveSettings` to the `googleConnection` mock. It should merge the patch into `h.state.settings.googleDrive`.
2. Then add:

```ts
  test('hideDriveLibrary keeps every Drive record and file and hides the shelf', async () => {
    const local = book('n1');
    const copy = book('c1', { driveBook: driveBookHash('f0') });
    useLibraryStore.getState().setLibrary([local, stub('f0'), copy]);
    // Put a state.json, a scan.json and the copy's folder in `fake.files` the way the
    // removeDriveLibrary tests (:485-541) do, so there is something to keep.
    const files = [...fake.files.keys()];
    expect(files.length).toBeGreaterThan(0);

    await hideDriveLibrary('disconnected');

    expect(useLibraryStore.getState().library.map((b) => b.hash)).toEqual(['n1', stub('f0').hash, 'c1']);
    expect([...fake.files.keys()]).toEqual(files);
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBe('disconnected');
    expect(useLibraryStore.getState().visibleLibrary.map((b) => b.hash)).toEqual(['n1']);
  });

  test('a scan in flight when hideDriveLibrary runs writes nothing afterwards', async () => {
    // As the removeDriveLibrary in-flight test (the `test.each` at :390-420), with hideDriveLibrary('not-member') in
    // place of removeDriveLibrary. Expect: the same number of saves, the outcome
    // { status: 'cancelled' }, the scan's signal aborted, and the stub still in
    // the library.
  });

  test('showDriveLibrary clears the hidden flag', async () => {
    useLibraryStore.getState().setLibrary([book('n1'), stub('f0')]);
    await hideDriveLibrary('not-member');
    await showDriveLibrary();
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBeUndefined();
    expect(useLibraryStore.getState().visibleLibrary).toHaveLength(2);
  });
```

Write the in-flight test out in full, copying :390-420 line by line, `test.each` over how the scan ends included. The comment above only says what to change.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/store/libraryStoreDriveShelf.test.ts src/__tests__/services/driveLibrary src/__tests__/app/library/recent-shelf.test.ts src/__tests__/services/readingWidget.test.ts`
Expected: FAIL. None of the new functions or fields exist yet.

- [ ] **Step 3: Implement**

1. In `utils/drive.ts`:
   ```ts
   /** Off every shelf: a hidden EPUB copy always, a Drive book while the Drive shelf is hidden. */
   export const isOffShelfDriveRecord = (book: Book, driveShelfHidden: boolean): boolean =>
     isDriveCopy(book) || (driveShelfHidden && isDriveBook(book));
   ```
2. In `libraryStore.ts`:
   - `const isShelfVisible = (book: Book, driveShelfHidden: boolean): boolean => !book.deletedAt && !isOffShelfDriveRecord(book, driveShelfHidden);`
   - Each of the five filters becomes `.filter((b) => isShelfVisible(b, get().driveShelfHidden))`.
   - Add `driveShelfHidden: false` and `setDriveShelfHidden: (hidden) => set((s) => ({ driveShelfHidden: hidden, visibleLibrary: s.library.filter((b) => isShelfVisible(b, hidden)) }))`.
3. In `selectRecentShelfBooks`, use `!isOffShelfDriveRecord(book, driveShelfHidden)`.
4. In `readingWidget.ts:97`, call `selectRecentShelfBooks(library, 1, useLibraryStore.getState().driveShelfHidden)`.
5. At each of the four filter sites:
   - read `const driveShelfHidden = useLibraryStore((s) => s.driveShelfHidden);` in the component (page.tsx already reads the store);
   - replace `!isDriveCopy(x)` with `!isOffShelfDriveRecord(x, driveShelfHidden)`;
   - add `driveShelfHidden` to any `useMemo` dependency list.
6. Create `shelfVisibility.ts`:
   ```ts
   /** Keeps the library store's hidden-Drive-shelf flag equal to the device setting. */
   import { useLibraryStore } from '@/store/libraryStore';
   import { useSettingsStore } from '@/store/settingsStore';

   let unsubscribe: (() => void) | null = null;

   export const installDriveShelfSync = (): (() => void) => {
     const apply = () => {
       const hidden = !!useSettingsStore.getState().settings?.googleDrive?.libraryHidden;
       const library = useLibraryStore.getState();
       if (library.driveShelfHidden !== hidden) library.setDriveShelfHidden(hidden);
     };
     apply();
     unsubscribe ??= useSettingsStore.subscribe(apply);
     return () => {
       unsubscribe?.();
       unsubscribe = null;
     };
   };
   ```
7. In `Providers.tsx:141`, call `installDriveShelfSync();` next to `initSettingsSync(settings);`. Settings that load later reach the store through the subscription.
8. In `library.ts`:
   ```ts
   /** Hide the Drive shelf on this device; every record and file stays. */
   export const hideDriveLibrary = async (reason: 'disconnected' | 'not-member'): Promise<void> => {
     generation.abort();
     generation = new AbortController();
     const active = ttsSessionManager.getActiveSession();
     const library = useLibraryStore.getState().library;
     if (active && library.some((b) => isDriveRecord(b) && b.hash === active.bookHash)) {
       await ttsSessionManager.stopActive('deleted');
     }
     useLibraryStore.getState().setDriveShelfHidden(true);
     await saveGoogleDriveSettings({ libraryHidden: reason });
   };

   /** Show the Drive shelf again; a no-op when it isn't hidden. */
   export const showDriveLibrary = async (): Promise<void> => {
     if (!useSettingsStore.getState().settings.googleDrive?.libraryHidden) return;
     useLibraryStore.getState().setDriveShelfHidden(false);
     await saveGoogleDriveSettings({ libraryHidden: undefined });
   };
   ```
9. Run `grep -rn "isDriveCopy(" apps/readest-app/src --include=*.ts --include=*.tsx | grep -v __tests__`. Expected: only lines in `utils/drive.ts`.

- [ ] **Step 4: Run and see them pass**

Run the Step 2 command, then `src/__tests__/app/library`, `src/__tests__/bookshelves` and `src/__tests__/store` as separate commands, each under 30 files (check with `ls <dir> | wc -l` and split if needed).
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/utils/drive.ts apps/readest-app/src/store/libraryStore.ts apps/readest-app/src/app/library/utils/libraryUtils.ts apps/readest-app/src/services/widget/readingWidget.ts apps/readest-app/src/app/library/components/Bookshelf.tsx apps/readest-app/src/app/library/components/BookshelvesDialog.tsx apps/readest-app/src/app/library/page.tsx apps/readest-app/src/services/driveLibrary/shelfVisibility.ts apps/readest-app/src/components/Providers.tsx apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/__tests__/store/libraryStoreDriveShelf.test.ts apps/readest-app/src/__tests__/services/driveLibrary/shelfVisibility.test.ts apps/readest-app/src/__tests__/app/library/recent-shelf.test.ts apps/readest-app/src/__tests__/services/readingWidget.test.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts
git commit -m "Hide the Drive shelf without deleting any Drive data" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```


### Task 1.8: "Not a member" hides the Drive shelf and keeps the data (VAULT-M1)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts:290-293`
- Modify: `apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts:64-68`, the not-member line.
- Test: `apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts:262-268`, rewritten; `driveLibraryActions.test.ts`.

**Interfaces:** Consumes `hideDriveLibrary` and `showDriveLibrary` (Task 1.7). `runDriveSync` calls `showDriveLibrary()` once every gate up to and including membership has passed.

- [ ] **Step 1: Write the failing tests**

Replace `a removed member loses the Drive shelf (not-member)` (:262-268) with:

```ts
  test('a removed member keeps every Drive record and file; only the shelf is hidden', async () => {
    vi.mocked(isVaultMembershipCurrent).mockResolvedValue(false);
    const local = book('n1');
    const copy = book('c1', { driveBook: driveBookHash('f0') });
    useLibraryStore.getState().setLibrary([local, stub('f0'), copy]);
    const files = [...fake.files.keys()];

    const outcome = await syncDriveLibrary(fake.appService, { force: true });

    expect(outcome).toEqual({ status: 'not-member' });
    expect(useLibraryStore.getState().library).toHaveLength(3);
    expect([...fake.files.keys()]).toEqual(files);
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBe('not-member');
    expect(scanDriveLibrary).not.toHaveBeenCalled();
  });

  test('a member again gets the shelf back on the next scan', async () => {
    h.state.settings.googleDrive = { ...h.state.settings.googleDrive, libraryHidden: 'not-member' };
    vi.mocked(isVaultMembershipCurrent).mockResolvedValue(true);
    vi.mocked(scanDriveLibrary).mockResolvedValue(scanOf([coveredBook()]));
    await syncDriveLibrary(fake.appService, { force: true });
    expect(h.state.settings.googleDrive?.['libraryHidden']).toBeUndefined();
  });
```

Set up `fake.files` the same way as in Task 1.7's hide test. In `driveLibraryActions.test.ts`, check that the not-member line says the books are hidden, not deleted (the text is below).

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/library.test.ts src/__tests__/components/settings/driveLibraryActions.test.ts`
Expected: FAIL. The stub and files are removed.

- [ ] **Step 3: Implement**

```ts
  if (!(await isVaultMembershipCurrent())) {
    // Never delete on a membership change: a release whose list misses an
    // address must not cost that person their Drive data (VAULT-M1).
    await hideDriveLibrary('not-member');
    return finish({ status: 'not-member' });
  }
  await showDriveLibrary();
```

The not-member line in `describeDriveSyncOutcome` becomes:
`_("This Google account is not on this build's Vault list. Your Drive books are hidden, not deleted.")`

- [ ] **Step 4: Run and see them pass**

Run the same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts apps/readest-app/src/__tests__/components/settings/driveLibraryActions.test.ts
git commit -m "Hide the Drive shelf for a non-member instead of deleting Drive data" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.9: Disconnect keeps Drive data; removing it is a separate, confirmed action (VAULT-03)

**Files:**
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx:136-155` (`handleDisconnect`), plus a new row in the Library list (after :250).
- Test: `apps/readest-app/src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx`

**Interfaces:**
- Consumes: `hideDriveLibrary`.
- Consumes: `removeDriveLibrary`. It stays the one function that deletes Drive data, and it is now reached only from the confirmed row below.
- Consumes: `Alert` (`src/components/Alert.tsx`: `title`, `message`, `onCancel`, `onConfirm`, `confirmLabel`).

Pinned strings:
- Disconnect toast: `_('Disconnected. Your Drive books are hidden, not deleted.')`
- Row label: `_('Remove Drive books from this device')`
- Row description and confirm message: `_('Deletes downloaded Vault books with their highlights and notes, and every audiobook position on this device. Your files in Google Drive are not touched.')`
- Confirm title: `_('Remove Drive books from this device?')`. The confirm message ends with `_('This cannot be undone.')`. The confirm button reads `_('Remove')`.

- [ ] **Step 1: Write the failing tests**

In `GoogleDriveFormDisconnect.test.tsx`:
1. Mock `@/services/driveLibrary/library` with `hideDriveLibrary: vi.fn(async () => {})` and `removeDriveLibrary: vi.fn(async () => {})`.
2. Make `useEnv`'s `appService` switchable through a `vi.hoisted` object, so the tests can supply one.
3. Add these tests:
   - `Disconnect hides the Drive shelf and deletes nothing`. Click Disconnect. Expect `hideDriveLibrary` to have been called with `'disconnected'`, and `removeDriveLibrary` not called.
   - `Remove Drive books asks first, and Cancel removes nothing`. Seed the library store with one Drive stub and give the form an `appService`. Click the row; the alert opens. Click Cancel. Expect `removeDriveLibrary` not called.
   - `Remove Drive books removes them after the confirm`. Same setup; click the row, then `Remove`. Expect `removeDriveLibrary` to have been called once, with the appService.
   - `the Remove row is absent when there are no Drive books`.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement**

1. In `handleDisconnect`, replace the `removeDriveLibrary(appService)` block with `await hideDriveLibrary('disconnected')`. Keep the try and its warning, and show the new toast.
2. Add a row in the Library list, shown when `useLibraryStore` holds any `isDriveRecord` book. It opens an `Alert` with the pinned strings, and only `onConfirm` calls `removeDriveLibrary(appService)`.
3. Style the confirm button with the form's existing `disconnectButtonClass` (the destructive style).

- [ ] **Step 4: Run and see them pass**

Run the same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx apps/readest-app/src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx
git commit -m "Keep Drive data on Disconnect and make removing it a confirmed action" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.10: A rate-limited Vault check keeps the grant; a cleared grant hides the shelf (VAULT-16)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/vault.ts:41-46` (in `checkVaultAccess`)
- Modify: `apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts:536-540` (the branch for a gate that cleared the stored grant)
- Test: `apps/readest-app/src/__tests__/services/driveLibrary/vault.test.ts`, `googleConnection.test.ts`

**Interfaces:**
- Consumes: `DriveApiError.rateLimited` (Task 1.4) and `hideDriveLibrary` (Task 1.7).
- googleConnection imports library.ts lazily (`await import(...)`), as `resetGoogleAuth` already does for providerRegistry. library.ts imports googleConnection, so a static import would create a cycle.

- [ ] **Step 1: Write the failing tests**

In `vault.test.ts`, using the file's fake api:
- `a rate-limited 403 is rethrown, not reported as unreachable`: the listing throws `new DriveApiError(403, 'Drive list failed (403)', { rateLimited: true })`, and `checkVaultAccess` rejects with it.
- `a plain 403 is still unreachable`: it resolves to `{ ok: false, reason: 'unreachable' }`.

In `googleConnection.test.ts`:
1. Add `vi.mock('@/services/driveLibrary/library', () => ({ hideDriveLibrary: vi.fn(async () => {}) }))`.
2. Extend `a gate outcome that revoked the stored grant forgets the connection on this device`: expect `hideDriveLibrary` to have been called with `'disconnected'`.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/vault.test.ts src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts`
Expected: FAIL.

- [ ] **Step 3: Implement**

In `vault.ts`:
```ts
    // A rate limit is temporary: rethrow it so the caller keeps the grant (VAULT-16).
    if (e instanceof DriveApiError && !e.rateLimited && (e.status === 403 || e.status === 404)) {
      return { ok: false, reason: 'unreachable' };
    }
    throw e;
```

In the gate-cleared branch of `runGoogleConnect`, after `resetGoogleAuth()` and the settings save, add:
```ts
    const { hideDriveLibrary } = await import('@/services/driveLibrary/library');
    await hideDriveLibrary('disconnected');
```

- [ ] **Step 4: Run and see them pass**

Run the same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/vault.ts apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts apps/readest-app/src/__tests__/services/driveLibrary/vault.test.ts apps/readest-app/src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts
git commit -m "Keep the grant on a rate-limited Vault check and hide the shelf when a gate clears it" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.11: Reconnect in Settings, the picker and Import (VAULT-02, UI-01)

**Files:**
- Modify: `apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts:34-36`: `canScanDriveLibrary`, plus two new pure functions.
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx:76-100` and `:208-250`: the account row.
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleAccountDialog.tsx:19-26`: an `initialEmail` prop.
- Modify: `apps/readest-app/src/app/library/components/DriveEditionPicker.tsx:108-114` and `:272-283`: the connect row.
- Modify: `apps/readest-app/src/app/library/page.tsx:709-715`. Import already opens the account dialog when `canScanDriveLibrary` is false; pass `initialEmail` to it.
- Test: `driveLibraryActions.test.ts`, `GoogleDriveFormDisconnect.test.tsx`, `GoogleAccountDialog.test.tsx`

**Interfaces:**
- Produces:
  ```ts
  export type GoogleAccountRow =
    | { kind: 'connect' }
    | { kind: 'reconnect'; reason: 'expired' | 'not-member' | 'no-grant' }
    | { kind: 'connected' };
  export const googleAccountRow: (p: {
    accountLabel?: string;
    libraryHidden?: GoogleDriveSettings['libraryHidden'];
    /** null on the web build and while loading */
    connection: Pick<GoogleConnectionState, 'connected' | 'needsReconnect'> | null;
    webSessionExpired: boolean;
  }) => GoogleAccountRow;
  export const drivePickerConnectRow: (
    state: Pick<GoogleConnectionState, 'connected' | 'needsReconnect'> | null,
  ) => 'none' | 'connect' | 'reconnect';
  ```
- Changes: `canScanDriveLibrary` also needs `!state.needsReconnect`. Its `Pick` adds `'needsReconnect'`.
- Produces: `GoogleAccountDialogProps.initialEmail?: string`. It seeds the address field, and only when it contains `@`; `accountLabel` can be a display name.

The rules for `googleAccountRow`, in order:
1. No `accountLabel`: `connect`.
2. `webSessionExpired`: `reconnect` / `expired`.
3. `connection` is known and not connected, for example after a settings backup was restored onto a device with no grant: `reconnect` / `no-grant`.
4. `connection.needsReconnect`: `reconnect` / `expired`.
5. `libraryHidden === 'not-member'`: `reconnect` / `not-member`.
6. Otherwise: `connected`.

The row's description by reason:
- expired: `_('Google sign-in expired. Reconnect Google Drive.')`
- not-member: `_("This account is not on this build's Vault list. Your Drive books are hidden, not deleted.")`
- no-grant: `_('Sign in again to use Google Drive on this device.')`

- [ ] **Step 1: Write the failing tests**

In `driveLibraryActions.test.ts`:

```ts
describe('googleAccountRow', () => {
  const live = { connected: true, needsReconnect: false };
  const row = (p: Partial<Parameters<typeof googleAccountRow>[0]>) =>
    googleAccountRow({ connection: live, webSessionExpired: false, ...p });

  test('no account offers Connect', () => {
    expect(row({})).toEqual({ kind: 'connect' });
  });
  test('an expired grant offers Reconnect', () => {
    expect(row({ accountLabel: 'm@example.com', connection: { connected: true, needsReconnect: true } }))
      .toEqual({ kind: 'reconnect', reason: 'expired' });
  });
  test('an account name with no stored grant offers Reconnect', () => {
    expect(row({ accountLabel: 'm@example.com', connection: { connected: false, needsReconnect: false } }))
      .toEqual({ kind: 'reconnect', reason: 'no-grant' });
  });
  test('a hidden not-member shelf offers Reconnect', () => {
    expect(row({ accountLabel: 'm@example.com', libraryHidden: 'not-member' }))
      .toEqual({ kind: 'reconnect', reason: 'not-member' });
  });
  test('the web build keeps its own session check', () => {
    expect(row({ accountLabel: 'm@example.com', connection: null, webSessionExpired: true }))
      .toEqual({ kind: 'reconnect', reason: 'expired' });
    expect(row({ accountLabel: 'm@example.com', connection: null })).toEqual({ kind: 'connected' });
  });
  test('a live grant is connected', () => {
    expect(row({ accountLabel: 'm@example.com' })).toEqual({ kind: 'connected' });
  });
});

test.each([
  [null, 'connect'],
  [{ connected: false, needsReconnect: false }, 'connect'],
  [{ connected: true, needsReconnect: true }, 'reconnect'],
  [{ connected: true, needsReconnect: false }, 'none'],
])('the picker connect row for %o is %s', (state, kind) => {
  expect(drivePickerConnectRow(state)).toBe(kind);
});

test('a grant that needs a reconnect cannot scan', () => {
  expect(canScanDriveLibrary({ connected: true, driveReadonly: true, needsReconnect: true })).toBe(false);
});
```

In `GoogleDriveFormDisconnect.test.tsx`:
1. Mock `getGoogleConnectionState` (from `@/services/sync/providers/gdrive/googleConnection`) to resolve `{ connected: true, needsReconnect: true, clientSource: 'built-in', driveFile: true, driveReadonly: true }`.
2. Then `await screen.findByRole('button', { name: 'Reconnect' })`, and check that no `Disconnect` button is shown.

In `GoogleAccountDialog.test.tsx`:
- `initialEmail fills the address field`: render with `initialEmail='member@example.com'` and expect `screen.getByDisplayValue('member@example.com')`.
- A label without `@` leaves the field empty.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/components/settings/driveLibraryActions.test.ts src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx src/__tests__/components/settings/GoogleAccountDialog.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement**

1. Add the three functions to `driveLibraryActions.ts`.
2. In `GoogleDriveForm`:
   - compute `const row = googleAccountRow({ accountLabel: stored?.accountLabel, libraryHidden: stored?.libraryHidden, connection: isWeb ? null : connection, webSessionExpired: sessionExpired })`;
   - for `kind !== 'connected'`, show `connectButton`, labelled `Reconnect` when the kind is `reconnect`;
   - show the reason's description;
   - pass `initialEmail={stored?.accountLabel}` to `GoogleAccountDialog`.
3. In the picker, keep `const [connectRow, setConnectRow] = useState<'none' | 'connect' | 'reconnect'>('none')`:
   - set it from `drivePickerConnectRow(state)` in place of `setConnected(!!state?.connected)`;
   - show the row when it isn't `'none'`;
   - label it `_('Reconnect Google Drive')` for `'reconnect'`, else `_('Connect Google Drive')`.
4. In `GoogleAccountDialog`, seed the address field's `useState` from `initialEmail?.includes('@') ? initialEmail : ''`.

- [ ] **Step 4: Run and see them pass**

Run the same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx apps/readest-app/src/components/settings/integrations/GoogleAccountDialog.tsx apps/readest-app/src/app/library/components/DriveEditionPicker.tsx apps/readest-app/src/app/library/page.tsx apps/readest-app/src/__tests__/components/settings/driveLibraryActions.test.ts apps/readest-app/src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx apps/readest-app/src/__tests__/components/settings/GoogleAccountDialog.test.tsx
git commit -m "Offer Reconnect in Settings, the edition picker and Import when the grant is dead" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.12: The media proxy's access is renewed only while a Drive audiobook plays (VAULT-14)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts:96-105` (`startRegrantTimer`) and `:323-332` (the hooks)
- Test: `apps/readest-app/src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts:452-500`

**Interfaces:**
- Consumes: `AudiobookProgressHooks.onPlay` (AudiobookController.ts:62-68; it fires at :222 on every play start).
- The initial grant at open stays (`getMediaProxyBase` once, as today).
- The 5-minute timer starts on `onPlay`, with one immediate check, and stops on `onPause` and on `onEnd`. `onEnd` fires on shutdown and on the natural end.

- [ ] **Step 1: Write the failing test**

Replace `re-grants every five minutes only when the token changed, and stops when the session ends` (:452) with:

```ts
  it('re-grants every five minutes only while playing', async () => {
    writeCache([m4bEdition('m4b-a')]);
    const { hooks } = await open();
    expect(mocks.getMediaProxyBase).toHaveBeenCalledTimes(1);

    const idle = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(2 * REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(idle); // opened, not playing

    hooks?.onPlay?.();
    await vi.advanceTimersByTimeAsync(0);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(idle + 1); // the check on play
    mocks.getAccessToken.mockResolvedValue('tok-2');
    await vi.advanceTimersByTimeAsync(REGRANT_MS);
    expect(mocks.getMediaProxyBase).toHaveBeenLastCalledWith({
      origin: 'https://www.googleapis.com',
      authorization: 'Bearer tok-2',
    });

    hooks?.onPause?.(0);
    const paused = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(2 * REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(paused);

    hooks?.onPlay?.();
    hooks?.onEnd?.(0);
    const ended = mocks.getAccessToken.mock.calls.length;
    await vi.advanceTimersByTimeAsync(2 * REGRANT_MS);
    expect(mocks.getAccessToken).toHaveBeenCalledTimes(ended);
  });
```

In `keeps one timer when a second session replaces the first`, call `onPlay` on both sessions before the replaced one ends. The rest stays as it is.

- [ ] **Step 2: Run and see it fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts`
Expected: FAIL. The timer runs from open.

- [ ] **Step 3: Implement**

1. Pull the interval's body out into `regrantNow(): Promise<void>`: read the token with `getAccessToken(10 * 60_000)`, and re-grant only when it changed.
2. `startRegrantTimer()` runs `void regrantNow()` once, then starts the interval.
3. Remove `const stopRegrant = startRegrantTimer();` (:323).
4. Keep `let stopRegrant: (() => void) | null = null;`.
5. The hooks:
   - `onPlay: () => { stopRegrant ??= startRegrantTimer(); }`;
   - `onPause` stops the timer and sets `stopRegrant = null`, after the existing save;
   - `onEnd` does the same, after its existing save.

- [ ] **Step 4: Run and see it pass**

Run the same command, then `src/__tests__/services/driveLibrary/driveAudioClock.test.ts` and `src/__tests__/services/audiobook-controller.test.ts`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts apps/readest-app/src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts
git commit -m "Renew the Drive media proxy's access only while an audiobook plays" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.13: Drive state files survive a cut-off write (VAULT-06)

**Files:**
- Create: `apps/readest-app/src/services/driveLibrary/jsonFile.ts`
- Modify: `apps/readest-app/src/services/driveLibrary/state.ts:38-65` (`loadFile`, and the write in `updateBookState`)
- Modify: `apps/readest-app/src/services/driveLibrary/scanCache.ts:15-25` (`loadScanCache`) and `:36-37` (`saveScanCache`)
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts:428-433`: `removeDriveLibrary` also deletes the `.bak` and `.corrupt` files.
- Test: Create `apps/readest-app/src/__tests__/services/driveLibrary/jsonFile.test.ts`. Modify `state.test.ts` and `scanCache.test.ts`.

**Interfaces:**
- Consumes: `TextStore { read(path): Promise<string | null>; write(path, text): Promise<void> }` (scanCache.ts:9-12).
- Produces:
  ```ts
  /** Writes `<path>.bak` first, then `<path>`: a cut-off write always leaves one whole copy. */
  export const writeJsonFile: (store: TextStore, path: string, value: unknown) => Promise<void>;
  /**
   * The parsed file, else the backup. A main file that fails to parse or validate
   * is kept as `<path>.corrupt` before anything else is written. A good backup is
   * also written back over the main file.
   */
  export const readJsonFile: <T>(
    store: TextStore,
    path: string,
    isValid: (value: unknown) => value is T,
  ) => Promise<T | null>;
  ```

- [ ] **Step 1: Write the failing tests**

Create `jsonFile.test.ts` with an in-memory store:

```ts
const memoryStore = (files: Record<string, string> = {}) => {
  const writes: string[] = [];
  const store: TextStore = {
    read: async (path) => files[path] ?? null,
    write: async (path, text) => {
      writes.push(path);
      files[path] = text;
    },
  };
  return { store, files, writes };
};
const isFile = (v: unknown): v is { version: 1 } => (v as { version?: number })?.version === 1;

test('writes the backup before the main file', async () => {
  const { store, writes } = memoryStore();
  await writeJsonFile(store, 'x.json', { version: 1 });
  expect(writes).toEqual(['x.json.bak', 'x.json']);
});

test('a cut-off main file falls back to the backup, keeps the bad file and restores main', async () => {
  const good = JSON.stringify({ version: 1 });
  const { store, files } = memoryStore({ 'x.json': '{"vers', 'x.json.bak': good });
  expect(await readJsonFile(store, 'x.json', isFile)).toEqual({ version: 1 });
  expect(files['x.json.corrupt']).toBe('{"vers');
  expect(files['x.json']).toBe(good);
});

test('a missing main file falls back to the backup', async () => {
  const { store } = memoryStore({ 'x.json.bak': JSON.stringify({ version: 1 }) });
  expect(await readJsonFile(store, 'x.json', isFile)).toEqual({ version: 1 });
});

test('a value that fails validation counts as corrupt', async () => {
  const { store, files } = memoryStore({ 'x.json': JSON.stringify({ version: 2 }) });
  expect(await readJsonFile(store, 'x.json', isFile)).toBeNull();
  expect(files['x.json.corrupt']).toBe(JSON.stringify({ version: 2 }));
});

test('nothing readable gives null and keeps the corrupt main file', async () => {
  const { store, files } = memoryStore({ 'x.json': '{', 'x.json.bak': '{' });
  expect(await readJsonFile(store, 'x.json', isFile)).toBeNull();
  expect(files['x.json.corrupt']).toBe('{');
});

test('a healthy main file is read as is and nothing is written', async () => {
  const { store, writes } = memoryStore({ 'x.json': JSON.stringify({ version: 1 }) });
  expect(await readJsonFile(store, 'x.json', isFile)).toEqual({ version: 1 });
  expect(writes).toEqual([]);
});
```

In `state.test.ts`, add `a cut-off state.json keeps every position from the backup`:
1. Save two positions through `updateBookState`.
2. Overwrite `drive-library/state.json` in the fake with `'{"version":1,"bo'`.
3. Read through the module's getter. Both positions are still there, and `state.json.corrupt` exists.

In `scanCache.test.ts`, add the same for `scan.json`: a corrupt main file with a good `.bak` loads the backup.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/jsonFile.test.ts src/__tests__/services/driveLibrary/state.test.ts src/__tests__/services/driveLibrary/scanCache.test.ts`
Expected: FAIL.

- [ ] **Step 3: Implement**

`jsonFile.ts`:

```ts
/** JSON files that survive a write cut off by the OS killing the app (VAULT-06). */
import type { TextStore } from './scanCache';

const parse = <T>(text: string | null, isValid: (v: unknown) => v is T): T | null => {
  if (!text) return null;
  try {
    const value: unknown = JSON.parse(text);
    return isValid(value) ? value : null;
  } catch {
    return null;
  }
};

export const writeJsonFile = async (store: TextStore, path: string, value: unknown) => {
  const text = JSON.stringify(value);
  await store.write(`${path}.bak`, text);
  await store.write(path, text);
};

export const readJsonFile = async <T>(
  store: TextStore,
  path: string,
  isValid: (value: unknown) => value is T,
): Promise<T | null> => {
  const text = await store.read(path);
  const main = parse(text, isValid);
  if (main) return main;
  if (text) await store.write(`${path}.corrupt`, text);
  const backupText = await store.read(`${path}.bak`);
  const backup = parse(backupText, isValid);
  if (backup && backupText) await store.write(path, backupText);
  return backup;
};
```

Then:
1. `state.ts`:
   - `loadFile` becomes `(await readJsonFile(appTextStore(appService), DRIVE_STATE_PATH, isStateFile)) ?? { version: 1, books: {} }`, where `isStateFile = (v): v is DriveStateFile => (v as DriveStateFile)?.version === 1 && typeof (v as DriveStateFile).books === 'object'`.
   - Replace the write in `updateBookState` with `writeJsonFile`.
2. `scanCache.ts`:
   - `loadScanCache` becomes `readJsonFile(store, SCAN_CACHE_PATH, (v): v is DriveScanCache => (v as DriveScanCache)?.version === 1)`.
   - `saveScanCache` becomes `writeJsonFile(store, SCAN_CACHE_PATH, cache)`.
3. `removeDriveLibrary` deletes each of `[SCAN_CACHE_PATH, DRIVE_STATE_PATH]` with the suffixes `''`, `'.bak'` and `'.corrupt'`. The existing assertion `expect([...fake.files.keys()]).toEqual([])` in the removal tests then also covers the backups.

- [ ] **Step 4: Run and see them pass**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/jsonFile.ts apps/readest-app/src/services/driveLibrary/state.ts apps/readest-app/src/services/driveLibrary/scanCache.ts apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/__tests__/services/driveLibrary/jsonFile.test.ts apps/readest-app/src/__tests__/services/driveLibrary/state.test.ts apps/readest-app/src/__tests__/services/driveLibrary/scanCache.test.ts
git commit -m "Keep a backup of the Drive state files and recover from a cut-off write" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.14: Delete on a Vault book hides it, and Settings brings it back (UI-07)

This is the safety part of UI-07, which the roadmap puts in step 1a. Under decision 5, "Delete on a Vault book becomes 'Hide from library'". "Remove offline copy" is new capability, not safety, so it ships in R3 (Task 3.5).

**Files:**
- Modify: `apps/readest-app/src/app/library/page.tsx:1284-1306`: a Drive book is only marked hidden. No `deleteBook`, no `purgeDriveCopies`.
- Modify: `apps/readest-app/src/components/DeleteConfirmAlert.tsx`. When every selected book is a Vault book: the confirm label is "Hide from library", the toggles are hidden, and a note explains what happens. A mixed selection gets the note too.
- Create: `apps/readest-app/src/services/driveLibrary/hiddenBooks.ts`
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx`: a "Hidden Vault books" list with Show.
- Test: Create `apps/readest-app/src/__tests__/services/driveLibrary/hiddenBooks.test.ts`. Modify `src/__tests__/components/DeleteConfirmAlert.test.tsx` (find it with `git ls-files | grep DeleteConfirmAlert.test`).

**Interfaces:**
- Produces, in hiddenBooks.ts:
  - `hideVaultBook(book: Book, now: number): Book` returns the stub with `deletedAt: now` and `updatedAt: now`. It touches no file. Rule R11 then keeps it hidden on later scans.
  - `listHiddenVaultBooks(library: Book[], scanTombstones: string[]): Book[]` returns deleted Drive stubs, leaving out those the scan itself tombstoned because the book left Drive.
  - `showVaultBook(appService: AppService, hash: string): Promise<void>` clears `deletedAt`, sets `updatedAt`, and saves through the library module's `saveLibrary`.
- Pinned strings:
  - confirm label: `_('Hide from library')`;
  - note: `_('Vault books are only hidden: they stay in Google Drive, and their downloaded copies keep your notes. Show them again in Settings > Google Drive > Hidden Vault books.')`;
  - list title: `_('Hidden Vault books')`;
  - its button: `_('Show')`.

- [ ] **Step 1: Write the failing tests**

`hiddenBooks.test.ts`:
- `hideVaultBook marks the stub hidden and leaves its copies alone`. `hideVaultBook(stub, 5)` returns `deletedAt: 5`. Nothing is written: pass no appService; the function takes none.
- `listHiddenVaultBooks lists user-hidden stubs only`. Give it a deleted stub, a deleted stub whose hash is in `scanTombstones`, a live stub and a deleted local book. Only the first is returned.
- `showVaultBook clears deletedAt and the next scan keeps it`:
  1. Hide a stub, then `showVaultBook`.
  2. Call `applyDriveScan(scanOf([driveBook('f0')]), library, now, cacheOf(...))`.
  3. The stub comes back visible.

In `DeleteConfirmAlert.test.tsx`:
- A selection of Vault books shows "Hide from library" and no purge toggle.
- A mixed selection shows the note.

Then the check that Delete never purges copies: `grep -n "purgeDriveCopies" apps/readest-app/src/app/library/page.tsx` should give no output once Step 3 is done. `driveCopies.ts` stays for Task 3.5.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/hiddenBooks.test.ts src/__tests__/components/DeleteConfirmAlert.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement**

1. Create `hiddenBooks.ts` with the three functions.
2. In the delete handler of `page.tsx`, before the generic steps: when `isDriveBook(book)`, replace it with `hideVaultBook(book, Date.now())` in the library update. Skip `deleteBook`, `purgeDriveCopies`, `markBookDeleted` and the cloud purge for it. Drive records are never file-synced, so no tombstone sync is needed.
3. Drop the `purgeDriveCopies` import from page.tsx.
4. Give `DeleteConfirmAlert` the Vault-only label, the toggles and the note. It learns the selection's makeup from a new `vaultBooks: 'none' | 'some' | 'all'` prop, which its caller computes with `isDriveBook`.
5. In `GoogleDriveForm`, show the "Hidden Vault books" list when it isn't empty. Get the tombstones from `loadScanCache(appTextStore(appService))?.scanTombstones ?? []`, and give each row a Show button.

- [ ] **Step 4: Run and see them pass**

Run the same command, then `src/__tests__/services/driveLibrary` and `src/__tests__/app/library`.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/hiddenBooks.ts apps/readest-app/src/app/library/page.tsx apps/readest-app/src/components/DeleteConfirmAlert.tsx apps/readest-app/src/components/settings/integrations/GoogleDriveForm.tsx apps/readest-app/src/__tests__/services/driveLibrary/hiddenBooks.test.ts apps/readest-app/src/__tests__/components/DeleteConfirmAlert.test.tsx
git commit -m "Hide a deleted Vault book instead of purging its copies, and list hidden ones in Settings" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 1.15: Ship R1

- [ ] **Step 1: Run the batch tests**, in these groups (from `apps/readest-app`):
  1. `src/__tests__/services/driveLibrary src/__tests__/services/sync/providers/oauth src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts`
  2. `src/__tests__/components/settings/GoogleDriveFormDisconnect.test.tsx src/__tests__/components/settings/GoogleAccountDialog.test.tsx src/__tests__/components/settings/driveLibraryActions.test.ts src/__tests__/components/DeleteConfirmAlert.test.tsx src/__tests__/store/libraryStoreDriveShelf.test.ts src/__tests__/store/libraryStoreLaunchGate.test.ts src/__tests__/app/library/recent-shelf.test.ts src/__tests__/services/readingWidget.test.ts src/__tests__/services/localsend/devicePrefs.test.ts src/__tests__/services/sync/file/engine-auth-abort.test.ts`
  3. `src/__tests__/app/library` and `src/__tests__/bookshelves`, split if either holds more than 30 files.
  4. The 25 baseline files.
- [ ] **Step 2: Run the grep checks.**
  - `grep -rn "isDriveCopy(" apps/readest-app/src --include=*.ts --include=*.tsx | grep -v __tests__`: only `utils/drive.ts`.
  - `grep -n "purgeDriveCopies" apps/readest-app/src/app/library/page.tsx`: nothing.
  - `grep -rn "removeDriveLibrary(" apps/readest-app/src --include=*.ts --include=*.tsx | grep -v __tests__`: only the definition and the confirmed row in `GoogleDriveForm.tsx`.
- [ ] **Step 3: Ship** per "Shipping a batch".
- [ ] **Step 4: Owner's device checks for R1**, on each device after installing:
  1. The library still shows every Drive book, with its notes and positions.
  2. If the sign-in had expired, Settings > Google Drive says "Google sign-in expired. Reconnect Google Drive." with a Reconnect button. Reconnect, sign in, and check that a Rescan works. Do this after R0 item 5, publishing the OAuth app.
  3. Optional, on Windows only: Disconnect, check that the Drive books leave the shelf, Reconnect, and check that they come back with their notes and positions.

---

## R2: Synced narration plays on Android

Ships alone, or in the same push as R1 if R1 hasn't been pushed yet. Its one task touches only `TTSController.ts`.

### Task 2.1: Give the Drive narration source a streaming path for Android's native player (AUDIO-01)

**Files:**
- Modify: `apps/readest-app/src/services/tts/TTSController.ts:758-779` (`#attachDriveSource`)
- Test:
  - `apps/readest-app/src/__tests__/services/tts/drive-narration-controller.test.ts:185-202`;
  - `apps/readest-app/src/__tests__/services/tts/media-overlay-android-native.test.ts`;
  - `apps/readest-app/src/__tests__/services/tts/media-overlay-client.test.ts`, for a Windows guard.

**Interfaces:**
- Consumes: `NativeNarrationSource.resolvePath?: (href: string) => Promise<string | null>` (NativeNarrationPlayer.ts:16-20).
- Consumes: `NativeNarrationPlayer.loadSource` (:305-351). It accepts an http path when `supportsStreaming` is true, which it is on Android, and passes it to `loadPath`. ExoPlayer streams http (NativeTTSPlugin.kt:855), and cleartext to 127.0.0.1 is allowed (`usesCleartextTraffic`, build.gradle.kts:35 and :87).
- Produces: the Drive source gains `resolvePath`. It returns the same proxied URL as `resolveUrl` and starts the regrant timer.

Why `resolvePath` rather than the roadmap's `resolveTracks`: `resolveTracks` takes precedence on every platform (MediaOverlayClient.ts:344-368), so it would move Windows onto the multi-track path. `resolvePath` is read only by the native player. Windows' element path uses only `resolveUrl` (MediaOverlayClient.ts:398), so Windows doesn't change (Review Focus 6).

- [ ] **Step 1: Write the failing tests**

In `drive-narration-controller.test.ts`, in `a Drive copy with sync narrates through a gdrive source with sentence highlight`, after the `resolveUrl` assertion, add:

```ts
    expect(await source!.resolvePath!('Story [A].m4b')).toBe('http://127.0.0.1:1/proxy/audio');
```

In `media-overlay-android-native.test.ts`, add:

```ts
  it('streams a stream-only source through its proxy path, without loading the file', async () => {
    const loadBlob = vi.fn(async () => {
      throw new Error('Drive audio streams only');
    });
    await setup({
      ...pairedAudiobook,
      loadBlob,
      resolvePath: async () => 'http://127.0.0.1:9/proxy/audio',
    });
    await client.speak(section.ssmlForBlock(0)!, new AbortController().signal).next();
    expect(controlCalls.find((call) => call['action'] === 'load')?.['path']).toBe(
      'http://127.0.0.1:9/proxy/audio',
    );
    expect(loadBlob).not.toHaveBeenCalled();
  });
```

`setup` stubs `Audio` with `ForbiddenAudio`, so any HTML audio would throw.

In `media-overlay-client.test.ts`, add `the element path uses resolveUrl and never resolvePath`. Copy the setup of the test at :232, add `resolvePath: vi.fn(async () => 'http://127.0.0.1:9/proxy/audio')` to its source, play the first block, and expect `resolvePath` not to have been called while `resolveUrl` was.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/tts/drive-narration-controller.test.ts src/__tests__/services/tts/media-overlay-android-native.test.ts src/__tests__/services/tts/media-overlay-client.test.ts`
Expected:
- the controller assertion FAILS: `resolvePath` is undefined;
- the native and Windows tests PASS already, because they test the player and client as they are. They guard the fix rather than drive it.

- [ ] **Step 3: Implement**

```ts
  #attachDriveSource(source: PairedAudiobookDriveSource, narrator: string | undefined): void {
    // One proxied URL serves both players: the element path asks resolveUrl;
    // Android's native player asks resolvePath and streams it (AUDIO-01).
    const proxied = async (href: string): Promise<string | null> => {
      this.#startDriveRegrant();
      const { driveNarrationUrl } = await import('@/services/driveLibrary/narration');
      return await driveNarrationUrl(source.folderId, source.editionKey, href);
    };
    this.ttsMediaOverlayClient.attachSource({
      // ...narrator, textHighlight, voices, voiceId exactly as before...
      resolveUrl: proxied,
      resolvePath: proxied,
      loadBlob: async () => {
        throw new Error('Drive audio streams only');
      },
    });
    this.#startDriveRegrant();
  }
```

- [ ] **Step 4: Run and see them pass**

Run the same command, then all of `src/__tests__/services/tts`, splitting it if it holds more than 30 files.
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/__tests__/services/tts/drive-narration-controller.test.ts apps/readest-app/src/__tests__/services/tts/media-overlay-android-native.test.ts apps/readest-app/src/__tests__/services/tts/media-overlay-client.test.ts
git commit -m "Stream Drive narration through the proxy on Android's native player" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 2.2: Ship R2

- [ ] **Step 1:** Run `src/__tests__/services/tts` (split if needed) and the 25 baseline files.
- [ ] **Step 2:** Ship per "Shipping a batch".
- [ ] **Step 3: Owner's device checks for R2.**
  - On the phone: open a synced Drive copy in the reader and press the headphones. The narrator plays with the sentence highlight, and the mini player stays.
  - Turn the screen off for a minute; playback continues.
  - On Windows: the same book still narrates as before.
  - If the phone still fails, send the logcat lines with `NativeTTS` or `ExoPlayer` (`adb logcat | grep -i -E "nativetts|exoplayer"`). The premise that ExoPlayer streams the 127.0.0.1 proxy is checked here first.

---

## R3: Library freshness

Ships after R1, because it uses R1's scan outcomes and the hidden-shelf flag. One push.

From R3 on, the test code below names its cases and the exact assertions. Write each case in the style of its neighbours in the same test file. R1's tasks show the pattern in full.

### Task 3.1: The library scans on every start and again after a break (OWNER-1)

**Files:**
- Create: `apps/readest-app/src/app/library/hooks/useDriveLibraryAutoScan.ts`. It moves the Drive effect out of `page.tsx:396-418`.
- Modify: `apps/readest-app/src/app/library/page.tsx:396-418`: replace the effect with `useDriveLibraryAutoScan(appService, libraryLoaded);`.
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts`:
  - `:69`, `AUTO_RESCAN_MS`;
  - `:296`, the throttle;
  - `:364-373`, `syncDriveLibrary`'s options.
- Test: `library.test.ts`. Create `apps/readest-app/src/__tests__/app/library/useDriveLibraryAutoScan.test.ts`.

**Interfaces:**
- `syncDriveLibrary(appService, opts?: { force?: boolean; launch?: boolean })`:
  - the first call per app run with `launch: true` that gets past the connection gates skips the throttle;
  - every other automatic call is throttled at `AUTO_RESCAN_MS`, now 30 minutes (it was 12 hours).
- `_resetDriveLaunchScan(): void` is exported for tests only.
- `useDriveLibraryAutoScan(appService: AppService | null, libraryLoaded: boolean): void`. It runs only on Tauri, with a Google grant that can read Drive (as today). It does three things:
  1. on mount, mirror progress (as today), then `syncDriveLibrary(appService, { launch: true })`;
  2. on `visibilitychange` to `visible`, `syncDriveLibrary(appService)`;
  3. on unmount, remove the listener.
- An expired grant still reaches `syncDriveLibrary`, which returns `needs-reconnect` and records it in `useDriveLibraryStore.lastOutcome`. Task 3.2's banner shows that notice.

- [ ] **Step 1: Write the failing tests**

In `library.test.ts`, call `_resetDriveLaunchScan()` in `beforeEach`. Then add:
- `the launch scan skips the throttle once`:
  1. Set `library.lastScanAt` to one minute ago.
  2. `syncDriveLibrary(app, { launch: true })`: `scanDriveLibrary` is called once.
  3. Call it again with `launch: true`: no new call, and the outcome is `ok`.
- `an automatic scan runs again after 30 minutes`:
  1. Set `lastScanAt` to 29 minutes ago: `syncDriveLibrary(app)` doesn't scan.
  2. Set it to 31 minutes ago: it scans.
- `a launch call that stops at a gate does not use up the launch scan`:
  1. Mock `not-connected` and call with `launch: true`.
  2. Mock connected and call with `launch: true` again: it scans although `lastScanAt` is one minute old.
- Change the existing `throttles automatic rescans for 12 hours unless forced` (:349) to 30 minutes, title included.

`useDriveLibraryAutoScan.test.ts` mocks `@/services/driveLibrary/library` (`syncDriveLibrary`, `mirrorDriveProgress`), `getGoogleConnectionState` and `isTauriAppPlatform`. Cases:
- `scans with launch on mount when Drive is readable`: expect `syncDriveLibrary` to have been called with `(appService, { launch: true })`.
- `scans again when the app comes back to the front`:
  1. Set `document.visibilityState` to `'visible'` with `Object.defineProperty(document, 'visibilityState', { value: 'visible', configurable: true })`.
  2. Dispatch `new Event('visibilitychange')`.
  3. Expect a second call with `(appService)` only.
- `does nothing without a Drive-readable grant`.
- `stops listening after unmount`.

- [ ] **Step 2: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/library.test.ts src/__tests__/app/library/useDriveLibraryAutoScan.test.ts`
Expected: FAIL.

- [ ] **Step 3: Implement**

In `library.ts`:

```ts
// Automatic scans: one at every app start, then at most every 30 minutes (OWNER-1).
const AUTO_RESCAN_MS = 30 * 60 * 1000;
let launchScanDone = false;
/** Tests only. */
export const _resetDriveLaunchScan = (): void => {
  launchScanDone = false;
};
```

The throttle at :296 becomes:
```ts
  const launchScan = launch && !launchScanDone;
  if (!force && !launchScan && folder.lastScanAt && Date.now() - folder.lastScanAt < AUTO_RESCAN_MS) {
    ...the existing ok return...
  }
  if (launch) launchScanDone = true;
```

Thread `launch` through `runDriveSync(appService, force, launch)` and `syncDriveLibrary`. `inflight` still dedupes: a launch call that joins a running scan just waits for it.

Then:
1. Move the effect body into the hook unchanged, except for the launch option.
2. Add the `visibilitychange` listener in a second `useEffect` with the same guards.
3. In page.tsx, keep the imports the hook no longer needs only if something else uses them. `syncDriveLibrary` and `mirrorDriveProgress` move to the hook.

- [ ] **Step 4: Run and see them pass**

Run the same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/app/library/hooks/useDriveLibraryAutoScan.ts apps/readest-app/src/app/library/page.tsx apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts apps/readest-app/src/__tests__/app/library/useDriveLibraryAutoScan.test.ts
git commit -m "Scan the Drive library at every start and again after 30 minutes" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3.2: A scan banner in the library, with the failure notice (UI-13, OWNER-1)

**Files:**
- Create: `apps/readest-app/src/app/library/components/DriveScanBanner.tsx`
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts`: export `cancelDriveScan()`.
- Modify: `apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts:93`: drop the `Scanning Google Drive…` toast.
- Modify: `apps/readest-app/src/app/library/page.tsx`: render the banner directly under `<LibraryHeader …/>` (:2023), on Tauri only.
- Test: create `apps/readest-app/src/__tests__/app/library/DriveScanBanner.test.tsx`; modify `driveLibraryActions.test.ts`.

**Interfaces:**
- Produces:
  ```ts
  export type DriveScanBannerModel =
    | { kind: 'scanning'; text: string }
    | { kind: 'failed'; text: string; action: 'reconnect' | 'retry' }
    | null;
  export const driveScanBanner: (
    s: { scanning: boolean; foldersVisited: number; lastOutcome: DriveSyncOutcome | null },
    _: TranslationFunc,
  ) => DriveScanBannerModel;
  ```
- Produces: `cancelDriveScan(): void`, in library.ts. It aborts the running scan through the generation, as `hideDriveLibrary` does, and hides nothing. The scan then ends as `cancelled`.
- `DriveScanBanner` props: `{ onReconnect: () => void; onRetry: () => void }`.
  - On the page, `onReconnect` opens the account dialog (`setShowGoogleAccount(true)`, as Import does).
  - `onRetry` calls `runDriveLibrarySync(appService, _)`.
- Texts:
  - scanning: `_('Scanning Google Drive… {{count}} folders', { count })`, with a `_('Cancel')` button;
  - `needs-reconnect`: `driveScanErrorMessage(_, 'needs-reconnect')`, with `_('Reconnect')`;
  - `error`: `driveScanErrorMessage(_, kind)`, with `_('Try again')`.
- Every other outcome shows nothing, including `not-member`: the Settings row explains that one (Task 1.11). A dismiss button (`aria-label={_('Dismiss')}`) hides the banner until the next outcome.
- Style it as DESIGN.md's Banner (DESIGN.md:35 and :1081): inline, under the header, persistent, never a toast. Follow AGENTS.md's e-ink rules for the borders.

- [ ] **Step 1: Write the failing tests**
  - Pure-function cases:
    - scanning with 42 folders gives `{ kind: 'scanning', text: 'Scanning Google Drive… 42 folders' }`;
    - `needs-reconnect` gives action `reconnect`;
    - `{ status: 'error', kind: 'offline' }` gives action `retry` with the offline line;
    - `ok`, `cancelled`, `not-member`, `no-folder` and `null` give `null`.
  - Render cases:
    - Cancel calls `cancelDriveScan` (mock the library module);
    - Reconnect calls `onReconnect`;
    - Dismiss hides the banner, and a new `lastOutcome` shows it again.
  - In `driveLibraryActions.test.ts`, `runDriveLibrarySync` no longer toasts `Scanning Google Drive…`. It still toasts the outcome.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/app/library/DriveScanBanner.test.tsx src/__tests__/components/settings/driveLibraryActions.test.ts`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified, reading `useDriveLibraryStore` for `scanning`, `foldersVisited` and `lastOutcome`.
- [ ] **Step 4: Run and see them pass.** Then run `src/__tests__/app/library`, split if it holds more than 30 files.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/app/library/components/DriveScanBanner.tsx apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/components/settings/integrations/driveLibraryActions.ts apps/readest-app/src/app/library/page.tsx apps/readest-app/src/__tests__/app/library/DriveScanBanner.test.tsx apps/readest-app/src/__tests__/components/settings/driveLibraryActions.test.ts
git commit -m "Show Drive scan progress and failures in a library banner" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3.3: Replaced covers reach the shelf (VAULT-19)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/types.ts`:
  - `:51-54`, `DriveCover` gains `modifiedTime?` and `md5Checksum?`;
  - `:136-146`, `DriveScanCache` gains `coverStamps?: Record<string, string>`, keyed by book folder ID.
- Modify: `apps/readest-app/src/services/driveLibrary/scanner.ts:72-75` (`toCover` copies both fields)
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts`:
  - `:88-176`, `applyDriveScan` queues stale covers;
  - `:233-269`, `fetchCovers` overwrites and returns what it wrote;
  - `:320-345`, the stamps are saved with the cache.
- Test: `library.test.ts`, `scanner.test.ts`

**Interfaces:**
- `coverStampFor(book: DriveBook): string | null`:
  - with `book.cover`: `cover:${fileId}|${modifiedTime ?? ''}|${md5Checksum ?? ''}`;
  - else, for the first `single` audio edition's M4B: `m4b:${fileId}|${mp4StampFor(track)}`;
  - else `null`.
- `applyDriveScan` queues a cover when `stamp && (!stub.coverHash || prev?.coverStamps?.[folderId] !== stamp)`. The first scan after this update has no `coverStamps`, so it fetches every cover once. That is how covers replaced before the update get fixed.
- `fetchCovers(...)` returns `Promise<Set<string>>`: the folder IDs whose cover it wrote. It always writes a queued cover, without the `exists` check.
- The new cache's `coverStamps` keeps the previous stamp of each folder still in the scan, then sets the new stamp of each folder written. A failed fetch keeps the old stamp, so the next scan tries again.

The other caches were checked on 2026-12-13, and none keys a Drive file by name:
- the MP4 facts are keyed by file ID and `modifiedTime|size|md5` (`scanCache.ts:44-55`);
- the EPUB copies carry a `modifiedTime` and `md5Checksum` stamp (`editions.ts:63`);
- the sync files are read by file ID from the newest scan in each app session.

So only covers needed this fix.

- [ ] **Step 1: Write the failing tests**
  - `scanner.test.ts`: a book's `cover` carries its image's `modifiedTime` and `md5Checksum`.
  - `library.test.ts`, on `applyDriveScan`:
    - `a replaced cover file is fetched again`: same `fileId`, new `modifiedTime`, the stub has a `coverHash`, and `prev.coverStamps` holds the old stamp. The stub's hash is in `coversNeeded`.
    - `an unchanged cover is not fetched again`.
    - `the first scan after the update fetches every cover once`: `prev` has no `coverStamps`.
    - `a book whose cover moved from M4B art to an image file is fetched again`.
  - `library.test.ts`, on `syncDriveLibrary`:
    - `a refetched cover overwrites cover.png and records its stamp`: the fake file holds old bytes; after the scan it holds the new bytes, and the saved cache's `coverStamps[folderId]` is the new stamp.
    - `a failed cover fetch keeps the old stamp`.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/library.test.ts src/__tests__/services/driveLibrary/scanner.test.ts`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified.
  - `computeCoverHash` hashes the new file, so `coverHash` changes, and `BookCover` regenerates its thumbnail: `BookCover.tsx:48` keys the thumbnail on `coverHash`.
  - Leave `coverImageUrl` as it is. Step 6 checks on the devices whether the WebView shows a stale image.
- [ ] **Step 4: Run and see them pass.** Then run all of `src/__tests__/services/driveLibrary`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/types.ts apps/readest-app/src/services/driveLibrary/scanner.ts apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts apps/readest-app/src/__tests__/services/driveLibrary/scanner.test.ts
git commit -m "Refetch a Drive cover when its file changes" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

- [ ] **Step 6: Device check, during the R3 ship.** Replace one book's cover in the Vault, keeping the same name, then Rescan. If the shelf still shows the old picture after the thumbnail changes, the WebView cached the URL.
  - In that case, append `?v=${coverHash}` to `coverImageUrl` in `fetchCovers`, with a test that the URL changes when the hash does. Commit it before pushing R3.

### Task 3.4: A failed Sync folder listing keeps the previous sync files (VAULT-11)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/types.ts:84-107`: `DriveBook.syncListingFailed?: boolean`.
- Modify: `apps/readest-app/src/services/driveLibrary/scanner.ts:284-287`
- Modify: `apps/readest-app/src/services/driveLibrary/library.ts`: add `keepPreviousSyncFiles`, used in `runDriveSync` before `applyDriveScan` and `saveScanCache`.
- Test: `scanner.test.ts`, `library.test.ts`

**Interfaces:**
- Produces: `keepPreviousSyncFiles(scan: DriveScanResult, prev: DriveScanCache | null): DriveScanResult`. It gives each book with `syncListingFailed` the previous scan's `syncFiles` for the same folder, or `[]` if there is none.
- The merged result is what `applyDriveScan` and `saveScanCache` get, so narration keeps reading the sync files.
- The scanner's Sync listing follows VAULT-10's rule from Task 1.6:
  - a sign-in failure, a 401 or anything that is not a `DriveApiError` stops the scan;
  - any other `DriveApiError` sets `syncListingFailed`, and pushes the Sync folder's ID to `failedFolderIds` and its message to `errorMessages`.
  - The scan then saves `partial` (Task 1.5), and the banner shows nothing for it. Settings shows "Some Google Drive folders could not be read."

- [ ] **Step 1: Write the failing tests**
  - `scanner.test.ts`:
    - `a failed Sync listing marks the book and records the folder`: the Sync folder's listing throws `new DriveApiError(503, 'Drive list failed (503)')`. Expect `book.syncListingFailed === true`, the Sync folder's ID in `failedFolderIds`, and the book still in `books`.
    - `a sign-in failure in a Sync listing stops the scan`.
  - `library.test.ts`, on `keepPreviousSyncFiles`:
    - it copies the previous files only for flagged books;
    - a flagged book with no previous scan gets `[]`;
    - unflagged books are untouched.
  - `library.test.ts`: `a scan with a failed Sync listing keeps the narration files in the saved cache`.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/scanner.test.ts src/__tests__/services/driveLibrary/library.test.ts`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see them pass.** Then run all of `src/__tests__/services/driveLibrary`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/types.ts apps/readest-app/src/services/driveLibrary/scanner.ts apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/__tests__/services/driveLibrary/scanner.test.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts
git commit -m "Keep a book's previous sync files when its Sync folder can't be listed" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3.5: "Remove offline copies" in the picker and the book menu (UI-07, the rest)

**Files:**
- Modify: `apps/readest-app/src/app/library/utils/driveCopies.ts`: add `removeDriveCopies`.
- Modify: `apps/readest-app/src/services/driveLibrary/state.ts`: add `clearCopyStamps`, next to `setCopyStamp` (:119-128).
- Modify: `apps/readest-app/src/app/library/components/DriveEditionPicker.tsx:326-328`: add a row at the end of the Read list.
- Modify: `apps/readest-app/src/app/library/utils/libraryUtils.ts:1396-1404` (`getBookContextMenuItemIds`), `apps/readest-app/src/app/library/components/BookshelfItem.tsx` (the menu item and its handler).
- Test: create `apps/readest-app/src/__tests__/app/library/driveCopies.test.ts`. Modify `apps/readest-app/src/__tests__/app/library/book-context-menu.test.ts`.

**Interfaces:**
- `removeDriveCopies(appService: AppService, stub: Book): Promise<void>` runs `purgeDriveCopies(appService, stub)`, then `clearCopyStamps(appService, stub.hash)`. The stub, its positions in `state.json` and the Drive files stay.
- `clearCopyStamps(appService, stubHash): Promise<void>` sets `copies` to `undefined` through `updateBookState`.
- `getBookContextMenuItemIds(book, opts)`: `opts.driveCopies?: boolean`. It pushes `'removeOfflineCopies'` when `isDriveBook(book) && opts?.driveCopies`. `BookshelfItem` computes the flag as `library.some((b) => b.driveBook === book.hash && !b.deletedAt)`.
- The picker row: `EditionRow` is a `<button>`, so the action can't be nested inside an EPUB row. It is its own row, shown when `model.epubs.some((o) => o.offline)`, titled `_('Remove offline copies')`.
- The picker row and the menu item open the same confirm:
  - title: `_('Remove offline copies?')`
  - message: `_('Deletes the downloaded copies of this book, with their highlights and notes, from this device. The book stays in your library and in Google Drive.')`
  - confirm button: `_('Remove')`
  - After `removeDriveCopies`, the picker reloads its model.

- [ ] **Step 1: Write the failing tests**
  - `driveCopies.test.ts`:
    - `removeDriveCopies removes the copies, keeps the stub and the audio positions`: seed `state.json` with an audio position and a copy stamp. Afterwards the position is still there and the copy stamp is gone.
  - Context menu ids:
    - a Drive book with `driveCopies: true` has `'removeOfflineCopies'`;
    - with `false`, or for a local book, it doesn't.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/app/library/driveCopies.test.ts src/__tests__/app/library/book-context-menu.test.ts`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see them pass.** Then run `src/__tests__/app/library`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/app/library/utils/driveCopies.ts apps/readest-app/src/services/driveLibrary/state.ts apps/readest-app/src/app/library/components/DriveEditionPicker.tsx apps/readest-app/src/app/library/utils/libraryUtils.ts apps/readest-app/src/app/library/components/BookshelfItem.tsx apps/readest-app/src/__tests__/app/library/driveCopies.test.ts apps/readest-app/src/__tests__/app/library/book-context-menu.test.ts
git commit -m "Add a confirmed Remove offline copies action for Drive books" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3.6: A start with no Vault change skips the full scan (FEAT-19)

**Added on 2026-12-14, after the plan was approved. It waited for the owner's OK, which came on 2026-12-19 ("Include it (Recommended)").** On 2026-12-13 the owner moved FEAT-19 into Phase 1 ("Drive changes list: this is important"), next to OWNER-1, so that a scan on every start costs little. Build it after Task 3.5 and before Task 3.7. It builds on Tasks 3.1, 3.3 and 3.4, and on R1's Tasks 1.4, 1.5, 1.7 and 1.13.

**What changes:** after Task 3.1, every start runs a full scan. A full scan lists every folder of the Vault, so it gets slower as the Vault grows. Drive's changes list answers in one request whether anything changed since the last full scan, so an automatic run asks it first:
- If nothing relevant changed, no scan runs and no "Scanning Google Drive…" banner shows. The run ends `ok` with the shelf's book count, counted as the throttle's return counts it (`library.ts:297-300`), and `hadErrors: false`.
- Otherwise the full scan runs, exactly as before.

**Rules.** They keep the full scan as the only code that builds the shelf. That way R1's safety rules and Tasks 3.3 and 3.4 stay in one place.
1. The changes list only decides whether the full scan runs. It never edits the shelf, the scan cache or a stub.
2. A scan the user starts (Import → Google Drive, or Rescan) always runs the full scan. It skips only the check: it still reads `changes.json`, clears the token before the shelf changes (rule 4), and keeps `checksOff` (rule 6).
3. An automatic run (Task 3.1's start run, or a run after the 30-minute throttle) runs the full scan if any of these holds:
   - `changes.json` is missing or unreadable, or its `token` is null;
   - one of its keys doesn't match:
     - `accountKey` must equal `md5Fingerprint(connection.accountLabel)` (`@/utils/md5`); a missing label never matches;
     - `rootKey` must equal the library's `folderId`;
     - `scannerVersion` must equal `DRIVE_SCANNER_VERSION`;
     - `scannedAt` must equal the scan cache's `scannedAt`;
   - `checksOff` is set;
   - `watch.rootOwnedByMe` is false and `CHANGES_FOR_MEMBERS` is false (Step 1);
   - `fullScanAt` is more than 24 hours old (the daily safety net, rule 6);
   - the check finds a relevant change, or more than 10 pages of changes;
   - the check fails in any way. The full scan then reports any error itself, as set up in Task 1.5.
4. The full scan reads the start token (`getStartPageToken`) before `scanDriveLibrary`. A failed read gives `null` and doesn't stop the scan.
   - A scan that fails or is cancelled before the token-clearing write below has changed nothing. The stored `changes.json` stays as it is, because it still matches the shelf and the scan cache.
   - Just before `saveLibrary` (:325) changes the shelf, every full scan saves `changes.json` with `token: null`. That is the stored file with its token cleared. When there is none, or it couldn't be read, it is a file whose `scannedAt` is 0, which never matches. If that save fails, the scan stops with an error, and the shelf stays as it was. A scan that stops after this write leaves `token: null`, so the next automatic run scans.
   - The new token is saved only after `saveScanCache` and `saveLibrarySettings` succeed, and only for a complete scan. A partial scan (any `failedFolderIds`, Task 3.4's Sync folders included) saves `token: null` instead, so the next automatic run scans again.
   - Covers don't affect the token. A book whose source has no art, such as a single M4B without embedded art, stays queued at every full scan (Task 3.3), so tying the token to covers would make every start scan. A cover that failed to download is fetched again at the next full scan: after a relevant change, at the daily scan, or on Rescan.
5. If the run's generation was aborted during the check (`hideDriveLibrary` or `removeDriveLibrary` ran), the run returns `cancelled` and saves nothing.
6. **The daily scan also checks the checks.** Take a run that scans only because `fullScanAt` is old. It first runs the check. Suppose the check says "unchanged" and the scan is complete, but `sameWatchSet` finds that the new scan's watch set differs from the stored one. (A partial scan never counts: a folder that failed to list drops its children from the watch set.) Either a change landed between the check and the scan, or the check missed one. To tell them apart, check again from the token the first check returned, against both watch sets (`mergeWatchSets(stored.watch, scan.watch)`):
   - If this second check finds a relevant change, or fails, nothing more is saved. The next daily scan compares again.
   - If it finds nothing relevant, the check missed a change:
     - save `checksOff: true`, and call `console.warn('[drive-library] the changes list missed a change; full scans from now on')`;
     - from then on, every automatic run on this device scans, as after Task 3.1;
     - full scans keep `checksOff`, and only a new `DRIVE_SCANNER_VERSION` drops it.
7. A Rescan that arrives while an automatic run is in flight joins it only if that run is forced, or has already started its full scan. Otherwise that run may only check, so the Rescan waits for it, then runs a forced full scan. That chain becomes the in-flight run, so a second Rescan, or an automatic run, joins it.

**API calls**, read in Google's Drive v3 reference on 2026-12-14:
- `GET https://www.googleapis.com/drive/v3/changes/startPageToken?supportsAllDrives=true` returns `{ startPageToken }`.
- `GET https://www.googleapis.com/drive/v3/changes` with these parameters:
  - `pageToken`;
  - `pageSize=1000`, `spaces=drive`;
  - `includeRemoved=true`, `restrictToMyDrive=false`;
  - `supportsAllDrives=true`, `includeItemsFromAllDrives=true`;
  - `fields=nextPageToken,newStartPageToken,changes(changeType,removed,fileId,file(parents,shortcutDetails/targetId))`.
- Follow `nextPageToken`. The last page carries `newStartPageToken`, which is the next stored token. The reference says tokens don't expire.
- Both calls go through `getJson` (`driveApi.ts:234-260`), so they get its retries and its 401 refresh. The app's drive.readonly scope covers both.
- The docs don't say:
  - whether a member gets changes for a folder that was shared with them (Step 1 checks this);
  - whether the `fields` mask works on `changes.list`. The device check covers it: if the mask fails, every check fails, and the banner shows at every start;
  - the status of a rejected token. Rule 3 doesn't need it, because any failure runs the full scan.

**Relevance.** A change is relevant if any of these holds:
1. `fileId` is a key of `watch.items`. This covers an edit, rename, re-upload, trash, move-out or removal of anything the scan saw, the root included.
2. One of `file.parents` is in `watch.folders`. This covers a new file, folder, cover or Sync file, and a move-in.
3. `file.shortcutDetails.targetId` is a key of `watch.items`.
4. `changeType` is `'drive'` and `removed` is true.

Everything else is ignored, including changes inside auxiliary folders, which the scanner doesn't walk (`scanner.ts:274-276`). A false alarm only costs one full scan.

**Known limits.**
- These devices keep scanning at every start, as after Task 3.1:
  - a device where a folder keeps failing to list, because rule 4 then saves `token: null` after every scan;
  - members' devices, until Step 1 passes;
  - every device, if the Vault is in a shared drive. Drive leaves `ownedByMe` unset there, so `rootOwnedByMe` is false, and only `CHANGES_FOR_MEMBERS` turns the check on.
- A cover that failed to download shows up at the next full scan (rule 4): at most a day later, or at once on Rescan.

**Files:**
- Modify `apps/readest-app/src/services/driveLibrary/driveApi.ts`:
  - `getFile` (:143-149) asks for `` `${FILE_FIELDS},ownedByMe` ``. `FILE_FIELDS` and `LIST_FIELDS` (:25-27) stay as they are, so folder listings don't fetch it, and the exact-fields test at `driveApi.test.ts:64-65` still passes;
  - add `CHANGE_FIELDS` next to `LIST_FIELDS` (:27);
  - add a `changesUrl` next to `filesUrl` (:116);
  - add `getStartPageToken()` and `listChanges(pageToken)` after `getFile` (:143-149).
- Modify `apps/readest-app/src/services/driveLibrary/types.ts`:
  - `DriveFile` gains `ownedByMe?: boolean`;
  - `DriveScanResult` (:109-117) gains `watch?: DriveWatchSet`;
  - add `DriveWatchSet`, `DriveChange` and `DriveChangesFile`.
- Modify `apps/readest-app/src/services/driveLibrary/scanner.ts`:
  - `walk` (:252-299) collects the watch set, including the Sync listing (:284-287);
  - `rootOwnedByMe` is `ownedByMe === true` on the resolved root: on `rootMeta` (:216) when the root isn't a shortcut, else on the target that :219 fetches. Keep that `getFile` result, not only its name;
  - the return (:310-317) adds `watch`.
- Create `apps/readest-app/src/services/driveLibrary/changes.ts`. It also holds `DRIVE_SCANNER_VERSION`, so that the scanner mock in `library.test.ts` (:32), which exports only `scanDriveLibrary`, needs no change.
- Modify `apps/readest-app/src/services/driveLibrary/library.ts`:
  - `runDriveSync` (:280-355): the check, the token steps, and `watch` stripped before `saveScanCache` (:331-338);
  - `syncDriveLibrary` (:364-372): rule 7;
  - `removeDriveLibrary` (:419-444): also deletes `changes.json`, `.bak` and `.corrupt`, as Task 1.13 does for the other files.
- Test:
  - create `apps/readest-app/src/__tests__/services/driveLibrary/changes.test.ts`;
  - modify `driveApi.test.ts`, `scanner.test.ts` and `library.test.ts`;
  - modify `driveTestUtils.ts`: add `watchOf(folders: string[], items: Record<string, string> = {}, rootOwnedByMe = true): DriveWatchSet`. A test scan that should store a token passes `scanOf(books, { watch: watchOf(...) })`: `scanOf` (:88-99) already spreads its overrides.

**Interfaces:**
```ts
// types.ts
export interface DriveWatchSet {
  /** Every folder the scan listed (walked folders and Sync folders), by effective ID. */
  folders: string[];
  /**
   * Every child of those folders, both root IDs, and each shortcut's target, with a stamp:
   * a folder's is its name; a file's is `${name}|${modifiedTime ?? ''}|${md5Checksum ?? ''}|${size ?? ''}`;
   * a shortcut's target's is ''.
   */
  items: Record<string, string>;
  /** The resolved root's `ownedByMe`. */
  rootOwnedByMe: boolean;
}
export interface DriveChange {
  changeType?: string;
  removed?: boolean;
  fileId?: string;
  file?: { parents?: string[]; shortcutDetails?: { targetId?: string } };
}
export interface DriveChangesFile {
  version: 1;
  token: string | null;
  accountKey: string;
  rootKey: string;
  scannerVersion: number;
  /** The `scannedAt` of the scan cache this token belongs to. */
  scannedAt: number;
  /** When the last full scan finished. */
  fullScanAt: number;
  watch: DriveWatchSet;
  checksOff?: true;
}

// driveApi.ts (DriveApi)
getStartPageToken(): Promise<string>;
listChanges(pageToken: string): Promise<{
  changes: DriveChange[];
  nextPageToken?: string;
  newStartPageToken?: string;
}>;

// changes.ts
export const DRIVE_CHANGES_PATH = 'drive-library/changes.json'; // base dir DRIVE_LIBRARY_BASE_DIR
export const CHANGES_FOR_MEMBERS = false; // true only if Step 1 passed
export const FULL_SCAN_MAX_AGE_MS = 24 * 60 * 60 * 1000;
/** Raise it whenever the scanner's output, or how `applyDriveScan` builds the shelf, changes (Task 6.4 does). */
export const DRIVE_SCANNER_VERSION = 1;
export const loadDriveChanges: (store: TextStore) => Promise<DriveChangesFile | null>; // readJsonFile (Task 1.13)
export const saveDriveChanges: (store: TextStore, file: DriveChangesFile) => Promise<void>; // writeJsonFile
export const isRelevantChange: (change: DriveChange, watch: DriveWatchSet) => boolean;
export type ChangeCheck = { kind: 'unchanged'; token: string } | { kind: 'changed' };
/** Pages through the changes since `token`. Any request failure rejects. */
export const checkDriveChanges: (
  api: Pick<DriveApi, 'listChanges'>,
  token: string,
  watch: DriveWatchSet,
) => Promise<ChangeCheck>;
export const sameWatchSet: (a: DriveWatchSet, b: DriveWatchSet) => boolean;
/** Every folder and item of both sets, with `a`'s `rootOwnedByMe`. */
export const mergeWatchSets: (a: DriveWatchSet, b: DriveWatchSet) => DriveWatchSet;
```

- [ ] **Step 1 (owner action, optional): does Drive report Vault changes to a member?**

Only a member account can answer this. If you have none at hand, skip this step: `CHANGES_FOR_MEMBERS` stays `false`. Your own account still gets quick starts, and members' devices keep scanning at every start, as after Task 3.1.
1. In a browser, sign in to a member account: a Google account that the Vault folder is shared with and that doesn't own it.
2. Open `https://developers.google.com/workspace/drive/api/reference/rest/v3/changes/getStartPageToken`. In its "Try this method" panel, set `supportsAllDrives` to true and run it. Copy the `startPageToken`.
3. From your own account, upload any small file into one book folder in the Vault.
4. As the member, open `https://developers.google.com/workspace/drive/api/reference/rest/v3/changes/list`. Run it with these values:
   - `pageToken`: the copied token;
   - `restrictToMyDrive`: false, `includeRemoved`: true;
   - `supportsAllDrives`: true, `includeItemsFromAllDrives`: true.
5. **Passed:** the response lists a change whose `file.name` is the new file's name. Tell your session, and the implementer sets `CHANGES_FOR_MEMBERS = true`. **Failed:** nothing to change.
6. Delete the test file from the Vault.

- [ ] **Step 2: Write the failing tests**

`driveApi.test.ts`, with the fake fetch its neighbours use:
- `getStartPageToken asks for the start token`: one GET to `…/drive/v3/changes/startPageToken?supportsAllDrives=true` with the Bearer. It returns the `startPageToken`.
- `listChanges sends the changes query`: the URL's parameters are exactly the ones listed under "API calls". It returns `changes`, `nextPageToken` and `newStartPageToken`.
- `getFile asks for ownedByMe`: its `fields` parameter ends with `,ownedByMe`. The listing test at :64-65 stays as it is.

`scanner.test.ts`, on `scanDriveLibrary` with its fake API:
- `the scan returns its watch set`:
  - `folders` holds the root, the walked subfolders and a book's Sync folder, by effective ID;
  - `items` holds every child of those folders with its stamp, a shortcut's own ID and its target's ID, and both root IDs;
  - an auxiliary folder is an item, but its children are not;
  - `rootOwnedByMe` is the resolved root's `ownedByMe`.
- `a folder's stamp is its name, a file's has its modifiedTime, md5 and size`.

`changes.test.ts`, with an in-memory `TextStore` and a fake `listChanges`:
- `isRelevantChange` (a `test.each`):
  - relevant: a known `fileId`, a known parent, a known shortcut target, a removed drive;
  - not relevant: an unknown file in an unknown folder, and a new file inside an auxiliary folder.
- `no relevant change gives unchanged with the new start token`: two pages, the second with `newStartPageToken: 't2'`. Expect `{ kind: 'unchanged', token: 't2' }`.
- `stops at the first relevant change`: page 1 holds a relevant change. Expect `{ kind: 'changed' }` and one call.
- `more than 10 pages counts as changed`: every page has a `nextPageToken`. Expect `{ kind: 'changed' }` and exactly 10 calls.
- `a failing request rejects`.
- `sameWatchSet compares the content, not the order`:
  - true for the same content, and for the same content with folders and items in another order;
  - false for each of these: an added item, a removed folder, a changed stamp, a different `rootOwnedByMe`.
- `mergeWatchSets keeps every folder and item of both sets`.
- `saveDriveChanges, then loadDriveChanges, gives the same file`. A file of another `version` reads as null.

`library.test.ts`:
1. Add `getStartPageToken: vi.fn(async () => 'start-1')` and `listChanges: vi.fn()` to the shared `api` mock (:232). Task 3.1's launch tests then keep passing unchanged: their store has no `changes.json`, so the launch run still scans.
2. Add a helper that writes a scan cache and a matching `changes.json`:
   - `token: 't1'`;
   - `accountKey: md5Fingerprint('member@example.com')`, from `CONNECTED.accountLabel`;
   - `rootKey: 'root'`;
   - `scannerVersion: DRIVE_SCANNER_VERSION`, and `scannedAt` equal to the written cache's;
   - `fullScanAt: Date.now()`. The daily tests set it to 25 hours ago;
   - `watch: watchOf(['root'])`, so `rootOwnedByMe` is true.
3. Add these cases. A case whose full scan should store a token gives `scanDriveLibrary` a scan with a watch set: `scanOf(books, { watch: watchOf(...) })`.
- `an automatic run with no relevant change doesn't scan`:
  - `listChanges` returns no relevant change and `newStartPageToken: 't2'`;
  - expect `scanDriveLibrary` not called, the outcome `ok` with the shelf's count, the stored token `'t2'`, a new `lastScanAt`, and `scanning` never set to true.
- `a launch run checks instead of scanning`: with `lastScanAt` one minute old and no relevant change, `syncDriveLibrary(app, { launch: true })` calls `listChanges` and not `scanDriveLibrary`.
- `a relevant change runs the full scan and stores the token read before it`:
  - `getStartPageToken` is called before `scanDriveLibrary` (`invocationCallOrder`);
  - afterwards the token is `'start-1'`, and `scannedAt` equals the new cache's.
- `a forced run always scans`: `listChanges` is not called.
- `a forced scan keeps checksOff`: start from a file with `checksOff: true`, then run a forced scan. Expect `checksOff: true` in the new file, and the next automatic run (with `lastScanAt` old) scans without calling `listChanges`.
- `a failed save on the unchanged path runs the full scan`: the check finds nothing relevant, and the first write of `changes.json` rejects. Expect `scanDriveLibrary` called once.
- `any check failure runs the full scan`: `listChanges` rejects with `new DriveApiError(400, 'Drive changes failed (400)')`.
- `a key that doesn't match runs the full scan`: a `test.each` over `accountKey`, `rootKey`, `scannerVersion` and `scannedAt`.
- `members don't check unless CHANGES_FOR_MEMBERS is on`: with `rootOwnedByMe: false`, `listChanges` is not called.
- `the daily scan turns checks off when it finds a change the check missed`:
  - `fullScanAt` is 25 hours old; both checks report nothing relevant; the scan's watch set has one more item;
  - expect `checksOff: true`;
  - the next automatic run (with `lastScanAt` old) scans without calling `listChanges`.
- `a change between the daily check and its scan doesn't turn checks off`: as above, but the second check finds a relevant change. Expect no `checksOff`, and the token `'start-1'`.
- `a partial daily scan doesn't turn checks off`: as in the checks-off case, but the scan has a failed folder. Expect no `checksOff`, no second check, and `token: null`.
- `a daily scan with no change keeps checks on`: `fullScanAt` is 25 hours old, the check reports nothing relevant, and the scan's watch set equals the stored one. Expect one check, no `checksOff`, and the token `'start-1'`.
- `a scan that fails before the shelf changes keeps changes.json`: the check finds a relevant change, then `scanDriveLibrary` rejects. Expect `changes.json` unchanged, its token still `'t1'`.
- `a partial scan stores no token`: the scan has a failed folder. Expect `token: null`.
- `a cover that wasn't written doesn't stop the token`: `fetchMock` fails a queued cover. Expect the token `'start-1'`.
- `the token is cleared before the shelf changes`: start from a valid `changes.json`, then run a forced scan. Wrap the fake app service's `saveLibraryBooks`: when it is called, the stored `changes.json` already holds `token: null`.
- `a removal during the token-clearing write puts no Drive book back`: hold that write of `changes.json`, call `removeDriveLibrary`, then release the write. Expect no Drive books on the shelf, and the outcome `cancelled`. The released write may leave a `changes.json` with `token: null`, which never matches again, so don't assert an empty file list.
- `a failed final save keeps the outcome ok`: the last write of `changes.json` rejects. Expect the outcome `ok`, and the stored token still `null`.
- `a check saves nothing after the library was hidden`: `hideDriveLibrary` runs while `listChanges` is pending. Expect `changes.json` unchanged and the outcome `cancelled`.
- `a Rescan during a check still scans`:
  - start an automatic run with `listChanges` pending, then call `syncDriveLibrary(app, { force: true })`;
  - release `listChanges` with no relevant change;
  - expect `scanDriveLibrary` called once.
- `a second Rescan and an automatic run join the chained scan`: as above, but hold `scanDriveLibrary`. While it is pending, call `syncDriveLibrary(app, { force: true })` and `syncDriveLibrary(app)`. Release it. `scanDriveLibrary` was called once. The two Rescans and the automatic call made during the scan resolve to the same outcome. The first automatic call resolves to its own unchanged `ok`.
- `a Rescan during an automatic full scan joins it`:
  - start an automatic run whose check finds a relevant change, with `scanDriveLibrary` pending, then call `syncDriveLibrary(app, { force: true })`;
  - release the scan;
  - expect `scanDriveLibrary` called once, and both calls resolve to the same outcome.
- `removeDriveLibrary deletes changes.json and its backups`.

- [ ] **Step 3: Run and see them fail**

Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/driveApi.test.ts src/__tests__/services/driveLibrary/scanner.test.ts src/__tests__/services/driveLibrary/changes.test.ts src/__tests__/services/driveLibrary/library.test.ts`
Expected: FAIL.

- [ ] **Step 4: Implement**

1. In `driveApi.ts`, `listChanges` builds its query as `listChildren` does (:124-132), and returns one page. `checkDriveChanges` does the paging.
2. In `scanner.ts`, build the watch set inside `walk` and the Sync listing, and return it.
3. Write `changes.ts` to the interfaces above.
4. In `runDriveSync`, after the gates and Task 3.1's throttle, and before `status.setScanning(true)`:
   ```ts
   const textStore = appTextStore(appService);
   const api = createDriveApi();
   const accountKey = connection.accountLabel ? md5Fingerprint(connection.accountLabel) : '';
   let stored: DriveChangesFile | null = null;
   let checked: ChangeCheck | null = null;
   let daily = false;
   try {
     stored = await loadDriveChanges(textStore); // a forced run reads it too (rule 2)
     const cache = stored ? await loadScanCache(textStore) : null;
     const usable =
       !force && !!stored?.token && !stored.checksOff && !!accountKey &&
       stored.accountKey === accountKey && stored.rootKey === folder.folderId &&
       stored.scannerVersion === DRIVE_SCANNER_VERSION && stored.scannedAt === cache?.scannedAt &&
       (CHANGES_FOR_MEMBERS || stored.watch.rootOwnedByMe);
     daily = usable && Date.now() - stored!.fullScanAt > FULL_SCAN_MAX_AGE_MS;
     checked = usable ? await checkDriveChanges(api, stored!.token!, stored!.watch) : null;
     if (signal.aborted) return finish({ status: 'cancelled' });
     if (checked?.kind === 'unchanged' && !daily) {
       await saveDriveChanges(textStore, { ...stored!, token: checked.token });
       if (signal.aborted) return finish({ status: 'cancelled' });
       await saveLibrarySettings({ lastScanAt: Date.now(), lastScanError: undefined });
       const books = ...the shelf's count, as at :297-299...;
       return finish({ status: 'ok', books, hadErrors: false });
     }
   } catch {
     // A failed load, check or save: the full scan runs, and reports its own errors (Task 1.5).
     if (signal.aborted) return finish({ status: 'cancelled' });
     checked = null;
   }
   ```
   The full scan reuses `api` and `textStore`. Then:
   - read `startToken` before `scanDriveLibrary`, in a `try` of its own, so that any failure leaves it `null`. A test's `api` without the method fails that way too;
   - after the `signal.throwIfAborted()` at :322, save `changes.json` with `token: null` (rule 4), then call `signal.throwIfAborted()` again, so that a hide or a removal during the write stops the scan before `saveLibrary`. Save `{ ...stored, token: null }`. With no `stored`, save the new file's shape below, with `token: null`, `scannedAt: 0` and `watch: scan.watch ?? { folders: [], items: {}, rootOwnedByMe: false }`;
   - after the settings save, write the new `changes.json`. A failed write only calls `console.warn('[drive-library] changes.json not saved', e)`. The outcome stays `ok`, and the token cleared before `saveLibrary` already makes the next automatic run scan:
     ```ts
     {
       version: 1,
       token: startToken if the scan was complete (rule 4), else null,
       accountKey,
       rootKey: folder.folderId,
       scannerVersion: DRIVE_SCANNER_VERSION,
       scannedAt: now,
       fullScanAt: now,
       watch: scan.watch,
       checksOff: kept from `stored` when its `scannerVersion` matches, or set by rule 6,
     }
     ```
   - skip that write when `scan.watch` is missing or `accountKey` is empty;
   - for rule 6, when `daily`, `checked?.kind === 'unchanged'`, the scan has no `failedFolderIds`, and `!sameWatchSet(stored.watch, scan.watch)`, run `checkDriveChanges(api, checked.token, mergeWatchSets(stored.watch, scan.watch))`. Only an `unchanged` result sets `checksOff`. A rejection counts as a change.
5. In `syncDriveLibrary`, apply rule 7. `fullScanRunning` is a module flag that `runDriveSync` sets just before `status.setScanning(true)` and clears in its `finally`:
   ```ts
   let inflight: { promise: Promise<DriveSyncOutcome>; forced: boolean } | null = null;

   export const syncDriveLibrary = (appService, opts) => {
     const force = !!opts?.force;
     if (inflight && (!force || inflight.forced || fullScanRunning)) return inflight.promise;
     const run = () => runDriveSync(appService, force, !!opts?.launch);
     const before = inflight?.promise.catch(() => undefined);
     const promise = (before ? before.then(run) : run()).finally(() => {
       if (inflight?.promise === promise) inflight = null; // a chain that replaced it stays
     });
     inflight = { promise, forced: force };
     return promise;
   };
   ```
6. In `removeDriveLibrary`, delete `DRIVE_CHANGES_PATH` and its `.bak` and `.corrupt`.

- [ ] **Step 5: Run and see them pass**

Run the Step 3 command, then all of `src/__tests__/services/driveLibrary` (under 30 files).
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/driveApi.ts apps/readest-app/src/services/driveLibrary/types.ts apps/readest-app/src/services/driveLibrary/scanner.ts apps/readest-app/src/services/driveLibrary/changes.ts apps/readest-app/src/services/driveLibrary/library.ts apps/readest-app/src/__tests__/services/driveLibrary/driveApi.test.ts apps/readest-app/src/__tests__/services/driveLibrary/scanner.test.ts apps/readest-app/src/__tests__/services/driveLibrary/changes.test.ts apps/readest-app/src/__tests__/services/driveLibrary/library.test.ts apps/readest-app/src/__tests__/services/driveLibrary/driveTestUtils.ts
git commit -m "Check Drive's changes list before scanning at start" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3.7: The media proxy logs each request's timing (OWNER-2, measuring; dropped on 2026-12-20)

**Dropped on 2026-12-20.** The owner wrote: "It was my mistake. There is no lag, no need to do 3.7". Don't build it. Its text stays below as a record.

**Added on 2026-12-14, after the plan was approved. It waited for the owner's OK, which came on 2026-12-19 ("Include it (Recommended)").** On 2026-12-13 the owner reported: "one more thing the paragraph reading and narration, it works well and sync with audio but when i pause the audio it take time to play where in normal play , it dont take that much time". This task only measures. Task 5.9 fixes whatever cause the measurements confirm. That follows systematic debugging: no fix without a confirmed root cause.

**What the code shows.** Read at 3e1f269. Chromium's behaviour was read in its source online and has NOT been observed in the app.
1. **Pause** goes through `handleTogglePlay` (`useTTSControl.ts:1315-1319`), then `TTSController.pause` (`TTSController.ts:2410-2417`), then `MediaOverlayClient.pause` (`MediaOverlayClient.ts:753-757`). That last step cancels the handover timer and calls `audio.pause()`. Nothing is released:
   - the element and its proxy URL;
   - the speak loop, parked in `#waitUntil` (:521-568);
   - the 5-minute token regrant (`driveLibrary/narration.ts:277-283`).
2. **Play** goes through `handleTogglePlay` (:1320-1327), then `TTSController.resume` (:2431-2435), then `MediaOverlayClient.resume` (:759-762), which is `await this.#audio?.play()`. On the way there is:
   - no seek and no reload;
   - no new URL or token: `resolveUrl` runs only when a file loads (:398);
   - no timer;
   - no keep-alive tone, which runs only on Android (`TTSController.ts:474`).
3. So on Windows the page's own code adds nothing between Play and sound. The wait comes from below it: WebView2's media pipeline, the data path (WebView, then the 127.0.0.1 proxy, then Drive), or the audio output.
4. Continuous play differs in exactly this: the element never pauses.
   - A block's end arms a 1-second handover (`MediaOverlayClient.ts:749`, :764-773).
   - The next block cancels it (:643) without seeking (:657-691).
   - The WebView reads one long ranged request, minutes ahead of the playhead.
5. The proxy's `forward` (`media_proxy.rs:612-676`):
   - sends one GET to Drive per WebView request, copying the `Range` header;
   - waits up to 10 s for the headers (:65, :594-610);
   - streams the body with no cache;
   - its clients set no keep-alive or pool options (:276-288).
6. Nothing logs these timings today. The laptop's `AudioRead.log` holds only the proxy's start lines, and a dropped connection is logged at debug level only (:350-353). No line from the page reaches the log: nothing in `src` writes to it.
7. Two WARN lines can write a URL into the log today:
   - :605 prints reqwest's error, whose text ends with the request's URL. For Drive that is the file ID; for Audiobookshelf it includes the `?token=`;
   - :645-648 print `target.path()`, which holds the file ID.

**Hypotheses, most likely first.** The investigation found these; Step 1 and the log decide between them.
- **H1:** after about 15 s paused, Chromium idle-suspends the player and releases its connection. Its cache then drops the bytes at the playhead. Play therefore needs a new ranged request through the proxy to Drive, and after about 90 s idle perhaps a new TLS connection too.
  - Expected: no wait after a 5-second pause, and a clear wait after 1-2 minutes.
  - Estimate: 0.5-2.5 s.
- **H2:** resuming a suspended player costs a renderer rebuild and a short preroll, even when the bytes are still cached.
  - Estimate: 0.1-0.5 s. It would also happen with a book from disk.
- **H3:** the audio output went idle while paused, Bluetooth headphones most of all, and restarts on Play.
- **H4:** a dead pooled connection after sleep or a network change.
  - Up to 10 s, with a "withheld response headers" WARN line in the log.
- **Ruled out:** the Google token. Play grants nothing.

- [ ] **Step 1 (owner action, no code; do it as soon as you can): time the wait.** On the laptop, with the release you have, and a phone stopwatch that shows tenths of a second:
  1. Narrate a synced Vault book on the laptop's speakers.
  2. Pause for 5 seconds, then press play, and time the wait from the press to the first word.
  3. Repeat after a 20-second, a 2-minute and a 10-minute pause.
  4. Close the book, reopen it, and time the wait for its first play too. This is only a reference: a first play also grants the proxy token, builds the player and seeks (`driveLibrary/narration.ts:261`, `MediaOverlayClient.ts:425`, :690), so it takes longer than a resume.
  5. If you use Bluetooth headphones, repeat the 5-second and the 2-minute pauses with them.
  6. Send the times to your session.

  What the times point to:
  - a wait after 2 minutes that a 5-second pause doesn't have, on the speakers: H1 or H2. The log from this task separates them (device check 7 of Task 3.8);
  - a wait only on Bluetooth: H3;
  - about 10 s, now and then: H4;
  - the same wait after a 5-second pause: none of these. Stop and report: the investigation goes back to the code.

- [ ] **Step 2: Write the failing Rust tests.** In `media_proxy.rs`'s test module, test these pure helpers:
  - `timing_line(seq, range, header_wait, status)`;
  - `first_bytes_line(seq, wait)`;
  - `finished_line(seq, bytes, elapsed, end)`, where `end` is a small enum, `StreamEnd`: `Complete`, `Dropped`, or `UpstreamError(kind)`, with `kind` from `error_kind(&reqwest::Error)`: `"timeout"`, `"connect"`, `"body"`, `"decode"` or `"other"`;
  - `unreachable_line(seq, host, error)` and `answered_line(seq, host, status)`, for the two WARN lines of item 7.

  Cases:
  - `timing_line_names_the_range_wait_and_status`. `timing_line(7, Some("bytes=1048576-"), Duration::from_millis(840), StatusCode::PARTIAL_CONTENT)` returns `"media proxy: #7 range=bytes=1048576- headers in 840 ms, 206"`.
  - `timing_line_without_a_range_says_none`. The range part reads `range=none`.
  - `timing_line_cuts_a_long_range_header` to 40 characters.
  - `finished_line_says_how_the_stream_ended`:
    - `finished_line(7, 3_145_728, Duration::from_millis(95_200), StreamEnd::Dropped)` returns `"media proxy: #7 sent 3145728 bytes in 95.2 s, dropped by the WebView"`;
    - with `StreamEnd::Complete`, it ends `", complete"`;
    - with `StreamEnd::UpstreamError("body")`, it ends `", upstream error (body)"`.
  - `first_bytes_line_names_the_wait`. `first_bytes_line(7, Duration::from_millis(910))` returns `"media proxy: #7 first bytes in 910 ms"`.
  - `an_unreachable_upstream_is_logged_without_its_url`:
    - bind a `TcpListener` to port 0, note its port, and drop it;
    - a GET to `http://127.0.0.1:{port}/file/abc?token=secret` fails;
    - `unreachable_line(3, "127.0.0.1", error)` holds neither `/file/abc` nor `token=`.
  - `answered_line_names_the_status_only`. `answered_line(3, "www.googleapis.com", StatusCode::NOT_FOUND)` returns `"media proxy: #3 www.googleapis.com answered 404 Not Found"`.

  No line ever holds the URL, the path, a file ID or the token. The helpers don't receive them, and `unreachable_line` logs `error.without_url()`.
- [ ] **Step 3: Run and see them fail.** Use Task 4.4 Step 1's setup (`CARGO_TARGET_DIR` on D:, `CARGO_BUILD_JOBS=3`, the stub `out/index.html`), in the background. The command is `cargo test -p Readest --lib media_proxy`.
  Expected: FAIL (the helpers don't exist).
- [ ] **Step 4: Implement.** In `forward`:
  1. Number each request with a process-wide `AtomicU64`, and note when it arrived.
  2. Time `send_with_timeout`, and `log::info!` the timing line once the headers arrive.
  3. Wrap the body stream in a small guard, ahead of the `map_err` at :671, so that it sees reqwest's error. It counts the bytes sent, logs the first-bytes line at the first chunk, and logs the finished line once:
     - `Complete` when the stream ends;
     - `UpstreamError(error_kind(&e))` when Drive's stream yields an error;
     - `Dropped` when the WebView drops the response first (the guard's `Drop`).
  4. Replace the two WARN lines of item 7 with `unreachable_line` (:605) and `answered_line` (:645-648). Pass `seq` into `send_with_timeout`, so that its 504 line names the request too.
- [ ] **Step 5: Run and see them pass.** Run the Step 3 command, then `cargo test -p Readest --lib` with the same setup.
  Expected: PASS, apart from the known Windows-only failures of PLAT-08 that Task 4.4 Step 1 names.
- [ ] **Step 6: Commit.**

```bash
git add apps/readest-app/src-tauri/src/media_proxy.rs
git commit -m "Log the media proxy's request timings" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 3.8: Ship R3

- [ ] **Step 1:** Run `src/__tests__/services/driveLibrary`, then `src/__tests__/app/library` (split if needed), `driveLibraryActions.test.ts` and the 25 baseline files. If Task 3.7 was built, also run the Rust tests as in its Step 5.
- [ ] **Step 2:** Ship per "Shipping a batch".
- [ ] **Step 3: Owner's device checks for R3:**
  1. Close and reopen the app (the first start after this update). The library banner shows "Scanning Google Drive…" without Import being pressed.
  2. Replace a cover in the Vault, keeping its name, then reopen the app. The new cover shows (Task 3.3, Step 6).
  3. On a downloaded Vault EPUB, open the picker, choose "Remove offline copies" and confirm. The book stays, without the Offline badge.
  4. If Task 3.6 was built: close and reopen the app again, without changing the Vault. The shelf shows without the "Scanning Google Drive…" banner. If the banner shows, reopen once more: a scan that couldn't list a folder makes the next start scan again. If it still shows, tell your session. It reads `changes.json` in the Drive library folder (`DRIVE_LIBRARY_BASE_DIR`, next to `scan.json`) and reports only: whether `token` is null, `checksOff`, the age of `fullScanAt`, and `watch.rootOwnedByMe`. It never prints the file's IDs, keys or token.
  5. If Task 3.6 was built: add a book folder to the Vault from another device, then reopen the app. The banner shows, and the book appears.
  6. If Task 3.6 was built: press Rescan in the Google Drive settings. The banner shows, although nothing changed.
  7. If Task 3.7 was built: narrate a synced Vault book on the laptop, pause it for 2 minutes, press play, and time the wait to the first word with a phone stopwatch. Tell your session the time, and the clock time (hour and minute) of the Play press. It reads the `media proxy: #` lines around that minute in `%LOCALAPPDATA%\com.audioread.app\logs\AudioRead.log`.

---

## R4: Release pipeline and 1.x removal

R4 touches CI, the release scripts, the update dialog, the Android shell and comments. It doesn't depend on R1 to R3, and can ship before R3.

Before R4, check two things:
- the phone runs 2.0.x (decision 4, yes);
- no device still runs AudioRead 1.5.x. If AudioRead Test is still on the phone, R0 item 7 uninstalls it.

Task 4.1 makes a 1.5.x phone pick the wrong APK.

### Task 4.0: Publish as a prerelease, then promote (PLAT-05). Only if decision 6 is yes.

**Files:**
- Modify: `.github/workflows/release.yml:1-15`, the header comment.
- Modify: `.github/workflows/release.yml:552-560`. Publish with `--prerelease --latest=false` and drop the latest-flag logic.
- Modify: `.github/workflows/release.yml:595-632`. Remove the "Check what the updaters see" step; promote.yml runs it after promotion.
- Create: `.github/workflows/promote.yml`

**Interfaces:**
- `promote.yml` runs on `workflow_dispatch` with an input `tag` (for example `v2.0.40`), on `ubuntu-24.04`, with `permissions: contents: write`. It runs three steps:
  1. it checks that the tag names a published prerelease;
  2. `gh release edit "$TAG" --prerelease=false --latest`;
  3. the same read-back that "Check what the updaters see" does today, against `releases/latest`, minus the 1.5.x check that Task 4.1 removes.
- Both updaters read `releases/latest`, so they never see a prerelease. Nothing reaches a device until the owner promotes it.

- [ ] **Step 1: Write the workflow changes.**
- [ ] **Step 2: Check that both files parse** with the YAML check from Commands, adding `promote.yml` to its file list.
- [ ] **Step 3: Commit.**

```bash
git add .github/workflows/release.yml .github/workflows/promote.yml
git commit -m "Publish each run as a prerelease and promote it by hand" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

The owner's new routine:
1. Install the prerelease on Windows from its release page.
2. Check it.
3. Run Actions > Promote with its tag.

### Task 4.1: Remove the AudioRead 1.5.x updater shim (LEFT-20)

**Files:**
- Modify: `scripts/release/make-latest-json.mjs`:
  - `:12-14` (the comment);
  - `:37` (the asset `arm64-release` becomes `arm64`);
  - `:42-60` (delete `legacyUpdaterPick` and `assertLegacyUpdaterRule`);
  - `:73` (the call).
- Modify: `scripts/release/release.test.mjs`:
  - `:123`, which expects `arm64-release`;
  - `:133-139`, the "only the arm64 APK is what AudioRead 1.5.x installs" test, deleted;
  - the `legacyUpdaterPick` import.
- Modify: `.github/workflows/release.yml`:
  - `:8-11` (the header);
  - `:228-231` (the matrix comment and `asset: arm64-release`);
  - `:403-406` (the 10502 check);
  - `:612-619` (the 1.5.x asset-pick check).
- Find any other use with `git grep -n "arm64-release\|legacyUpdaterPick\|10502"` and update it.

**Interfaces:** the arm64 asset becomes `AudioRead_<version>_arm64.apk`. latest.json's keys don't change. The package, version and signer checks stay; only the 10502 floor and the asset-order checks go.

- [ ] **Step 1: Change the tests first.**
  - In `builds the manifest the updaters parse`, expect `${base}/AudioRead_${version}_arm64.apk` for `android-arm64`.
  - Delete the 1.5.x test and its import.
  - Add `no asset name carries "release"`: `assert.ok(releaseAssets(version).every((a) => !/release/i.test(a.file)))`.
- [ ] **Step 2: Run and see them fail**
  Run: `node --test scripts/release/release.test.mjs`
  Expected: FAIL. The asset still carries `arm64-release`.
- [ ] **Step 3: Implement** the script and workflow edits above. In the workflow's header, say only that AudioRead 2 updates from `latest.json`.
- [ ] **Step 4: Run and see them pass**
  Run: `node --test scripts/release/release.test.mjs`
  Expected: PASS, with one test fewer than before plus the new one. Then run the YAML check from Commands, and `git grep -n "arm64-release\|legacyUpdaterPick\|10502"`. Expected: no output.
- [ ] **Step 5: Commit**

```bash
git add scripts/release/make-latest-json.mjs scripts/release/release.test.mjs .github/workflows/release.yml
git commit -m "Remove the AudioRead 1.5.x updater shim from the release pipeline" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.2: A release without the Google client or the Vault folder fails (VAULT-17 + PLAT-04)

**Files:**
- Modify: `.github/workflows/release.yml`:
  - `:80-113` (the prepare job's settings check);
  - the Windows job's and the Android job's "Apply the Google OAuth redirect scheme" steps (`:179-186`, `:316-323`): their `::warning::` branch becomes `::error::` and `exit 1`.
- Modify: `apps/readest-app/scripts/vault-allowlist.mjs:75`: print the count.
- With decision 12 = "secret", also change `vars.DEFAULT_VAULT_FOLDER_ID` to `secrets.DEFAULT_VAULT_FOLDER_ID` at `:132` and `:246`, and in the new check.

**Interfaces:**
- The prepare step's environment gains `DEFAULT_VAULT_FOLDER_ID`.
- A missing `NEXT_PUBLIC_GOOGLE_CLIENT_ID` or `DEFAULT_VAULT_FOLDER_ID` fails with `::error::Missing repository variables: <names> (Settings > Secrets and variables > Actions).` It prints names, never values.
- `vault-allowlist.mjs` prints `vault-allowlist: compiled <n> addresses into NEXT_PUBLIC_VAULT_ALLOWLIST.`. That is the count only, never the addresses, so the owner can check that the list is complete (R0 item 3).

- [ ] **Step 1: Edit the workflow.** In the prepare check, after the secrets loop:
  ```bash
          vars_missing=()
          for name in NEXT_PUBLIC_GOOGLE_CLIENT_ID DEFAULT_VAULT_FOLDER_ID; do
            if [ -z "${!name}" ]; then vars_missing+=("$name"); fi
          done
          if [ "${#vars_missing[@]}" -gt 0 ]; then
            echo "::error::Missing repository variables: ${vars_missing[*]} (Settings > Secrets and variables > Actions)."
            exit 1
          fi
  ```
  Then run `apply-google-scheme.mjs` on the scratch copy without the old `if`/`else`.
- [ ] **Step 2: Edit the script** so the message counts the parsed addresses (`parseAddresses(raw).length`).
- [ ] **Step 3: Check.**
  - Run the YAML check from Commands.
  - Run the script with made-up addresses:
    ```bash
    VAULT_ALLOWLIST='one@example.com,two@example.com' GITHUB_ENV="$(mktemp)" node apps/readest-app/scripts/vault-allowlist.mjs --github-env
    ```
    Expected on stderr: `vault-allowlist: compiled 2 addresses into NEXT_PUBLIC_VAULT_ALLOWLIST.`
- [ ] **Step 4: Commit**

```bash
git add .github/workflows/release.yml apps/readest-app/scripts/vault-allowlist.mjs
git commit -m "Fail a release that lacks the Google client or the Vault folder" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.3: Pin the CI toolchains (PLAT-06)

**Files:**
- Modify: `.github/workflows/release.yml`:
  - every `node-version: 24` (:74, :148, :258, :476, :509);
  - every `runs-on: windows-latest` and `ubuntu-latest`;
  - the two `rustup toolchain install stable` blocks (:151-154, :278-282).
- Create: `rust-toolchain.toml` at the repo root, next to the workspace `Cargo.toml`.

**Interfaces:** each version comes from the last green release run, so nothing changes in what CI builds:
- `gh run list --workflow release.yml --status success --limit 1` gives the run ID.
- In `gh run view <id> --log`, read three things:
  - the Node version that setup-node printed (`Found in cache @ …` or `Attempting to download …`);
  - the `Image:` line of each job's "Set up job" step, for example `windows-2025` and `ubuntu-24.04`;
  - `rustc --version` from the rustup step.

`rust-toolchain.toml`:
```toml
[toolchain]
channel = "<the exact version, for example 1.92.0>"
profile = "minimal"
```

The rustup steps install that channel, `rustup toolchain install <version> …`, followed by `rustup default <version>`. The Android job keeps adding its targets.

This PC's local Rust builds will also use this version; rustup installs it on the first local build.

- [ ] **Step 1: Read the versions** from the last green run, as above.
- [ ] **Step 2: Edit** the workflow, and create `rust-toolchain.toml`.
- [ ] **Step 3: Check** with the YAML check from Commands, then `git grep -n "windows-latest\|ubuntu-latest\|node-version: 24$\|toolchain install stable" .github`. Expected: no output.
- [ ] **Step 4: Commit**

```bash
git add .github/workflows/release.yml rust-toolchain.toml
git commit -m "Pin Node, the runner images and Rust to the last green release's versions" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

Bump these on purpose, in their own commit.

### Task 4.4: Rust tests and lint in CI (PLAT-07)

**Files:**
- Modify: `.github/workflows/release.yml`: add a `rust-test` job after `test` (:460-486). Add a lint step to `test`.

**Interfaces:**
- The `rust-test` job:
  - runs on `ubuntu-24.04` (or the label Task 4.3 pinned), with `timeout-minutes: 60` and `continue-on-error: true`;
  - checks out with `submodules: recursive` and `persist-credentials: false`, as the other jobs do;
  - installs the Tauri Linux packages: `sudo apt-get update && sudo apt-get install -y libwebkit2gtk-4.1-dev build-essential curl wget file libxdo-dev libssl-dev libayatana-appindicator3-dev librsvg2-dev`;
  - installs the pinned Rust;
  - uses `Swatinem/rust-cache@d1527c8f67ef9af357290475d4af4b0fab8f12e0 # v2.9.3` with `workspaces: . -> target`;
  - writes a stub frontend for `generate_context!`: `mkdir -p apps/readest-app/out && printf '<!doctype html>' > apps/readest-app/out/index.html` (`out/` is gitignored);
  - runs `cargo test -p Readest --lib`, the `test:rust` script, from `apps/readest-app`.
- `publish` doesn't need `rust-test` yet. Task 5.10 removes `continue-on-error`, and adds `rust-test` to publish's `needs`, once a run has passed. That way a red Rust suite can't block R4's own release.
- The `test` job gains `- name: Lint` with `run: pnpm -C apps/readest-app lint`, before the unit tests.

- [ ] **Step 1: Run the Rust tests on this PC first, in the background.** They take a long time, and rustc runs out of memory at 8 jobs here.
  ```bash
  cd /d/@Projects/AudioRead/apps/readest-app
  mkdir -p out && [ -f out/index.html ] || printf '<!doctype html>' > out/index.html
  CARGO_TARGET_DIR=/d/dev-cache/cargo-target CARGO_BUILD_JOBS=3 cargo test -p Readest --lib 2>&1 | tail -40
  ```
  Expected:
  - the suite builds and runs;
  - the known Windows-only failures of PLAT-08 may fail (that is Phase 4);
  - record anything else as a finding.
- [ ] **Step 2: Add the job and the lint step.** Check with the YAML check from Commands.
- [ ] **Step 3: Run the lint locally** so the new step doesn't fail the release: `pnpm -C apps/readest-app lint`. Expected: exit 0. If it fails on code this plan didn't touch, report BLOCKED with the output; don't fix unrelated lint here.
- [ ] **Step 4: Commit**

```bash
git add .github/workflows/release.yml
git commit -m "Run the Rust tests and the linter in CI" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.5: Android backup off (PLAT-12)

**Files:**
- Modify: `apps/readest-app/src-tauri/gen/android/app/src/main/AndroidManifest.xml:20-29`: add `android:allowBackup="false"` to `<application>`.
- Test: create `apps/readest-app/src/__tests__/android/androidManifest.test.ts`.

- [ ] **Step 1: Write the failing test**

```ts
import { readFileSync } from 'node:fs';
import path from 'node:path';
import { expect, test } from 'vitest';

test('Android backup and device transfer are off', () => {
  const manifest = readFileSync(
    path.join(process.cwd(), 'src-tauri/gen/android/app/src/main/AndroidManifest.xml'),
    'utf8',
  );
  const application = /<application\b[^>]*>/s.exec(manifest)?.[0] ?? '';
  expect(application).toContain('android:allowBackup="false"');
});
```

- [ ] **Step 2: Run and see it fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/android/androidManifest.test.ts`
  Expected: FAIL.
- [ ] **Step 3: Add the attribute.**
- [ ] **Step 4: Run and see it pass.**
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src-tauri/gen/android/app/src/main/AndroidManifest.xml apps/readest-app/src/__tests__/android/androidManifest.test.ts
git commit -m "Turn off Android backup so the sign-in store never leaves the phone" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

What this means for the owner: Google backup and phone-to-phone transfer no longer copy AudioRead's data. A restored backup couldn't decrypt the sign-in store anyway. Moving to a new phone means signing in again; the Vault rescans.

### Task 4.6: The Android update checks its signature and waits for the download (PLAT-01)

**Files:**
- Modify: `apps/readest-app/src/components/UpdaterWindow.tsx:137-195` (`checkAndroidUpdate`). Move `downloadWithProgress` (:198-230) above it and use it.
- Modify: `.github/workflows/release.yml:435-436`: make the comment name where the check runs (`UpdaterWindow.tsx`, `checkAndroidUpdate`).
- Test: `apps/readest-app/src/__tests__/components/UpdaterWindow.test.tsx`

**Interfaces:**
- `downloadAndInstall` runs four steps:
  1. it reads `const entry = data.platforms?.[platformKey]`;
  2. without `entry?.url` and `entry?.signature`, it throws `new Error('This release has no update for this device')` before any download;
  3. it calls `await downloadWithProgress(entry.url, apkFilePath, onEvent)`, which resolves when `tauriDownload` resolves, not on a progress tick;
  4. it calls `await verifyUpdateSignature(apkFilePath, entry.signature, READEST_UPDATER_PUBKEY)`. A `false` throws `new Error('The update failed its signature check')`.
- Only then does it call `installPackage`. Each throw reaches the existing failure text, 'Failed to download and install update'.

- [ ] **Step 1: Write the failing tests**
  - Add `signature: 'sig'` to each entry of `SPLIT_MANIFEST` and to the first test's manifest, so the existing cases still download.
  - Import `verifyUpdateSignature` from the mocked `@/utils/bridge` and reset it in `beforeEach`.
  - Add these cases:
    - `refuses an APK whose signature does not verify`: `tauriDownload` resolves, `verifyUpdateSignature` resolves `false`. Expect the failure text and `installPackage` not called.
    - `installs only after the download resolves and the signature verifies`:
      1. `tauriDownload` resolves without ever reporting `progress === total`, and `verifyUpdateSignature` resolves `true`.
      2. Expect `verifyUpdateSignature` called with `('/cache/AudioRead_0.11.20_arm64.apk', 'sig', 'pk')`.
      3. Expect `installPackage` called with `{ path: '/cache/AudioRead_0.11.20_arm64.apk' }`.
    - `downloads nothing when the manifest has no entry for this device`: the manifest lacks `android-arm64`. Expect the failure text, and `tauriDownload` not called.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/components/UpdaterWindow.test.tsx`
  Expected: the three new cases FAIL.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see them pass.**
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/components/UpdaterWindow.tsx apps/readest-app/src/__tests__/components/UpdaterWindow.test.tsx .github/workflows/release.yml
git commit -m "Verify the Android update's signature after a complete download" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.7: Remove AudioRead 1.x's files from the phone, once (LEFT-21)

**Files:**
- Create: `apps/readest-app/src-tauri/gen/android/app/src/main/java/com/audioread/app/LegacyCleanup.kt`
- Modify: `apps/readest-app/src-tauri/gen/android/app/src/main/java/com/audioread/app/MainActivity.kt:324-330`: start the cleanup after `super.onCreate`.
- Create: `apps/readest-app/src-tauri/gen/android/app/src/test/java/com/audioread/app/LegacyCleanupTest.kt`. JUnit 4.13.2 is already a `testImplementation` (build.gradle.kts:194).
- Modify: `.github/workflows/release.yml`: run the Android unit tests in the arm64 Android job.

**Interfaces:** the paths are relative to the app's data directory (`applicationInfo.dataDir`, /data/user/0/com.audioread.app), as listed in the roadmap's section 8.
- It runs only if `databases/audioread.db` or `files/datastore/audioread_prefs.preferences_pb` exists.
- It runs once: the marker is `noBackupFilesDir/legacy-1x-cleanup-v1`.
- It deletes these files:
  - `databases/audioread.db`, `-wal`, `-shm`, `-journal`;
  - `files/datastore/audioread_prefs.preferences_pb`.
  - After that, `files/datastore` goes too, but only if it is empty.
- It deletes these folders, recursively: `files/epubs`, `files/covers`, `files/sync`, `files/tts`, `cache/tts`, `cache/updates`, `cache/image_cache`.
- It never touches:
  - `files/AudioRead/`, `files/localsend/`;
  - `cache/tts-cache/`, `cache/cover-thumbnails/`, `cache/browser-downloads/`, `cache/tts_cover_*.png`;
  - `shared_prefs/readest_*`.
- It deletes exact names only, with no prefix or wildcard matching. It runs off the main thread, logs through a passed-in function, and returns what it deleted.

```kotlin
package com.audioread.app

import java.io.File

/**
 * Removes AudioRead 1.x's private files once, after the in-place upgrade to
 * 2.x (roadmap section 8). Exact names only: 2.x keeps its own files next to
 * these (files/AudioRead, cache/tts-cache, ...), so nothing matches by prefix.
 */
internal object LegacyCleanup {
    const val MARKER = "legacy-1x-cleanup-v1"

    private val TRIGGERS = listOf(
        "databases/audioread.db",
        "files/datastore/audioread_prefs.preferences_pb",
    )
    private val FILES = listOf(
        "databases/audioread.db",
        "databases/audioread.db-wal",
        "databases/audioread.db-shm",
        "databases/audioread.db-journal",
        "files/datastore/audioread_prefs.preferences_pb",
    )
    private val DIRS = listOf(
        "files/epubs", "files/covers", "files/sync", "files/tts",
        "cache/tts", "cache/updates", "cache/image_cache",
    )

    /** Deletes the 1.x paths once; returns the ones it removed. */
    fun runOnce(dataDir: File, markerDir: File, log: (String) -> Unit = {}): List<String> {
        val marker = File(markerDir, MARKER)
        if (marker.exists()) return emptyList()
        val removed = mutableListOf<String>()
        if (TRIGGERS.any { File(dataDir, it).isFile }) {
            for (path in FILES) if (File(dataDir, path).let { it.isFile && it.delete() }) removed += path
            for (path in DIRS) if (File(dataDir, path).let { it.isDirectory && it.deleteRecursively() }) removed += path
            File(dataDir, "files/datastore").let { if (it.isDirectory && it.list()?.isEmpty() == true) it.delete() }
            log("removed ${removed.size} AudioRead 1.x paths: $removed")
        }
        try {
            markerDir.mkdirs()
            marker.createNewFile()
        } catch (e: Exception) {
            log("could not write the cleanup marker: $e") // runs again next start; harmless
        }
        return removed
    }
}
```

In `MainActivity.onCreate`, after `super.onCreate(savedInstanceState)`:

```kotlin
        Thread({
            try {
                LegacyCleanup.runOnce(File(applicationInfo.dataDir), noBackupFilesDir) {
                    Log.i("LegacyCleanup", it)
                }
            } catch (e: Exception) {
                Log.w("LegacyCleanup", "AudioRead 1.x cleanup failed", e)
            }
        }, "legacy-cleanup").start()
```

Add `import java.io.File` if MainActivity lacks it.

- [ ] **Step 1: Write the test** (`LegacyCleanupTest.kt`, JUnit 4 with `@get:Rule val tmp = TemporaryFolder()`):
  - `removes the 1x set and keeps every 2x path`:
    1. Create every 1.x file and folder above, each folder with one file inside.
    2. Create every 2.x path: `files/AudioRead/library.json`, `files/localsend/x`, `cache/tts-cache/x`, `cache/cover-thumbnails/x`, `cache/browser-downloads/x`, `cache/tts_cover_1.png`, `shared_prefs/readest_settings.xml`.
    3. Run. Every 1.x path is gone, every 2.x path still exists, and the marker exists.
  - `runs once`: a second run returns an empty list, even after `files/epubs` is created again.
  - `does nothing without a 1x database or settings file`: create only `files/tts/x` and `cache/updates/x`. Nothing is deleted, and the marker is written.
  - `keeps a non-empty datastore folder`: `files/datastore/other.preferences_pb` survives.
- [ ] **Step 2: Add the CI step** to the Android job, after "Generate the Android project", "Stamp the version" and "Apply the Google OAuth redirect scheme":
  ```yaml
      - name: Run the Android unit tests
        if: matrix.abi == 'arm64'
        working-directory: apps/readest-app/src-tauri/gen/android
        run: ./gradlew :app:testDebugUnitTest --console=plain
  ```
  This also runs the two existing tests, ConsumedKeyTrackerTest and KeyLearnCaptureTest.
  - NOT RUN locally: `gen/android` has no Gradle wrapper until `tauri android init` runs.
  - If the step's log shows Gradle starting a Rust build, or failing on one, report BLOCKED with the log. Don't guess task names to exclude.
  - Without `continue-on-error`, a failing cleanup test stops the release, which is the point.
- [ ] **Step 3: Add the call** in MainActivity.
- [ ] **Step 4: Check** with the YAML check from Commands. The test itself runs in CI: watch the step during the R4 ship, and expect 4 new tests passing.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src-tauri/gen/android/app/src/main/java/com/audioread/app/LegacyCleanup.kt apps/readest-app/src-tauri/gen/android/app/src/main/java/com/audioread/app/MainActivity.kt apps/readest-app/src-tauri/gen/android/app/src/test/java/com/audioread/app/LegacyCleanupTest.kt .github/workflows/release.yml
git commit -m "Remove AudioRead 1.x's leftover files from the phone once" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.8: Point the 1.x comments at the v1.5.2 tag (LEFT-25)

**Files:** `apps/readest-app/src/services/soundFx/settings.ts:59`, `apps/readest-app/src/services/soundFx/chainParams.ts:47`, and the headers of `apps/readest-app/src/services/driveLibrary/{driveApi,metadata,scanner,mp4,types}.ts`.

- [ ] **Step 1:** For each comment that names a 1.x file, find the file: `git ls-tree -r --name-only v1.5.2 | grep -i <name>`. Rewrite the pointer as `git show v1.5.2:<that path>`; for the EQ, `git show v1.5.2:app/src/main/java/com/audioread/app/playback/VoiceEqConfig.kt`. Keep the keystore comment at `build.gradle.kts:75-77`, which is accurate.
- [ ] **Step 2: Check** every new pointer resolves: `git cat-file -e v1.5.2:<path> && echo ok`, once per path. Then run `pnpm -C apps/readest-app format:check`.
- [ ] **Step 3: Commit.** Comments only, but not Markdown, so it ships with R4.

```bash
git add apps/readest-app/src/services/soundFx/settings.ts apps/readest-app/src/services/soundFx/chainParams.ts apps/readest-app/src/services/driveLibrary/driveApi.ts apps/readest-app/src/services/driveLibrary/metadata.ts apps/readest-app/src/services/driveLibrary/scanner.ts apps/readest-app/src/services/driveLibrary/mp4.ts apps/readest-app/src/services/driveLibrary/types.ts
git commit -m "Point the 1.x port comments at the v1.5.2 tag" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.9: Build the arm64 APK only (PLAT-19 + LEFT-19). Only if decision 7 is yes.

**Files:**
- Modify: `.github/workflows/release.yml`:
  - `:224-241` (keep only the arm64 matrix entry);
  - the latest.json key list in the read-back check (`windows-x86_64`, `android-arm64`). After Task 4.0, that check lives in `promote.yml`.
- Modify: `scripts/release/make-latest-json.mjs:35-40` (`releaseAssets` keeps the Windows installer and the arm64 APK) and the header comment.
- Modify: `scripts/release/release.test.mjs`. Two platforms, and `files.length` becomes 4.
- Modify: `apps/readest-app/src/__tests__/components/UpdaterWindow.test.tsx`, the `it.each` arch cases.
  - `aarch64` still downloads the arm64 APK.
  - `arm`, `x86_64` and `x86` show the failure text and download nothing, by Task 4.6's rule. Use a manifest with only `android-arm64`.
  - Do this after Task 4.1: both change the same files.

- [ ] **Step 1:** Change the tests, and see them fail with `node --test scripts/release/release.test.mjs` and the UpdaterWindow test.
- [ ] **Step 2:** Change the script and the workflow, and see them pass. Then run the YAML check from Commands.
- [ ] **Step 3: Commit**

```bash
git add .github/workflows/release.yml scripts/release/make-latest-json.mjs scripts/release/release.test.mjs apps/readest-app/src/__tests__/components/UpdaterWindow.test.tsx
git commit -m "Build and publish only the arm64 Android APK" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 4.10: Ship R4

- [ ] **Step 1:**
  - Run `node --test scripts/release/release.test.mjs`.
  - Run `cd apps/readest-app && pnpm test run src/__tests__/components/UpdaterWindow.test.tsx src/__tests__/android/androidManifest.test.ts`, then the 25 baseline files.
  - Run the YAML check from Commands.
- [ ] **Step 2:** Ship per "Shipping a batch". While the run is going:
  - read the `rust-test` job's result (it can't block this release);
  - check that the Android unit-test step ran four new tests and passed;
  - check that "Compile the Vault allowlist" printed a count.
  - With Task 4.0, the run publishes a prerelease: the owner checks the Windows build, then runs Promote.
- [ ] **Step 3: The owner's actions and device checks for R4:**
  1. Update both devices through their in-app updaters. That checks both update paths, and the Android path now checks the signature.
  2. Open the app once on the phone. The 1.x files go in the background. Settings > Apps > AudioRead > Storage shows less data, or `adb logcat -s LegacyCleanup` lists what went.
  3. LEFT-22: if you ever entered a GitHub token or a TTS API key in AudioRead 1.x, revoke the token at github.com/settings/tokens, and rotate the key with its provider.
  4. LEFT-23:
     - remove the AudioRead 1.x entry at myaccount.google.com/permissions (check the client name);
     - delete the old 1.x Android OAuth client in Google Cloud Console > APIs & Services > Credentials.

---

## R5: Sign-in messages, narration and playback

This is the doc's step 1c, minus AUDIO-01, which shipped in R2. It ships after R1 and R2, and ends with the device test on both devices.

Before R5, answer decisions 8 and 9. Task 5.4 has a step that waits on decision 8, and Task 5.5 has one that waits on decision 9. Without the answer, skip that step; the rest of the task still ships.

### Task 5.1: Sign-in failures say why (VAULT-15)

**Files:**
- Create: `apps/readest-app/src/services/sync/providers/gdrive/signInErrors.ts`
- Modify: `apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts:472` and `:492`. Throw `GoogleSignInError` with `'not-configured'` and `'no-secure-storage'`; keep the messages.
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleAccountDialog.tsx:102-108` (the catch) and `:202` (the failed notice).
- Test: create `apps/readest-app/src/__tests__/services/sync/providers/gdrive/signInErrors.test.ts`. Modify `GoogleAccountDialog.test.tsx`.

**Interfaces:**
```ts
export type GoogleSignInFailure =
  | 'timed-out' | 'cancelled' | 'not-configured' | 'no-secure-storage' | 'google-error' | 'unknown';
export class GoogleSignInError extends Error {
  constructor(readonly kind: GoogleSignInFailure, message: string) {
    super(message);
    this.name = 'GoogleSignInError';
  }
}
export const classifyGoogleSignInError: (error: unknown) => GoogleSignInFailure;
export const googleSignInMessage: (_: TranslationFunc, kind: GoogleSignInFailure) => string;
```

How `classifyGoogleSignInError` decides, by what the flows throw today:
- a `GoogleSignInError` gives its own `kind`;
- a message containing `did not complete in time` (oauthDesktop.ts:195, oauthLoopback.ts:61) is `timed-out`;
- `Google sign-in ended` (oauthLoopback.ts:75), or `returned an error: access_denied` (parseRedirect.ts:85), is `cancelled`;
- a `TokenEndpointError`, or any other message starting with `OAuth redirect` (parseRedirect.ts:72-101), is `google-error`;
- anything else is `unknown`.

The messages:

| Kind | Message |
|---|---|
| `timed-out` | `_('Google sign-in took too long. Try again.')` |
| `cancelled` | `_('Sign-in was cancelled.')` |
| `not-configured` | `_('This build has no Google sign-in.')` |
| `no-secure-storage` | `_('This device cannot store the Google sign-in securely.')` |
| `google-error` | `_('Google refused the sign-in. Try again.')` |
| `unknown` | `_('Sign-in did not finish. Try again.')`, today's line |

The dialog's notice becomes `{ kind: 'failed'; reason: GoogleSignInFailure; detail: string }`. It shows the reason's line, plus a `_('Details')` toggle that reveals `detail` (the error's message) in small monospace text. These messages carry OAuth error codes, never tokens.

- [ ] **Step 1: Write the failing tests**
  - `signInErrors.test.ts`: one case per row above, built from the real message strings.
  - Dialog cases:
    - `runGoogleConnect` rejects with `new Error('Google sign-in did not complete in time')`: the dialog shows `Google sign-in took too long. Try again.`;
    - after a click on `Details`, the raw message is visible.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/sync/providers/gdrive/signInErrors.test.ts src/__tests__/components/settings/GoogleAccountDialog.test.tsx`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see them pass.** Then run `googleConnection.test.ts`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/sync/providers/gdrive/signInErrors.ts apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts apps/readest-app/src/components/settings/integrations/GoogleAccountDialog.tsx apps/readest-app/src/__tests__/services/sync/providers/gdrive/signInErrors.test.ts apps/readest-app/src/__tests__/components/settings/GoogleAccountDialog.test.tsx
git commit -m "Say why a Google sign-in failed, with the raw error behind Details" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5.2: A failed membership or Vault check explains itself (VAULT-05 + UI-02)

**Files:**
- Modify: `apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts`:
  - `:152`, the `own-client` result;
  - the return sites `:336`, `:347`, `:437` and `:440`.
- Modify: `apps/readest-app/src/components/settings/integrations/GoogleAccountDialog.tsx:116-119` and the notice area.
- Test: `googleConnection.test.ts`, where 23 lines mention `own-client`: each expectation gains its reason. Also `GoogleAccountDialog.test.tsx`.

**Interfaces:**
```ts
export type OwnClientReason =
  | 'not-on-list' | 'other-account-chosen' | 'vault-not-shared' | 'no-audiobooks' | 'vault-not-configured';
// GoogleConnectResult: | { status: 'own-client'; reason: OwnClientReason }
```

Where each reason comes from:
- `:440`, the typed address is not on the list: `not-on-list`.
- `:437`, `verifyMemberIdentity` returned `null`: `other-account-chosen`. It returns `null` only when the account signed in at step one isn't on the list (`:300-304`), and the typed address is.
- `:336`, the account signed in at step two isn't on the list: `other-account-chosen`, for the same reason.
- `:347`, the Vault check failed. Map `vault.reason`:
  - `unreachable` gives `vault-not-shared`;
  - `no-audiobooks` gives `no-audiobooks`;
  - `not-configured` gives `vault-not-configured`.

The dialog's `'own-client'` case no longer closes itself or opens the Client ID page. It sets `setNotice({ kind: 'own-client', reason })`, which shows:

| Reason | Message |
|---|---|
| `not-on-list` | `_('This Google account is not on the Vault list. Check the address, or ask the owner to add it.')` |
| `other-account-chosen` | `_('Google signed in a different account. Sign in with the account you typed.')` |
| `vault-not-shared` | `_('The Vault folder is not shared with this account. Ask the owner to share it again.')` |
| `no-audiobooks` | `_('The Vault folder has no Audiobooks folder. Ask the owner to check it.')` |
| `vault-not-configured` | `_('This build has no Vault folder. Ask the owner to check the release settings.')` |

Below the notice is a secondary link button, `_('Use your own Google client instead')`. It runs `onClose(); openGoogleClientIdPage();`, and isn't rendered when `appService?.isAndroidApp`: the Client ID page is disabled on Android. The address field stays editable, so "try another account" means editing it and pressing Connect.

- [ ] **Step 1: Write the failing tests.**
  - One `googleConnection.test.ts` case per return site, each asserting its reason; update the existing `own-client` expectations.
  - Dialog cases:
    - `not-on-list` shows its line, and doesn't call `openGoogleClientIdPage`;
    - the link calls `openGoogleClientIdPage`;
    - with `isAndroidApp` the link is absent.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts src/__tests__/components/settings/GoogleAccountDialog.test.tsx`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see them pass.**
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/sync/providers/gdrive/googleConnection.ts apps/readest-app/src/components/settings/integrations/GoogleAccountDialog.tsx apps/readest-app/src/__tests__/services/sync/providers/gdrive/googleConnection.test.ts apps/readest-app/src/__tests__/components/settings/GoogleAccountDialog.test.tsx
git commit -m "Explain a failed Vault membership check instead of opening the Client ID page" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5.3: Drive reads time out, and a dead download gives up (AUDIO-02)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/driveApi.ts`:
  - `:155` `readRange`, `:176` `downloadText` and `:182-206` `download`;
  - `:210-232` `send`.
- Modify: `apps/readest-app/src/services/driveLibrary/errors.ts`: a `TimeoutError` is `offline`.
- Modify: `apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts:234`, `:272` and `:282`: pass the session's abort signal to `readRange` and `downloadText`.
- Modify: `apps/readest-app/src/services/tts/TTSController.ts:660`, to `if (this.useNarration) await withinEngineTimeout(this.#loadDriveSync(), undefined);`.
- Test: `driveApi.test.ts`, `errors.test.ts`, `openDriveAudiobook.test.ts`, `drive-narration-controller.test.ts`.

**Interfaces:**
- `readRange(fileId, offset, length, opts?: { signal?: AbortSignal; timeoutMs?: number })` and `downloadText(fileId, opts?)` give up after `timeoutMs`, 15 000 by default.
- `download(fileId, opts)` gains `stallMs`, 30 000 by default. It gives up when no byte arrives for that long, waiting for the headers included. A slow download that keeps receiving data never times out.
- `export class DriveTimeoutError extends Error`, with `name = 'TimeoutError'`. It is thrown when one of these timers fires. `send`'s retry loop never retries it, so the bound holds. A caller's own abort still rejects as an abort.
- The narration code needs no change: the manifest (`narration.ts:156-158`) gets 15 s, and the sync files (`:220-221`) get the 30 s stall rule.
- In the reader, `pairedAudiobookForReader` (useTTSControl.ts:1088-1094) is now bounded by `downloadText`'s 15 s. On a timeout it throws, the existing catch logs it, and narration falls back to TTS.

The timer helper, in driveApi.ts:
```ts
/** Aborts on the caller's signal, or when `ms` pass without a touch(); timedOut() says which. */
const watchdog = (ms: number, outer?: AbortSignal) => {
  const controller = new AbortController();
  let timedOut = false;
  let timer: ReturnType<typeof setTimeout>;
  const arm = () => {
    clearTimeout(timer);
    timer = setTimeout(() => {
      timedOut = true;
      controller.abort();
    }, ms);
  };
  const onAbort = () => controller.abort(outer?.reason);
  if (outer?.aborted) controller.abort(outer.reason);
  else outer?.addEventListener('abort', onAbort, { once: true });
  arm();
  return {
    signal: controller.signal,
    timedOut: () => timedOut,
    touch: arm,
    dispose: () => {
      clearTimeout(timer);
      outer?.removeEventListener('abort', onAbort);
    },
  };
};
```

`readRange` and `downloadText` arm it once. `download` calls `touch()` on every chunk. When it fires, every catch rethrows `new DriveTimeoutError(...)` in place of the abort error.

- [ ] **Step 1: Write the failing tests**, with `vi.useFakeTimers()` and a fetch mock that rejects with an `AbortError` when `init.signal` aborts.
  - `readRange gives up after 15 seconds and does not retry`: reject `name === 'TimeoutError'`; fetch was called once.
  - `a caller's abort still rejects as an abort`.
  - `download keeps going while chunks arrive`: a stream that yields a chunk every 20 s, three times, then ends, resolves.
  - `download gives up 30 seconds after the last chunk`.
  - `errors.test.ts`: a `DriveTimeoutError` classifies as `offline`.
  - `openDriveAudiobook.test.ts`: the `readRange` and `downloadText` calls receive the session's `signal`.
  - `drive-narration-controller.test.ts`: `init` finishes when the Drive sync never answers. Mock `loadDriveSync` as never resolving, advance 15 000 ms, and expect `init` resolved with narration unavailable.
- [ ] **Step 2: Run and see them fail**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/driveApi.test.ts src/__tests__/services/driveLibrary/errors.test.ts src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts src/__tests__/services/tts/drive-narration-controller.test.ts`
  Expected: FAIL.
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see them pass.** Then run all of `src/__tests__/services/driveLibrary`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/driveApi.ts apps/readest-app/src/services/driveLibrary/errors.ts apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/__tests__/services/driveLibrary/driveApi.test.ts apps/readest-app/src/__tests__/services/driveLibrary/errors.test.ts apps/readest-app/src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts apps/readest-app/src/__tests__/services/tts/drive-narration-controller.test.ts
git commit -m "Time out Drive reads and stalled downloads instead of hanging" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5.4: A network hiccup doesn't disable a narrator for the session (AUDIO-03 + UI-12)

**Files:**
- Modify: `apps/readest-app/src/services/driveLibrary/narration.ts`:
  - `:151-166`, `manifestFor`;
  - `:200-201`, the comment;
  - `:237`, the catch in `loadDriveSync`.
- Modify: `apps/readest-app/src/services/tts/driveNarration.ts:20-40`: add a back-off next to `failedSync`.
- Modify: `apps/readest-app/src/services/tts/TTSController.ts`:
  - `:717`, `#driveEditionSynced`;
  - `:724-735`, `#loadDriveSync`;
  - `:762-763`, the voice filter.
- Test: `narration.test.ts`, `drive-narration-controller.test.ts`, and a new `apps/readest-app/src/__tests__/services/tts/driveNarrationRegistry.test.ts` for the registry.

**Interfaces:**
- `backOffDriveSync(folderId, editionKey, now = Date.now()): void` and `isDriveSyncBackedOff(folderId, editionKey, now = Date.now()): boolean`. The back-off lasts 60 s. `clearDriveSyncRegistry` clears it too, and an explicit pick of that narrator in the voice list clears it.
- `loadDriveSync`'s catch: a `StalignFormatError` (`src/services/stalign/types.ts:7`) calls `markDriveSyncFailed` (the data is bad, as today). Any other error calls `backOffDriveSync`.
- `manifestFor`: a failed read that is not a `StalignFormatError` drops its cached promise (`manifests.delete(book.folderId)`), so the next call reads again. A corrupt manifest stays cached as `null`.
- `#loadDriveSync`: when the chosen edition doesn't load, it tries the next synced edition that isn't failed or backed off, each at most once. If none loads, narration falls back to TTS, and a plain-English toast fires through `eventDispatcher` (`@/utils/event`): `"Couldn't load the narration from Google Drive. Using a synthetic voice."`.
- The voice list still hides failed narrators, and keeps backed-off ones.

- [ ] **Step 1: Write the failing tests**
  - `narration.test.ts`:
    - a network error backs the edition off and doesn't mark it failed;
    - a `StalignFormatError` marks it failed;
    - after 60 s the same edition loads;
    - a failed manifest read is retried on the next call.
  - `driveNarrationRegistry.test.ts`: the back-off expires, and `clearDriveSyncRegistry` clears it.
  - `drive-narration-controller.test.ts`:
    - the chosen edition fails with a network error, the second synced edition loads, and narration plays it;
    - both fail: TTS, and one toast with the line above.
- [ ] **Step 2: Run and see them fail.**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/narration.test.ts src/__tests__/services/tts/drive-narration-controller.test.ts src/__tests__/services/tts/driveNarrationRegistry.test.ts`
- [ ] **Step 3: Implement** as specified, and rewrite the comment at `narration.ts:200-201` to match.
- [ ] **Step 4: Run and see them pass.** Then run `src/__tests__/services/tts`, split if needed.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/driveLibrary/narration.ts apps/readest-app/src/services/tts/driveNarration.ts apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/__tests__/services/driveLibrary/narration.test.ts apps/readest-app/src/__tests__/services/tts/drive-narration-controller.test.ts apps/readest-app/src/__tests__/services/tts/driveNarrationRegistry.test.ts
git commit -m "Back off a Drive narrator after a network error and try the next one" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

- [ ] **Step 6: Only if decision 8 is yes.** Show failed narrators in the voice list as `_('unavailable – tap to retry')`, instead of hiding them. A tap clears the failure and loads the narrator again.
  - Write the test in `src/__tests__/components/tts/TTSPlayerSheet.test.tsx` first.
  - Change only the row's text and its tap. Commit it separately.

### Task 5.5: Drive narration errors are shown (AUDIO-04)

**Files:**
- Modify: `apps/readest-app/src/services/tts/TTSController.ts`:
  - the `proxied` closure from Task 2.1, in `#attachDriveSource`;
  - `#terminate` (:416), when `reason` is `'error'`.
- Only if decision 9 is yes: `apps/readest-app/src/services/tts/mediaOverlay/MediaOverlayClient.ts:425`, the element path. Decision 9 is needed because the Sound spec keeps this file unchanged: `D:\@Projects\AudioRead-notes\phase2-audio-sound\SPEC-sound-ui.md:89`, outside the repo.
- Test: `drive-narration-controller.test.ts`, and with decision 9 `media-overlay-client.test.ts`.

**Interfaces:**
- `proxied` catches an error, keeps it as `this.#driveSourceError`, and rethrows it. MediaOverlayClient swallows it (`MediaOverlayClient.ts:398`), but the controller has seen it. `#driveSourceError` is cleared when each speak starts.
- When a narration session that is attached to the reader ends with an error, and `#driveSourceError` is set, the controller dispatches a plain-English toast:
  - for `needs-reconnect` (from `classifyDriveError`): `Google sign-in expired. Reconnect Google Drive.`;
  - otherwise: `Couldn't play the narration from Google Drive.`
- A detached session keeps TTSSessionManager's toast (`TTSSessionManager.ts:191`), so nothing doubles.

- [ ] **Step 1: Write the failing test.** `resolveUrl` rejects with `new FileSyncError('Google Drive sign-in expired; reconnect', 'AUTH_FAILED')`. The session ends with an error, and `eventDispatcher.dispatch` was called once with the reconnect line.
- [ ] **Step 2: Run and see it fail.**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/tts/drive-narration-controller.test.ts`
- [ ] **Step 3: Implement** as specified.
- [ ] **Step 4: Run and see it pass.** Then run `src/__tests__/services/tts`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/__tests__/services/tts/drive-narration-controller.test.ts
git commit -m "Tell the reader why Drive narration stopped" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

- [ ] **Step 6: Only if decision 9 is yes.** In the element path, a Drive source's first element `error` asks `resolveUrl(href)` again, which re-grants through `proxied`. It sets the new `src` and resumes at the same time. A second error ends the session as today. This mirrors `driveAudioClock.ts:29-37`.
  - Test first in `media-overlay-client.test.ts`: one error, then a successful resume, with two `resolveUrl` calls; two errors end the session.
  - Commit separately.

### Task 5.6: A paused Drive audiobook keeps the page awake on Android (AUDIO-05)

**Files:**
- Modify: `apps/readest-app/src/services/tts/WebAudioPlayer.ts`: export `PAUSED_KEEP_ALIVE_MS`, moved from `TTSController.ts:113`. TTSController imports it.
- Modify: `apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts`: the hooks from Task 1.12.
- Test: `openDriveAudiobook.test.ts`

**Interfaces:** on Android (`appService.isAndroidApp`), with the same rule as `TTSController.#syncAudioKeepAlive` (:470-486):
- `onPause` calls `startAudioKeepAlive()`, and starts a `PAUSED_KEEP_ALIVE_MS` (10-minute) timer that calls `stopAudioKeepAlive()`;
- `onPlay` and `onEnd` clear the timer and call `stopAudioKeepAlive()`.
- While playing, the audio element keeps the page alive by itself. On Windows nothing changes.

- [ ] **Step 1: Write the failing tests.** Mock `@/services/tts/WebAudioPlayer`.
  - On Android:
    - pause starts the keep-alive, and 10 minutes later it stops;
    - play stops it;
    - end stops it.
  - On Windows it never starts.
- [ ] **Step 2: Run and see them fail.**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run and see them pass.** Then run `src/__tests__/services/tts`, to check that TTSController still imports the constant.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/tts/WebAudioPlayer.ts apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/services/driveLibrary/openDriveAudiobook.ts apps/readest-app/src/__tests__/services/driveLibrary/openDriveAudiobook.test.ts
git commit -m "Keep a paused Drive audiobook reachable from the headset on Android" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5.7: Pauses the player didn't start update /player (AUDIO-06)

**Files:**
- Modify: `apps/readest-app/src/services/audiobook/AudiobookClock.ts:6`: `ClockEvent` gains `'pause' | 'play'`.
  - `HtmlAudioClock` passes the event names to the element, so it forwards them as is.
  - `DriveAudioClock` (driveAudioClock.ts:75-77) passes event types it doesn't handle to `super`.
- Modify: `apps/readest-app/src/services/audiobook/NativeAudiobookClock.ts:68`. Accept the wider type; it never emits these.
- Modify: `apps/readest-app/src/services/audiobook/AudiobookController.ts`:
  - `:160-175`, listen;
  - `:185-230`, its own play and pause.
- Test: `apps/readest-app/src/__tests__/services/audiobook-controller.test.ts`

**Interfaces:**
- `AudiobookController` sets `#ownTransition: 'play' | 'pause' | null` around its own `clock.play()` and `clock.pause()`, and ignores events that arrive during it.
- An external `pause` is handled in `setTimeout(…, 0)`, and dropped if `ended` fired meanwhile: an element fires `pause` just before `ended`. Otherwise it sets `paused`, calls `onPause(position)` and stops ticking.
- An external `play` sets `playing`, calls `onPlay()` and restarts ticking.
- With Task 1.12, an external pause now also stops the media-proxy re-grant timer.

- [ ] **Step 1: Write the failing tests**, with a fake clock that can emit events.
  - An external pause: state `paused`, `onPause` called once with the position, and no ticks after it.
  - The controller's own pause: `onPause` called once, not twice.
  - `pause` then `ended` in the same turn: `onEnd` once, `onPause` never.
  - An external `play` after an external pause: state `playing`, `onPlay` called once.
- [ ] **Step 2: Run and see them fail.**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/audiobook-controller.test.ts`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run and see them pass.** Then run `src/__tests__/services/driveLibrary/driveAudioClock.test.ts` and `openDriveAudiobook.test.ts`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/audiobook/AudiobookClock.ts apps/readest-app/src/services/audiobook/NativeAudiobookClock.ts apps/readest-app/src/services/audiobook/AudiobookController.ts apps/readest-app/src/__tests__/services/audiobook-controller.test.ts
git commit -m "Follow pauses and resumes the audiobook player did not start" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5.8: Narrator switches can't overlap, and a failed switch says so (AUDIO-12)

**Files:**
- Modify: `apps/readest-app/src/services/tts/TTSController.ts`:
  - `#switchDriveEdition` (:2623-2645);
  - `setVoice`, which calls it (:2647-2680; `setPreferredVoice` runs at :2675).
- Modify: `apps/readest-app/src/app/reader/hooks/useTTSControl.ts:1437`: `handleSetVoice` returns the result.
- Modify: `apps/readest-app/src/app/reader/components/tts/TTSPlayerSheet.tsx:117` (the `onSetVoice` type) and `:377-381` (`handleSelectVoice`).
- Test: `drive-narration-controller.test.ts`, `src/__tests__/components/tts/TTSPlayerSheet.test.tsx`

**Interfaces:**
- `#switchDriveEdition` takes a generation, `const gen = ++this.#editionSwitchGen`. After `await this.#loadDriveSync()`:
  - if a newer switch started, it returns `'superseded'` and changes nothing;
  - on failure, it restores the previous edition and returns `'failed'`;
  - otherwise it returns `'ok'`.
- `setPreferredVoice` runs only on `'ok'`.
- `setVoice` returns `Promise<'ok' | 'failed' | 'superseded'>`. `onSetVoice` becomes `(voice, lang, resume?) => Promise<'ok' | 'failed' | 'superseded'> | void`.
- On `'failed'`, `handleSelectVoice` puts the previous voice back (`setSelectedVoice(previous)`, `vs.ttsVoice = previous`), and toasts `_("Couldn't load this narrator from Google Drive.")`. The sheet's layout doesn't change.

- [ ] **Step 1: Write the failing tests.**
  - Two picks overlap: A, with a slow sync, then B. The final edition and the saved voice are B.
  - A failing pick returns `'failed'`, keeps the previous edition, and saves no voice.
  - Sheet: a `'failed'` result puts the previous voice back, and shows the toast.
- [ ] **Step 2: Run and see them fail.**
  Run: `cd apps/readest-app && pnpm test run src/__tests__/services/tts/drive-narration-controller.test.ts src/__tests__/components/tts/TTSPlayerSheet.test.tsx`
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run and see them pass.** Then run `src/__tests__/services/tts` and `src/__tests__/components/tts`.
- [ ] **Step 5: Commit**

```bash
git add apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/app/reader/hooks/useTTSControl.ts apps/readest-app/src/app/reader/components/tts/TTSPlayerSheet.tsx apps/readest-app/src/__tests__/services/tts/drive-narration-controller.test.ts apps/readest-app/src/__tests__/components/tts/TTSPlayerSheet.test.tsx
git commit -m "Serialize Drive narrator switches and undo a failed one" -m "Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>"
```

### Task 5.9: Narration resumes quickly after a pause (OWNER-2, the fix; dropped on 2026-12-20)

**Dropped on 2026-12-20,** with Task 3.7: the owner found that there is no lag. Don't build it, and skip the parts of Task 5.10 that apply only if this task built a code branch. Its text stays below as a record.

**Added on 2026-12-14, after the plan was approved.** It waits for two things: the owner's OK, and Task 3.7's evidence (the owner's timings from its Step 1, and the log from R3's device check 7). The code evidence and hypotheses H1 to H4 are in Task 3.7.

If the rest of R5 is ready before the evidence is in, ship R5 without this task, and ship this task later on its own, as "Shipping a batch" describes.

Before building, tell the owner what the evidence shows, which branch it points to, and what that branch costs:
- H1 keeps up to 32 MiB of audio in the laptop's memory;
- H3 keeps the audio output open for a few minutes after each pause, which may keep the laptop awake that long;
- H4 changes only how the proxy keeps its connections;
- H2 changes no code.

Build that branch only after the owner OKs it, and build no other. If the evidence fits no branch, skip this task and report. Every branch with code is test-first. None of them changes the native player's UI or `MediaOverlayClient.ts`, so decisions 8 and 9 don't apply.

**Which branch the evidence picks.** "The wait" is the owner's stopwatch time from Play to the first word. "First bytes" is the `first bytes in` time that the log shows for the request made at Play.
- **H1:** all of these:
  - the WebView dropped its request some seconds into the pause (a `dropped by the WebView` line);
  - a new media request at the Play press;
  - the wait is about that request's first-bytes time, or longer: the sound waited for Drive.
- **H4:** a `withheld response headers` or `unreachable` WARN line at the Play press.
- **H3:** the wait shows on Bluetooth only. On the speakers, a 2-minute pause resumes as fast as a 5-second one.
- **H2:** the wait shows only after pauses of 20 s or more, and it is clearly shorter than the first-bytes time of the request at Play, or no request appears: the sound didn't wait for Drive.
- **None of these:** report it, and don't guess a fix. The investigation goes back to the code (systematic debugging, phase 1).

**Branch H1: the proxy keeps the last 16 MiB it streamed of each file.** File: `apps/readest-app/src-tauri/src/media_proxy.rs`. Desktop builds only (`#[cfg(desktop)]`, as `clip_url.rs:40` uses it): Android narration plays through its native player, and a phone has less memory to spare.
- A `ReadBehind` store (`ReadBehind::new(capacity)`; the proxy uses `READ_BEHIND_BYTES = 16 * 1024 * 1024`) keeps the last `capacity` bytes the proxy streamed for each upstream URL. With them it keeps:
  - the offset where those bytes start;
  - the file's total length, from `Content-Range: bytes a-b/TOTAL`, or `Content-Length` on a 200;
  - `Content-Type`, `ETag` and `Last-Modified`.

  It holds at most 2 URLs and drops the least recently used. It also forgets a URL 15 minutes after that URL's last request. Its methods take the current `Instant`, so a test can pass a later one.
- One stream at a time fills a URL's bytes: the first for that URL, or one that starts where the stored bytes end. A response that starts anywhere else restarts the URL's bytes at its own offset and takes over. The stream it replaced stops filling: each URL keeps a generation number.
- A request with `Range: bytes=N-`, where N is inside a URL's stored bytes, is answered at once (still after the allowlist check, :624-631). The response is:
  - `206`, with `Content-Range: bytes N-(TOTAL-1)/TOTAL`, `Content-Length: TOTAL-N`, `Accept-Ranges: bytes`, the stored headers, and `Cross-Origin-Resource-Policy: cross-origin`, as `forward` sets it (:650-656);
  - a body of the stored bytes from N. If they end before the file does (E < TOTAL, where E is where the stored bytes end), the body continues with a new upstream GET with `Range: bytes=E-`. When E equals TOTAL, there is no second request.

  That GET is spawned when the request arrives, so Drive's wait overlaps the stored bytes playing. If the WebView drops the response, the GET is aborted.
- Logging follows Task 3.7. The continuation GET goes through `send_with_timeout` with its own `seq`, and its body through Task 3.7's guard. Every line it logs, the mismatched-total case included, comes from Task 3.7's helpers, never from a URL, a path or an error's own text. A request answered from the store logs one line that says so, for example `media proxy: #9 range=bytes=N- from the store, continuing at E`.
- If that GET doesn't answer `206` with `Content-Range: bytes E-…/TOTAL` (the same total), drop the URL's stored bytes and end the body with an error. The WebView's next request then goes upstream, as it does today.
- Every other request goes upstream as today, and its bytes refill the store.
- Tests use a capacity of 256 bytes, below the fake track's 1000 (`TRACK_LEN`, :683), so the stored bytes reach the track's end only when a test streams to it. Fill the store through the proxy with a closed range (`bytes=0-499`), so that E = 500, below TOTAL. Add a gated fake upstream next to `upstream` (:693) and `spawn_upstream` (:757). It records each request's `Range` header in an `Arc<Mutex<Vec<String>>>`, holds its answer until a `tokio::sync::Notify` releases it, and can report another total.
  - `answers_a_resume_from_the_read_behind_bytes`:
    - a request for `bytes=N-`, with N inside the stored bytes and E < TOTAL, receives the stored bytes before the release;
    - after the release, the whole body equals `track()[N..]`, and the last recorded range is `bytes=E-`.
  - `stored_bytes_up_to_the_end_need_no_continuation`: after a stream to the track's end, a request inside the stored bytes makes no upstream request.
  - `an_older_stream_stops_filling_the_store`, a unit test on `ReadBehind` alone: begin stream A at 0, begin stream B at 500, then append bytes from A under its old generation. The stored bytes still equal `track()` at their offsets.
  - `a_request_outside_the_stored_bytes_goes_upstream`.
  - `a_continuation_with_another_total_drops_the_store`.
  - `a_stored_answer_carries_corp`.
  - `keeps_at_most_two_urls`.
  - `forgets_a_url_after_15_idle_minutes`.
  - `never_serves_stored_bytes_for_an_origin_off_the_allowlist`.

**Branch H4: the proxy notices a dead Drive connection sooner.** File: `media_proxy.rs:276-288` (`Clients::new`).
- Add `.tcp_keepalive(Duration::from_secs(30))`. Leave `pool_idle_timeout` at reqwest's 90-second default. A shorter one would make a resume after 60-90 s open a new TLS connection, which lengthens an H1 wait.
- For HTTP/2 keep-alive pings, add `"http2"` to this crate's own reqwest features (`Cargo.toml:54-57`), rather than relying on another crate to turn it on. Then set:
  - `.http2_keep_alive_interval(Duration::from_secs(30))`;
  - `.http2_keep_alive_timeout(Duration::from_secs(10))`;
  - `.http2_keep_alive_while_idle(true)`.
- Its test, `clients_build_with_the_keepalive_options` (`Clients::new()` is `Ok`), is a build check. It passes before the change too, so skip Step 2's failing run. The real check is the owner repeating Task 3.7's Step 1, with no WARN line in the log.

**Branch H3: on Windows, the audio output stays awake for a short while after a pause.** File: `apps/readest-app/src/services/tts/TTSController.ts:470-485` (`#syncAudioKeepAlive`).
- Today the keep-alive tone runs only on Android (:474). It is 40 Hz at gain 0.0008 (`WebAudioPlayer.ts:155-156`), so nobody hears it.
- Start it on Windows too, but only while paused. Stop it after `WINDOWS_PAUSED_KEEP_ALIVE_MS`: 3 minutes, unless the owner picks another length when OKing this branch. The direct-speak case stays Android-only.
- The cost, for the owner's OK: the tone keeps the audio output open, which kept Android devices from sleeping (#7546, :467-469). The laptop may not idle-sleep during that window either. A pause longer than the window still waits on Play.
- Tests, in `src/__tests__/services/tts-controller.test.ts`, next to its keep-alive cases. First give `createMockAppService` (:180-185) an `isWindows = false` parameter that sets `isWindowsApp`. Then:
  - with `isWindowsApp: true`, `pause()` starts the keep-alive, and `resume()` stops it;
  - it stops after `WINDOWS_PAUSED_KEEP_ALIVE_MS`;
  - on a platform that is neither Android nor Windows, nothing starts.
- Device check: Task 5.10 Step 4, item 10.

**Branch H2: no code; report to the owner.** A renderer rebuild happens inside WebView2, and reordering the app's code can't shorten it. It would also gain nothing measurable:
- `handleTogglePlay` (`useTTSControl.ts:1320-1330`) calls `ttsController.resume()` right after two state setters and an un-awaited `emitPlaybackState('playing')`;
- only the synchronous part of the first `tts-playback-state` listener runs before that (`event.ts:31-32`);
- `resume()` reaches `audio.play()` (`MediaOverlayClient.ts:760`) without yielding.

A code change would first need a measurement from inside the page, and no page line reaches `AudioRead.log` today. Adding one means a new dependency (`@tauri-apps/plugin-log`) or a new Tauri command, which needs the owner's OK.

- [ ] **Step 1: Write the chosen branch's failing tests.** H2 has none.
- [ ] **Step 2: Run and see them fail.** Skip this step for H4, whose build check passes already.
  - For Rust, use Task 3.7 Step 3's command.
  - For TypeScript, run `cd apps/readest-app && pnpm test run <the test file>`.
- [ ] **Step 3: Implement the branch as specified.**
- [ ] **Step 4: Run and see them pass.**
  - For Rust, also run the whole `cargo test -p Readest --lib`, with the same setup.
  - For TypeScript (H3), run `src/__tests__/services/tts` (17 files) and `src/__tests__/services/tts-controller.test.ts`.
- [ ] **Step 5: Commit** only the branch's files. Use the message "Resume narration quickly after a pause (OWNER-2)" and the `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>` line, as in the other tasks. Stage the files with one of these lines:
  - H1, whose tests live in the module: `git add apps/readest-app/src-tauri/src/media_proxy.rs`;
  - H4: `git add apps/readest-app/src-tauri/src/media_proxy.rs apps/readest-app/src-tauri/Cargo.toml`, and also `Cargo.lock` (at the repository root) if the build changed it;
  - H3: `git add apps/readest-app/src/services/tts/TTSController.ts apps/readest-app/src/__tests__/services/tts-controller.test.ts`.

### Task 5.10: Ship R5, gate on the Rust tests, and run the device test

- [ ] **Step 1: Run the tests.**
  - `src/__tests__/services/tts`, `src/__tests__/components/tts`, `src/__tests__/services/driveLibrary`, `src/__tests__/services/audiobook-controller.test.ts`;
  - `src/__tests__/services/sync/providers/gdrive` and `src/__tests__/components/settings`;
  - the 25 baseline files;
  - if Task 5.9 built a code branch, its tests: `src/__tests__/services/tts-controller.test.ts` (H3), or the Rust tests as in Task 3.7 Step 5 (H1, H4).
  - Each command takes at most 30 files.
- [ ] **Step 2: Make the Rust tests a release gate.** If the `rust-test` job passed on its last run (`gh run list --workflow release.yml --limit 3`, then that job's result), remove its `continue-on-error`, and add `rust-test` to `publish.needs`, in this push. If it failed, fix the failures first, or report BLOCKED: the exit criteria need it green.
- [ ] **Step 3: Ship** per "Shipping a batch".
- [ ] **Step 4: The owner's device test**, on Windows and on the phone, after the update. This is the roadmap's list.
  1. Google sign-in (a Custom Tab on Android).
  2. Scan the Vault.
  3. Download an EPUB, and reopen it offline.
  4. Stream an audiobook in /player.
  5. Narrate a synced Drive copy in the reader.
  6. With the screen off: pause, then resume from the headset and from the lock screen.
  7. Revoke access at myaccount.google.com/permissions, then recover with Reconnect, with nothing lost: notes, positions and Offline badges are all still there.
  8. Update from the previous release, on both the Windows updater and the Android updater.
  9. If Task 5.9 built a code branch (H1, H3 or H4): on Windows, with the speakers or headphones where the wait showed, narrate a synced Drive copy. Pause it for 2 minutes, press play, and time the wait to the first word with a phone stopwatch, as in Task 3.7 Step 1. Time a 5-second pause the same way. Pass: the 2-minute wait is within 0.5 s of the 5-second one, or under the limit the owner set when OKing the fix (OWNER-2).
  10. If Task 5.9 built branch H3: leave narration paused on the laptop. The laptop still goes to sleep after its usual idle time.

  A failure here is a bug for this phase: report it with the step's number.

---

## R6: Smaller Drive fixes (the doc's step 1d)

These can move to Phase 4 if Phase 1 runs long. Each task follows the same five steps:
1. write the failing test;
2. run it and see it fail;
3. implement;
4. run it and see it pass;
5. commit only the listed files, with the message given.

The test files are the ones named in R1 for the same module.

### Task 6.1: The "sync kept" line tells the truth (VAULT-08)

- **Files:**
  - `GoogleAccountDialog.tsx:78` and `:190-191`;
  - `googleConnection.ts:343-344` stays as it is.
- **Change:** on `needs-drive-access` with `syncKept`:
  - with intent `sync`, call `persistCloudProviderEnabled(envConfig, 'gdrive', true)` and show `_('Sync with Google Drive is on.')`;
  - with intent `library`, show `_('Your Google account is connected for sync only.')`.
  - The old line, "Sync with Google Drive was kept.", goes.
- **Tests:** `GoogleAccountDialog.test.tsx`, one case per intent.
- **Commit:** "Say what a sync-only Google connection means".

### Task 6.2: An old saved built-in client ID isn't treated as a custom client (VAULT-18)

- **Files:** `GoogleAccountDialog.tsx:51`, `GoogleDriveForm.tsx:83`.
- **Change:** `const isCustomClient = !!customClientId && !isBuiltInGoogleClientId(customClientId);`, the same rule as `googleConnection.ts:463`.
- **Tests:** with `customClientId` set to the built-in ID, the dialog shows the Gmail field, and the connect call passes the typed email.
- **Commit:** "Treat a saved built-in Google client ID as the built-in client".

### Task 6.3: A moved or recreated Vault folder is found again (VAULT-04)

- **Files:** `library.ts`, the scan catch in `runDriveSync` (:312-318).
- **Change:** this applies when the connection uses the built-in client (`getGoogleConnectionState().clientSource === 'built-in'`), the scan of the saved root fails with a `DriveApiError` 404 or 403 that is not rate-limited, and this run hasn't retried yet. Then:
  1. run `checkVaultAccess(api, getDefaultVaultFolderId())`;
  2. if it is `ok` and names another folder, save `library.folderId` and `folderName` through `saveLibrarySettings`;
  3. scan once more.
  - Rescan triggers it too, so no extra button is needed.
- **Tests:** `library.test.ts`:
  - a 404 root that has moved re-finds the Vault, saves the new folder and scans it;
  - with a custom client, no re-find;
  - a second failure returns the error without looping.
- **Commit:** "Find the Vault folder again when the saved one is gone".

### Task 6.4: Shortcuts use their target's size and version (VAULT-09)

- **Files:** `scanner.ts:63-70` (`toMedia`), plus a shortcut-target lookup.
- **Change:** for a file whose `shortcutDetails` points elsewhere, read the target with `api.getFile(targetId)`:
  - at most 4 at a time;
  - cached per scan by target ID.
  - Build `DriveMediaFile` from the target's `size`, `modifiedTime` and `md5Checksum`.
  - If the lookup fails, keep today's values and log a warning.
  - If Task 3.6 was built, raise `DRIVE_SCANNER_VERSION` (`changes.ts`) by one in the same commit. Otherwise starts that only check keep the old sizes and versions for up to a day.
- **Tests:** `scanner.test.ts`:
  - a shortcut to an EPUB gets the target's size and `modifiedTime`;
  - two shortcuts to one target cost one lookup;
  - a failed lookup keeps the shortcut.
- **Commit:** "Read a Drive shortcut's size and version from its target".

### Task 6.5: An offline copy still opens when Drive has a newer version (VAULT-12)

- **Files:** `openDriveEpub.ts:42-73`, `editions.ts:55-67` (`findCurrentCopy`), `DriveEditionPicker.tsx` (the EPUB row's badge).
- **Change:**
  - When there is no current copy, the download fails, and an older copy exists (its record and file are on the device, with a different stamp): open the older copy, with the plain-English toast `Opened the downloaded version; a newer one is on Google Drive.`.
  - The picker shows `_('Update available')` instead of hiding `Offline` for such a copy.
  - Add `findAnyCopy(appService, epubKey)` to editions.ts. It returns the copy, whatever its stamp.
- **Tests:**
  - offline, a stale copy opens with the toast;
  - online, the newer version downloads as today;
  - the picker model marks the row `updateAvailable`.
- **Commit:** "Open the downloaded copy when a newer Drive version can't be fetched".

### Task 6.6: A failed EPUB download retries once (VAULT-13)

Task 5.3 already added the stall timeout.

- **Files:** `openDriveEpub.ts:61-64`, the download call.
- **Change:** on a `DriveTimeoutError` or an `offline` error (`classifyDriveError`), download once more, then fail as today. Streaming to a temporary file is left for later: Task 5.3's stall rule bounds the hang, and the files are a few MB.
- **Tests:**
  - one stall, then success: opens;
  - two stalls: fails with the existing message.
- **Commit:** "Retry a stalled Drive EPUB download once".

### Task 6.7: Drive books lose the file actions that can't work (UI-08)

- **Files:**
  - `libraryUtils.ts:1396` and `:1404` (`getBookContextMenuItemIds`);
  - `components/metadata/BookDetailView.tsx:333`;
  - the metadata editor, `components/metadata/BookDetailEdit.tsx`.
- **Change:**
  - For `isDriveBook(book)`, skip `showInFinder` and `sendNearby`.
  - For format `GDRIVE`, show `_('Google Drive')` as the format.
  - In the editor, make the title and author read-only for Drive books, with the note `_('Set from the Vault folder name.')`.
- **Tests:**
  - the menu ids for a Drive stub lack both actions, and a local book keeps them;
  - the detail view shows "Google Drive";
  - the editor's title field is read-only for a stub.
- **Commit:** "Hide file actions that don't apply to Drive books".

### Task 6.8: The player's loading screen has Back and a message (UI-15). Only if decision 8 is yes.

- **Files:** `apps/readest-app/src/app/player/page.tsx:450-452`.
- **Change:**
  - In the loading branch, render `PlayerHeader` (title and Back) above the spinner.
  - After 5 s, for a Drive audiobook, add `_('Connecting to Google Drive…')` under it.
- **Tests:** `src/__tests__/app/player/page-drive.test.tsx`:
  - Back is visible while loading;
  - the message appears after 5 s with fake timers.
- **Commit:** "Show Back and a status line while a Drive audiobook opens".

### Task 6.9: Only the installed release registers the sign-in links on Windows (PLAT-10)

- **Files:** `apps/readest-app/src-tauri/src/lib.rs:874-878`.
- **Change:**
  - Add `fn should_register_deep_links(debug: bool, identifier: &str) -> bool { !debug && identifier == "com.audioread.app" }`.
  - Call `register_all()` only when `should_register_deep_links(cfg!(debug_assertions), &app.config().identifier)`.
  - Dev builds and the test build, which uses an identifier override, no longer take over `audioread://` or the Google scheme. The release re-registers on every start, so it always owns them.
- **Tests:** a Rust unit test in lib.rs:
  - release and `com.audioread.app` give true;
  - debug gives false;
  - another identifier gives false.
  - The `rust-test` job runs it; locally, use Task 4.4's command.
- **Commit:** "Register the deep-link schemes only from the installed release".

### Task 6.10: Ship R6

- [ ] Run the test files of the tasks above, the 25 baseline files, and wait for `rust-test` in CI. Then ship per "Shipping a batch".
- [ ] **Owner's check:** on Windows, after a dev or test-build run, Google sign-in in the release still returns to the release app.

---

## Batch A: The overnight aligner (FEAT-21; laptop only, no release; the night runner was dropped on 2026-12-18)

**Changed on 2026-12-18: the night runner is dropped.** Told what the runner would do, the owner answered "dont run it, i like doing it by hand after i edit audiobook and epubs". Asked "Drop the overnight runner from Phase 1?", they answered "Drop it". So:
- **Built, and kept:** Tasks A.1 to A.8. Engine 3.1 was installed at `D:\align-library.mjs`, and the owner runs it by hand through `D:\Align sync files.cmd`. The wrapper's module (Task A.8) stays in the wrapper repo, unused.
- **Dropped:** Tasks A.9 to A.11: the night runner, the morning note, the controls, the scheduled tasks, the `D:\Audiobooks\@ToAlign` queue folder and the supervised night. Their text stays below as a record. Don't build them, register nothing, and change no power or Windows Update setting.
- **Its own folder (asked on 2026-12-18).** The owner asked: "Can you make a folder for `D:\align-library.mjs` in D:\@Projects that contains all its files, and all the files it will generate should be present in the folder?" They chose one folder that also holds the history and tests ("Yes, one folder"). They OK'd deleting the old copies once a dry run passes from the new folder ("Yes, delete them"). `D:\@Projects\align-library\` holds:
  - `align-library.mjs`, the engine; `Align sync files.cmd`, the launcher; `align-library.log`, the log; `README.md`, the guide to manual runs;
  - `work\`, the engine's work folder with its lock, moved from `%LOCALAPPDATA%\AudioRead\align-work` (an engine change);
  - `old-versions\`, the 1.x, 3.0, 3.1 and 3.2 copies;
  - `dev\`, the wrapper repo from `D:\@Projects\AudioRead-tools\overnight-align\`, and `dev-notes\`, the batch's working notes from `D:\@Projects\AudioRead-tools\sdd-batch-a\`.

  Each book's `Sync` folder stays in the book folder, because the app reads it there. stalign stays where npm installed it.
- **Done on 2026-12-19.** Everything that was left to do is done:
  - **Engine.** The whole-batch review's engine findings are fixed in version 3.2 (`7992992` in the wrapper repo). Version 3.3 (`9ddc610`) keeps the work folder in `work\` next to the script. 64 tests pass, and a CLI review of 3.3 found nothing critical or important.
  - **Task A.9.** Its unfinished files are committed, marked as dropped (`42e6f0c`), and the `.test\` scratch folder is gone.
  - **The log.** Its 2 old lines read `<Vault>` in place of the Vault's real path.
  - **The folder.** It is built as above. Engine 3.3 is installed there after a hash check (SHA-256 `5905A7B1…AB085`, the same as `dev\engine`). Dry runs from it passed:
    - on a test folder;
    - on the Vault, where all 135 folders came out as expected;
    - on `D:\Audiobooks`, which matches the accepted table.
  - **Deleted, as the owner OK'd:**
    - the aligner files at the root of `D:\`, every one of them moved into the folder first;
    - `D:\@Projects\AudioRead-tools\`, which was empty;
    - `%LOCALAPPDATA%\AudioRead`. A check from outside the Claude app confirms it is gone. That check is needed because programs the app starts see a private copy of `%LOCALAPPDATA%`.
  - **`.stalign_cache` folders.** None were found in `D:\Audiobooks` or the Vault, so there was nothing to delete.
  - **The guide** is the folder's `README.md`.

**Added on 2026-12-17.** Asked "Build the overnight runner, using an @ToAlign queue folder plus the Vault?", the owner answered "include this in phase one". So this batch needs no further OK to start. Its owner gates are in Task A.11.

**Design:** `D:\@Projects\AudioRead-notes\vault-aligner-design-2026-12-17.md`, checked by three reviewers on 2026-12-17. Their evidence is in `D:\@Projects\AudioRead-notes\overnight-align-review-2026-12-17\`:
- `rule.mjs`: the mixed-folder rule as tested;
- `table.md`: its verdict for every book folder in the Vault and on `D:\Audiobooks`;
- `review-journal.jsonl`: the script facts and the operations check this batch follows.

**What it builds.**
- **The engine** is the owner's aligner, `D:\align-library.mjs` (version 3.0, outside this repo). As the design says, it gets the mixed-folder rule, `--stop-at`, a time limit per step, and a cleanup of what a stopped run leaves. It also gets four changes the design implies (deviation 15): its log writes `<Vault>` in place of the Vault's real path, a free-space check before each book, a skip file, and a check that a kept speech-recognition cache holds every track.
- **The wrapper** lives in `D:\@Projects\AudioRead-tools\overnight-align\`, its own git repository with no remote. Task Scheduler starts it at 01:00. It waits until the laptop is idle and on mains power, runs the engine over `D:\Audiobooks\@ToAlign` and the Vault's `Audiobooks` folder, stops everything by 06:45 and leaves a morning note.

**Times** (local): the task starts at 01:00. A run, or a restart after a power cut, starts no later than 06:00, which leaves 45 minutes. The engine starts no new book after 06:15 (`--stop-at`). The wrapper stops everything at 06:45. The morning note shows at the first logon or unlock after 06:00.

**Rules for this batch.**
- **Nothing here touches this repo**, so nothing here publishes a release. Commit to the wrapper repo after each task, with the usual Co-Authored-By line. It never gets a remote.
- **Privacy.** The owner's rule: "never print, log or commit the Vault's Drive folder ID, the resolved H:\.shortcut-targets-by-id path, or the target of H:\My Drive\The Vault.lnk; call it <Vault>. The morning notification shows book names only." So:
  - only the wrapper resolves `H:\My Drive\The Vault.lnk`, at run time, into a variable it never writes out;
  - no engine build runs over the Vault before Task A.6, because version 3.0 logs the resolved path (`align-library.mjs:975`);
  - book names may appear in the wrapper repo, which has no remote, but never in this repo.
- **Test on copies first.** Tests use temporary folders, a fake local Vault and copies of books, all under the wrapper repo's `.test\` folder. Until the supervised night, the real Vault and `D:\Audiobooks` are only read, by dry runs whose `--log` points into `.test\`.
- **Owner gates** (Task A.11): ask the owner, through the session that started you, before registering the scheduled tasks, before changing any power or Windows Update setting, and before the first real night.
- **Line numbers** are from `align-library.mjs` 3.0. Re-read before each edit: earlier tasks move them.
- **Disk space** is short on C: and D:. Delete nothing outside `.test\` and the engine's own work folder without asking the owner.
- **Windows PowerShell 5.1**, not the Store's pwsh 7, runs every wrapper script. Its WinRT toast types load only in 5.1. Tests use the installed Pester 3.4.0, whose syntax is `Should Be`, `Should Match`, `Should Throw`. In Pester 3, `Should Contain` tests a file's content, so test list membership as `($list -contains $x) | Should Be $true`.
- **Text is UTF-8.** Book names hold letters such as é and ć, and Windows PowerShell 5.1 reads and writes ANSI by default. So:
  - read the engine log through a `System.IO.FileStream` seeked to the recorded byte offset, decoded as UTF-8 (`New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)`). The engine writes it as UTF-8;
  - write every file (`status.json`, `report.json`, `report.txt`, `hangs.json`, `skip.txt`, `wrapper.log`) with `$utf8 = New-Object System.Text.UTF8Encoding($false)`, through `[System.IO.File]::WriteAllText` or `AppendAllText`. Never `Out-File`, `Set-Content` or `Add-Content`;
  - read any other text file with `[System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8)` or `Get-Content -Encoding UTF8`;
  - `skip.txt` has no BOM. The engine strips a leading BOM when it reads it (Task A.3), in case the owner saves it from Notepad with one;
  - save every `.ps1` and `.psm1` file as UTF-8 with a BOM, so 5.1 reads characters such as `·` correctly;
  - a Pester case uses a made-up name with é and ć (Task A.8).

### Task A.1: Back up the engine, set up the wrapper repo and make the engine testable

**Files:**
- Create in `D:\@Projects\AudioRead-tools\overnight-align\`: `engine\align-library.v3.0.mjs`, `engine\align-library.mjs`, `tests\engine\helpers.mjs`, `tests\engine\fake-stalign.mjs`, `tests\engine\baseline.test.mjs`, `.gitignore`
- Create: `D:\align-library.v3.0.mjs`, the backup the owner can see
- Don't modify `D:\align-library.mjs` before Task A.7

- [ ] **Step 1: Back up.**
  - Create the folder and run `git init`.
  - Copy `D:\align-library.mjs` to `engine\align-library.v3.0.mjs`, to `engine\align-library.mjs` and to `D:\align-library.v3.0.mjs`. Never edit or delete the two backups.
  - Record the SHA-256 from `Get-FileHash` in the first commit's message. Task A.7 checks it.
  - `.gitignore`: `.test/` and `*.log`.
  - Commit: "Engine 3.0 as found, before any change".
- [ ] **Step 2: Make the engine importable without running it.** In `engine\align-library.mjs`, wrap lines 911-1010, from `const args = process.argv.slice(2);` to `process.exitCode = …`, in `function main() { … }`. Then add at the end of the file:
  ```js
  if (import.meta.main) main();
  ```
  Node v26.15.0, installed here, supports `import.meta.main`. It is true when node starts the file, both directly and through a junction, and false on import. Don't compare `process.argv[1]` with `import.meta.url`: node follows links for the main module but `argv[1]` keeps the path as given, so a start through a junction would skip `main()` and exit 0 silently.
  At 3.0, no function outside that block reads a variable the block declares: `processBookFolder` gets `opts` as a parameter, and `logFile` is module-level (:55). If that has changed, stop and report BLOCKED.
- [ ] **Step 3: A test-only stalign override.** Make this the first line of `resolveStalignEntry` (:77):
  ```js
  if (process.env.ALIGN_LIBRARY_STALIGN_ENTRY) return process.env.ALIGN_LIBRARY_STALIGN_ENTRY; // tests only
  ```
  `tests\engine\fake-stalign.mjs` stands in for stalign. It appends its arguments as one line to `FAKE_STALIGN_LOG`, if set. Then it acts on `FAKE_STALIGN`: `sleep:<seconds>` sleeps and exits 0, `fail` exits 1, and anything else exits 0 at once.
- [ ] **Step 4: Test helpers** in `tests\engine\helpers.mjs`:
  - `tempRoot(name)` makes a fresh folder under `.test\`.
  - `makeBook(dir, { files, dirs })` creates empty files with the given names. `dirs` maps a subfolder's name to its file names.
  - `makeEpub(file, title)` writes a minimal real EPUB through PowerShell's `System.IO.Compression.ZipFile`: `META-INF/container.xml` pointing at `content.opf`, which holds `<dc:title>`. A `null` title leaves the element out.
    - Build the ZIP with `[System.IO.Compression.ZipFile]::Open($path, 'Create')` and `CreateEntry('META-INF/container.xml')` and `CreateEntry('content.opf')`, writing each entry through a `StreamWriter` with `New-Object System.Text.UTF8Encoding($false)`.
    - Entry names use forward slashes. Don't use `CreateFromDirectory`: in PowerShell 5.1 it writes `META-INF\container.xml`, which `readEpubTitle`'s `GetEntry('META-INF/container.xml')` doesn't find.
  - `runEngine(args, { root, engine, fake, env })` runs `node <engine> …args --log <root>\engine.log`. It sets `LOCALAPPDATA` to `<root>\local`, so `align-work` is the test's own. With `fake`, it also sets `ALIGN_LIBRARY_STALIGN_ENTRY` and `FAKE_STALIGN`. It returns the exit code, stdout, stderr and the log's text.
  - `runEngine` also removes Calibre's folder from the child's `PATH`: every folder that `where.exe ebook-convert` reports (Calibre is installed here). Then the Calibre repair (:684) can't start, so with `FAKE_STALIGN=fail` a book fails in a second, after exactly one markup call. Without this, each failure runs the real `ebook-convert` on the fixture EPUB, and a repair that works logs a second markup call.
  - The engine path comes from `ALIGN_LIBRARY_ENGINE`, else `engine\align-library.mjs`.
- [ ] **Step 5: Baseline test** (`baseline.test.mjs`). Build three folders: one EPUB with one m4b; 2 EPUB editions with 2 m4b narrations, all of one book; and one EPUB with no audio. Dry-run `engine\align-library.v3.0.mjs` and `engine\align-library.mjs` over them.
  - From each log, keep only the per-folder verdict lines: after removing a line's leading timestamp, those that start with `Already synced: `, `Would create Sync for: `, `Would complete Sync for: ` or `Skipping "`.
  - The two lists must be equal, in order. The header, "Discovered" and summary lines are left out, because Tasks A.2 and A.6 change them on purpose.
  - Use made-up titles here and in every test.
- [ ] **Step 6:** `node --test tests/engine/` passes. Commit: "Make the engine importable, with a test-only stalign override".

### Task A.2: The mixed-folder rule

**Files:** Modify `engine\align-library.mjs`. Create `tests\engine\rule.test.mjs`.

The design's rule: a folder is aligned only when all its EPUBs and audiobooks name the same book. When a file name gives no title, the EPUB's own title is used. Audio split into "(Part N of M)" files is flagged. Any other folder is skipped and reported as needing sorting.

- [ ] **Step 1: Port the rule.**
  - Copy `stemOf`, `pre`, `fin`, `SEP`, `titleKey`, `titleSegs`, `looseKey` and `sameBook` from `rule.mjs` unchanged. `looseKey` calls `stemOf` (`rule.mjs:4`), and the engine has no function of that name, so leaving it out would make every loose-files folder throw a `ReferenceError`. Leave out its unused `SEQUEL` and its CLI block.
  - Inside `looseKey`, rename the local `pre` to `prefix`. It shadows the function `pre`.
  - Add `readEpubTitle` and `judgeBook`:
  ```js
  // The EPUB's own <dc:title>, for a file name that gives no title. Same ZIP route as inspectGnp.
  function readEpubTitle(epubPath) {
    const psScript = [
      "$ErrorActionPreference = 'Stop'",
      "[Console]::OutputEncoding = [System.Text.Encoding]::UTF8",
      "Add-Type -AssemblyName System.IO.Compression.FileSystem",
      "$zip = [System.IO.Compression.ZipFile]::OpenRead($env:TARGET_EPUB)",
      "try {",
      "  $r = New-Object System.IO.StreamReader($zip.GetEntry('META-INF/container.xml').Open())",
      "  try { $c = $r.ReadToEnd() } finally { $r.Dispose() }",
      "  $opf = [regex]::Match($c, 'full-path=\"([^\"]+)\"').Groups[1].Value",
      "  $r = New-Object System.IO.StreamReader($zip.GetEntry($opf).Open())",
      "  try { $o = $r.ReadToEnd() } finally { $r.Dispose() }",
      "  [regex]::Match($o, '<dc:title[^>]*>([^<]*)</dc:title>').Groups[1].Value",
      "} finally { $zip.Dispose() }",
    ].join("\n");
    const encoded = Buffer.from(psScript, "utf16le").toString("base64");
    const res = spawnSync("powershell", ["-NoProfile", "-NonInteractive", "-EncodedCommand", encoded], {
      env: { ...process.env, TARGET_EPUB: epubPath },
      encoding: "utf8",
    });
    if (res.error || res.status !== 0) return "";
    return res.stdout.trim()
      .replace(/&#(\d+);/g, (_, n) => String.fromCodePoint(Number(n)))
      .replace(/&quot;/g, '"').replace(/&apos;/g, "'").replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
  }

  const SPLIT_AUDIO = /[({\[][^)}\]]*\b(part )?\d+ of \d+\b/i;

  /** { pass, reason?, relaxed[] }: do all EPUBs and audiobooks in this folder name the same book? */
  function judgeBook(bookDir, epubs, audiobooks) {
    const folder = path.basename(bookDir);
    const items = [];
    for (const e of epubs) {
      let key = titleKey(e.stem);
      let segs = titleSegs(e.stem);
      if (!key) {
        const own = readEpubTitle(e.fullPath);
        if (own) { key = titleKey(own); segs = titleSegs(own); }
      }
      items.push({ name: e.filename, key, segs });
    }
    for (const a of audiobooks) {
      if (a.kind === "loose-files") {
        const lk = looseKey(a.sourceFiles.map((f) => path.basename(f)), folder);
        items.push({ name: a.relativeAudioPath, key: lk.key, segs: [] });
      } else {
        const raw = a.kind === "directory" ? a.relativeAudioPath : path.parse(a.relativeAudioPath).name;
        items.push({ name: a.relativeAudioPath, key: titleKey(raw), segs: titleSegs(raw) });
      }
    }
    const split = audiobooks.map((a) => a.relativeAudioPath).filter((n) => SPLIT_AUDIO.test(n));
    if (split.length) return { pass: false, reason: `split audiobook: ${split.join(", ")}`, relaxed: [] };
    const bad = items.filter((x) => !x.key);
    if (bad.length) return { pass: false, reason: `no title in ${bad.map((x) => x.name).join(", ")}`, relaxed: [] };
    const relaxed = [];
    for (let i = 0; i < items.length; i++) {
      for (let j = i + 1; j < items.length; j++) {
        const m = sameBook(items[i], items[j]);
        if (!m) return { pass: false, reason: `"${items[i].key}" vs "${items[j].key}"`, relaxed: [] };
        if (m !== "equal") relaxed.push(`"${items[i].key}" ~ "${items[j].key}"`);
      }
    }
    return { pass: true, relaxed };
  }
  ```
  This matches `rule.mjs`'s `judge` input for input. Engine kind `directory` keeps its whole name, `single-file` drops its extension, and `loose-files` uses the tracks' common prefix, falling back to the folder's name. The one addition is the EPUB-title fallback.
- [ ] **Step 2: Call it in `processBookFolder`.** After the "Skipping" return (:634-637) and before `isNew` (:639):
  ```js
    const verdict = judgeBook(bookDir, epubs, audiobooks);
    if (!verdict.pass) {
      log(`Needs sorting: "${name}" (${verdict.reason})`);
      return "needs-sorting";
    }
  ```
  After the `complete` return (:641-644) and before the dry-run branch (:645):
  ```js
    if (verdict.relaxed.length) log(`Title check: "${name}" matched by part of a title (${verdict.relaxed.join("; ")})`);
  ```
  The rule runs before the completeness check so that a dry run judges every folder, which Task A.7 needs. A complete folder that fails the rule is then reported every night it sits in a target, which is what the owner needs to see. The partial-match line comes after the check, so complete books don't repeat it nightly.
- [ ] **Step 3: Count it.** In `main`, count `needs-sorting` on its own; today it would fall into `skipped` (:997). Add `Needs sorting: N` after "Already synced" in both summary lines (:1005-1009).
- [ ] **Step 4: Tests** (`rule.test.mjs`):
  1. Export `titleKey` and `titleSegs`. For at least 30 made-up names, they must give exactly what `rule.mjs`'s functions give. Import those from `D:\@Projects\AudioRead-notes\overnight-align-review-2026-12-17\rule.mjs`. Cover each step of `pre` and `fin`:
     - a leading `[..]` group, the cut at ` [`, `(..)` and `{..}` groups, and an unclosed `[`;
     - diacritics and `&`;
     - a series index (`01 - `, `06.1 - `) and a trailing ` - 001`;
     - "The Annotated", "(Unabridged)", "A Novel", "SFX Enhanced";
     - the ` - `, `: ` and ` ~ ` separators, and a name with ` [` (no segments).
     Also export `looseKey` and test it directly, since `rule.mjs` doesn't export its own. Made-up track names with a common title, such as `Brass Lantern 01.mp3` and `Brass Lantern 02.mp3`, give that title's key with `src: "parts"`. Tracks named only by chapter, such as `01.mp3` and `02.mp3`, give the folder name's key with `src: "folder"`. Neither throws.
  2. Dry runs on fixture folders, each checked against `rule.mjs`'s `judge` on the same names:
     - one book with 2 EPUB editions and 2 narrations: "Would create", no "Needs sorting";
     - two different books in one folder: "Needs sorting", no "Would create";
     - an m4b pair named "(Part 1 of 2)" and "(Part 2 of 2)": "Needs sorting (split audiobook: …)";
     - loose tracks named only by chapter: judged by the folder's name;
     - a subfolder of tracks (kind `directory`): judged by the subfolder's name;
     - an EPUB named `[Publisher (City).epub` whose `<dc:title>` matches the audio: passes. This is the one case where `rule.mjs` flags and the engine passes;
     - the same EPUB without `<dc:title>`: "Needs sorting (no title in …)";
     - a title matched only by a segment: passes, with a "Title check" line.
  3. The summary line counts "Needs sorting".
  4. The baseline test still passes.
- [ ] **Step 5:** Commit: "Skip folders whose EPUBs and audiobooks name different books".

### Task A.3: Checks between books: `--stop-at`, `--skip-file`, `--min-free-gb`

**Files:** Modify `engine\align-library.mjs`. Create `tests\engine\between-books.test.mjs`.

- [ ] **Step 1: The flags.** Add `"--stop-at"`, `"--skip-file"` and `"--min-free-gb"` to `VALUE_FLAGS` (:48). In `main`, parse them into `opts`. A bad value prints the problem and `usage()`, then exits 1.
  ```js
  /** "HH:MM": the next such time after `from`. "YYYY-MM-DDTHH:MM[:SS]": that local time. Else null. */
  export function parseStopAt(value, from = new Date()) {
    let m = /^(\d{1,2}):(\d{2})$/.exec(value ?? "");
    if (m) {
      const [h, min] = [Number(m[1]), Number(m[2])];
      if (h > 23 || min > 59) return null;
      const d = new Date(from);
      d.setHours(h, min, 0, 0);
      if (d <= from) d.setDate(d.getDate() + 1);
      return d;
    }
    m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})(?::(\d{2}))?$/.exec(value ?? "");
    if (!m) return null;
    const [y, mo, day, h, min, s] = m.slice(1).map((x) => Number(x ?? 0));
    const d = new Date(y, mo - 1, day, h, min, s);
    // Date rolls over (hour 26 becomes the next day), so a field out of range shows up as a changed part.
    if (d.getFullYear() !== y || d.getMonth() !== mo - 1 || d.getDate() !== day ||
        d.getHours() !== h || d.getMinutes() !== min || d.getSeconds() !== s) return null;
    return d;
  }
  ```
  - The absolute form thus needs month 1-12, a day that exists in that month, hour 0-23, and minute and second 0-59.
  - `--skip-file <path>`: a UTF-8 text file with one book folder name per line, matched case-insensitively against `path.basename(bookDir)`. Strip a leading BOM (`\uFEFF`), split on `/\r?\n/`, trim each line and drop empty ones. A missing file counts as empty. Read it once, at start.
  - `--min-free-gb <n>`: a number of 0 or more. Without the flag there is no space check, as today.
  - The wrapper passes the absolute form of `--stop-at`, computed for the night. `HH:MM` is for manual runs.
- [ ] **Step 2: The stop time.** In `main`'s loop (:991), before `processBookFolder`, in real runs only:
  ```js
    if (!opts.dryRun && opts.stopAt && new Date() >= opts.stopAt) {
      leftForNextRun = bookDirs.length - i;
      log(`\nStop time reached (${opts.stopAtText}); ${leftForNextRun} book folder(s) not checked, left for the next run.`);
      break;
    }
  ```
  The loop needs an index: `for (let i = 0; i < bookDirs.length; i++) { const dir = bookDirs[i]; … }`. Add `| Left for the next run: N` to the "Done." line.
- [ ] **Step 3: The skip file and the space check** go in `processBookFolder`, after the dry-run branch (:645-648) and before "=== Processing" (:650), so a dry run still shows the folder's real state:
  ```js
    if (opts.skipNames.has(name.toLowerCase())) {
      log(`Skipped "${name}": listed in the skip file.`);
      return "skipped-listed";
    }
    if (opts.minFreeGb !== null) {
      const GB = 1024 ** 3;
      const need = opts.minFreeGb * GB + 2.5 * largestPendingAudioBytes(plan);
      const stats = fs.statfsSync(WORK_ROOT);
      const free = stats.bavail * stats.bsize;
      if (free < need) {
        log(`Skipped "${name}": not enough free space on ${path.parse(WORK_ROOT).root} (needs ${(need / GB).toFixed(1)} GB, has ${(free / GB).toFixed(1)} GB).`);
        return "skipped-space";
      }
    }
  ```
  `largestPendingAudioBytes(plan)` returns the largest total size, over the audiobooks that still miss a `.gnp`, of `listAudiobookFiles(ab)` (:325), using `fs.statSync(f).size`. Only one audiobook is staged at a time (`withStagedAudioDir`, :528-549), so the largest one sets the peak. A stat on a Drive file reads metadata only. The check is the design's "10 GB free plus 2.5 times the largest waiting audio file", made per book, because only the engine knows each book's audio.
- [ ] **Step 4: Count them.** Add `Skipped (skip file): N` and `Skipped (low space): N` to the "Done." line. The dry-run line is unchanged, because a dry run returns before both checks.
- [ ] **Step 5: Tests** (`between-books.test.mjs`). Real runs with `FAKE_STALIGN=fail` and Calibre off `PATH` (`runEngine`, Task A.1), so a processed book fails in a second. `FAKE_STALIGN_LOG` then shows exactly one markup call per processed book:
  1. `parseStopAt`: a later time today; an earlier time and the same minute (both tomorrow); the absolute form, with and without seconds; `24:00`, `6.15`, an empty value, `2026-12-18T26:15` and `2026-13-45T06:99` (all null).
  2. An absolute stop time in the past, with two books: "Stop time reached", no "=== Processing", and "Left for the next run: 2".
  3. A skip file listing one of two books: that one logs `Skipped "<name>": listed in the skip file.` and the other reaches "=== Processing". `FAKE_STALIGN_LOG` holds one markup call. Repeat with the skip file written as UTF-8 with a BOM and a made-up name holding é and ć: it still matches.
  4. `--min-free-gb 100000`: "not enough free space". `--min-free-gb 0`: processed.
  5. A dry run with all three flags behaves like one without them.
  6. A bad `--stop-at` exits 1 with the usage text.
- [ ] **Step 6:** Commit: "Add --stop-at, --skip-file and --min-free-gb".

### Task A.4: A time limit for each step (`--step-limit`)

**Files:** Modify `engine\align-library.mjs`. Create `tests\engine\step-limit.test.mjs`.

- [ ] **Step 1: The limit.** Add `"--step-limit"` to `VALUE_FLAGS`. It takes minutes, decimals allowed, and defaults to 120. Set a module-level `let stepLimitMs = 120 * 60_000;` from it in `main`. Why 120: the longest book in the owner's log took 40 minutes in all, and the longest audio (about 54 hours) took 36. At the slowest rate in the log, about 2 minutes per audio hour, a 54-hour book's speech step would take about 110 minutes.
  ```js
  class StepTimeout extends Error {}
  function failIfTimedOut(res, what) {
    if (res.error?.code === "ETIMEDOUT") {
      throw new StepTimeout(`${what} ran past the ${stepLimitMs / 60_000}-minute step limit and was stopped`);
    }
  }
  ```
- [ ] **Step 2: Apply it to every external program.** Add `timeout: stepLimitMs` to the `spawnSync` options, and call `failIfTimedOut(res, "<what>")` before the existing `if (res.error)`:
  - stalign (:142), as `` `stalign ${args[0]}` ``;
  - `ebook-convert` (:151). Call `failIfTimedOut` before `if (res.error) return false;`, so a hung repair isn't read as "not installed";
  - `ffprobe` (:195) and `ffmpeg` (:233);
  - PowerShell in `inspectGnp` (:291);
  - `readEpubTitle` gets the timeout too. On a timeout it returns `""`, so the folder is flagged as needing sorting rather than failed;
  - `npm root -g` (:84) gets a fixed 2-minute timeout.
- [ ] **Step 3: Never retry a step that hung.**
  - In the markup `catch` (:681), the first line is `if (err instanceof StepTimeout) throw err;`, so no Calibre repair follows.
  - In the speech-recognition retry (:733-736), use `if (err instanceof StepTimeout || attempt >= 2) throw err;`.
  - `copyFileSync` from Drive runs inside the engine's own process, so no timeout can stop it. The wrapper's 06:45 stop and its two-nights rule (Task A.9) cover a hung Drive read.
- [ ] **Step 4: Tests** (`step-limit.test.mjs`). Two books, `FAKE_STALIGN=sleep:30`, `--step-limit 0.05` (3 seconds):
  - each book's "Failed on" line says "step limit", and no "trying Calibre" line appears;
  - `FAKE_STALIGN_LOG` shows one markup call per book, so the second book still ran;
  - the whole run takes under 20 seconds;
  - afterwards no process whose command line holds `fake-stalign` is left (`Get-CimInstance Win32_Process`).
- [ ] **Step 5:** Commit: "Stop any step that runs past --step-limit".

### Task A.5: Clean up what a stopped run left

**Files:** Modify `engine\align-library.mjs`. Create `tests\engine\cleanup.test.mjs`.

A forced stop skips the `finally` that removes a stage folder (:546-548), the end-of-run removal of `WORK_TMP` (:1004) and the rename in `installFile` (:180-185). A stage folder can hold a 4 GB audio copy.

- [ ] **Step 1: At the start of a real run**, right after `acquireLock` (:964) and before `prepareStalign` (:965), which re-creates `WORK_TMP`:
  ```js
  function removeLeftovers() {
    let removed = 0;
    for (const e of fs.readdirSync(WORK_ROOT, { withFileTypes: true })) {
      if (!e.isDirectory() || e.name === "tmp") continue;
      let inner = [];
      try { inner = fs.readdirSync(path.join(WORK_ROOT, e.name), { withFileTypes: true }); } catch { continue; }
      for (const s of inner) {
        if (s.isDirectory() && s.name.startsWith("stage_")) {
          fs.rmSync(path.join(WORK_ROOT, e.name, s.name), { recursive: true, force: true });
          removed++;
        }
      }
    }
    fs.rmSync(WORK_TMP, { recursive: true, force: true });
    if (removed) log(`Removed ${removed} audio work folder(s) left by a stopped run.`);
  }
  ```
  It keeps the `emit_*` folders. stalign writes one emissions file per audio file. Each is written as `.partial` and renamed when its track is done (`emit.js:208`, `:220`), and the `.partial` appears only when that track starts. `completeEmissions` (:552-561) throws away a folder that still holds a `.partial`. But a stop between two tracks leaves the finished tracks' files and no `.partial`, so at 3.0 a kept folder is not always a usable cache. Step 3 adds the missing check; after it, a killed book reuses only a complete set.
- [ ] **Step 2: In each book's Sync folder**, right after the "=== Processing" line (:650):
  ```js
    for (const n of (fs.existsSync(syncDir) ? fs.readdirSync(syncDir) : [])) {
      if (n.toLowerCase().endsWith(".partial")) {
        fs.rmSync(path.join(syncDir, n), { force: true });
        log(`   Removed Sync/${n}, left by a stopped run.`);
      }
    }
  ```
  A `.partial` exists only when a stop came during `installFile`, and then the book is incomplete, so it reaches this line on the next run. In the Vault, Drive moves the file to its trash.
- [ ] **Step 3: An emissions cache must hold every track.** stalign names each track's emissions file after the audio file: `basename(filename, extname(filename)) + ".emissions"` in the output folder (`dist/emit/emit.js:108-109`), next to a `.identity` file. The staged copies keep the source's base name (`withStagedAudioDir`, :537 and :542). Nightly stops make a stop between two tracks of a multi-track book likely. So `completeEmissions` (:552-561) also requires one non-empty `<name>.emissions` for every audio file of the audiobook, else it removes the folder, as it does for a `.partial`:
  ```js
  /** An emissions folder is a usable cache only when nothing in it is still ".partial"
   *  and every audio file has its "<name>.emissions" (stalign's naming, dist/emit/emit.js:108-109). */
  export function completeEmissions(dir, audiobook) {
    if (!fs.existsSync(dir)) return false;
    const names = fs.readdirSync(dir);
    if (names.length === 0) return false;
    const missingTrack = listAudiobookFiles(audiobook).some((f) => {
      try { return fs.statSync(path.join(dir, `${path.parse(f).name}.emissions`)).size === 0; } catch { return true; }
    });
    if (missingTrack || names.some((n) => n.toLowerCase().endsWith(".partial"))) {
      fs.rmSync(dir, { recursive: true, force: true });
      return false;
    }
    return true;
  }
  ```
  Both call sites pass the audiobook: `completeEmissions(legacyEmissionsDir, ab)` (:715) and `completeEmissions(localEmissionsDir, ab)` (:718). `listAudiobookFiles` (:325) lists a `directory` audiobook's folder, which reads metadata only.
- [ ] **Step 4: Tests** (`cleanup.test.mjs`).
  - Before a real run with `FAKE_STALIGN=fail`, seed the test's `align-work` with `abc123\stage_copy_x_1\a.m4b`, `abc123\emit_y\0.json` and `tmp\junk.bin`, and the book's `Sync\a.gnp.partial`. After the run, the stage folder and `junk.bin` are gone, `emit_y` is kept, the `.partial` is gone, and both log lines appear. `FAKE_STALIGN_LOG` holds one markup call. A dry run removes nothing.
  - `completeEmissions`, imported, on a two-track audiobook `{ kind: "loose-files", sourceFiles: [<root>\01.mp3, <root>\02.mp3] }`: a folder holding only a non-empty `01.emissions` returns false and is removed; one holding both returns true; one holding both and `02.emissions.partial` returns false.
- [ ] **Step 5:** Commit: "Remove what a stopped run left before starting, and reuse only complete emissions".

### Task A.6: Keep the Vault's real path out of the log; version 3.1

**Files:** Modify `engine\align-library.mjs`. Create `tests\engine\redact.test.mjs`.

- [ ] **Step 1: Redact.**
  ```js
  // A separator is "\", "\\" (inside JSON text) or "/". The name after the folder ID is optional:
  // resolveDriveFolder returns the ID folder itself when it holds more than one folder (:817).
  const VAULT_PATH = /[A-Za-z]:(?:\\{1,2}|\/)(?:[^\\/"\r\n]+(?:\\{1,2}|\/))*?\.shortcut-targets-by-id(?:\\{1,2}|\/)[^\\/"\r\n]+(?:(?:\\{1,2}|\/)[^\\/"\r\n]+)?/gi;
  const DRIVE_LINK_ID = /(drive\.google\.com\/\S*?(?:folders\/|[?&]id=))[A-Za-z0-9_-]{20,}/gi;
  /** The Vault's real path is <drive>:\[.Encrypted\].shortcut-targets-by-id\<folder ID>[\<name>]. */
  export function redactPaths(text) {
    return String(text).replace(VAULT_PATH, "<Vault>").replace(DRIVE_LINK_ID, "$1<id>");
  }
  ```
  - In `logLine` (:61-71), apply it to `text`, so the console and the log both get it.
  - In `acquireLock` (:845), write `targets: targets.map(redactPaths)`. Redact before `JSON.stringify`, not after.
  - In `resolveDriveFolder`'s error (:820), drop `${id}`: "That Google Drive folder was not found under any drive's .shortcut-targets-by-id."
  - In `resolveTarget`'s error (:830), drop the echoed `${trimmed}`, which is always a link or a folder ID there: "Not a folder path or Google Drive folder link."
  - Nothing else changes: the engine still works on the real paths.
- [ ] **Step 2:** Set `SCRIPT_VERSION` (:23) to `"3.1"`. Add the four new options to `usage()` (:894-909).
- [ ] **Step 3: Tests** (`redact.test.mjs`). Build a fake Vault at `<root>\.shortcut-targets-by-id\FAKEVAULTID0123456789abcdef\The Vault\Audiobooks\<book>`.
  - A dry run: the log holds `<Vault>\Audiobooks` and never `FAKEVAULTID` or `.shortcut-targets-by-id`.
  - A real run with `FAKE_STALIGN=sleep:5`: the lock file, read during the sleep, holds no `FAKEVAULTID`.
  - A real run with `FAKE_STALIGN=fail`: the "Failed on" line holds none. `FAKE_STALIGN_LOG` holds one markup call.
  - Unit tests: `redactPaths` gives `<Vault>` and no `FAKEVAULTID` on:
    - the `\` form and the `/` form, each ending at the Vault folder and also running on to a book;
    - a path that ends at the folder ID (`X:\.shortcut-targets-by-id\FAKEVAULTID0123456789abcdef`), alone and inside quotes followed by more text;
    - the `.Encrypted` form;
    - `JSON.stringify({ targets: [<fake Vault path>] })`, whose separators are `\\`;
    - a Drive link (`https://drive.google.com/drive/folders/<fake ID>?usp=sharing` gives `…/folders/<id>?usp=sharing`);
    - a plain `C:\Users\…` path, which stays unchanged.
  - A dry run over a made-up Drive folder link prints the "not found" error with no ID in it. A dry run over `https://example.com/not-a-folder` prints "Not a folder path or Google Drive folder link." without the link.
- [ ] **Step 4:** Commit: "Write <Vault> in the log in place of the Vault's real path; version 3.1".

### Task A.7: Check the rule on the real folders, then install the engine

**Files:** `D:\align-library.mjs` (replaced). Create `tests\engine\acceptance.ps1`.

- [ ] **Step 1:** `node --test tests/engine/` passes.
- [ ] **Step 2: The Vault.** `acceptance.ps1` resolves the shortcut into a variable and never prints it:
  ```powershell
  $vault = (New-Object -ComObject WScript.Shell).CreateShortcut('H:\My Drive\The Vault.lnk').TargetPath
  node engine\align-library.mjs --dry-run "$vault\Audiobooks" --log .test\acceptance\vault.log
  ```
  Expected:
  - "Needs sorting: 0";
  - 135 book folders with both an EPUB and audio, each "Already synced" or "Would complete";
  - "Would create or complete: 1", the Vault's one incomplete book.
  The review's dry run took about two minutes.
- [ ] **Step 3: `D:\Audiobooks`.** Run a dry run with `--log .test\acceptance\d.log`. Compare each folder's verdict with `table.md`'s `d` rows, matching on the folder's last path segment.
  - 42 of the 43 must match.
  - The 43rd is the folder `table.md` flags with "no title in [": its EPUB's file name gives no title, and its `<dc:title>` matches its audio. It now passes, as the design's rule says. It was checked by hand on 2026-12-17.
  - Totals: 26 pass and 17 need sorting. The review's 25 and 18 came from `rule.mjs`, which lacked the title fallback.
  - Any other difference stops the task: report each folder with its reason line.
- [ ] **Step 4: Install.**
  - Check that `D:\align-library.mjs` still has the SHA-256 recorded in Task A.1. If it differs, the owner changed it meanwhile: stop and ask.
  - Copy `engine\align-library.mjs` over it.
  - Rerun Step 2 against `D:\align-library.mjs`.
  - Commit: "Engine 3.1 installed at D:\align-library.mjs". From now on, change the engine only in the repo, test it, then copy it.
  - The owner's manual runs now skip mixed folders with "Needs sorting". Say so in the batch report.
  - The batch report also tells the owner, in plain words:
    - the `D:\Audiobooks` counts are 26 pass and 17 need sorting, not the 25 and 18 the owner set. Name the one folder that now passes, by its EPUB's own title;
    - the engine got four changes beyond the four the design lists: `<Vault>` in its log, the free-space check, the skip file, and the check that a kept speech-recognition cache holds every track (deviation 15).

### Task A.8: The wrapper's module, with Pester tests

**Files:** Create `Overnight.psm1`, `tests\Overnight.Tests.ps1` and the sample logs in `tests\samples\`.

- [ ] **Step 1: Native calls** through `Add-Type -TypeDefinition` (C# 5, no install):
  ```csharp
  using System;
  using System.Runtime.InteropServices;
  public static class OvernightNative {
    [DllImport("kernel32.dll")] public static extern uint SetThreadExecutionState(uint esFlags);
    [StructLayout(LayoutKind.Sequential)] struct LASTINPUTINFO { public uint cbSize; public uint dwTime; }
    [DllImport("user32.dll")] static extern bool GetLastInputInfo(ref LASTINPUTINFO plii);
    [DllImport("kernel32.dll")] static extern uint GetTickCount();
    public static uint IdleMilliseconds() {
      var lii = new LASTINPUTINFO(); lii.cbSize = (uint)Marshal.SizeOf(typeof(LASTINPUTINFO));
      if (!GetLastInputInfo(ref lii)) return 0;
      return unchecked(GetTickCount() - lii.dwTime);
    }
    [StructLayout(LayoutKind.Sequential)] struct SYSTEM_POWER_STATUS {
      public byte ACLineStatus; public byte BatteryFlag; public byte BatteryLifePercent; public byte SystemStatusFlag;
      public uint BatteryLifeTime; public uint BatteryFullLifeTime; }
    [DllImport("kernel32.dll")] static extern bool GetSystemPowerStatus(out SYSTEM_POWER_STATUS s);
    public static bool OnMainsPower() { SYSTEM_POWER_STATUS s; return GetSystemPowerStatus(out s) && s.ACLineStatus == 1; }
    [StructLayout(LayoutKind.Sequential)] struct BASIC {
      public long PerProcessUserTimeLimit; public long PerJobUserTimeLimit; public uint LimitFlags;
      public UIntPtr MinimumWorkingSetSize; public UIntPtr MaximumWorkingSetSize; public uint ActiveProcessLimit;
      public UIntPtr Affinity; public uint PriorityClass; public uint SchedulingClass; }
    [StructLayout(LayoutKind.Sequential)] struct IO_COUNTERS { public ulong R, W, O, RB, WB, OB; }
    [StructLayout(LayoutKind.Sequential)] struct EXTENDED {
      public BASIC Basic; public IO_COUNTERS Io; public UIntPtr ProcessMemoryLimit; public UIntPtr JobMemoryLimit;
      public UIntPtr PeakProcessMemoryUsed; public UIntPtr PeakJobMemoryUsed; }
    [DllImport("kernel32.dll", CharSet = CharSet.Unicode)] static extern IntPtr CreateJobObject(IntPtr attributes, string name);
    [DllImport("kernel32.dll")] static extern bool SetInformationJobObject(IntPtr job, int infoClass, ref EXTENDED info, uint size);
    [DllImport("kernel32.dll")] public static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
    [DllImport("kernel32.dll")] public static extern bool TerminateJobObject(IntPtr job, uint exitCode);
    // The engine joins this job, so it dies when the wrapper's PowerShell dies; libuv's own job then takes its children.
    public static IntPtr CreateKillOnCloseJob() {
      IntPtr job = CreateJobObject(IntPtr.Zero, null);
      var info = new EXTENDED(); info.Basic.LimitFlags = 0x2000; // JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE
      if (job == IntPtr.Zero || !SetInformationJobObject(job, 9, ref info, (uint)Marshal.SizeOf(typeof(EXTENDED))))
        throw new System.ComponentModel.Win32Exception();
      return job;
    }
  }
  ```
  - `ACLineStatus` 255, meaning unknown, counts as not on mains power: the design says "never on battery".
  - Write the flags in decimal. PowerShell 5.1 reads `0x80000001` as a negative Int32, which `[uint32]` refuses: `$KeepAwake = [uint32]2147483649` (ES_CONTINUOUS plus ES_SYSTEM_REQUIRED) and `$AwakeOff = [uint32]2147483648` (ES_CONTINUOUS). The screen may still turn off; that's wanted.
- [ ] **Step 2: Pure functions**, each tested:
  - `Get-NightPlan -Now` gives the night's date (the morning's date) and `LatestStart` 06:00, `StopAt` 06:15 and `KillAt` 06:45 on that date. A time from 12:00 to 23:59 belongs to the next morning.
  - `Read-EngineLog -Lines` reads this run's part of the log. The log's layout:
    - `logLine` (:66) writes `<timestamp>  <text>` and a newline per call: `yyyy-MM-dd HH:mm:ss`, then two spaces.
    - A text that starts with `\n` gives a line holding only the timestamp and its two spaces, then the text on a line with no timestamp. "=== Processing" (:650), "Stop time reached" (Task A.3), "Done." (:1008) and the header (:970) are written this way. A text with a newline inside, such as a multi-line error, also goes on lines with no timestamp.
    - So strip an optional leading timestamp from each line, skip lines left empty, and match each pattern at the start of what remains.
    It returns:
    - `Aligned`: names whose "=== Processing: X ===" line is followed by "Saved Sync/manifest.json";
    - `Failed`: name and `TimedOut` (the message says "step limit"), from `Failed on "X":`;
    - `NeedsSorting`, `TitleChecks`, `SkippedListed` and `SkippedSpace`, from the lines Tasks A.2-A.3 write;
    - `InProgress`: the last "=== Processing: X ===" with no "Saved Sync/manifest.json" or `Failed on "X"` after it;
    - `Done`, true when a "Done." line is present, and `LeftForNext` from it;
    - `StopTimeReached`.
    Names are always the folder's own name (`path.basename`), never a path.
  - `Update-HangRecord -Record -NightDate -Stuck -Finished`:
    - "Stuck" means in progress at the 06:45 stop, or failed on the step limit. A power cut or Stop-Now doesn't count.
    - A name stuck on the night after its last stuck night reaches 2, and the function returns it to be added to the skip file.
    - A stuck name on a non-consecutive night restarts at 1. A finished name is removed.
  - `Test-LockOurs -LockText -KilledPid`: true only when the lock's `pid` equals the killed engine's PID.
  - `Protect-Text`: the engine's two redaction patterns from Task A.6, copied as written, in single-quoted strings, through `[regex]::Replace($text, $pattern, '<Vault>', 'IgnoreCase')` and `[regex]::Replace($text, $linkPattern, '$1<id>', 'IgnoreCase')`. .NET reads both patterns as JavaScript does. Its tests are A.6's unit cases, the JSON one included.
  - `ConvertTo-NodeArguments -Arguments`: one command line with each argument in double quotes. It throws on an argument that holds `"` or ends in `\`, either of which would break Windows' argument parsing.
  - `Format-MorningNote -Report` gives a title and at most 6 lines:
    - Line 1 is a summary with every category's count, such as "Aligned 3 · Needs sorting 1 · Failed 1 · Skipped 2 · Title checks 0".
    - Then one line for each of these, in this order, while lines remain: Failed; the stop or not-run reason, such as "Stopped at 03:12: mains power lost"; Needs sorting; Skipped (the skip file, newly skipped and low space together); Aligned; Title checks. An empty category gets no line.
    - A category's line holds up to 5 names, then "and N more", such as "Failed: Book A, Book B, Book C, Book D, Book E and 2 more".
    - With every category filled, the Title checks line is the one left out; its count stays in line 1.
    - Never a `:\`, `/`, `<Vault>` or error text.
  - `Test-QuietNight -Report`: true when nothing was aligned, nothing needs sorting, nothing failed, nothing was skipped, and the run ended normally.
- [ ] **Step 3: Tests.** Write `tests\Overnight.Tests.ps1` with the cases above.
  - `Read-EngineLog` reads sample logs cut from logs the engine wrote in the test runs of Tasks A.3 to A.6, never assembled by hand. Keep them in `tests\samples\`, saved byte for byte, timestamp-only lines included. Use one normal run, one killed mid-book with no "Done." line, one stopped at the stop time, and one with a failure and a step timeout.
  - No A.3-A.6 test aligns a book, so none writes `Saved Sync/manifest.json (N sync pair(s)).` (:787). For the normal-run sample only, add that line after a fake run's book, in the same layout, and note the edit in the file's name (`normal-edited.log`). After Task A.9's scenario 1, replace it with a cut from that scenario's `engine.log` and rerun these tests.
  - One sample holds a made-up book name with é and ć (for example "Zoé and the Ković Mill"). It is read through the same `FileStream` route as `run.ps1` (the UTF-8 rule), and the name comes back unchanged. The same name, written to `skip.txt` and read back, is unchanged, and the file has no BOM.
  - `Format-MorningNote` with every category filled, 7 names each (Skipped: 7 in all, spread over its three kinds), and a stop reason. Line 1 holds every count. Then come exactly 5 lines: Failed, the reason, Needs sorting, Skipped, Aligned. Each names line ends in "and 2 more", and there is no Title checks line.
  ```powershell
  powershell -NoProfile -Command "Import-Module Pester -RequiredVersion 3.4.0; Invoke-Pester -Script .\tests\Overnight.Tests.ps1 -EnableExit"
  ```
  The exit code must be 0.
- [ ] **Step 4:** Commit: "Add the wrapper's module and its tests".

### Task A.9: The night runner, `run.ps1`, tested on a fake Vault (dropped on 2026-12-18)

**Dropped on 2026-12-18** with the night runner; see Batch A's first note. Don't build it.

**Files:** Create `run.ps1`, `tests\integration\Run-Integration.ps1` and `tests\integration\seed.mjs`.

- [ ] **Step 1: Parameters.** The defaults are the real night. The ones marked "test" exist only for the integration tests.
  - `-Engine` `D:\align-library.mjs`; `-EngineLog` `D:\align-library.log`; `-Queue` `D:\Audiobooks\@ToAlign`;
  - `-VaultShortcut` `H:\My Drive\The Vault.lnk`; `-VaultAudiobooks` (test: a folder used in place of the shortcut's `Audiobooks`);
  - `-StateDir` `$env:LOCALAPPDATA\AudioRead\overnight-align`;
  - `-LatestStart`, `-StopAt` and `-KillAt`: from `Get-NightPlan`;
  - `-IdleMinutes 10`, `-PollSeconds 30`, `-AcGraceSeconds 120`;
  - test: `-NightDate`, `-LocalAppData` (passed to the engine as `LOCALAPPDATA`), `-PowerFile` (holds `AC` or `DC`, in place of the real power state), `-NoDriveProcessCheck`, and `-FakeStalign` (sets the engine's two test variables).
- [ ] **Step 2: The flow.**
  1. **Start.**
     - Create `-StateDir`. Write `status.json` with the night, start time, phase and outcome, and the wrapper's own PID (`$PID`) and process start time (`(Get-Process -Id $PID).StartTime`, written with `.ToString('o')`). A run is live while `status.json` has no end and a process with that PID has that start time; a reused PID has a different one. Create `report.unread` now, so even a crash leaves the morning note something to report. Delete a `stop.flag` left from before.
     - Call `SetThreadExecutionState($KeepAwake)`.
     - Everything after this sits in `try { … } finally { … }`. The `finally` stops the engine if it still runs, calls `SetThreadExecutionState($AwakeOff)` and writes `status.json` and the report.
     - The wrapper's own log, `wrapper.log` in `-StateDir`, passes every line through `Protect-Text`. Exception text is logged only after `Protect-Text`.
  2. **Paused?** If `pause.flag` exists: the outcome is "paused"; end.
  3. **Tools.** `Get-Command` finds `node`, `ffmpeg`, `ffprobe` and `npm`, else the outcome is "missing program: <name>". Calibre's `ebook-convert` is optional.
  4. **Folders.**
     - The queue counts if it exists.
     - For the Vault, wait up to 15 minutes, checking every `-PollSeconds`, for the `GoogleDriveFS` process and the shortcut target's `Audiobooks` folder.
     - If neither folder is reachable, the outcome is "no folder reachable". If only one is, the report names the other as unreachable: "the Vault" or "the queue".
  5. **Wait for a start.** Check every `-PollSeconds` until all of these hold:
     - mains power;
     - idle for at least `-IdleMinutes` (`IdleMilliseconds`);
     - C: has at least 10 GB free.
     While it waits, check the flags on every poll:
     - `stop.flag`: end at once, reason "stopped by you". Delete the flag. No hang is counted.
     - `pause.flag`: end at once, outcome "paused". Step 11 then deletes `report.unread`.
     If D: has less than 1 GB free, end at once with "low space on D:": space won't appear at night. At `-LatestStart`, give up with the reason: "in use until 06:00" or "on battery until 06:00". GPU work can't be slowed by priority, so the wrapper waits rather than share the graphics chip with the owner.
  6. **Run the engine.**
     - Note the engine log's length in bytes (`(Get-Item $EngineLog).Length`, 0 if it doesn't exist) in `status.json`. This run's lines start there. Read them later through a `FileStream` seeked to that offset and decoded as UTF-8 (the UTF-8 rule).
     - Start `node` through `System.Diagnostics.ProcessStartInfo`: `FileName` from `Get-Command node`, `UseShellExecute = $false`, `Arguments = ConvertTo-NodeArguments @(<engine>, <queue>, "<vault>\Audiobooks", '--stop-at', <StopAt as yyyy-MM-ddTHH:mm>, '--min-free-gb', '10', '--skip-file', "<StateDir>\skip.txt", '--log', <EngineLog>)`. Leave out a folder that isn't reachable.
     - Add each test variable to `EnvironmentVariables` only when its parameter is given.
     - Assign the process to a `CreateKillOnCloseJob()` job at once. Record its PID in `status.json`.
     - The console is hidden by `conhost --headless` (Task A.10). Nothing captures the engine's output, because stalign's and ffmpeg's messages hold real paths.
  7. **Watch,** every `-PollSeconds`:
     - the engine exited: go to step 9;
     - now ≥ `-KillAt`: stop it, reason "stop time";
     - `stop.flag` exists: stop it, reason "stopped by you";
     - not on mains power for `-AcGraceSeconds`: stop it, reason "mains power lost at HH:mm".
  8. **Stop.**
     - `taskkill.exe /PID <pid> /T /F`, then `TerminateJobObject($job, 1)`. Wait up to 30 s for the exit. Ctrl+C can't work: the engine blocks in `spawnSync`.
     - Delete the engine's lock (`<LOCALAPPDATA>\AudioRead\align-work\align-library.lock`) only if `Test-LockOurs` says so. Delete `align-work\*\stage_*` and `align-work\tmp`.
     - Read `InProgress` from this run's log lines.
  9. **After the engine ends.**
     - Read this run's lines with `Read-EngineLog`.
     - Exit code 2 means another run holds the lock: the outcome is "skipped: another run was active". Leave its lock alone.
     - If the run had failures and the Vault is unreachable now, or `GoogleDriveFS` isn't running, Drive went away mid-run. Wait for it until `-LatestStart`, checking every 60 s, then run once more (back to step 6). The report says it retried.
  10. **After "mains power lost"**, wait for mains power. If it returns by `-LatestStart`, go back to step 5; else end. The report lists each part of the night.
  11. **End.**
      - Run `Update-HangRecord` with `hangs.json`. Its stuck names are the book in progress at a "stop time" stop and step-limit failures. Append the names it returns to `skip.txt` with `[System.IO.File]::AppendAllText` and `UTF8Encoding($false)`, one per line, and list them in the report as newly skipped.
      - Write `report.json` and `report.txt`, with names only, and the outcome and end time in `status.json`, all as UTF-8 without a BOM.
      - Delete `report.unread` if `Test-QuietNight` or the night was paused. Otherwise leave it for the morning note.
- [ ] **Step 3: The integration tests.**
  - `Run-Integration.ps1` gives each scenario its own fresh folder, `.test\integration\<n>\`, holding:
    - a fake Vault, `vault\.shortcut-targets-by-id\FAKEVAULTID0123456789abcdef\The Vault\Audiobooks\`, passed as `-VaultAudiobooks`;
    - a fake queue, passed as `-Queue`;
    - a state folder (`-StateDir`) and a `LOCALAPPDATA` folder (`-LocalAppData`);
    - the engine log, `engine.log`, passed as `-EngineLog`.
  - It passes `-Engine <repo>\engine\align-library.mjs` to every scenario, so no test touches `D:\align-library.mjs` or `D:\align-library.log`.
  - Scenarios 3 to 9 seed their own fresh pending fake books, with made-up names and no `Sync` folder, through `tests\integration\seed.mjs`, which calls `makeBook` and `makeEpub` from `tests\engine\helpers.mjs`. Each fake book's EPUB and audio name the same book, so it passes the rule. Scenarios 3 to 9 pass `-FakeStalign` explicitly, as stated in each.
  - Each scenario runs `run.ps1` in a child Windows PowerShell with times a few minutes ahead, `-IdleMinutes 0`, `-PollSeconds 5` and `-AcGraceSeconds 15`. It prints PASS or FAIL with the reason. All must pass.
  - Every scenario also checks that `D:\align-library.log`'s length (or its absence) is the same after it as before it.
  - Real books: only scenarios 1 and 2 use them, and only they use the graphics chip, taking 10 to 20 minutes. Copy the two smallest passing one-book folders from `table.md`'s `d` rows into that scenario's fake Vault, without their `Sync` folders.
  1. **A normal night.** Both books are aligned, and each `Sync` has its manifest and `.gnp` files. The report lists both. `align-work` holds no `stage_*`, and no engine process is left.
  2. **A stop in the middle of a book.** Use a fresh copy of the larger book, and set `-KillAt` 4 minutes after the start.
     - The log shows "-> Generating emissions" before the stop, and no "Saved Sync/manifest.json" for that book. If the stop missed that window, adjust the time and rerun.
     - Afterwards: no `node`, stalign or `ffmpeg` process from the test (match the command line on the test folder); no lock, `stage_*` or `tmp`; no `Sync\*.partial`.
     - `hangs.json` counts the book once, and the report says it stopped mid-book at the stop time.
     - Then rerun with a later `-KillAt`: the book completes, reusing what the first run finished.
  3. **Stuck two nights running.** One pending fake book, `-FakeStalign sleep:600`. Run with `-NightDate` set to two consecutive days, each stopped at `-KillAt`. `skip.txt` then holds the book. A third run logs `Skipped "<name>": listed in the skip file.`, and the report lists the book as skipped.
  4. **Mains power.** One pending fake book, `-FakeStalign sleep:600`. Write `DC` to `-PowerFile` a minute into a run. The engine is stopped after the grace, and the report says power was lost. Write `AC`: the run starts again, because `-LatestStart` is still ahead, and the report shows both parts.
  5. **Stop now.** One pending fake book, `-FakeStalign sleep:600`.
     - Create `stop.flag` during a run. The engine stops, the report says "stopped by you", and no hang is counted.
     - While waiting: start with `DC` in `-PowerFile`, so the wrapper waits for a start, then create `stop.flag`. The night ends within one poll, the engine never starts, the outcome is "stopped by you", and the wrapper process is gone long before `-LatestStart`.
  6. **Paused.** One pending fake book, `-FakeStalign sleep:600`.
     - With `pause.flag` present at the start, the engine never starts, the outcome is "paused", and no `report.unread` is left.
     - While waiting: start with `DC` in `-PowerFile`, then create `pause.flag`. The night ends within one poll, the engine never starts, the outcome is "paused", and no `report.unread` is left.
  7. **Another run.** One pending fake book, `-FakeStalign sleep:600`. Write a lock file holding a live PID, the test's own. The engine exits 2, the report says another run was active, and the lock is left as it was.
  8. **The wrapper dies.** One pending fake book, `-FakeStalign sleep:600`. `Stop-Process -Force` the child PowerShell mid-run. Within 15 s, no engine or stalign process from the test is left: the job object took them.
  9. **Drive goes away.** One pending fake book, `-FakeStalign sleep:20`. Rename the fake Vault folder during the sleep, and rename it back a minute later. The run fails and ends; the wrapper waits, runs once more, and the report says it retried.
  10. **Privacy.** After every scenario, no file in its state folder, `wrapper.log` or its `engine.log` holds `FAKEVAULTID` or `.shortcut-targets-by-id`.
- [ ] **Step 4:** Commit: "Add the night runner and its integration tests".

### Task A.10: The morning note, the controls, install and uninstall (dropped on 2026-12-18)

**Dropped on 2026-12-18** with the night runner; see Batch A's first note. Don't build it.

**Files:** Create `notify.ps1`, `control.ps1`, `Pause.cmd`, `Resume.cmd`, `Stop-Now.cmd`, `Uninstall.cmd`, `install.ps1`, `uninstall.ps1`, `tasks\night.xml`, `tasks\report.xml` and `README.md`. Extend `tests\Overnight.Tests.ps1`.

- [ ] **Step 1: `notify.ps1 [-StateDir] [-Print] [-WaitMinutes 30]`.**
  - It acts only when `report.unread` exists and it is 06:00 or later on the report's night.
  - If the run is still going (live by `status.json`'s wrapper PID and start time, Task A.9 Step 2.1), it waits for it to end, up to `-WaitMinutes` (30). If the run is still going after that, it exits and keeps `report.unread`, so the next logon or unlock shows the note.
  - It builds the note with `Format-MorningNote` from `report.json`.
  - If the wrapper didn't finish (`status.json` has no end, and no process has its PID and start time), it reads the engine log from the recorded length instead, and says "The night run did not finish". If a System event 1074 (a restart) came after the start, it says "interrupted by a Windows restart".
  - It shows a toast through WinRT with Windows PowerShell's AppID, `{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\WindowsPowerShell\v1.0\powershell.exe` (from `Get-StartApps` on this laptop):
    ```powershell
    [Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] | Out-Null
    [Windows.Data.Xml.Dom.XmlDocument, Windows.Data.Xml.Dom.XmlDocument, ContentType = WindowsRuntime] | Out-Null
    $xml = New-Object Windows.Data.Xml.Dom.XmlDocument
    $xml.LoadXml($toastXml)   # <toast activationType="protocol" launch="file:///…/report.txt">, ToastGeneric, XML-escaped text
    [Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier($appId).Show([Windows.UI.Notifications.ToastNotification]::new($xml))
    ```
    If that throws, it uses `msg.exe $env:USERNAME /TIME:43200 <text>`.
  - Then it deletes `report.unread`. A night with a failed book always gets a note.
  - `-Print` writes the text and the toast XML to the console and shows nothing. Tests use it.
- [ ] **Step 2: Controls.** Each `.cmd` runs `powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0control.ps1" <verb>`, then `pause` so the owner can read the result.
  - `pause` creates `pause.flag` and says that runs won't start until Resume.
  - `resume` deletes it.
  - `stop` writes `stop.flag` only when `status.json` shows a live run (by its wrapper PID and start time), waiting or running. Otherwise it says no run is active, so the flag can't stop tomorrow's run.
  - `Uninstall.cmd` runs `uninstall.ps1`.
- [ ] **Step 3: The two tasks** (Task Scheduler XML). Both run `C:\Windows\System32\conhost.exe --headless C:\Windows\System32\WindowsPowerShell\v1.0\powershell.exe -NoProfile -NonInteractive -ExecutionPolicy Bypass -File "<repo>\<script>.ps1"`. `--headless` hides the window and also hides the exit code, which is why `status.json` exists.
  - `night.xml`:
    - a `CalendarTrigger` daily at 01:00, whose `StartBoundary` is the first approved night at 01:00:00 (`<yyyy-MM-dd>T01:00:00`, from `install.ps1 -FirstNight`), so it never fires on an earlier night;
    - `LogonType` `InteractiveToken` and `RunLevel` `LeastPrivilege`, because H: and the toast need the owner's session;
    - `MultipleInstancesPolicy` `IgnoreNew`;
    - `DisallowStartIfOnBatteries` and `StopIfGoingOnBatteries` false, because the script handles power itself;
    - `StartWhenAvailable` false and `WakeToRun` false: a sleeping laptop, perhaps in a bag, must never wake up to run the graphics chip;
    - `ExecutionTimeLimit` `PT6H`, `Priority` 7, `AllowStartOnDemand` true.
  - `report.xml`: a `LogonTrigger` and a `SessionStateChangeTrigger` (`SessionUnlock`), both for the owner's account; `ExecutionTimeLimit` `PT1H`; `IgnoreNew`; runs `notify.ps1`.
- [ ] **Step 4: `install.ps1 -FirstNight <yyyy-MM-dd> [-WhatIf]`.**
  - `-FirstNight` is required: the date of the first night the owner approved (Task A.11). It must parse as `yyyy-MM-dd` and be today or later, else the script stops with a message.
  - It fills in the owner's account, the repo's path and the night task's `StartBoundary` (`<FirstNight>T01:00:00`), then registers both tasks under `\AudioRead\` with `Register-ScheduledTask -Xml`.
  - It creates `D:\Audiobooks\@ToAlign` and the state folder, and prints what it did.
  - `-WhatIf` creates nothing and registers nothing. It only prints both XML documents and the folders it would create.
  - If registering needs elevation, stop and tell the owner.
  - `uninstall.ps1` unregisters both tasks, keeps the state folder and the logs, and prints what it removed.
- [ ] **Step 5: `README.md`**, for the owner:
  - what runs when;
  - the controls;
  - the owner's side: plugged in, lid open, no Sleep button, Windows Update's active hours ending at 07:00 or later;
  - where the report, the logs and `skip.txt` are, and that deleting a line from `skip.txt` lets that book be tried again;
  - that manual runs now skip mixed folders with "Needs sorting";
  - how to uninstall.
- [ ] **Step 6: Tests.**
  - `control.ps1`'s verbs on a temporary state folder.
  - `notify.ps1 -Print` on three sample reports: a normal night, one with a failure, and a run that didn't finish. The text holds names only: no `:\`, `FAKEVAULTID` or `<Vault>`, and at most 6 lines.
  - `install.ps1 -FirstNight <a date a week ahead> -WhatIf`: both documents load as XML and hold the settings in Step 3, and the night task's `StartBoundary` is that date at 01:00:00. Note beforehand whether `D:\Audiobooks\@ToAlign` and the state folder exist: neither has appeared afterwards. Without `-FirstNight`, or with a past date, the script stops.
  - `notify.ps1 -Print` while `status.json` shows a live run (the test's own PowerShell PID and start time) with `-WaitMinutes 0.1`: it prints no note and `report.unread` is kept.
  - Commit: "Add the morning note, the controls, install and uninstall".

### Task A.11: Owner gates and the supervised night (dropped on 2026-12-18)

**Dropped on 2026-12-18.** The owner answered Step 1's questions that day: "Not yet" to registering and the first night, "Leave them as they are" to Windows Update's active hours, "Yes, replace it" to the log fix (still to do; see Batch A's first note) and "OK" to the differences. Then they dropped the night runner, so Steps 2 to 4 never run.

- [ ] **Step 1: Ask the owner** (gate), through the session that started you. Wait for a clear yes to each part:
  1. **Registering:** what `install.ps1` registers (a task at 01:00 and one at logon and unlock), what they run, that nothing wakes the laptop, and the queue folder it creates.
  2. **Settings:** the owner keeps the laptop plugged in with the lid open, and doesn't press Sleep. Windows Update's active hours should end at 07:00 or later. On 2026-12-17 they were 10:00-04:00, and restarts came at 05:59, 06:40 and 06:59 that week. The owner sets this, or says yes to you setting it. Change no power or Windows Update setting yourself without that yes.
  3. **The first real night:** its date, and that it completes the Vault's one incomplete book (4 of its 6 sync files missing), plus anything in `D:\Audiobooks\@ToAlign`.
  4. **Optional:** `D:\align-library.log` already holds 2 lines from earlier manual runs with the Vault's real path. Offer to replace that part with `<Vault>`.
  5. **What differs from the owner's numbers and list:** `D:\Audiobooks` has 26 passing and 17 flagged folders, not 25 and 18, because one folder now passes by its EPUB's own title (name it). The engine got four changes beyond the design's four: `<Vault>` in its log, the free-space check, the skip file, and the check that a kept speech-recognition cache holds every track.
  The task can't run before the night the owner approves in part 3: Step 2 passes that date to `install.ps1 -FirstNight`.
- [ ] **Step 2: Install,** after the yes. Run `install.ps1 -FirstNight <the approved date, yyyy-MM-dd>` and confirm both tasks with `Get-ScheduledTask -TaskPath '\AudioRead\'`. Check that the night task's trigger has `StartBoundary` set to that date at 01:00:00, so nothing runs on an earlier night. Show one note from a sample report, so the owner sees the toast works on this laptop.
- [ ] **Step 3: The morning after,** check:
  - `status.json`'s outcome and `report.txt`;
  - this run's part of the engine log, which holds `<Vault>` and never the real path;
  - a dry run over the Vault: the book is now "Already synced", and "Would create or complete: 0";
  - no `node` or stalign process, no `stage_*` or `tmp` in `align-work`, and no `.partial` in the book's `Sync` folder;
  - no file in the state folder holds the Vault's ID or real path.
- [ ] **Step 4: The owner checks the morning note** against what happened. Batch A is done when Tasks A.1 to A.10's tests pass and the owner has checked this report. Report the result, and the wrapper repo's last commit, to the session that started you.

---

## Exit criteria (from the roadmap; all must be true before Phase 2)

- Steps 1a to 1c are released (R1, R2, R5, plus R4's 1b items), and the unit and Rust tests run green in CI (Task 5.10 makes Rust a gate).
- Tests prove that Disconnect and "not a member" keep the Drive copies and `state.json` (Tasks 1.7, 1.8, 1.9).
- An expired or revoked sign-in shows Reconnect on both devices and recovers without data loss (Tasks 1.2, 1.3, 1.5, 1.11; device test item 7).
- The Google app is published, the keys are backed up, and the certificate pin is set (R0 items 4 and 5).
- The phone runs 2.x, and the device test passed on both devices (Task 5.10).
- The 1.x removal is done as far as the owner approved it (Tasks 4.1, 4.7, 4.8, 4.9 and R4's owner actions; LEFT-24 is deferred).
- The agent docs describe AudioRead (Task 0.1).
- Added on 2026-12-14, if the owner OKs them:
  - a start with no Vault change shows no scan banner (Task 3.6);
  - if Task 5.9 built a code branch: narration resumes after a 2-minute pause within 0.5 s of a 5-second pause, or under the owner's limit (device test item 9).
- Added on 2026-12-17, changed on 2026-12-18 when the owner dropped the night runner: Batch A's left-to-do items are done (see its first note): the engine runs from `D:\@Projects\align-library\` with the review's fixes, and its tests pass. Met on 2026-12-19.

## Coverage: every Phase 1 item

| Item | Where |
|---|---|
| VAULT-03 | Tasks 1.7, 1.9; R0 item 1 |
| VAULT-M1 (MISSED-01) | Task 1.8; R0 item 3; Task 4.2's count |
| UI-07 | Task 1.14 (Hide, Hidden Vault books), Task 3.5 (Remove offline copies); R0 item 2 |
| VAULT-01 + UI-01 | Tasks 1.2, 1.3, 1.4, 1.5 |
| VAULT-02 | Task 1.11 |
| VAULT-10 | Task 1.6 |
| VAULT-14 | Task 1.12 |
| VAULT-16 | Task 1.10 |
| VAULT-06 | Task 1.13 |
| PLAT-23 | Task 1.1 |
| LEFT-01 + PLAT-24 | Task 0.1 |
| AUDIO-01 | Task 2.1 |
| OWNER-1 | Tasks 3.1, 3.2 |
| VAULT-19 | Task 3.3 |
| VAULT-11 | Task 3.4 |
| UI-13 | Task 3.2 |
| FEAT-19 (added 2026-12-14) | Task 3.6 |
| OWNER-2 (added 2026-12-14; the owner withdrew it on 2026-12-20, as there is no lag) | None. Tasks 3.7 and 5.9, and device test items 9 and 10, are dropped |
| FEAT-21 (added 2026-12-17) | Batch A, Tasks A.1 to A.8: the aligner engine, which the owner runs by hand. The night runner (Tasks A.9 to A.11) was dropped on 2026-12-18. The optional "Not synced – how to add" hint isn't built; it needs the owner's OK |
| PLAT-05 | Task 4.0 (decision 6) |
| LEFT-20 + PLAT-20 | Task 4.1 |
| VAULT-17 + PLAT-04 | Task 4.2; decision 12 |
| PLAT-06 | Task 4.3 |
| PLAT-07 | Task 4.4; the gate in Task 5.10 |
| PLAT-12 | Task 4.5 |
| PLAT-01 | Task 4.6 |
| LEFT-21 + PLAT-20 | Task 4.7 |
| LEFT-25 | Task 4.8 |
| PLAT-19 + LEFT-19 | Task 4.9 (decision 7) |
| LEFT-22, LEFT-23, the old OAuth client | Task 4.10, owner actions |
| LEFT-24 + PLAT-20 | Deferred by the owner: the 1.x releases stay |
| VAULT-15 | Task 5.1 |
| VAULT-05 + UI-02 | Task 5.2 |
| AUDIO-02 | Task 5.3 |
| AUDIO-03 + UI-12 | Task 5.4 (the voice-row part needs decision 8) |
| AUDIO-04 | Task 5.5 (the element retry needs decision 9) |
| AUDIO-05 | Task 5.6 |
| AUDIO-06 | Task 5.7 |
| AUDIO-12 | Task 5.8 |
| Device test | Task 5.10 |
| VAULT-08 | Task 6.1 |
| VAULT-18 | Task 6.2 |
| VAULT-04 | Task 6.3 |
| VAULT-09 | Task 6.4 |
| VAULT-12 | Task 6.5 |
| VAULT-13 | Tasks 5.3 (stall timeout), 6.6 (retry) |
| UI-08 | Task 6.7 |
| UI-15 | Task 6.8 (decision 8) |
| PLAT-10 | Task 6.9 |
| PLAT-02, PLAT-03, PLAT-16 | R0 items 4, 3, 6 |

## Where this plan differs from the roadmap

1. **AUDIO-01 uses `resolvePath`, not `resolveTracks`.** `resolveTracks` takes precedence on every platform and would move Windows onto another path. `resolvePath` is read only by Android's native player (Task 2.1).
2. **UI-07 is split.** The safety part, "Hide from library" with a way back, ships in R1 (decision 5 and section 12). "Remove offline copies" is a new feature and ships in R3. It removes all of a book's copies, because each picker row is a button and can't hold a second one.
3. **VAULT-11 and UI-13 move from step 1d to R3.** The banner is OWNER-1's "clear notice when it fails", and VAULT-11 changes the same scan code as VAULT-19.
4. **PLAT-23 passes the flag through Vitest's `execArgv`, not `NODE_OPTIONS`.** dotenv-cli 7.4.4 overwrites `NODE_OPTIONS`, which would drop CI's heap size; this was checked on 2026-12-13.
5. **AUDIO-02's 60-second limit for sync files became a 30-second stall rule.** A large marked EPUB on a slow phone connection mustn't fail while data still arrives. The "Preparing narration" state is left out, because it changes the player sheet: that needs the owner's OK.
6. **VAULT-06 keeps a `.bak` written first**, one of the two options the doc gives, because the app's file layer has no atomic rename in `TextStore`.
7. **VAULT-14's timer runs only while playing** (`onPlay`, `onPause`, `onEnd`), rather than following a terminate event. That stops the same leak, and also stops renewals while paused.
8. **PLAT-07's Rust job starts non-blocking**, so that a red suite can't hold back R4's own release, and becomes a gate in R5. The Android unit tests gate at once (Task 4.7).
9. **PLAT-10 leaves out the check before sign-in** that the doc offers. Once only the release registers the schemes, the release keeps them.
10. **VAULT-04 has no "Find the Vault again" button.** The automatic re-find runs on every scan, Rescan included.
11. **VAULT-13 doesn't stream to a temporary file**; the doc marks that optional.
12. **UI-08 locks the title and author of Drive books**, rather than keeping an override field.
13. **FEAT-19 uses the changes list only as a trigger.** The roadmap says "apply only what changed". Instead, the plan runs the full scan whenever something relevant changed, so the full scan stays the only code that builds the shelf. A start with no change costs one request; a start with a change costs one full scan, as before. Members check only if Task 3.6's Step 1 shows that Drive reports their changes.
14. **OWNER-2 is measured before it is fixed.** The app's page code adds nothing between Play and sound on Windows. The leading cause lies below it, in WebView2's media pipeline and the Drive fetch, and was inferred from Chromium's source, not observed. Task 3.7 adds a timing log, and Task 5.9 builds only the fix the evidence confirms, once the owner OKs it. **Dropped on 2026-12-20:** the owner found no lag, so neither task is built.
15. **FEAT-21's engine gets four changes the design doesn't list, and one count differs from the review's.** Each follows from the design or the owner's rules:
    - The log writes `<Vault>` in place of the Vault's real path. Version 3.0 logs that path (`align-library.mjs:975`, and in error messages), which the owner's privacy rule forbids.
    - A free-space check before each book (`--min-free-gb`). The design's "10 GB free plus 2.5 times the largest waiting audio file" needs each book's audio size, which only the engine knows.
    - A skip file (`--skip-file`). The design's "a book that hangs two nights running is skipped" needs a way to tell the engine.
    - A kept speech-recognition cache must hold every track (Task A.5 Step 3). stalign writes one emissions file per audio file, and version 3.0 reuses a folder that holds no `.partial`, so a stop between two tracks would leave an incomplete set that is reused. Nightly stops make a stop between two tracks of a multi-track book likely, so `completeEmissions` now also requires one emissions file for every audio file.
    - The count: the review's prototype rule (`rule.mjs`) lacks the design's "When a file name gives no title, the EPUB's own title is used". With it, one more `D:\Audiobooks` folder passes: 26 pass and 17 need sorting, not 25 and 18. The Vault stays at 135 and 0.
    - The rule also runs before the completeness check, so that a dry run judges every folder.
    - After the night runner was dropped on 2026-12-18, all four changes stay in the engine. The free-space check and the skip file are options that a manual run can leave out.

## Self-review (2026-12-13)

- **Coverage:** every Phase 1 item in the roadmap's section 9 maps to a task or an owner action in the table above. The only exception is LEFT-24, which the owner deferred.
- **Placeholders:** there is no "TBD", "add error handling" or "similar to Task N" without its content. The decisions still open (6, 7, 8, 9, 12) gate whole tasks or single steps, and each gated step says what to do on a yes.
- **Names used across tasks:** each name is defined once and used with the same spelling:
  - `isDeadGrantError`, `onGrantStateChange`, `needsReconnect`, `libraryHidden`, `saveGoogleDriveSettings`;
  - `DriveErrorKind`, `DriveScanError`, `classifyDriveError`, `driveScanErrorMessage`, `DriveApiError.detail` and `.rateLimited`;
  - `isOffShelfDriveRecord`, `driveShelfHidden`, `setDriveShelfHidden`, `installDriveShelfSync`, `hideDriveLibrary`, `showDriveLibrary`;
  - `readJsonFile`, `writeJsonFile`, `hideVaultBook`, `listHiddenVaultBooks`, `showVaultBook`;
  - `googleAccountRow`, `drivePickerConnectRow`, `initialEmail`;
  - `resolvePath`, `_resetDriveLaunchScan`, `cancelDriveScan`, `coverStampFor`, `keepPreviousSyncFiles`, `removeDriveCopies`, `clearCopyStamps`;
  - `LegacyCleanup.runOnce`, `GoogleSignInError`, `OwnClientReason`, `DriveTimeoutError`, `backOffDriveSync`.
- **Review Focus:** each of the seven failure modes has a named test, and so does the eighth, added with Task 3.6:
  1. Task 1.2's retryable cases;
  2. Task 1.7's store, recent-shelf and widget tests, with the grep check;
  3. Task 1.7's in-flight test;
  4. Task 1.13's order and fallback tests;
  5. Task 1.14's grep;
  6. Task 2.1's Windows guard;
  7. Task 4.7's `cache/tts` versus `cache/tts-cache` test;
  8. Task 3.6's key, check-failure, partial-scan and daily-scan tests.
- **Commands:** the commands marked Run in the table were run on this PC on 2026-12-13. The Gradle and Rust commands are NOT RUN, with the reason given.
- **Added on 2026-12-14** (FEAT-19 and OWNER-2):
  - new names: `getStartPageToken`, `listChanges`, `checkDriveChanges`, `isRelevantChange`, `sameWatchSet`, `loadDriveChanges`, `saveDriveChanges`, `DriveWatchSet`, `DriveChange`, `DriveChangesFile`, `DRIVE_CHANGES_PATH`, `DRIVE_SCANNER_VERSION`, `CHANGES_FOR_MEMBERS`, `FULL_SCAN_MAX_AGE_MS`, `mergeWatchSets`, `timing_line`, `first_bytes_line`, `finished_line`, `StreamEnd`, `error_kind`, `unreachable_line`, `answered_line`, `watchOf`, and the names in Task 5.9's branches;
  - every code citation in Tasks 3.6, 3.7 and 5.9 was checked against the source at 3e1f269 on 2026-12-14, and again on 2026-12-17;
  - the Drive API parameters were read in Google's reference on 2026-12-14. Task 3.6 names what the docs don't say, and how each gap is covered.
- **Added on 2026-12-17** (Batch A):
  - every `align-library.mjs` line cited was read in version 3.0 on 2026-12-17;
  - the operations facts come from that day's review (`review-journal.jsonl`). That day the Vault shortcut was resolved on this laptop without printing its target, and Windows PowerShell's toast AppID was read from `Get-StartApps`;
  - the expected 26 and 17 on `D:\Audiobooks` are `table.md`'s counts plus one folder checked by hand.
- **Changed on 2026-12-18** (Batch A): the owner dropped the night runner. The Status note, the batch table, Batch A's first note, Tasks A.9 to A.11, the exit criteria, the coverage row, deviation 15 and the Execution section say so. No other batch depends on Batch A. The same day the owner asked for the aligner's own folder; Batch A's first note gives the layout.

## Execution

**The owner approves this plan first; no task starts before that.** The owner approved it on 2026-12-14 and chose subagent-driven execution. Tasks 3.6, 3.7 and 5.9 each waited for the owner's OK. As the Status line at the top says, Task 3.6 got it on 2026-12-19, and Tasks 3.7 and 5.9 were dropped on 2026-12-20. The two options were (the owner chose 1):

1. **Subagent-driven (recommended).** One fresh subagent per task, with a review between tasks (superpowers:subagent-driven-development). Within a batch the tasks share files, so they run one after another, never in parallel.
2. **Inline.** The tasks run in one session with checkpoints (superpowers:executing-plans).

Either way, a batch ships only through its ship task, and each push publishes a release that the owner installs.

Batch A is the exception. It works in its own local repository, `D:\@Projects\align-library\dev\` (no remote; until 2026-12-18 it was `D:\@Projects\AudioRead-tools\overnight-align\`). It installs the engine as `D:\@Projects\align-library\align-library.mjs` (until 2026-12-18 `D:\align-library.mjs`; see Batch A's first note). It ships by installing the engine (Task A.7 Step 4), not by a push, and never triggers a release. The supervised night was dropped on 2026-12-18 with the night runner.

**Work on main, with no worktree and no branch.** Both execution skills set up an isolated worktree, and ask for explicit consent before implementation starts on main. The owner's standing rule is that consent: "don't create any extra branches; remove all branches except main. We will edit the main, commit and push." So skip the worktree step. Run every command in the main checkout, `D:\@Projects\AudioRead`, by absolute path, and start any session for this plan there, not in a worktree. A session whose folder is a worktree can't use the Edit and Write tools on the main checkout: the app's worktree guard blocks them.
