# AVP for Android and Android TV

AVP plays network media and IPTV with LibVLC. Kotlin and Compose power the interface, Room stores library data, and DataStore stores preferences. The default APK includes ARMv7 and ARM64.

## Build and test

Use an Android SDK with platform 36, a Java 17-compatible JDK and the checked-in Gradle wrapper. Set the SDK path in local.properties or through the Android SDK environment.

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug lintDebug --max-workers=2
```

Run `node scripts/CheckDatabase.mjs` with Node 24 or newer to exercise the exported schema and watch-history queries against SQLite. The migration check reconstructs the pre-migration favorites table by removing the single new column.

Use `.\gradlew.bat assembleDebugAndroidTest` to compile the on-device tests and `.\gradlew.bat connectedDebugAndroidTest` on a dedicated ARM device to run them. The latter installs the debug and test packages. It should only be run on a test device with disposable app data. The GitHub workflow checks compilation, unit tests, lint and SQLite on pull requests and manual runs.

The debug APK is under `app/build/outputs/apk/debug`. Reports are under `app/build/reports`. The Room version 2 schema is tracked under `app/schemas`. A new DAO query alone does not require a database migration.

## Using the changes

- Choose Home on the rail. To open it by default, enable the custom startup screen in Settings and cycle to Home. Existing installations still start in Network unless configured otherwise.
- Search on Home matches recent titles, saved locations, favorite names and channels from the loaded IPTV source. Channel search starts at two characters. Home does not crawl disconnected servers.
- In a network folder, use the movie icon for season progress, the next unwatched episode and files ordered by modification date. Hold OK on a file or folder to import or remove local cover art. The browser remembers layout and sort overrides for up to 256 folders.
- The IPTV calendar icon opens the guide. Import a plain XMLTV file of up to 64 MiB using the Android document picker. The playlist needs matching tvg-id values and each programme needs start and stop times. AVP displays up to three shows per matching channel within the next 24 hours, with a 30,000-program memory limit. Select a row to tune in. Import a replacement file as schedules change.
- In the player, open Playback details for resolution, frame rate, the configured decoding mode, audio track and timing, subtitle delay and a sleep timer. The timer exits playback. It does not turn the TV off. Track IDs and timing preferences are remembered locally for up to 512 media items. Providers can change track IDs.
- Use the arrows next to favorites to change their order. Multi-TV sync carries the new order.
- Settings export covers layout, resume behavior, play-next, seeking and buffering. Import asks before replacing those preferences. Server credentials, lock settings, source URLs, sync configuration, watch history and device-specific decoder choices are excluded.
- On phones with narrow screens the navigation rail opens from the menu button. IPTV guide and settings file selection require a system document picker.

## Sync compatibility

Update participating TVs together. Older builds can still truncate shared history to 200 entries. The new client retains complete history and keeps a previous valid snapshot alongside the shared file as `avp_sync.json.bak`. Both files contain private viewing and configuration data. Use the same access restrictions for both. Local database changes are transactional. The remote write includes a change check, but SMB does not provide a cross-device compare-and-swap in this implementation.

## Packaging

The `assembleBenchmark` task creates an optimized APK signed with the local development certificate. Use this variant for device measurements. It shares the production application ID. Installing it may update an existing development-signed AVP installation.

Release builds use the production keystore only when configured. Without it, Gradle generates an unsigned release artifact. The packaging script stops if signing configuration is incomplete. Supply AVP_STORE_FILE, AVP_STORE_PASSWORD, AVP_KEY_ALIAS and AVP_KEY_PASSWORD through the build environment. Keep keys and passwords out of source control.

```powershell
node scripts/Package.mjs release - 1.1.0 2
```

The script runs unit tests and lint, builds universal, ARM64 and ARMv7 packages, and writes SHA-256 hashes into a new versioned directory under dist. The SDK apksigner tool verifies all three packages. The script also checks the native libraries and matching certificates. To package local development builds and compare their signatures to an existing build, use `node scripts/Package.mjs benchmark dist/AVP-v1.0.0-universal.apk`. Omit the prior path for a first build. For a single architecture use the Gradle property -PavpAbi=arm64-v8a or -PavpAbi=armeabi-v7a.

Check signing continuity before installing over a previous distribution. The old release build used debug signing. An APK signed with a different key may require a separate installation and a data migration plan. Keep existing installs intact during testing.

## Device validation

Use a test device with AVP installed and no playback in progress. The measurement script restarts the app for cold launches, resets its frame counters and saves launch, frame and memory output under build/measurements.

```powershell
node scripts/Measure.mjs DEVICE_SERIAL 5
```

Compare equivalent builds on the same device, media, network and power state. Record device model, OS version, playback settings and build identifier with results. See [the acceptance checks](DEVICE-CHECKS.md).
