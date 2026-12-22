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
- Search from any IPTV screen to find channels across countries, custom M3U playlists and every provider. Results appear as sources load. Clear the field to return to the current list.
- In a network folder, use the movie icon for season progress, the next unwatched episode and files ordered by modification date. Hold OK on a file or folder to import or remove local cover art. The browser remembers layout and sort overrides for up to 256 folders.
- In the player, open Playback details for resolution, frame rate, the configured decoding mode, audio track and timing, subtitle delay and a sleep timer. The timer exits playback. It does not turn the TV off. Track IDs and timing preferences are remembered locally for up to 512 media items. Providers can change track IDs.
- While watching live TV, press Left or Right, or Channel Up or Down, to change channels. Type a number to jump to that channel: a number you assigned comes first, then the position in the current list. Press Up or Down to reach the player buttons. Movies in an M3U playlist still use Left and Right to seek.
- Use the arrows next to favorites to change their order.
- Settings export covers layout, resume behavior, play-next, seeking and buffering. Import asks before replacing those preferences. Server credentials, lock settings, source URLs, watch history and device-specific decoder choices are excluded.
- On phones with narrow screens the navigation rail opens from the menu button. Settings file selection requires a system document picker.

## Channel organization

Open **IPTV → Channel lists → New channel list** to create a list. Hold OK or long-press a channel and choose **Add channel to a channel list**, or use **Add to list** in the player. Check or uncheck as many lists as you like, then choose **Done**. Changes save automatically on that device.

Select a list in the manager to edit it. Use the pencil button to rename it without changing its channels, order or active status. On TV, focus a channel, hold OK, move it with the arrows, then press OK to drop it or Back to cancel. On a tablet, drag the handle at the left edge of a channel. The minus button removes one channel. The trash button deletes the list after confirmation.

**Activate** limits channel switching to one list in your chosen order. In the player, use **Channel lists** to switch lists or restore the **Original lineup** without interrupting playback. The HUD shows the active list and position. From outside the list, Next starts at the first entry and Previous at the last. Removing the last entry deactivates the list.

Hold OK on a channel, then choose **Number & health**. Enter a unique number from 1 to 9999. Clear the field and save to remove it. Type **#12** in IPTV search to find channel 12. Search results respect hidden-channel settings. Assignments follow the stream URL, so a provider URL change requires reassignment.

The channel editor lists the last five checks or playback failures. Run the existing stream check in a provider group to refresh that history. An unavailable source may leave a group incomplete. Clearing search and searching again retries missing providers.

## Playback tools

Open playback information for reported input bitrate, displayed and lost frames, sleep timer, chapter navigation and text caption options. Counters come from VLC for the current decoder and may reset after a seek or reconnect. A zero can mean no sample is available. Skip intro uses the next chapter if within three minutes, otherwise advances 90 seconds, stopping short of the end. It does not analyze video content. Text size, color and background take effect when the player is next opened and depend on subtitle format.

## Device storage

Watch history, favorites, IPTV preferences and app locks are managed independently on each device. Existing shared files are left untouched.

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
