# AudioRead agent rules

AudioRead 2 is a hard fork of Readest (Next.js 16, React 19, Zustand, Tauri v2) in a pnpm monorepo; the app is `apps/readest-app/`. Source layout: `src/app` (routes), `src/components`, `src/services` (TTS, sync, Vault), `src/store` (Zustand), `src/utils`, `src-tauri` (Rust).

## Workflow

Main only. The owner's rule: "don't create any extra branches; remove all branches except main. We will edit the main, commit and push."

- No branches, worktrees or PRs. Edit main, commit, push to main.
- Every push that changes more than Markdown publishes a release the owner installs. Markdown-only pushes publish nothing.
- Commits end with an attribution line naming the agent and model, e.g. `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.
- Commits and logs are public: no user counts, payment data or user identifiers.
- Write the minimum code that solves the request: no extra features, single-use abstractions or impossible-case error handling.

## Secrets

Plain addresses must never go into the public repo or the app; compile only salted hashes, keep the list in a GitHub secret.

Never print allowlist addresses, the Vault folder ID, tokens or keys: not in code, tests, logs, commit messages or CI output.

## Tests

From `apps/readest-app`: `pnpm test run <files>`, at most about 30 files per command. On Node 25 and later, `vitest.config.mts` passes `--no-experimental-webstorage` to the test workers. Write a failing test before a fix. Also `pnpm lint`, and `pnpm fmt:check` / `pnpm clippy:check` when `src-tauri/` changes.

## Windows Rust builds

Set `CARGO_TARGET_DIR=D:\dev-cache\cargo-target` and `CARGO_BUILD_JOBS=3` (rustc runs out of memory at higher job counts).

## Native player UI

Readest's native player UI stays as it is, "without affecting the UI of the native Readest Player", apart from one new Sound button (Phase 2). Any other change to the native UI needs the owner's OK.

## Rules from Readest that still apply

### i18n

See [docs/i18n.md](docs/i18n.md) for the key-as-content translation approach, `stubTranslation` usage in non-React modules, and extraction workflow.

### Safe Area Insets

See [docs/safe-area-insets.md](docs/safe-area-insets.md) for rules on handling top/bottom insets for UI elements near screen edges.

### E-ink mode

Every new UI widget must look right under `[data-eink='true']`. E-ink screens have no shadows, no gradients, slow refresh, and need crisp 1px borders for delineation. The conventions live in `src/styles/globals.css` — reuse the existing classes instead of inventing new ones:

- **Surfaces / inputs** — add `eink-bordered`. In eink mode it swaps to `bg-base-100` + 1px `base-content` border. Use it on inputs, custom button backgrounds, ghost-styled cancel buttons, and any container that needs a visible boundary.
- **Primary action buttons** — use `btn-contrast` (theme-neutral solid, already e-ink-correct) for most primary actions; reserve `btn-primary` for true call-to-action buttons. The `[data-eink]` rules render both as `base-content` bg + `base-100` text so the primary action stays distinct from secondary actions.
- **`.modal-box`** picks up no-shadow + 1px border automatically; dialogs that use it don't need additions.
- **Don't rely on color/shadow alone for hierarchy.** Two same-tone buttons differ only by hover on color themes, and hover doesn't exist on e-ink touchscreens. Pair a borderless ghost (cancel) with a solid CTA (submit) so eink can invert one without flattening the difference.

When in doubt, toggle E-ink in Settings → Misc and check. The rules in `globals.css` cover most cases automatically, but composite components (custom buttons, layered cards) often need `eink-bordered` on the right element to stay legible.

Other rules: `.agents/rules/` (test-first, typescript, verification, acceptance); UI/UX in [DESIGN.md](DESIGN.md).

## Pointers

- Roadmap: `docs/superpowers/specs/2026-12-12-audioread-roadmap-design.md`
- Phase 1 plan: `docs/superpowers/plans/2026-12-13-phase1-stabilize.md`
