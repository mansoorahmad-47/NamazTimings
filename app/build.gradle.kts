plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreFile = rootProject.file("keystore.jks")

android {
    namespace = "io.frontierlabs.namaz"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.frontierlabs.namaz"
        if (providers.gradleProperty("setupQa").isPresent) applicationIdSuffix = ".setupqa"
        providers.gradleProperty("targetAbi").orNull?.let { ndk.abiFilters.add(it) }
        minSdk = 26          // java.time needs 26; also covers ~all live phones
        targetSdk = 36
        testInstrumentationRunner = "io.frontierlabs.namaz.LibraryChecks"
        versionCode = 20
        versionName = "2.5.1"
    }

    signingConfigs {
        if (keystoreFile.exists()) {
            create("release") {
                storeFile = keystoreFile
                storeType = "PKCS12"
                storePassword = System.getenv("KEYSTORE_PASSWORD") ?: ""
                keyAlias = System.getenv("KEY_ALIAS") ?: "namaz"
                keyPassword = System.getenv("KEY_PASSWORD") ?: ""
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = if (keystoreFile.exists()) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // AAPT expands .gz assets and strips the extension. Keep this gzip stream intact.
    androidResources { noCompress += listOf("pack") }
    packaging {
        // Compress the speech runtime for all ABIs in the universal APK.
        jniLibs { useLegacyPackaging = true }
        resources { excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    }
}

dependencies {
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    // Optional Google Drive progress backup (DriveBackup.kt). Only the
    // sign-in/authorization API; Drive itself is called over plain HTTPS.
    implementation("com.google.android.gms:play-services-auth:21.3.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    // Streams and saves the full recordings behind the 15-page Para (Recordings.kt).
    implementation("androidx.media3:media3-exoplayer:1.6.1")

    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
}
