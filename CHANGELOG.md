# Changelog

All notable changes to this project are documented here. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/), versions follow
[Semantic Versioning](https://semver.org/).

## [Unreleased]

### Added

* **Apps moved to the external SD card are now shown on the SD card volume**:
  apps moved via legacy App2SD (`/mnt/asec` / `FLAG_EXTERNAL_STORAGE`) or
  adoptable storage now appear under *Apps* when scanning the external SD card
  (with their APK/storage footprint and SD-card `Android/data` / `OBB` folders)
  instead of disappearing into *System data*.
* **Belarusian (`be`) translation**.
* **Export storage tree to JSON** via the *Export to JSON* menu item (saves
  either the full volume or the currently selected folder/app via the system
  document picker, preserving Unicode names).
* **Automatic update check on startup**: the app compares its version with the
  latest GitHub release and, only when a newer version is available, shows a
  small dialog with *Update* (opens the latest release page) and *Later*.

### Changed

* **One-time optional Usage access prompt**: after storage access is granted on
  an app-capable volume (Android 8+), users without Usage access are offered a
  non-blocking dialog with *Open settings* or *Skip*. Skipping is persisted and
  never blocks startup.

### Fixed

* **Root scans never ran as root**: `su` was asked to execute `libscan.so`, which
  is a JNI library and is not extracted from the APK. The scanner now runs in an
  `app_process` started by `su`. It uses the mount namespace of init, so that the
  data of all apps is visible below `/data`, and counts bind mounted directories
  such as `/data/data` and `/data/user/0` once. If a root scan fails, an error is
  shown instead of the nearly empty result of an unprivileged scan.
* **"Show" on a folder crashed the system Files app on Android 7.1-9**:
  DocumentsUI's `Metrics.sanitizeRoot()` calls `DocumentsContract.getRootId()` on
  document URIs and throws `IllegalArgumentException: Invalid URI` (fixed in
  Android 10 via `getRootIdSafely()`). On Android 7.1-9 folders now open
  directly in Samsung MyFiles with the exact path when available, then in
  third-party file managers, or fall back to a crash-free root URI; Android
  10+ keeps the external-storage document URI.
* **Storage permission was never requested on Android 6-10**: the startup check
  only looked at "All files access", which is not applicable below Android 11
  and returned `true` there. `PermissionRequestActivity` now asks for
  `READ_EXTERNAL_STORAGE`/`WRITE_EXTERNAL_STORAGE` on Android 6-10 and reports
  the real storage access state in *menu → Permissions*.

## [5.0.3] - 2026-11-19

### Changed

* **New app id `org.org.diskusageng` and new name "DiskUsage NG"**, with a new
  icon, store texts and screenshots. F-Droid requires a fresh application id,
  name, icon and strings for a fork (Inclusion Policy "Forks"); the earlier
  attempts to update the existing `com.google.android.diskusage` entry were
  declined for that reason.
* Builds up to 5.0.2 keep the old id; this release installs alongside them.
  Uninstall the old app after migrating — settings are not transferred.

## [5.0.1] - 2026-11-18

### Fixed

* **"Show" on a folder** now offers the system Files app instead of a random
  selection of apps. The external storage document URI is used (Android has no
  standard "open this folder" intent) and the read-grant flag is no longer added
  for URIs the app does not own — that flag made the system throw a
  `SecurityException`, which silently fell through to a useless chooser.
  Folders that cannot be opened now offer to copy the path.
* **Crash when app data was just cleared** (`NullPointerException` in the app
  list): `getExternalCacheDir()`/`getExternalFilesDir()` can return `null`
  (MIUI/HyperOS, full storage), which aborted the whole application list.
* **Scan progress stuck at 0 %**: the native tree walker buffered the entire
  result before handing it over. It now streams records while walking, so the
  progress bar and the current path update live and memory stays flat.
* **Usage access shown as denied although the toggle was enabled**: several
  ROMs keep the app-op at "default" after the user grants it. The state is now
  verified against `UsageStatsManager` and no longer blocks startup; it is
  shown in *menu → Permissions* together with "All files access".
* **"Internal storage" was labelled "SD card"** in German (and "Storage card" in
  English) although it is the primary volume.
* Progress dialog layout: the percentage was printed on top of the path.
* **Back button left the user in a loop**: with predictive back (Android 13+)
  `KEYCODE_BACK` no longer reached the graph view, so the activity fell back to
  a plain `finish()` and surfaced the volume chooser again — hardware back and
  the navigation bar behaved differently. Back is now handled through
  `OnBackPressedDispatcher`: on a single-volume device it leaves the app (task
  retained, `alwaysRetainTaskState`), on multi-volume devices it returns to the
  chooser. Cancelling the scan or the permission dialog now also leaves the app
  instead of reopening the chooser.

## [5.0.0] - 2026-11-18

Complete modernization of the Android build and the app itself.

### Changed

* Build toolchain: AGP 9.5.1, Gradle 9.9.1, built-in Kotlin, JDK 17, version
  catalog, R8 with resource shrinking, configuration cache.
* `compileSdk`/`targetSdk` 37 (Android 17), `minSdk` 24 (Android 7.0).
* NDK r28c, native scanner rebuilt for all four ABIs with 16 KB page-size
  alignment.
* UI migrated to AppCompat activities with real toolbars, DayNight theme and
  edge-to-edge insets (required from Android 15/16 on).
* Volume discovery uses `StorageManager.getStorageVolumes()`; SD cards and USB
  drives are listed with their user-visible description.
* App storage list is built from the package manager instead of
  `UsageStatsManager`; cache sizes are reported again.
* Delete confirmation lists content on a worker thread instead of the UI thread.
* `PermissionRequestActivity` re-checks permissions in `onResume` and only
  requests what the running Android version needs.
* Timestamps and version information come from `version.properties`.

### Added

* Automatic GitHub releases (tag + APK + SHA256) and a daily nightly prerelease.
* CI with unit tests, lint, debug APK artifact and a 16 KB page-size check.
* F-Droid metadata (`fastlane/`), icon, feature graphic, screenshots and
  changelogs in English and German; submission guide in `docs/fdroid`.
* Adaptive, round and monochrome (themed) launcher icons, TV banner and leanback
  launcher entry, per-app language configuration.
* Used/free space is shown with the occupied percentage.
* Double tap opens files and folders.
* Unit tests for volume path handling.

### Fixed

* The native scanner never worked on modern Android: the shared library was
  executed as a child process (segfault), the protocol had a stale leading NUL
  byte and the build was missing the JNI entry point. It now runs in-process via
  JNI, so scanning is fast again; failures still fall back to the Java scanner
  (`Error: no more data`, `Cannot run program …libscan.so`).
* "No viewer found" and wrong MIME types when opening files; content URIs now
  carry explicit read grants.
* Scan worker could leave the progress dialog on screen forever.
* Missing internal storage / SD card / USB volumes in the chooser.
* Apps without recent usage statistics disappeared from the app list.
* NPE when the option menu updated without a selection.
* Automatic selection when only one volume is available.

[Unreleased]: https://github.com/bartman081523/diskusage/compare/v5.0.3...HEAD
[5.0.3]: https://github.com/bartman081523/diskusage/releases/tag/v5.0.3
[5.0.1]: https://github.com/bartman081523/diskusage/releases/tag/v5.0.1
[5.0.0]: https://github.com/bartman081523/diskusage/releases/tag/v5.0.0
