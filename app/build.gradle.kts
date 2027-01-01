import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Properties

plugins { id("com.android.application"); kotlin("android"); kotlin("plugin.compose") }
val buildTime: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
android {
    namespace = "dartkamera.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.zyklop.darts"; minSdk = 29; targetSdk = 36; versionCode = 6; versionName = "0.5.0"
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    // The shared key lies outside the repository; without it the local debug key is used, so everyone can build and install.
    val keys = file(System.getenv("ZYKLOP_SIGNING") ?: "${System.getProperty("user.home")}/zyklop-signing").resolve("signing.properties")
    if (keys.isFile) signingConfigs.create("shared") {
        val p = Properties().apply { keys.inputStream().use(::load) }
        storeFile = keys.resolveSibling(p.getProperty("storeFile")); storePassword = p.getProperty("password"); keyAlias = p.getProperty("keyAlias"); keyPassword = p.getProperty("password")
    }
    buildTypes { release { signingConfig = signingConfigs.getByName(if (keys.isFile) "shared" else "debug") } }
    androidResources { noCompress += "onnx" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    implementation(project(":core"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation(platform("androidx.compose:compose-bom:2025.06.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.camera:camera-camera2:1.4.2")
    implementation("androidx.camera:camera-lifecycle:1.4.2")
}
