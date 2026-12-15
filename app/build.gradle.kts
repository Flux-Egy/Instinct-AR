plugins {
    id("com.android.application")
    kotlin("android")
}

android {
    namespace = "ar.instinct.ar"
    compileSdk = 34

    defaultConfig {
        applicationId = "ar.instinct.ar"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    // The release key comes from the environment, never from the repository. The workflow writes the
    // keystore to a temporary path and passes the four values in; a local build without them simply
    // produces an unsigned release APK. See signing/README.md.
    signingConfigs {
        val storePath = System.getenv("INSTINCT_KEYSTORE_PATH")
        if (!storePath.isNullOrBlank() && file(storePath).exists()) {
            create("release") {
                if (storePath.endsWith(".p12")) storeType = "PKCS12"
                storeFile = file(storePath)
                storePassword = System.getenv("INSTINCT_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("INSTINCT_KEY_ALIAS")
                keyPassword = System.getenv("INSTINCT_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfigs.findByName("release")?.let { signingConfig = it }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The demo clip is played straight out of the APK, which needs it stored uncompressed. Without
    // this the player had to copy it into the cache first, and that copy was a disk write on the
    // main thread on the frame a video panel opened.
    androidResources {
        noCompress.add("mp4")
    }

    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation(project(":core"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.activity:activity-ktx:1.9.2")
    implementation("androidx.camera:camera-core:1.3.4")
    implementation("androidx.camera:camera-camera2:1.3.4")
    implementation("androidx.camera:camera-lifecycle:1.3.4")
    implementation("androidx.camera:camera-view:1.3.4")
}
