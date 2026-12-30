// Google's mirror of Maven Central comes first: Maven Central itself answers "429 Too Many Requests" to busy shared addresses, such as those of cloud machines.
pluginManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); maven("https://maven-central.storage-download.googleapis.com/maven2/"); mavenCentral() } }
rootProject.name = "closer"
include(":app")
