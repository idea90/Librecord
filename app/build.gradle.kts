plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "io.github.idea90.cordial"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.idea90.cordial"
        minSdk = 29
        targetSdk = 35
        // CI passes its run number so each build installs over the last one.
        versionCode = (System.getenv("GITHUB_RUN_NUMBER") ?: "1").toInt()
        versionName = "0.1." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
    }

    signingConfigs {
        // Public test key. Releases are signed again with the private key; see sign-release.sh.
        create("cordial") {
            storeFile = file("cordial.keystore")
            storePassword = "cordial"
            keyAlias = "cordial"
            keyPassword = "cordial"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("cordial")
        }
        debug {
            applicationIdSuffix = ".debug"
            signingConfig = signingConfigs.getByName("cordial")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    // Network: REST calls and the live connection (websocket).
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    // Avatars, server icons and image attachments.
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-gif:2.7.0")
    implementation("io.coil-kt:coil-video:2.7.0")
    // Videos, voice messages and GIFs that play inside the chat.
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    // The sandboxed JavaScript engine script plugins run in (pure Java, no native code).
    implementation("org.mozilla:rhino:1.7.15")
    // Keeps the sign-in token encrypted on the phone.
    implementation("androidx.security:security-crypto:1.1.0-alpha06")

    testImplementation("junit:junit:4.13.2")
    // Android's own JSON classes are empty stubs in unit tests; this is the real thing, for the plugin tests.
    testImplementation("org.json:json:20240303")
}
