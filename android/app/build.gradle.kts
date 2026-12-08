plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Version derived from release tag (vMAJOR.MINOR.PATCH) passed via VERSION_TAG or git tag.
val versionTag: String = providers.environmentVariable("VERSION_TAG").orNull
    ?: runCatching {
        providers.exec {
            commandLine("git", "describe", "--tags", "--abbrev=0", "--match", "v*")
            isIgnoreExitValue = true
        }.standardOutput.asText.get().trim()
    }.getOrNull().orEmpty().ifBlank { "v1.0.0" }

val (versionMajor, versionMinor, versionPatch) = Regex("""^v?(\d+)\.(\d+)\.(\d+)""")
    .find(versionTag)?.destructured?.toList()?.map { it.toInt() }
    ?: error("Invalid version tag '$versionTag', expected vMAJOR.MINOR.PATCH")

require(versionMinor < 1000 && versionPatch < 1000) {
    "MINOR and PATCH must be < 1000 to keep versionCode monotonic ($versionTag)"
}

android {
    namespace = "id.ac.ulbi.route"
    compileSdk = 35

    defaultConfig {
        applicationId = "id.ac.ulbi.route"
        minSdk = 24
        targetSdk = 35
        versionCode = versionMajor * 1_000_000 + versionMinor * 1_000 + versionPatch
        versionName = "$versionMajor.$versionMinor.$versionPatch"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    signingConfigs {
        create("release") {
            val keystorePath = System.getenv("KEYSTORE_PATH").orEmpty().ifBlank { "release.keystore" }
            val keystorePassword = System.getenv("KEYSTORE_PASSWORD").orEmpty()
            val keyAlias = System.getenv("KEY_ALIAS").orEmpty()
            val keyPassword = System.getenv("KEY_PASSWORD").orEmpty()

            val keystoreFile = file(keystorePath)
            if (keystoreFile.exists() && keystorePassword.isNotEmpty()) {
                storeFile = keystoreFile
                storePassword = keystorePassword
                this.keyAlias = keyAlias
                this.keyPassword = keyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            val releaseKeystore = file(System.getenv("KEYSTORE_PATH").orEmpty().ifBlank { "release.keystore" })
            signingConfig = if (releaseKeystore.exists() && !System.getenv("KEYSTORE_PASSWORD").isNullOrEmpty()) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
        }
        debug {
            applicationIdSuffix = ".debug"
            isDebuggable = true
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        viewBinding = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.2.0")

    // MapLibre Native Android SDK (Globe-enabled build)
    implementation("org.maplibre.gl:android-sdk:2026.11.2-globe")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
