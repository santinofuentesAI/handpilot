plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.android)
}

val requestedAbis = (project.findProperty("mobilebot.abis") as String?)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    ?: listOf("arm64-v8a", "armeabi-v7a", "x86_64")

val buildArm64Fast = "arm64-v8a" in requestedAbis

android {
    namespace = "com.mobilebot.engines.v82"
    compileSdk = 35

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")

        if (buildArm64Fast) {
            ndk {
                abiFilters += listOf("arm64-v8a")
            }
            externalNativeBuild {
                cmake {
                    cppFlags += listOf("-std=c++20")
                    arguments += listOf(
                        "-DCMAKE_BUILD_TYPE=Release",
                        "-DMOBILEBOT_ENGINES_LIB_NAME=mobilebot_engines_v82",
                        "-DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16",
                    )
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }

    kotlinOptions {
        jvmTarget = "21"
    }

    if (buildArm64Fast) {
        externalNativeBuild {
            cmake {
                path = file("../native-engines/CMakeLists.txt")
                version = "3.22.1"
            }
        }
    }
}
