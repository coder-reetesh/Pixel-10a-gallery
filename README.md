# Pixel Gallery — Android Studio source

A lightweight, offline-first Android gallery starter for the Google Pixel 10a. Built with Kotlin, Jetpack Compose Material 3, MediaStore, Coil, and AndroidX BiometricPrompt. The project does not include an internet permission, ads, analytics, trackers, or an advertising SDK.

## Features in this source

- Photos and videos tabs with a thumbnail grid and a basic preview.
- Long-press to select; select-all and multi-select.
- Per-item and multi-item copy/move destination path, plus rename and delete actions.
- Create album folders under `Pictures/Pixel Gallery/`. Albums/folders are shown based on media paths and folders that can be enumerated.
- A built-in Recycle Bin: before removal, the app copies the media into its private app storage and records metadata; restore copies it back into shared media storage; permanent clear removes the private copy.
- Delete confirmation text: “Are you sure you want to delete these items?” with Yes/No actions.
- Optional app lock using AndroidX BiometricPrompt, allowing a supported biometric or the configured device credential (PIN/password/pattern). The app never reads or stores the device credential.
- System theme by default, with optional light/dark override.
- Offline/no-ad design; no network permission is declared.

## Open and run

1. Install Android Studio (stable).
2. Extract this ZIP and open the `PixelGallery` directory that contains `settings.gradle.kts`.
3. Use Android Studio's embedded JDK 17 and install Android SDK Platform 35 if requested.
4. Let Gradle sync and download dependencies.
5. On the Pixel 10a, enable Developer options and USB debugging, connect USB, and approve the computer. Alternatively, use an emulator.
6. Select the device and press **Run ▶**. Grant image/video access when prompted.

## Important limitations and safety notes

This is starter source and has **not been built or device-tested in this environment**. Build it in Android Studio and test with duplicate/sample media before using it on important files. Android's scoped-storage policy varies by Android release and by which app owns a media item. Rename, delete, and move can be rejected for items owned by other apps; this version reports failures but does not yet implement all Android system consent flows (`MediaStore.createWriteRequest` / `createDeleteRequest`) for every operation. Some versions may only grant partial photo/video access.

The Recycle Bin stores a private copy in the app's internal files directory and then attempts to delete the original. If Android refuses deletion, the code removes the backup record and reports an error; this avoids presenting a failed deletion as successfully trashed. App data clearing/uninstalling deletes the private Recycle Bin contents, so restore or permanently clear items before uninstalling. The bin does not encrypt files and is not a cloud backup.

Moving is implemented as copy-then-delete and is not atomic. For a production release, add robust collision handling, rollback for partial writes, background I/O/progress for large videos, complete Android 14+ partial-access handling, SAF/system consent flows, and automated tests on the target Pixel OS version.

## Project layout

- `app/src/main/java/com/example/pixelgallery/MainActivity.kt` — Compose UI, MediaStore operations, local Recycle Bin, and app lock.
- `app/src/main/AndroidManifest.xml` — permissions and launcher activity.
- `app/build.gradle.kts` — app SDK settings and dependencies.

No APK is included because a verified Android build was not run here.
