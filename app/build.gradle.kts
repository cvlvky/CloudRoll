import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// The build number from GitHub Actions (github.run_number). A local build is 1.
val buildNumber: Int = (System.getenv("CLOUDROLL_VERSION_CODE") ?: "1").toIntOrNull() ?: 1
val keystorePath: String? = System.getenv("CLOUDROLL_KEYSTORE")
val keystorePassword: String = System.getenv("CLOUDROLL_KEYSTORE_PASSWORD") ?: ""

android {
    namespace = "com.cvlvky.cloudroll"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.cvlvky.cloudroll"
        minSdk = 29
        targetSdk = 35
        versionCode = buildNumber
        versionName = "1.0.$buildNumber"
        buildConfigField("String", "REPO", "\"cvlvky/CloudRoll\"")
        // Optional movie keys from repository secrets; the app also takes them in Settings.
        buildConfigField("String", "TMDB_KEY", "\"${System.getenv("TMDB_API_KEY") ?: ""}\"")
        buildConfigField("String", "OMDB_KEY", "\"${System.getenv("OMDB_API_KEY") ?: ""}\"")
        ndk {
            abiFilters += listOf("arm64-v8a")
        }
    }

    signingConfigs {
        if (keystorePath != null && file(keystorePath).exists()) {
            create("release") {
                storeFile = file(keystorePath)
                storePassword = keystorePassword
                keyAlias = "cloudroll"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources.excludes += setOf("META-INF/*.version", "DebugProbesKt.bin", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }

    // A release build must pass lint: lintVital runs before the APK is packaged, so a fatal issue
    // (a broken manifest, a call to an API the phone is too old for) stops the build instead of
    // shipping. Warnings still don't block.
    lint {
        checkReleaseBuilds = true
        abortOnError = true
    }

    // JVM tests: plain logic tests, plus Robolectric screenshots of the new screens (Roborazzi writes
    // them to app/build/outputs/roborazzi, and CI keeps them on the ci-log branch).
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all {
                it.systemProperty("roborazzi.test.record", "true")
                it.maxHeapSize = "3g"
            }
        }
    }

    // The face model is read straight from the APK, so it must not be compressed.
    androidResources {
        noCompress += "tflite"
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended:1.7.8")

    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.fragment:fragment-ktx:1.9.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.0")
    implementation("androidx.lifecycle:lifecycle-process:2.11.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")

    implementation("dev.g000sha256:tdl-coroutines:15.0.0")
    implementation("com.google.zxing:core:3.5.4")

    implementation("androidx.media3:media3-exoplayer:1.11.1")
    implementation("androidx.media3:media3-ui:1.11.1")
    implementation("androidx.media3:media3-session:1.11.1")
    // Cast to TV: Media3's Cast player and button (Google Cast, through Google Play services).
    implementation("androidx.media3:media3-cast:1.11.1")
    // Media3's FFmpeg sound decoder (Java side, Apache 2.0, in src/main/java/androidx/media3/decoder/ffmpeg).
    // Its native part is built by CI (.github/scripts/build-ffmpeg.sh); without it, sound plays as before.
    compileOnly("org.checkerframework:checker-qual:3.48.4")

    // Images: Coil loads and caches pictures (Telegram files and movie posters); Telephoto zooms
    // big photos with sub-sampling, so a 50 MP original stays sharp without filling the memory.
    // Android itself decodes JPEG, PNG, WebP, GIF, BMP, ICO, HEIC/HEIF, AVIF and camera RAW (DNG and
    // others); coil-gif animates GIF/WebP/HEIF, coil-svg draws SVG, and jxl-coder adds JPEG XL.
    implementation("io.coil-kt.coil3:coil-compose:3.6.3")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.6.3")
    implementation("io.coil-kt.coil3:coil-gif:3.6.3")
    implementation("io.coil-kt.coil3:coil-svg:3.6.3")
    implementation("io.github.awxkee:jxl-coder:2.2.0")
    implementation("me.saket.telephoto:zoomable-image-coil3:0.16.0")

    // Installs the ahead-of-time profiles that Compose and the other libraries ship, so a sideloaded
    // APK starts and scrolls faster from the first days, not only after Android's own learning.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    // People: faces found on the phone (ML Kit, bundled model) and told apart (MobileFaceNet on TensorFlow Lite).
    implementation("com.google.mlkit:face-detection:16.1.7")
    implementation("org.tensorflow:tensorflow-lite:2.16.1")

    // Search inside photos: words in photos and what they show, read on the phone by ML Kit. These use
    // the models inside Google Play services (downloaded once), so the APK stays small.
    implementation("com.google.android.gms:play-services-mlkit-text-recognition:19.0.1")
    implementation("com.google.android.gms:play-services-mlkit-image-labeling:16.0.8")
    implementation("com.google.android.gms:play-services-base:18.5.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.test.ext:junit:1.3.0")
    testImplementation("androidx.test:core:1.7.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.66.0")
    testImplementation("io.github.takahirom.roborazzi:roborazzi-compose:1.66.0")
}
