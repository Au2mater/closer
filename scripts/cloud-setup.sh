#!/usr/bin/env bash
# Makes a fresh cloud container able to build: the Android SDK, and Google's mirror of Maven Central,
# which itself answers "429 Too Many Requests" to shared cloud addresses. Safe to run again.
# Only for such containers: it changes ~/.gradle, and says yes to the licences of the Android SDK.
set -euo pipefail
cd "$(dirname "$0")/.."
sdk="${ANDROID_HOME:-$HOME/android-sdk}"
google=https://dl.google.com/android/repository

mkdir -p "${GRADLE_USER_HOME:-$HOME/.gradle}/init.d"
cat > "${GRADLE_USER_HOME:-$HOME/.gradle}/init.d/maven-mirror.gradle.kts" <<'KTS'
beforeSettings {
    val mirror = "https://maven-central.storage-download.googleapis.com/maven2/"
    pluginManagement.repositories { maven(mirror) }
    dependencyResolutionManagement.repositories { maven(mirror) }
}
KTS

if [ ! -x "$sdk/cmdline-tools/latest/bin/sdkmanager" ]; then
    tmp=$(mktemp -d)
    curl -sSfL --retry 3 "$google/repository2-3.xml" -o "$tmp/list.xml"
    zip=$(grep -oE 'commandlinetools-linux-[0-9]+_latest\.zip' "$tmp/list.xml" | sort -t- -k3 -V | tail -1)
    curl -sSfL --retry 3 "$google/$zip" -o "$tmp/tools.zip"
    unzip -q "$tmp/tools.zip" -d "$tmp"
    mkdir -p "$sdk/cmdline-tools"
    mv "$tmp/cmdline-tools" "$sdk/cmdline-tools/latest"
    rm -rf "$tmp"
fi
# Matches compileSdk in app/build.gradle.kts.
[ -d "$sdk/platforms/android-37.2" ] && [ -d "$sdk/build-tools/36.0.0" ] && [ -d "$sdk/platform-tools" ] ||
    { yes || true; } | "$sdk/cmdline-tools/latest/bin/sdkmanager" "platforms;android-37.2" "build-tools;36.0.0" platform-tools > /dev/null
echo "sdk.dir=$sdk" > local.properties
echo "Ready: ./gradlew :app:testDebugUnitTest"
