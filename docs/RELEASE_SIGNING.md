# Release signing

Release builds (`assembleRelease` / `bundleRelease`) are signed with your own
release key. The keystore and its passwords are **never** committed: Gradle
reads them at build time from the environment, Gradle properties, or a local
`keystore.properties` file that git ignores.

If nothing is configured, the release build falls back to the debug key and
prints a warning. Such an APK is fine for your own testing but must not be
distributed. Pass `-PrequireReleaseSigning=true` (recommended for CI) to make
the build fail instead.

## 1. Create the keystore (once)

Use `keytool`, which ships with every JDK (and with Android Studio under
`jbr/bin`). Store the file **outside** the repository, for example in
`~/keys/`:

```sh
mkdir -p ~/keys
keytool -genkeypair -v \
  -keystore ~/keys/avp-release.jks \
  -storetype PKCS12 \
  -alias avp \
  -keyalg RSA -keysize 4096 \
  -validity 10000
```

`keytool` asks for a store password and your name/organisation details. With
PKCS12 the key password is the same as the store password.

Alternatively, in Android Studio: **Build > Generate Signed App Bundle / APK >
Create new...**

> **Back up the keystore and the password somewhere safe (e.g. a password
> manager).** If you lose either, you can never ship an update that installs
> over existing copies of the app.

## 2. Tell Gradle where it is

The build looks up each of these keys, first in environment variables, then in
Gradle properties, then in `keystore.properties` at the repo root:

| Key                     | Required | Meaning                                         |
|-------------------------|----------|-------------------------------------------------|
| `AVP_KEYSTORE_FILE`     | yes      | Path to the keystore (absolute, or relative to the repo root; `~` is not expanded) |
| `AVP_KEYSTORE_PASSWORD` | yes      | Keystore password                               |
| `AVP_KEY_ALIAS`         | yes      | Key alias (`avp` in the example above)          |
| `AVP_KEY_PASSWORD`      | no       | Key password; defaults to the keystore password |

Pick whichever option suits you.

**Option A: local file (simplest on your own machine)**

```sh
cp keystore.properties.example keystore.properties
# edit keystore.properties and fill in the values
```

**Option B: user-wide Gradle properties** (`~/.gradle/gradle.properties`,
outside the repo)

```properties
AVP_KEYSTORE_FILE=/home/you/keys/avp-release.jks
AVP_KEYSTORE_PASSWORD=...
AVP_KEY_ALIAS=avp
```

**Option C: environment variables (CI)**

```sh
export AVP_KEYSTORE_FILE=/path/to/avp-release.jks
export AVP_KEYSTORE_PASSWORD=...
export AVP_KEY_ALIAS=avp
./gradlew assembleRelease -PrequireReleaseSigning=true
```

In GitHub Actions, store the keystore as a base64 secret and decode it in the
job, e.g. `echo "$AVP_KEYSTORE_BASE64" | base64 -d > "$RUNNER_TEMP/avp.jks"`,
then point `AVP_KEYSTORE_FILE` at that file.

## 3. Build and verify

```sh
./gradlew assembleRelease
# Check which certificate signed the APK:
$ANDROID_HOME/build-tools/<version>/apksigner verify --print-certs \
  app/build/outputs/apk/release/app-armeabi-v7a-release.apk
```

The certificate's DN should be the one you entered in step 1, not
`CN=Android Debug`.

## Switching from the debug key

Android only installs an update if it is signed with the same key as the
installed app. Devices that have a debug-signed AVP installed must uninstall
it once before installing the first release-signed build (app data such as
saved shares and playlists will be lost on that device).
