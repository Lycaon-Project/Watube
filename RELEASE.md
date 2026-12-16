# Release instructions
The following sections describe how to create a new release.

## Prerequirements
Please note that for the process to work, the following requirements must be met:
- All commit messages should follow the [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) specification (anything else is ignored).
- The following actions secrets have to be set (the key is the keystore file in base64; the APK is signed by `apksigner`, in a job that runs no code of the repository):
  - `ANDROID_RELEASE_SIGNING_KEY`
  - `ANDROID_RELEASE_KEY_ALIAS`
  - `ANDROID_RELEASE_KEYSTORE_PASSWORD`
  - `ANDROID_RELEASE_KEY_PASSWORD`
- "Read repository contents" is enough as the default permission of the workflows in the repository's settings: the job that publishes asks for its own write permission.

## Release process
1. Increment the `versionName` and `versionCode` in `app/build.gradle.kts`.
2. Create a file `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` and write a short summary about the release into this file.
3. Push the changes you made to the `main` branch.
4. Create a new tag from the `main` branch, e.g. via `git tag v0.0 && git push --tags` (the release workflow only starts on `v*.*` tags).

## Updating the extractor

Android Studio shows a warning on the pinned commit as soon as the `kotlin_Extrato` branch of
WatubeExtrato has a newer one. Run `ExtratoUbdater.bat` to apply it: the script waits for JitPack,
computes the SHA-256 of the files, updates `gradle/libs.versions.toml` and
`gradle/verification-metadata.xml`, then compiles the app. Both files are restored if it fails.
