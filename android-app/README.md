# REA Android — embedded engine edition

This is an Android host for the **real REA CLI codebase**, not a separate demo analyzer. It keeps the original repository beside `android-app/` and stages the compiled REA runtime plus production dependencies into the app assets during the Gradle build. The app embeds Node.js Mobile 24.18.0-0 (the REA package accepts Node `^24.11.0`) and calls REA's own `createCli(...).serve(...)` in-process over a loopback-only HTTP bridge.

## Build requirements

- Android SDK Platform 35, Android Build Tools, JDK 17, Android NDK/toolchain as required by the Node mobile SDK.
- Node.js 24.x and npm available to the Gradle build host.
- The embedded Node Mobile binary is pinned to the `24.18.0-0` release line referenced by the upstream mobile-build repository; the build downloads the release checksum manifest and fails closed if the artifact or checksum is unavailable.
- Internet access at build time to fetch npm dependencies and the pinned Node.js Mobile Android SDK archive.
- The first build runs `npm ci`, `npm run compile`, generates skill artifacts, stages the runtime, downloads the Node Mobile SDK and verifies its SHA-256 against the release `SHA256SUMS` file.

Open `android-app/` as a Gradle project in an Android build environment and run `assembleDebug`. This project intentionally does not include a Gradle wrapper binary. The source ZIP itself is not an APK, and no successful APK build is claimed until the Android SDK/NDK build and device smoke test pass.

## What is integrated

- The real REA CLI command registry via `createCli` from `dist/cli-runtime/cli.js`.
- Node.js embedded inside the Android application; no separate Termux installation is needed by the end user if the APK builds and starts correctly.
- Local file picker copies a selected file into app-private storage, then allows commands to refer to that path.
- A loopback-only API (`127.0.0.1:43821`) passes arguments to the REA CLI in-process. It does not spawn a separate Node process or expose a network listener to other devices.
- Result/output bounds and one-command-at-a-time handling to limit memory pressure on phones.

## Important compatibility boundary

REA is a broad reverse-engineering CLI with integrations that expect host tools, child processes, debugger/instrumentation services, desktop applications, or native addons. Android cannot provide every desktop provider. The build strips host-native `.node`/`.so`/`.dylib`/`.dll` files from staged npm dependencies rather than shipping Linux binaries into an APK. Consequently, commands whose dependency tree requires one of those host binaries or a desktop tool may report an error; they must not be represented as supported unless they pass on-device tests. Static, JavaScript-only, and other Android-compatible REA commands can use the actual engine where their dependencies permit it.

The app does not include a paid backend or a project-owned server. REA commands that explicitly use external online services still require network access and any credentials required by the relevant provider. This integration is a source-level implementation, not a certification that every provider works on Android.

## Test checklist before calling the APK final

1. Build `assembleDebug` with Android SDK/NDK installed.
2. Install on an ARM64 Android device and verify Node runtime health reports Node 24.x and `platform: android`.
3. Run `--help`, a harmless local REA command, and a command against a user-selected test file.
4. Confirm a host-dependent command fails with an explicit diagnostic rather than returning fabricated results.
5. Check logcat for native library, dependency-resolution, permission, memory and lifecycle errors.


## Current validation status

The ZIP is source-checked only; it is not a compiled APK. The GitHub Actions workflow performs a build and package-content checks, but a successful workflow run and a real-device smoke test are still required before describing the app as install-ready. APK inspection uses REA's `inspect-android-package` command by default; other file types use `analyze`. Some REA providers still depend on host tools that cannot be assumed to run on Android.
