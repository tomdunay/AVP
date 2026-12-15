# AVP 1.1.3 test build

Version code 5 moves search from Home to IPTV. The search field covers every provider and custom playlist, consolidates duplicate streams and reports unavailable sources. This build also removes the program guide and XMLTV import.

## AVP 1.1.0 test build

These are optimized, development-signed APKs. The original AVP 1.0.0 package is unchanged. The application ID is com.avp.tv and the version code is 2. A matching certificate means the test build can replace a previously installed copy. Installing over an existing app can change its stored settings and sync data. Prefer a test device and a copy of the sync folder for evaluation.

| Package | Size | Intended use |
| --- | ---: | --- |
| Universal | 96.6 MiB | Default choice when CPU support is uncertain |
| ARM64 | 58.0 MiB | Devices with a 64-bit ARM Android user space |
| ARMv7 | 43.8 MiB | Devices running a 32-bit ARM Android user space |

## What changed

- Home is a selectable startup destination with recent playback, favorites, locations and cover art. Network remains the default.
- The browser queries watch status by URI, independent of the 50 most recent plays. Completion uses the same 93% threshold in playback and browsing. Ask Before Resuming offers resume, restart and cancel.
- Cached files remain available after refresh failure. The browser remembers layout and sort by folder, restores focus by item identity and checks layout readiness. The folder library recognizes episode ranges and offers the next unwatched episode in each season.
- IPTV search covers all providers and custom playlists. It uses a background index, ranked matches and cancellation. The 120-result ceiling is gone. Country playlists expire individually, and downloads are cached and read line by line.
- Playback details show reported resolution and frame rate, configured hardware mode and audio information. The sleep timer ends playback. Local track choices and audio and subtitle timing are remembered. Repeated periodic writes at a paused position are skipped.
- Favorites can be reordered. Sync retains the full history, compares the remote file before replacing it, saves the preceding snapshot and refuses unknown future formats. Backups contain the same private information as the original. Keep the share private. Older AVP installations can still truncate history.
- Settings include scale and contrast controls, plus export and import of selected preferences. Compact displays have a collapsible rail and scrollable action rows. Mobile browsing permits portrait orientation.
- The player, navigation, overlays, screen models, search, and device policy have separate source files. The pre-existing Fire TV behavior was retained in the compatibility policy.
- The build exports the Room schema, provides a benchmark build type and separates production signing. A local packaging command verifies signatures, included ABIs, native VLC libraries and file checksums. A pull-request workflow is present but has not run on a hosted runner.

## Verification

All 33 JVM tests passed. The standalone SQLite check exercised the favorites migration and 1,250 watch records. All three packaged APKs passed Android SDK signature verification against the original APK, native library checks and SHA-256 verification. The debug, instrumentation, benchmark and unsigned release builds compiled. Debug lint reported 0 errors, 55 warnings and 3 hints. The remaining warnings include dependency updates, target API, form-factor and Compose conventions.

## Scope still open

| Area | Remaining work |
| --- | --- |
| On-device validation | Run the three instrumented tests and [device scenarios](DEVICE-CHECKS.md). Measure startup, frame time, native memory, seek latency and playback behavior on representative TVs. No hardware was connected during this build. |
| Playback | Adaptive network buffering, expanded decoder recovery, chapter navigation, intro skipping, full language and subtitle styling preferences, dropped-frame and bitrate instrumentation. |
| Library | Persistent cross-server indexing, online metadata, server-side artwork discovery, full-series queues, missing-episode detection, multi-select and thumbnail generation. |
| IPTV | Channel numbering, custom groups and more detailed channel-health history. |
| Personalization | Separate household profiles, additional themes and accent colors, user-defined remote bindings and more startup destinations. |
| Sync | Dedicated history/status dashboard, clock-skew testing, stronger concurrent-write coordination and additional shared preferences. |
| Architecture | MainViewModel still coordinates the major features. Further decomposition and broader integration tests remain. |
| Distribution | Production key configuration and signing, release-channel setup, automatic update checks, diagnostic export, hosted CI and release publishing. No package was installed or published. |
