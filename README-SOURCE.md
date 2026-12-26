# Laqatat (لقطات) - source

Android gallery app. Package `com.laqatat.gallery`.
This tree is versionName 1.19 / versionCode 21.

## Build
JDK 17, Android SDK platform 34 and build-tools 34.0.0, Gradle 8.7.

1. `local.properties` with `sdk.dir=<path to Android SDK>`.
2. `keystore.properties` in the project root pointing at your own release keystore:
   `storeFile`, `storePassword`, `keyAlias`, `keyPassword`.
   The release keystore is NOT in this repository and never will be.
   Without that file the build falls back to debug signing, so always check the signer with
   `apksigner verify --print-certs`.
3. `gradle assembleRelease`.

Unit tests: `gradle testReleaseUnitTest` (30 tests: the updater's parsing and decision rules, and
the export policy's allow-list, blocked-key and value filters).

## State
Compiles clean. Never launched on a physical phone.

## Version history (recent)
- 1.15 date filter in the screenshots album
- 1.16 in-app updater (GitHub release check, strictly newer only, silent on anything unclear)
- 1.17 data-loss fixes: vault delete refuses when the encrypted copy is the only one, confirmed
  permanent delete from the recycle bin, hash-verified copy before a move deletes its source,
  a "فين صوري؟" screen listing .nomedia folders with a reveal button, and the app no longer
  writes .nomedia at all
- 1.18 settings backup through the system document picker: export is an allow-list of five named
  keys, import refuses unknown keys and counts them
- 1.19 the export kit (package `exportkit`) dropped in as the single implementation of the
  allow-list rules: the full bundle ZIP carries the app's own APK plus settings.json, import reads
  the same ZIP back and refuses blocked and unknown keys with counts
