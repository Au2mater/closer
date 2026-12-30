# Publishing on F-Droid

F-Droid builds apps itself from public source code. It takes no uploaded APK. Closer has no internet permission, ads or trackers, and its libraries come from Google's Maven repository and Maven Central.

**Auto Blocker still blocks it.** Samsung only accepts Google Play and Galaxy Store, so people who install or update through F-Droid have to turn it off each time.

**Not before 29 June 2027.** F-Droid [asks for](https://f-droid.org/docs/Inclusion_Policy/) at least 6 months of active development in public, and this repository became public on 29 December 2026. The exceptions are an app proven to have users, an author with other apps on F-Droid, or an app for an event. Check the policy again before submitting, and update the recipe to the version of that day.

## Before submitting

1. **Licence:** MIT, in `LICENSE`. The font has its own, in `app/src/main/assets/figtree-license.txt`.
2. **Make the repository public** (*Settings > General > Danger Zone > Change visibility*). Neither `closer.jks` nor its password is in it. The password of the key used up to 0.32 is, but nothing new is signed with that one.
3. **Tag each version**, as the release workflow does (`v0.31`), so F-Droid sees new ones.

## The same signature everywhere

F-Droid normally signs with a key of its own. That version could not update the app people have, nor the one from Play. To avoid it, ask for a [reproducible build](https://f-droid.org/en/docs/Reproducible_Builds/) in the **first** submission: F-Droid builds the app, compares it with the APK under *Releases*, and publishes that one if they are the same. Changing to this later forces everyone to reinstall. On Play, the same key has to be chosen before the first release: [PLAY.md](PLAY.md).

## Recipe

A merge request to `fdroiddata` on GitLab adds `metadata/io.github.au2mater.closer.yml`. This is for 0.33:

```yaml
Categories:
  - Contact
License: MIT
AuthorName: Au2mater
SourceCode: https://github.com/Au2mater/closer
IssueTracker: https://github.com/Au2mater/closer/issues

AutoName: Closer

RepoType: git
Repo: https://github.com/Au2mater/closer.git
Binaries: https://github.com/Au2mater/closer/releases/download/v%v/closer-%v.apk

Builds:
  - versionName: '0.33'
    versionCode: 33
    commit: 394f422f1efafce360513d6ce2cd73ce7e9972b8
    subdir: app
    prebuild: sed -i 's|maven("[^"]*"); ||g' ../settings.gradle.kts
    gradle:
      - yes
    gradleprops:
      - unsigned

AllowedAPKSigningKeys: 9ca892d72da33f1873a9dae439d46ee3387ec0dff445ccc0962ccb0af2204fb3

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: '0.33'
CurrentVersionCode: 33
```

The `prebuild` line is needed from 0.34 on: `settings.gradle.kts` asks Google's mirror of Maven Central first, and F-Droid's scanner refuses repositories it does not know. Without the mirror the same libraries come from Maven Central itself.

`-Punsigned` builds without `closer.jks`. Name, summary, description and images come from `fastlane/metadata/android/en-US`.

The recipe passes `fdroid lint`. The build is reproducible: 0.33 as published by GitHub, and a build from a clean copy on another machine and in another folder, were the same but for the signature. `apksigcopier compare closer-<version>.apk --unsigned app-release-unsigned.apk` checks it. F-Droid uses its own machine and JDK, so its pipeline has the last word.

## The merge request

You need a GitLab account. Fork [fdroiddata](https://gitlab.com/fdroid/fdroiddata), add the file on a branch named after the app ID, and open the merge request. The fork, and the group it is in, must be public. If GitLab asks for a phone number or card before running the pipeline, F-Droid says not to give any: write in the merge request that they need to start it. Fill in the form that appears, and add:

> **New app: Closer (io.github.au2mater.closer)**
>
> Closer helps you stay in touch with friends and family. It notices when you last called, wrote or met, and invites you to say hello when it has been a while. MIT, no internet permission, no ads or trackers. I am the developer.
>
> I would like this published as a reproducible build with my own signature, from the first version on. `Binaries` points to the APK on GitHub Releases, and `AllowedAPKSigningKeys` is my certificate. I compared the release with an unsigned build from a clean checkout using `apksigcopier compare`, and they match. The recipe passes `unsigned` in `gradleprops`, because a release build otherwise asks for my key.
>
> It asks for the call log, SMS, contacts, calendar and notification access. All are optional, and everything stays on the phone.
