# AVP

AVP is an Android TV and Fire TV video player for media on your home network and for free-to-air IPTV. It is built with Jetpack Compose for TV and uses LibVLC for playback, so it handles almost any codec or container you throw at it.

## Features

**Network video**
- Browse SMB shares on your LAN (SMB2/3 via smbj, with a jCIFS-ng fallback for SMBv1 and older routers such as NETGEAR READYSHARE).
- NetBIOS name resolution and LibVLC network discovery to find servers.
- Fast directory browsing with an in-memory LRU cache.
- Seek-bar thumbnails while scrubbing.
- Automatic frame-rate matching (23.976 / 24 / 50 / 60 Hz) to remove judder, restoring the display mode on exit.
- Favorites, Continue Watching, Watched markers and Up Next.
- Delete files from SMB shares.

**IPTV**
- Free-to-air and FAST channels from public M3U playlists (iptv-org country index, Free-TV/IPTV), plus your own custom M3U URLs.
- Channel logos, a persistent channel grid and category/country filters.
- Pin or hide channels and countries.
- Stream checker that skips dead or geo-blocked streams.
- 24-hour offline cache of playlists.

**Household**
- Multi-TV sync: watch history, favorites, pinned/hidden channels, custom playlists and the app password are shared between TVs through a JSON file on an SMB share.
- Optional app password.
- Remote shortcut: an optional accessibility service lets the remote's Netflix button open AVP instead (toggle "Netflix Button Opens AVP" in Settings).

## Download a build

Every push to `main` builds the release APK with GitHub Actions.

1. Open the **Actions** tab in GitHub and pick the latest **Build release APK** run.
2. Download the `AVP-release-<commit>` artifact at the bottom of the run page and unzip it.
3. Inside is `AVP-armeabi-v7a-release-<commit>.apk`, which runs on every Fire TV Stick and most Android TV devices.

To also get an `arm64-v8a` APK, run the workflow manually (**Actions → Build release APK → Run workflow**) and tick **Also build the arm64-v8a APK**.

### Signing CI builds with your release key (recommended)

Without signing secrets, CI builds fall back to the Android debug key. GitHub runners create a new debug key on every run, so each of those APKs has a different signature and Android refuses to install it over the previous one (you'd have to uninstall first and lose your settings).

Create a release keystore as described in [docs/RELEASE_SIGNING.md](docs/RELEASE_SIGNING.md), then add these under **Settings → Secrets and variables → Actions → New repository secret**:

| Secret | Value |
|---|---|
| `AVP_KEYSTORE_BASE64` | Output of `base64 -w0 avp-release.jks` (macOS: `base64 -i avp-release.jks`) |
| `AVP_KEYSTORE_PASSWORD` | Keystore password |
| `AVP_KEY_ALIAS` | Key alias, e.g. `avp` |
| `AVP_KEY_PASSWORD` | Optional; defaults to the keystore password |

Every CI build is then signed with the same key as your local release builds. Devices that already have a debug-signed AVP need to uninstall it once before installing the first release-signed build.

## Build locally

Requirements: JDK 17 and the Android SDK (API 35). Android Studio provides both.

```bash
git clone https://github.com/tomdunay/AVP.git
cd AVP
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-armeabi-v7a-release.apk`.

Only the 32-bit `armeabi-v7a` APK is built by default, because that's what Fire TV OS uses even on 64-bit hardware and it keeps the APK small. To also build `arm64-v8a`:

```bash
./gradlew assembleRelease -PincludeArm64=true
```

Run the unit tests with `./gradlew testDebugUnitTest`.

## Sideload to a Fire TV Stick with adb

You need `adb` on your computer (part of Android SDK Platform-Tools, or `brew install android-platform-tools` / `sudo apt install adb`), and the computer and Fire TV on the same network.

### 1. Enable developer options on the Fire TV

1. Go to **Settings → My Fire TV → About**.
2. Select your device name (e.g. "Fire TV Stick 4K") seven times until it says you're a developer.
3. Go back to **Settings → My Fire TV → Developer Options** and turn on **ADB debugging**.
4. Find the IP address under **Settings → My Fire TV → About → Network**.

### 2. Connect and install

```bash
adb connect 192.168.1.50:5555        # use your Fire TV's IP
```

The first time, the TV shows an "Allow USB debugging?" prompt. Choose **Always allow from this computer** and **OK**, then run:

```bash
adb devices                          # should list 192.168.1.50:5555  device
adb install -r AVP-armeabi-v7a-release-<commit>.apk
```

`-r` replaces an existing install and keeps your data. If you get `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, the new APK was signed with a different key; either set up the signing secrets above or uninstall first with `adb uninstall com.avp.tv` (this clears AVP's settings).

### 3. Launch

AVP appears under **Your Apps & Channels** (move it to the home row from there), or start it from the computer:

```bash
adb shell monkey -p com.avp.tv -c android.intent.category.LEANBACK_LAUNCHER 1
```

### Optional: Netflix button opens AVP

Enable the accessibility service on the TV under **Settings → Accessibility → AVP Remote Shortcut** (on some models this is hidden; you can turn it on over adb instead), then turn on **Netflix Button Opens AVP** in AVP's Settings.

```bash
adb shell settings put secure enabled_accessibility_services com.avp.tv/com.avp.tv.service.AvpRemoteButtonService
adb shell settings put secure accessibility_enabled 1
```

Note that the first command replaces any other accessibility services you have enabled.

When you're done, `adb disconnect` closes the connection. You can leave ADB debugging on to make future updates easy.
