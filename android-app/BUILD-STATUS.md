# Build status of this archive

**Source integration prepared; APK build not yet verified.**

Checks completed in the preparation environment:
- Original REA source tree remains present in this ZIP.
- Android project files, JNI bridge, Node runtime entrypoint, Gradle build tasks and one consolidated APK workflow are present.
- Removed a duplicate workflow that did not provision Node.js or the Android SDK/NDK and would fail when run independently.
- APK selection now defaults to REA's `inspect-android-package` command for `.apk` files and the general `analyze` command for other files.
- Embedded Node Mobile is pinned to `24.18.0-0`, matching the current release line visible in the upstream mobile-build project and satisfying REA's Node `^24.11.0` engine range.
- The consolidated CI workflow checks that the APK exists and contains the ARM64 Node and JNI libraries plus the staged REA entrypoint, then records the APK SHA-256.
- Node bridge JavaScript passes `node --check`.
- ZIP integrity passes `unzip -t`.

Checks not completed:
- `npm ci` and REA compilation, because the preparation environment's Node.js is 22.16.0 while REA requires Node `^22.19.0 || ^24.11.0 || >=26.0.0`.
- Gradle/Android SDK/NDK build, because Gradle and `sdkmanager` are not installed in the preparation environment.
- Installation and execution on a physical Android device.

Therefore this file is a complete source project package with an embedded-engine integration path, **not a claim that a tested APK has already been produced**. The included GitHub Actions workflow builds a debug APK after the archive is placed in a Git repository with Actions enabled. It does not push changes to the upstream `morluto/rea` repository.
