plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "com.mobilebot.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.mobilebot.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 31
        versionName = "0.1.31"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        val targetAbis = (project.findProperty("mobilebot.abis") as String?)
            ?.split(",")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        ndk {
            abiFilters += targetAbis
        }
        externalNativeBuild {
            cmake {
                cppFlags += listOf("-std=c++20")
                arguments += listOf("-DCMAKE_BUILD_TYPE=Release")
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
        create("release") {
            val ksPath = System.getenv("MOBILEBOT_KEYSTORE")
                ?: "${System.getProperty("user.home")}/.mobilebot/mobilebot-release.jks"
            val ksFile = file(ksPath)
            if (ksFile.isFile) {
                storeFile = ksFile
                storePassword = System.getenv("MOBILEBOT_KEYSTORE_PASSWORD") ?: "mobilebot2026"
                keyAlias = System.getenv("MOBILEBOT_KEY_ALIAS") ?: "mobilebot"
                keyPassword = System.getenv("MOBILEBOT_KEY_PASSWORD") ?: "mobilebot2026"
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isDebuggable = false
            isMinifyEnabled = false
            isShrinkResources = false
            signingConfig = signingConfigs.getByName("release").takeIf { it.storeFile?.isFile == true }
                ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    buildFeatures {
        compose = true
    }

    externalNativeBuild {
        cmake {
            path = file("../native-engines/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    packaging {
        jniLibs {
            useLegacyPackaging = false
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(project(":core-runtime"))
    implementation(project(":core-avatar"))
    implementation(project(":core-security"))
    implementation(project(":core-self-improve"))
    implementation(project(":core-agent"))
    implementation(project(":core-sandbox"))
    implementation(project(":core-ecosystem"))
    implementation(project(":llama-engine"))
    implementation(project(":llama-engine-v82"))
    implementation(project(":engines-v82"))
    implementation(project(":sa3-engine"))
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.okhttp)
    implementation(libs.mlkit.text.recognition)
    implementation(libs.mlkit.image.labeling)
    implementation(libs.pdfbox.android)

    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.core)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.kotlinx.coroutines.test)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}
