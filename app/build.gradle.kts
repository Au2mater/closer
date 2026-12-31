plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Updates only install over the existing app when signed with the same key, so a release
// build without the key must fail rather than fall back to a throwaway one.
val keyFile = rootProject.file("closer.jks")

android {
    namespace = "app.closer"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        // Never change it: the phone would take that for another app, without the history.
        applicationId = "io.github.au2mater.closer"
        minSdk = 31
        targetSdk = 36
        versionCode = 50
        versionName = "0.50"
        manifestPlaceholders["appLabel"] = "Closer"
    }
    signingConfigs {
        create("personal") {
            storeFile = keyFile
            // Never written down here, since anyone can read this.
            val password = providers.environmentVariable("CLOSER_PASSWORD").orNull
            storePassword = password
            keyAlias = "closer"
            keyPassword = password
        }
    }
    buildTypes {
        // F-Droid builds without the key, and asks for that with -Punsigned. An unsigned app cannot be installed by mistake.
        release { signingConfig = if (project.hasProperty("unsigned")) null else signingConfigs.getByName("personal") }
        // Installs beside the real app, with data of its own.
        debug {
            applicationIdSuffix = ".test"
            manifestPlaceholders["appLabel"] = "Closer test"
        }
    }
    // An encrypted list of libraries only Google can read. F-Droid does not accept it in an APK.
    dependenciesInfo { includeInApk = false }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            // Robolectric fetches Android itself, past Gradle. The same mirror as in settings.gradle.kts.
            it.systemProperty("robolectric.dependency.repo.id", "google-maven-central")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2")
            it.maxParallelForks = 3
            it.setForkEvery(1)
            it.maxHeapSize = "2g"
            // Each class gets its own short-lived JVM, so starting fast matters more than running fast.
            it.jvmArgs("-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC")
        }
    }
}

kotlin { jvmToolchain(21) }
room3 { schemaDirectory("$projectDir/schemas") }

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.room.runtime)
    ksp(libs.room.compiler)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.serialization.json)

    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.work.testing)
    testImplementation(libs.coroutines.test)
    debugImplementation(libs.compose.ui.test.manifest)
}
