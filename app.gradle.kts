plugins {
  id("com.android.application")
  id("org.jetbrains.kotlin.android")
}
android {
  namespace = "id.khavayz"
  compileSdk = 35
  defaultConfig { applicationId = "id.khavayz"; minSdk = 26; targetSdk = 35; versionCode = 1; versionName = "0.2" }
  compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17; isCoreLibraryDesugaringEnabled = true }
  kotlinOptions { jvmTarget = "17" }
}
dependencies {
  coreLibraryDesugaring("com.android.tools:desugar_jdk_libs_nio:2.1.4")
  implementation("androidx.core:core-ktx:1.15.0")
  implementation("androidx.activity:activity-ktx:1.9.3")
  implementation("androidx.media3:media3-exoplayer:1.5.1")
  implementation("androidx.media3:media3-session:1.5.1")
  implementation("androidx.palette:palette:1.0.0")
  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  implementation("com.github.teamnewpipe:NewPipeExtractor:v0.26.5")
}
