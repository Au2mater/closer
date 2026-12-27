plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.room)
}

// Updates only install over the existing app when signed with the same key, so a release
// build without the key must fail rather than fall back to a throwaway one.
val keyFile = rootProject.file("relate.jks")

android {
    namespace = "app.relate"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig {
        applicationId = "app.relate"
        minSdk = 31
        targetSdk = 36
        versionCode = 20
        versionName = "0.20"
    }
    signingConfigs {
        create("personal") {
            storeFile = keyFile
            storePassword = "relate"
            keyAlias = "relate"
            keyPassword = "relate"
        }
    }
    buildTypes { release { signingConfig = signingConfigs.getByName("personal") } }
    buildFeatures { compose = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.systemProperty("roborazzi.test.record", "true")
            it.maxParallelForks = 3
            it.setForkEvery(1)
            it.maxHeapSize = "2g"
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
