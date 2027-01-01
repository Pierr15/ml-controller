plugins {
    id("com.android.application")
}

android {
    namespace = "id.mlcontroller"

    // Tanpa minorApiLevel, AGP mencari android-37.0, bukan android-37.2.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "id.mlcontroller"
        // ImageDecoder, yang membaca semua gambar di aplikasi ini, baru ada sejak Android 9.
        minSdk = 28
        // Mulai 37, membuka koneksi ke PC di jaringan lokal butuh izin runtime ACCESS_LOCAL_NETWORK.
        targetSdk = 36
        versionCode = 15
        versionName = "1.7.0"
    }

    buildFeatures {
        viewBinding = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Fungsi yang belum ada di Android lama menutup aplikasinya, jadi menemukannya harus menggagalkan APK rilis.
    lint {
        fatal += listOf("NewApi", "InlinedApi")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // APK ini dipasang sendiri, bukan lewat Play Store, jadi cukup memakai kunci debug PC ini.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-ktx:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.camera:camera-camera2:1.7.0")
    implementation("androidx.camera:camera-lifecycle:1.7.0")
    implementation("androidx.camera:camera-view:1.7.0")
    implementation("com.google.zxing:core:3.6.0")
    implementation("com.squareup.okhttp3:okhttp:5.5.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20261213")
}
