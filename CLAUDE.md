# Closer

Android app, Kotlin and Compose. `README.md` says what it does and how it is laid out, `docs/PHILOSOPHY.md` why. Keep both true when behaviour changes.

## Building in a cloud session

Run `scripts/cloud-setup.sh` once, before the first `./gradlew`. It installs the Android SDK and sends Gradle to Google's mirror of Maven Central. Without it, builds fail with *SDK location not found* or `429 Too Many Requests` from `repo.maven.apache.org`; retrying does not help much, the mirror does.

    ./gradlew :app:testDebugUnitTest    # everything; screenshots land in app/build/screens
    ./gradlew :app:testDebugUnitTest --tests 'app.closer.DomainTest'    # the quick ones
