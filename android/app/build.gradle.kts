import java.security.KeyStore

plugins {
    id("com.android.application")
}

/**
 * Kunci tanda tangan APK rilis. Dibaca dari variabel lingkungan, lalu dari android/kunci-rilis.txt, yang diabaikan git.
 * Isi berkasnya dipakai apa adanya, jadi garis miring terbalik di lokasi atau password tidak perlu digandakan.
 */
class ReleaseKey(notes: File) {
    private val written = if (!notes.exists()) emptyMap() else notes.readLines()
        .filter { '=' in it }
        .associate { it.substringBefore('=').trim().removePrefix("\uFEFF") to it.substringAfter('=').trim() }

    private fun read(variable: String, name: String) =
        listOf(System.getenv(variable), written[name]).firstOrNull { !it.isNullOrEmpty() }

    val file = read("MLC_KEYSTORE", "berkas")?.let(notes::resolveSibling)
    val alias = read("MLC_KEY_ALIAS", "alias")
    val password = read("MLC_KEYSTORE_PASSWORD", "password")

    /** Yang membuat APK rilis belum bisa ditandatangani, atau null kalau kuncinya siap dipakai. */
    val problem: String? by lazy {
        val missing = listOfNotNull(
            "berkas (MLC_KEYSTORE)".takeIf { file == null },
            "alias (MLC_KEY_ALIAS)".takeIf { alias == null },
            "password (MLC_KEYSTORE_PASSWORD)".takeIf { password == null },
        )
        when {
            missing.isNotEmpty() -> "Yang belum diisi: ${missing.joinToString()}."
            !file!!.isFile -> "Berkas kuncinya tidak ada: $file"
            else -> try {
                val keys = KeyStore.getInstance(file, password!!.toCharArray())
                if (keys.isKeyEntry(alias)) null else "Tidak ada kunci bernama \"$alias\" di $file"
            } catch (error: Exception) {
                "Berkas kuncinya tidak bisa dibuka, biasanya karena passwordnya salah: ${error.message}"
            }
        }
    }
}

val releaseKey = ReleaseKey(rootProject.file("kunci-rilis.txt"))

// Diperiksa sebelum tugas pertama berjalan. Tes dan lint tidak membuat APK rilis, jadi tetap jalan tanpa kunci.
gradle.taskGraph.whenReady {
    val signing = listOf("packageRelease", "signReleaseBundle").any { hasTask("${project.path}:$it") }
    val problem = if (signing) releaseKey.problem else null
    if (problem != null) {
        throw GradleException(
            "APK rilis tidak dibuat, karena kunci tanda tangannya belum siap.\n$problem\n" +
                "Isi android/kunci-rilis.txt atau variabel lingkungannya. Caranya di README, bagian \"Kunci tanda tangan\".",
        )
    }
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
        versionCode = 16
        versionName = "1.8.0"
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

    signingConfigs {
        create("release") {
            storeFile = releaseKey.file
            storePassword = releaseKey.password
            keyAlias = releaseKey.alias
            // Berkas kunci PKCS12, bawaan keytool, memakai satu password untuk berkas dan kuncinya.
            keyPassword = releaseKey.password
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            signingConfig = signingConfigs.getByName("release")
        }
    }
}

// Tes deteksi membaca berkas ini langsung. Tanpa disebut di sini, Gradle tidak tahu isinya berubah dan memakai hasil lama.
tasks.withType<Test>().configureEach {
    inputs.files("src/main/res/raw/ikon_ml.bin", "../../lokal/ml_default.jpg").withPathSensitivity(PathSensitivity.RELATIVE)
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
