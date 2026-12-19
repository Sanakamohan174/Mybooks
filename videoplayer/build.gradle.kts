plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.bookshelf.videoplayer"
    compileSdk = 36 // libVLC 3.7.8 asks for 36; targetSdk stays 35

    defaultConfig {
        applicationId = "com.bookshelf.videoplayer"
        minSdk = 30 // Android 11+: the private folder hides videos with MediaStore delete requests
        targetSdk = 35
        versionCode = (System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0." + (System.getenv("GITHUB_RUN_NUMBER") ?: "0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // Same release key as BookShelf (GitHub Actions secrets, see video-player.yml). Debug key without them.
    val releaseKeystore = System.getenv("BOOKSHELF_KEYSTORE_FILE")?.let { file(it) }?.takeIf { it.isFile }
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("BOOKSHELF_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("BOOKSHELF_KEY_ALIAS")
                keyPassword = System.getenv("BOOKSHELF_KEY_PASSWORD")
            }
        }
    }

    // libVLC ships one native library per CPU type (about 20 MB each in the APK), so build one APK per type.
    // arm64-v8a is the one almost every phone needs; x86_64 is for the emulator tests in CI.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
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
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        // Compress the native libraries so the download stays small.
        jniLibs.useLegacyPackaging = true
        resources.excludes += setOf("META-INF/DEPENDENCIES", "META-INF/LICENSE*", "META-INF/NOTICE*")
    }
    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media:media:1.7.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    // VLC's playback engine: MKV, AVI, WMV, FLV, TS, HEVC, AC3/DTS audio, ASS subtitles and more.
    // Its pom asks for kotlin-stdlib 2.2 (this project builds with Kotlin 2.0) and the old legacy-support
    // bundle; libVLC's own classes are Java and only use androidx annotation/lifecycle/collection/core.
    implementation("org.videolan.android:libvlc-all:3.7.8") {
        exclude(group = "org.jetbrains.kotlin", module = "kotlin-stdlib")
        exclude(group = "androidx.legacy", module = "legacy-support-v4")
    }
    implementation("androidx.lifecycle:lifecycle-livedata-core:2.8.7")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")

    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
