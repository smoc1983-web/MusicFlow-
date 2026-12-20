plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
val musicflowSigningStore = System.getenv("MUSICFLOW_SIGNING_KEYSTORE")
val tvBuild = providers.gradleProperty("musicflowTv").isPresent
android {
    if (providers.gradleProperty("musicflowReleaseChecks").isPresent) {
        testBuildType = "release"
    }
    namespace = "com.musicflow.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.musicflow.preview"
        minSdk = 26
        targetSdk = 35
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = 808
        versionName = "0.8.8"
        if (tvBuild) {
            versionCode = 806
            versionName = "0.8.6"
        }
    }
    // Signed releases use one persistent key stored in GitHub Actions secrets.
    // Local debug builds keep working when the release key is unavailable.
    signingConfigs {
        if (!musicflowSigningStore.isNullOrBlank()) {
            create("musicflowRelease") {
                storeFile = file(musicflowSigningStore)
                storePassword = System.getenv("MUSICFLOW_SIGNING_STORE_PASSWORD")
                keyAlias = System.getenv("MUSICFLOW_SIGNING_KEY_ALIAS")
                keyPassword = System.getenv("MUSICFLOW_SIGNING_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        getByName("debug") {
            // Debug builds must never replace a signed production package.
            if (tvBuild) {
                applicationIdSuffix = ".tv.dev"
                versionNameSuffix = "-tv"
                // Keep the emulator ABI out of the APK sent to TV owners.
                if (!providers.gradleProperty("musicflowTvUniversal").isPresent) {
                    ndk { abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a")) }
                }
            } else {
                applicationIdSuffix = ".dev"
                versionNameSuffix = "-dev"
            }
            // First-stage selective shrink: preserve every non-icon class/member and all JNI names.
            isMinifyEnabled = true
            proguardFiles("proguard-test-compact.pro")
            testProguardFiles("proguard-android-test-compact.pro")
            // Unit/connected test runs use the same compact DEX as the phone APK.
            if (!tvBuild && providers.gradleProperty("musicflowTestArm64").orNull == "true") {
                ndk { abiFilters.add("arm64-v8a") }
            }
        }
        getByName("release") {
            testProguardFiles("proguard-android-test-compact.pro")
            if (tvBuild) {
                applicationIdSuffix = ".tv.dev"
                versionNameSuffix = "-tv"
                ndk { abiFilters.addAll(listOf("armeabi-v7a", "arm64-v8a")) }
            }
            // Same selective icon shrinker as the verified compact TEST.
            isMinifyEnabled = true
            proguardFiles("proguard-test-compact.pro")
            // Owner's official update target is ARM64; universal retained in CI.
            if (!tvBuild && providers.gradleProperty("musicflowOfficialUniversal").orNull != "true") {
                ndk { abiFilters.add("arm64-v8a") }
            }
            if (!musicflowSigningStore.isNullOrBlank()) {
                signingConfig = signingConfigs.getByName("musicflowRelease")
            }
        }
    }
    sourceSets["test"].java.srcDir("src/tvUnit/java")
    if (tvBuild) {
        sourceSets["release"].manifest.srcFile("src/tv/AndroidManifest.xml")
        sourceSets["release"].res.srcDir("src/tv/res")
        sourceSets["debug"].manifest.srcFile("src/tv/AndroidManifest.xml")
        sourceSets["debug"].res.srcDir("src/tv/res")
        sourceSets["androidTest"].java.srcDir("src/tvAndroidTest/java")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Keep the universal APK under the size budget without removing ABIs.
    // Android extracts compressed JNI libraries during installation.
    packaging.jniLibs.useLegacyPackaging = true
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.00"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.8.0")
    implementation(files("libs/mfengine.aar"))
    implementation("androidx.media3:media3-session:1.8.0")
    implementation("androidx.media3:media3-common:1.8.0")
    implementation("androidx.media3:media3-ui:1.8.0")
    implementation("androidx.media3:media3-exoplayer-hls:1.8.0")
    implementation("androidx.media3:media3-exoplayer-dash:1.8.0")
    implementation("androidx.media3:media3-datasource-okhttp:1.8.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("io.coil-kt:coil-svg:2.7.0")
    implementation("org.jsoup:jsoup:1.18.3")
    implementation("androidx.core:core:1.16.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    testImplementation("com.squareup.okhttp3:okhttp-tls:4.12.0")
    androidTestImplementation(platform("androidx.compose:compose-bom:2025.09.00"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // AndroidX Test references these annotations; R8 must resolve them for its test APK.
    androidTestImplementation("com.google.errorprone:error_prone_annotations:2.36.0")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
}
