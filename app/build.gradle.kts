import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

val sherpaAar = providers.environmentVariable("ATN_SHERPA_AAR").orNull

android {
    namespace = "space.breixopd.atn"
    compileSdk = 35

    val keystoreProperties = Properties().apply {
        val path = System.getenv("ATN_KEYSTORE_PROPERTIES")
            ?: "${System.getProperty("user.home")}/.config/atn/keystore.properties"
        val file = file(path)
        if (file.exists()) file.inputStream().use { load(it) }
    }
    val hasReleaseKey = keystoreProperties.getProperty("storeFile") != null

    defaultConfig {
        applicationId = "space.breixopd.atn"
        minSdk = 26
        targetSdk = 35
        versionCode = 3
        versionName = "0.1.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        if (hasReleaseKey) {
            create("release") {
                storeFile = file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // The sideload release targets arm64 phones; debug also supports the emulator.
            ndk { abiFilters += "arm64-v8a" }
            if (hasReleaseKey) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        if (sherpaAar != null) {
            create("voiceLab") {
                initWith(getByName("debug"))
                applicationIdSuffix = ".voicelab"
                matchingFallbacks += "debug"
                ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
            }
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
        buildConfig = true
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

androidComponents {
    onVariants(selector().withBuildType("voiceLab")) { variant ->
        // The vendor's 32-bit x86 AAR entry is dynamically linked and duplicates
        // Kokoro's ONNX Runtime. Only the lab's two supported ABIs belong in its APK.
        variant.packaging.jniLibs.excludes.addAll("lib/x86/**", "lib/armeabi-v7a/**")
    }
}

// The Jokobee AAR bundles the 92 MB Kokoro model. Debug keeps it for zero-setup testing;
// release downloads the same model once into filesDir, so strip the AAR copy from the APK.
tasks.matching { it.name == "mergeReleaseAssets" }.configureEach {
    doLast {
        val merged = layout.buildDirectory
            .dir("intermediates/assets/release/mergeReleaseAssets")
            .get()
            .asFile
        merged.resolve("kokoro/model_quantized.onnx").delete()
    }
}

dependencies {
    if (sherpaAar != null) add("voiceLabImplementation", files(sherpaAar))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)
    debugImplementation(libs.androidx.compose.ui.test.manifest)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.ui)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.concurrent.futures.ktx)
    implementation(libs.jokobee.tts)
    // Jokobee 1.1.0 pulls in 1.20.0, whose JNI library is only 4 KiB-aligned.
    implementation(libs.onnxruntime.android)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
}
