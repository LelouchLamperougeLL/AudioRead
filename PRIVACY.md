# Privacy

AudioRead has no account, no analytics and no crash reporting. It does not send your books,
notes or reading activity to the AudioRead project or to anyone else.

AudioRead uses the network only for these things:

- **Update checks.** It reads `latest.json` from this repository's
  [GitHub Releases](https://github.com/LelouchLamperougeLL/AudioRead/releases) to see whether a
  newer version exists, and downloads the update from GitHub when you install it.
- **Services you set up yourself.** Sync with your own WebDAV, S3 or Google Drive storage; OPDS
  catalogs and Audiobookshelf servers you add; and AI, text-to-speech or translation providers
  you configure with your own keys.
- **Google Drive.** When you connect Google Drive, Google handles the sign-in. AudioRead keeps
  the resulting token on your device, in the system keychain, and uses it only to talk to
  Google Drive.
- **Online features you choose to use.** Online text-to-speech voices (Microsoft Edge),
  translation, online dictionaries such as Wikipedia and Wiktionary, and downloadable reader
  fonts and word packs, which are currently served from Readest's content servers.

Each of those services handles your requests under its own privacy policy.
