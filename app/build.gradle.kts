plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.20"
}

val gitCommitShort = System.getenv("GITHUB_SHA")?.take(7) ?: "local"
val androidVersionCode = System.getenv("ANDROID_VERSION_CODE")?.toIntOrNull() ?: 12
val androidVersionName = System.getenv("ANDROID_VERSION_NAME") ?: "0.4.1"
val hermesBaseUrl = (System.getenv("HERMES_BASE_URL")?.takeIf { it.isNotBlank() } ?: "https://hermes-oregon.onrender.com").trimEnd('/')
val requiredReleaseCertificateSha256 = rootProject.file("config/release-certificate.sha256").readText().trim().lowercase()
require(requiredReleaseCertificateSha256.matches(Regex("^[a-f0-9]{64}$"))) { "Invalid fixed release certificate identity" }

android {
    namespace = "com.hermes.assistant"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.vyom.assistant"
        minSdk = 26 // X2-fix: 30 se wapas 26 — screenshot wale API 30+ calls pehle se guarded hain (SDK_INT<30 par tree-only mode); purane Android par bhi install hoga
        targetSdk = 35
        // X2-fix: abiFilters HATA DIYA — arm64-only se owner ke phone par install fail hua
        // ("App not installed"). Universal APK banege (sab ABIs), 0.4.16 isi tarah install hua tha.
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        versionCode = androidVersionCode
        versionName = androidVersionName
        buildConfigField("String", "HERMES_BASE_URL", "\"$hermesBaseUrl\"")
        buildConfigField("String", "REQUIRED_RELEASE_CERT_SHA256", "\"$requiredReleaseCertificateSha256\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file(System.getenv("ANDROID_KEYSTORE_PATH") ?: "release-keystore.jks")
            storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD") ?: ""
            keyAlias = System.getenv("ANDROID_KEY_ALIAS") ?: ""
            keyPassword = System.getenv("ANDROID_KEY_PASSWORD") ?: ""
            enableV1Signing = false
            enableV2Signing = true
            enableV3Signing = false
            enableV4Signing = false
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "GIT_COMMIT_SHORT", "\"$gitCommitShort\"")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
            buildConfigField("String", "GIT_COMMIT_SHORT", "\"$gitCommitShort\"")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.00")
    implementation(composeBom)
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.test:core:1.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("com.squareup.okhttp3:mockwebserver:4.12.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.alphacephei:vosk-android:0.3.47")
    // X9: Whisper model .tar.bz2 extraction (pure-Java bzip2 + tar)
    implementation("org.apache.commons:commons-compress:1.27.1")
    // V2 (owner GO): in-app sherpa-onnx runtime for the Hindi TTS provider.
    implementation("com.github.k2-fsa.sherpa-onnx:sherpa-onnx:v2.0.4")
    // X1 (voice fix): sherpa-onnx v2.x removed piper-phonemize/espeak from its native code,
    // so the espeak-ng-data directory inside the model packs is dead weight for the runtime.
    // The piper-phonemize AAR provides the text frontend instead. It cannot be resolved from
    // JitPack (its install-file copy is never served to Gradle), so CI downloads the upstream
    // release AAR (sha256-verified) into app/libs before building — see the workflows.
    implementation(files("libs/piper-phonemize-1.6.1.aar"))
    debugImplementation("androidx.compose.ui:ui-tooling")
}
