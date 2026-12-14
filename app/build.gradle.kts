plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "ai.ocinfinity.mobile"
    compileSdk = 36

    defaultConfig {
        applicationId = "ai.ocinfinity.mobile"
        minSdk = 26
        targetSdk = 36
        versionCode = 34
        versionName = "1.9.20"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // The Node runtime is ~34 MB compressed per ABI and the engine bundle is
    // ~40 MB, so each device gets its own APK instead of a universal one.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "x86_64")
            isUniversalApk = false
        }
    }

    buildFeatures {
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The release key lives in repository secrets (KEYSTORE_BASE64 and friends)
    // and is decoded to release.jks before the build. Without it the release
    // falls back to the debug key, so a local build still installs - but CI
    // always has the keystore, so sideload updates keep the same signature.
    signingConfigs {
        create("release") {
            val store = File(System.getenv("KEYSTORE_FILE") ?: "${rootDir}/release.jks")
            if (store.isFile && store.length() > 0) {
                storeFile = store
                storePassword = System.getenv("KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KEY_ALIAS") ?: "oc-infinite"
                keyPassword = System.getenv("KEY_PASSWORD") ?: System.getenv("KEYSTORE_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // Non-debuggable and faster than the debug variant. Signed with the
            // project key when it is present, debug key otherwise.
            signingConfig = signingConfigs.getByName("release").storeFile?.let {
                signingConfigs.getByName("release")
            } ?: signingConfigs.getByName("debug")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
        jniLibs {
            // Node is an executable shipped as a native library; it must be
            // extracted on install so the app is allowed to exec it.
            useLegacyPackaging = true
            keepDebugSymbols += "**"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
    // The Android org.json classes are stubs in JVM unit tests; the real
    // implementation lets the parsers be tested off-device.
    testImplementation("org.json:json:20240303")
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("com.squareup.okhttp3:okhttp:4.12.0")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    // Compose's harness drives the test on kotlinx-coroutines-test, whose
    // ServiceLoader check insists the Android handler is discoverable from the
    // test APK itself. Without these the whole Compose suite dies with
    // "Exception handler was not found via a ServiceLoader" on API 36+.
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    debugImplementation("androidx.compose.ui:ui-tooling")
}


