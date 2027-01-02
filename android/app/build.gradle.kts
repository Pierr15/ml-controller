import com.android.apksig.ApkSigner
import com.android.apksig.SigningCertificateLineage
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.cert.X509Certificate

plugins {
    id("com.android.application")
}

/**
 * Kunci tanda tangan APK rilis. Dibaca dari variabel lingkungan, lalu dari android/kunci-rilis.txt, yang diabaikan git.
 * Isi berkasnya dipakai apa adanya, jadi garis miring terbalik di lokasi atau password tidak perlu digandakan.
 *
 * [lineage] adalah silsilah kunci: pernyataan dari kunci lama bahwa kunci ini penerusnya. Karena itu Android menerima
 * APK-nya sebagai pembaruan dari aplikasi berkunci lama. Isinya hanya sertifikat, jadi berkasnya ikut di repo.
 */
class ReleaseKey(notes: File, private val lineage: File) {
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
            missing.isNotEmpty() -> "Yang belum diisi di android/kunci-rilis.txt: ${missing.joinToString()}."
            !file!!.isFile -> "Berkas kuncinya tidak ada: $file"
            else -> try {
                val keys = open()
                if (keys.isKeyEntry(alias)) lineageProblem(keys.getCertificate(alias) as X509Certificate)
                else "Tidak ada kunci bernama \"$alias\" di $file"
            } catch (error: Exception) {
                "Berkas kuncinya tidak bisa dibuka, biasanya karena passwordnya salah: ${error.message}"
            }
        }
    }

    private fun open() = KeyStore.getInstance(file!!, password!!.toCharArray())

    private fun lineageProblem(current: X509Certificate): String? {
        if (!lineage.isFile) return "Silsilah kuncinya belum dibuat: $lineage"
        val certificates = try {
            SigningCertificateLineage.readFromFile(lineage).certificatesInLineage
        } catch (error: Exception) {
            return "Silsilah kuncinya tidak bisa dibaca: $lineage (${error.message})"
        }
        val first = MessageDigest.getInstance("SHA-256").digest(certificates.first().encoded).joinToString("") { "%02x".format(it) }
        return when {
            first != FIRST_KEY -> "Silsilah kuncinya tidak dimulai dari kunci rilis yang lama, jadi HP akan menolak pembaruannya: $lineage"
            certificates.last() != current -> "Silsilah kuncinya dibuat untuk kunci lain, bukan \"$alias\" di $file"
            else -> null
        }
    }

    /** Tanda tangani [plain] menjadi [apk], beserta silsilahnya. Skema v3 sudah ada sejak Android 9, jadi cukup itu saja. */
    fun sign(plain: File, apk: File) {
        val keys = open()
        val signer = ApkSigner.SignerConfig.Builder(
            "ml-controller",
            keys.getKey(alias, password!!.toCharArray()) as PrivateKey,
            keys.getCertificateChain(alias).map { it as X509Certificate },
        ).build()
        ApkSigner.Builder(listOf(signer))
            .setInputApk(plain)
            .setOutputApk(apk)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(false)
            .setV3SigningEnabled(true)
            .setSigningCertificateLineage(SigningCertificateLineage.readFromFile(lineage))
            .setMinSdkVersionForRotation(28)
            .build()
            .sign()
    }

    private companion object {
        /** SHA-256 sertifikat yang menandatangani semua rilis sampai 1.9.1. */
        const val FIRST_KEY = "bac7fc66d5e043d57eee2d95449bd316621b1021a2abb6b1cd774d711e3bbe71"
    }
}

val lineageFile = rootProject.file("silsilah-kunci.bin")
val releaseKey = ReleaseKey(rootProject.file("kunci-rilis.txt"), lineageFile)

// Diperiksa sebelum tugas pertama berjalan. Tes dan lint tidak membuat APK rilis, jadi tetap jalan tanpa kunci.
gradle.taskGraph.whenReady {
    val signing = listOf("packageRelease", "signReleaseBundle").any { hasTask("${project.path}:$it") }
    val problem = if (signing) releaseKey.problem else null
    if (problem != null) {
        throw GradleException(
            "APK rilis tidak dibuat, karena kunci tanda tangannya belum siap.\n$problem\n" +
                "Caranya di README, bagian \"Kunci tanda tangan\".",
        )
    }
}

// Plugin Android belum bisa menyertakan silsilah kunci, jadi APK yang sudah jadi ditandatangani sekali lagi. APK-nya
// dipindahkan dulu dan baru kembali setelah selesai: kalau langkah ini gagal, tidak ada APK yang tertinggal dan ikut terkirim.
tasks.matching { it.name == "packageRelease" }.configureEach {
    inputs.files(lineageFile).withPathSensitivity(PathSensitivity.NONE)
    doLast {
        for (apk in outputs.files.asFileTree.filter { it.extension == "apk" }) {
            val plain = temporaryDir.resolve("tanpa-silsilah.apk")
            val signed = temporaryDir.resolve(apk.name)
            Files.move(apk.toPath(), plain.toPath(), StandardCopyOption.REPLACE_EXISTING)
            releaseKey.sign(plain, signed)
            Files.move(signed.toPath(), apk.toPath())
            plain.delete()
        }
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
        versionCode = 19
        versionName = "1.9.1"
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
