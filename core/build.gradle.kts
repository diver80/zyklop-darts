plugins { kotlin("jvm") }
java { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
dependencies {
    testImplementation(kotlin("test"))
    testImplementation("com.microsoft.onnxruntime:onnxruntime:1.22.0")
}
tasks.test { useJUnitPlatform() }
// Accuracy on labelled photos: ./gradlew :core:evaluate -Pdata=<dir> -Pmodels=<dir>
tasks.register<JavaExec>("evaluate") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dartkamera.EvaluateKt")
    args(findProperty("data") ?: "", findProperty("models") ?: "", findProperty("crop") ?: "1.5", findProperty("conf") ?: "0.3")
}
// Compares crops and thresholds: ./gradlew :core:sweep -Pdata=<dir> -Pmodels=<dir> -Pother=<dir>
tasks.register<JavaExec>("sweep") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dartkamera.SweepKt")
    args(findProperty("data") ?: "", findProperty("models") ?: "", findProperty("other") ?: "")
}
// Replays labelled turns: ./gradlew :core:sequence -Pdata=<dir> -Pmodels=<dir>
tasks.register<JavaExec>("sequence") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("dartkamera.SequenceKt")
    args(findProperty("data") ?: "", findProperty("models") ?: "")
}
