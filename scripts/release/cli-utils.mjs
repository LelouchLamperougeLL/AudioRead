// Small helpers shared by the release scripts (see .github/workflows/release.yml).

import { realpathSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

// True when the module at `metaUrl` is the script node was started with, so a
// module can be imported by the tests without running its command line.
export const isMain = (metaUrl) => {
  if (!process.argv[1]) return false;
  try {
    const self = realpathSync(fileURLToPath(metaUrl));
    const started = realpathSync(path.resolve(process.argv[1]));
    return process.platform === 'win32'
      ? self.toLowerCase() === started.toLowerCase()
      : self === started;
  } catch {
    return false;
  }
};

// Runs a command-line entry point: an Error is reported as a GitHub Actions
// error annotation (plain text elsewhere) and exits 1.
export const runMain = async (name, main) => {
  try {
    await main(process.argv.slice(2));
  } catch (error) {
    const message = error instanceof Error ? error.message : String(error);
    const prefix = process.env['GITHUB_ACTIONS'] === 'true' ? '::error::' : '';
    console.error(`${prefix}${name}: ${message}`);
    process.exit(1);
  }
};
