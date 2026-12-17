plugins {
    id("com.android.application")
       id("org.jetbrains.kotlin.plugin.compose")
}

val privateAdminPairingCode = providers.gradleProperty("castdooPrivateAdminPairingCode").orElse("").get()
val adminBuildNumber = providers.gradleProperty("streamforgeBuildNumber").orElse("1073").get().toInt()
val escapedPrivateAdminPairingCode = privateAdminPairingCode.replace("\\", "\\\\").replace("\"", "\\\"")

android {
    namespace = "app.castdoo.admin"
    compileSdk = 35
    defaultConfig {
        buildConfigField("String", "PRIVATE_ADMIN_PAIRING_CODE", "\"$escapedPrivateAdminPairingCode\"")
        applicationId = "com.castdoo.admin"
        minSdk = 26
        targetSdk = 35
        ndk { abiFilters += setOf("arm64-v8a") }
        versionCode = adminBuildNumber
        versionName = "Admin build $adminBuildNumber"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
    }
    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    buildFeatures { compose = true; buildConfig = true }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.03.00")
    implementation(composeBom)
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-text-google-fonts")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.github.webrtc-sdk:android:150.7871.10")
    implementation("androidx.security:security-crypto:1.1.0-alpha07")
}
