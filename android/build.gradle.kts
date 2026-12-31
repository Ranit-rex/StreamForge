import java.util.Properties

plugins {
 id("com.android.application")
 id("org.jetbrains.kotlin.plugin.compose")
 id("com.google.gms.google-services")
}
val posthogProjectToken = providers.gradleProperty("posthogProjectToken").orElse("").get()
val posthogHost = providers.gradleProperty("posthogHost").orElse("https://us.i.posthog.com").get()
val castdooReleaseProperties = Properties().apply { rootProject.file("version.properties").inputStream().use { load(it) } }
val streamforgeBuildNumber = providers.gradleProperty("streamforgeBuildNumber").orElse(castdooReleaseProperties.getProperty("VERSION_CODE", "3")).get().toInt()
val streamforgeVersionName = providers.gradleProperty("streamforgeVersionName").orElse(castdooReleaseProperties.getProperty("VERSION_NAME", "1.0.1")).get()
val playStoreKeystore = providers.gradleProperty("playStoreKeystore").orNull
val playStoreStorePassword = providers.gradleProperty("playStoreStorePassword").orNull
val playStoreKeyAlias = providers.gradleProperty("playStoreKeyAlias").orNull
val playStoreKeyPassword = providers.gradleProperty("playStoreKeyPassword").orNull
val streamforgeApkAbiSplit = providers.gradleProperty("streamforgeApkAbiSplit").map(String::toBoolean).orElse(false).get()
val streamforgeAppTrack = providers.gradleProperty("streamforgeAppTrack").orElse("stable").get().lowercase().also {
 require(it == "stable" || it == "beta") { "streamforgeAppTrack must be stable or beta" }
}
android {
 namespace = "app.streamforge"
 compileSdk = 37
 defaultConfig {
  applicationId = "com.castdoo.app"
  minSdk = 26
  targetSdk = 37
  versionCode = streamforgeBuildNumber
  versionName = streamforgeVersionName
  externalNativeBuild { cmake { abiFilters += setOf("arm64-v8a") } }
  // Ship ARM Android devices; exclude desktop/emulator x86 native libraries from the Play AAB.
  if (!streamforgeApkAbiSplit) ndk { abiFilters += setOf("arm64-v8a", "armeabi-v7a") }
  buildConfigField("String", "APP_TRACK", "\"$streamforgeAppTrack\"")
  buildConfigField("String", "POSTHOG_PROJECT_TOKEN", "\"$posthogProjectToken\"")
  buildConfigField("String", "POSTHOG_HOST", "\"$posthogHost\"")
 }

 signingConfigs {
  getByName("debug") {
   storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
   storePassword = "android"
   keyAlias = "androiddebugkey"
   keyPassword = "android"
  }
 }
 if (playStoreKeystore != null) {
  require(playStoreStorePassword != null && playStoreKeyAlias != null && playStoreKeyPassword != null) { "All Play Store signing properties must be supplied together" }
  signingConfigs.create("playStore") {
   storeFile = file(playStoreKeystore)
   storeType = "JKS"
   storePassword = playStoreStorePassword
   keyAlias = playStoreKeyAlias
   keyPassword = playStoreKeyPassword
  }
 }
 buildTypes {
  getByName("debug") { signingConfig = signingConfigs.getByName("debug") }
  getByName("release") {
   if (playStoreKeystore != null) signingConfig = signingConfigs.getByName("playStore")
   // Controlled R8 pass: keep Party/WebRTC/streaming runtime entry points intact
   // while allowing the remaining app code to be obfuscated and reduced.
   isMinifyEnabled = true
   isShrinkResources = true
   proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
  }
 }
 // App Bundles already generate device-specific ABI splits. Avoid forcing an ARM64-only
 // APK set so universal/converter installs and other supported devices receive their ABI.
 externalNativeBuild {
  cmake { path = file("src/main/cpp/CMakeLists.txt") }
 }
 compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
 kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
 if (streamforgeApkAbiSplit) {
  splits {
   abi {
    isEnable = true
    reset()
    include("arm64-v8a")
    isUniversalApk = false
   }
  }
 }
 packaging { jniLibs { useLegacyPackaging = true } }
 buildFeatures {
  compose = true
  buildConfig = true
 }
}
dependencies {
 implementation("com.posthog:posthog-android:4.+")
 implementation("com.android.billingclient:billing-ktx:9.1.0")
 implementation("com.revenuecat.purchases:purchases:10.28.0")
 val composeBom = platform("androidx.compose:compose-bom:2025.03.00")
 implementation(composeBom)
 androidTestImplementation(composeBom)
 testImplementation("junit:junit:4.13.2")
 testImplementation("org.json:json:20240303")
 implementation("androidx.activity:activity-compose:1.10.1")
 implementation("androidx.core:core-ktx:1.15.0")
 implementation("androidx.security:security-crypto:1.1.0-alpha06")
 implementation("androidx.camera:camera-camera2:1.4.2")
 implementation("androidx.camera:camera-lifecycle:1.4.2")
 implementation("androidx.camera:camera-view:1.4.2")
 implementation("androidx.media3:media3-exoplayer:1.5.1")
 implementation("androidx.media3:media3-ui:1.5.1")
 implementation("androidx.media3:media3-transformer:1.5.1")
 implementation("com.google.mlkit:segmentation-selfie:16.0.0-beta6")
 implementation("com.google.guava:guava:33.3.1-android")
 implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
 implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
 implementation("androidx.compose.ui:ui")
 implementation("androidx.compose.ui:ui-tooling-preview")
 implementation("androidx.compose.material3:material3:1.4.0-alpha11")
 implementation("androidx.compose.material:material-icons-extended")
 debugImplementation("androidx.compose.ui:ui-tooling")
 implementation("com.github.pedroSG94.RootEncoder:library:2.8.1")
 implementation("com.google.android.gms:play-services-auth:21.6.0")
 implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
 implementation("com.google.firebase:firebase-auth")
 implementation("com.google.firebase:firebase-firestore")
 implementation("com.google.firebase:firebase-functions")
 implementation("com.google.firebase:firebase-messaging")
 implementation("io.coil-kt:coil-compose:2.7.0")
 implementation("io.github.webrtc-sdk:android:150.7871.10")
 implementation("com.squareup.okhttp3:okhttp:4.12.1")
 implementation("com.google.zxing:core:3.5.3")
 implementation("org.unifiedpush.android:connector:3.3.5")
 // Bundled FCM distributor keeps Web Push working when users have no external UnifiedPush app.
 implementation("org.unifiedpush.android:embedded-fcm-distributor:3.1.0")
}

configurations.configureEach {
 val tink = "com.google.crypto.tink:tink-android:1.23.0"
 resolutionStrategy {
  force(tink)
  dependencySubstitution {
   substitute(module("com.google.crypto.tink:tink")).using(module(tink))
  }
 }
}
