# Publishing on F-Droid

F-Droid builds apps itself from public source code. It takes no uploaded APK. Closer has no internet permission, ads or trackers, and its libraries come from Google's Maven repository and Maven Central.

**Auto Blocker still blocks it.** Samsung only accepts Google Play and Galaxy Store, so people who install or update through F-Droid have to turn it off each time.

## Before submitting

1. **Licence:** MIT, in `LICENSE`. The font has its own, in `app/src/main/assets/figtree-license.txt`.
2. **Make the repository public** (*Settings > General > Danger Zone > Change visibility*). The password of `closer.jks` is in `app/build.gradle.kts`, so only the key file itself protects the signature: never put it in git, and see that no copy of it lies around.
3. **Tag each version**, as the release workflow does (`v0.31`), so F-Droid sees new ones.

## The same signature everywhere

F-Droid normally signs with a key of its own. That version could not update the app people have, nor the one from Play. To avoid it, ask for a [reproducible build](https://f-droid.org/en/docs/Reproducible_Builds/) in the **first** submission: F-Droid builds the app, compares it with the APK under *Releases*, and publishes that one if they are the same. Changing to this later forces everyone to reinstall. On Play, the same key has to be chosen before the first release: [PLAY.md](PLAY.md).

## Recipe

A merge request to `fdroiddata` on GitLab adds `metadata/app.relate.yml`. Fill in the version and the full commit ID:

```yaml
Categories:
  - Connectivity
License: MIT
SourceCode: https://github.com/Au2mater/closer
IssueTracker: https://github.com/Au2mater/closer/issues

AutoName: Closer

RepoType: git
Repo: https://github.com/Au2mater/closer.git
Binaries: https://github.com/Au2mater/closer/releases/download/v%v/closer-%v.apk

Builds:
  - versionName: '<version>'
    versionCode: <code>
    commit: <full commit ID>
    subdir: app
    gradle:
      - yes
    gradleprops:
      - unsigned

AllowedAPKSigningKeys: 1698a0bfb778835db4d171881c898d7f10c00f9ad206db216b065149700a0c9d

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: '<version>'
CurrentVersionCode: <code>
```

This is a draft: it has not been run through F-Droid's tools (`fdroid lint`, `fdroid build`). `-Punsigned` builds without `closer.jks`. Name, summary and description come from `fastlane/metadata/android/en-US`.
