import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.android")
 id("org.jetbrains.kotlin.plugin.compose")
}
android {
 namespace = "com.discoverlearn.ai"
 compileSdk = 35
 defaultConfig {
  applicationId = "com.discoverlearn.ai"
  minSdk = 26
  targetSdk = 35
  versionCode = 2
  versionName = "2.0.0"
 }
 buildFeatures { compose = true }
 compileOptions {
  sourceCompatibility = JavaVersion.VERSION_17
  targetCompatibility = JavaVersion.VERSION_17
 }
}
kotlin {
 compilerOptions {
  jvmTarget.set(JvmTarget.JVM_17)
 }
}
dependencies {
 implementation(platform("androidx.compose:compose-bom:2024.12.01"))
 implementation("androidx.activity:activity-compose:1.9.3")
 implementation("androidx.compose.ui:ui")
 implementation("androidx.compose.ui:ui-graphics")
 implementation("androidx.compose.ui:ui-tooling-preview")
 implementation("androidx.compose.material3:material3")
 implementation("androidx.compose.material:material-icons-extended")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
 implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
 debugImplementation("androidx.compose.ui:ui-tooling")
}
