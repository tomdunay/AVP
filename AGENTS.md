# Android device installs

For everyday installs on the user's TVs and tablet, run `bash gradlew :app:assembleBenchmark`
and install `app/build/outputs/apk/benchmark/app-benchmark.apk` with `adb install -r`.
This variant inherits release optimizations and keeps the local signing identity.
Verify the package and signature before updating. Preserve existing app data.

Reserve debug builds for development and isolated tests unless explicitly requested.
If an optimized build fails, resolve the failure before deploying.
