pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "dartkamera"
include(":core")
if (file("app/build.gradle.kts").exists()) include(":app")
