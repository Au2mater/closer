# Closer

Android app, Kotlin and Compose. `README.md` says what it does and how it is laid out, `docs/PHILOSOPHY.md` why. Keep both true when behaviour changes.

Follow [docs/DESIGN.md](docs/DESIGN.md) for UI, wording and reminders.

## Building

No Android SDK (*SDK location not found*)? Run `scripts/setup-android-sdk.sh` once. It needs `dl.google.com`.

    ./gradlew :app:testDebugUnitTest    # everything; screenshots land in app/build/screens
    ./gradlew :app:testDebugUnitTest --tests 'app.closer.DomainTest'    # the quick ones

`429 Too Many Requests` from Maven Central is taken care of: `settings.gradle.kts` and, for Robolectric, `app/build.gradle.kts` ask Google's mirror first. Keep it first when changing repositories.
