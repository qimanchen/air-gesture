plugins {
    id("com.android.application")
}

// Maintainer release signing: keystore/ holds release.jks + password.txt locally,
// both gitignored. On a fresh clone without these files, release builds stay
// unsigned and the rest of the build is unaffected.
val releaseKeystore = rootProject.file("keystore/release.jks")
val releasePasswordFile = rootProject.file("keystore/password.txt")
val hasReleaseSigning = releaseKeystore.exists() && releasePasswordFile.exists()
val keystorePassword = if (hasReleaseSigning) releasePasswordFile.readText().trim() else ""

android {
    namespace = "local.airgesture"
    compileSdk = 36
    // Pin to the build-tools already installed in the local SDK (no 34 download).
    buildToolsVersion = "35.0.0"

    defaultConfig {
        applicationId = "local.airgesture"
        // MediaPipe tasks-vision 1.3.0 requires minSdk 28 (hongguo stays at 26;
        // target device Find X8s is API 35, so the raise has no real impact).
        minSdk = 28
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
        // Ship only the device ABI: tasks-core bundles four .so (73 MB); arm64
        // alone is 16.6 MB and covers every modern phone, including Find X8s.
        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = keystorePassword
                keyAlias = "airgesture"
                keyPassword = keystorePassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }
}

dependencies {
    // Stage 2: pull MediaPipe vision (and its transitive tasks-core native libs,
    // guava, protobuf-lite, etc.) through Gradle instead of hand-managing AARs.
    implementation("com.google.mediapipe:tasks-vision:1.3.0")

    // Stage 3: CameraX real-time front-camera frames. Pure-Java friendly; the
    // lifecycle artifact supplies the LifecycleOwner binding used by the Activity.
    val cameraxVersion = "1.4.2"
    implementation("androidx.camera:camera-core:$cameraxVersion")
    implementation("androidx.camera:camera-camera2:$cameraxVersion")
    implementation("androidx.camera:camera-lifecycle:$cameraxVersion")
    implementation("androidx.lifecycle:lifecycle-runtime:2.8.7")

    testImplementation("junit:junit:4.13.2")
}
