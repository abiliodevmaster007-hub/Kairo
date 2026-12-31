plugins {
    id("com.android.application") version "8.8.0"
}

android {
    namespace = "dev.kairo.android.shell"
    compileSdk = 35
    ndkVersion = "27.2.12479018"

    defaultConfig {
        applicationId = "dev.kairo.android.shell"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }

        externalNativeBuild {
            cmake {
                cppFlags += "-std=c++17"
            }
        }
    }

    signingConfigs {
        getByName("debug") {
            enableV1Signing = true
            enableV2Signing = true
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
        release {
            isMinifyEnabled = false
            val ksPath = System.getenv("KAIRO_KEYSTORE_PATH")
            if (!ksPath.isNullOrBlank() && file(ksPath).exists()) {
                signingConfig = signingConfigs.create("release") {
                    storeFile = file(ksPath)
                    storePassword = System.getenv("KAIRO_KEYSTORE_PASSWORD") ?: ""
                    keyAlias = System.getenv("KAIRO_KEY_ALIAS") ?: ""
                    keyPassword = System.getenv("KAIRO_KEY_PASSWORD") ?: ""
                    enableV1Signing = true
                    enableV2Signing = true
                }
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    externalNativeBuild {
        cmake {
            path = file("../../libraries/kairo-renderer-android/src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    sourceSets {
        getByName("main") {
            assets.srcDirs("../../examples/enterprise-dashboard/src/main/res")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("dev.kairo:enterprise-dashboard:0.1.0-SNAPSHOT")
    implementation("dev.kairo:kairo-platform-android:0.1.0-SNAPSHOT")
    implementation("dev.kairo:kairo-renderer-android:0.1.0-SNAPSHOT")
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.4")
}
