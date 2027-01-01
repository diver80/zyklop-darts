import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

plugins { id("com.android.application"); kotlin("android"); kotlin("plugin.compose") }
val buildTime: String = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
android {
    namespace = "dartkamera.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "app.zyklop.darts"; minSdk = 29; targetSdk = 36; versionCode = 3; versionName = "0.3"
        buildConfigField("String", "BUILD_TIME", "\"$buildTime\"")
        ndk { abiFilters += "arm64-v8a" }
    }
    // Signed with the local debug key so that builds can be installed directly; a store release needs its own key.
    buildTypes { release { signingConfig = signingConfigs.getByName("debug") } }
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
