<div align="center">
  <img src="./apps/readest-app/public/icon.png" alt="AudioRead logo" width="20%" />
  <h1>AudioRead</h1>
</div>

AudioRead is an open-source ebook reader and audiobook player. It is a modified fork of
[Readest](https://github.com/readest/readest), built with [Next.js](https://github.com/vercel/next.js)
and [Tauri v2](https://github.com/tauri-apps/tauri).

## What it does

- Reads EPUB, PDF, MOBI, KF8 (AZW3), FB2, CBZ, TXT, HTML and Markdown, with Readest's reader:
  highlights, notes, bookmarks, search, dictionary lookup and layout settings.
- Plays audiobooks alongside your library.
- Reads books aloud with text-to-speech.
- Syncs your library, reading progress and notes through your own storage: WebDAV, S3 or
  Google Drive. AudioRead has no account and no cloud service of its own.

## Platforms

- Windows
- Android

## Install

Download the latest build from
[GitHub Releases](https://github.com/LelouchLamperougeLL/AudioRead/releases). Installed copies
update themselves from there.

Until Windows code signing is in place (see below), Windows may warn about the installer.
SmartScreen lets you continue with **More info → Run anyway**; Smart App Control, where it is
turned on, blocks unsigned apps entirely.

## Code signing policy

Windows releases are being set up for code signing through SignPath Foundation's free program
for open-source projects. Until that application is approved, the Windows installer is unsigned.
Once it is, each Windows release is signed under this policy:

Free code signing provided by [SignPath.io](https://about.signpath.io), certificate by
[SignPath Foundation](https://signpath.org).

- Every release is built from this repository's source by the
  [release workflow](./.github/workflows/release.yml) on GitHub Actions.
- Committers and reviewers: [@LelouchLamperougeLL](https://github.com/LelouchLamperougeLL)
- Approvers: [@LelouchLamperougeLL](https://github.com/LelouchLamperougeLL), who approves each
  signing request by hand.
- Android releases are signed with the project's own release key.

Privacy: AudioRead collects no data. [PRIVACY.md](./PRIVACY.md) lists every kind of network
connection it makes.

## Build from source

See [Getting Started](./CONTRIBUTING.md#getting-started) for the toolchain and build steps.
Contributor references: [architecture](./apps/readest-app/docs/architecture.md),
[code layout](./apps/readest-app/docs/code-layout.md) and
[testing](./apps/readest-app/docs/testing.md).

## Help and feedback

Report bugs and ask questions on the
[issue tracker](https://github.com/LelouchLamperougeLL/AudioRead/issues).

### Windows: the app does not start

AudioRead, like Readest, needs the Microsoft Edge WebView2 Runtime on Windows. If nothing happens
when you start it, install or update the runtime from
[Microsoft](https://developer.microsoft.com/en-us/microsoft-edge/webview2), then start AudioRead
again.

## Credits and license

AudioRead is a modified fork of [Readest](https://github.com/readest/readest), copyright
Bilingify LLC and the Readest contributors. This fork was modified starting 2026-12-01: among
other changes it is renamed to AudioRead and removes Readest's cloud account, sign-in and
premium features.

AudioRead, like Readest, is free software: you can redistribute it and/or modify it under the
terms of the [GNU Affero General Public License](https://www.gnu.org/licenses/agpl-3.0.html) as
published by the Free Software Foundation, either version 3 of the License, or (at your option)
any later version. See the [LICENSE](LICENSE) file for details.

Readest itself builds on these libraries and frameworks, which AudioRead keeps:

- [foliate-js](https://github.com/johnfactotum/foliate-js), which is MIT licensed.
- [zip.js](https://github.com/gildas-lormeau/zip.js), which is licensed under the BSD-3-Clause license.
- [fflate](https://github.com/101arrowz/fflate), which is MIT licensed.
- [PDF.js](https://github.com/mozilla/pdf.js), which is licensed under Apache License 2.0.
- [daisyUI](https://github.com/saadeghi/daisyui), which is MIT licensed.
- [marked](https://github.com/markedjs/marked), which is MIT licensed.
- [next.js](https://github.com/vercel/next.js), which is MIT licensed.
- [react-icons](https://github.com/react-icons/react-icons), which has various open-source licenses.
- [react](https://github.com/facebook/react), which is MIT licensed.
- [tauri](https://github.com/tauri-apps/tauri), which is MIT licensed.

The following fonts are used, either bundled within the application or provided through web fonts:
[Bitter](https://fonts.google.com/specimen/Bitter), [Fira Code](https://fonts.google.com/specimen/Fira+Code),
[Inter](https://fonts.google.com/specimen/Inter), [Literata](https://fonts.google.com/specimen/Literata),
[Merriweather](https://fonts.google.com/specimen/Merriweather), [Noto Sans](https://fonts.google.com/specimen/Noto+Sans),
[Roboto](https://fonts.google.com/specimen/Roboto), [LXGW WenKai](https://github.com/lxgw/LxgwWenKai),
[MiSans](https://hyperos.mi.com/font/en/), [Source Han](https://github.com/adobe-fonts/source-han-sans/),
[WenQuanYi Micro Hei](http://wenq.org/wqy2/).
