// `java` polos di skrip ini menunjuk ekstensi Android, jadi Properties diimpor
// (import wajib di atas semua pernyataan di skrip Kotlin Gradle).
import java.util.Properties

group = "com.taskku"

plugins {
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

// Versi aplikasi dibaca dari version.properties (satu sumber untuk APK, desktop,
// dan manifest pembaruan). Gagal dengan pesan jelas bila berkas/key hilang:
// build script tidak boleh melempar FileNotFoundException mentah.
val versionFile = rootProject.file("version.properties")
require(versionFile.isFile) {
    "version.properties tidak ditemukan di ${versionFile.absolutePath}. " +
        "Berkas ini berisi versionCode/versionName dan wajib ada."
}

fun versionProp(name: String): String {
    val raw = Properties().apply {
        versionFile.inputStream().use { load(it) }
    }.getProperty(name)?.trim()
    require(!raw.isNullOrEmpty()) { "version.properties: '$name' kosong atau tidak ada." }
    return raw
}

val appVersionCode = versionProp("versionCode").toIntOrNull()
    ?: error("version.properties: versionCode harus berupa angka.")
val appVersionName = versionProp("versionName")

// Env dari CI bisa hadir sebagai string kosong saat secret tidak diisi; itu
// harus diperlakukan sama dengan tidak ada, bukan menimpa nilai default.
fun envOrNull(name: String): String? = System.getenv(name)?.takeIf { it.isNotBlank() }

android {
    namespace = "com.taskku.app"
    compileSdk = libs.versions.androidCompileSdk.get().toInt()

    defaultConfig {
        applicationId = "com.taskku.app"
        minSdk = libs.versions.androidMinSdk.get().toInt()
        targetSdk = libs.versions.androidTargetSdk.get().toInt()
        versionCode = appVersionCode
        versionName = appVersionName
    }

    // Signing release diambil dari environment bila tersedia (CI memakai secrets),
    // lalu jatuh ke debug keystore lokal (~/.android/debug.keystore) agar APK
    // tetap bisa dipasang untuk pengujian pribadi.
    //
    // PENTING: APK dengan kunci berbeda tidak bisa menimpa instalasi lama. Untuk
    // pembaruan lewat notifikasi berjalan, semua rilis harus ditandatangani
    // kunci yang sama: simpan keystore release di secrets CI dan di mesin rilis.
    // Kredensial tidak pernah di-commit.
    val releaseKeystore = envOrNull("TASKU_KEYSTORE")
        ?.let { file(it) }
        ?: file("${System.getProperty("user.home")}/.android/debug.keystore")
    val pakaiKunciDebug = releaseKeystore.name == "debug.keystore"

    // Keystore non-debug tanpa kredensial = APK tidak bisa ditandatangani
    // dengan benar. Gagalkan di konfigurasi, bukan di tengah build.
    if (!pakaiKunciDebug) {
        listOf("TASKU_KEYSTORE_PASSWORD", "TASKU_KEY_ALIAS", "TASKU_KEY_PASSWORD").forEach {
            if (envOrNull(it) == null) {
                error("Keystore release dipakai tetapi env $it kosong; APK tidak bisa ditandatangani.")
            }
        }
    }

    signingConfigs {
        create("release") {
            storeFile = releaseKeystore
            storePassword = envOrNull("TASKU_KEYSTORE_PASSWORD")
                ?: if (pakaiKunciDebug) "android" else ""
            keyAlias = envOrNull("TASKU_KEY_ALIAS")
                ?: if (pakaiKunciDebug) "androiddebugkey" else ""
            keyPassword = envOrNull("TASKU_KEY_PASSWORD")
                ?: if (pakaiKunciDebug) "android" else ""
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = signingConfigs.getByName("release")
        }
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.activityCompose)
}
